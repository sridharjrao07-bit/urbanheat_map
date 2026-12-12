package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.uhims.config.DatabaseConnection;
import com.uhims.model.TemperatureReading;
import com.uhims.service.UserProvisioner;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** PostgreSQL/PostGIS integration checks. Writes are separately opt-in. */
class DatabaseIntegrationTest {
  @Test
  void schemaSeedAdminAndSpatialLookupAreAvailable() throws Exception {
    assumeLocalDatabase();
    try (var c = DatabaseConnection.open()) {
      assertTrue(
          count(c, "SELECT count(*) FROM public.locations") >= 10,
          "Expected the ten seeded monitored sites");
      assertTrue(
          count(c, "SELECT count(*) FROM public.temperature_readings") >= 30,
          "Expected the illustrative sample readings");
    }
    var readingDao = new ReadingDAO();
    assertNotNull(readingDao.latestDate(), "Seed readings should define an analysis date");
    var sites = readingDao.allSites(readingDao.latestDate());
    assertTrue(
        sites.size() >= 10,
        "Expected the ten seeded sites, with any additional monitored locations included");
    var nonReference =
        sites.stream().filter(s -> !s.location().reference()).findFirst().orElseThrow();
    var nearest = new LocationDAO().nearestReference(nonReference.location().id());
    assertTrue(
        nearest.isPresent(),
        "A seeded non-reference site should have a monitored green reference nearby");
    assertTrue(nearest.get().distanceKm() > 0);
  }

  @Test
  void duplicateReadingInsertReportsZeroRowsOnSecondAttempt() throws Exception {
    assumeTrue(
        Boolean.getBoolean("uhims.integration.write"), "Write integration checks are opt-in");
    assumeLocalDatabase();
    ReadingDAO dao = new ReadingDAO();
    var reference =
        new LocationDAO()
            .all().stream().filter(location -> location.reference()).findFirst().orElseThrow();
    Instant recordedAt = Instant.now().minusSeconds(10);
    TemperatureReading reading = new TemperatureReading(reference.id(), 25.0, recordedAt, "Manual");
    try {
      assertEquals(1, dao.add(reading));
      assertEquals(0, dao.add(reading));
    } finally {
      try (var connection = cleanupConnection();
          var statement =
              connection.prepareStatement(
                  "DELETE FROM public.temperature_readings WHERE location_id=? AND recorded_at=?")) {
        statement.setLong(1, reference.id());
        statement.setTimestamp(2, java.sql.Timestamp.from(recordedAt));
        statement.executeUpdate();
      }
    }
  }

  private java.sql.Connection cleanupConnection() throws Exception {
    String url = System.getenv("UHIMS_TEST_CLEANUP_DB_URL");
    String user = System.getenv("UHIMS_TEST_CLEANUP_DB_USER");
    String password = System.getenv("UHIMS_TEST_CLEANUP_DB_PASSWORD");
    if (url == null || user == null || password == null) {
      throw new IllegalStateException(
          "Write integration tests require separate UHIMS_TEST_CLEANUP_DB_* owner credentials.");
    }
    return DriverManager.getConnection(url, user, password);
  }

  @Test
  void databaseEnforcesRowSecurityAndReadingIntegrityBackstops() throws Exception {
    assumeLocalDatabase();
    try (var connection = DatabaseConnection.open()) {
      assertEquals(
          5,
          count(
              connection,
              "SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace "
                  + "WHERE n.nspname='public' AND c.relname IN "
                  + "('users','locations','temperature_readings','analysis_reports','audit_log') "
                  + "AND c.relrowsecurity"));
      assertEquals(
          2,
          count(
              connection,
              "SELECT count(*) FROM pg_constraint WHERE convalidated AND conname IN "
                  + "('temperature_readings_plausible_c','locations_reference_area_type')"));
      try (var statement =
              connection.prepareStatement(
                  "SELECT has_table_privilege(current_user,'public.users','INSERT')");
          var result = statement.executeQuery()) {
        assertTrue(result.next());
        assertFalse(result.getBoolean(1), "The desktop app role must not insert users");
      }
      var location =
          new LocationDAO()
              .all().stream().filter(value -> value.reference()).findFirst().orElseThrow();
      try (var statement =
          connection.prepareStatement(
              "INSERT INTO public.temperature_readings(location_id,temperature_c,recorded_at,time_slot,source) "
                  + "VALUES (?, ?, now(), 'Afternoon', 'Manual')")) {
        statement.setLong(1, location.id());
        statement.setDouble(2, -500);
        assertThrows(java.sql.SQLException.class, statement::executeUpdate);
      }
      try (var statement =
          connection.prepareStatement(
              "INSERT INTO public.temperature_readings(location_id,temperature_c,recorded_at,time_slot,source) "
                  + "VALUES (?, 25, ?, 'Afternoon', 'Manual')")) {
        statement.setLong(1, location.id());
        statement.setTimestamp(2, java.sql.Timestamp.from(Instant.now().plusSeconds(3600)));
        assertThrows(java.sql.SQLException.class, statement::executeUpdate);
      }
    }
  }

  @Test
  void groupRolesEnforceSupabasePrivilegeBoundaries() throws Exception {
    assumeLocalDatabase();
    try (var connection = DatabaseConnection.open()) {
      assertTrue(
          queryBoolean(connection, "SELECT pg_has_role(session_user, 'uhims_admin', 'MEMBER')"),
          "The configured integration login must belong to uhims_admin");
      assertTrue(
          queryBoolean(connection, "SELECT pg_has_role('uhims_admin', 'uhims_analyst', 'MEMBER')"),
          "Admins inherit the analyst read group");

      for (String role : new String[] {"anon", "authenticated", "service_role"}) {
        assertFalse(
            queryBoolean(
                connection, "SELECT has_schema_privilege('" + role + "', 'public', 'CREATE')"),
            role + " must not create exposed public-schema objects");
        assertFalse(
            queryBoolean(
                connection, "SELECT has_schema_privilege('" + role + "', 'uhims_api', 'USAGE')"),
            role + " must not access the private API schema");
        for (String table :
            new String[] {
              "users", "locations", "temperature_readings", "analysis_reports", "audit_log"
            }) {
          assertFalse(
              queryBoolean(
                  connection,
                  "SELECT has_table_privilege('" + role + "', 'public." + table + "', 'SELECT')"),
              role + " must not SELECT public." + table);
        }
        assertEquals(
            0,
            count(
                connection,
                "SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace "
                    + "WHERE n.nspname='uhims_api' AND has_function_privilege('"
                    + role
                    + "', p.oid, 'EXECUTE')"),
            role + " must not execute uhims_api functions");
        assertEquals(
            0,
            count(
                connection,
                "SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace "
                    + "WHERE n.nspname='public' AND has_function_privilege('"
                    + role
                    + "', p.oid, 'EXECUTE')"),
            role + " must not execute public functions");
        assertFalse(
            queryBoolean(
                connection,
                "SELECT has_table_privilege('"
                    + role
                    + "', 'public.users', 'INSERT') OR has_table_privilege('"
                    + role
                    + "', 'public.users', 'UPDATE') OR has_table_privilege('"
                    + role
                    + "', 'public.users', 'DELETE') OR has_table_privilege('"
                    + role
                    + "', 'public.users', 'TRUNCATE') OR has_table_privilege('"
                    + role
                    + "', 'public.users', 'REFERENCES') OR has_table_privilege('"
                    + role
                    + "', 'public.users', 'TRIGGER')"),
            role + " must have no access to the legacy users table");
      }

      // V12 makes uhims_app a LOGIN runtime role with least-privilege reads on the analysis
      // tables (and SELECT on legacy users for sign-in); V13 gates inserts/updates behind the
      // uhi.ms.api_role RLS setting so a raw connection cannot mutate without the API role.
      assertTrue(
          queryBoolean(
              connection,
              "SELECT has_table_privilege('uhims_app', 'public.locations', 'SELECT') AND "
                  + "has_table_privilege('uhims_app', 'public.temperature_readings', 'SELECT') AND "
                  + "has_table_privilege('uhims_app', 'public.analysis_reports', 'SELECT') AND "
                  + "has_table_privilege('uhims_app', 'public.users', 'SELECT')"),
          "uhims_app must read analysis tables and legacy users for sign-in");
      assertTrue(
          queryBoolean(
              connection,
              "SELECT has_table_privilege('uhims_app', 'public.temperature_readings', 'INSERT') AND "
                  + "has_table_privilege('uhims_app', 'public.analysis_reports', 'INSERT')"),
          "uhims_app must hold insert grants on readings/reports (RLS gates the actual mutation)");
      assertFalse(
          queryBoolean(
              connection,
              "SELECT has_table_privilege('uhims_app', 'public.locations', 'INSERT') OR "
                  + "has_table_privilege('uhims_app', 'public.locations', 'UPDATE') OR "
                  + "has_table_privilege('uhims_app', 'public.locations', 'DELETE')"),
          "uhims_app must not mutate locations directly (V13 grants only archived_at update via RLS)");
      assertFalse(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(session_user, 'public.users', 'SELECT') OR "
                  + "has_table_privilege(session_user, 'public.users', 'INSERT') OR "
                  + "has_table_privilege(session_user, 'public.users', 'UPDATE') OR "
                  + "has_table_privilege(session_user, 'public.users', 'DELETE') OR "
                  + "has_table_privilege(session_user, 'public.users', 'TRUNCATE') OR "
                  + "has_table_privilege(session_user, 'public.users', 'REFERENCES') OR "
                  + "has_table_privilege(session_user, 'public.users', 'TRIGGER')"),
          "No application login may access the legacy users table");

      try (var statement = connection.createStatement()) {
        statement.execute("SET ROLE uhims_analyst");
      }
      assertTrue(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(current_user, 'public.temperature_readings', 'SELECT')"));
      assertFalse(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(current_user, 'public.temperature_readings', 'INSERT')"));
      assertFalse(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(current_user, 'public.locations', 'INSERT')"));
      assertFalse(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(current_user, 'public.analysis_reports', 'INSERT')"));
      assertFalse(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(current_user, 'public.temperature_readings', 'UPDATE')"));
      assertFalse(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(current_user, 'public.temperature_readings', 'DELETE')"));
      assertFalse(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(current_user, 'public.audit_log', 'SELECT')"));
      try (var statement = connection.createStatement()) {
        statement.execute("RESET ROLE");
      }

      assertTrue(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(session_user, 'public.locations', 'INSERT')"));
      assertTrue(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(session_user, 'public.locations', 'UPDATE')"));
      assertTrue(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(session_user, 'public.temperature_readings', 'INSERT')"));
      assertTrue(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(session_user, 'public.analysis_reports', 'INSERT')"));
      assertTrue(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(session_user, 'public.audit_log', 'SELECT')"));
      assertFalse(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(session_user, 'public.temperature_readings', 'UPDATE')"));
      assertFalse(
          queryBoolean(
              connection,
              "SELECT has_table_privilege(session_user, 'public.temperature_readings', 'DELETE')"));
      assertEquals(
          0,
          count(
              connection,
              "SELECT count(*) FROM pg_policies WHERE schemaname='public' "
                  + "AND policyname LIKE 'uhims_desktop_%'"),
          "Legacy uhims_app RLS policies must be removed");
    }
  }

  @Test
  void ownerProvisioningCreatesScramLoginWithRequestedGroupAndCanDisableIt() throws Exception {
    assumeLocalDatabase();
    String ownerUrl = System.getenv("UHIMS_DB_OWNER_URL");
    String appUrl = System.getenv("UHIMS_DB_URL");
    assumeTrue(
        ownerUrl != null
            && (ownerUrl.contains("localhost") || ownerUrl.contains("127.0.0.1"))
            && appUrl != null
            && (appUrl.contains("localhost") || appUrl.contains("127.0.0.1")),
        "Provisioning integration tests are restricted to a configured localhost database");

    String username = "test" + Long.toHexString(System.nanoTime());
    String roleName = "u_" + username;
    String adminUsername = username + "a";
    String adminRoleName = "u_" + adminUsername;
    char[] firstPassword = java.util.UUID.randomUUID().toString().replace("-", "").toCharArray();
    char[] secondPassword = java.util.UUID.randomUUID().toString().replace("-", "").toCharArray();
    char[] adminPassword = java.util.UUID.randomUUID().toString().replace("-", "").toCharArray();
    UserProvisioner provisioner =
        new UserProvisioner(new UserProvisioningDAO(DatabaseConnection::openOwner));
    try {
      provisioner.createUser(
          username, UserProvisioner.Role.ANALYST, firstPassword, firstPassword.clone());
      assertTrue(connectsAs(appUrl, roleName, firstPassword, "uhims_analyst"));
      SQLException duplicate =
          assertThrows(
              SQLException.class,
              () ->
                  provisioner.createUser(
                      username,
                      UserProvisioner.Role.ANALYST,
                      firstPassword,
                      firstPassword.clone()));
      assertEquals("42710", duplicate.getSQLState());

      provisioner.resetPassword(username, secondPassword, secondPassword.clone());
      assertTrue(connectsAs(appUrl, roleName, secondPassword, "uhims_analyst"));
      provisioner.disableUser(username);
      assertFalse(connectsAs(appUrl, roleName, secondPassword, "uhims_analyst"));
      assertTrue(
          provisioner.listUsers().stream()
              .anyMatch(account -> account.username().equals(username) && !account.loginEnabled()));

      provisioner.createUser(
          adminUsername, UserProvisioner.Role.ADMIN, adminPassword, adminPassword.clone());
      assertTrue(connectsAs(appUrl, adminRoleName, adminPassword, "uhims_admin"));
      assertTrue(connectsAs(appUrl, adminRoleName, adminPassword, "uhims_analyst"));
    } finally {
      disableIfPresent(provisioner, username);
      disableIfPresent(provisioner, adminUsername);
      java.util.Arrays.fill(firstPassword, '\0');
      java.util.Arrays.fill(secondPassword, '\0');
      java.util.Arrays.fill(adminPassword, '\0');
    }
  }

  private void disableIfPresent(UserProvisioner provisioner, String username) {
    try {
      provisioner.disableUser(username);
    } catch (SQLException ignored) {
      // Role creation may have failed before this integration fixture was created.
    }
  }

  private boolean connectsAs(String url, String role, char[] password, String groupRole) {
    try (var connection =
        DriverManager.getConnection(url, role, java.nio.CharBuffer.wrap(password).toString())) {
      try (var statement = connection.createStatement();
          var result =
              statement.executeQuery(
                  "SELECT pg_has_role(session_user, '" + groupRole + "', 'MEMBER')")) {
        return result.next() && result.getBoolean(1);
      }
    } catch (SQLException exception) {
      return false;
    }
  }

  @Test
  void analystRuntimeRoleCannotInsertReadingsAtDatabaseLevel() throws Exception {
    assumeLocalDatabase();
    try (var connection = DatabaseConnection.open()) {
      try (var statement = connection.createStatement()) {
        statement.execute("SET ROLE uhims_app");
        statement.execute("SELECT set_config('uhims.api_role', 'analyst', false)");
      }
      long locationId;
      try (var statement = connection.createStatement();
          var result =
              statement.executeQuery(
                  "SELECT location_id FROM public.locations WHERE is_reference ORDER BY location_id LIMIT 1")) {
        assertTrue(result.next(), "A seeded reference location is required");
        locationId = result.getLong(1);
      }
      try (var statement =
          connection.prepareStatement(
              "INSERT INTO public.temperature_readings(location_id,temperature_c,recorded_at,time_slot,source) "
                  + "VALUES (?, 25, now(), 'Afternoon', 'Manual')")) {
        statement.setLong(1, locationId);
        assertThrows(
            SQLException.class,
            statement::executeUpdate,
            "Analyst RLS context must reject the insert at PostgreSQL, not only in Java");
      } finally {
        try (var statement = connection.createStatement()) {
          statement.execute("RESET uhims.api_role");
          statement.execute("RESET ROLE");
        }
      }
    }
  }

  private void assumeLocalDatabase() {
    assumeTrue(
        Boolean.getBoolean("uhims.database.integration"),
        "Set -Duhims.database.integration=true to run against local PostgreSQL");
    String url = System.getenv("UHIMS_DB_URL");
    if (url == null) url = System.getenv("SUPABASE_DB_URL");
    assumeTrue(
        url != null && (url.contains("localhost") || url.contains("127.0.0.1")),
        "Database integration tests are restricted to a configured localhost database");
  }

  private boolean queryBoolean(java.sql.Connection connection, String sql) throws Exception {
    try (var statement = connection.createStatement();
        var result = statement.executeQuery(sql)) {
      assertTrue(result.next());
      return result.getBoolean(1);
    }
  }

  private long count(java.sql.Connection c, String sql) throws Exception {
    try (PreparedStatement p = c.prepareStatement(sql);
        ResultSet r = p.executeQuery()) {
      assertTrue(r.next());
      return r.getLong(1);
    }
  }
}

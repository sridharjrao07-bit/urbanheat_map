package com.uhims.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Owns the process-wide HikariCP pool used by the desktop application's DAOs.
 *
 * <p>Runtime queries use least-privilege credentials ({@code UHIMS_DB_USER} / {@code
 * UHIMS_DB_PASSWORD}, synced with {@code UHIMS_APP_DB_PASSWORD}). Owner credentials ({@code
 * UHIMS_DB_OWNER_*}) are strictly isolated to Flyway migrations and the interactive provisioning
 * CLI and are never used by the application pool.
 */
public final class DatabaseConnection {
  private static final Object LOCK = new Object();
  private static HikariDataSource dataSource;

  private DatabaseConnection() {}

  public static Connection open() throws SQLException {
    return pool().getConnection();
  }

  /** Runs a lightweight health-check query against the pooled runtime role. */
  public static boolean healthCheck() {
    try (Connection connection = open()) {
      return connection.isValid(2);
    } catch (SQLException ignored) {
      return false;
    }
  }

  /** Removes a connection from Hikari instead of pooling it after request-state cleanup fails. */
  public static void evict(Connection connection) {
    synchronized (LOCK) {
      if (dataSource != null && !dataSource.isClosed()) {
        dataSource.evictConnection(connection);
        return;
      }
    }
    try {
      connection.abort(Runnable::run);
    } catch (SQLException ignored) {
      // The caller still reports the cleanup failure; the connection is not reused here.
    }
  }

  /** Opens a one-off owner connection for the explicit administrator-provisioning command. */
  public static Connection openOwner() throws SQLException {
    Map<String, String> dotEnv = loadDotEnv(Path.of(".env"));
    Properties properties = loadProperties(dotEnv);
    String url = resolve("UHIMS_DB_OWNER_URL", dotEnv, properties);
    if (url == null) url = resolve("UHIMS_DB_URL", dotEnv, properties, "SUPABASE_DB_URL");
    String user = resolve("UHIMS_DB_OWNER_USER", dotEnv, properties);
    if (user == null) {
      String template = resolve("UHIMS_DB_OWNER_USER_TEMPLATE", dotEnv, properties);
      String role = resolve("UHIMS_DB_OWNER_ROLE", dotEnv, properties);
      user = ownerUsername(null, template, role == null ? "postgres" : role);
    }
    String password = resolve("UHIMS_DB_OWNER_PASSWORD", dotEnv, properties);
    if (url == null || user == null || password == null) {
      throw new SQLException(
          "Configure UHIMS_DB_OWNER_URL, UHIMS_DB_OWNER_USER, and UHIMS_DB_OWNER_PASSWORD for the interactive provisioning CLI.");
    }
    if (usesTransactionPooler(url)) {
      throw new SQLException(
          "Owner provisioning requires the Supabase Session Pooler on port 5432; port 6543 is unsupported.");
    }
    if (!url.contains("sslmode=")) url += (url.contains("?") ? "&" : "?") + "sslmode=require";

    Properties credentials = new Properties();
    credentials.setProperty("user", user);
    credentials.setProperty("password", password);
    return DriverManager.getConnection(url, credentials);
  }

  public static void shutdown() {
    synchronized (LOCK) {
      if (dataSource != null) {
        dataSource.close();
        dataSource = null;
      }
    }
  }

  private static HikariDataSource pool() throws SQLException {
    synchronized (LOCK) {
      if (dataSource == null || dataSource.isClosed()) {
        dataSource = createPool();
      }
      return dataSource;
    }
  }

  private static HikariDataSource createPool() throws SQLException {
    Map<String, String> dotEnv = loadDotEnv(Path.of(".env"));
    Properties properties = loadProperties(dotEnv);
    String url = resolve("UHIMS_DB_URL", dotEnv, properties, "SUPABASE_DB_URL");
    String user = resolve("UHIMS_DB_USER", dotEnv, properties, "SUPABASE_DB_USER");
    String password =
        resolve(
            "UHIMS_DB_PASSWORD",
            dotEnv,
            properties,
            "UHIMS_APP_DB_PASSWORD",
            "SUPABASE_DB_PASSWORD");
    if (url == null || user == null || password == null) {
      throw new SQLException(
          "Configure UHIMS_DB_URL, UHIMS_DB_USER, and UHIMS_DB_PASSWORD (legacy SUPABASE_DB_* keys are supported). Remote URLs should use the Session Pooler on port 5432 with sslmode=require.");
    }
    if (!url.contains("sslmode=")) url += (url.contains("?") ? "&" : "?") + "sslmode=require";

    HikariConfig config = new HikariConfig();
    config.setJdbcUrl(url);
    config.setUsername(user);
    config.setPassword(password);
    config.setPoolName("uhims-database");
    config.setConnectionInitSql("SET search_path TO public, extensions");
    // Desktop workload: small bounded pool. MinimumIdle 0 lets connections shrink when idle.
    config.setMaximumPoolSize(8);
    config.setMinimumIdle(0);
    config.setConnectionTimeout(5_000);
    config.setValidationTimeout(3_000);
    config.setIdleTimeout(300_000);
    config.setMaxLifetime(1_500_000);
    config.setKeepaliveTime(60_000);
    config.setInitializationFailTimeout(-1);
    config.setRegisterMbeans(false);
    config.setLeakDetectionThreshold(0); // disabled for short-lived desktop actions
    return new HikariDataSource(config);
  }

  private static Properties loadProperties(Map<String, String> dotEnv) throws SQLException {
    Properties properties = new Properties();
    String configuredPath = System.getenv("UHIMS_CONFIG_FILE");
    if (configuredPath == null || configuredPath.isBlank()) {
      configuredPath = dotEnv.getOrDefault("UHIMS_CONFIG_FILE", "config.properties");
    }
    Path configPath = Path.of(configuredPath);
    if (!Files.isRegularFile(configPath)) return properties;
    try (var input = Files.newInputStream(configPath)) {
      properties.load(input);
      return properties;
    } catch (IOException e) {
      throw new SQLException("Could not read application database configuration.", e);
    }
  }

  private static String resolve(String key, Map<String, String> dotEnv, Properties properties) {
    String value = System.getenv(key);
    if (value != null && !value.isBlank()) return value;
    value = dotEnv.get(key);
    if (value != null && !value.isBlank()) return value;
    value = properties.getProperty(key);
    return value == null || value.isBlank() ? null : value;
  }

  private static String resolve(
      String key, Map<String, String> dotEnv, Properties properties, String legacyKey) {
    String value = resolve(key, dotEnv, properties);
    return value == null ? resolve(legacyKey, dotEnv, properties) : value;
  }

  private static String resolve(
      String key,
      Map<String, String> dotEnv,
      Properties properties,
      String legacyKey1,
      String legacyKey2) {
    String value = resolve(key, dotEnv, properties);
    if (value == null) value = resolve(legacyKey1, dotEnv, properties);
    if (value == null) value = resolve(legacyKey2, dotEnv, properties);
    return value;
  }

  static String ownerUsername(String directUser, String template, String role) {
    if (directUser != null && !directUser.isBlank()) return directUser;
    if (template == null || !template.contains("{role}")) {
      throw new IllegalArgumentException(
          "Configure UHIMS_DB_OWNER_USER or UHIMS_DB_OWNER_USER_TEMPLATE containing {role}.");
    }
    if (role == null || role.isBlank()) {
      throw new IllegalArgumentException("Configure UHIMS_DB_OWNER_ROLE for the owner template.");
    }
    String expanded = template.replace("{role}", role);
    if (expanded.contains("{") || expanded.contains("}")) {
      throw new IllegalArgumentException(
          "Owner username template contains an unknown placeholder.");
    }
    return expanded;
  }

  static boolean usesTransactionPooler(String jdbcUrl) {
    String prefix = "jdbc:postgresql://";
    if (jdbcUrl == null || !jdbcUrl.startsWith(prefix)) return false;
    String remainder = jdbcUrl.substring(prefix.length());
    int pathIndex = remainder.indexOf('/');
    int queryIndex = remainder.indexOf('?');
    int authorityEnd =
        pathIndex < 0 ? queryIndex : queryIndex < 0 ? pathIndex : Math.min(pathIndex, queryIndex);
    String authority = authorityEnd < 0 ? remainder : remainder.substring(0, authorityEnd);
    for (String host : authority.split(",")) {
      int portSeparator = host.lastIndexOf(':');
      if (portSeparator >= 0 && "6543".equals(host.substring(portSeparator + 1))) return true;
    }
    return false;
  }

  private static Map<String, String> loadDotEnv(Path path) throws SQLException {
    Map<String, String> values = new HashMap<>();
    if (!Files.isRegularFile(path)) return values;
    try {
      for (String raw : Files.readAllLines(path)) {
        String line = raw.strip();
        if (line.isEmpty() || line.startsWith("#")) continue;
        if (line.startsWith("export ")) line = line.substring(7).stripLeading();
        int separator = line.indexOf('=');
        if (separator <= 0) continue;
        String key = line.substring(0, separator).strip();
        String value = line.substring(separator + 1).strip();
        if (value.length() >= 2
            && ((value.startsWith("\"") && value.endsWith("\""))
                || (value.startsWith("'") && value.endsWith("'")))) {
          value = value.substring(1, value.length() - 1);
        }
        values.put(key, value);
      }
      return values;
    } catch (IOException e) {
      throw new SQLException("Could not read local database configuration.", e);
    }
  }
}

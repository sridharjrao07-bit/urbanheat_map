package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.uhims.model.Location;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Optional integration check for a developer's localhost PostGIS database. */
class LocationDAOLocalPostgisIntegrationTest {
  @Test
  void nearestReferenceQueriesOnlyForTheRequestedLocation() throws Exception {
    assumeTrue(
        Boolean.getBoolean("uhims.local.postgis.integration"),
        "Run only with -Duhims.local.postgis.integration=true against local PostGIS");
    String databaseUrl = System.getenv("UHIMS_DB_URL");
    if (databaseUrl == null) databaseUrl = System.getenv("SUPABASE_DB_URL");
    assumeTrue(
        databaseUrl != null
            && (databaseUrl.contains("localhost") || databaseUrl.contains("127.0.0.1")),
        "The integration URL must resolve to localhost; remote databases are not allowed");

    List<Location> locations = new LocationDAO().all();
    Location site =
        locations.stream().filter(location -> !location.reference()).findFirst().orElseThrow();
    var nearest = new LocationDAO().nearestReference(site.id());

    assertTrue(nearest.isPresent());
    assertTrue(nearest.orElseThrow().distanceKm() > 0);
  }
}

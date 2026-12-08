package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.uhims.model.Location;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import org.junit.jupiter.api.Test;

class LocationSaveDaoTest {
  @Test
  void saveReturnsZeroWhenUpdateTargetIsMissingOrArchived() throws Exception {
    assertEquals(0, new LocationDAO(() -> connectionReturning(0)).save(location()));
  }

  @Test
  void saveReturnsAffectedRowCountForSuccessfulUpdate() throws Exception {
    assertEquals(1, new LocationDAO(() -> connectionReturning(1)).save(location()));
  }

  private Location location() {
    return new Location(
        42, "LOC42", "Test location", 12.9, 77.6, "Residential", false, 20, 50, 15, 25);
  }

  private Connection connectionReturning(int updateCount) {
    PreparedStatement statement =
        (PreparedStatement)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {PreparedStatement.class},
                (proxy, method, arguments) ->
                    "executeUpdate".equals(method.getName()) ? updateCount : null);
    return (Connection)
        Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class<?>[] {Connection.class},
            (proxy, method, arguments) ->
                "prepareStatement".equals(method.getName()) ? statement : null);
  }
}

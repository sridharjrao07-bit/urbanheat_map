package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;

class DaoConnectionProviderTest {
  private final SQLException expectedFailure = new SQLException("injected connection failure");

  private ConnectionProvider failingProvider() {
    return () -> {
      throw expectedFailure;
    };
  }

  @Test
  void locationDaoUsesInjectedConnectionProvider() {
    assertSame(
        expectedFailure,
        assertThrows(SQLException.class, () -> new LocationDAO(failingProvider()).all()));
  }

  @Test
  void readingDaoUsesInjectedConnectionProvider() {
    assertSame(
        expectedFailure,
        assertThrows(SQLException.class, () -> new ReadingDAO(failingProvider()).latestDate()));
  }

  @Test
  void reportDaoUsesInjectedConnectionProvider() {
    assertSame(
        expectedFailure,
        assertThrows(SQLException.class, () -> new ReportDAO(failingProvider()).history()));
  }

  @Test
  void userDaoUsesInjectedConnectionProvider() {
    assertSame(
        expectedFailure,
        assertThrows(SQLException.class, () -> new UserDAO(failingProvider()).find("analyst")));
  }
}

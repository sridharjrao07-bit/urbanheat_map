package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ReadingDAOQueryTest {
  @Test
  void selectedObservationDateUsesOnlyItsCalendarInterval() throws Exception {
    AtomicReference<String> sql = new AtomicReference<>();
    List<Timestamp> bounds = new ArrayList<>();
    ResultSet rows =
        (ResultSet)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {ResultSet.class},
                (proxy, method, arguments) -> "next".equals(method.getName()) ? false : null);
    PreparedStatement statement =
        (PreparedStatement)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {PreparedStatement.class},
                (proxy, method, arguments) -> {
                  if ("setTimestamp".equals(method.getName())) bounds.add((Timestamp) arguments[1]);
                  if ("executeQuery".equals(method.getName())) return rows;
                  return null;
                });
    Connection connection =
        (Connection)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Connection.class},
                (proxy, method, arguments) -> {
                  if ("prepareStatement".equals(method.getName())) {
                    sql.set((String) arguments[0]);
                    return statement;
                  }
                  return null;
                });
    LocalDate selectedDate = LocalDate.of(2026, 12, 8);

    new ReadingDAO(() -> connection).allSites(selectedDate);

    assertFalse(sql.get().contains("prior.recorded_at"));
    assertEquals(2, bounds.size());
    assertEquals(
        Timestamp.from(
            selectedDate.atStartOfDay(com.uhims.service.HeatCalculatorService.ZONE).toInstant()),
        bounds.get(0));
    assertEquals(
        Timestamp.from(
            selectedDate
                .plusDays(1)
                .atTime(6, 0)
                .atZone(com.uhims.service.HeatCalculatorService.ZONE)
                .toInstant()),
        bounds.get(1));
  }
}

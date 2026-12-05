package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class LocationArchiveDaoTest {
  @Test
  void archiveUpdatesTimestampInsteadOfDeletingLocation() throws Exception {
    AtomicReference<String> sql = new AtomicReference<>();
    AtomicLong archivedId = new AtomicLong();
    Connection connection =
        (Connection)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Connection.class},
                (proxy, method, arguments) -> {
                  if ("prepareStatement".equals(method.getName())) {
                    sql.set((String) arguments[0]);
                    return preparedStatement(archivedId);
                  }
                  return null;
                });

    new LocationDAO(() -> connection).archive(42);

    assertTrue(sql.get().startsWith("UPDATE public.locations SET archived_at"));
    assertTrue(sql.get().contains("archived_at IS NULL"));
    assertEquals(42, archivedId.get());
  }

  private PreparedStatement preparedStatement(AtomicLong archivedId) {
    return (PreparedStatement)
        Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class<?>[] {PreparedStatement.class},
            (proxy, method, arguments) -> {
              if ("setLong".equals(method.getName())) archivedId.set((long) arguments[1]);
              if ("executeUpdate".equals(method.getName())) return 1;
              return null;
            });
  }
}

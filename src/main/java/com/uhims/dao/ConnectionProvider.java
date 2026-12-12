package com.uhims.dao;

import com.uhims.config.DatabaseConnection;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

/** Supplies DAO connections, with the application pool as the default implementation. */
@FunctionalInterface
public interface ConnectionProvider {
  Connection open() throws SQLException;

  /**
   * Legacy JavaFX panes run behind their own service-layer admin checks. New localhost API code
   * must use {@link #forRole(String)} explicitly so analyst requests also fail at the DB policy.
   */
  static ConnectionProvider applicationDefault() {
    return forRole("analyst");
  }

  /**
   * Opens a pooled connection, sets the role consumed by the V13 RLS mutation policies, and clears
   * that setting before the physical connection returns to Hikari. The reset happens on {@code
   * close()}, including when the DAO throws.
   */
  static ConnectionProvider forRole(String role) {
    if (!"admin".equals(role) && !"analyst".equals(role)) {
      throw new IllegalArgumentException("Database session role must be admin or analyst");
    }
    return () -> {
      Connection connection = DatabaseConnection.open();
      try (PreparedStatement statement =
          connection.prepareStatement("SELECT set_config('uhims.api_role', ?, false)")) {
        statement.setString(1, role);
        statement.execute();
        return resetOnClose(connection);
      } catch (SQLException exception) {
        connection.close();
        throw exception;
      }
    };
  }

  /** Clears request-scoped RLS context before a pooled connection is closed. */
  static Connection resetOnClose(Connection connection) {
    return (Connection)
        Proxy.newProxyInstance(
            Connection.class.getClassLoader(),
            new Class<?>[] {Connection.class},
            (proxy, method, args) -> {
              if ("close".equals(method.getName())) {
                try {
                  // RESET must commit even when a DAO used an explicit transaction. Roll back
                  // any unfinished work before switching back to auto-commit for the reset.
                  if (!connection.getAutoCommit()) {
                    connection.rollback();
                    connection.setAutoCommit(true);
                  }
                  try (Statement statement = connection.createStatement()) {
                    statement.execute("RESET uhims.api_role");
                  }
                } catch (SQLException resetFailure) {
                  // Never return a connection with a request role still set to the pool.
                  DatabaseConnection.evict(connection);
                  throw resetFailure;
                }
              }
              try {
                return method.invoke(connection, args);
              } catch (InvocationTargetException exception) {
                throw exception.getCause();
              }
            });
  }
}

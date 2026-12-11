package com.uhims.dao;

import com.uhims.config.DatabaseConnection;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/** Supplies DAO connections, with the application pool as the default implementation. */
@FunctionalInterface
public interface ConnectionProvider {
  Connection open() throws SQLException;

  /**
   * Legacy JavaFX panes run behind their own service-layer admin checks. New localhost API code
   * must use {@link #forRole(String)} explicitly so analyst requests also fail at the DB policy.
   */
  static ConnectionProvider applicationDefault() {
    return forRole("admin");
  }

  /** Opens a pooled connection and sets the role consumed by the V13 RLS mutation policies. */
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
        return connection;
      } catch (SQLException exception) {
        connection.close();
        throw exception;
      }
    };
  }
}

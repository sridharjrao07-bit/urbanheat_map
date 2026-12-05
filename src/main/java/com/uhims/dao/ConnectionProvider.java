package com.uhims.dao;

import com.uhims.config.DatabaseConnection;
import java.sql.Connection;
import java.sql.SQLException;

/** Supplies DAO connections, with the application pool as the default implementation. */
@FunctionalInterface
public interface ConnectionProvider {
  Connection open() throws SQLException;

  static ConnectionProvider applicationDefault() {
    return DatabaseConnection::open;
  }
}

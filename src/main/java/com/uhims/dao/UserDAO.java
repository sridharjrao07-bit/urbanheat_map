package com.uhims.dao;

import com.uhims.model.User;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

public class UserDAO {
  private final ConnectionProvider connectionProvider;

  public UserDAO() {
    this(ConnectionProvider.applicationDefault());
  }

  public UserDAO(ConnectionProvider connectionProvider) {
    this.connectionProvider = java.util.Objects.requireNonNull(connectionProvider);
  }

  public Optional<User> find(String username) throws SQLException {
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement =
            connection.prepareStatement(
                "SELECT user_id,username,role,password_hash FROM users WHERE username=?")) {
      statement.setString(1, username);
      try (ResultSet result = statement.executeQuery()) {
        return result.next()
            ? Optional.of(
                new User(
                    result.getLong(1),
                    result.getString(2),
                    result.getString(3),
                    result.getString(4)))
            : Optional.empty();
      }
    }
  }

  public void createAdmin(String username, String passwordHash) throws SQLException {
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement =
            connection.prepareStatement(
                "INSERT INTO public.users(username, password_hash, role) VALUES (?, ?, 'admin')")) {
      statement.setString(1, username);
      statement.setString(2, passwordHash);
      statement.executeUpdate();
    }
  }
}

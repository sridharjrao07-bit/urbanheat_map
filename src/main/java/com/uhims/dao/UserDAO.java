package com.uhims.dao;

import com.uhims.config.DatabaseConnection;
import com.uhims.model.User;
import java.sql.*;
import java.util.*;

public class UserDAO {
  public Optional<User> find(String username) throws SQLException {
    try (Connection c = DatabaseConnection.open();
        PreparedStatement p =
            c.prepareStatement(
                "SELECT user_id,username,role,password_hash FROM users WHERE username=?")) {
      p.setString(1, username);
      try (ResultSet r = p.executeQuery()) {
        return r.next()
            ? Optional.of(new User(r.getLong(1), r.getString(2), r.getString(3), r.getString(4)))
            : Optional.empty();
      }
    }
  }
}

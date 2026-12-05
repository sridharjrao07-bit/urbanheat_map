package com.uhims.service;

import com.uhims.dao.UserDAO;
import java.sql.SQLException;
import org.mindrot.jbcrypt.BCrypt;

/** Creates an administrator only when explicitly invoked by a trusted workstation operator. */
public class AdminProvisioner {
  private static final int BCRYPT_COST = 12;
  private final UserDAO users;

  public AdminProvisioner(UserDAO users) {
    this.users = java.util.Objects.requireNonNull(users);
  }

  public void create(String username, char[] password, char[] confirmation) throws SQLException {
    String normalizedUsername = username == null ? "" : username.strip();
    if (normalizedUsername.isBlank()) throw new IllegalArgumentException("Username is required");
    if (password == null || password.length < 12) {
      throw new IllegalArgumentException("Password must be at least 12 characters");
    }
    if (!java.util.Arrays.equals(password, confirmation)) {
      throw new IllegalArgumentException("Password confirmation did not match");
    }
    if (users.find(normalizedUsername).isPresent()) {
      throw new IllegalArgumentException("That username already exists");
    }
    String passwordHash = BCrypt.hashpw(new String(password), BCrypt.gensalt(BCRYPT_COST));
    users.createAdmin(normalizedUsername, passwordHash);
  }
}

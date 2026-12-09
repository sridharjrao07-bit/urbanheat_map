package com.uhims.service;

import com.uhims.security.ScramVerifier;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/** Validates interactive provisioning requests before invoking owner-only database functions. */
public final class UserProvisioner {
  private static final String USERNAME_PATTERN = "[a-z][a-z0-9_]{2,31}";

  private final Store store;

  public UserProvisioner(Store store) {
    this.store = Objects.requireNonNull(store);
  }

  public void createUser(String username, Role role, char[] password, char[] confirmation)
      throws SQLException {
    validateUsername(username);
    if (role == null) throw new IllegalArgumentException("Choose analyst or admin");
    validateConfirmedPassword(password, confirmation);
    store.createUser(username, role, ScramVerifier.createVerifier(password));
  }

  public void disableUser(String username) throws SQLException {
    validateUsername(username);
    store.disableUser(username);
  }

  public void resetPassword(String username, char[] password, char[] confirmation)
      throws SQLException {
    validateUsername(username);
    validateConfirmedPassword(password, confirmation);
    store.resetPassword(username, ScramVerifier.createVerifier(password));
  }

  public List<Account> listUsers() throws SQLException {
    return List.copyOf(store.listUsers());
  }

  public static void validateUsername(String username) {
    if (username == null || !username.matches(USERNAME_PATTERN)) {
      throw new IllegalArgumentException(
          "Username must match ^[a-z][a-z0-9_]{2,31}$ (3 to 32 lowercase characters)");
    }
  }

  private static void validateConfirmedPassword(char[] password, char[] confirmation) {
    if (password == null || password.length < 12) {
      throw new IllegalArgumentException("Password must be at least 12 characters");
    }
    if (!java.util.Arrays.equals(password, confirmation)) {
      throw new IllegalArgumentException("Password confirmation did not match");
    }
    for (char character : password) {
      if (character < 0x21 || character > 0x7e) {
        throw new IllegalArgumentException(
            "Password must use printable ASCII characters without spaces");
      }
    }
  }

  public enum Role {
    ANALYST("analyst"),
    ADMIN("admin");

    private final String databaseValue;

    Role(String databaseValue) {
      this.databaseValue = databaseValue;
    }

    public String databaseValue() {
      return databaseValue;
    }

    public static Role parse(String value) {
      return switch (value == null ? "" : value) {
        case "analyst" -> ANALYST;
        case "admin" -> ADMIN;
        default -> throw new IllegalArgumentException("Role must be analyst or admin");
      };
    }
  }

  public record Account(String username, String role, boolean loginEnabled) {}

  public interface Store {
    void createUser(String username, Role role, String scramVerifier) throws SQLException;

    void disableUser(String username) throws SQLException;

    void resetPassword(String username, String scramVerifier) throws SQLException;

    List<Account> listUsers() throws SQLException;
  }
}

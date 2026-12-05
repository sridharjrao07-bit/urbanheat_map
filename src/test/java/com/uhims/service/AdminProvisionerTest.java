package com.uhims.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.dao.UserDAO;
import com.uhims.model.User;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

class AdminProvisionerTest {
  @Test
  void createsAdminWithSaltedBcryptHashAndNoPresetPassword() throws Exception {
    RecordingUserDao users = new RecordingUserDao();

    new AdminProvisioner(users)
        .create(
            "  first-admin  ",
            "private-password-12".toCharArray(),
            "private-password-12".toCharArray());

    assertEquals("first-admin", users.createdUsername);
    assertTrue(BCrypt.checkpw("private-password-12", users.createdPasswordHash));
    assertEquals("$2a$12$", users.createdPasswordHash.substring(0, 7));
  }

  @Test
  void rejectsShortPasswordsAndMismatchedConfirmation() {
    AdminProvisioner provisioner = new AdminProvisioner(new RecordingUserDao());

    assertThrows(
        IllegalArgumentException.class,
        () -> provisioner.create("admin", "short".toCharArray(), "short".toCharArray()));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            provisioner.create(
                "admin", "long-enough-password".toCharArray(), "different-password".toCharArray()));
  }

  private static final class RecordingUserDao extends UserDAO {
    private String createdUsername;
    private String createdPasswordHash;

    @Override
    public Optional<User> find(String username) {
      return Optional.empty();
    }

    @Override
    public void createAdmin(String username, String passwordHash) {
      createdUsername = username;
      createdPasswordHash = passwordHash;
    }
  }
}

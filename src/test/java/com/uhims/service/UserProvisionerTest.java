package com.uhims.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserProvisionerTest {
  @Test
  void createsAGroupMemberFromOnlyAValidatedNameRoleAndScramVerifier() throws Exception {
    RecordingStore store = new RecordingStore();
    char[] password = testPassword();

    new UserProvisioner(store)
        .createUser("field_analyst", UserProvisioner.Role.ANALYST, password, password.clone());

    assertEquals("field_analyst", store.createdName);
    assertEquals(UserProvisioner.Role.ANALYST, store.createdRole);
    assertTrue(store.verifier.startsWith("SCRAM-SHA-256$4096:"));
    assertFalse(store.verifier.contains(new String(password)));
  }

  @Test
  void rejectsInvalidOrInjectedNamesBeforeTouchingTheRepository() {
    RecordingStore store = new RecordingStore();
    UserProvisioner provisioner = new UserProvisioner(store);

    for (String name :
        List.of(
            "ab",
            "Uppercase",
            "x');DROP ROLE uhims_admin;--",
            "valid-user",
            "valid user",
            "1name")) {
      assertThrows(
          IllegalArgumentException.class,
          () ->
              provisioner.createUser(
                  name, UserProvisioner.Role.ANALYST, testPassword(), testPassword()));
    }
    assertEquals(0, store.calls);
  }

  @Test
  void validatesRolePasswordLengthAndConfirmation() {
    RecordingStore store = new RecordingStore();
    UserProvisioner provisioner = new UserProvisioner(store);
    char[] firstPassword = testPassword();
    char[] otherPassword = testPassword();

    assertThrows(
        IllegalArgumentException.class,
        () -> provisioner.createUser("valid_user", null, firstPassword, firstPassword.clone()));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            provisioner.createUser(
                "valid_user",
                UserProvisioner.Role.ADMIN,
                "short".toCharArray(),
                "short".toCharArray()));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            provisioner.createUser(
                "valid_user", UserProvisioner.Role.ADMIN, firstPassword, otherPassword));
    assertEquals(0, store.calls);
  }

  @Test
  void delegatesDisableResetAndListOperations() throws Exception {
    RecordingStore store = new RecordingStore();
    UserProvisioner provisioner = new UserProvisioner(store);
    char[] resetPassword = testPassword();

    provisioner.disableUser("field_analyst");
    provisioner.resetPassword("field_analyst", resetPassword, resetPassword.clone());
    assertEquals(
        List.of(new UserProvisioner.Account("field_analyst", "analyst", false)),
        provisioner.listUsers());
    assertEquals(List.of("disable:field_analyst", "reset:field_analyst", "list"), store.operations);
    assertTrue(store.resetVerifier.startsWith("SCRAM-SHA-256$4096:"));
    assertFalse(store.resetVerifier.contains(new String(resetPassword)));
  }

  @Test
  void duplicateRoleFailureIsPassedBackWithoutRetryingOrChangingNames() {
    RecordingStore store = new RecordingStore();
    store.failure = new SQLException("duplicate role", "42710");
    char[] password = testPassword();

    SQLException error =
        assertThrows(
            SQLException.class,
            () ->
                new UserProvisioner(store)
                    .createUser(
                        "field_analyst", UserProvisioner.Role.ADMIN, password, password.clone()));

    assertEquals("42710", error.getSQLState());
    assertEquals(1, store.calls);
  }

  private static char[] testPassword() {
    return UUID.randomUUID().toString().replace("-", "").toCharArray();
  }

  private static final class RecordingStore implements UserProvisioner.Store {
    private final List<String> operations = new ArrayList<>();
    private String createdName;
    private String resetVerifier;
    private String verifier;
    private SQLException failure;
    private UserProvisioner.Role createdRole;
    private int calls;

    @Override
    public void createUser(String username, UserProvisioner.Role role, String scramVerifier)
        throws SQLException {
      calls++;
      createdName = username;
      createdRole = role;
      verifier = scramVerifier;
      if (failure != null) throw failure;
    }

    @Override
    public void disableUser(String username) {
      operations.add("disable:" + username);
    }

    @Override
    public void resetPassword(String username, String scramVerifier) {
      operations.add("reset:" + username);
      resetVerifier = scramVerifier;
    }

    @Override
    public List<UserProvisioner.Account> listUsers() {
      operations.add("list");
      return List.of(new UserProvisioner.Account("field_analyst", "analyst", false));
    }
  }
}

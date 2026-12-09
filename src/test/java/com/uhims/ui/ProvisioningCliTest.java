package com.uhims.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ProvisioningCliTest {
  @Test
  void parsesUserCreateAndGenerateOptions() {
    ProvisioningCli.Command command =
        ProvisioningCli.parse(
            new String[] {
              "--create-user", "field_analyst", "--role", "analyst", "--generate-password"
            });

    assertEquals(ProvisioningCli.Action.CREATE, command.action());
    assertEquals("field_analyst", command.username());
    assertEquals("analyst", command.role());
    assertTrue(command.generatePassword());
    assertFalse(command.deprecatedAlias());
  }

  @Test
  void preservesCreateAdminAsDeprecatedAdminAlias() {
    ProvisioningCli.Command command = ProvisioningCli.parse(new String[] {"--create-admin"});

    assertEquals(ProvisioningCli.Action.CREATE, command.action());
    assertTrue(command.deprecatedAlias());
    assertEquals("admin", command.role());
  }

  @Test
  void parsesDisableResetAndListCommands() {
    assertEquals(
        ProvisioningCli.Action.DISABLE,
        ProvisioningCli.parse(new String[] {"--disable-user", "field_analyst"}).action());
    assertEquals(
        ProvisioningCli.Action.RESET_PASSWORD,
        ProvisioningCli.parse(new String[] {"--reset-password", "field_analyst"}).action());
    assertEquals(
        ProvisioningCli.Action.LIST, ProvisioningCli.parse(new String[] {"--list-users"}).action());
  }

  @Test
  void rejectsInvalidOptionCombinations() {
    for (String[] args :
        new String[][] {
          {"--create-user", "field_analyst"},
          {"--create-user", "field_analyst", "--role", "owner"},
          {"--list-users", "--generate-password"},
          {"--disable-user", "x');DROP ROLE uhims_admin;--"},
          {"--reset-password"},
          {"--unknown"}
        }) {
      org.junit.jupiter.api.Assertions.assertThrows(
          IllegalArgumentException.class, () -> ProvisioningCli.parse(args));
    }
  }

  @Test
  void refusesToRunWithoutAnInteractiveConsole() {
    assertEquals(2, ProvisioningCli.run(new String[] {"--list-users"}, null));
  }
}

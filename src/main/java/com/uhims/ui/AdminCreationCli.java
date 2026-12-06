package com.uhims.ui;

import com.uhims.config.DatabaseConnection;
import com.uhims.dao.UserDAO;
import com.uhims.service.AdminProvisioner;
import java.io.Console;
import java.util.Arrays;

/** Interactive, no-default-password entry point for initial admin creation. */
final class AdminCreationCli {
  private AdminCreationCli() {}

  static int run(Console console) {
    if (console == null) {
      System.err.println("Admin creation needs an interactive terminal for password entry.");
      return 2;
    }

    char[] password = null;
    char[] confirmation = null;
    try {
      String username = console.readLine("Administrator username: ");
      password = console.readPassword("New administrator password (12+ characters): ");
      confirmation = console.readPassword("Confirm password: ");
      new AdminProvisioner(new UserDAO(DatabaseConnection::openOwner))
          .create(username, password, confirmation);
      console.printf("Administrator account created for %s.%n", username.strip());
      return 0;
    } catch (Exception exception) {
      System.err.println("Admin creation failed: " + exception.getMessage());
      return 1;
    } finally {
      if (password != null) Arrays.fill(password, '\0');
      if (confirmation != null) Arrays.fill(confirmation, '\0');
      DatabaseConnection.shutdown();
    }
  }
}

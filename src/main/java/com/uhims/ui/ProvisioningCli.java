package com.uhims.ui;

import com.uhims.config.DatabaseConnection;
import com.uhims.dao.UserProvisioningDAO;
import com.uhims.service.UserProvisioner;
import java.io.Console;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

/** Interactive owner-only command line for managing per-user PostgreSQL logins. */
final class ProvisioningCli {
  private static final String PASSWORD_ALPHABET =
      "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%&*+-_=";
  private static final SecureRandom RANDOM = new SecureRandom();

  private ProvisioningCli() {}

  static int run(String[] args, Console console) {
    if (console == null) {
      System.err.println("User provisioning requires an interactive terminal.");
      return 2;
    }
    try {
      return run(
          parse(args),
          console,
          new UserProvisioner(new UserProvisioningDAO(DatabaseConnection::openOwner)));
    } catch (IllegalArgumentException exception) {
      System.err.println(exception.getMessage());
      System.err.println(usage());
      return 2;
    } catch (SQLException exception) {
      if ("42710".equals(exception.getSQLState())) {
        System.err.println("Provisioning failed: that database login already exists.");
      } else {
        System.err.println("Provisioning failed: " + exception.getMessage());
      }
      return 1;
    } catch (Exception exception) {
      System.err.println("Provisioning failed: " + exception.getMessage());
      return 1;
    } finally {
      DatabaseConnection.shutdown();
    }
  }

  static Command parse(String[] args) {
    if (args == null || args.length == 0)
      throw new IllegalArgumentException("A command is required.");
    return switch (args[0]) {
      case "--list-users" -> {
        requireLength(args, 1);
        yield new Command(Action.LIST, null, null, false, false);
      }
      case "--disable-user" -> {
        requireLength(args, 2);
        UserProvisioner.validateUsername(args[1]);
        yield new Command(Action.DISABLE, args[1], null, false, false);
      }
      case "--reset-password" -> parseReset(args);
      case "--create-user" -> parseCreate(args);
      case "--create-admin" -> parseDeprecatedAdmin(args);
      default -> throw new IllegalArgumentException("Unknown provisioning command: " + args[0]);
    };
  }

  private static Command parseCreate(String[] args) {
    if ((args.length != 4 && args.length != 5) || !"--role".equals(args[2])) {
      throw new IllegalArgumentException(
          "Use --create-user <name> --role analyst|admin [--generate-password].");
    }
    boolean generate = args.length == 5 && "--generate-password".equals(args[4]);
    if (args.length == 5 && !generate)
      throw new IllegalArgumentException("Unknown create-user option.");
    UserProvisioner.Role role = UserProvisioner.Role.parse(args[3]);
    UserProvisioner.validateUsername(args[1]);
    return new Command(Action.CREATE, args[1], role.databaseValue(), generate, false);
  }

  private static Command parseReset(String[] args) {
    if (args.length != 2 && args.length != 3) {
      throw new IllegalArgumentException("Use --reset-password <name> [--generate-password].");
    }
    boolean generate = args.length == 3 && "--generate-password".equals(args[2]);
    if (args.length == 3 && !generate)
      throw new IllegalArgumentException("Unknown reset-password option.");
    UserProvisioner.validateUsername(args[1]);
    return new Command(Action.RESET_PASSWORD, args[1], null, generate, false);
  }

  private static Command parseDeprecatedAdmin(String[] args) {
    if (args.length > 3)
      throw new IllegalArgumentException("Use --create-admin [name] [--generate-password].");
    String username = null;
    boolean generate = false;
    for (int index = 1; index < args.length; index++) {
      if ("--generate-password".equals(args[index])) {
        if (generate) throw new IllegalArgumentException("Duplicate --generate-password option.");
        generate = true;
      } else if (username == null) {
        username = args[index];
      } else {
        throw new IllegalArgumentException("Use --create-admin [name] [--generate-password].");
      }
    }
    if (username != null) UserProvisioner.validateUsername(username);
    return new Command(Action.CREATE, username, "admin", generate, true);
  }

  private static int run(Command command, Console console, UserProvisioner provisioner)
      throws SQLException {
    if (command.deprecatedAlias()) {
      console.printf("Deprecated alias: use --create-user <name> --role admin.%n");
    }
    if (command.action() == Action.LIST) {
      List<UserProvisioner.Account> accounts = provisioner.listUsers();
      console.printf("%-32s %-9s %s%n", "USERNAME", "ROLE", "LOGIN");
      for (UserProvisioner.Account account : accounts) {
        console.printf(
            "%-32s %-9s %s%n",
            account.username(), account.role(), account.loginEnabled() ? "enabled" : "disabled");
      }
      console.printf("%d database logins.%n", accounts.size());
      return 0;
    }

    String username = command.username();
    if (username == null) username = console.readLine("Administrator username: ");
    UserProvisioner.validateUsername(username);
    if (command.action() == Action.DISABLE) {
      provisioner.disableUser(username);
      console.printf("Disabled database login for %s.%n", username);
      return 0;
    }

    char[] password = null;
    char[] confirmation = null;
    try {
      if (command.generatePassword()) {
        password = generatePassword();
        confirmation = password.clone();
      } else {
        password = console.readPassword("New password (12+ printable ASCII characters): ");
        confirmation = console.readPassword("Confirm password: ");
      }
      if (command.action() == Action.CREATE) {
        provisioner.createUser(
            username, UserProvisioner.Role.parse(command.role()), password, confirmation);
        console.printf("Created %s database login with the %s role.%n", username, command.role());
      } else {
        provisioner.resetPassword(username, password, confirmation);
        console.printf("Reset password for %s.%n", username);
      }
      if (command.generatePassword()) {
        console.writer().print("Generated password (shown once; save it securely): ");
        console.writer().println(password);
        console.flush();
      }
      return 0;
    } finally {
      if (password != null) Arrays.fill(password, '\0');
      if (confirmation != null) Arrays.fill(confirmation, '\0');
    }
  }

  private static char[] generatePassword() {
    char[] password = new char[24];
    for (int index = 0; index < password.length; index++) {
      password[index] = PASSWORD_ALPHABET.charAt(RANDOM.nextInt(PASSWORD_ALPHABET.length()));
    }
    return password;
  }

  private static void requireLength(String[] args, int expected) {
    if (args.length != expected)
      throw new IllegalArgumentException("Unexpected command arguments.");
  }

  private static String usage() {
    return "Commands: --create-user <name> --role analyst|admin [--generate-password], "
        + "--disable-user <name>, --reset-password <name> [--generate-password], --list-users.";
  }

  enum Action {
    CREATE,
    DISABLE,
    RESET_PASSWORD,
    LIST
  }

  record Command(
      Action action,
      String username,
      String role,
      boolean generatePassword,
      boolean deprecatedAlias) {}
}

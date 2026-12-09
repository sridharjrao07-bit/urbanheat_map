package com.uhims.dao;

import com.uhims.service.UserProvisioner;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Calls the restricted uhims_api provisioning functions using owner credentials only. */
public final class UserProvisioningDAO implements UserProvisioner.Store {
  private final ConnectionProvider connectionProvider;

  public UserProvisioningDAO(ConnectionProvider connectionProvider) {
    this.connectionProvider = Objects.requireNonNull(connectionProvider);
  }

  @Override
  public void createUser(String username, UserProvisioner.Role role, String scramVerifier)
      throws SQLException {
    call("SELECT uhims_api.create_user(?, ?, ?)", username, role.databaseValue(), scramVerifier);
  }

  @Override
  public void disableUser(String username) throws SQLException {
    call("SELECT uhims_api.disable_user(?)", username);
  }

  @Override
  public void resetPassword(String username, String scramVerifier) throws SQLException {
    call("SELECT uhims_api.reset_password(?, ?)", username, scramVerifier);
  }

  @Override
  public List<UserProvisioner.Account> listUsers() throws SQLException {
    String sql =
        "SELECT substring(rolname FROM 3), "
            + "CASE WHEN pg_has_role(rolname, 'uhims_admin', 'MEMBER') THEN 'admin' "
            + "WHEN pg_has_role(rolname, 'uhims_analyst', 'MEMBER') THEN 'analyst' "
            + "ELSE 'unknown' END, rolcanlogin "
            + "FROM pg_roles WHERE rolname ~ '^u_[a-z][a-z0-9_]{2,31}$' ORDER BY rolname";
    List<UserProvisioner.Account> accounts = new ArrayList<>();
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql);
        ResultSet result = statement.executeQuery()) {
      while (result.next()) {
        accounts.add(
            new UserProvisioner.Account(
                result.getString(1), result.getString(2), result.getBoolean(3)));
      }
    }
    return List.copyOf(accounts);
  }

  private void call(String sql, String... parameters) throws SQLException {
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setString(index + 1, parameters[index]);
      }
      try (ResultSet result = statement.executeQuery()) {
        if (!result.next()) throw new SQLException("Provisioning function returned no result");
      }
    }
  }
}

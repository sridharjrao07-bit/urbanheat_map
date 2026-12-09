package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.uhims.service.UserProvisioner;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class UserProvisioningDAOTest {
  @Test
  void passesUsernameRoleAndVerifierAsBoundFunctionArguments() throws Exception {
    AtomicReference<String> sql = new AtomicReference<>();
    Map<Integer, String> bound = new HashMap<>();
    Connection connection = connection(sql, bound);
    String verifier = "SCRAM-SHA-256$4096:saltsalt$storedkey:serverkey";

    new UserProvisioningDAO(() -> connection)
        .createUser("safe_name", UserProvisioner.Role.ADMIN, verifier);

    assertEquals("SELECT uhims_api.create_user(?, ?, ?)", sql.get());
    assertEquals(Map.of(1, "safe_name", 2, "admin", 3, verifier), bound);
    assertFalse(sql.get().contains("safe_name"));
    assertFalse(sql.get().contains(verifier));
  }

  @Test
  void bindsDisableAndPasswordResetArguments() throws Exception {
    AtomicReference<String> sql = new AtomicReference<>();
    Map<Integer, String> bound = new HashMap<>();
    UserProvisioningDAO dao = new UserProvisioningDAO(() -> connection(sql, bound));

    dao.disableUser("safe_name");
    assertEquals("SELECT uhims_api.disable_user(?)", sql.get());
    assertEquals(Map.of(1, "safe_name"), bound);
    bound.clear();
    dao.resetPassword("safe_name", "opaque-verifier");
    assertEquals("SELECT uhims_api.reset_password(?, ?)", sql.get());
    assertEquals(Map.of(1, "safe_name", 2, "opaque-verifier"), bound);
  }

  private Connection connection(AtomicReference<String> sql, Map<Integer, String> bound) {
    return (Connection)
        Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class<?>[] {Connection.class},
            (proxy, method, arguments) -> {
              if ("prepareStatement".equals(method.getName())) {
                sql.set((String) arguments[0]);
                return statement(bound);
              }
              return null;
            });
  }

  private PreparedStatement statement(Map<Integer, String> bound) {
    ResultSet resultSet =
        (ResultSet)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {ResultSet.class},
                (proxy, method, arguments) -> "next".equals(method.getName()));
    return (PreparedStatement)
        Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class<?>[] {PreparedStatement.class},
            (proxy, method, arguments) -> {
              if ("setString".equals(method.getName())) {
                bound.put((Integer) arguments[0], (String) arguments[1]);
              }
              if ("executeQuery".equals(method.getName())) return resultSet;
              return null;
            });
  }
}

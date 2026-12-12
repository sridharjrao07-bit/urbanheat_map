package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RoleConnectionProviderTest {
  @Test
  void closeResetsApiRoleBeforeReturningConnectionToPool() throws Exception {
    List<String> calls = new ArrayList<>();
    Connection physical =
        (Connection)
            Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                (proxy, method, args) -> {
                  if ("getAutoCommit".equals(method.getName())) return true;
                  if ("createStatement".equals(method.getName())) {
                    return Proxy.newProxyInstance(
                        Statement.class.getClassLoader(),
                        new Class<?>[] {Statement.class},
                        (statementProxy, statementMethod, statementArgs) -> {
                          if ("execute".equals(statementMethod.getName())) {
                            calls.add("execute:" + statementArgs[0]);
                          } else {
                            calls.add("statement." + statementMethod.getName());
                          }
                          if (statementMethod.getReturnType() == boolean.class) return false;
                          if (statementMethod.getReturnType() == int.class) return 0;
                          return null;
                        });
                  }
                  calls.add("connection." + method.getName());
                  return null;
                });

    ConnectionProvider.resetOnClose(physical).close();

    assertTrue(calls.contains("execute:RESET uhims.api_role"), calls.toString());
    assertEquals("connection.close", calls.get(calls.size() - 1), calls.toString());
    int resetIndex = calls.indexOf("execute:RESET uhims.api_role");
    int closeIndex = calls.indexOf("connection.close");
    assertTrue(resetIndex < closeIndex, "RESET must precede close: " + calls);
  }

  @Test
  void closeFinishesResetAfterRollingBackAnOpenTransaction() throws Exception {
    List<String> calls = new ArrayList<>();
    boolean[] autoCommit = {false};
    Connection physical =
        (Connection)
            Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                (proxy, method, args) -> {
                  if ("getAutoCommit".equals(method.getName())) return autoCommit[0];
                  if ("rollback".equals(method.getName())) {
                    calls.add("rollback");
                    return null;
                  }
                  if ("setAutoCommit".equals(method.getName())) {
                    autoCommit[0] = (boolean) args[0];
                    calls.add("setAutoCommit:" + autoCommit[0]);
                    return null;
                  }
                  if ("createStatement".equals(method.getName())) {
                    return Proxy.newProxyInstance(
                        Statement.class.getClassLoader(),
                        new Class<?>[] {Statement.class},
                        (statementProxy, statementMethod, statementArgs) -> {
                          if ("execute".equals(statementMethod.getName())) {
                            calls.add("execute:" + statementArgs[0]);
                          }
                          if (statementMethod.getReturnType() == boolean.class) return false;
                          if (statementMethod.getReturnType() == int.class) return 0;
                          return null;
                        });
                  }
                  calls.add("connection." + method.getName());
                  return null;
                });

    ConnectionProvider.resetOnClose(physical).close();

    assertTrue(calls.indexOf("rollback") < calls.indexOf("execute:RESET uhims.api_role"));
    assertTrue(calls.indexOf("setAutoCommit:true") < calls.indexOf("execute:RESET uhims.api_role"));
    assertEquals("connection.close", calls.get(calls.size() - 1));
  }

  @Test
  void invalidRoleIsRejectedBeforeOpeningConnection() {
    try {
      ConnectionProvider.forRole("superuser");
      throw new AssertionError("Expected invalid role to be rejected");
    } catch (IllegalArgumentException expected) {
      assertTrue(expected.getMessage().contains("admin or analyst"));
    }
  }
}

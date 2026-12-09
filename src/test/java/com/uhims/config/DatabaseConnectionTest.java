package com.uhims.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class DatabaseConnectionTest {
  @Test
  void expandsOwnerRoleInItsDedicatedPoolerUsernameTemplate() {
    assertEquals(
        "postgres.projectref",
        DatabaseConnection.ownerUsername(null, "{role}.projectref", "postgres"));
  }

  @Test
  void explicitOwnerUsernameTakesPrecedenceOverTemplate() {
    assertEquals(
        "local_owner", DatabaseConnection.ownerUsername("local_owner", "{role}.ref", "postgres"));
  }

  @Test
  void rejectsOwnerTemplateWithoutRolePlaceholder() {
    assertThrows(
        IllegalArgumentException.class,
        () -> DatabaseConnection.ownerUsername(null, "postgres.projectref", "postgres"));
  }

  @Test
  void identifiesTransactionPoolerPortForOwnerConnections() {
    assertEquals(
        true,
        DatabaseConnection.usesTransactionPooler("jdbc:postgresql://pooler.example:6543/postgres"));
    assertEquals(
        false,
        DatabaseConnection.usesTransactionPooler("jdbc:postgresql://pooler.example:5432/postgres"));
  }
}

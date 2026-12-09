package com.uhims.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class ScramVerifierTest {
  @Test
  void matchesRfc7677CredentialSaltAndIterationVector() {
    String verifier =
        ScramVerifier.createVerifier(
            "pencil".toCharArray(), Base64.getDecoder().decode("W22ZaJ0SNY7soEsUEjb6gQ=="), 4096);

    assertEquals(
        "SCRAM-SHA-256$4096:W22ZaJ0SNY7soEsUEjb6gQ==$"
            + "WG5d8oPm3OtcPnkdi4Uo7BkeZkBFzpcXkuLmtbsT4qY=:"
            + "wfPLwcE6nTWhTAmQ7tl2KeoiWGPlZqQxSrmfPwDl2dU=",
        verifier);
  }

  @Test
  void generatesPostgresCompatibleVerifierWithFreshSalt() {
    String first = ScramVerifier.createVerifier("per-run-secret".toCharArray());
    String second = ScramVerifier.createVerifier("per-run-secret".toCharArray());

    org.junit.jupiter.api.Assertions.assertTrue(first.startsWith("SCRAM-SHA-256$4096:"));
    org.junit.jupiter.api.Assertions.assertNotEquals(first, second);
    org.junit.jupiter.api.Assertions.assertFalse(first.contains("per-run-secret"));
    org.junit.jupiter.api.Assertions.assertTrue(
        first.getBytes(StandardCharsets.UTF_8).length < 200);
  }
}

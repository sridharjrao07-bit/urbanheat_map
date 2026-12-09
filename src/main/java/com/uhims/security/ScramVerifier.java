package com.uhims.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Generates PostgreSQL SCRAM-SHA-256 password verifiers without printing passwords. */
public final class ScramVerifier {
  private static final int ITERATIONS = 4096;
  private static final int SALT_BYTES = 16;
  private static final int KEY_BITS = 256;
  private static final SecureRandom RANDOM = new SecureRandom();

  private ScramVerifier() {}

  /** Generates a verifier using a fresh random salt and PostgreSQL's SCRAM iteration count. */
  public static String createVerifier(char[] password) {
    validatePassword(password);
    byte[] salt = new byte[SALT_BYTES];
    RANDOM.nextBytes(salt);
    return createVerifier(password, salt, ITERATIONS);
  }

  static String createVerifier(char[] password, byte[] salt, int iterations) {
    if (password == null || salt == null || salt.length == 0 || iterations < 1) {
      throw new IllegalArgumentException(
          "Password, salt, and positive iteration count are required");
    }
    PBEKeySpec keySpec = new PBEKeySpec(password, salt, iterations, KEY_BITS);
    try {
      byte[] saltedPassword =
          SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(keySpec).getEncoded();
      byte[] clientKey = hmac(saltedPassword, "Client Key");
      byte[] storedKey = digest(clientKey);
      byte[] serverKey = hmac(saltedPassword, "Server Key");
      Base64.Encoder encoder = Base64.getEncoder();
      return "SCRAM-SHA-256$"
          + iterations
          + ":"
          + encoder.encodeToString(salt)
          + "$"
          + encoder.encodeToString(storedKey)
          + ":"
          + encoder.encodeToString(serverKey);
    } catch (GeneralSecurityException exception) {
      throw new IllegalStateException("SCRAM-SHA-256 is unavailable in this JDK", exception);
    } finally {
      keySpec.clearPassword();
    }
  }

  private static void validatePassword(char[] password) {
    if (password == null || password.length < 12) {
      throw new IllegalArgumentException("Password must be at least 12 characters");
    }
    for (char character : password) {
      if (character < 0x21 || character > 0x7e) {
        throw new IllegalArgumentException("Password must use printable ASCII characters");
      }
    }
  }

  private static byte[] hmac(byte[] key, String message) throws GeneralSecurityException {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(key, "HmacSHA256"));
    return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
  }

  private static byte[] digest(byte[] input) throws GeneralSecurityException {
    return java.security.MessageDigest.getInstance("SHA-256").digest(input);
  }

  /** Reads a unique password from the environment or a no-echo terminal prompt. */
  public static void main(String[] args) {
    if (args.length != 0) {
      throw new IllegalArgumentException(
          "This utility accepts its password from the environment only");
    }
    String value = System.getenv("UHIMS_SPIKE_PASSWORD");
    char[] password;
    if (value == null) {
      java.io.Console console = System.console();
      if (console == null) {
        throw new IllegalArgumentException(
            "Set UHIMS_SPIKE_PASSWORD or run this utility from an interactive terminal");
      }
      password = console.readPassword("Unique 12+ character staging password: ");
    } else {
      password = value.toCharArray();
    }
    try {
      System.out.println(createVerifier(password));
    } finally {
      java.util.Arrays.fill(password, '\0');
    }
  }
}

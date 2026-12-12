package com.uhims.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.dao.UserDAO;
import com.uhims.model.User;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

class AuthServiceTest {
  @Test
  void unknownUserStillRunsPasswordCheckAndDoesNotRetainStaleAttemptEntries() throws Exception {
    AtomicInteger lookups = new AtomicInteger();
    AtomicInteger passwordChecks = new AtomicInteger();
    MutableClock clock = new MutableClock();
    UserDAO users =
        new UserDAO() {
          @Override
          public Optional<User> find(String username) {
            lookups.incrementAndGet();
            return Optional.empty();
          }
        };
    AuthService auth =
        new AuthService(
            users,
            clock,
            10,
            (password, hash) -> {
              passwordChecks.incrementAndGet();
              assertTrue(hash.startsWith("$2a$"));
              return false;
            });

    assertTrue(auth.authenticate("missing-user", "guess").isEmpty());
    assertEquals(1, lookups.get());
    assertEquals(1, passwordChecks.get());
    assertEquals(1, auth.trackedAttemptCount());

    clock.advance(Duration.ofMinutes(16));
    assertTrue(auth.authenticate("another-user", "guess").isEmpty());
    assertEquals(1, auth.trackedAttemptCount());
  }

  @Test
  void attemptMapEvictsOldestAccountWhenCapacityIsReached() throws Exception {
    MutableClock clock = new MutableClock();
    AuthService auth =
        new AuthService(
            new UserDAO() {
              @Override
              public Optional<User> find(String username) {
                return Optional.empty();
              }
            },
            clock,
            2,
            (password, hash) -> false);

    assertTrue(auth.authenticate("first", "guess").isEmpty());
    clock.advance(Duration.ofSeconds(1));
    assertTrue(auth.authenticate("second", "guess").isEmpty());
    clock.advance(Duration.ofSeconds(1));
    assertTrue(auth.authenticate("third", "guess").isEmpty());

    assertEquals(2, auth.trackedAttemptCount());
  }

  @Test
  void analystCanAuthenticateAndFailedAttemptsAreThrottled() throws Exception {
    String hash = BCrypt.hashpw("correct horse", BCrypt.gensalt(4));
    User analyst = new User(4, "reader", "analyst", hash);
    UserDAO users =
        new UserDAO() {
          @Override
          public Optional<User> find(String username) {
            return "reader".equals(username) ? Optional.of(analyst) : Optional.empty();
          }
        };
    AuthService auth = new AuthService(users);

    assertEquals("analyst", auth.authenticate("reader", "correct horse").orElseThrow().role());
    for (int attempt = 0; attempt < 5; attempt++) {
      assertTrue(auth.authenticate("reader", "wrong").isEmpty());
    }
    assertTrue(auth.authenticate("reader", "correct horse").isEmpty());
  }

  @Test
  void concurrentGuessesCannotPassThePerAccountLockoutThreshold() throws Exception {
    AtomicInteger passwordChecks = new AtomicInteger();
    User account = new User(9, "reader", "analyst", "unused-hash");
    UserDAO users =
        new UserDAO() {
          @Override
          public Optional<User> find(String username) {
            return Optional.of(account);
          }
        };
    AuthService auth =
        new AuthService(
            users,
            new MutableClock(),
            10,
            (password, hash) -> {
              passwordChecks.incrementAndGet();
              return false;
            });
    var executor = java.util.concurrent.Executors.newFixedThreadPool(12);
    var start = new java.util.concurrent.CountDownLatch(1);
    try {
      var attempts =
          java.util.stream.IntStream.range(0, 12)
              .mapToObj(
                  ignored ->
                      executor.submit(
                          () -> {
                            start.await();
                            return auth.authenticate("reader", "wrong");
                          }))
              .toList();
      start.countDown();
      for (var attempt : attempts) assertTrue(attempt.get().isEmpty());
      assertEquals(5, passwordChecks.get());
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void acceptsPythonAndNodeBcryptPrefixes() throws Exception {
    String hash = BCrypt.hashpw("shared password", BCrypt.gensalt(4));
    for (String prefix : new String[] {"$2b$", "$2y$"}) {
      String compatibleHash = prefix + hash.substring(4);
      User admin = new User(5, "admin", "admin", compatibleHash);
      AuthService auth =
          new AuthService(
              new UserDAO() {
                @Override
                public Optional<User> find(String username) {
                  return Optional.of(admin);
                }
              });
      assertTrue(auth.authenticate("admin", "shared password").isPresent());
    }
  }

  @Test
  void requireAdminRejectsAnalystAndNull() {
    AuthService auth = new AuthService(new UserDAO());
    assertThrows(
        IllegalStateException.class,
        () -> auth.requireAdmin(new User(1, "reader", "analyst", "hash")));
    assertThrows(IllegalStateException.class, () -> auth.requireAdmin(null));
  }

  @Test
  void requireAdminAllowsAdmin() {
    AuthService auth = new AuthService(new UserDAO());
    auth.requireAdmin(new User(1, "admin", "admin", "hash"));
  }

  @Test
  void lockoutBacksOffExponentiallyAndRemoteAddressesAreIndependent() throws Exception {
    String hash = BCrypt.hashpw("correct horse", BCrypt.gensalt(4));
    User admin = new User(5, "admin", "admin", hash);
    UserDAO users =
        new UserDAO() {
          @Override
          public Optional<User> find(String username) {
            return Optional.of(admin);
          }
        };
    MutableClock clock = new MutableClock();
    AtomicBoolean allowPassword = new AtomicBoolean();
    AuthService auth =
        new AuthService(users, clock, 10, (password, hashValue) -> allowPassword.get());

    for (int attempt = 0; attempt < 5; attempt++) {
      assertTrue(auth.authenticate("admin", "wrong", "10.0.0.1").isEmpty());
    }
    assertTrue(auth.authenticate("admin", "wrong", "10.0.0.2").isEmpty());
    assertEquals(
        2, auth.trackedAttemptCount(), "Throttling is scoped per account and remote address");

    clock.advance(Duration.ofSeconds(61));
    for (int attempt = 0; attempt < 5; attempt++) {
      assertTrue(auth.authenticate("admin", "wrong", "10.0.0.1").isEmpty());
    }
    clock.advance(Duration.ofSeconds(119));
    assertTrue(
        auth.authenticate("admin", "correct horse", "10.0.0.1").isEmpty(),
        "The second lockout must last longer than the initial one-minute lockout");

    allowPassword.set(true);
    clock.advance(Duration.ofSeconds(2));
    assertEquals(
        "admin", auth.authenticate("admin", "correct horse", "10.0.0.1").orElseThrow().role());
  }

  private static final class MutableClock extends java.time.Clock {
    private final AtomicLong currentMillis = new AtomicLong(1_000_000);

    private void advance(Duration duration) {
      currentMillis.addAndGet(duration.toMillis());
    }

    @Override
    public ZoneId getZone() {
      return ZoneId.of("UTC");
    }

    @Override
    public java.time.Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return Instant.ofEpochMilli(millis());
    }

    @Override
    public long millis() {
      return currentMillis.get();
    }
  }
}

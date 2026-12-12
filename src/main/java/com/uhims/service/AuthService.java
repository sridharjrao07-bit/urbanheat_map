package com.uhims.service;

import com.uhims.dao.UserDAO;
import com.uhims.model.User;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.mindrot.jbcrypt.BCrypt;

/** Authentication and bounded, process-local throttling for this trusted-workstation app. */
public class AuthService {
  private static final int MAX_FAILURES = 5;
  private static final int MAX_TRACKED_ACCOUNTS = 10_000;
  private static final long BASE_LOCK_MILLIS = Duration.ofMinutes(1).toMillis();
  private static final long MAX_LOCK_MILLIS = Duration.ofMinutes(15).toMillis();
  private static final long STALE_MILLIS = Duration.ofMinutes(15).toMillis();
  private static final String DUMMY_PASSWORD_HASH =
      BCrypt.hashpw("unknown-account-password", BCrypt.gensalt(12));

  private final UserDAO dao;
  private final Clock clock;
  private final int maximumTrackedAccounts;
  private final PasswordChecker passwordChecker;
  private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();
  private final Object attemptsLock = new Object();

  public AuthService(UserDAO dao) {
    this(dao, Clock.systemUTC(), MAX_TRACKED_ACCOUNTS, AuthService::checkBcryptPassword);
  }

  AuthService(
      UserDAO dao, Clock clock, int maximumTrackedAccounts, PasswordChecker passwordChecker) {
    if (maximumTrackedAccounts < 1) throw new IllegalArgumentException("Capacity must be positive");
    this.dao = java.util.Objects.requireNonNull(dao);
    this.clock = java.util.Objects.requireNonNull(clock);
    this.maximumTrackedAccounts = maximumTrackedAccounts;
    this.passwordChecker = java.util.Objects.requireNonNull(passwordChecker);
  }

  public Optional<User> authenticate(String username, String password) throws SQLException {
    return authenticate(username, password, "local");
  }

  /** Authenticates with throttling scoped by both account and remote address. */
  public Optional<User> authenticate(String username, String password, String remoteAddress)
      throws SQLException {
    String normalizedUsername = username == null ? "" : username.strip();
    String normalizedRemote =
        remoteAddress == null || remoteAddress.isBlank() ? "unknown" : remoteAddress;
    String key = normalizedUsername.toLowerCase(Locale.ROOT) + "|" + normalizedRemote;
    long now = clock.millis();
    Attempts state = attemptState(key, now);
    // Keep lookup, password verification, and failure accounting in one per-account critical
    // section. Otherwise concurrent guesses can all pass the initial lockout check before one
    // of them records the fifth failure.
    synchronized (state) {
      long attemptTime = clock.millis();
      if (state.blockedUntil > attemptTime) return Optional.empty();
      if (state.blockedUntil > 0) {
        state.failures = 0;
        state.blockedUntil = 0;
      }
      state.lastActivity = attemptTime;

      Optional<User> account = dao.find(normalizedUsername);
      String passwordHash =
          account
              .map(User::passwordHash)
              .filter(java.util.Objects::nonNull)
              .orElse(DUMMY_PASSWORD_HASH);
      boolean passwordMatches =
          passwordChecker.matches(password == null ? "" : password, passwordHash);
      boolean authorizedRole =
          account
              .map(User::role)
              .filter(role -> "admin".equals(role) || "analyst".equals(role))
              .isPresent();

      if (account.isPresent() && authorizedRole && passwordMatches) {
        attempts.remove(key, state);
        return account;
      }

      state.lastActivity = clock.millis();
      if (++state.failures >= MAX_FAILURES) {
        state.lockoutCount++;
        long backoff =
            Math.min(
                MAX_LOCK_MILLIS, BASE_LOCK_MILLIS * (1L << Math.min(7, state.lockoutCount - 1)));
        state.blockedUntil = state.lastActivity + backoff;
      }
      return Optional.empty();
    }
  }

  private Attempts attemptState(String key, long now) {
    synchronized (attemptsLock) {
      attempts.entrySet().removeIf(entry -> now - entry.getValue().lastActivity >= STALE_MILLIS);
      Attempts state = attempts.get(key);
      if (state != null) return state;
      if (attempts.size() >= maximumTrackedAccounts) {
        attempts.entrySet().stream()
            .min(Comparator.comparingLong(entry -> entry.getValue().lastActivity))
            .ifPresent(entry -> attempts.remove(entry.getKey(), entry.getValue()));
      }
      Attempts newState = new Attempts(now);
      attempts.put(key, newState);
      return newState;
    }
  }

  /** Rejects any mutating operation requested by a non-admin (read-only / analyst) account. */
  public void requireAdmin(User user) {
    if (user == null || !"admin".equals(user.role())) {
      throw new IllegalStateException("Admin role required; analyst accounts are read-only");
    }
  }

  int trackedAttemptCount() {
    return attempts.size();
  }

  private static boolean checkBcryptPassword(String password, String hash) {
    String normalized =
        hash.startsWith("$2b$") || hash.startsWith("$2y$") ? "$2a$" + hash.substring(4) : hash;
    try {
      return BCrypt.checkpw(password, normalized);
    } catch (IllegalArgumentException malformedHash) {
      return BCrypt.checkpw(password, DUMMY_PASSWORD_HASH);
    }
  }

  @FunctionalInterface
  interface PasswordChecker {
    boolean matches(String password, String hash);
  }

  private static final class Attempts {
    private int failures;
    private int lockoutCount;
    private long blockedUntil;
    private volatile long lastActivity;

    private Attempts(long lastActivity) {
      this.lastActivity = lastActivity;
    }
  }
}

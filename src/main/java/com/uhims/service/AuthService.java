package com.uhims.service;

import com.uhims.dao.UserDAO;
import com.uhims.model.User;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.mindrot.jbcrypt.BCrypt;

/** Authentication and process-local per-account throttling for this trusted-workstation app. */
public class AuthService {
  private static final int MAX_FAILURES = 5;
  private static final long LOCK_MILLIS = Duration.ofMinutes(1).toMillis();
  private final UserDAO dao;
  private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();

  public AuthService(UserDAO dao) {
    this.dao = dao;
  }

  public Optional<User> authenticate(String username, String password) throws SQLException {
    String key = username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    Attempts state = attempts.computeIfAbsent(key, ignored -> new Attempts());
    synchronized (state) {
      long now = System.currentTimeMillis();
      if (state.blockedUntil > now) return Optional.empty();
      if (state.blockedUntil > 0) {
        state.failures = 0;
        state.blockedUntil = 0;
      }

      Optional<User> account = dao.find(username == null ? "" : username.strip());
      boolean valid =
          account
              .filter(user -> "admin".equals(user.role()) || "analyst".equals(user.role()))
              .filter(user -> checkPassword(password, user.passwordHash()))
              .isPresent();
      if (valid) {
        attempts.remove(key, state);
        return account;
      }
      if (++state.failures >= MAX_FAILURES) state.blockedUntil = now + LOCK_MILLIS;
      return Optional.empty();
    }
  }

  private boolean checkPassword(String password, String hash) {
    if (hash == null || hash.length() < 4) return false;
    String normalized =
        hash.startsWith("$2b$") || hash.startsWith("$2y$") ? "$2a$" + hash.substring(4) : hash;
    return BCrypt.checkpw(password == null ? "" : password, normalized);
  }

  private static final class Attempts {
    private int failures;
    private long blockedUntil;
  }
}

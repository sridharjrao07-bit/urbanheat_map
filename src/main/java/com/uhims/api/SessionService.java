package com.uhims.api;

import com.uhims.model.User;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe, process-local session store backed by HttpOnly cookies. No passwords are stored. */
public class SessionService {
  private static final long SESSION_TTL_MILLIS = 8 * 60 * 60 * 1000;
  private final Map<String, Session> sessions = new ConcurrentHashMap<>();

  public record Session(String sessionId, User user, Instant createdAt) {}

  public String create(User user) {
    String id = UUID.randomUUID().toString();
    sessions.put(id, new Session(id, user, Instant.now()));
    return id;
  }

  public Session get(String sessionId) {
    if (sessionId == null || sessionId.isBlank()) return null;
    Session session = sessions.get(sessionId);
    if (session == null) return null;
    if (Instant.now().isAfter(session.createdAt().plusMillis(SESSION_TTL_MILLIS))) {
      sessions.remove(sessionId);
      return null;
    }
    return session;
  }

  public void invalidate(String sessionId) {
    if (sessionId != null) sessions.remove(sessionId);
  }

  public int activeSessionCount() {
    return sessions.size();
  }
}

package com.uhims.api;

import com.uhims.model.User;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Thread-safe, bounded, process-local session store backed by HttpOnly cookies. */
public class SessionService {
  private static final long SESSION_TTL_MILLIS = 8 * 60 * 60 * 1000;
  private static final int MAX_SESSIONS = 1024;
  private static final long PURGE_INTERVAL_MILLIS = 5 * 60 * 1000;

  private final Map<String, Session> sessions = new ConcurrentHashMap<>();
  private final Map<String, Long> creationSequence = new ConcurrentHashMap<>();
  private final java.util.concurrent.atomic.AtomicLong nextSequence =
      new java.util.concurrent.atomic.AtomicLong();
  private final Clock clock;
  private final long ttlMillis;
  private final int maxSessions;
  private final ScheduledExecutorService reaper;

  public record Session(String sessionId, User user, Instant createdAt) {}

  public SessionService() {
    this(Clock.systemUTC(), SESSION_TTL_MILLIS, MAX_SESSIONS, PURGE_INTERVAL_MILLIS, true);
  }

  SessionService(
      Clock clock, long ttlMillis, int maxSessions, long purgeIntervalMillis, boolean reaping) {
    this.clock = clock;
    this.ttlMillis = ttlMillis;
    this.maxSessions = maxSessions;
    if (reaping) {
      this.reaper =
          Executors.newSingleThreadScheduledExecutor(
              runnable -> {
                Thread thread = new Thread(runnable, "uhims-session-reaper");
                thread.setDaemon(true);
                return thread;
              });
      this.reaper.scheduleAtFixedRate(
          this::purgeExpired, purgeIntervalMillis, purgeIntervalMillis, TimeUnit.MILLISECONDS);
    } else {
      this.reaper = null;
    }
  }

  public String create(User user) {
    purgeExpired();
    if (sessions.size() >= maxSessions) evictOldest();
    String id = UUID.randomUUID().toString();
    sessions.put(id, new Session(id, user, clock.instant()));
    creationSequence.put(id, nextSequence.getAndIncrement());
    return id;
  }

  public Session get(String sessionId) {
    if (sessionId == null || sessionId.isBlank()) return null;
    Session session = sessions.get(sessionId);
    if (session == null) return null;
    if (clock.instant().isAfter(session.createdAt().plusMillis(ttlMillis))) {
      sessions.remove(sessionId);
      creationSequence.remove(sessionId);
      return null;
    }
    return session;
  }

  public void invalidate(String sessionId) {
    if (sessionId != null) {
      sessions.remove(sessionId);
      creationSequence.remove(sessionId);
    }
  }

  public int activeSessionCount() {
    return sessions.size();
  }

  void purgeExpired() {
    Instant now = clock.instant();
    sessions
        .entrySet()
        .removeIf(entry -> now.isAfter(entry.getValue().createdAt().plusMillis(ttlMillis)));
    creationSequence.keySet().retainAll(sessions.keySet());
  }

  private void evictOldest() {
    creationSequence.entrySet().stream()
        .min(Map.Entry.comparingByValue())
        .ifPresent(
            entry -> {
              sessions.remove(entry.getKey());
              creationSequence.remove(entry.getKey());
            });
  }

  public void shutdown() {
    if (reaper != null) reaper.shutdownNow();
  }
}

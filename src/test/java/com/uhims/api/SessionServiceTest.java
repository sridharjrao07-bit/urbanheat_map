package com.uhims.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.model.User;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class SessionServiceTest {
  @Test
  void createAndGetSession() {
    SessionService service = new SessionService();
    User user = new User(1, "demo_admin", "admin", null);
    String id = service.create(user);
    SessionService.Session session = service.get(id);
    assertNotNull(session);
    assertEquals("demo_admin", session.user().username());
    assertEquals("admin", session.user().role());
    assertTrue(session.createdAt().isBefore(Instant.now().plusSeconds(1)));
  }

  @Test
  void unknownSessionReturnsNull() {
    SessionService service = new SessionService();
    assertNull(service.get("does-not-exist"));
  }

  @Test
  void invalidateRemovesSession() {
    SessionService service = new SessionService();
    User user = new User(2, "field_analyst", "analyst", null);
    String id = service.create(user);
    assertNotNull(service.get(id));
    service.invalidate(id);
    assertNull(service.get(id));
  }

  @Test
  void sessionCountIsBoundedAndOldestIsEvicted() {
    SessionService service =
        new SessionService(java.time.Clock.systemUTC(), 60_000, 2, 60_000, false);
    User user = new User(1, "demo_admin", "admin", null);
    String first = service.create(user);
    service.create(user);
    service.create(user);
    assertEquals(2, service.activeSessionCount());
    assertNull(service.get(first), "The oldest session should be evicted at the cap");
  }

  @Test
  void purgeRemovesExpiredSessions() {
    class MutableClock extends java.time.Clock {
      private Instant now = Instant.parse("2026-01-01T00:00:00Z");

      @Override
      public java.time.ZoneId getZone() {
        return java.time.ZoneOffset.UTC;
      }

      @Override
      public java.time.Clock withZone(java.time.ZoneId zone) {
        return this;
      }

      @Override
      public Instant instant() {
        return now;
      }
    }
    MutableClock clock = new MutableClock();
    SessionService service = new SessionService(clock, 1000, 10, 60_000, false);
    String id = service.create(new User(1, "demo_admin", "admin", null));
    clock.now = clock.now.plusSeconds(2);
    service.purgeExpired();
    assertNull(service.get(id));
    assertEquals(0, service.activeSessionCount());
  }
}

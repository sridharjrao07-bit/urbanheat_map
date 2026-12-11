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
}

package com.uhims.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.dao.UserDAO;
import com.uhims.model.User;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

class AuthServiceTest {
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
}

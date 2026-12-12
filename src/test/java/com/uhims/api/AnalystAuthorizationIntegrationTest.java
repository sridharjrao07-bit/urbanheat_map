package com.uhims.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.model.User;
import com.uhims.service.AuthService;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End-to-end analyst authorization without requiring a live database. */
class AnalystAuthorizationIntegrationTest {
  @TempDir Path reports;

  private AppState state;
  private LocalApiServer server;
  private HttpClient client;
  private String base;

  @BeforeEach
  void start() throws Exception {
    state = new AppState(reports, false);
    AuthService authenticator =
        new AuthService(new com.uhims.dao.UserDAO()) {
          @Override
          public Optional<User> authenticate(
              String username, String password, String remoteAddress) {
            if ("analyst".equals(username) && "good-password".equals(password)) {
              return Optional.of(new User(2, "analyst", "analyst", null));
            }
            return Optional.empty();
          }
        };
    server = new LocalApiServer(state, new ApiController(state, authenticator));
    server.start(false);
    base = "http://127.0.0.1:" + state.serverPort();
    client = HttpClient.newHttpClient();
  }

  @AfterEach
  void stop() {
    if (state != null) state.shutdown();
  }

  @Test
  void analystLoginThenReadingMutationIsForbiddenBeforeAnyDatabaseWrite() throws Exception {
    HttpRequest login =
        HttpRequest.newBuilder(URI.create(base + "/api/auth/login"))
            .header("Content-Type", "application/json")
            .header(AppState.ROLE_HEADER, "1")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    "{\"username\":\"analyst\",\"password\":\"good-password\"}"))
            .build();
    HttpResponse<String> loginResponse = client.send(login, HttpResponse.BodyHandlers.ofString());
    assertEquals(200, loginResponse.statusCode(), loginResponse.body());
    String cookie = loginResponse.headers().firstValue("Set-Cookie").orElseThrow();
    assertTrue(cookie.contains("HttpOnly"));
    assertTrue(cookie.contains("SameSite=Strict"));
    String sessionId = cookie.split(";", 2)[0];

    HttpRequest mutation =
        HttpRequest.newBuilder(URI.create(base + "/api/readings"))
            .header("Content-Type", "application/json")
            .header(AppState.ROLE_HEADER, "1")
            .header("Cookie", sessionId)
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    "{\"locationId\":1,\"temperatureC\":25.0,\"recordedAt\":\"2026-01-01T08:00:00Z\",\"source\":\"Manual\"}"))
            .build();
    HttpResponse<String> response = client.send(mutation, HttpResponse.BodyHandlers.ofString());
    assertEquals(403, response.statusCode(), response.body());
    assertTrue(response.body().contains("Admin role required"));
  }

  @Test
  void staticAssetsRejectWrongHost() throws Exception {
    try (Socket socket = new Socket("127.0.0.1", state.serverPort())) {
      String request =
          "GET /ui/glass/index.html HTTP/1.1\r\n"
              + "Host: attacker.invalid\r\n"
              + "Connection: close\r\n\r\n";
      socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
      socket.getOutputStream().flush();
      String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      assertTrue(
          response.startsWith("HTTP/1.1 403"),
          response.substring(0, Math.min(120, response.length())));
    }
  }
}

package com.uhims.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Live HTTP security checks against the real embedded server (no database required). */
class ApiSecurityIntegrationTest {
  @TempDir Path reports;

  private AppState state;
  private LocalApiServer server;
  private HttpClient client;
  private String base;

  @BeforeEach
  void startServer() throws Exception {
    state = new AppState(reports, false);
    server = new LocalApiServer(state);
    server.start(false);
    base = "http://127.0.0.1:" + state.serverPort();
    client = HttpClient.newHttpClient();
  }

  @AfterEach
  void stopServer() {
    if (state != null) state.shutdown();
  }

  private HttpResponse<String> request(
      String method, String path, String body, boolean originHeader) throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json");
    if (originHeader) builder.header(AppState.ROLE_HEADER, "1");
    builder.method(
        method,
        body == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body));
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void mutationWithoutOriginHeaderIsRejected() throws Exception {
    HttpResponse<String> response = request("POST", "/api/auth/logout", "{}", false);
    assertEquals(403, response.statusCode());
    assertTrue(response.body().contains("Bad request origin"));
  }

  @Test
  void mutationWithOriginHeaderIsAccepted() throws Exception {
    HttpResponse<String> response = request("POST", "/api/auth/logout", "{}", true);
    assertEquals(200, response.statusCode());
  }

  @Test
  void malformedJsonReturnsStructured422() throws Exception {
    HttpResponse<String> response = request("POST", "/api/auth/login", "{not-json", true);
    assertEquals(422, response.statusCode());
    assertTrue(response.body().contains("invalid_request"));
    assertTrue(response.body().contains("Malformed request body"));
  }

  @Test
  void oversizedBodyReturns413() throws Exception {
    String body = "{\"username\":\"" + "x".repeat(1_000_100) + "\"}";
    HttpResponse<String> response = request("POST", "/api/auth/login", body, true);
    assertEquals(413, response.statusCode());
    assertTrue(response.body().contains("payload_too_large"));
  }

  @Test
  void classpathTraversalIsRejected() throws Exception {
    HttpResponse<String> response =
        request("GET", "/../db/migration/V1__baseline_schema.sql", null, false);
    assertEquals(404, response.statusCode());
    HttpResponse<String> nested =
        request("GET", "/map/../db/migration/V1__baseline_schema.sql", null, false);
    assertEquals(404, nested.statusCode());
  }

  @Test
  void staticResponsesIncludeSecurityHeaders() throws Exception {
    HttpResponse<String> response = request("GET", "/", null, false);
    assertEquals(200, response.statusCode());
    assertEquals("nosniff", response.headers().firstValue("X-Content-Type-Options").orElseThrow());
    assertEquals("no-referrer", response.headers().firstValue("Referrer-Policy").orElseThrow());
    assertNotNull(response.headers().firstValue("Content-Security-Policy").orElse(null));
  }

  @Test
  void sessionPayloadDoesNotExposeSessionId() throws Exception {
    HttpResponse<String> response = request("GET", "/api/session", null, false);
    assertEquals(200, response.statusCode());
    assertTrue(!response.body().contains("sessionId"));
  }

  @Test
  void sessionCookieUsesHttpOnlyAndSameSiteStrict() {
    String cookie = ApiController.sessionCookie("opaque-session-token");
    assertTrue(cookie.contains("Path=/"));
    assertTrue(cookie.contains("HttpOnly"));
    assertTrue(cookie.contains("SameSite=Strict"));
    assertTrue(cookie.contains("Max-Age=28800"));
  }

  @Test
  void utf8BodyIsHandledWithoutError() throws Exception {
    String body =
        new String(
            "{\"username\":\"démo\",\"password\":\"x\"}".getBytes(StandardCharsets.UTF_8),
            StandardCharsets.UTF_8);
    HttpResponse<String> response = request("POST", "/api/auth/login", body, true);
    assertTrue(response.statusCode() == 401 || response.statusCode() == 503);
  }
}

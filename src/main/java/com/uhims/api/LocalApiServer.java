package com.uhims.api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.uhims.config.DatabaseConnection;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/** Embedded localhost-only JSON + static asset server, bound to 127.0.0.1 on an ephemeral port. */
public class LocalApiServer {
  private final AppState appState;
  private final ApiController controller;
  private HttpServer server;
  private ExecutorService requestExecutor;

  public LocalApiServer(AppState appState) {
    this(appState, new ApiController(appState));
  }

  LocalApiServer(AppState appState, ApiController controller) {
    this.appState = appState;
    this.controller = controller;
  }

  public void start() throws IOException {
    start(true);
  }

  public void start(boolean checkDatabase) throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = server.getAddress().getPort();

    server.createContext("/api", exchange -> controller.handle(exchange));
    server.createContext("/map", this::serveMapAsset);
    server.createContext("/", this::serveFrontend);

    ThreadFactory requestThreads =
        task -> {
          Thread thread = new Thread(task, "uhims-local-api");
          thread.setDaemon(true);
          return thread;
        };
    requestExecutor = Executors.newFixedThreadPool(6, requestThreads);
    server.setExecutor(requestExecutor);
    server.start();
    appState.server(this, port);
    if (checkDatabase) {
      try (var connection = DatabaseConnection.open()) {
        appState.databaseAvailable(true);
      } catch (SQLException ignored) {
        appState.databaseAvailable(false);
      }
    }
    System.out.println("[UHIMS] Local API listening on http://127.0.0.1:" + port);
  }

  public void stop() {
    if (server != null) server.stop(0);
    if (requestExecutor != null) requestExecutor.shutdownNow();
  }

  /* ---------------------------------------------------------------- static assets */

  private void serveMapAsset(HttpExchange exchange) throws IOException {
    if (!loopbackHost(exchange)) {
      sendText(exchange, 403, "Bad request origin.");
      return;
    }
    String path = exchange.getRequestURI().normalize().getPath();
    if (!isSafeResource(path, "/map/")) {
      send404(exchange);
      return;
    }
    serveClasspathResource(exchange, path);
  }

  private void serveFrontend(HttpExchange exchange) throws IOException {
    if (!loopbackHost(exchange)) {
      sendText(exchange, 403, "Bad request origin.");
      return;
    }
    String path = exchange.getRequestURI().normalize().getPath();
    if (path == null || path.contains("..") || path.contains("\\")) {
      send404(exchange);
      return;
    }
    if ("/".equals(path) || path.isEmpty()) path = "/ui/glass/index.html";
    else if (!path.startsWith("/ui/glass/")) path = "/ui/glass" + path;
    if (!isSafeResource(path, "/ui/glass/")) {
      send404(exchange);
      return;
    }
    serveClasspathResource(exchange, path);
  }

  private boolean isSafeResource(String path, String prefix) {
    return path != null && path.startsWith(prefix) && !path.contains("..") && !path.contains("\\");
  }

  private boolean loopbackHost(HttpExchange exchange) {
    String expected = "127.0.0.1:" + appState.serverPort();
    return expected.equals(exchange.getRequestHeaders().getFirst("Host"));
  }

  private void send404(HttpExchange exchange) throws IOException {
    sendText(exchange, 404, "Not found");
  }

  private void sendText(HttpExchange exchange, int status, String message) throws IOException {
    byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
    securityHeaders(exchange, "text/plain; charset=utf-8");
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }

  private void serveClasspathResource(HttpExchange exchange, String resource) throws IOException {
    String etag = appState.assetCache().etag(resource).orElse(null);
    String incomingEtag = exchange.getRequestHeaders().getFirst("If-None-Match");
    if (etag != null && etag.equals(incomingEtag)) {
      securityHeaders(exchange, null);
      exchange.getResponseHeaders().set("ETag", etag);
      exchange.sendResponseHeaders(304, -1);
      exchange.getResponseBody().close();
      return;
    }
    try (InputStream in =
        LocalApiServer.class.getResourceAsStream(
            resource.startsWith("/") ? resource : "/" + resource)) {
      if (in == null) {
        send404(exchange);
        return;
      }
      byte[] bytes = in.readAllBytes();
      securityHeaders(exchange, contentType(resource));
      exchange
          .getResponseHeaders()
          .set(
              "Cache-Control",
              resource.endsWith(".html") ? "no-cache" : "public, max-age=3600, must-revalidate");
      if (etag != null) exchange.getResponseHeaders().set("ETag", etag);
      exchange.sendResponseHeaders(200, bytes.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(bytes);
      }
    }
  }

  private void securityHeaders(HttpExchange exchange, String contentType) {
    if (contentType != null) exchange.getResponseHeaders().set("Content-Type", contentType);
    exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
    exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
    exchange
        .getResponseHeaders()
        .set("Content-Security-Policy", ApiController.contentSecurityPolicy());
  }

  private String contentType(String resource) {
    if (resource.endsWith(".html")) return "text/html; charset=utf-8";
    if (resource.endsWith(".css")) return "text/css; charset=utf-8";
    if (resource.endsWith(".js")) return "application/javascript; charset=utf-8";
    if (resource.endsWith(".json")) return "application/json; charset=utf-8";
    if (resource.endsWith(".geojson")) return "application/geo+json; charset=utf-8";
    if (resource.endsWith(".png")) return "image/png";
    if (resource.endsWith(".jpg") || resource.endsWith(".jpeg")) return "image/jpeg";
    if (resource.endsWith(".svg")) return "image/svg+xml";
    if (resource.endsWith(".ttf") || resource.endsWith(".otf")) return "font/ttf";
    if (resource.endsWith(".woff2")) return "font/woff2";
    return "application/octet-stream";
  }
}

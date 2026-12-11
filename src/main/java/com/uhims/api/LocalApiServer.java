package com.uhims.api;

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

/**
 * Embedded localhost-only JSON + static asset server for the JavaFX desktop app. Bound strictly to
 * 127.0.0.1 on an ephemeral port and shut down cleanly with the JVM.
 */
public class LocalApiServer {
  private final AppState appState;
  private final ApiController controller;
  private HttpServer server;
  private ExecutorService requestExecutor;

  public LocalApiServer(AppState appState) {
    this.appState = appState;
    this.controller = new ApiController(appState);
  }

  public void start() throws IOException {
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
    try (var connection = DatabaseConnection.open()) {
      appState.databaseAvailable(true);
    } catch (SQLException ignored) {
      appState.databaseAvailable(false);
    }
    System.out.println("[UHIMS] Local API listening on http://127.0.0.1:" + port);
  }

  public void stop() {
    if (server != null) server.stop(0);
    if (requestExecutor != null) requestExecutor.shutdownNow();
  }

  /* ---------------------------------------------------------------- static assets */

  private void serveMapAsset(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
    serveClasspathResource(exchange, exchange.getRequestURI().getPath());
  }

  private void serveFrontend(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
    String path = exchange.getRequestURI().getPath();
    if ("/".equals(path) || path.isEmpty()) path = "/ui/glass/index.html";
    else if (!path.startsWith("/ui/glass/")) path = "/ui/glass" + path;
    serveClasspathResource(exchange, path);
  }

  private void serveClasspathResource(com.sun.net.httpserver.HttpExchange exchange, String resource)
      throws IOException {
    String etag = appState.assetCache().etag(resource).orElse(null);
    String incomingEtag = exchange.getRequestHeaders().getFirst("If-None-Match");
    if (etag != null && etag.equals(incomingEtag)) {
      exchange.getResponseHeaders().set("ETag", etag);
      exchange.sendResponseHeaders(304, -1);
      exchange.getResponseBody().close();
      return;
    }
    try (InputStream in =
        LocalApiServer.class.getResourceAsStream(
            resource.startsWith("/") ? resource : "/" + resource)) {
      if (in == null) {
        String body = "Not found: " + resource;
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(404, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
          out.write(bytes);
        }
        return;
      }
      byte[] bytes = in.readAllBytes();
      exchange.getResponseHeaders().set("Content-Type", contentType(resource));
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

  private static String readFully(InputStream in) throws IOException {
    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
  }
}

package com.uhims.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.uhims.api.cache.CityAssetCache;
import com.uhims.api.weather.WeatherRefreshService;
import com.uhims.dao.ConnectionProvider;
import com.uhims.dao.ReportDAO;
import com.uhims.service.PdfReportService;
import com.uhims.service.ReportSnapshotService;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** Holds the embedded localhost API and its supporting services for the life of the JVM. */
public class AppState {
  public static final String SESSION_COOKIE = "uhi_session";
  public static final String ROLE_HEADER = "X-UHIMS-Request";

  private final Gson gson = new GsonBuilder().setDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'").create();
  private final SessionService sessions = new SessionService();
  private final Path reportsDirectory;
  private final ReportDAO reports;
  private final PdfReportService pdf;
  private final ReportSnapshotService snapshots;
  private final CityAssetCache assetCache = new CityAssetCache();
  private final WeatherRefreshService weather;
  private LocalApiServer server;
  private int serverPort = -1;
  private boolean databaseAvailable = false;
  private CompletableFuture<Void> startup = CompletableFuture.completedFuture(null);

  public AppState(Path reportsDirectory) {
    this(reportsDirectory, true);
  }

  /** Test-friendly constructor that can disable outbound/background work. */
  public AppState(Path reportsDirectory, boolean startBackgroundServices) {
    this.reportsDirectory = reportsDirectory;
    this.reports = new ReportDAO();
    this.pdf = new PdfReportService();
    this.snapshots = new ReportSnapshotService(reports, pdf, reportsDirectory);
    this.weather = new WeatherRefreshService(startBackgroundServices);
    assetCache.load("/map/city-scale-config.js");
    assetCache.load("/map/leaflet/leaflet.js");
    assetCache.load("/map/leaflet/leaflet.css");
    assetCache.load("/ui/glass/glass.css");
    assetCache.load("/ui/glass/app.js");
    assetCache.load("/ui/glass/index.html");
  }

  public Gson gson() {
    return gson;
  }

  public SessionService sessions() {
    return sessions;
  }

  public ReportDAO reports() {
    return reports;
  }

  public ReportSnapshotService snapshots() {
    return snapshots;
  }

  public ReportSnapshotService snapshotsFor(String role) {
    return new ReportSnapshotService(
        new ReportDAO(ConnectionProvider.forRole(role)), pdf, reportsDirectory);
  }

  public Path reportsDirectory() {
    return reportsDirectory;
  }

  public LocalApiServer server() {
    return server;
  }

  public int serverPort() {
    return serverPort;
  }

  public boolean databaseAvailable() {
    return databaseAvailable;
  }

  public void databaseAvailable(boolean available) {
    this.databaseAvailable = available;
  }

  public CompletableFuture<Void> startup() {
    return startup;
  }

  public void startup(CompletableFuture<Void> startup) {
    this.startup = startup;
  }

  public void server(LocalApiServer server, int port) {
    this.server = server;
    this.serverPort = port;
  }

  public CityAssetCache assetCache() {
    return assetCache;
  }

  public WeatherRefreshService weather() {
    return weather;
  }

  /** Shuts down the API server, weather scheduler, session reaper, and database pool cleanly. */
  public void shutdown() {
    weather.shutdown();
    sessions.shutdown();
    if (server != null) server.stop();
  }
}

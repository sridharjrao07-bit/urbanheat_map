package com.uhims.api;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.sun.net.httpserver.HttpExchange;
import com.uhims.api.weather.WeatherRefreshService;
import com.uhims.dao.ConnectionProvider;
import com.uhims.dao.LocationDAO;
import com.uhims.dao.ReadingDAO;
import com.uhims.dao.ReportDAO;
import com.uhims.dao.UserDAO;
import com.uhims.model.HeatAnalysisResult;
import com.uhims.model.Location;
import com.uhims.model.TemperatureReading;
import com.uhims.model.User;
import com.uhims.service.AuthService;
import com.uhims.service.CsvImportService;
import com.uhims.service.HeatCalculatorService;
import com.uhims.service.RecommendationEngine;
import com.uhims.service.ReportSnapshotService;
import com.uhims.service.SimulatorService;
import com.uhims.service.TrendChartService;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Type;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Handles every JSON endpoint of the embedded localhost API. All DB work is off the FX thread. */
public class ApiController {
  private static final Logger LOG = Logger.getLogger(ApiController.class.getName());
  private static final ZoneId ZONE = HeatCalculatorService.ZONE;
  private static final int MAX_BODY_BYTES = 1_000_000;
  private static final int MAX_CSV_BODY_BYTES = 10_000_000;
  private static final long HEALTH_CACHE_MILLIS = 5_000;

  private enum Role {
    PUBLIC,
    AUTHENTICATED,
    ADMIN
  }

  @FunctionalInterface
  private interface RouteHandler {
    void handle(RouteContext context) throws Exception;
  }

  private record Route(String method, Pattern path, Role minimumRole, RouteHandler handler) {}

  private record RouteContext(
      HttpExchange exchange, String query, SessionService.Session session, Matcher match) {}

  private final AppState appState;
  private final Gson gson;
  private final Integer wardCount;
  private final AuthService auth;
  private final SimulatorService simulator = new SimulatorService();
  private final TrendChartService trends = new TrendChartService();
  private final RecommendationEngine recommendations = new RecommendationEngine();
  private final List<Route> routes;
  private volatile HealthDto healthCache;
  private volatile Instant healthCacheTime = Instant.EPOCH;

  public ApiController(AppState appState) {
    this(appState, new AuthService(new UserDAO(ConnectionProvider.forRole("analyst"))));
  }

  ApiController(AppState appState, AuthService auth) {
    this.appState = appState;
    this.gson = appState == null ? new Gson() : appState.gson();
    this.auth = auth;
    this.wardCount =
        appState == null
            ? null
            : appState
                .assetCache()
                .get("/map/city-scale-config.js")
                .map(b -> wardCountFromConfig(new String(b, StandardCharsets.UTF_8)))
                .orElse(null);
    this.routes = buildRoutes();
  }

  private List<Route> buildRoutes() {
    return List.of(
        new Route("GET", Pattern.compile("/api/health"), Role.PUBLIC, this::handleHealth),
        new Route("GET", Pattern.compile("/api/session"), Role.PUBLIC, this::handleSession),
        new Route("GET", Pattern.compile("/api/auth/me"), Role.PUBLIC, this::handleSession),
        new Route("POST", Pattern.compile("/api/auth/login"), Role.PUBLIC, this::handleLogin),
        new Route("POST", Pattern.compile("/api/auth/logout"), Role.PUBLIC, this::handleLogout),
        new Route(
            "GET", Pattern.compile("/api/city/summary"), Role.PUBLIC, this::handleCitySummary),
        new Route(
            "GET", Pattern.compile("/api/landsat/metrics"), Role.PUBLIC, this::handleCitySummary),
        new Route(
            "GET", Pattern.compile("/api/bootstrap"), Role.AUTHENTICATED, this::handleBootstrap),
        new Route(
            "GET",
            Pattern.compile("/api/sites/(\\d+)/trend"),
            Role.AUTHENTICATED,
            this::handleTrend),
        new Route("POST", Pattern.compile("/api/readings"), Role.ADMIN, this::handleAddReading),
        new Route("POST", Pattern.compile("/api/import-csv"), Role.ADMIN, this::handleImportCsv),
        new Route(
            "POST",
            Pattern.compile("/api/sites/(\\d+)/archive"),
            Role.ADMIN,
            this::handleArchiveSite),
        new Route("GET", Pattern.compile("/api/reports"), Role.AUTHENTICATED, this::handleReports),
        new Route("POST", Pattern.compile("/api/reports"), Role.ADMIN, this::handleCreateReport),
        new Route(
            "GET",
            Pattern.compile("/api/reports/(\\d+)/pdf"),
            Role.AUTHENTICATED,
            this::handleReportPdf),
        new Route("POST", Pattern.compile("/api/what-if"), Role.AUTHENTICATED, this::handleWhatIf));
  }

  void handle(HttpExchange exchange) throws IOException {
    String method = exchange.getRequestMethod();
    URI uri = exchange.getRequestURI();
    String path = uri.getPath();
    String query = uri.getQuery();
    try {
      String expectedHost = "127.0.0.1:" + appState.serverPort();
      boolean hostOk = expectedHost.equals(exchange.getRequestHeaders().getFirst("Host"));
      boolean mutating = !"GET".equals(method) && !"HEAD".equals(method);
      boolean headerOk =
          !mutating || "1".equals(exchange.getRequestHeaders().getFirst(AppState.ROLE_HEADER));
      if (!hostOk || !headerOk) {
        respondError(exchange, 403, "forbidden", "Bad request origin.");
        return;
      }
      for (Route route : routes) {
        if (!route.method().equals(method)) continue;
        Matcher match = route.path().matcher(path);
        if (!match.matches()) continue;
        SessionService.Session session = null;
        if (route.minimumRole() != Role.PUBLIC) session = requireSession(exchange);
        if (route.minimumRole() == Role.ADMIN) requireAdmin(session);
        route.handler().handle(new RouteContext(exchange, query, session, match));
        return;
      }
      respondError(exchange, 404, "not_found", "Unknown API endpoint: " + method + " " + path);
    } catch (SessionException e) {
      respondError(exchange, e.status, e.code, e.message);
    } catch (JsonParseException | DateTimeException e) {
      respondError(exchange, 422, "invalid_request", "Malformed request body.");
    } catch (SQLException e) {
      LOG.log(Level.WARNING, "Database request failed", e);
      respondError(exchange, 503, "database_unavailable", "Database unavailable.");
    } catch (IllegalArgumentException e) {
      respondError(exchange, 422, "invalid_request", e.getMessage());
    } catch (RuntimeException e) {
      LOG.log(Level.SEVERE, "Unhandled API error", e);
      respondError(exchange, 500, "internal_error", "Unexpected error.");
    } catch (Exception e) {
      LOG.log(Level.SEVERE, "Unhandled checked API error", e);
      respondError(exchange, 500, "internal_error", "Unexpected error.");
    }
  }

  /* ---------------------------------------------------------------- session */

  private SessionService.Session requireSession(HttpExchange exchange) {
    String sessionId = cookieSessionId(exchange);
    if (sessionId == null) throw new SessionException(401, "unauthenticated", "No session cookie.");
    SessionService.Session session = appState.sessions().get(sessionId);
    if (session == null)
      throw new SessionException(401, "unauthenticated", "Session expired or invalid.");
    return session;
  }

  private String cookieSessionId(HttpExchange exchange) {
    String cookie = exchange.getRequestHeaders().getFirst("Cookie");
    if (cookie == null) return null;
    String prefix = AppState.SESSION_COOKIE + "=";
    for (String part : cookie.split(";")) {
      String trimmed = part.trim();
      if (trimmed.startsWith(prefix)) return trimmed.substring(prefix.length());
    }
    return null;
  }

  private Map<String, Object> sessionMap(SessionService.Session session) {
    if (session == null) return Map.of("authenticated", false, "readOnly", true);
    User user = session.user();
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("authenticated", true);
    map.put("user", Map.of("username", user.username(), "role", user.role()));
    map.put("role", user.role());
    map.put("readOnly", !"admin".equals(user.role()));
    return map;
  }

  private void requireAdmin(SessionService.Session session) {
    if (session == null || !"admin".equals(session.user().role())) {
      throw new SessionException(403, "forbidden", "Admin role required; analysts are read-only.");
    }
  }

  private ReadingDAO readingsForRole(SessionService.Session session) {
    return new ReadingDAO(ConnectionProvider.forRole(session.user().role()));
  }

  private LocationDAO locationsForRole(SessionService.Session session) {
    return new LocationDAO(ConnectionProvider.forRole(session.user().role()));
  }

  private ReportDAO reportsForRole(SessionService.Session session) {
    return new ReportDAO(ConnectionProvider.forRole(session.user().role()));
  }

  /* ---------------------------------------------------------------- auth */

  private void handleLogin(RouteContext context) throws IOException {
    Map<String, Object> raw = readRawBody(context.exchange());
    String username = asString(raw, "username");
    String password = asString(raw, "password");
    if (username == null || username.isBlank() || password == null || password.isBlank()) {
      respondError(
          context.exchange(), 422, "invalid_request", "Username and password are required.");
      return;
    }
    try {
      Optional<User> user =
          auth.authenticate(
              username.strip(),
              password,
              context.exchange().getRemoteAddress().getAddress().getHostAddress());
      if (user.isEmpty()) {
        respondError(
            context.exchange(), 401, "invalid_credentials", "Username or password is incorrect.");
        return;
      }
      String sessionId = appState.sessions().create(user.get());
      context.exchange().getResponseHeaders().add("Set-Cookie", sessionCookie(sessionId));
      respondJson(
          context.exchange(),
          200,
          Map.of("ok", true, "session", sessionMap(appState.sessions().get(sessionId))));
    } catch (SQLException e) {
      LOG.log(Level.WARNING, "Login database failure", e);
      respondError(context.exchange(), 503, "database_unavailable", "Database unavailable.");
    }
  }

  private void handleLogout(RouteContext context) throws IOException {
    appState.sessions().invalidate(cookieSessionId(context.exchange()));
    respondJson(context.exchange(), 200, Map.of("ok", true));
  }

  private void handleSession(RouteContext context) throws IOException {
    String sessionId = cookieSessionId(context.exchange());
    SessionService.Session session = sessionId == null ? null : appState.sessions().get(sessionId);
    SessionDto dto =
        new SessionDto(
            session != null,
            session == null ? null : session.user().username(),
            session == null ? null : session.user().role(),
            session == null || !"admin".equals(session.user().role()));
    respondJson(context.exchange(), 200, dto);
  }

  static String sessionCookie(String sessionId) {
    return AppState.SESSION_COOKIE
        + "="
        + sessionId
        + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=28800";
  }

  /* ---------------------------------------------------------------- health */

  private void handleHealth(RouteContext context) throws IOException {
    if (healthCache == null
        || Instant.now().isAfter(healthCacheTime.plusMillis(HEALTH_CACHE_MILLIS))) {
      boolean available = com.uhims.config.DatabaseConnection.healthCheck();
      appState.databaseAvailable(available);
      String flyway = null;
      try (Connection connection = ConnectionProvider.forRole("analyst").open();
          var statement =
              connection.prepareStatement(
                  "SELECT version FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1");
          var result = statement.executeQuery()) {
        if (result.next()) flyway = result.getString(1);
      } catch (SQLException ignored) {
        // The health payload remains useful when migration metadata is unavailable.
      }
      healthCache =
          new HealthDto(
              true,
              "uhims-localhost",
              available,
              appState.serverPort(),
              wardCount,
              flyway,
              Instant.now().toString(),
              null);
      healthCacheTime = Instant.now();
    }
    String role = null;
    String sessionId = cookieSessionId(context.exchange());
    if (sessionId != null) {
      SessionService.Session session = appState.sessions().get(sessionId);
      if (session != null) role = session.user().role();
    }
    respondJson(
        context.exchange(),
        200,
        new HealthDto(
            healthCache.ok(),
            healthCache.server(),
            healthCache.database(),
            healthCache.port(),
            healthCache.wardCount(),
            healthCache.flywayVersion(),
            healthCache.time(),
            role));
  }

  private Integer wardCountFromConfig(String config) {
    try {
      int eq = config.indexOf('=');
      String json = eq < 0 ? config : config.substring(eq + 1).trim();
      if (json.endsWith(";")) json = json.substring(0, json.length() - 1).trim();
      JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
      if (obj.has("wardCount")) return obj.get("wardCount").getAsInt();
      if (obj.has("wards")) {
        JsonObject wards = obj.getAsJsonObject("wards");
        if (wards.has("features")) return wards.getAsJsonArray("features").size();
      }
      return null;
    } catch (RuntimeException e) {
      return null;
    }
  }

  /* ---------------------------------------------------------------- bootstrap */

  private void handleBootstrap(RouteContext context) throws IOException, SQLException {
    SessionService.Session session = context.session();
    LocalDate date = parseDate(context.query(), "date", LocalDate.now(ZONE));
    HeatCalculatorService.Slot slot =
        parseSlot(context.query(), "slot", HeatCalculatorService.Slot.Afternoon);
    ReadingDAO readings = readingsForRole(session);
    List<HeatCalculatorService.Site> sites = readings.allSites(date);
    Instant now = Instant.now();
    HeatCalculatorService.Analysis analysis = HeatCalculatorService.analyze(sites, date, slot, now);
    List<HeatCalculatorService.GridOverlap> overlaps =
        HeatCalculatorService.gridOverlaps(sites, date, slot, now);
    Map<Long, LocationDAO.ReferenceDistance> nearest = readings.nearestReferences();
    var weights = HeatCalculatorService.priorityWeights();

    List<SiteDto> siteDtos = new ArrayList<>();
    for (HeatAnalysisResult result : analysis.sites()) {
      siteDtos.add(siteDto(result.location(), result, analysis, nearest, slot, sites));
    }
    List<WeatherContextDto> weatherContext = new ArrayList<>();
    var weather = appState.weather();
    for (HeatCalculatorService.Site site : sites) {
      WeatherRefreshService.WeatherResult cached = weather.getCached(site.location().id());
      if (cached != null && cached.temperatureC() != null) {
        weatherContext.add(
            new WeatherContextDto(
                cached.locationId(),
                cached.name(),
                cached.temperatureC(),
                cached.modelGridCell(),
                "Open-Meteo API"));
      }
    }
    respondJson(
        context.exchange(),
        200,
        new BootstrapDto(
            Instant.now().toString(),
            null,
            sessionDto(session),
            date.toString(),
            slot.name(),
            readings.latestDate() == null ? null : readings.latestDate().toString(),
            baselineDto(analysis),
            kpiDto(analysis, overlaps),
            weightsDto(weights),
            siteDtos,
            overlapDtos(overlaps, sites),
            weatherContext));
  }

  private SessionDto sessionDto(SessionService.Session session) {
    return new SessionDto(
        session != null,
        session == null ? null : session.user().username(),
        session == null ? null : session.user().role(),
        session == null || !"admin".equals(session.user().role()));
  }

  private BaselineDto baselineDto(HeatCalculatorService.Analysis analysis) {
    return new BaselineDto(analysis.baseline(), analysis.baselineResult().displayText());
  }

  private KpiDto kpiDto(
      HeatCalculatorService.Analysis analysis, List<HeatCalculatorService.GridOverlap> overlaps) {
    return new KpiDto(
        analysis.coverage(),
        (int)
            analysis.sites().stream()
                .filter(r -> !r.location().reference() && r.uhi() != null)
                .count(),
        analysis.sites().stream()
            .filter(r -> !r.location().reference() && r.uhi() != null)
            .map(HeatAnalysisResult::uhi)
            .max(Double::compareTo)
            .orElse(null),
        analysis.hottest() == null ? null : analysis.hottest().location().name(),
        overlaps.size(),
        analysis.eligibleSites(),
        analysis.coverage(),
        analysis.coverage() + "/" + analysis.eligibleSites());
  }

  private WeightsDto weightsDto(HeatCalculatorService.PriorityWeights weights) {
    return new WeightsDto(
        weights.uhi(), weights.vegetation(), weights.builtUp(), weights.road(), weights.traffic());
  }

  private List<GridOverlapDto> overlapDtos(
      List<HeatCalculatorService.GridOverlap> overlaps, List<HeatCalculatorService.Site> sites) {
    return overlaps.stream()
        .map(
            overlap ->
                new GridOverlapDto(
                    overlap.gridCell(),
                    overlap.locationIds().stream()
                        .map(id -> siteName(id, sites))
                        .collect(Collectors.toList()),
                    overlap.gridCell()
                        + ": "
                        + overlap.locationIds().stream()
                            .map(id -> siteName(id, sites))
                            .collect(Collectors.joining(", "))
                        + " share Open-Meteo grid cell; modeled readings are not independent site-level observations."))
        .collect(Collectors.toList());
  }

  private String siteName(long id, List<HeatCalculatorService.Site> sites) {
    return sites.stream()
        .filter(site -> site.location().id() == id)
        .map(site -> site.location().name() + " (" + site.location().code() + ")")
        .findFirst()
        .orElse("Unknown site");
  }

  private SiteDto siteDto(
      Location location,
      HeatAnalysisResult result,
      HeatCalculatorService.Analysis analysis,
      Map<Long, LocationDAO.ReferenceDistance> nearest,
      HeatCalculatorService.Slot slot,
      List<HeatCalculatorService.Site> sites) {
    LocationDAO.ReferenceDistance ref = nearest.get(location.id());
    SiteReferenceDto refDto =
        ref == null ? null : new SiteReferenceDto(ref.name(), ref.distanceKm());
    List<RecommendationDto> recs = new ArrayList<>();
    for (var rec : recommendations.forSite(location, ref == null ? null : ref.name())) {
      recs.add(new RecommendationDto(rec.text(), rec.trigger()));
    }
    return new SiteDto(
        location.id(),
        location.code(),
        location.name(),
        location.latitude(),
        location.longitude(),
        location.areaType().label(),
        location.reference(),
        location.vegetation(),
        location.builtUp(),
        location.roadCoverage(),
        location.traffic(),
        result.temperatureC(),
        result.uhi(),
        analysis.baseline(),
        HeatCalculatorService.provenanceLabel(
            sites.stream()
                .filter(site -> site.location().id() == location.id())
                .findFirst()
                .orElseGet(() -> new HeatCalculatorService.Site(location, List.of())),
            analysis.analyzedDate(),
            slot),
        result.zone(),
        result.priority(),
        result.roundedPriority(),
        result.tier(),
        null,
        null,
        null,
        refDto,
        recs);
  }

  /* ---------------------------------------------------------------- trend */

  private void handleTrend(RouteContext context) throws IOException, SQLException {
    long siteId = Long.parseLong(context.match().group(1));
    LocalDate date = parseDate(context.query(), "date", LocalDate.now(ZONE));
    List<HeatCalculatorService.Site> sites = readingsForRole(context.session()).allSites(date);
    TrendChartService.TrendData trend = trends.analyze(sites, siteId, date);
    Optional<HeatCalculatorService.Site> reference =
        sites.stream().filter(site -> site.location().reference()).findFirst();
    respondJson(
        context.exchange(),
        200,
        new TrendDto(
            siteId,
            reference.map(site -> site.location().name()).orElse(null),
            List.of(0, 6, 12, 18),
            slotValuesList(
                trend.selectedDirect().morning(),
                trend.selectedDirect().afternoon(),
                trend.selectedDirect().night()),
            slotValuesList(
                trend.referenceDirect().morning(),
                trend.referenceDirect().afternoon(),
                trend.referenceDirect().night()),
            slotValuesList(
                trend.selectedModel().morning(),
                trend.selectedModel().afternoon(),
                trend.selectedModel().night()),
            slotValuesList(
                trend.referenceModel().morning(),
                trend.referenceModel().afternoon(),
                trend.referenceModel().night()),
            trendSlot(trend.selectedDirect().morning(), trend.selectedModel().morning()),
            trendSlot(trend.selectedDirect().afternoon(), trend.selectedModel().afternoon()),
            trendSlot(trend.selectedDirect().night(), trend.selectedModel().night())));
  }

  private List<Double> slotValuesList(Double morning, Double afternoon, Double night) {
    return java.util.Arrays.asList(morning, afternoon, night);
  }

  private TrendSlotDto trendSlot(Double measured, Double modeled) {
    return new TrendSlotDto(measured, modeled);
  }

  /* ---------------------------------------------------------------- mutations */

  private void handleAddReading(RouteContext context) throws IOException, SQLException {
    ReadingRequest body = readBody(context.exchange(), ReadingRequest.class);
    if (body == null || body.recordedAt() == null) {
      respondError(context.exchange(), 422, "invalid_request", "recordedAt is required.");
      return;
    }
    Instant instant = Instant.parse(body.recordedAt());
    TemperatureReading reading =
        new TemperatureReading(
            body.locationId(), body.temperatureC(), instant, body.source(), body.modelGridCell());
    int inserted = readingsForRole(context.session()).add(reading);
    respondJson(context.exchange(), 200, new ReadingResponse(inserted, inserted == 0));
  }

  private void handleImportCsv(RouteContext context) throws IOException, SQLException {
    Map<String, Object> raw = readRawBody(context.exchange(), MAX_CSV_BODY_BYTES);
    String csv = asString(raw, "csv");
    if (csv == null || csv.isBlank()) {
      respondError(context.exchange(), 422, "invalid_request", "CSV payload is required.");
      return;
    }
    SessionService.Session session = context.session();
    List<Location> locationList = locationsForRole(session).all();
    CsvImportService.ImportResult result =
        new CsvImportService()
            .importReader(new java.io.StringReader(csv), locationList, readingsForRole(session));
    respondJson(
        context.exchange(),
        200,
        Map.of(
            "imported", result.imported(),
            "duplicates", result.duplicates(),
            "errors",
                result.errors().stream()
                    .map(entry -> Map.of("row", entry.row(), "reason", entry.reason()))
                    .collect(Collectors.toList())));
  }

  private void handleArchiveSite(RouteContext context) throws IOException, SQLException {
    long siteId = Long.parseLong(context.match().group(1));
    locationsForRole(context.session()).archive(siteId);
    respondJson(context.exchange(), 200, Map.of("archived", siteId));
  }

  /* ---------------------------------------------------------------- reports */

  private void handleReports(RouteContext context) throws IOException, SQLException {
    List<ReportDAO.ReportRecord> history = reportsForRole(context.session()).history();
    List<ReportRecordDto> list = new ArrayList<>();
    for (ReportDAO.ReportRecord record : history) {
      list.add(
          new ReportRecordDto(
              record.id(),
              record.generatedAt().toString(),
              record.selectedDate().toString(),
              record.slot(),
              record.hottestName(),
              record.coverage(),
              record.pdfSha256(),
              record.pdfPath() != null && Files.isRegularFile(Path.of(record.pdfPath()))));
    }
    respondJson(context.exchange(), 200, new ReportHistoryDto(list));
  }

  private void handleCreateReport(RouteContext context) throws IOException, SQLException {
    ReportSnapshotRequest body = readBody(context.exchange(), ReportSnapshotRequest.class);
    if (body == null) {
      respondError(
          context.exchange(), 422, "invalid_request", "A report request body is required.");
      return;
    }
    LocalDate date = body.date() == null ? LocalDate.now(ZONE) : LocalDate.parse(body.date());
    HeatCalculatorService.Slot slot =
        body.slot() == null
            ? HeatCalculatorService.Slot.Afternoon
            : HeatCalculatorService.Slot.valueOf(body.slot());
    List<HeatCalculatorService.Site> sites = readingsForRole(context.session()).allSites(date);
    HeatCalculatorService.Analysis analysis =
        HeatCalculatorService.analyze(sites, date, slot, Instant.now());
    ReportSnapshotService.Snapshot snap =
        appState.snapshotsFor(context.session().user().role()).create(date, slot, analysis);
    respondJson(
        context.exchange(),
        201,
        new ReportSnapshotResponse(snap.id(), snap.sha256(), "/api/reports/" + snap.id() + "/pdf"));
  }

  private void handleReportPdf(RouteContext context) throws IOException, SQLException {
    long reportId = Long.parseLong(context.match().group(1));
    Optional<ReportDAO.ReportRecord> record = reportsForRole(context.session()).find(reportId);
    if (record.isEmpty() || record.get().pdfPath() == null) {
      respondError(context.exchange(), 404, "not_found", "Report has no PDF snapshot.");
      return;
    }
    Path path = Path.of(record.get().pdfPath()).toAbsolutePath().normalize();
    Path base = appState.reportsDirectory().toAbsolutePath().normalize();
    if (!path.startsWith(base)) {
      respondError(
          context.exchange(), 409, "integrity_mismatch", "Snapshot integrity check failed.");
      return;
    }
    if (!Files.isRegularFile(path)) {
      respondError(context.exchange(), 410, "gone", "PDF snapshot file is no longer available.");
      return;
    }
    byte[] bytes = Files.readAllBytes(path);
    String digest = sha256(bytes);
    if (record.get().pdfSha256() == null || !record.get().pdfSha256().equals(digest)) {
      respondError(
          context.exchange(), 409, "integrity_mismatch", "Snapshot integrity check failed.");
      return;
    }
    context.exchange().getResponseHeaders().set("Content-Type", "application/pdf");
    context
        .exchange()
        .getResponseHeaders()
        .set("Content-Disposition", "attachment; filename=\"uhims-" + reportId + ".pdf\"");
    context.exchange().sendResponseHeaders(200, bytes.length);
    try (OutputStream out = context.exchange().getResponseBody()) {
      out.write(bytes);
    }
  }

  private String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }

  /* ---------------------------------------------------------------- what-if */

  private void handleWhatIf(RouteContext context) throws IOException, SQLException {
    WhatIfRequest body = readBody(context.exchange(), WhatIfRequest.class);
    if (body == null || body.locationId() <= 0) {
      respondError(context.exchange(), 422, "invalid_request", "locationId is required.");
      return;
    }
    Location location =
        locationsForRole(context.session())
            .findById(body.locationId())
            .orElseThrow(() -> new IllegalArgumentException("Unknown location id"));
    var result =
        simulator.simulate(
            location,
            body.observedUhi() == null ? 0 : body.observedUhi(),
            body.vegetation() == null ? location.vegetation() : body.vegetation(),
            body.pavementAdoption() == null ? 0 : body.pavementAdoption(),
            body.builtMitigation() == null ? 0 : body.builtMitigation(),
            body.traffic() == null ? location.traffic() : body.traffic());
    respondJson(
        context.exchange(),
        200,
        new WhatIfResponse(
            body.locationId(),
            result.baselineScore(),
            result.scenarioScore(),
            result.change(),
            result.baselineTier(),
            result.scenarioTier(),
            true,
            "Screening aid — not a cooling forecast."));
  }

  /* ---------------------------------------------------------------- city summary */

  CitySummaryDto citySummary() {
    return new CitySummaryDto(
        "LC09_L2SP_144051_20240505_02_T1",
        "2024-05-05",
        100.0,
        243,
        Map.of(
            "gradientBoosting", new ModelMetricsDto(0.386, 2.400),
            "randomForest", new ModelMetricsDto(0.375, 2.421),
            "ndviOnly", new ModelMetricsDto(0.109, 2.891),
            "cityMean", new ModelMetricsDto(-0.029, 3.106)),
        "/map/city-scale-config.js",
        "/map/city-scale-prediction.png",
        "/map/city-scale-satellite-lst.png",
        List.of(
            "Single-scene ward summaries are spatial context, not field measurements.",
            "Modeled LST is model output, not ground truth.",
            "Do not compute satellite LST vs air-temperature RMSE; n=1 expected field validation."));
  }

  private void handleCitySummary(RouteContext context) throws IOException {
    respondJson(context.exchange(), 200, citySummary());
  }

  /* ---------------------------------------------------------------- helpers */

  private void respondJson(HttpExchange exchange, int status, Object body) throws IOException {
    String json = gson.toJson(body);
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
    exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
    exchange.getResponseHeaders().set("Content-Security-Policy", contentSecurityPolicy());
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }

  static String contentSecurityPolicy() {
    return "default-src 'self'; script-src 'self' 'unsafe-inline' https://cdn.tailwindcss.com https://unpkg.com; "
        + "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com https://unpkg.com; "
        + "font-src 'self' https://fonts.gstatic.com data:; img-src 'self' data: https:; "
        + "connect-src 'self' https://api.open-meteo.com; frame-ancestors 'none'; base-uri 'self'; form-action 'self'";
  }

  private void respondError(HttpExchange exchange, int status, String code, String message)
      throws IOException {
    respondJson(exchange, status, new ErrorDto(message, code, null));
  }

  private <T> T readBody(HttpExchange exchange, Class<T> type) throws IOException {
    String text = readBodyText(exchange);
    if (text.isBlank()) {
      try {
        return type.getDeclaredConstructor().newInstance();
      } catch (Exception e) {
        throw new SessionException(422, "invalid_request", "A JSON request body is required.");
      }
    }
    Type token = TypeToken.get(type).getType();
    return gson.fromJson(text, token);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> readRawBody(HttpExchange exchange) throws IOException {
    return readRawBody(exchange, MAX_BODY_BYTES);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> readRawBody(HttpExchange exchange, int maximumBytes)
      throws IOException {
    String text = readBodyText(exchange, maximumBytes);
    if (text.isBlank()) return Map.of();
    return gson.fromJson(text, Map.class);
  }

  private String readBodyText(HttpExchange exchange) throws IOException {
    return readBodyText(exchange, MAX_BODY_BYTES);
  }

  private String readBodyText(HttpExchange exchange, int maximumBytes) throws IOException {
    byte[] data = exchange.getRequestBody().readNBytes(maximumBytes + 1);
    if (data.length > maximumBytes) {
      throw new SessionException(413, "payload_too_large", "Request body is too large.");
    }
    return new String(data, StandardCharsets.UTF_8);
  }

  @SuppressWarnings("unchecked")
  private String asString(Map<String, Object> body, String key) {
    Object value = body.get(key);
    return value == null ? null : String.valueOf(value);
  }

  private LocalDate parseDate(String query, String key, LocalDate defaultValue) {
    if (query == null) return defaultValue;
    for (String param : query.split("&")) {
      String[] pair = param.split("=", 2);
      if (pair.length == 2 && key.equals(pair[0])) {
        try {
          return LocalDate.parse(pair[1]);
        } catch (DateTimeException e) {
          throw new IllegalArgumentException("Invalid " + key + "; expected YYYY-MM-DD.");
        }
      }
    }
    return defaultValue;
  }

  private HeatCalculatorService.Slot parseSlot(
      String query, String key, HeatCalculatorService.Slot defaultValue) {
    if (query == null) return defaultValue;
    for (String param : query.split("&")) {
      String[] pair = param.split("=", 2);
      if (pair.length == 2 && key.equals(pair[0])) {
        String value = java.net.URLDecoder.decode(pair[1], StandardCharsets.UTF_8);
        return switch (value) {
          case "06:00", "Morning" -> HeatCalculatorService.Slot.Morning;
          case "14:00", "Afternoon" -> HeatCalculatorService.Slot.Afternoon;
          case "21:00", "Night" -> HeatCalculatorService.Slot.Night;
          default ->
              throw new IllegalArgumentException(
                  "Invalid slot; expected Morning, Afternoon, Night, 06:00, 14:00, or 21:00.");
        };
      }
    }
    return defaultValue;
  }

  private static final class SessionException extends RuntimeException {
    private final int status;
    private final String code;
    private final String message;

    SessionException(int status, String code, String message) {
      super(message);
      this.status = status;
      this.code = code;
      this.message = message;
    }
  }
}

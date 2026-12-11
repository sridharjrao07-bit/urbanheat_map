package com.uhims.api;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.sun.net.httpserver.HttpExchange;
import com.uhims.api.weather.WeatherRefreshService;
import com.uhims.dao.ConnectionProvider;
import com.uhims.dao.LocationDAO;
import com.uhims.dao.ReadingDAO;
import com.uhims.dao.ReportDAO;
import com.uhims.model.HeatAnalysisResult;
import com.uhims.model.Location;
import com.uhims.model.TemperatureReading;
import com.uhims.model.User;
import com.uhims.service.AuthService;
import com.uhims.service.CsvImportService;
import com.uhims.service.HeatCalculatorService;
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
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Handles every JSON endpoint of the embedded localhost API. All DB work is off the FX thread.
 *
 * <p>Uses structured Gson DTOs and a flat error envelope: {@code {"error": "...", "code": "...",
 * "details": "..."}}.
 */
public class ApiController {
  private static final ZoneId ZONE = HeatCalculatorService.ZONE;
  private final AppState appState;
  private final Gson gson;
  private final Integer wardCount;
  private final AuthService auth = new AuthService(new com.uhims.dao.UserDAO());
  private final ReadingDAO readings = new ReadingDAO();
  private final LocationDAO locations = new LocationDAO();

  public ApiController(AppState appState) {
    this.appState = appState;
    this.gson = appState == null ? new Gson() : appState.gson();
    this.wardCount =
        appState == null
            ? null
            : appState
                .assetCache()
                .get("/map/city-scale-config.js")
                .map(b -> wardCountFromConfig(new String(b, StandardCharsets.UTF_8)))
                .orElse(null);
  }

  void handle(HttpExchange exchange) throws IOException {
    String method = exchange.getRequestMethod();
    URI uri = exchange.getRequestURI();
    String path = uri.getPath();
    String query = uri.getQuery();

    try {
      /* ---------- no-auth endpoints ---------- */
      if ("GET".equals(method) && "/api/health".equals(path)) {
        handleHealth(exchange);
        return;
      }
      if ("GET".equals(method) && "/api/session".equals(path)) {
        handleSession(exchange);
        return;
      }
      if ("POST".equals(method) && "/api/auth/login".equals(path)) {
        handleLogin(exchange);
        return;
      }
      if ("POST".equals(method) && "/api/auth/logout".equals(path)) {
        handleLogout(exchange);
        return;
      }
      if ("GET".equals(method) && "/api/city/summary".equals(path)) {
        handleCitySummary(exchange);
        return;
      }
      if ("GET".equals(method) && "/api/landsat/metrics".equals(path)) {
        handleCitySummary(exchange);
        return;
      }
      if ("GET".equals(method) && "/api/auth/me".equals(path)) {
        handleSession(exchange);
        return;
      }

      /* ---------- authenticated endpoints ---------- */
      SessionService.Session session = requireSession(exchange);

      if ("GET".equals(method) && "/api/bootstrap".equals(path)) {
        handleBootstrap(exchange, query, session);
        return;
      }
      if ("GET".equals(method) && path.matches("/api/sites/\\d+/trend")) {
        long siteId =
            Long.parseLong(path.substring("/api/sites/".length(), path.indexOf("/trend")));
        handleTrend(exchange, query, siteId, session);
        return;
      }
      if ("POST".equals(method) && "/api/readings".equals(path)) {
        requireAdmin(session);
        handleAddReading(exchange, session);
        return;
      }
      if ("POST".equals(method) && "/api/import-csv".equals(path)) {
        requireAdmin(session);
        handleImportCsv(exchange, session);
        return;
      }
      if ("POST".equals(method) && path.matches("/api/sites/\\d+/archive")) {
        requireAdmin(session);
        long siteId =
            Long.parseLong(path.substring("/api/sites/".length(), path.indexOf("/archive")));
        handleArchiveSite(exchange, siteId, session);
        return;
      }
      if ("GET".equals(method) && "/api/reports".equals(path)) {
        handleReports(exchange, session);
        return;
      }
      if ("POST".equals(method) && "/api/reports".equals(path)) {
        requireAdmin(session);
        handleCreateReport(exchange, query, session);
        return;
      }
      if ("GET".equals(method) && path.matches("/api/reports/\\d+/pdf")) {
        long reportId =
            Long.parseLong(path.substring("/api/reports/".length(), path.indexOf("/pdf")));
        handleReportPdf(exchange, reportId, session);
        return;
      }
      if ("POST".equals(method) && "/api/what-if".equals(path)) {
        handleWhatIf(exchange, session);
        return;
      }

      respondError(exchange, 404, "not_found", "Unknown API endpoint: " + method + " " + path);
    } catch (SessionException e) {
      respondError(exchange, e.status, e.code, e.message);
    } catch (SQLException e) {
      respondError(exchange, 503, "database_unavailable", e.getMessage());
    } catch (IllegalArgumentException e) {
      respondError(exchange, 422, "invalid_request", e.getMessage());
    }
  }

  /* ---------------------------------------------------------------- session */

  private SessionService.Session requireSession(HttpExchange exchange) throws IOException {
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
    if (session == null) return Map.of("authenticated", false);
    User user = session.user();
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("authenticated", true);
    m.put("sessionId", session.sessionId());
    m.put("user", Map.of("username", user.username(), "role", user.role()));
    m.put("role", user.role());
    m.put("readOnly", !"admin".equals(user.role()));
    return m;
  }

  private void requireAdmin(SessionService.Session session) {
    if (!"admin".equals(session.user().role())) {
      throw new SessionException(403, "forbidden", "Admin role required; analysts are read-only.");
    }
  }

  /* ---------------------------------------------------------------- auth */

  private void handleLogin(HttpExchange exchange) throws IOException {
    Map<String, Object> raw = readRawBody(exchange);
    String username = asString(raw, "username");
    String password = asString(raw, "password");
    if (username == null || username.isBlank() || password == null || password.isBlank()) {
      respondError(exchange, 422, "invalid_request", "Username and password are required.");
      return;
    }
    try {
      Optional<User> user = auth.authenticate(username.strip(), password);
      if (user.isEmpty()) {
        respondError(exchange, 401, "invalid_credentials", "Username or password is incorrect.");
        return;
      }
      String sessionId = appState.sessions().create(user.get());
      exchange.getResponseHeaders().add("Set-Cookie", sessionCookie(sessionId));
      respondJson(
          exchange,
          200,
          Map.of("ok", true, "session", sessionMap(appState.sessions().get(sessionId))));
    } catch (SQLException e) {
      respondError(exchange, 503, "database_unavailable", e.getMessage());
    }
  }

  private void handleLogout(HttpExchange exchange) throws IOException {
    String sessionId = cookieSessionId(exchange);
    appState.sessions().invalidate(sessionId);
    respondJson(exchange, 200, Map.of("ok", true));
  }

  private void handleHealth(HttpExchange exchange) throws IOException {
    boolean databaseAvailable = com.uhims.config.DatabaseConnection.healthCheck();
    appState.databaseAvailable(databaseAvailable);
    String flyway = null;
    try (Connection c = ConnectionProvider.forRole("admin").open()) {
      try (var stmt =
              c.prepareStatement(
                  "SELECT version FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1");
          var rs = stmt.executeQuery()) {
        if (rs.next()) flyway = rs.getString(1);
      }
    } catch (SQLException ignored) {
    }
    HealthDto health =
        new HealthDto(
            true,
            "uhims-localhost",
            appState.databaseAvailable(),
            appState.serverPort(),
            wardCount,
            flyway,
            Instant.now().toString(),
            null);
    respondJson(exchange, 200, health);
  }

  private void handleSession(HttpExchange exchange) throws IOException {
    String sessionId = cookieSessionId(exchange);
    SessionService.Session s = sessionId == null ? null : appState.sessions().get(sessionId);
    SessionDto dto =
        new SessionDto(
            s != null,
            s == null ? null : s.sessionId(),
            s == null ? null : s.user().username(),
            s == null ? null : s.user().role(),
            s == null || !"admin".equals(s.user().role()));
    respondJson(exchange, 200, dto);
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
    } catch (Exception e) {
      return null;
    }
  }

  /* ---------------------------------------------------------------- bootstrap */

  private void handleBootstrap(HttpExchange exchange, String query, SessionService.Session session)
      throws IOException, SQLException {
    LocalDate date = parseDate(query, "date", LocalDate.now(ZONE));
    HeatCalculatorService.Slot slot =
        parseSlot(query, "slot", HeatCalculatorService.Slot.Afternoon);

    List<HeatCalculatorService.Site> sites = readings.allSites(date);
    Instant now = Instant.now();
    HeatCalculatorService.Analysis analysis = HeatCalculatorService.analyze(sites, date, slot, now);
    List<HeatCalculatorService.GridOverlap> overlaps =
        HeatCalculatorService.gridOverlaps(sites, date, slot, now);

    Map<Long, LocationDAO.ReferenceDistance> nearest = readings.nearestReferences();
    var weights = HeatCalculatorService.priorityWeights();

    List<SiteDto> siteDtos = new ArrayList<>();
    for (HeatAnalysisResult result : analysis.sites()) {
      Location location = result.location();
      siteDtos.add(siteDto(location, result, analysis, nearest, slot, sites));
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

    BootstrapDto dto =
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
            weatherContext);

    respondJson(exchange, 200, dto);
  }

  private SessionDto sessionDto(SessionService.Session session) {
    return new SessionDto(
        session != null,
        session == null ? null : session.sessionId(),
        session == null ? null : session.user().username(),
        session == null ? null : session.user().role(),
        session == null || !"admin".equals(session.user().role()));
  }

  private BaselineDto baselineDto(HeatCalculatorService.Analysis a) {
    return new BaselineDto(a.baseline(), a.baselineResult().displayText());
  }

  private KpiDto kpiDto(
      HeatCalculatorService.Analysis a, List<HeatCalculatorService.GridOverlap> overlaps) {
    return new KpiDto(
        a.coverage(),
        siteMeasuredCount(a),
        peakUhi(a),
        a.hottest() == null ? null : a.hottest().location().name(),
        overlaps.size(),
        a.eligibleSites(),
        a.coverage(),
        a.coverage() + "/" + a.eligibleSites());
  }

  private int siteMeasuredCount(HeatCalculatorService.Analysis a) {
    return (int)
        a.sites().stream().filter(r -> !r.location().reference() && r.uhi() != null).count();
  }

  private Double peakUhi(HeatCalculatorService.Analysis a) {
    return a.sites().stream()
        .filter(r -> !r.location().reference() && r.uhi() != null)
        .map(HeatAnalysisResult::uhi)
        .max(Double::compareTo)
        .orElse(null);
  }

  private WeightsDto weightsDto(HeatCalculatorService.PriorityWeights weights) {
    return new WeightsDto(
        weights.uhi(), weights.vegetation(), weights.builtUp(), weights.road(), weights.traffic());
  }

  private List<GridOverlapDto> overlapDtos(
      List<HeatCalculatorService.GridOverlap> overlaps, List<HeatCalculatorService.Site> sites) {
    return overlaps.stream()
        .map(
            o ->
                new GridOverlapDto(
                    o.gridCell(),
                    o.locationIds().stream()
                        .map(id -> siteName(id, sites))
                        .collect(Collectors.toList()),
                    o.gridCell()
                        + ": "
                        + o.locationIds().stream()
                            .map(id -> siteName(id, sites))
                            .collect(Collectors.joining(", "))
                        + " share Open-Meteo grid cell; modeled readings are not independent site-level observations."))
        .collect(Collectors.toList());
  }

  private String siteName(long id, List<HeatCalculatorService.Site> sites) {
    return sites.stream()
        .filter(s -> s.location().id() == id)
        .map(s -> s.location().name() + " (" + s.location().code() + ")")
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
    var engine = new com.uhims.service.RecommendationEngine();
    List<RecommendationDto> recs = new ArrayList<>();
    for (var rec : engine.forSite(location, ref == null ? null : ref.name())) {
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

  private void handleTrend(
      HttpExchange exchange, String query, long siteId, SessionService.Session session)
      throws IOException, SQLException {
    LocalDate date = parseDate(query, "date", LocalDate.now(ZONE));
    List<HeatCalculatorService.Site> sites = readings.allSites(date);
    TrendChartService.TrendData trend = new TrendChartService().analyze(sites, siteId, date);

    Optional<HeatCalculatorService.Site> selected =
        sites.stream().filter(site -> site.location().id() == siteId).findFirst();
    Optional<HeatCalculatorService.Site> reference =
        sites.stream().filter(site -> site.location().reference()).findFirst();

    TrendDto dto =
        new TrendDto(
            siteId,
            reference.map(s -> s.location().name()).orElse(null),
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
            trendSlot(trend.selectedDirect().night(), trend.selectedModel().night()));
    respondJson(exchange, 200, dto);
  }

  private List<Double> slotValuesList(Double m, Double a, Double n) {
    return java.util.Arrays.asList(m, a, n);
  }

  private TrendSlotDto trendSlot(Double measured, Double modeled) {
    return new TrendSlotDto(measured, modeled);
  }

  /* ---------------------------------------------------------------- mutations */

  private void handleAddReading(HttpExchange exchange, SessionService.Session session)
      throws IOException, SQLException {
    ReadingRequest body = readBody(exchange, ReadingRequest.class);
    if (body.recordedAt() == null) {
      respondError(exchange, 422, "invalid_request", "recordedAt is required.");
      return;
    }
    Instant instant = Instant.parse(body.recordedAt());
    TemperatureReading reading =
        new TemperatureReading(
            body.locationId(), body.temperatureC(), instant, body.source(), body.modelGridCell());
    try (Connection ignored = ConnectionProvider.forRole("admin").open()) {
      int inserted = new ReadingDAO(ConnectionProvider.forRole("admin")).add(reading);
      respondJson(exchange, 200, new ReadingResponse(inserted, inserted == 0));
    }
  }

  private void handleImportCsv(HttpExchange exchange, SessionService.Session session)
      throws IOException, SQLException {
    Map<String, Object> raw = readRawBody(exchange);
    String csv = asString(raw, "csv");
    if (csv == null || csv.isBlank()) {
      respondError(exchange, 422, "invalid_request", "CSV payload is required.");
      return;
    }
    List<Location> locationList = locations.all();
    Path tempFile = Files.createTempFile("uhims-import-", ".csv");
    try {
      Files.writeString(tempFile, csv);
      try (Connection ignored = ConnectionProvider.forRole("admin").open()) {
        CsvImportService.ImportResult result =
            new CsvImportService()
                .importFile(
                    tempFile, locationList, new ReadingDAO(ConnectionProvider.forRole("admin")));
        respondJson(
            exchange,
            200,
            Map.of(
                "imported",
                result.imported(),
                "duplicates",
                result.duplicates(),
                "errors",
                result.errors().stream()
                    .map(entry -> Map.of("row", entry.row(), "reason", entry.reason()))
                    .collect(Collectors.toList())));
      }
    } finally {
      Files.deleteIfExists(tempFile);
    }
  }

  private void handleArchiveSite(HttpExchange exchange, long siteId, SessionService.Session session)
      throws IOException, SQLException {
    try (Connection ignored = ConnectionProvider.forRole("admin").open()) {
      locations.archive(siteId);
      respondJson(exchange, 200, Map.of("archived", siteId));
    }
  }

  /* ---------------------------------------------------------------- reports */

  private void handleReports(HttpExchange exchange, SessionService.Session session)
      throws IOException, SQLException {
    List<ReportDAO.ReportRecord> history = appState.reports().history();
    List<ReportRecordDto> list = new ArrayList<>();
    for (ReportDAO.ReportRecord r : history) {
      list.add(
          new ReportRecordDto(
              r.id(),
              r.generatedAt().toString(),
              r.selectedDate().toString(),
              r.slot(),
              r.hottestName(),
              r.coverage(),
              r.pdfPath(),
              r.pdfSha256(),
              r.pdfPath() != null && Files.isRegularFile(Path.of(r.pdfPath()))));
    }
    respondJson(exchange, 200, new ReportHistoryDto(list));
  }

  private void handleCreateReport(
      HttpExchange exchange, String query, SessionService.Session session)
      throws IOException, SQLException {
    ReportSnapshotRequest body = readBody(exchange, ReportSnapshotRequest.class);
    LocalDate date = body.date() == null ? LocalDate.now(ZONE) : LocalDate.parse(body.date());
    HeatCalculatorService.Slot slot =
        body.slot() == null
            ? HeatCalculatorService.Slot.Afternoon
            : HeatCalculatorService.Slot.valueOf(body.slot());
    List<HeatCalculatorService.Site> sites = readings.allSites(date);
    HeatCalculatorService.Analysis analysis =
        HeatCalculatorService.analyze(sites, date, slot, Instant.now());
    ReportSnapshotService.Snapshot snap = appState.snapshots().create(date, slot, analysis);
    respondJson(
        exchange,
        201,
        new ReportSnapshotResponse(
            snap.id(),
            snap.path().toString(),
            snap.sha256(),
            "/api/reports/" + snap.id() + "/pdf"));
  }

  private void handleReportPdf(HttpExchange exchange, long reportId, SessionService.Session session)
      throws IOException, SQLException {
    Optional<ReportDAO.ReportRecord> record = appState.reports().find(reportId);
    if (record.isEmpty() || record.get().pdfPath() == null) {
      respondError(exchange, 404, "not_found", "Report has no PDF snapshot.");
      return;
    }
    Path path = Path.of(record.get().pdfPath());
    if (!Files.isRegularFile(path)) {
      respondError(exchange, 410, "gone", "PDF snapshot file is no longer available.");
      return;
    }
    byte[] bytes = Files.readAllBytes(path);
    exchange.getResponseHeaders().set("Content-Type", "application/pdf");
    exchange
        .getResponseHeaders()
        .set("Content-Disposition", "attachment; filename=\"uhims-" + reportId + ".pdf\"");
    exchange.sendResponseHeaders(200, bytes.length);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(bytes);
    }
  }

  /* ---------------------------------------------------------------- what-if */

  private void handleWhatIf(HttpExchange exchange, SessionService.Session session)
      throws IOException, SQLException {
    WhatIfRequest body = readBody(exchange, WhatIfRequest.class);
    if (body.locationId() <= 0) {
      respondError(exchange, 422, "invalid_request", "locationId is required.");
      return;
    }
    Location location =
        locations
            .findById(body.locationId())
            .orElseThrow(() -> new IllegalArgumentException("Unknown location id"));

    SimulatorService simulator = new SimulatorService();
    var result =
        simulator.simulate(
            location,
            body.observedUhi() == null ? 0 : body.observedUhi(),
            body.vegetation() == null ? location.vegetation() : body.vegetation(),
            body.pavementAdoption() == null ? 0 : body.pavementAdoption(),
            body.builtMitigation() == null ? 0 : body.builtMitigation(),
            body.traffic() == null ? location.traffic() : body.traffic());

    respondJson(
        exchange,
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

  private void handleCitySummary(HttpExchange exchange) throws IOException {
    respondJson(exchange, 200, citySummary());
  }

  /* ---------------------------------------------------------------- helpers */

  private void respondJson(HttpExchange exchange, int status, Object body) throws IOException {
    String json = gson.toJson(body);
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(bytes);
    }
  }

  private void respondError(HttpExchange exchange, int status, String code, String message)
      throws IOException {
    respondJson(exchange, status, new ErrorDto(message, code, null));
  }

  @SuppressWarnings("unchecked")
  private <T> T readBody(HttpExchange exchange, Class<T> type) throws IOException {
    String text = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    if (text == null || text.isBlank()) {
      try {
        return type.getDeclaredConstructor().newInstance();
      } catch (Exception e) {
        return null;
      }
    }
    Type token = TypeToken.get(type).getType();
    return gson.fromJson(text, token);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> readRawBody(HttpExchange exchange) throws IOException {
    String text = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    if (text == null || text.isBlank()) return Map.of();
    return gson.fromJson(text, Map.class);
  }

  @SuppressWarnings("unchecked")
  private String asString(Map<String, Object> body, String key) {
    Object v = body.get(key);
    return v == null ? null : String.valueOf(v);
  }

  private LocalDate parseDate(String query, String key, LocalDate def) {
    if (query == null) return def;
    for (String param : query.split("&")) {
      String[] kv = param.split("=", 2);
      if (kv.length == 2 && key.equals(kv[0])) {
        try {
          return LocalDate.parse(kv[1]);
        } catch (Exception e) {
          return def;
        }
      }
    }
    return def;
  }

  private HeatCalculatorService.Slot parseSlot(
      String query, String key, HeatCalculatorService.Slot def) {
    if (query == null) return def;
    for (String param : query.split("&")) {
      String[] kv = param.split("=", 2);
      if (kv.length == 2 && key.equals(kv[0])) {
        try {
          String value = java.net.URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
          return switch (value) {
            case "06:00", "Morning" -> HeatCalculatorService.Slot.Morning;
            case "14:00", "Afternoon" -> HeatCalculatorService.Slot.Afternoon;
            case "21:00", "Night" -> HeatCalculatorService.Slot.Night;
            default -> HeatCalculatorService.Slot.valueOf(value);
          };
        } catch (Exception e) {
          return def;
        }
      }
    }
    return def;
  }

  private String sessionCookie(String sessionId) {
    return AppState.SESSION_COOKIE
        + "="
        + sessionId
        + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=28800";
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

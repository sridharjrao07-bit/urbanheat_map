package com.uhims.api;

import com.google.gson.annotations.SerializedName;

/** Flat, consistent error envelope: { "error": "...", "code": "...", "details": "..." }. */
record ErrorDto(String error, String code, @SerializedName("details") String details) {}

/** Health check payload returned by GET /api/health. */
record HealthDto(
    boolean ok,
    String server,
    boolean database,
    Integer port,
    Integer wardCount,
    String flywayVersion,
    String time,
    String authenticatedRole) {}

/** Session payload returned by GET /api/session and GET /api/auth/me. */
record SessionDto(
    boolean authenticated, String sessionId, String username, String role, boolean readOnly) {}

/** A single monitoring site with its current analysis values. */
record SiteDto(
    long id,
    String code,
    String name,
    double latitude,
    double longitude,
    String areaType,
    boolean reference,
    double vegetation,
    double builtUp,
    double roadCoverage,
    double traffic,
    Double temperatureC,
    Double uhiC,
    Double baselineC,
    String provenance,
    String zone,
    Double priority,
    Integer roundedPriority,
    String tier,
    String gridCell,
    String gridWarning,
    String unavailableReason,
    SiteReferenceDto nearestReference,
    java.util.List<RecommendationDto> recommendations) {}

/** Nearest green reference site for a monitored site. */
record SiteReferenceDto(String name, double distanceKm) {}

/** Screening recommendation for a site. */
record RecommendationDto(String text, String reason) {}

/** Priority weighting configuration. */
record WeightsDto(double uhi, double vegetation, double builtUp, double road, double traffic) {}

/** Grid-cell spatial-independence warning metadata. */
record GridOverlapDto(String gridCell, java.util.List<String> siteNames, String message) {}

/** Baseline result for the selected date/slot. */
record BaselineDto(Double temperatureC, String displayText) {}

/** KPI summary for the dashboard. */
record KpiDto(
    int measuredSites,
    int measuredReadings,
    Double peakMeasuredUhiC,
    String peakSiteName,
    int gridWarnings,
    int eligibleSites,
    int coverage,
    String coverageLabel) {}

/** Bootstrap payload returned by GET /api/bootstrap. */
record BootstrapDto(
    String serverTime,
    HealthDto database,
    SessionDto session,
    String date,
    String slot,
    String latestDate,
    BaselineDto baseline,
    KpiDto kpis,
    WeightsDto weights,
    java.util.List<SiteDto> sites,
    java.util.List<GridOverlapDto> spatialWarnings,
    java.util.List<WeatherContextDto> weatherContext) {}

/** Trend slot values (measured vs modeled context). */
record TrendSlotDto(Double measured, Double modeled) {}

/** Trend payload returned by GET /api/sites/{id}/trend. */
record TrendDto(
    long siteId,
    String referenceName,
    java.util.List<Integer> hours,
    java.util.List<Double> siteMeasured,
    java.util.List<Double> referenceMeasured,
    java.util.List<Double> siteModeled,
    java.util.List<Double> referenceModeled,
    TrendSlotDto morning,
    TrendSlotDto afternoon,
    TrendSlotDto night) {}

/** Request to record a single temperature reading. */
record ReadingRequest(
    long locationId, double temperatureC, String recordedAt, String source, String modelGridCell) {}

/** Response for a single reading insert. */
record ReadingResponse(int inserted, boolean duplicate) {}

/** Request to create a traceable PDF snapshot report. */
record ReportSnapshotRequest(String date, String slot) {}

/** Response for report snapshot creation. */
record ReportSnapshotResponse(long id, String path, String sha256, String downloadUrl) {}

/** A report-history row. */
record ReportRecordDto(
    long id,
    String generatedAt,
    String selectedDate,
    String slot,
    String hottestName,
    String coverage,
    String pdfPath,
    String pdfSha256,
    boolean available) {}

/** Report history listing. */
record ReportHistoryDto(java.util.List<ReportRecordDto> reports) {}

/**
 * City-scale Landsat summary payload returned by GET /api/city/summary and /api/landsat/metrics.
 */
record CitySummaryDto(
    String sceneId,
    String date,
    double supportM,
    int wardCount,
    java.util.Map<String, ModelMetricsDto> models,
    String configUrl,
    String predictionUrl,
    String satelliteUrl,
    java.util.List<String> caveats) {}

/** Per-model holdout metrics. */
record ModelMetricsDto(double r2, double rmseC) {}

/** Weather context for a single site (MODELED context, never enters measured UHI). */
record WeatherContextDto(
    long locationId, String name, Double temperatureC, String modelGridCell, String source) {}

/** What-if screening request (never mutates persisted rows). */
record WhatIfRequest(
    long locationId,
    Double observedUhi,
    Double vegetation,
    Double pavementAdoption,
    Double builtMitigation,
    Double traffic) {}

/** What-if screening response. */
record WhatIfResponse(
    long locationId,
    double baselineScore,
    double scenarioScore,
    int delta,
    String baselineTier,
    String scenarioTier,
    boolean persistedUnchanged,
    String label) {}

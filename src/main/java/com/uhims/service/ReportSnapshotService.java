package com.uhims.service;

import com.google.gson.Gson;
import com.uhims.dao.ReportDAO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

/** Writes a real PDF and persists its path, digest, weights, and provenance as one snapshot. */
public class ReportSnapshotService {
  private final ReportDAO reports;
  private final PdfReportService pdf;
  private final Path directory;
  private final Gson gson = new Gson();

  public ReportSnapshotService(ReportDAO reports, PdfReportService pdf, Path directory) {
    this.reports = java.util.Objects.requireNonNull(reports);
    this.pdf = java.util.Objects.requireNonNull(pdf);
    this.directory = java.util.Objects.requireNonNull(directory);
  }

  public static Path defaultDirectory() {
    String configured = System.getProperty("uhims.reports.dir");
    if (configured != null && !configured.isBlank()) return Path.of(configured);
    return Path.of(System.getProperty("user.home"), ".uhims", "reports");
  }

  public record Snapshot(long id, Path path, String sha256) {}

  public Snapshot create(
      LocalDate date, HeatCalculatorService.Slot slot, HeatCalculatorService.Analysis analysis)
      throws IOException, SQLException {
    Files.createDirectories(directory);
    Path path =
        directory.resolve(
            "uhims-"
                + date
                + "-"
                + slot
                + "-"
                + UUID.randomUUID().toString().substring(0, 8)
                + ".pdf");
    boolean persisted = false;
    try {
      pdf.export(path, date, slot, analysis);
      String sha256 = sha256(path);
      var weights = HeatCalculatorService.priorityWeights();
      String weightsJson = gson.toJson(weights);
      String provenanceJson =
          gson.toJson(
              Map.of(
                  "generatedAt", Instant.now().toString(),
                  "baseline", analysis.baselineResult().displayText(),
                  "dataSources", analysis.dataSources(),
                  "spatialWarnings", analysis.spatialWarnings(),
                  "caveat",
                      "Screening snapshot; modeled and illustrative tiers never enter measured UHI."));
      long id =
          reports.saveSnapshot(
              date,
              slot,
              analysis,
              "Traceable PDF snapshot; SHA-256 " + sha256,
              path.toAbsolutePath().normalize().toString(),
              sha256,
              weightsJson,
              provenanceJson);
      persisted = true;
      return new Snapshot(id, path, sha256);
    } finally {
      if (!persisted) Files.deleteIfExists(path);
    }
  }

  private String sha256(Path path) throws IOException {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(Files.readAllBytes(path)));
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 is unavailable", exception);
    }
  }
}

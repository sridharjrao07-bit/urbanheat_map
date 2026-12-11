package com.uhims.dao;

import com.uhims.model.HeatAnalysisResult;
import com.uhims.service.HeatCalculatorService;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class ReportDAO {
  private final ConnectionProvider connectionProvider;

  public ReportDAO() {
    this(ConnectionProvider.applicationDefault());
  }

  public ReportDAO(ConnectionProvider connectionProvider) {
    this.connectionProvider = java.util.Objects.requireNonNull(connectionProvider);
  }

  public long save(
      LocalDate date,
      HeatCalculatorService.Slot slot,
      HeatCalculatorService.Analysis analysis,
      String notes)
      throws SQLException {
    return saveSnapshot(date, slot, analysis, notes, null, null, null, null);
  }

  public long saveSnapshot(
      LocalDate date,
      HeatCalculatorService.Slot slot,
      HeatCalculatorService.Analysis analysis,
      String notes,
      String pdfPath,
      String pdfSha256,
      String weightsJson,
      String provenanceJson)
      throws SQLException {
    String query =
        "INSERT INTO analysis_reports(selected_date,selected_slot,reference_temp_c,"
            + "baseline_provenance,hottest_location_id,hottest_location_name,max_uhi,avg_city_temp,"
            + "site_coverage,notes,pdf_path,pdf_sha256,weights_json,provenance_json) "
            + "VALUES(?,?::reading_time_slot,?,?,?,?,?,?,?,?,?,?,?::jsonb,?::jsonb) RETURNING report_id";
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(query)) {
      statement.setDate(1, Date.valueOf(date));
      statement.setString(2, slot.name());
      if (analysis.baseline() == null) statement.setNull(3, Types.DOUBLE);
      else statement.setDouble(3, analysis.baseline());
      statement.setString(4, analysis.baselineResult().displayText());
      if (analysis.hottest() == null) statement.setNull(5, Types.BIGINT);
      else statement.setLong(5, analysis.hottest().location().id());
      statement.setString(
          6, analysis.hottest() == null ? null : analysis.hottest().location().name());
      Double maxUhi =
          analysis.sites().stream()
              .filter(result -> !result.location().reference() && result.uhi() != null)
              .map(HeatAnalysisResult::uhi)
              .max(Double::compareTo)
              .orElse(null);
      if (maxUhi == null) statement.setNull(7, Types.DOUBLE);
      else statement.setDouble(7, maxUhi);
      if (analysis.meanTemperature() == null) statement.setNull(8, Types.DOUBLE);
      else statement.setDouble(8, analysis.meanTemperature());
      statement.setString(9, analysis.coverage() + "/" + analysis.eligibleSites());
      statement.setString(10, notes);
      statement.setString(11, pdfPath);
      statement.setString(12, pdfSha256);
      statement.setString(13, weightsJson);
      statement.setString(14, provenanceJson);
      try (ResultSet result = statement.executeQuery()) {
        result.next();
        return result.getLong(1);
      }
    }
  }

  public record ReportRecord(
      long id,
      java.time.Instant generatedAt,
      LocalDate selectedDate,
      String slot,
      String hottestName,
      String coverage,
      String pdfPath,
      String pdfSha256) {}

  public List<ReportRecord> history() throws SQLException {
    String sql =
        "SELECT report_id,generated_at,selected_date,selected_slot::text,hottest_location_name,"
            + "site_coverage,pdf_path,pdf_sha256 FROM analysis_reports ORDER BY generated_at DESC";
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql);
        ResultSet result = statement.executeQuery()) {
      List<ReportRecord> rows = new ArrayList<>();
      while (result.next()) rows.add(read(result));
      return rows;
    }
  }

  public Optional<ReportRecord> find(long id) throws SQLException {
    String sql =
        "SELECT report_id,generated_at,selected_date,selected_slot::text,hottest_location_name,"
            + "site_coverage,pdf_path,pdf_sha256 FROM analysis_reports WHERE report_id=?";
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setLong(1, id);
      try (ResultSet result = statement.executeQuery()) {
        return result.next() ? Optional.of(read(result)) : Optional.empty();
      }
    }
  }

  private ReportRecord read(ResultSet result) throws SQLException {
    Timestamp generated = result.getTimestamp(2);
    return new ReportRecord(
        result.getLong(1),
        generated.toInstant(),
        result.getDate(3).toLocalDate(),
        result.getString(4),
        result.getString(5),
        result.getString(6),
        result.getString(7),
        result.getString(8));
  }
}

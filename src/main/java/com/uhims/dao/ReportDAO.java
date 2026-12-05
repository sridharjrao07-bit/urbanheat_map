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
    String query =
        "INSERT INTO analysis_reports(selected_date,selected_slot,reference_temp_c,baseline_provenance,hottest_location_id,hottest_location_name,max_uhi,avg_city_temp,site_coverage,notes) VALUES(?,?::reading_time_slot,?,?,?,?,?,?,?,?) RETURNING report_id";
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
      String coverage) {}

  public java.util.List<ReportRecord> history() throws SQLException {
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement =
            connection.prepareStatement(
                "SELECT report_id,generated_at,selected_date,selected_slot::text,hottest_location_name,site_coverage FROM analysis_reports ORDER BY generated_at DESC");
        ResultSet result = statement.executeQuery()) {
      java.util.List<ReportRecord> rows = new java.util.ArrayList<>();
      while (result.next()) {
        Timestamp generated = result.getTimestamp(2);
        rows.add(
            new ReportRecord(
                result.getLong(1),
                generated.toInstant(),
                result.getDate(3).toLocalDate(),
                result.getString(4),
                result.getString(5),
                result.getString(6)));
      }
      return rows;
    }
  }
}

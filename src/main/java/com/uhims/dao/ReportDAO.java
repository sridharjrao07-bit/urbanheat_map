package com.uhims.dao;

import com.uhims.config.DatabaseConnection;
import com.uhims.model.HeatAnalysisResult;
import com.uhims.service.HeatCalculatorService;
import java.sql.*;
import java.time.*;

public class ReportDAO {
  public long save(
      LocalDate date,
      HeatCalculatorService.Slot slot,
      HeatCalculatorService.Analysis a,
      String notes)
      throws SQLException {
    String q =
        "INSERT INTO analysis_reports(selected_date,selected_slot,reference_temp_c,baseline_provenance,hottest_location_id,hottest_location_name,max_uhi,avg_city_temp,site_coverage,notes) VALUES(?,?::reading_time_slot,?,?,?,?,?,?,?,?) RETURNING report_id";
    try (Connection c = DatabaseConnection.open();
        PreparedStatement p = c.prepareStatement(q)) {
      p.setDate(1, Date.valueOf(date));
      p.setString(2, slot.name());
      if (a.baseline() == null) p.setNull(3, Types.DOUBLE);
      else p.setDouble(3, a.baseline());
      p.setString(4, a.baselineResult().displayText());
      if (a.hottest() == null) p.setNull(5, Types.BIGINT);
      else p.setLong(5, a.hottest().location().id());
      p.setString(6, a.hottest() == null ? null : a.hottest().location().name());
      Double maxUhi =
          a.sites().stream()
              .filter(x -> !x.location().reference() && x.uhi() != null)
              .map(HeatAnalysisResult::uhi)
              .max(Double::compareTo)
              .orElse(null);
      if (maxUhi == null) p.setNull(7, Types.DOUBLE);
      else p.setDouble(7, maxUhi);
      if (a.meanTemperature() == null) p.setNull(8, Types.DOUBLE);
      else p.setDouble(8, a.meanTemperature());
      p.setString(9, a.coverage() + "/" + a.eligibleSites());
      p.setString(10, notes);
      try (ResultSet r = p.executeQuery()) {
        r.next();
        return r.getLong(1);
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
    try (Connection c = DatabaseConnection.open();
        PreparedStatement p =
            c.prepareStatement(
                "SELECT report_id,generated_at,selected_date,selected_slot::text,hottest_location_name,site_coverage FROM analysis_reports ORDER BY generated_at DESC");
        ResultSet r = p.executeQuery()) {
      java.util.List<ReportRecord> rows = new java.util.ArrayList<>();
      while (r.next()) {
        Timestamp generated = r.getTimestamp(2);
        rows.add(
            new ReportRecord(
                r.getLong(1),
                generated.toInstant(),
                r.getDate(3).toLocalDate(),
                r.getString(4),
                r.getString(5),
                r.getString(6)));
      }
      return rows;
    }
  }
}

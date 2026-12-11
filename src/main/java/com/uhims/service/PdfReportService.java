package com.uhims.service;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.uhims.model.HeatAnalysisResult;
import com.uhims.model.ReadingSource;
import com.uhims.model.Recommendation;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

public class PdfReportService {
  public void export(
      Path path,
      LocalDate date,
      HeatCalculatorService.Slot slot,
      HeatCalculatorService.Analysis analysis)
      throws IOException {
    Document document = new Document();
    try (OutputStream output = Files.newOutputStream(path)) {
      PdfWriter.getInstance(document, output);
      document.open();
      document.add(
          new Paragraph(
              "Bengaluru Urban Heat Monitor", FontFactory.getFont(FontFactory.HELVETICA_BOLD, 17)));
      document.add(
          new Paragraph(
              "Selected date: "
                  + analysis.analyzedDate()
                  + " | Slot: "
                  + slot
                  + " (Asia/Kolkata)"));
      document.add(new Paragraph("Generated at: " + java.time.Instant.now() + " (UTC)"));
      var weights = HeatCalculatorService.priorityWeights();
      document.add(
          new Paragraph(
              "Active screening weights: UHI "
                  + weights.uhi()
                  + " | vegetation "
                  + weights.vegetation()
                  + " | built-up "
                  + weights.builtUp()
                  + " | road "
                  + weights.road()
                  + " | traffic "
                  + weights.traffic()
                  + ". What-if scenarios are screening aids, not cooling forecasts."));
      document.add(
          new Paragraph(
              "Illustrative project thresholds. Point-based monitored readings; not a continuous heat surface or citywide estimate."));
      document.add(
          new Paragraph(
              "Baseline: "
                  + analysis.baselineResult().displayText()
                  + " | T_ref: "
                  + format(analysis.baseline())));
      document.add(
          new Paragraph(
              "Reference sites contribute to the baseline and are not scored against it."));
      document.add(
          new Paragraph(
              "Coverage: "
                  + analysis.coverage()
                  + " / "
                  + analysis.eligibleSites()
                  + " monitored non-reference sites"));
      document.add(
          new Paragraph(
              "Data sources for this slot: "
                  + (analysis.dataSources().isEmpty()
                      ? "Unavailable"
                      : String.join(", ", analysis.dataSources()))));
      if (analysis.dataSources().contains(ReadingSource.OPEN_METEO_API.label())) {
        document.add(
            new Paragraph(
                "Open-Meteo values are gridded model estimates, not field observations. Sites returned at the same model grid center share a modeled input; their temperature difference does not resolve site-scale UHI."));
      }
      if (analysis.dataSources().stream()
          .anyMatch(
              source ->
                  source.equals(ReadingSource.SEED.label())
                      || source.equals(ReadingSource.SYNTHETIC.label()))) {
        document.add(
            new Paragraph(
                "Seed and synthetic readings are illustrative examples, not measurements; they are excluded from baseline, UHI, and priority calculations."));
      }
      for (String warning : analysis.spatialWarnings()) document.add(new Paragraph(warning));
      document.add(
          new Paragraph(
              "Mean across monitored non-reference sites: "
                  + format(analysis.meanTemperature())
                  + " °C | Mean UHI: "
                  + format(analysis.meanUhi())
                  + " °C | Maximum monitored UHI: "
                  + format(maxUhi(analysis.sites()))
                  + " °C"));

      PdfPTable sites = new PdfPTable(8);
      sites.setWidthPercentage(100);
      for (String heading :
          List.of(
              "Site",
              "Temperature °C",
              "UHI °C",
              "UHI contribution",
              "Zone",
              "Priority",
              "Measured evidence",
              "Action tier")) {
        sites.addCell(heading);
      }
      for (HeatAnalysisResult result : analysis.sites()) {
        if (result.location().reference()) continue;
        sites.addCell(result.location().name());
        sites.addCell(format(result.temperatureC()));
        sites.addCell(format(result.uhi()));
        sites.addCell(
            result.uhi() == null
                ? "Unavailable"
                : format(HeatCalculatorService.uhiContribution(result.uhi())));
        sites.addCell(result.zone());
        sites.addCell(
            result.priority() == null ? "Unavailable" : Integer.toString(result.roundedPriority()));
        sites.addCell(
            result.uhi() == null ? "Unavailable; context only" : "Eligible measured pair");
        sites.addCell(result.tier());
      }
      document.add(sites);
      addSensitivity(document, analysis.sites());

      RecommendationEngine engine = new RecommendationEngine();
      for (HeatAnalysisResult result : analysis.sites()) {
        if (result.location().reference()) continue;
        var recommendations = engine.forSite(result.location(), null);
        String text =
            recommendations.isEmpty()
                ? "No listed local rule was triggered."
                : String.join("; ", recommendations.stream().map(Recommendation::text).toList());
        document.add(
            new Paragraph(
                "Recommendations for "
                    + result.location().name()
                    + " (local factors are potential contributors, not measured correlations): "
                    + text));
      }
      document.add(
          new Paragraph(
              "Interpretation: local land-use and traffic rules are screening prompts, not measured correlations or causal evidence. Missing readings and baselines are unavailable, never zero."));
      document.add(
          new Paragraph(
              "Night groups 18:00 through 05:59 with the night that began the prior evening; post-midnight readings belong to the previous local date."));
      document.add(
          new Paragraph(
              "SDG alignment: SDG 11 Sustainable Cities and Communities; SDG 13 Climate Action."));
      document.close();
    } catch (DocumentException e) {
      throw new IOException("PDF export failed.", e);
    }
  }

  private void addSensitivity(Document document, List<HeatAnalysisResult> results)
      throws DocumentException {
    List<PrioritySensitivityService.RankRange> ranges =
        new PrioritySensitivityService().analyze(results);
    if (ranges.isEmpty()) return;
    document.add(
        new Paragraph(
            "Priority sensitivity: each configured weight varied independently by ±20%; all weights were renormalized. Rank ranges show how this heuristic screening order can change."));
    PdfPTable table = new PdfPTable(4);
    table.setWidthPercentage(70);
    for (String heading : List.of("Site", "Base rank", "Best rank", "Worst rank"))
      table.addCell(heading);
    for (var range : ranges) {
      table.addCell(range.site());
      table.addCell(Integer.toString(range.baseRank()));
      table.addCell(Integer.toString(range.bestRank()));
      table.addCell(Integer.toString(range.worstRank()));
    }
    document.add(table);
    document.add(
        new Paragraph("Weights are heuristic and not calibrated against field observations."));
  }

  private Double maxUhi(List<HeatAnalysisResult> results) {
    return results.stream()
        .filter(result -> !result.location().reference() && result.uhi() != null)
        .map(HeatAnalysisResult::uhi)
        .max(Double::compareTo)
        .orElse(null);
  }

  private String format(Double value) {
    return value == null ? "Unavailable" : String.format(Locale.ROOT, "%.2f", value);
  }
}

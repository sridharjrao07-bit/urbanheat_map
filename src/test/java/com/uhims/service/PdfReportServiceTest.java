package com.uhims.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.uhims.model.Location;
import com.uhims.model.TemperatureReading;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfReportServiceTest {
  @TempDir Path temp;

  @Test
  void pdfUsesValuesFromTheSharedAnalysisSnapshot() throws Exception {
    LocalDate d = LocalDate.of(2025, 8, 15);
    Instant at = d.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    Location ref = new Location(1, "R", "Park", 12, 77, "Green/Reference", true, 70, 10, 5, 20);
    Location city = new Location(2, "C", "Market", 12, 77, "Commercial", false, 10, 60, 20, 80);
    var sites =
        List.of(
            new HeatCalculatorService.Site(ref, List.of(new TemperatureReading(1, 25, at, "CSV"))),
            new HeatCalculatorService.Site(
                city, List.of(new TemperatureReading(2, 31, at, "CSV"))));
    var snapshot =
        HeatCalculatorService.analyze(
            sites, d, HeatCalculatorService.Slot.Afternoon, at.plusSeconds(1));
    Path pdf = temp.resolve("report.pdf");
    new PdfReportService()
        .export(pdf, d.plusDays(1), HeatCalculatorService.Slot.Afternoon, snapshot);
    PdfReader reader = new PdfReader(Files.readAllBytes(pdf));
    String text;
    try {
      text = new PdfTextExtractor(reader).getTextFromPage(1);
    } finally {
      reader.close();
    }
    assertTrue(text.contains("31.00"));
    assertTrue(text.contains("6.00"));
    assertTrue(text.contains("Urban Heat Island Screening — Bengaluru"));
    assertTrue(text.contains("Nearest reference readings within 30 minutes"));
    assertTrue(
        text.contains("Reference sites contribute to the baseline and are not scored against it."));
    assertTrue(text.contains("Coverage: 1 / 1 monitored non-reference sites"));
    assertTrue(text.contains("Selected date: " + d + " | Slot: Afternoon"));
  }

  @Test
  void pdfIncludesDataQualityWarningsForManualObservations() throws Exception {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant at = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    Location reference =
        new Location(11, "R", "Park", 12, 77, "Green/Reference", true, 70, 10, 5, 20);
    Location site = new Location(12, "C", "Market", 12, 77, "Commercial", false, 10, 60, 20, 80);
    var analysis =
        HeatCalculatorService.analyze(
            List.of(
                new HeatCalculatorService.Site(
                    reference, List.of(new TemperatureReading(11, 30, at, "Manual"))),
                new HeatCalculatorService.Site(
                    site, List.of(new TemperatureReading(12, 25, at, "Manual")))),
            date,
            HeatCalculatorService.Slot.Afternoon,
            at.plusSeconds(1));
    Path pdf = temp.resolve("warning.pdf");
    new PdfReportService().export(pdf, date, HeatCalculatorService.Slot.Afternoon, analysis);
    PdfReader reader = new PdfReader(Files.readAllBytes(pdf));
    String text;
    try {
      text = new PdfTextExtractor(reader).getTextFromPage(1);
    } finally {
      reader.close();
    }
    assertTrue(text.contains("cooler than the green reference baseline"));
  }

  @Test
  void pdfLabelsSeedReadingsAsIllustrativeNotMeasured(@TempDir Path temp) throws Exception {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant at = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    Location location =
        new Location(21, "S", "Sample", 12, 77, "Residential", false, 20, 50, 15, 60);
    var analysis =
        HeatCalculatorService.analyze(
            List.of(
                new HeatCalculatorService.Site(
                    location, List.of(new TemperatureReading(21, 29, at, "Seed")))),
            date,
            HeatCalculatorService.Slot.Afternoon,
            at.plusSeconds(1));
    Path pdf = temp.resolve("seed.pdf");
    new PdfReportService().export(pdf, date, HeatCalculatorService.Slot.Afternoon, analysis);
    PdfReader reader = new PdfReader(Files.readAllBytes(pdf));
    String text;
    try {
      text = new PdfTextExtractor(reader).getTextFromPage(1);
    } finally {
      reader.close();
    }
    assertTrue(text.contains("Seed"));
    assertTrue(text.contains("illustrative examples, not measurements"));
  }
}

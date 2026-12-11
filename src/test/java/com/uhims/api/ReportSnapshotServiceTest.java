package com.uhims.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.dao.ReportDAO;
import com.uhims.model.Location;
import com.uhims.model.TemperatureReading;
import com.uhims.service.HeatCalculatorService;
import com.uhims.service.PdfReportService;
import com.uhims.service.ReportSnapshotService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportSnapshotServiceTest {
  @TempDir Path temp;

  @Test
  void createsPdfPersistsSnapshotAndDigest() throws Exception {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant at = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    Location ref = new Location(1, "R", "Park", 12, 77, "Green/Reference", true, 70, 10, 5, 20);
    Location city = new Location(2, "C", "Market", 12, 77, "Commercial", false, 10, 60, 20, 80);
    var sites =
        List.of(
            new HeatCalculatorService.Site(ref, List.of(new TemperatureReading(1, 25, at, "CSV"))),
            new HeatCalculatorService.Site(
                city, List.of(new TemperatureReading(2, 31, at, "CSV"))));
    HeatCalculatorService.Analysis analysis =
        HeatCalculatorService.analyze(
            sites, date, HeatCalculatorService.Slot.Afternoon, at.plusSeconds(1));

    Path fakePdfSource = temp.resolve("fake.pdf");
    Files.writeString(fakePdfSource, "%PDF-1.4 fake");
    PdfReportService fakePdfService =
        new PdfReportService() {
          @Override
          public void export(
              Path path,
              LocalDate d,
              HeatCalculatorService.Slot s,
              HeatCalculatorService.Analysis a)
              throws IOException {
            Files.copy(fakePdfSource, path);
          }
        };

    AtomicReference<ReportDAO.ReportRecord> captured = new AtomicReference<>();
    ReportDAO fakeDao =
        new ReportDAO() {
          @Override
          public long saveSnapshot(
              LocalDate d,
              HeatCalculatorService.Slot s,
              HeatCalculatorService.Analysis a,
              String notes,
              String pdfPath,
              String pdfSha256,
              String weightsJson,
              String provenanceJson) {
            captured.set(
                new ReportDAO.ReportRecord(
                    42, Instant.now(), d, s.name(), null, null, pdfPath, pdfSha256));
            return 42;
          }
        };

    ReportSnapshotService service =
        new ReportSnapshotService(fakeDao, fakePdfService, temp.resolve("reports"));
    ReportSnapshotService.Snapshot snap =
        service.create(date, HeatCalculatorService.Slot.Afternoon, analysis);

    assertNotNull(snap.path());
    assertTrue(Files.isRegularFile(snap.path()));
    assertNotNull(snap.sha256());
    assertEquals(42, snap.id());
    assertNotNull(captured.get());
    assertTrue(captured.get().pdfPath().endsWith(".pdf"));
    assertEquals(snap.sha256(), captured.get().pdfSha256());
  }
}

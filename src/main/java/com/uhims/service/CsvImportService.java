package com.uhims.service;

import com.opencsv.CSVReader;
import com.opencsv.exceptions.CsvValidationException;
import com.uhims.dao.ReadingWriter;
import com.uhims.model.Location;
import com.uhims.model.ReadingSource;
import com.uhims.model.TemperatureReading;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class CsvImportService {
  public record RowError(int row, String reason) {}

  public record ImportResult(int imported, int duplicates, List<RowError> errors) {}

  private record ParsedRow(TemperatureReading reading) {}

  public static boolean isDuplicate(Set<String> seen, String locationInstantKey) {
    return !seen.add(locationInstantKey);
  }

  public ImportResult importFile(Path path, List<Location> locations, ReadingWriter dao)
      throws IOException {
    try (Reader input = Files.newBufferedReader(path)) {
      return importReader(input, locations, dao);
    }
  }

  /** Parses CSV from any reader without creating a temporary file. */
  public ImportResult importReader(Reader input, List<Location> locations, ReadingWriter dao)
      throws IOException {
    Map<String, Location> byCode = new HashMap<>();
    locations.forEach(location -> byCode.put(location.code(), location));
    Set<String> seen = new HashSet<>();
    List<ParsedRow> validRows = new ArrayList<>();
    List<RowError> errors = new ArrayList<>();
    int duplicates = 0;
    int rowNumber = 1;

    try (CSVReader reader = new CSVReader(input)) {
      String[] header = reader.readNext();
      if (header != null && header.length > 0) header[0] = header[0].replace("\uFEFF", "");
      boolean hasSource =
          header != null
              && Arrays.equals(
                  header, new String[] {"location_code", "recorded_at", "temperature_c", "source"});
      boolean hasGridCell =
          header != null
              && Arrays.equals(
                  header,
                  new String[] {
                    "location_code", "recorded_at", "temperature_c", "source", "model_grid_cell"
                  });
      boolean basic =
          header != null
              && Arrays.equals(
                  header, new String[] {"location_code", "recorded_at", "temperature_c"});
      if (!basic && !hasSource && !hasGridCell) {
        throw new IOException(
            "Expected header: location_code,recorded_at,temperature_c (source column is optional)");
      }

      String[] values;
      while ((values = reader.readNext()) != null) {
        rowNumber++;
        if (Arrays.stream(values).allMatch(value -> value == null || value.isBlank())) continue;
        try {
          ParsedRow parsed = parseRow(values, hasSource || hasGridCell, hasGridCell, byCode);
          String key = parsed.reading().locationId() + "/" + parsed.reading().recordedAt();
          if (isDuplicate(seen, key)) duplicates++;
          else validRows.add(parsed);
        } catch (RuntimeException e) {
          errors.add(
              new RowError(rowNumber, e.getMessage() == null ? "Invalid row" : e.getMessage()));
        }
      }
    } catch (CsvValidationException e) {
      throw new IOException("CSV row format is invalid.", e);
    }

    List<TemperatureReading> readings = validRows.stream().map(ParsedRow::reading).toList();
    try {
      int inserted = dao.addAll(readings);
      duplicates += readings.size() - inserted;
      return new ImportResult(inserted, duplicates, List.copyOf(errors));
    } catch (SQLException e) {
      throw new IOException(
          "Could not save CSV readings. Check the database connection and schema migration.", e);
    }
  }

  private ParsedRow parseRow(
      String[] values, boolean hasSource, boolean hasGridCell, Map<String, Location> byCode) {
    int expectedColumns = hasGridCell ? 5 : (hasSource ? 4 : 3);
    if (values.length != expectedColumns)
      throw new IllegalArgumentException("Expected " + expectedColumns + " columns");
    Location location = byCode.get(values[0].trim());
    if (location == null) throw new IllegalArgumentException("Unknown location code");
    Instant recordedAt = OffsetDateTime.parse(values[1].trim()).toInstant();
    if (recordedAt.isAfter(Instant.now()))
      throw new IllegalArgumentException("Recorded time cannot be in the future");
    double temperature = Double.parseDouble(values[2].trim());
    if (!Double.isFinite(temperature))
      throw new IllegalArgumentException("Temperature must be finite");
    ReadingSource source =
        hasSource ? ReadingSource.fromLabel(values[3].trim()) : ReadingSource.CSV;
    String modelGridCell = hasGridCell ? values[4].trim() : null;
    if (modelGridCell != null && modelGridCell.isEmpty()) modelGridCell = null;
    return new ParsedRow(
        new TemperatureReading(location.id(), temperature, recordedAt, source, modelGridCell));
  }
}

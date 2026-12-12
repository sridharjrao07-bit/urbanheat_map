package com.uhims.dao;

import com.uhims.model.TemperatureConstraints;
import com.uhims.model.TemperatureReading;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

@FunctionalInterface
public interface ReadingWriter {
  int add(TemperatureReading reading) throws SQLException;

  static void validateForWrite(TemperatureReading reading) {
    TemperatureConstraints.validate(reading.temperatureC());
    if (reading.recordedAt().isAfter(Instant.now()))
      throw new IllegalArgumentException("Recorded time cannot be in the future");
  }

  /** Returns the number of rows newly inserted. Database implementations should batch this. */
  default int addAll(List<TemperatureReading> readings) throws SQLException {
    readings.forEach(ReadingWriter::validateForWrite);
    int inserted = 0;
    for (TemperatureReading reading : readings) inserted += add(reading);
    return inserted;
  }
}

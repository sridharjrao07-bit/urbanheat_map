package com.uhims.dao;

import com.uhims.model.TemperatureReading;
import java.sql.SQLException;
import java.util.List;

@FunctionalInterface
public interface ReadingWriter {
  int add(TemperatureReading reading) throws SQLException;

  /** Returns the number of rows newly inserted. Database implementations should batch this. */
  default int addAll(List<TemperatureReading> readings) throws SQLException {
    int inserted = 0;
    for (TemperatureReading reading : readings) inserted += add(reading);
    return inserted;
  }
}

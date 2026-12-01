package com.uhims.dao;

import com.uhims.model.TemperatureReading;
import java.sql.SQLException;
import java.util.List;

@FunctionalInterface
public interface ReadingWriter {
  void add(TemperatureReading reading) throws SQLException;

  /** Returns the number of rows newly inserted. Database implementations should batch this. */
  default int addAll(List<TemperatureReading> readings) throws SQLException {
    for (TemperatureReading reading : readings) add(reading);
    return readings.size();
  }
}

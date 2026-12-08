package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uhims.model.TemperatureReading;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class ReadingDAOWriteValidationTest {
  @Test
  void rejectsFutureReadingBeforeOpeningConnection() {
    AtomicBoolean connectionOpened = new AtomicBoolean();
    ReadingDAO dao =
        new ReadingDAO(
            () -> {
              connectionOpened.set(true);
              throw new java.sql.SQLException("connection should not be needed");
            });
    TemperatureReading future =
        new TemperatureReading(1, 25, Instant.now().plusSeconds(60), "Manual");

    assertThrows(IllegalArgumentException.class, () -> dao.add(future));
    assertFalse(connectionOpened.get());
  }

  @Test
  void validatesEntireBatchBeforeOpeningConnection() {
    AtomicBoolean connectionOpened = new AtomicBoolean();
    ReadingDAO dao =
        new ReadingDAO(
            () -> {
              connectionOpened.set(true);
              throw new java.sql.SQLException("connection should not be needed");
            });
    List<TemperatureReading> readings =
        List.of(
            new TemperatureReading(1, 25, Instant.now().minusSeconds(60), "Manual"),
            new TemperatureReading(2, 25, Instant.now().plusSeconds(60), "Manual"));

    assertThrows(IllegalArgumentException.class, () -> dao.addAll(readings));
    assertFalse(connectionOpened.get());
  }
}

package com.uhims.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class CollectionPaneValidationTest {
  @Test
  void nullDateIsReportedAsUserInputError() {
    IllegalArgumentException error =
        assertThrows(
            IllegalArgumentException.class,
            () -> CollectionPane.manualReadingDateTime(null, "14:00"));
    assertEquals("Select a date", error.getMessage());
  }

  @Test
  void runtimeWriteFailureGetsLoggedAndUserFacingStatus() {
    AtomicReference<RuntimeException> logged = new AtomicReference<>();
    AtomicReference<String> status = new AtomicReference<>();
    IllegalStateException failure = new IllegalStateException("writer failed");

    CollectionPane.handleRuntimeSaveFailure(failure, logged::set, status::set);

    assertEquals(failure, logged.get());
    assertEquals("Reading could not be saved because of an unexpected error.", status.get());
  }

  @Test
  void validLocalDateAndTimeAreCombined() {
    assertEquals(
        LocalDateTime.of(2026, 12, 8, 14, 0),
        CollectionPane.manualReadingDateTime(LocalDate.of(2026, 12, 8), "14:00"));
  }
}

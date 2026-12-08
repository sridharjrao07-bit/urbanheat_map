package com.uhims.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class DashboardViewRuntimeFailureTest {
  @Test
  void runtimeFailureStopsSlowConnectionTimerBeforeReportingFailure() {
    AtomicBoolean timerStopped = new AtomicBoolean();
    List<Boolean> timerStateWhenReported = new ArrayList<>();

    DashboardView.handleRuntimeFailure(
        () -> timerStopped.set(true),
        failure -> timerStateWhenReported.add(timerStopped.get()),
        new IllegalStateException("unexpected DAO result"));

    assertFalse(timerStateWhenReported.isEmpty());
    assertEquals(List.of(true), timerStateWhenReported);
  }
}

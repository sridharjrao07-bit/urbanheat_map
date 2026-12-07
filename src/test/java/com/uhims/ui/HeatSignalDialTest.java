package com.uhims.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HeatSignalDialTest {
  @Test
  void scalesMeasuredUhiToTheDialWithoutExtrapolating() {
    assertEquals(0.0, HeatSignalDial.progressFor(null));
    assertEquals(0.0, HeatSignalDial.progressFor(Double.NaN));
    assertEquals(0.0, HeatSignalDial.progressFor(Double.POSITIVE_INFINITY));
    assertEquals(0.0, HeatSignalDial.progressFor(-2.0));
    assertEquals(0.5, HeatSignalDial.progressFor(5.0));
    assertEquals(1.0, HeatSignalDial.progressFor(14.0));
  }
}

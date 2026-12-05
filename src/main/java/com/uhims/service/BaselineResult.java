package com.uhims.service;

import java.util.Objects;

/** Describes whether a baseline was observed and provides its user-facing explanation. */
public sealed interface BaselineResult permits BaselineResult.Observed, BaselineResult.Unavailable {
  String displayText();

  record Observed(String description) implements BaselineResult {
    public Observed {
      Objects.requireNonNull(description, "Baseline description is required");
      if (description.isBlank())
        throw new IllegalArgumentException("Baseline description is required");
    }

    @Override
    public String displayText() {
      return description;
    }
  }

  record Unavailable(String reason) implements BaselineResult {
    public Unavailable {
      Objects.requireNonNull(reason, "Unavailable reason is required");
      if (reason.isBlank()) throw new IllegalArgumentException("Unavailable reason is required");
    }

    @Override
    public String displayText() {
      return "Unavailable: " + reason;
    }
  }
}

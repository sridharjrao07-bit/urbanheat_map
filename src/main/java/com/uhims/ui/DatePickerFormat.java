package com.uhims.ui;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javafx.scene.control.DatePicker;
import javafx.util.StringConverter;

final class DatePickerFormat {
  private static final DateTimeFormatter FORMAT =
      DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

  private DatePickerFormat() {}

  static void apply(DatePicker picker) {
    picker.setConverter(
        new StringConverter<>() {
          @Override
          public String toString(LocalDate date) {
            return date == null ? "" : FORMAT.format(date);
          }

          @Override
          public LocalDate fromString(String text) {
            return text == null || text.isBlank() ? null : LocalDate.parse(text, FORMAT);
          }
        });
  }
}

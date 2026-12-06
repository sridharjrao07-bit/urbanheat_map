package com.uhims.ui;

import java.util.Locale;
import java.util.Objects;
import javafx.scene.Node;
import javafx.scene.Scene;

final class Theme {
  static final String STYLESHEET =
      Objects.requireNonNull(Theme.class.getResource("/ui/theme.css")).toExternalForm();

  private Theme() {}

  static Scene apply(Scene scene) {
    if (!scene.getStylesheets().contains(STYLESHEET)) scene.getStylesheets().add(STYLESHEET);
    return scene;
  }

  static <T extends Node> T style(T node, String... styleClasses) {
    node.getStyleClass().addAll(styleClasses);
    return node;
  }

  static String zoneStyleClass(String zone) {
    String slug =
        zone.toLowerCase(Locale.ROOT).replaceAll("[^a-z]+", "-").replaceAll("(^-+)|(-+$)", "");
    return "zone-" + slug;
  }
}

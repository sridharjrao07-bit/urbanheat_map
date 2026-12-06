package com.uhims.ui;

import com.uhims.dao.ReportDAO;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.VBox;

public class ReportHistoryPane extends VBox {
  private static final Logger LOGGER = Logger.getLogger(ReportHistoryPane.class.getName());
  private static final DateTimeFormatter GENERATED_FORMAT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z").withZone(ZoneId.of("Asia/Kolkata"));
  private final ListView<ReportDAO.ReportRecord> list = new ListView<>();
  private final Label status = Theme.style(new Label(), "muted");

  public ReportHistoryPane() {
    Button reload = new Button("Reload report history");
    reload.setOnAction(event -> load());
    list.setCellFactory(
        ignored ->
            new ListCell<>() {
              @Override
              protected void updateItem(ReportDAO.ReportRecord report, boolean empty) {
                super.updateItem(report, empty);
                if (empty || report == null) {
                  setText(null);
                } else {
                  String hottest =
                      report.hottestName() == null ? "Unavailable" : report.hottestName();
                  setText(
                      "#"
                          + report.id()
                          + " | "
                          + GENERATED_FORMAT.format(report.generatedAt())
                          + " | "
                          + report.selectedDate()
                          + " "
                          + report.slot()
                          + " | hottest: "
                          + hottest
                          + " | coverage "
                          + report.coverage());
                }
              }
            });
    setSpacing(10);
    list.setPlaceholder(Theme.style(new Label("No saved reports yet."), "muted"));
    VBox.setVgrow(list, javafx.scene.layout.Priority.ALWAYS);
    getChildren().addAll(reload, status, list);
    load();
  }

  private void load() {
    status.setText("Loading report history…");
    UiExecutor.execute(
        () -> {
          try {
            var reports = new ReportDAO().history();
            Platform.runLater(
                () -> {
                  list.getItems().setAll(reports);
                  status.setText(reports.isEmpty() ? "No saved reports." : "");
                });
          } catch (java.sql.SQLException exception) {
            LOGGER.log(Level.WARNING, "Unable to load report history", exception);
            Platform.runLater(
                () ->
                    status.setText(
                        "Report history could not be loaded. Check the database connection."));
          }
        });
  }
}

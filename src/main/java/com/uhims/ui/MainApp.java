package com.uhims.ui;

import com.uhims.api.AppState;
import com.uhims.api.LocalApiServer;
import com.uhims.config.DatabaseConnection;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.web.WebView;
import javafx.stage.Stage;

/**
 * Application entry point.
 *
 * <p>Starts the embedded localhost JSON API (127.0.0.1, ephemeral port) on a background thread,
 * then loads the bundled dark-glass frontend into a full-bleed JavaFX {@link WebView}. The app is a
 * native one-command desktop app: {@code mvn javafx:run}. Database/HTTP/PDF work runs off the
 * JavaFX Application Thread so the UI never freezes.
 */
public class MainApp extends Application {
  private static final Logger LOGGER = Logger.getLogger(MainApp.class.getName());
  private AppState apiState;

  @Override
  public void start(Stage stage) {
    apiState = new AppState(reportsDirectory());
    Thread apiThread =
        new Thread(
            () -> {
              try {
                LocalApiServer server = new LocalApiServer(apiState);
                server.start();
                Platform.runLater(
                    () -> {
                      stage.setTitle("Bengaluru Urban Heat Monitor");
                      WebView web = new WebView();
                      web.getEngine().load("http://127.0.0.1:" + apiState.serverPort() + "/");
                      stage.setScene(new Scene(new StackPane(web), 1280, 800));
                      stage.show();
                    });
              } catch (Throwable throwable) {
                LOGGER.log(Level.SEVERE, "Unable to start local API server", throwable);
                Platform.runLater(
                    () -> {
                      stage.setTitle("Bengaluru Urban Heat Monitor — API unavailable");
                      StackPane root = new StackPane();
                      root.getChildren()
                          .add(
                              new ErrorLabel(
                                  "Unable to start the local API: " + throwable.getMessage()));
                      stage.setScene(new Scene(root, 700, 400));
                      stage.show();
                    });
              }
            },
            "uhims-api");
    apiThread.setDaemon(true);
    apiThread.start();
  }

  @Override
  public void stop() {
    if (apiState != null) apiState.shutdown();
    DatabaseConnection.shutdown();
  }

  public static void main(String[] args) {
    if (args.length > 0) {
      int exitCode = ProvisioningCli.run(args, System.console());
      if (exitCode != 0) System.exit(exitCode);
      return;
    }
    launch(args);
  }

  private static Path reportsDirectory() {
    String configured = System.getProperty("uhims.reports.dir");
    if (configured != null && !configured.isBlank()) return Path.of(configured);
    return Path.of(System.getProperty("user.home"), ".uhims", "reports");
  }

  private static final class ErrorLabel extends javafx.scene.control.Label {
    ErrorLabel(String text) {
      super(text);
      setWrapText(true);
      setStyle("-fx-text-fill: #c44d34; -fx-font-size: 14px;");
      setMaxWidth(640);
    }
  }
}

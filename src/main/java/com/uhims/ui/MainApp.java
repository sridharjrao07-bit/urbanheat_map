package com.uhims.ui;

import com.uhims.config.DatabaseConnection;
import javafx.application.Application;
import javafx.stage.Stage;

public class MainApp extends Application {
  @Override
  public void start(Stage stage) {
    new LoginView(stage).show();
  }

  @Override
  public void stop() {
    DatabaseConnection.shutdown();
  }

  public static void main(String[] args) {
    launch(args);
  }
}

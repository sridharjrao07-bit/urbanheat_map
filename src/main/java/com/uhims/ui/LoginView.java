package com.uhims.ui;

import com.uhims.dao.UserDAO;
import com.uhims.service.AuthService;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.stage.Stage;

public class LoginView {
  private static final Logger LOGGER = Logger.getLogger(LoginView.class.getName());
  private final Stage stage;
  private final AuthService authService = new AuthService(new UserDAO());

  public LoginView(Stage stage) {
    this.stage = stage;
  }

  public void show() {
    TextField username = new TextField();
    PasswordField password = new PasswordField();
    Button login = new Button("Sign in");
    login.setDefaultButton(true);
    Label status = new Label("Sign in to continue");
    GridPane grid = new GridPane();
    grid.setPadding(new Insets(28));
    grid.setVgap(12);
    grid.setHgap(10);
    grid.add(new Label("Urban Heat Screening"), 0, 0, 2, 1);
    grid.addRow(1, new Label("Username"), username);
    grid.addRow(2, new Label("Password"), password);
    grid.add(login, 1, 3);
    grid.add(status, 1, 4);

    login.setOnAction(
        event -> {
          login.setDisable(true);
          String enteredUsername = username.getText();
          String enteredPassword = password.getText();
          UiExecutor.execute(
              () -> {
                try {
                  var user = authService.authenticate(enteredUsername, enteredPassword);
                  Platform.runLater(
                      () -> {
                        if (user.isPresent()) new DashboardView(stage, user.get()).show();
                        else {
                          status.setText(
                              "Sign-in failed. Check your credentials or wait before trying again.");
                          password.clear();
                          login.setDisable(false);
                        }
                      });
                } catch (java.sql.SQLException exception) {
                  LOGGER.log(Level.WARNING, "Unable to authenticate user", exception);
                  Platform.runLater(
                      () -> {
                        status.setText(
                            "Sign-in is temporarily unavailable. Check the database connection and try again.");
                        password.clear();
                        login.setDisable(false);
                      });
                }
              });
        });

    stage.setTitle("Bengaluru Urban Heat Monitor");
    stage.setScene(new Scene(grid, 520, 310));
    stage.show();
  }
}

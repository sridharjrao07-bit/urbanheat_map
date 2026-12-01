package com.uhims.ui;

import com.uhims.dao.UserDAO;
import com.uhims.service.AuthService;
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
  private final Stage stage;

  public LoginView(Stage stage) {
    this.stage = stage;
  }

  public void show() {
    TextField username = new TextField();
    PasswordField password = new PasswordField();
    Button login = new Button("Sign in");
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
          new Thread(
                  () -> {
                    try {
                      var user =
                          new AuthService(new UserDAO())
                              .authenticate(enteredUsername, enteredPassword);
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
                    } catch (Exception exception) {
                      Platform.runLater(
                          () -> {
                            status.setText(
                                "Sign-in is temporarily unavailable. Check the database connection and try again.");
                            password.clear();
                            login.setDisable(false);
                          });
                    }
                  },
                  "authentication-task")
              .start();
        });

    stage.setTitle("Bengaluru Urban Heat Monitor");
    stage.setScene(new Scene(grid, 520, 310));
    stage.show();
  }
}

package com.uhims.ui;

import com.uhims.dao.UserDAO;
import com.uhims.service.AuthService;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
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
    username.setPromptText("e.g. analyst");
    PasswordField password = new PasswordField();
    password.setPromptText("Your password");
    Button login = Theme.style(new Button("Sign in"), "primary");
    login.setDefaultButton(true);
    login.setMaxWidth(Double.MAX_VALUE);
    Label status = Theme.style(new Label("Sign in to continue"), "status-text");
    status.setWrapText(true);

    Label usernameLabel = Theme.style(new Label("Username"), "field-label");
    usernameLabel.setLabelFor(username);
    Label passwordLabel = Theme.style(new Label("Password"), "field-label");
    passwordLabel.setLabelFor(password);
    Label subtitle =
        Theme.style(
            new Label(
                "Read monitored-site heat against time-matched green references. Modeled data stays separate."),
            "muted");
    subtitle.setWrapText(true);

    VBox body =
        new VBox(
            16,
            new VBox(
                6,
                Theme.style(new Label("BENGALURU / FIELD ATLAS"), "eyebrow"),
                Theme.style(new Label("Heat, read in the field."), "title"),
                subtitle),
            new VBox(6, usernameLabel, username),
            new VBox(6, passwordLabel, password),
            login,
            status);
    Theme.style(body, "login-body");

    Region scale = Theme.style(new Region(), "thermal-scale");
    VBox card = Theme.style(new VBox(scale, body), "card", "login-card");
    card.setMaxWidth(400);
    card.setMaxHeight(Region.USE_PREF_SIZE);
    StackPane root = Theme.style(new StackPane(card), "login-root");

    login.setOnAction(
        event -> {
          login.setDisable(true);
          status.getStyleClass().remove("status-error");
          status.setText("Signing in…");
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
                          markError(status);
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
                        markError(status);
                        status.setText(
                            "Sign-in is temporarily unavailable. Check the database connection and try again.");
                        password.clear();
                        login.setDisable(false);
                      });
                }
              });
        });

    stage.setTitle("Bengaluru Urban Heat Monitor");
    stage.setScene(Theme.apply(new Scene(root, 560, 520)));
    stage.show();
    username.requestFocus();
  }

  private static void markError(Label status) {
    if (!status.getStyleClass().contains("status-error"))
      status.getStyleClass().add("status-error");
  }
}

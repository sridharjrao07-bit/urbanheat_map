package com.uhims.ui;
import javafx.application.Application;import javafx.scene.Scene;import javafx.stage.Stage;
public class MainApp extends Application {public void start(Stage stage){new LoginView(stage).show();}public static void main(String[] args){launch(args);}}

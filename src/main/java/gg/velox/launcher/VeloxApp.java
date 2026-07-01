package gg.velox.launcher;

import gg.velox.launcher.ui.LoginScreen;
import gg.velox.launcher.ui.MainWindow;
import gg.velox.launcher.util.DiscordRPC;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.Objects;

public class VeloxApp extends Application {

    public static final String VERSION = "1.0.0";
    public static final String NAME = "Volex";

    @Override
    public void start(Stage stage) {
        stage.initStyle(StageStyle.UNDECORATED);

        DiscordRPC.start();

        StackPane root = new StackPane();

        LoginScreen loginScreen = new LoginScreen(profile -> {
            MainWindow mainWindow = new MainWindow();
            mainWindow.setOwnerStage(stage);
            mainWindow.setProfile(profile);
            root.getChildren().setAll(mainWindow);
            DiscordRPC.setIdle();
        });

        root.getChildren().add(loginScreen);

        Scene scene = new Scene(root, 1280, 720);
        scene.getStylesheets().add(
                getClass().getResource("/css/velox.css").toExternalForm());

        try {
            Image icon = new Image(Objects.requireNonNull(
                    getClass().getResourceAsStream("/gg/velox/launcher/logo.png")));
            stage.getIcons().add(icon);
        } catch (Exception ignored) {}

        stage.setTitle(NAME);
        stage.setMinWidth(1024);
        stage.setMinHeight(600);
        stage.setScene(scene);
        stage.show();

        stage.setOnCloseRequest(e -> DiscordRPC.stop());
    }

    public static void main(String[] args) {
        launch(args);
    }
}
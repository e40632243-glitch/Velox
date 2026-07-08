package gg.velox.launcher;

import gg.velox.launcher.ui.LoginScreen;
import gg.velox.launcher.ui.MainWindow;
import gg.velox.launcher.ui.WindowResizer;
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

    private static final java.util.prefs.Preferences prefs =
            java.util.prefs.Preferences.userRoot().node("gg.velox.launcher");

    private Stage primaryStage;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        stage.initStyle(StageStyle.UNDECORATED);

        DiscordRPC.start();

        StackPane root = new StackPane();
        gg.velox.launcher.ui.Toast.init(root);
        // Theme = a set of looked-up CSS colors applied as one inline style on
        // the root. User themes live in ~/.velox/themes/*.theme.
        gg.velox.launcher.ui.ThemeManager.seedDefaults();
        gg.velox.launcher.ui.ThemeManager.applyTo(root);

        LoginScreen loginScreen = new LoginScreen(profile -> {
            MainWindow mainWindow = new MainWindow();
            mainWindow.setOwnerStage(stage);
            mainWindow.setProfile(profile);
            root.getChildren().setAll(mainWindow);
            DiscordRPC.setIdle();
        });

        root.getChildren().add(loginScreen);

        // Restore last window geometry (clamped so an unplugged monitor can't
        // strand the window off-screen).
        double w = Math.max(1024, prefs.getDouble("win_w", 1280));
        double h = Math.max(600, prefs.getDouble("win_h", 720));
        Scene scene = new Scene(root, w, h);
        scene.getStylesheets().add(
                getClass().getResource("/css/velox.css").toExternalForm());

        double x = prefs.getDouble("win_x", Double.NaN);
        double y = prefs.getDouble("win_y", Double.NaN);
        if (!Double.isNaN(x) && !Double.isNaN(y)
                && !javafx.stage.Screen.getScreensForRectangle(x, y, 100, 40).isEmpty()) {
            stage.setX(x);
            stage.setY(y);
        }

        try {
            Image icon = new Image(Objects.requireNonNull(
                    getClass().getResourceAsStream("/gg/velox/launcher/logo.png")));
            stage.getIcons().add(icon);
        } catch (Exception ignored) {}

        stage.setTitle(NAME);
        stage.setMinWidth(1024);
        stage.setMinHeight(600);
        stage.setScene(scene);
        WindowResizer.install(stage, scene); // undecorated stages can't resize on their own
        stage.show();

        checkForUpdates();
    }

    private void checkForUpdates() {
        Thread t = new Thread(() -> {
            var update = gg.velox.launcher.util.UpdateChecker.check();
            if (update != null)
                gg.velox.launcher.ui.Toast.show(
                        "Volex " + update.version() + " is available — see Settings");
        }, "update-check");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void stop() {
        // Runs however the app exits — including the custom title-bar ✕, which
        // calls stage.close() and therefore never fires onCloseRequest.
        if (primaryStage != null) {
            prefs.putDouble("win_w", primaryStage.getWidth());
            prefs.putDouble("win_h", primaryStage.getHeight());
            prefs.putDouble("win_x", primaryStage.getX());
            prefs.putDouble("win_y", primaryStage.getY());
        }
        DiscordRPC.stop();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
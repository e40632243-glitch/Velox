package gg.velox.launcher.ui;

import gg.velox.launcher.auth.MicrosoftAuth;
import gg.velox.launcher.auth.MinecraftProfile;
import gg.velox.launcher.auth.TokenCache;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;

import java.util.Objects;
import java.util.function.Consumer;

public class LoginScreen extends VBox {

    private final Label statusLabel;
    private final Button loginButton;
    private final Button devSkipButton;
    private final ProgressIndicator spinner;

    public LoginScreen(Consumer<MinecraftProfile> onLoginSuccess) {
        setAlignment(Pos.CENTER);
        setSpacing(16);
        setPadding(new Insets(40));

        // Logo image
        ImageView logo = new ImageView();
        try {
            Image img = new Image(Objects.requireNonNull(
                    getClass().getResourceAsStream("/gg/velox/launcher/logo.png")));
            logo.setImage(img);
            logo.setFitWidth(120);
            logo.setFitHeight(120);
            logo.setPreserveRatio(true);
            logo.setSmooth(true);
        } catch (Exception e) {
            // fallback — logo file missing
        }

        Label title = new Label("VOLEX");
        title.getStyleClass().add("login-title");

        Label subtitle = new Label("Sign in with your Microsoft account to continue");
        subtitle.getStyleClass().add("hero-meta");

        loginButton = new Button("Sign in with Microsoft");
        loginButton.getStyleClass().add("launch-btn");
        loginButton.setVisible(false);
        loginButton.setOnAction(e -> startLogin(onLoginSuccess));

        spinner = new ProgressIndicator();
        spinner.setVisible(true);
        spinner.setMaxSize(28, 28);

        statusLabel = new Label("Checking saved login...");
        statusLabel.getStyleClass().add("hero-meta");

        devSkipButton = new Button("Skip Login (Dev)");
        devSkipButton.getStyleClass().add("dev-skip-btn");
        devSkipButton.setVisible(false);
        devSkipButton.setOnAction(e -> {
            MinecraftProfile fakeProfile = new MinecraftProfile(
                    "DevTester",
                    "00000000-0000-0000-0000-000000000000",
                    "dev-fake-token",
                    null,
                    null
            );
            onLoginSuccess.accept(fakeProfile);
        });

        getChildren().addAll(logo, title, subtitle, loginButton, spinner, statusLabel, devSkipButton);

        new Thread(() -> trySilentLogin(onLoginSuccess), "silent-auth").start();
    }

    private void trySilentLogin(Consumer<MinecraftProfile> onLoginSuccess) {
        MinecraftProfile cached = TokenCache.load();

        if (cached != null && cached.refreshToken != null) {
            Platform.runLater(() -> statusLabel.setText("Signing in as " + cached.username + "..."));

            MicrosoftAuth auth = new MicrosoftAuth();
            MinecraftProfile refreshed = auth.refresh(cached.refreshToken);

            if (refreshed != null) {
                Platform.runLater(() -> {
                    statusLabel.setText("Signed in as " + refreshed.username);
                    spinner.setVisible(false);
                    onLoginSuccess.accept(refreshed);
                });
                return;
            }

            Platform.runLater(() -> statusLabel.setText("Session expired — please sign in again."));
            TokenCache.clear();
        }

        Platform.runLater(() -> {
            spinner.setVisible(false);
            loginButton.setVisible(true);
            devSkipButton.setVisible(true);
            if (cached == null)
                statusLabel.setText("Sign in with your Microsoft account to continue");
        });
    }

    private void startLogin(Consumer<MinecraftProfile> onLoginSuccess) {
        loginButton.setDisable(true);
        devSkipButton.setDisable(true);
        spinner.setVisible(true);
        statusLabel.setText("Opening browser — sign in there...");

        MicrosoftAuth auth = new MicrosoftAuth();
        auth.login()
                .thenAccept(profile -> Platform.runLater(() -> {
                    spinner.setVisible(false);
                    statusLabel.setText("Signed in as " + profile.username);
                    onLoginSuccess.accept(profile);
                }))
                .exceptionally(ex -> {
                    Platform.runLater(() -> {
                        spinner.setVisible(false);
                        loginButton.setDisable(false);
                        devSkipButton.setDisable(false);
                        Throwable cause = ex.getCause();
                        statusLabel.setText("Login failed: " +
                                (cause != null ? cause.getMessage() : ex.getMessage()));
                    });
                    return null;
                });
    }
}
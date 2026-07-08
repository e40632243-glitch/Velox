package gg.velox.launcher.ui;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

/**
 * Bottom-right toast notifications ("IP copied", "Backup complete", …) so quick
 * confirmations no longer need a blocking Alert. {@link #init} is called once
 * with the scene's root StackPane; {@link #show} is safe from any thread.
 */
public final class Toast {

    private static StackPane root;

    private Toast() {}

    public static void init(StackPane sceneRoot) {
        root = sceneRoot;
    }

    public static void show(String message) {
        show(message, false);
    }

    public static void error(String message) {
        show(message, true);
    }

    private static void show(String message, boolean isError) {
        if (root == null) return;
        Platform.runLater(() -> {
            Label toast = new Label(message);
            toast.getStyleClass().add(isError ? "toast-error" : "toast");
            toast.setMouseTransparent(true);
            toast.setMaxSize(Label.USE_PREF_SIZE, Label.USE_PREF_SIZE);
            StackPane.setAlignment(toast, Pos.BOTTOM_RIGHT);
            StackPane.setMargin(toast, new Insets(0, 24, 24, 0));
            root.getChildren().add(toast);

            toast.setOpacity(0);
            toast.setTranslateY(12);
            FadeTransition in = new FadeTransition(Duration.millis(180), toast);
            in.setToValue(1);
            TranslateTransition rise = new TranslateTransition(Duration.millis(180), toast);
            rise.setToY(0);
            in.play();
            rise.play();

            FadeTransition out = new FadeTransition(Duration.millis(300), toast);
            out.setToValue(0);
            SequentialTransition seq = new SequentialTransition(
                    new PauseTransition(Duration.millis(2500)), out);
            seq.setOnFinished(e -> root.getChildren().remove(toast));
            seq.play();
        });
    }
}

package gg.velox.launcher.ui;

import javafx.animation.*;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.Pane;
import javafx.util.Duration;

public class Animations {

    // ── Card hover scale ──────────────────────────────────────────────────────

    public static void addCardHover(Node card) {
        ScaleTransition scaleUp = new ScaleTransition(Duration.millis(120), card);
        ScaleTransition scaleDown = new ScaleTransition(Duration.millis(120), card);

        scaleUp.setToX(1.025);
        scaleUp.setToY(1.025);
        scaleDown.setToX(1.0);
        scaleDown.setToY(1.0);

        card.setOnMouseEntered(e -> { scaleDown.stop(); scaleUp.play(); });
        card.setOnMouseExited(e -> { scaleUp.stop(); scaleDown.play(); });
    }

    // ── Button press bounce ───────────────────────────────────────────────────

    public static void addButtonPress(Button btn) {
        ScaleTransition press = new ScaleTransition(Duration.millis(80), btn);
        ScaleTransition release = new ScaleTransition(Duration.millis(120), btn);

        press.setToX(0.94);
        press.setToY(0.94);
        release.setToX(1.0);
        release.setToY(1.0);

        btn.setOnMousePressed(e -> { release.stop(); press.play(); });
        btn.setOnMouseReleased(e -> { press.stop(); release.play(); });
    }

    // ── Fade in ───────────────────────────────────────────────────────────────

    public static void fadeIn(Node node) {
        node.setOpacity(0);
        FadeTransition ft = new FadeTransition(Duration.millis(180), node);
        ft.setFromValue(0);
        ft.setToValue(1);
        ft.play();
    }

    // ── Fade in + slide up ────────────────────────────────────────────────────

    public static void slideUp(Node node) {
        node.setOpacity(0);
        node.setTranslateY(12);

        FadeTransition ft = new FadeTransition(Duration.millis(200), node);
        ft.setFromValue(0);
        ft.setToValue(1);

        TranslateTransition tt = new TranslateTransition(Duration.millis(200), node);
        tt.setFromY(12);
        tt.setToY(0);
        tt.setInterpolator(Interpolator.EASE_OUT);

        ParallelTransition pt = new ParallelTransition(ft, tt);
        pt.play();
    }

    // ── Staggered slide up for a list of cards ────────────────────────────────

    public static void staggerSlideUp(Iterable<Node> nodes) {
        int[] i = {0};
        for (Node node : nodes) {
            node.setOpacity(0);
            node.setTranslateY(16);

            FadeTransition ft = new FadeTransition(Duration.millis(220), node);
            ft.setFromValue(0);
            ft.setToValue(1);

            TranslateTransition tt = new TranslateTransition(Duration.millis(220), node);
            tt.setFromY(16);
            tt.setToY(0);
            tt.setInterpolator(Interpolator.EASE_OUT);

            ParallelTransition pt = new ParallelTransition(ft, tt);
            pt.setDelay(Duration.millis(i[0] * 50));
            pt.play();
            i[0]++;
        }
    }

    // ── Nav item click pulse ──────────────────────────────────────────────────

    public static void navPulse(Node item) {
        ScaleTransition pulse = new ScaleTransition(Duration.millis(100), item);
        pulse.setFromX(1.0);
        pulse.setFromY(1.0);
        pulse.setToX(0.88);
        pulse.setToY(0.88);
        pulse.setAutoReverse(true);
        pulse.setCycleCount(2);
        pulse.play();
    }

    // ── Shake (for errors) ────────────────────────────────────────────────────

    public static void shake(Node node) {
        TranslateTransition tt = new TranslateTransition(Duration.millis(60), node);
        tt.setFromX(0);
        tt.setByX(8);
        tt.setCycleCount(4);
        tt.setAutoReverse(true);
        tt.setOnFinished(e -> node.setTranslateX(0));
        tt.play();
    }

    // ── Pulsing glow for active/running state ─────────────────────────────────

    public static void startRunningPulse(Node node) {
        FadeTransition ft = new FadeTransition(Duration.millis(900), node);
        ft.setFromValue(1.0);
        ft.setToValue(0.4);
        ft.setAutoReverse(true);
        ft.setCycleCount(Timeline.INDEFINITE);
        ft.play();
        node.setUserData(ft); // store so we can stop it later
    }

    public static void stopRunningPulse(Node node) {
        Object data = node.getUserData();
        if (data instanceof FadeTransition ft) {
            ft.stop();
            node.setOpacity(1.0);
        }
    }

    // ── View switch fade ──────────────────────────────────────────────────────

    public static void switchView(Pane contentArea, Node newView) {
        if (!contentArea.getChildren().isEmpty()) {
            Node old = contentArea.getChildren().get(0);
            FadeTransition fadeOut = new FadeTransition(Duration.millis(80), old);
            fadeOut.setToValue(0);
            fadeOut.setOnFinished(e -> {
                contentArea.getChildren().setAll(newView);
                newView.setOpacity(1); // in case a previous fade left it at 0
                slideUp(newView);
            });
            fadeOut.play();
        } else {
            contentArea.getChildren().setAll(newView);
            slideUp(newView);
        }
    }
}
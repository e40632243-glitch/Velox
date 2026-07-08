package gg.velox.launcher.ui;

import gg.velox.launcher.game.Achievements;
import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.InstanceManager;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * "Wrapped"-style recap + achievements, from the playtime and instance data
 * Volex already records. The kind of screen people screenshot and share.
 */
public final class StatsDialog {

    private StatsDialog() {}

    public static void show(Stage owner) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.NONE);
        dialog.setTitle("Your Volex Stats");

        Label title = new Label("📊 Your Volex Stats");
        title.getStyleClass().add("form-title");

        FlowPane statTiles = new FlowPane(12, 12);
        HBox achievementsHeaderRow = new HBox();
        Label achHeader = new Label("🏆 Achievements");
        achHeader.getStyleClass().add("section-label");
        FlowPane achGrid = new FlowPane(10, 10);
        Label loading = new Label("Crunching your numbers…");
        loading.getStyleClass().add("hero-meta");
        achGrid.getChildren().add(loading);

        VBox content = new VBox(16, title, statTiles, achHeader, achGrid);
        content.getStyleClass().add("dialog-root");
        content.setPadding(new Insets(22));

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");

        // Compute off-thread (achievements touch the disk).
        Thread t = new Thread(() -> {
            List<Instance> instances = InstanceManager.shared().getInstances();
            int count = instances.size();
            long totalMs = instances.stream().mapToLong(i -> i.playtimeMs).sum();
            double hours = totalMs / 3_600_000.0;
            Instance mostPlayed = instances.stream()
                    .max(Comparator.comparingLong(i -> i.playtimeMs)).orElse(null);
            var achievements = Achievements.evaluate();
            int earned = Achievements.earnedCount(achievements);

            Platform.runLater(() -> {
                statTiles.getChildren().setAll(
                        tile("INSTANCES", String.valueOf(count)),
                        tile("TIME PLAYED", hours >= 1
                                ? String.format("%.1f h", hours)
                                : (totalMs / 60_000) + " m"),
                        tile("MOST PLAYED", mostPlayed != null && mostPlayed.playtimeMs > 0
                                ? mostPlayed.name : "—"),
                        tile("ACHIEVEMENTS", earned + " / " + achievements.size()));

                achGrid.getChildren().clear();
                for (var ach : achievements) achGrid.getChildren().add(achCard(ach));
                Animations.staggerSlideUp(achGrid.getChildren());
            });
        }, "stats-compute");
        t.setDaemon(true);
        t.start();

        Scene scene = new Scene(scroll, 640, 560);
        scene.getStylesheets().add(Objects.requireNonNull(
                StatsDialog.class.getResource("/css/velox.css")).toExternalForm());
        dialog.setScene(scene);
        dialog.show();
    }

    private static VBox tile(String label, String value) {
        Label v = new Label(value);
        v.getStyleClass().add("stat-value");
        v.setWrapText(true);
        Label l = new Label(label);
        l.getStyleClass().add("stat-label");
        VBox box = new VBox(4, v, l);
        box.getStyleClass().add("stat-card");
        box.setPadding(new Insets(14));
        box.setPrefWidth(140);
        return box;
    }

    private static HBox achCard(Achievements.Achievement a) {
        Label icon = new Label(a.icon());
        icon.setStyle("-fx-font-size: 22px;");
        Label name = new Label(a.name());
        name.getStyleClass().add("inst-name");
        Label desc = new Label(a.description());
        desc.getStyleClass().add("inst-ver");
        VBox text = new VBox(2, name, desc);
        HBox card = new HBox(10, icon, text);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("instance-card");
        card.setPadding(new Insets(10, 14, 10, 14));
        card.setPrefWidth(280);
        // Earned = full colour; locked = dimmed.
        card.setOpacity(a.earned() ? 1.0 : 0.4);
        if (a.earned())
            card.setStyle("-fx-border-color: derive(-volex-accent, -30%);");
        return card;
    }
}

package gg.velox.launcher.ui;

import gg.velox.launcher.util.SystemInfo;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.util.Objects;
import java.util.prefs.Preferences;

/**
 * One-time welcome shown on first launch. Turns a cold, empty launcher into a
 * guided 30-second start: pick a theme, confirm the auto-detected RAM, and
 * either ⚡ Instant Play or head in to set things up. Sets the {@code onboarded}
 * pref so it never nags again.
 */
public final class OnboardingWizard {

    private static final Preferences prefs = Preferences.userRoot().node("gg.velox.launcher");

    private OnboardingWizard() {}

    public static boolean alreadyDone() {
        return prefs.getBoolean("onboarded", false);
    }

    public static void show(Stage owner, Runnable onInstantPlay) {
        prefs.putBoolean("onboarded", true); // shown once, regardless of choice

        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle("Welcome to Volex");

        Label title = new Label("Welcome to Volex 🎉");
        title.getStyleClass().add("form-title");
        Label sub = new Label("A fast, good-looking Minecraft launcher tuned for real PCs. "
                + "Two quick things and you're playing.");
        sub.getStyleClass().add("form-label");
        sub.setWrapText(true);

        // ── Theme ────────────────────────────────────────────────────────────
        Label themeLabel = new Label("Pick a look:");
        themeLabel.getStyleClass().add("form-label");
        ChoiceBox<String> themeBox = new ChoiceBox<>();
        themeBox.getItems().addAll(ThemeManager.loadAll().stream().map(t -> t.name()).toList());
        themeBox.setValue(ThemeManager.activeTheme().name());
        themeBox.valueProperty().addListener((o, ov, nv) -> {
            if (nv == null) return;
            ThemeManager.setActive(nv);
            if (owner != null && owner.getScene() != null)
                ThemeManager.applyTo(owner.getScene().getRoot());
        });
        HBox themeRow = new HBox(10, themeLabel, themeBox);
        themeRow.setAlignment(Pos.CENTER_LEFT);

        // ── RAM ──────────────────────────────────────────────────────────────
        int recommended = SystemInfo.recommendedRamMb();
        int physical = SystemInfo.physicalRamMb();
        int maxRam = Math.max(2048, Math.min(physical - 2048, 32768));
        Label ramLabel = new Label("Memory: " + recommended + " MB");
        ramLabel.getStyleClass().add("form-label");
        Slider ramSlider = new Slider(2048, maxRam, recommended);
        ramSlider.setPrefWidth(320);
        ramSlider.valueProperty().addListener((o, ov, nv) -> {
            int mb = (nv.intValue() / 512) * 512;
            ramLabel.setText("Memory: " + mb + " MB");
            prefs.putInt("default_ram_mb", mb);
        });
        prefs.putInt("default_ram_mb", recommended);
        Label ramHint = new Label("Auto-set for your " + (physical / 1024) + " GB machine — "
                + "you can change it any time in Settings.");
        ramHint.getStyleClass().add("form-label");
        ramHint.setStyle("-fx-text-fill: #666;");
        ramHint.setWrapText(true);

        // ── Actions ──────────────────────────────────────────────────────────
        Button instant = new Button("⚡ Instant Play");
        instant.getStyleClass().add("launch-btn");
        instant.setOnAction(e -> {
            dialog.close();
            if (onInstantPlay != null) onInstantPlay.run();
        });

        Button getStarted = new Button("I'll set up myself");
        getStarted.getStyleClass().add("filter-btn");
        getStarted.setOnAction(e -> dialog.close());

        Label tip = new Label("Tip: press Ctrl+K anywhere to search and jump around.");
        tip.getStyleClass().add("form-label");
        tip.setStyle("-fx-text-fill: #666;");

        HBox actions = new HBox(10, instant, getStarted);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(16, title, sub, themeRow, ramSlider, ramLabel, ramHint, actions, tip);
        root.getStyleClass().add("dialog-root");
        root.setPadding(new Insets(26));
        root.setPrefWidth(460);

        Scene scene = new Scene(root);
        scene.getStylesheets().add(Objects.requireNonNull(
                OnboardingWizard.class.getResource("/css/velox.css")).toExternalForm());
        dialog.setScene(scene);
        dialog.show();
    }
}

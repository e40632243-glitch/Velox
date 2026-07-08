package gg.velox.launcher.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Visual theme editor. A color picker per theme key, wired to <b>live preview</b>
 * on the real launcher scene — every tweak recolors the app behind the dialog
 * instantly. Save writes a {@code .theme} file (and makes it active); Export
 * drops the same file anywhere to share. Cancel restores the theme you had.
 *
 * <p>Because it round-trips through {@link ThemeManager}'s file format, anything
 * built here is a plain shareable text file — and any hand-written {@code .theme}
 * opens here for further editing.
 */
public final class ThemeStudio {

    /** Sensible starting palette when the active theme doesn't set a key. */
    private static final Map<String, String> DEFAULTS = new LinkedHashMap<>();
    static {
        DEFAULTS.put("accent",  "#dc2626");
        DEFAULTS.put("bg",      "#09090b");
        DEFAULTS.put("bgTop",   "#0d0d10");
        DEFAULTS.put("glow",    "rgba(40,10,10,0.6)");
        DEFAULTS.put("panel",   "rgba(255,255,255,0.035)");
        DEFAULTS.put("border",  "rgba(255,255,255,0.08)");
        DEFAULTS.put("text",    "#e8e8e8");
        DEFAULTS.put("textDim", "#999999");
    }

    private final Parent appRoot;                 // the live launcher scene root
    private final String originalStyle;           // to restore on cancel
    private final Map<String, String> working = new LinkedHashMap<>();

    private ThemeStudio(Parent appRoot) {
        this.appRoot = appRoot;
        this.originalStyle = appRoot != null ? appRoot.getStyle() : "";
        // Seed from the active theme, filling gaps with defaults.
        var active = ThemeManager.activeTheme().colors();
        for (String key : ThemeManager.editableKeys())
            working.put(key, active.getOrDefault(key, DEFAULTS.get(key)));
    }

    public static void show(Stage owner, Parent appRoot, Runnable onThemesChanged) {
        new ThemeStudio(appRoot).open(owner, onThemesChanged);
    }

    private void open(Stage owner, Runnable onThemesChanged) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.NONE); // non-modal so live preview is visible
        dialog.setTitle("Theme Studio");

        Label title = new Label("🎨 Theme Studio");
        title.getStyleClass().add("form-title");
        Label hint = new Label("Tweak colors — the launcher recolors live behind this window.");
        hint.getStyleClass().add("form-label");

        TextField nameField = new TextField(uniqueDefaultName());
        nameField.setPromptText("Theme name");

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(12, 0, 12, 0));

        int row = 0;
        for (String key : ThemeManager.editableKeys()) {
            Label rowLabel = new Label(ThemeManager.labelFor(key));
            rowLabel.getStyleClass().add("form-label");
            rowLabel.setMinWidth(140);

            ColorPicker picker = new ColorPicker(parseColor(working.get(key)));
            picker.setPrefWidth(150);
            boolean allowAlpha = ThemeManager.isTranslucentKey(key);
            picker.setOnAction(e -> {
                working.put(key, toColorString(picker.getValue(), allowAlpha));
                ThemeManager.previewOn(appRoot, working); // live!
            });

            grid.addRow(row++, rowLabel, picker);
        }

        // ── Buttons ────────────────────────────────────────────────────────────
        Button save = new Button("Save & Apply");
        save.getStyleClass().add("launch-btn");
        save.setOnAction(e -> {
            String name = nameField.getText() == null ? "" : nameField.getText().trim();
            if (name.isEmpty()) { nameField.requestFocus(); return; }
            try {
                ThemeManager.saveTheme(name, working);
                ThemeManager.applyTo(appRoot); // now the persisted active theme
                if (onThemesChanged != null) onThemesChanged.run();
                Toast.show("Theme \"" + name + "\" saved & applied");
                dialog.close();
            } catch (Exception ex) {
                Toast.error("Couldn't save theme: " + ex.getMessage());
            }
        });

        Button export = new Button("Export…");
        export.getStyleClass().add("filter-btn");
        export.setOnAction(e -> exportTheme(dialog, nameField.getText()));

        Button reset = new Button("Reset");
        reset.getStyleClass().add("filter-btn");
        reset.setOnAction(e -> {
            working.clear();
            for (String key : ThemeManager.editableKeys())
                working.put(key, DEFAULTS.get(key));
            ThemeManager.previewOn(appRoot, working);
            // Rebuild pickers to reflect the reset values.
            dialog.close();
            open(owner, onThemesChanged);
        });

        Button cancel = new Button("Cancel");
        cancel.getStyleClass().add("filter-btn");
        cancel.setOnAction(e -> {
            if (appRoot != null) appRoot.setStyle(originalStyle); // undo live preview
            dialog.close();
        });

        HBox buttons = new HBox(10, save, export, reset, cancel);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        HBox nameRow = new HBox(10, labelledName(), nameField);
        nameRow.setAlignment(Pos.CENTER_LEFT);

        VBox rootBox = new VBox(10, title, hint, nameRow, grid, buttons);
        rootBox.getStyleClass().add("dialog-root");
        rootBox.setPadding(new Insets(20));

        // Preview the seeded palette immediately so the app matches the pickers.
        ThemeManager.previewOn(appRoot, working);

        // Restore the original look if the user closes with the ✕ (== cancel).
        dialog.setOnCloseRequest(e -> {
            if (appRoot != null) appRoot.setStyle(originalStyle);
        });

        Scene scene = new Scene(rootBox);
        scene.getStylesheets().add(Objects.requireNonNull(
                ThemeStudio.class.getResource("/css/velox.css")).toExternalForm());
        dialog.setScene(scene);
        dialog.show();
    }

    private Label labelledName() {
        Label l = new Label("Name:");
        l.getStyleClass().add("form-label");
        l.setMinWidth(140);
        return l;
    }

    private void exportTheme(Stage owner, String rawName) {
        String name = rawName == null || rawName.isBlank() ? "My Theme" : rawName.trim();
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Theme");
        chooser.setInitialFileName(name.replaceAll("[\\\\/:*?\"<>|]", "_") + ".theme");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Volex theme", "*.theme"));
        File dest = chooser.showSaveDialog(owner);
        if (dest == null) return;
        try {
            java.nio.file.Files.writeString(dest.toPath(),
                    ThemeManager.toThemeText(name, working));
            Toast.show("Exported " + dest.getName() + " — share it with anyone");
        } catch (Exception ex) {
            Toast.error("Export failed: " + ex.getMessage());
        }
    }

    private static String uniqueDefaultName() {
        return "My Theme";
    }

    // ── Color <-> string ────────────────────────────────────────────────────────

    private static Color parseColor(String v) {
        if (v == null || v.isBlank()) return Color.GRAY;
        try { return Color.web(v.trim()); }
        catch (Exception e) { return Color.GRAY; }
    }

    /** {@code #rrggbb} when opaque, {@code rgba(r,g,b,a)} when a translucent key. */
    private static String toColorString(Color c, boolean allowAlpha) {
        int r = (int) Math.round(c.getRed() * 255);
        int g = (int) Math.round(c.getGreen() * 255);
        int b = (int) Math.round(c.getBlue() * 255);
        double a = c.getOpacity();
        if (!allowAlpha || a >= 0.999)
            return String.format("#%02x%02x%02x", r, g, b);
        double rounded = Math.round(a * 1000) / 1000.0;
        return "rgba(" + r + "," + g + "," + b + "," + rounded + ")";
    }
}

package gg.velox.launcher.ui.views;

import gg.velox.launcher.auth.MinecraftProfile;
import gg.velox.launcher.auth.TokenCache;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.prefs.Preferences;

public class SettingsView extends VBox {

    private static final Preferences prefs = Preferences.userRoot().node("gg.velox.launcher");
    private MinecraftProfile profile;

    public SettingsView() {
        setSpacing(32);
        setPadding(new Insets(24));
        build();
    }

    public void setProfile(MinecraftProfile profile) {
        this.profile = profile;
        build();
    }

    private void build() {
        getChildren().clear();

        Label title = new Label("Settings");
        title.getStyleClass().add("hero-name");

        getChildren().addAll(
                title,
                buildAccountSection(),
                buildJavaSection(),
                buildStorageSection()
        );
    }

    // ── Account ───────────────────────────────────────────────────────────────

    private VBox buildAccountSection() {
        VBox section = section("Account");

        if (profile != null) {
            Label name = new Label("Signed in as: " + profile.username);
            name.getStyleClass().add("inst-ver");

            Label uuid = new Label("UUID: " + profile.uuid);
            uuid.getStyleClass().add("inst-ver");
            uuid.setStyle("-fx-text-fill: #555;");

            Button signOut = new Button("Sign Out");
            signOut.getStyleClass().add("launch-btn");
            signOut.setStyle("-fx-background-color: #8b0000;");
            signOut.setOnAction(e -> {
                TokenCache.clear();
                showInfo("Signed out. Restart the launcher to sign in again.");
            });

            section.getChildren().addAll(name, uuid, signOut);
        } else {
            Label notSignedIn = new Label("Not signed in (dev mode)");
            notSignedIn.getStyleClass().add("inst-ver");
            section.getChildren().add(notSignedIn);
        }

        return section;
    }

    // ── Java ──────────────────────────────────────────────────────────────────

    private VBox buildJavaSection() {
        VBox section = section("Java");

        int savedRam = prefs.getInt("default_ram_mb", 4096);
        Label ramLabel = new Label("Default RAM: " + savedRam + " MB");
        ramLabel.getStyleClass().add("inst-ver");

        Slider ramSlider = new Slider(512, 16384, savedRam);
        ramSlider.setMajorTickUnit(1024);
        ramSlider.setMinorTickCount(3);
        ramSlider.setSnapToTicks(true);
        ramSlider.setShowTickMarks(true);
        ramSlider.setPrefWidth(400);
        ramSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            int mb = (newVal.intValue() / 512) * 512;
            ramLabel.setText("Default RAM: " + mb + " MB");
            prefs.putInt("default_ram_mb", mb);
        });

        int savedJavaOverride = prefs.getInt("java_override_version", 0);
        Label javaOverrideLabel = new Label("Force Java version (0 = auto-detect):");
        javaOverrideLabel.getStyleClass().add("inst-ver");

        Spinner<Integer> javaSpinner = new Spinner<>(0, 25, savedJavaOverride);
        javaSpinner.setEditable(true);
        javaSpinner.setPrefWidth(100);
        javaSpinner.valueProperty().addListener((obs, oldVal, newVal) ->
                prefs.putInt("java_override_version", newVal));

        HBox javaRow = new HBox(10, javaOverrideLabel, javaSpinner);
        javaRow.setAlignment(Pos.CENTER_LEFT);

        String javaDir = System.getProperty("user.home") + "/.velox/java";
        Label javaPath = new Label("Auto-downloaded JDKs: " + javaDir);
        javaPath.getStyleClass().add("inst-ver");
        javaPath.setStyle("-fx-text-fill: #555;");

        Button openJavaDir = new Button("Open Folder");
        openJavaDir.setOnAction(e -> {
            try {
                Path p = Paths.get(javaDir);
                Files.createDirectories(p);
                new ProcessBuilder("explorer.exe", p.toString()).start();
            } catch (IOException ex) {
                showInfo("Could not open folder: " + ex.getMessage());
            }
        });

        HBox javaPathRow = new HBox(10, javaPath, openJavaDir);
        javaPathRow.setAlignment(Pos.CENTER_LEFT);

        section.getChildren().addAll(ramLabel, ramSlider, javaRow, javaPathRow);
        return section;
    }

    // ── Storage ───────────────────────────────────────────────────────────────

    private VBox buildStorageSection() {
        VBox section = section("Storage");

        Path veloxDir = Paths.get(System.getProperty("user.home"), ".velox");
        String sizeStr = getFolderSize(veloxDir);

        Label storageLabel = new Label("Volex data folder: " + veloxDir);
        storageLabel.getStyleClass().add("inst-ver");
        storageLabel.setStyle("-fx-text-fill: #555;");

        Label sizeLabel = new Label("Total size: " + sizeStr);
        sizeLabel.getStyleClass().add("inst-ver");

        Button openDir = new Button("Open Folder");
        openDir.setOnAction(e -> {
            try {
                new ProcessBuilder("explorer.exe", veloxDir.toString()).start();
            } catch (IOException ex) {
                showInfo("Could not open folder: " + ex.getMessage());
            }
        });

        Button clearCache = new Button("Clear Asset Cache");
        clearCache.setStyle("-fx-background-color: #3a2a00;");
        clearCache.setOnAction(e -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Delete all cached assets? They will re-download next launch.",
                    ButtonType.YES, ButtonType.NO);
            confirm.setTitle("Clear Cache");
            confirm.showAndWait().ifPresent(bt -> {
                if (bt == ButtonType.YES) {
                    deleteDirectory(veloxDir.resolve("assets").resolve("objects"));
                    sizeLabel.setText("Cache cleared.");
                }
            });
        });

        HBox btnRow = new HBox(10, openDir, clearCache);
        btnRow.setAlignment(Pos.CENTER_LEFT);

        section.getChildren().addAll(storageLabel, sizeLabel, btnRow);
        return section;
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private VBox section(String title) {
        Label header = new Label(title);
        header.getStyleClass().add("inst-name");
        header.setStyle("-fx-font-size: 14px; -fx-text-fill: #aaa;");

        Separator sep = new Separator();
        sep.setMaxWidth(600);

        VBox box = new VBox(12);
        box.getChildren().addAll(header, sep);
        return box;
    }

    private String getFolderSize(Path dir) {
        try (var stream = Files.walk(dir)) {
            long bytes = stream.filter(Files::isRegularFile)
                    .mapToLong(p -> {
                        try { return Files.size(p); } catch (IOException e) { return 0; }
                    })
                    .sum();
            if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
            if (bytes < 1024L * 1024 * 1024) return (bytes / 1024 / 1024) + " MB";
            return String.format("%.1f GB", bytes / 1024.0 / 1024.0 / 1024.0);
        } catch (IOException e) {
            return "unknown";
        }
    }

    private void deleteDirectory(Path dir) {
        if (!Files.exists(dir)) return;
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder())
                    .forEach(p -> { try { Files.delete(p); } catch (IOException ignored) {} });
        } catch (IOException ignored) {}
    }

    private void showInfo(String msg) {
        new Alert(Alert.AlertType.INFORMATION, msg, ButtonType.OK).showAndWait();
    }

    public static int getDefaultRam() {
        return Preferences.userRoot().node("gg.velox.launcher").getInt("default_ram_mb", 4096);
    }

    public static int getJavaOverride() {
        return Preferences.userRoot().node("gg.velox.launcher").getInt("java_override_version", 0);
    }
}
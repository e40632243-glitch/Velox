package gg.velox.launcher.ui.views;

import gg.velox.launcher.auth.MinecraftProfile;
import gg.velox.launcher.auth.TokenCache;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;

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
                buildBehaviorSection(),
                buildFriendsSection(),
                buildAppearanceSection(),
                buildStorageSection(),
                buildAboutSection()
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

        // Cap the slider at what the machine actually has (minus ~2 GB for the
        // OS) instead of a fixed 16 GB that may not exist.
        long totalMb = ((com.sun.management.OperatingSystemMXBean)
                java.lang.management.ManagementFactory.getOperatingSystemMXBean())
                .getTotalMemorySize() / (1024 * 1024);
        int maxRam = (int) Math.max(2048, Math.min(totalMb - 2048, 32768));

        Slider ramSlider = new Slider(512, maxRam, Math.min(savedRam, maxRam));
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

        // Performance profile — applied to newly created instances.
        Label profileLabel = new Label("Performance profile (new instances):");
        profileLabel.getStyleClass().add("inst-ver");
        ChoiceBox<String> profileBox = new ChoiceBox<>();
        profileBox.getItems().addAll("potato", "balanced", "max_fps");
        profileBox.setValue(getDefaultProfile());
        profileBox.valueProperty().addListener((obs, o, n) ->
                prefs.put("jvm_profile", n));
        HBox profileRow = new HBox(10, profileLabel, profileBox);
        profileRow.setAlignment(Pos.CENTER_LEFT);

        // Custom JVM args — appended after ours so they take precedence.
        Label argsLabel = new Label("Custom JVM args (space-separated):");
        argsLabel.getStyleClass().add("inst-ver");
        TextField argsField = new TextField(prefs.get("custom_jvm_args", ""));
        argsField.setPromptText("e.g. -XX:+UseZGC -Dsome.prop=1");
        argsField.setPrefWidth(400);
        argsField.textProperty().addListener((obs, o, n) ->
                prefs.put("custom_jvm_args", n == null ? "" : n.trim()));

        section.getChildren().addAll(ramLabel, ramSlider, javaRow, javaPathRow,
                profileRow, argsLabel, argsField);
        return section;
    }

    // ── Behavior ──────────────────────────────────────────────────────────────

    private VBox buildBehaviorSection() {
        VBox section = section("Behavior");

        CheckBox minimizeBox = new CheckBox("Minimize launcher while the game is running");
        minimizeBox.setSelected(prefs.getBoolean("minimize_on_launch", true));
        minimizeBox.selectedProperty().addListener((o, ov, nv) ->
                prefs.putBoolean("minimize_on_launch", nv));

        CheckBox backupBox = new CheckBox(
                "Back up worlds before every launch (keeps the last 5 — hardcore insurance)");
        backupBox.setSelected(prefs.getBoolean("backup_on_launch", false));
        backupBox.selectedProperty().addListener((o, ov, nv) ->
                prefs.putBoolean("backup_on_launch", nv));

        section.getChildren().addAll(minimizeBox, backupBox);
        return section;
    }

    public static boolean getMinimizeOnLaunch() {
        return Preferences.userRoot().node("gg.velox.launcher")
                .getBoolean("minimize_on_launch", true);
    }

    public static boolean getBackupOnLaunch() {
        return Preferences.userRoot().node("gg.velox.launcher")
                .getBoolean("backup_on_launch", false);
    }

    // ── Friends ─────────────────────────────────────────────────────────────────

    private VBox buildFriendsSection() {
        VBox section = section("Friends");

        // When the launcher ships with a baked-in relay, end users need no setup.
        if (gg.velox.launcher.social.FriendsClient.isBakedIn()) {
            Label baked = new Label("Friends is built in — just open the Friends tab. "
                    + "You're identified by your Minecraft account.");
            baked.getStyleClass().add("inst-ver");
            baked.setWrapText(true);
            section.getChildren().add(baked);
            return section;
        }

        Label label = new Label("Friends server URL:");
        label.getStyleClass().add("inst-ver");
        TextField urlField = new TextField(gg.velox.launcher.social.FriendsClient.serverUrl());
        urlField.setPromptText("wss://your-volex-friends-server.example.com");
        urlField.setPrefWidth(380);

        Button save = new Button("Save & Connect");
        save.getStyleClass().add("launch-btn");
        Label status = new Label();
        status.getStyleClass().add("inst-ver");
        save.setOnAction(e -> {
            gg.velox.launcher.social.FriendsClient.setServerUrl(urlField.getText());
            gg.velox.launcher.social.FriendsClient.shared().reconnect();
            status.setText(gg.velox.launcher.social.FriendsClient.isConfigured()
                    ? "Saved — connecting…" : "Cleared — friends disabled.");
        });

        HBox row = new HBox(10, urlField, save);
        row.setAlignment(Pos.CENTER_LEFT);

        Label hint = new Label("Deploy the relay in friends-server/ to a free host (see its README), "
                + "then paste the wss:// URL here — or bake it into DEFAULT_SERVER_URL so every "
                + "copy of the launcher connects automatically. Friends, presence and DMs are "
                + "keyed to your Minecraft account.");
        hint.getStyleClass().add("inst-ver");
        hint.setStyle("-fx-text-fill: #555;");
        hint.setWrapText(true);

        section.getChildren().addAll(label, row, status, hint);
        return section;
    }

    // ── Appearance ────────────────────────────────────────────────────────────

    private static final java.util.LinkedHashMap<String, String> ACCENTS = new java.util.LinkedHashMap<>();
    static {
        ACCENTS.put("Volex Red", "#dc2626");
        ACCENTS.put("Ocean Blue", "#3b82f6");
        ACCENTS.put("Violet", "#8b5cf6");
        ACCENTS.put("Emerald", "#22c55e");
        ACCENTS.put("Amber", "#f59e0b");
        ACCENTS.put("Cyan", "#06b6d4");
        ACCENTS.put("Rose", "#f43f5e");
    }

    private VBox buildAppearanceSection() {
        VBox section = section("Appearance");

        // Guard so programmatic ChoiceBox resets don't re-fire the listeners.
        boolean[] muted = {false};

        // ── Theme (from ~/.velox/themes/*.theme) ──────────────────────────────
        Label themeLabel = new Label("Theme:");
        themeLabel.getStyleClass().add("inst-ver");

        ChoiceBox<String> themeBox = new ChoiceBox<>();
        Runnable reloadThemes = () -> {
            muted[0] = true;
            themeBox.getItems().setAll(gg.velox.launcher.ui.ThemeManager.loadAll()
                    .stream().map(t -> t.name()).toList());
            String active = gg.velox.launcher.ui.ThemeManager.activeTheme().name();
            themeBox.setValue(themeBox.getItems().contains(active)
                    ? active : gg.velox.launcher.ui.ThemeManager.DEFAULT_THEME);
            muted[0] = false;
        };
        reloadThemes.run();

        // ── Accent (overrides the theme's accent) ─────────────────────────────
        Label accentLabel = new Label("Accent:");
        accentLabel.getStyleClass().add("inst-ver");

        ChoiceBox<String> accentBox = new ChoiceBox<>();
        accentBox.getItems().add("Theme default");
        accentBox.getItems().addAll(ACCENTS.keySet());
        String savedHex = prefs.get("accent_color", "");
        accentBox.setValue(ACCENTS.entrySet().stream()
                .filter(e -> e.getValue().equalsIgnoreCase(savedHex))
                .map(java.util.Map.Entry::getKey)
                .findFirst().orElse("Theme default"));

        themeBox.valueProperty().addListener((o, ov, nv) -> {
            if (muted[0] || nv == null) return;
            gg.velox.launcher.ui.ThemeManager.setActive(nv);
            muted[0] = true;
            accentBox.setValue("Theme default"); // new theme brings its own accent
            muted[0] = false;
            if (getScene() != null)
                gg.velox.launcher.ui.ThemeManager.applyTo(getScene().getRoot());
        });

        accentBox.valueProperty().addListener((o, ov, nv) -> {
            if (muted[0] || nv == null) return;
            if (nv.equals("Theme default")) prefs.remove("accent_color");
            else prefs.put("accent_color", ACCENTS.getOrDefault(nv, "#dc2626"));
            if (getScene() != null)
                gg.velox.launcher.ui.ThemeManager.applyTo(getScene().getRoot());
        });

        Button openThemes = new Button("Open Themes Folder");
        openThemes.getStyleClass().add("filter-btn");
        openThemes.setOnAction(e -> {
            try {
                Files.createDirectories(gg.velox.launcher.ui.ThemeManager.themesDir());
                new ProcessBuilder("explorer.exe",
                        gg.velox.launcher.ui.ThemeManager.themesDir().toString()).start();
            } catch (IOException ignored) {}
        });

        Button reloadBtn = new Button("Reload");
        reloadBtn.getStyleClass().add("filter-btn");
        reloadBtn.setOnAction(e -> {
            reloadThemes.run();
            if (getScene() != null)
                gg.velox.launcher.ui.ThemeManager.applyTo(getScene().getRoot());
        });

        Button studioBtn = new Button("🎨 Theme Studio");
        studioBtn.getStyleClass().add("launch-btn");
        studioBtn.setOnAction(e -> {
            if (getScene() == null) return;
            Stage owner = getScene().getWindow() instanceof Stage s ? s : null;
            gg.velox.launcher.ui.ThemeStudio.show(owner, getScene().getRoot(), reloadThemes);
        });

        HBox themeRow = new HBox(10, themeLabel, themeBox, accentLabel, accentBox);
        themeRow.setAlignment(Pos.CENTER_LEFT);
        HBox themeButtons = new HBox(10, studioBtn, openThemes, reloadBtn);
        themeButtons.setAlignment(Pos.CENTER_LEFT);

        Label hint = new Label("Make your own in Theme Studio, or drop a .theme file in the "
                + "themes folder and hit Reload — see the bundled files for the format.");
        hint.getStyleClass().add("inst-ver");
        hint.setStyle("-fx-text-fill: #555;");

        section.getChildren().addAll(themeRow, themeButtons, hint);
        return section;
    }

    // ── Storage ───────────────────────────────────────────────────────────────

    private VBox buildStorageSection() {
        VBox section = section("Storage");

        Path veloxDir = Paths.get(System.getProperty("user.home"), ".velox");

        Label storageLabel = new Label("Volex data folder: " + veloxDir);
        storageLabel.getStyleClass().add("inst-ver");
        storageLabel.setStyle("-fx-text-fill: #555;");

        Label sizeLabel = new Label("Total size: calculating…");
        sizeLabel.getStyleClass().add("inst-ver");

        // Walking the whole data dir can take seconds on a big install — never
        // do it on the FX thread (it used to freeze the Settings view).
        Thread sizeThread = new Thread(() -> {
            String sizeStr = getFolderSize(veloxDir);
            javafx.application.Platform.runLater(() ->
                    sizeLabel.setText("Total size: " + sizeStr));
        }, "folder-size");
        sizeThread.setDaemon(true);
        sizeThread.start();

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
                    // Tens of thousands of tiny files — never walk them on the FX thread.
                    clearCache.setDisable(true);
                    sizeLabel.setText("Clearing cache…");
                    Thread t = new Thread(() -> {
                        int failures = deleteDirectory(veloxDir.resolve("assets").resolve("objects"));
                        javafx.application.Platform.runLater(() -> {
                            clearCache.setDisable(false);
                            sizeLabel.setText(failures == 0 ? "Cache cleared."
                                    : "Cache mostly cleared — " + failures
                                      + " files were locked (close the game and retry).");
                        });
                    }, "cache-clear");
                    t.setDaemon(true);
                    t.start();
                }
            });
        });

        HBox btnRow = new HBox(10, openDir, clearCache);
        btnRow.setAlignment(Pos.CENTER_LEFT);

        section.getChildren().addAll(storageLabel, sizeLabel, btnRow);
        return section;
    }

    // ── About / updates ───────────────────────────────────────────────────────

    private VBox buildAboutSection() {
        VBox section = section("About");

        Label version = new Label("Volex " + gg.velox.launcher.VeloxApp.VERSION);
        version.getStyleClass().add("inst-ver");

        Button checkBtn = new Button("Check for Updates");
        checkBtn.getStyleClass().add("filter-btn");
        checkBtn.setOnAction(e -> {
            checkBtn.setDisable(true);
            checkBtn.setText("Checking…");
            Thread updateCheckThread = new Thread(() -> {
                var update = gg.velox.launcher.util.UpdateChecker.check();
                javafx.application.Platform.runLater(() -> {
                    checkBtn.setDisable(false);
                    checkBtn.setText("Check for Updates");
                    if (update == null) {
                        gg.velox.launcher.ui.Toast.show("You're on the latest version.");
                    } else {
                        gg.velox.launcher.ui.Toast.show("Volex " + update.version() + " available — opening…");
                        try {
                            java.awt.Desktop.getDesktop().browse(java.net.URI.create(update.url()));
                        } catch (Exception ignored) {}
                    }
                });
            }, "manual-update-check");
            updateCheckThread.setDaemon(true);
            updateCheckThread.start();
        });

        HBox row = new HBox(10, version, checkBtn);
        row.setAlignment(Pos.CENTER_LEFT);
        section.getChildren().add(row);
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

    /** @return how many entries could not be deleted (0 = fully cleared) */
    private int deleteDirectory(Path dir) {
        if (!Files.exists(dir)) return 0;
        java.util.concurrent.atomic.AtomicInteger failures = new java.util.concurrent.atomic.AtomicInteger();
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder())
                    .forEach(p -> {
                        try { Files.delete(p); }
                        catch (IOException e) { failures.incrementAndGet(); }
                    });
        } catch (IOException e) {
            failures.incrementAndGet();
        }
        return failures.get();
    }

    private void showInfo(String msg) {
        new Alert(Alert.AlertType.INFORMATION, msg, ButtonType.OK).showAndWait();
    }

    public static int getDefaultRam() {
        // Auto-tuned to the machine until the user picks a value themselves:
        // half of physical RAM clamped to [2048, 8192] — low-end PCs stop
        // getting a 4 GB default they can't afford.
        return Preferences.userRoot().node("gg.velox.launcher")
                .getInt("default_ram_mb", gg.velox.launcher.util.SystemInfo.recommendedRamMb());
    }

    public static int getJavaOverride() {
        return Preferences.userRoot().node("gg.velox.launcher").getInt("java_override_version", 0);
    }

    /** Default performance profile applied to newly created instances. */
    public static String getDefaultProfile() {
        // "potato" on sub-6GB machines — leaner GC and faster startup by default.
        return Preferences.userRoot().node("gg.velox.launcher")
                .get("jvm_profile", gg.velox.launcher.util.SystemInfo.recommendedJvmProfile());
    }

    /** Extra JVM args supplied by the user, whitespace-split. Empty if none. */
    public static java.util.List<String> getCustomJvmArgs() {
        String raw = Preferences.userRoot().node("gg.velox.launcher")
                .get("custom_jvm_args", "").trim();
        if (raw.isEmpty()) return java.util.List.of();
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String s : raw.split("\\s+")) if (!s.isBlank()) out.add(s);
        return out;
    }
}
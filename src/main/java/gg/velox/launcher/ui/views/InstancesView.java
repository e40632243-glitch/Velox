package gg.velox.launcher.ui.views;

import gg.velox.launcher.auth.MinecraftProfile;
import gg.velox.launcher.game.GameLauncher;
import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.InstanceManager;
import gg.velox.launcher.modrinth.ModrinthAPI;
import gg.velox.launcher.modrinth.ModrinthInstaller;
import gg.velox.launcher.ui.AddInstanceDialog;
import gg.velox.launcher.ui.Animations;
import gg.velox.launcher.ui.EditInstanceDialog;
import gg.velox.launcher.ui.ModsDialog;
import gg.velox.launcher.ui.Toast;
import gg.velox.launcher.util.DiscordRPC;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.layout.*;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class InstancesView extends VBox {

    private final InstanceManager instanceManager = InstanceManager.shared();
    private final FlowPane cardContainer = new FlowPane();
    private final VBox contentHolder = new VBox(18);           // holds flat pane or group sections
    private final java.util.Set<String> collapsedGroups = new java.util.HashSet<>();
    private final Map<String, Button> playButtons = new HashMap<>();
    // Launch state survives card rebuilds (search/edit/install all rebuild cards;
    // a rebuilt card must not show an enabled "▶ Play" for a game that's running).
    private final java.util.Set<String> launchingIds = ConcurrentHashMap.newKeySet();
    private final java.util.Set<String> runningIds = ConcurrentHashMap.newKeySet();
    private final TextField searchField = new TextField();
    private Stage ownerStage;
    private MinecraftProfile profile;
    private ConsoleView consoleView;

    /** projectId → newest version, cached per session so refreshes don't re-hit the API. */
    private static final Map<String, ModrinthAPI.ModrinthVersion> UPDATE_CACHE = new ConcurrentHashMap<>();

    public InstancesView() {
        setSpacing(20);
        setPadding(new Insets(24));

        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        Label title = new Label("Instances");
        title.getStyleClass().add("hero-name");

        searchField.setPromptText("Search instances…");
        searchField.setPrefWidth(220);
        // Filter in memory only — reloading instances.json from disk on every
        // keystroke made typing stutter.
        searchField.textProperty().addListener((o, ov, nv) -> renderCards());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button importBtn = new Button("Import .minecraft");
        importBtn.getStyleClass().add("filter-btn");
        Animations.addButtonPress(importBtn);
        importBtn.setOnAction(e -> importDotMinecraft());

        Button importPackBtn = new Button("Import Pack");
        importPackBtn.getStyleClass().add("filter-btn");
        Animations.addButtonPress(importPackBtn);
        importPackBtn.setOnAction(e -> importVolexPack());

        Button addBtn = new Button("+ Add Instance");
        addBtn.getStyleClass().add("launch-btn");
        Animations.addButtonPress(addBtn);
        addBtn.setOnAction(e -> {
            if (ownerStage != null) {
                AddInstanceDialog.show(ownerStage, instance -> {
                    instanceManager.addInstance(instance);
                    refreshCards();
                });
            }
        });

        header.getChildren().addAll(title, spacer, searchField, importPackBtn, importBtn, addBtn);
        cardContainer.setHgap(12);
        cardContainer.setVgap(12);

        getChildren().addAll(header, contentHolder);
        refreshCards();
    }

    public void setOwnerStage(Stage stage) { this.ownerStage = stage; }
    public void setProfile(MinecraftProfile profile) { this.profile = profile; }
    public void setConsoleView(ConsoleView consoleView) { this.consoleView = consoleView; }

    /** Launch an instance by id — used by the Home hero button. */
    public void launchById(String id) {
        for (Instance instance : instanceManager.getInstances()) {
            if (instance.id.equals(id)) {
                Button btn = playButtons.get(id);
                if (btn != null && !btn.isDisabled()) btn.fire();
                return;
            }
        }
    }

    public void refreshCards() {
        instanceManager.reload();
        renderCards();
    }

    private void renderCards() {
        contentHolder.getChildren().clear();
        cardContainer.getChildren().clear();
        playButtons.clear();

        List<Instance> all = instanceManager.getInstances();
        String filter = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase();
        List<Instance> shown = filter.isEmpty() ? all
                : all.stream().filter(i -> i.name.toLowerCase().contains(filter)).toList();

        if (all.isEmpty()) {
            Label placeholder = new Label("No instances yet — click \"+ Add Instance\" or install a modpack from Modrinth.");
            placeholder.getStyleClass().add("hero-meta");
            Animations.fadeIn(placeholder);
            contentHolder.getChildren().add(placeholder);
            return;
        }
        if (shown.isEmpty()) {
            Label placeholder = new Label("No instances match \"" + searchField.getText().trim() + "\".");
            placeholder.getStyleClass().add("hero-meta");
            contentHolder.getChildren().add(placeholder);
            return;
        }

        boolean anyGroups = shown.stream().anyMatch(i -> i.group != null && !i.group.isBlank());

        // Flat mode (no groups, or while searching): one FlowPane + drag reorder.
        if (!anyGroups || !filter.isEmpty()) {
            for (Instance instance : shown) cardContainer.getChildren().add(buildCard(instance));
            if (filter.isEmpty()) {
                gg.velox.launcher.ui.DragReorder.enable(cardContainer, (from, to) -> {
                    java.util.List<String> order = new java.util.ArrayList<>();
                    for (javafx.scene.Node n : cardContainer.getChildren())
                        if (n.getUserData() instanceof String id) order.add(id);
                    instanceManager.reorder(order);
                });
            }
            contentHolder.getChildren().add(cardContainer);
            Animations.staggerSlideUp(cardContainer.getChildren());
            return;
        }

        // Grouped mode: collapsible sections, ungrouped last. (Order comes from
        // the saved instance order; drag-reorder pauses while grouped.)
        java.util.LinkedHashMap<String, List<Instance>> groups = new java.util.LinkedHashMap<>();
        for (Instance i : shown) {
            String g = (i.group == null || i.group.isBlank()) ? "Ungrouped" : i.group;
            groups.computeIfAbsent(g, k -> new java.util.ArrayList<>()).add(i);
        }
        for (var entry : groups.entrySet()) {
            contentHolder.getChildren().add(buildGroupSection(entry.getKey(), entry.getValue()));
        }
        Animations.staggerSlideUp(contentHolder.getChildren());
    }

    private VBox buildGroupSection(String groupName, List<Instance> members) {
        boolean collapsed = collapsedGroups.contains(groupName);

        Label chevron = new Label(collapsed ? "▸" : "▾");
        chevron.setStyle("-fx-text-fill: #888;");
        Label title = new Label(groupName + "  (" + members.size() + ")");
        title.getStyleClass().add("section-label");
        HBox headerRow = new HBox(8, chevron, title);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        headerRow.setStyle("-fx-cursor: hand;");
        headerRow.setPadding(new Insets(2, 0, 2, 2));

        FlowPane pane = new FlowPane(12, 12);
        for (Instance i : members) pane.getChildren().add(buildCard(i));
        pane.setVisible(!collapsed);
        pane.setManaged(!collapsed);

        headerRow.setOnMouseClicked(e -> {
            boolean nowCollapsed = pane.isVisible();
            if (nowCollapsed) collapsedGroups.add(groupName); else collapsedGroups.remove(groupName);
            pane.setVisible(!nowCollapsed);
            pane.setManaged(!nowCollapsed);
            chevron.setText(nowCollapsed ? "▸" : "▾");
        });

        VBox section = new VBox(10, headerRow, pane);
        return section;
    }

    private VBox buildCard(Instance instance) {
        VBox card = new VBox(8);
        card.getStyleClass().add("instance-card");
        card.setPadding(new Insets(14));
        card.setPrefWidth(240);
        card.setUserData(instance.id); // lets DragReorder map cards back to instances

        // ── Header: icon + name ───────────────────────────────────────────────
        HBox headerRow = new HBox(10);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        headerRow.getChildren().add(gg.velox.launcher.ui.InstanceIcons.tile(instance, 36));

        Label name = new Label(instance.name);
        name.getStyleClass().add("inst-name");
        name.setWrapText(true);
        HBox.setHgrow(name, Priority.ALWAYS);
        headerRow.getChildren().add(name);

        String loaderLabel;
        if (instance.modLoader == null || instance.modLoader.equals("vanilla")) {
            loaderLabel = "Vanilla";
        } else if (instance.modLoaderVersion != null && !instance.modLoaderVersion.isBlank()) {
            loaderLabel = capitalize(instance.modLoader) + " " + instance.modLoaderVersion;
        } else {
            loaderLabel = capitalize(instance.modLoader);
        }

        Label version = new Label(instance.mcVersion + " · " + loaderLabel);
        version.getStyleClass().add("inst-ver");

        Label ram = new Label(instance.allocatedRamMb + " MB RAM"
                + (instance.playtimeMs > 0 ? " · " + formatPlaytime(instance.playtimeMs) : ""));
        ram.getStyleClass().add("inst-ver");

        // ── Launch progress (hidden until a launch starts) ────────────────────
        ProgressBar progress = new ProgressBar(0);
        progress.getStyleClass().add("launch-progress");
        progress.setMaxWidth(Double.MAX_VALUE);
        progress.setVisible(false);
        progress.setManaged(false);

        Button playBtn = new Button("▶ Play");
        playBtn.getStyleClass().add("launch-btn");
        playBtn.setMaxWidth(Double.MAX_VALUE);
        Animations.addButtonPress(playBtn);
        // While running the button becomes a Stop; otherwise it launches.
        playBtn.setOnAction(e -> {
            if (gg.velox.launcher.game.RunningGames.isRunning(instance.id))
                gg.velox.launcher.game.RunningGames.stop(instance.id);
            else
                launchInstance(instance, playBtn, progress);
        });
        playButtons.put(instance.id, playBtn);
        if (gg.velox.launcher.game.RunningGames.isRunning(instance.id)) {
            playBtn.setText("■ Stop");
            playBtn.setDisable(false);
        } else if (launchingIds.contains(instance.id)) {
            playBtn.setText("Launching...");
            playBtn.setDisable(true);
        }

        // ── Footer: update / mods / edit / delete ─────────────────────────────
        Button updateBtn = new Button("⬆ Update");
        updateBtn.getStyleClass().add("update-btn");
        updateBtn.setVisible(false);
        updateBtn.setManaged(false);
        updateBtn.setOnAction(e -> runUpdate(instance, updateBtn, playBtn));

        Button boostBtn = ghostButton("⚡", "#f59e0b");
        javafx.scene.control.Tooltip.install(boostBtn,
                new javafx.scene.control.Tooltip("Boost FPS — install performance mods (Sodium, Lithium…)"));
        boostBtn.setOnAction(e -> boostFps(instance, boostBtn, playBtn));

        Button potatoBtn = ghostButton("🥔", "#a16207");
        javafx.scene.control.Tooltip.install(potatoBtn,
                new javafx.scene.control.Tooltip(
                        "Potato Mode — everything tuned for a low-end PC in one click"));
        potatoBtn.setOnAction(e -> applyPotatoMode(instance, potatoBtn));

        Button modsBtn = ghostButton("Mods", "#0ea5e9");
        modsBtn.setOnAction(e -> ModsDialog.show(ownerStage, instance));

        Button editBtn = ghostButton("✎", "#888");
        editBtn.setOnAction(e ->
                EditInstanceDialog.show(ownerStage, instance, this::refreshCards));

        Button deleteBtn = ghostButton("✕", "#dc2626");
        deleteBtn.setOnAction(e -> confirmDelete(instance, card));

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);
        HBox footer = new HBox(4, updateBtn, footerSpacer, potatoBtn, boostBtn, modsBtn, editBtn, deleteBtn);
        footer.setAlignment(Pos.CENTER_RIGHT);

        card.getChildren().addAll(headerRow, version, ram, progress, playBtn, footer);
        Animations.addCardHover(card);

        checkForUpdate(instance, updateBtn);
        return card;
    }

    // ── Modpack updates ───────────────────────────────────────────────────────

    private void checkForUpdate(Instance instance, Button updateBtn) {
        if (instance.modrinthProjectId == null || instance.modrinthVersionId == null) return;

        ModrinthAPI.ModrinthVersion cached = UPDATE_CACHE.get(instance.modrinthProjectId);
        if (cached != null) {
            showUpdateIfNewer(instance, cached, updateBtn);
            return;
        }
        Thread updateCheckThread = new Thread(() -> {
            try {
                List<ModrinthAPI.ModrinthVersion> versions =
                        new ModrinthAPI().getVersions(instance.modrinthProjectId, instance.modLoader, null);
                if (versions.isEmpty()) return;
                ModrinthAPI.ModrinthVersion latest = versions.get(0);
                UPDATE_CACHE.put(instance.modrinthProjectId, latest);
                Platform.runLater(() -> showUpdateIfNewer(instance, latest, updateBtn));
            } catch (Exception ignored) {
                // Update badge is best-effort; never bother the user about it.
            }
        }, "update-check");
        updateCheckThread.setDaemon(true);
        updateCheckThread.start();
    }

    private void showUpdateIfNewer(Instance instance, ModrinthAPI.ModrinthVersion latest, Button updateBtn) {
        if (!latest.versionId.equals(instance.modrinthVersionId)) {
            updateBtn.setText("⬆ " + latest.versionNumber);
            updateBtn.setVisible(true);
            updateBtn.setManaged(true);
            Animations.fadeIn(updateBtn);
        }
    }

    private void runUpdate(Instance instance, Button updateBtn, Button playBtn) {
        ModrinthAPI.ModrinthVersion latest = UPDATE_CACHE.get(instance.modrinthProjectId);
        if (latest == null) return;

        updateBtn.setDisable(true);
        updateBtn.setText("Updating…");
        playBtn.setDisable(true);

        Thread modpackUpdateThread = new Thread(() -> {
            try {
                ModrinthInstaller.update(instance, latest, instanceManager, p -> {
                    if (consoleView != null) consoleView.appendLog("[Modrinth] " + p);
                });
                Platform.runLater(() -> {
                    Toast.show(instance.name + " updated to " + latest.versionNumber);
                    refreshCards();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    updateBtn.setDisable(false);
                    updateBtn.setText("⬆ Update");
                    playBtn.setDisable(false);
                    Toast.error("Update failed: " + ex.getMessage());
                    if (consoleView != null) consoleView.appendLog("[ERROR] " + ex.getMessage());
                });
            }
        }, "modpack-update");
        modpackUpdateThread.setDaemon(true);
        modpackUpdateThread.start();
    }

    // ── Import the official launcher's .minecraft ─────────────────────────────

    /**
     * Points a Volex instance at the official launcher's {@code .minecraft} folder,
     * so existing worlds, resource packs and settings just work. The folder is
     * referenced, not copied — and the delete-guard below ensures Volex can never
     * erase it.
     */
    /** Import a shared .volexpack (created via Edit Instance → Export…). */
    private void importVolexPack() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Import Volex Pack");
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("Volex pack", "*.volexpack"));
        java.io.File file = chooser.showOpenDialog(ownerStage);
        if (file == null) return;

        Toast.show("Importing " + file.getName() + "…");
        Thread t = new Thread(() -> {
            try {
                Instance imported =
                        gg.velox.launcher.game.InstanceExporter.importPack(file.toPath());
                instanceManager.addInstance(imported);
                Platform.runLater(() -> {
                    refreshCards();
                    Toast.show("Imported \"" + imported.name + "\" — ready to play");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> Toast.error("Import failed: " + ex.getMessage()));
            }
        }, "volexpack-import");
        t.setDaemon(true);
        t.start();
    }

    private void importDotMinecraft() {
        Path dotMinecraft = Paths.get(System.getenv("APPDATA") == null
                ? System.getProperty("user.home") + "\\AppData\\Roaming"
                : System.getenv("APPDATA"), ".minecraft");
        if (!Files.isDirectory(dotMinecraft)) {
            Toast.error("No .minecraft folder found — has the official launcher been used?");
            return;
        }
        boolean already = instanceManager.getInstances().stream()
                .anyMatch(i -> Paths.get(i.installPath).equals(dotMinecraft));
        if (already) {
            Toast.show(".minecraft is already imported.");
            return;
        }

        Toast.show("Importing .minecraft…");
        Thread importThread = new Thread(() -> {
            String version;
            try {
                // Latest release as a sensible default; changeable in ✎ Edit later.
                version = new gg.velox.launcher.game.VersionManifest()
                        .fetchReleaseVersions().get(0).id;
            } catch (Exception e) {
                version = "1.21.1";
            }
            Instance imported = new Instance("My .minecraft", version, "vanilla");
            imported.installPath = dotMinecraft.toString();
            instanceManager.addInstance(imported);
            Platform.runLater(() -> {
                refreshCards();
                Toast.show("Imported — worlds and settings included");
            });
        }, "import-dotminecraft");
        importThread.setDaemon(true);
        importThread.start();
    }

    /** True if the folder is one Volex created itself (safe to erase). */
    private static boolean isVolexManaged(Path dir) {
        Path managedRoot = Paths.get(System.getProperty("user.home"), ".velox", "instances")
                .toAbsolutePath().normalize();
        return dir.toAbsolutePath().normalize().startsWith(managedRoot);
    }

    // ── Potato Mode ───────────────────────────────────────────────────────────

    private void applyPotatoMode(Instance instance, Button potatoBtn) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Tune \"" + instance.name + "\" for a low-end PC?\n\n"
                + "• potato JVM profile + 2 GB heap\n"
                + "• performance video settings (8-chunk render distance, VSync off, "
                + "fast graphics, no clouds — your keybinds and sound settings stay)\n"
                + (instance.modLoader != null && !instance.modLoader.equals("vanilla")
                        ? "• FPS mod suite for " + capitalize(instance.modLoader) + "\n"
                        : "")
                + "\nYou can undo the JVM/RAM part anytime in Edit.",
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setTitle("Potato Mode");
        confirm.setHeaderText("🥔 Potato Mode");
        confirm.getDialogPane().getStylesheets().add(
                getClass().getResource("/css/velox.css").toExternalForm());

        confirm.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            potatoBtn.setDisable(true);
            Thread t = new Thread(() -> {
                try {
                    var result = gg.velox.launcher.game.PotatoMode.apply(instance, p -> {
                        if (consoleView != null) consoleView.appendLog("[Volex] " + p);
                    });
                    Platform.runLater(() -> {
                        Toast.show("🥔 Potato Mode: " + result.modsSummary());
                        refreshCards();
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        potatoBtn.setDisable(false);
                        Toast.error("Potato Mode failed: " + ex.getMessage());
                    });
                }
            }, "potato-mode");
            t.setDaemon(true);
            t.start();
        });
    }

    // ── FPS boost ─────────────────────────────────────────────────────────────

    private void boostFps(Instance instance, Button boostBtn, Button playBtn) {
        boolean isVanilla = instance.modLoader == null || instance.modLoader.equals("vanilla");
        boolean forgeLike = "forge".equals(instance.modLoader) || "neoforge".equals(instance.modLoader);

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                (isVanilla
                        ? "This converts \"" + instance.name + "\" into an optimized Fabric instance "
                          + "and installs the performance mod suite:\n\n"
                        : "This installs the performance mod suite into \"" + instance.name + "\":\n\n")
                + (forgeLike
                        ? "Sodium/Embeddium (renderer, the big one), Canary/Lithium, FerriteCore, "
                          + "EntityCulling, ImmediatelyFast, ModernFix, Dynamic FPS.\n\n"
                        : "Sodium (renderer, the big one), Lithium, FerriteCore, EntityCulling, "
                          + "ImmediatelyFast, Krypton, ModernFix, Dynamic FPS.\n\n")
                + "All pure optimization — no gameplay changes. Anything without a build "
                + "for this MC version is skipped automatically.",
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setTitle("Boost FPS");
        confirm.setHeaderText("⚡ Boost FPS");
        confirm.getDialogPane().getStylesheets().add(
                getClass().getResource("/css/velox.css").toExternalForm());

        confirm.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            boostBtn.setDisable(true);
            playBtn.setDisable(true);
            Thread boostThread = new Thread(() -> {
                try {
                    if (isVanilla) {
                        if (consoleView != null)
                            consoleView.appendLog("[Volex] Attaching Fabric loader…");
                        gg.velox.launcher.game.FpsOptimizer.attachFabric(instance);
                    }
                    var result = gg.velox.launcher.game.FpsOptimizer.install(instance, p -> {
                        if (consoleView != null) consoleView.appendLog("[Volex] " + p);
                    });
                    Platform.runLater(() -> {
                        Toast.show("⚡ FPS boost: " + result.summary());
                        refreshCards();
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        boostBtn.setDisable(false);
                        playBtn.setDisable(false);
                        Toast.error("Boost failed: " + ex.getMessage());
                        if (consoleView != null) consoleView.appendLog("[ERROR] " + ex.getMessage());
                    });
                }
            }, "fps-boost");
            boostThread.setDaemon(true);
            boostThread.start();
        });
    }

    // ── Delete ────────────────────────────────────────────────────────────────

    private void confirmDelete(Instance instance, VBox card) {
        ButtonType removeOnly   = new ButtonType("Remove Only");
        ButtonType removeFiles  = new ButtonType("Remove + Delete Files");
        ButtonType cancel       = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Remove \"" + instance.name + "\"?\n\n"
                + "\"Remove + Delete Files\" also erases its folder — including worlds, "
                + "configs and screenshots. This cannot be undone.",
                removeOnly, removeFiles, cancel);
        confirm.setTitle("Remove Instance");
        confirm.setHeaderText(null);
        // Alerts don't inherit the scene stylesheet — attach it so the .dialog-pane
        // rules in velox.css actually apply.
        confirm.getDialogPane().getStylesheets().add(
                getClass().getResource("/css/velox.css").toExternalForm());

        confirm.showAndWait().ifPresent(bt -> {
            if (bt == cancel) return;
            Animations.shake(card);
            instanceManager.removeInstance(instance.id);
            if (bt == removeFiles) {
                Path dir = Paths.get(instance.installPath);
                if (isVolexManaged(dir)) {
                    Thread deleteThread = new Thread(() -> deleteDirectory(dir), "instance-delete");
                    deleteThread.setDaemon(true);
                    deleteThread.start();
                } else {
                    // Imported folders (e.g. the official .minecraft) are never erased.
                    Toast.show("Removed from Volex — external folder kept safe");
                }
            }
            Toast.show("\"" + instance.name + "\" removed");
            refreshCards();
        });
    }

    private static void deleteDirectory(Path dir) {
        if (!Files.exists(dir)) return;
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder())
                    .forEach(p -> { try { Files.delete(p); } catch (IOException ignored) {} });
        } catch (IOException ignored) {}
    }

    private Button ghostButton(String text, String hoverColor) {
        Button btn = new Button(text);
        String base = "-fx-background-color: transparent; -fx-text-fill: #444; -fx-font-size: 11px; -fx-cursor: hand;";
        String hover = "-fx-background-color: transparent; -fx-text-fill: " + hoverColor + "; -fx-font-size: 11px; -fx-cursor: hand;";
        btn.setStyle(base);
        btn.setOnMouseEntered(e -> btn.setStyle(hover));
        btn.setOnMouseExited(e -> btn.setStyle(base));
        return btn;
    }

    // ── Launch ────────────────────────────────────────────────────────────────

    /** Update the play button currently on screen for this instance (cards get rebuilt). */
    private void setPlayState(String instanceId, String text, boolean disabled) {
        Button b = playButtons.get(instanceId);
        if (b != null) {
            b.setText(text);
            b.setDisable(disabled);
        }
    }

    private void launchInstance(Instance instance, Button playBtn, ProgressBar progress) {
        // Guard: never launch a second copy of an already-running/launching instance.
        if (gg.velox.launcher.game.RunningGames.isRunning(instance.id)
                || launchingIds.contains(instance.id)) {
            Toast.show(instance.name + " is already running.");
            return;
        }
        launchingIds.add(instance.id);
        playBtn.setDisable(true);
        playBtn.setText("Launching...");
        progress.setVisible(true);
        progress.setManaged(true);
        progress.setProgress(ProgressBar.INDETERMINATE_PROGRESS);

        String accessToken = profile != null ? profile.minecraftAccessToken : "dev-fake-token";
        String username    = profile != null ? profile.username : "DevTester";
        String uuid        = profile != null ? profile.uuid : "00000000-0000-0000-0000-000000000000";

        if (consoleView != null) consoleView.clear();
        instanceManager.touchLastPlayed(instance.id);
        DiscordRPC.setLaunching(instance.name);

        Runnable hideProgress = () -> {
            progress.setVisible(false);
            progress.setManaged(false);
        };

        Thread launchThread = new Thread(() -> {
            try {
                if (SettingsView.getBackupOnLaunch()) {
                    if (consoleView != null)
                        consoleView.appendLog("[Volex] Backing up worlds before launch…");
                    Path backup = gg.velox.launcher.game.WorldBackup.backupAll(instance);
                    if (backup != null && consoleView != null)
                        consoleView.appendLog("[Volex] Worlds safe: backups\\"
                                + backup.getFileName());
                }
                GameLauncher launcher = new GameLauncher();
                // Boot timer: t0 when the JVM spawns ("[Volex] Launching …"),
                // stop at the title screen ("Sound engine started") — measures
                // actual game boot, not our download/install phase.
                long[] bootTimer = {0, 0}; // [0]=t0, [1]=already reported
                Process process = launcher.launch(instance, accessToken, username, uuid, null,
                        p -> Platform.runLater(() -> {
                            setPlayState(instance.id, truncate(p, 18), true);
                            if (consoleView != null) consoleView.appendLog("[Volex] " + p);
                        }),
                        log -> {
                            if (consoleView != null) consoleView.appendLog(log);
                            if (log.contains("[Volex] Launching ")) {
                                bootTimer[0] = System.currentTimeMillis();
                            } else if (bootTimer[1] == 0 && bootTimer[0] > 0
                                    && log.contains("Sound engine started")) {
                                bootTimer[1] = 1;
                                long secs = (System.currentTimeMillis() - bootTimer[0] + 500) / 1000;
                                if (consoleView != null)
                                    consoleView.appendLog("[Volex] ⏱ Boot took " + secs + "s ("
                                            + (instance.jvmProfile == null ? "balanced" : instance.jvmProfile)
                                            + " profile)");
                                Toast.show("⏱ " + instance.name + " booted in " + secs + "s");
                            }
                        },
                        fraction -> Platform.runLater(() -> progress.setProgress(fraction))
                );
                long sessionStart = System.currentTimeMillis();
                launchingIds.remove(instance.id);
                runningIds.add(instance.id);
                gg.velox.launcher.game.RunningGames.register(instance.id, instance.name, process);
                DiscordRPC.setPlaying(instance.name, instance.mcVersion, instance.modLoader);
                Platform.runLater(() -> {
                    setPlayState(instance.id, "■ Stop", false); // running → click to stop
                    hideProgress.run();
                    if (SettingsView.getMinimizeOnLaunch() && ownerStage != null)
                        ownerStage.setIconified(true);
                });

                process.onExit().thenAccept(p -> {
                    instanceManager.addPlaytime(instance.id,
                            System.currentTimeMillis() - sessionStart);
                    runningIds.remove(instance.id);
                    gg.velox.launcher.game.RunningGames.unregister(instance.id);
                    DiscordRPC.setGameEnded();
                    if (consoleView != null)
                        consoleView.appendLog("[Volex] Game exited (code " + p.exitValue() + ")");
                    if (p.exitValue() != 0) reportCrash(instance);
                    Platform.runLater(() -> {
                        setPlayState(instance.id, "▶ Play", false);
                        if (SettingsView.getMinimizeOnLaunch() && ownerStage != null)
                            ownerStage.setIconified(false);
                        if (p.exitValue() != 0)
                            Toast.error(instance.name + " crashed (exit " + p.exitValue() + ") — see Console");
                    });
                });
            } catch (Exception ex) {
                launchingIds.remove(instance.id);
                runningIds.remove(instance.id);
                gg.velox.launcher.game.RunningGames.unregister(instance.id);
                DiscordRPC.setGameEnded();
                Platform.runLater(() -> {
                    setPlayState(instance.id, "▶ Play", false);
                    hideProgress.run();
                    Toast.error("Launch failed — see Console");
                    if (consoleView != null)
                        consoleView.appendLog("[ERROR] " + ex.getMessage());
                    ex.printStackTrace();
                });
            }
        }, "mc-launch");
        launchThread.setDaemon(true);
        launchThread.start();
    }

    /** After a crash, surface the newest crash report in the console. */
    private void reportCrash(Instance instance) {
        try {
            Path crashDir = Paths.get(instance.installPath, "crash-reports");
            if (!Files.isDirectory(crashDir)) return;
            try (var stream = Files.list(crashDir)) {
                stream.max(java.util.Comparator.comparingLong(p -> p.toFile().lastModified()))
                        .ifPresent(latest -> {
                            String text = "";
                            try { text = Files.readString(latest); } catch (IOException ignored) {}
                            if (consoleView != null) {
                                consoleView.appendLog("[Volex] Crash report: " + latest);
                                text.lines().limit(12)
                                        .forEach(l -> consoleView.appendLog("[Crash] " + l));
                            }
                            // 🩺 Crash Doctor: translate the crash into a plain fix.
                            String fix = gg.velox.launcher.game.CrashDoctor.diagnose(text);
                            if (fix != null) {
                                if (consoleView != null)
                                    consoleView.appendLog("[Volex] 🩺 Crash Doctor: " + fix);
                                Platform.runLater(() -> Toast.error("🩺 " + fix));
                            }
                        });
            }
        } catch (IOException ignored) {}
    }

    private String capitalize(String s) {
        if (s == null || s.isBlank()) return s;
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }

    private String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    static String formatPlaytime(long ms) {
        long mins = ms / 60_000;
        if (mins < 60) return mins + "m played";
        return String.format("%.1fh played", mins / 60.0);
    }
}

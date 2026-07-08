package gg.velox.launcher.ui;

import gg.velox.launcher.game.Instance;
import gg.velox.launcher.modrinth.ModrinthAPI;
import gg.velox.launcher.util.Downloader;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Per-instance mod manager: see what's installed, enable/disable/delete mods,
 * and install new ones from Modrinth filtered to the instance's loader + MC
 * version. Disabling works the standard launcher way — renaming the jar to
 * {@code .jar.disabled} so the loader skips it.
 */
public class ModsDialog {

    private final Instance instance;
    private final ModrinthAPI api = new ModrinthAPI();
    private final VBox installedList = new VBox(6);
    private final VBox searchResults = new VBox(6);
    private final Label installedCount = new Label();
    /** jar → newer Modrinth version, filled by the update check. */
    private final java.util.Map<Path, ModrinthAPI.ModrinthVersion> pendingUpdates =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final Button updateAllBtn = new Button("⬆ Update All");

    private ModsDialog(Instance instance) {
        this.instance = instance;
    }

    public static void show(Stage owner, Instance instance) {
        new ModsDialog(instance).open(owner);
    }

    private void open(Stage owner) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle("Mods — " + instance.name);

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(buildInstalledTab(), buildBrowseTab(),
                buildAssetTab("Shaders", instance.installPath + "/shaderpacks", "shader", "iris", true),
                buildAssetTab("Resource Packs", instance.installPath + "/resourcepacks", "resourcepack", null, false));

        VBox root = new VBox(tabs);
        root.getStyleClass().add("dialog-root");
        VBox.setVgrow(tabs, Priority.ALWAYS);

        Scene scene = new Scene(root, 720, 540);
        scene.getStylesheets().add(Objects.requireNonNull(
                ModsDialog.class.getResource("/css/velox.css")).toExternalForm());
        dialog.setScene(scene);
        dialog.show();
    }

    // ── Installed tab ────────────────────────────────────────────────────────

    private Tab buildInstalledTab() {
        installedList.setPadding(new Insets(12));

        installedCount.getStyleClass().add("form-label");

        Button openFolder = new Button("Open Folder");
        openFolder.getStyleClass().add("filter-btn");
        openFolder.setOnAction(e -> {
            try {
                Files.createDirectories(instance.modsDir());
                new ProcessBuilder("explorer.exe", instance.modsDir().toString()).start();
            } catch (IOException ignored) {}
        });

        Button refresh = new Button("Refresh");
        refresh.getStyleClass().add("filter-btn");
        refresh.setOnAction(e -> refreshInstalled());

        Button checkUpdates = new Button("Check Updates");
        checkUpdates.getStyleClass().add("filter-btn");
        checkUpdates.setOnAction(e -> checkForUpdates(checkUpdates));

        updateAllBtn.getStyleClass().add("update-btn");
        updateAllBtn.setVisible(false);
        updateAllBtn.setManaged(false);
        updateAllBtn.setOnAction(e -> updateAll());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox toolbar = new HBox(10, installedCount, spacer, updateAllBtn, checkUpdates, refresh, openFolder);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(12, 12, 0, 12));

        ScrollPane scroll = new ScrollPane(installedList);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");

        VBox content = new VBox(4, toolbar, scroll);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        refreshInstalled();

        Tab tab = new Tab("Installed", content);
        return tab;
    }

    private void refreshInstalled() {
        installedList.getChildren().clear();
        Path modsDir = instance.modsDir();
        if (!Files.isDirectory(modsDir)) {
            installedCount.setText("0 mods");
            installedList.getChildren().add(emptyLabel(
                    "No mods folder yet — install something from the Browse tab."));
            return;
        }
        try (var stream = Files.list(modsDir)) {
            List<Path> jars = stream
                    .filter(p -> {
                        String n = p.getFileName().toString().toLowerCase();
                        return n.endsWith(".jar") || n.endsWith(".jar.disabled");
                    })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase()))
                    .toList();
            long enabled = jars.stream()
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".jar")).count();
            installedCount.setText(jars.size() + " mods (" + enabled + " enabled)");
            if (jars.isEmpty()) {
                installedList.getChildren().add(emptyLabel(
                        "No mods installed — try the Browse tab."));
                return;
            }
            for (Path jar : jars) installedList.getChildren().add(buildModRow(jar));
            Animations.staggerSlideUp(installedList.getChildren());
        } catch (IOException e) {
            installedList.getChildren().add(emptyLabel("Couldn't read mods folder: " + e.getMessage()));
        }
    }

    private HBox buildModRow(Path jar) {
        String fileName = jar.getFileName().toString();
        boolean enabled = fileName.toLowerCase().endsWith(".jar");
        String displayName = enabled
                ? fileName.substring(0, fileName.length() - 4)
                : fileName.substring(0, fileName.length() - 13);

        CheckBox toggle = new CheckBox(displayName);
        toggle.setSelected(enabled);
        toggle.setOnAction(e -> {
            try {
                Path target = enabled
                        ? jar.resolveSibling(fileName + ".disabled")
                        : jar.resolveSibling(fileName.substring(0, fileName.length() - 9));
                Files.move(jar, target);
                refreshInstalled();
            } catch (IOException ex) {
                Toast.error("Couldn't rename " + fileName);
                toggle.setSelected(enabled);
            }
        });

        Label size = new Label(fileSize(jar));
        size.getStyleClass().add("inst-ver");

        Button delete = new Button("✕");
        delete.setStyle("-fx-background-color: transparent; -fx-text-fill: #444; -fx-cursor: hand;");
        delete.setOnMouseEntered(e -> delete.setStyle(
                "-fx-background-color: transparent; -fx-text-fill: #dc2626; -fx-cursor: hand;"));
        delete.setOnMouseExited(e -> delete.setStyle(
                "-fx-background-color: transparent; -fx-text-fill: #444; -fx-cursor: hand;"));
        delete.setOnAction(e -> {
            try {
                Files.deleteIfExists(jar);
                Toast.show("Deleted " + displayName);
                refreshInstalled();
            } catch (IOException ex) {
                Toast.error("Couldn't delete " + fileName);
            }
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox row = new HBox(10, toggle, spacer, size, delete);
        ModrinthAPI.ModrinthVersion newer = pendingUpdates.get(jar);
        if (newer != null) {
            Button updateBtn = new Button("⬆ " + newer.versionNumber);
            updateBtn.getStyleClass().add("update-btn");
            updateBtn.setOnAction(e -> {
                updateBtn.setDisable(true);
                Thread t = new Thread(() -> updateMod(jar, newer), "mod-update");
                t.setDaemon(true);
                t.start();
            });
            row.getChildren().add(3, updateBtn);
        }
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("instance-card");
        row.setPadding(new Insets(10, 12, 10, 12));
        return row;
    }

    // ── Mod updates ──────────────────────────────────────────────────────────

    /** One bulk request: SHA-1 every jar, ask Modrinth for the newest build of each. */
    private void checkForUpdates(Button trigger) {
        trigger.setDisable(true);
        trigger.setText("Checking…");
        Thread t = new Thread(() -> {
            try {
                java.util.Map<String, Path> byHash = new java.util.HashMap<>();
                if (!Files.isDirectory(instance.modsDir())) {
                    Platform.runLater(() -> {
                        trigger.setDisable(false);
                        trigger.setText("Check Updates");
                        Toast.show("No mods to check.");
                    });
                    return;
                }
                try (var stream = Files.list(instance.modsDir())) {
                    for (Path jar : stream.filter(p -> {
                        String n = p.getFileName().toString().toLowerCase();
                        return n.endsWith(".jar") || n.endsWith(".jar.disabled");
                    }).toList()) {
                        byHash.put(sha1(jar), jar);
                    }
                }
                if (byHash.isEmpty()) {
                    Platform.runLater(() -> {
                        trigger.setDisable(false);
                        trigger.setText("Check Updates");
                        Toast.show("No mods to check.");
                    });
                    return;
                }

                java.util.Map<String, ModrinthAPI.ModrinthVersion> latest =
                        api.latestForHashes(byHash.keySet(), instance.modLoader, instance.mcVersion);

                pendingUpdates.clear();
                for (var entry : latest.entrySet()) {
                    ModrinthAPI.ModrinthVersion v = entry.getValue();
                    ModrinthAPI.ModrinthFile primary = primaryFile(v);
                    // Same hash back = already newest; unknown hashes just don't appear.
                    if (primary != null && !primary.sha1.equalsIgnoreCase(entry.getKey()))
                        pendingUpdates.put(byHash.get(entry.getKey()), v);
                }

                Platform.runLater(() -> {
                    trigger.setDisable(false);
                    trigger.setText("Check Updates");
                    updateAllBtn.setVisible(!pendingUpdates.isEmpty());
                    updateAllBtn.setManaged(!pendingUpdates.isEmpty());
                    updateAllBtn.setText("⬆ Update All (" + pendingUpdates.size() + ")");
                    refreshInstalled();
                    Toast.show(pendingUpdates.isEmpty()
                            ? "All mods are up to date ✓"
                            : pendingUpdates.size() + " update(s) available");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    trigger.setDisable(false);
                    trigger.setText("Check Updates");
                    Toast.error("Update check failed: " + ex.getMessage());
                });
            }
        }, "mod-update-check");
        t.setDaemon(true);
        t.start();
    }

    /** Swap one jar for its newer build, preserving the enabled/disabled state. */
    private void updateMod(Path oldJar, ModrinthAPI.ModrinthVersion newer) {
        try {
            ModrinthAPI.ModrinthFile file = primaryFile(newer);
            if (file == null) throw new IOException("no primary file on " + newer.versionNumber);

            boolean wasDisabled = oldJar.getFileName().toString()
                    .toLowerCase().endsWith(".disabled");
            String newName = wasDisabled ? file.filename + ".disabled" : file.filename;
            Path dest = instance.modsDir().resolve(newName);

            Downloader.fetch(new Downloader.Task(file.url, dest, file.sha1, file.size));
            if (!dest.equals(oldJar)) Files.deleteIfExists(oldJar);
            pendingUpdates.remove(oldJar);

            Platform.runLater(() -> {
                updateAllBtn.setVisible(!pendingUpdates.isEmpty());
                updateAllBtn.setManaged(!pendingUpdates.isEmpty());
                updateAllBtn.setText("⬆ Update All (" + pendingUpdates.size() + ")");
                refreshInstalled();
                Toast.show("Updated to " + file.filename);
            });
        } catch (Exception ex) {
            Platform.runLater(() -> Toast.error("Update failed: " + ex.getMessage()));
        }
    }

    private void updateAll() {
        updateAllBtn.setDisable(true);
        Thread t = new Thread(() -> {
            for (var entry : new java.util.HashMap<>(pendingUpdates).entrySet())
                updateMod(entry.getKey(), entry.getValue());
            Platform.runLater(() -> updateAllBtn.setDisable(false));
        }, "mod-update-all");
        t.setDaemon(true);
        t.start();
    }

    private static ModrinthAPI.ModrinthFile primaryFile(ModrinthAPI.ModrinthVersion v) {
        return v.files.stream().filter(f -> f.primary).findFirst()
                .orElse(v.files.isEmpty() ? null : v.files.get(0));
    }

    private static String sha1(Path file) throws IOException {
        try {
            var md = java.security.MessageDigest.getInstance("SHA-1");
            try (var in = Files.newInputStream(file)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder(40);
            for (byte b : md.digest()) sb.append(Character.forDigit((b >> 4) & 0xF, 16))
                                          .append(Character.forDigit(b & 0xF, 16));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-1 unavailable", e);
        }
    }

    // ── Browse tab ───────────────────────────────────────────────────────────

    private Tab buildBrowseTab() {
        VBox content = new VBox(10);
        content.setPadding(new Insets(12));

        if (instance.modLoader == null || instance.modLoader.equals("vanilla")) {
            content.getChildren().add(emptyLabel(
                    "This is a vanilla instance — mods need a Fabric or Quilt instance."));
            return new Tab("Browse Modrinth", content);
        }

        TextField search = new TextField();
        search.setPromptText("Search mods for " + instance.mcVersion + " / " + instance.modLoader + "…");
        HBox.setHgrow(search, Priority.ALWAYS);

        Button searchBtn = new Button("Search");
        searchBtn.getStyleClass().add("launch-btn");
        Animations.addButtonPress(searchBtn);

        Runnable doSearch = () -> runSearch(search.getText());
        search.setOnAction(e -> doSearch.run());
        searchBtn.setOnAction(e -> doSearch.run());

        HBox searchBar = new HBox(8, search, searchBtn);

        searchResults.setPadding(new Insets(4, 0, 0, 0));
        ScrollPane scroll = new ScrollPane(searchResults);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        content.getChildren().addAll(searchBar, scroll);
        runSearch(""); // popular mods on open

        return new Tab("Browse Modrinth", content);
    }

    private int searchGeneration = 0;

    private void runSearch(String query) {
        int generation = ++searchGeneration;
        searchResults.getChildren().setAll(emptyLabel("Searching…"));
        Thread searchThread = new Thread(() -> {
            try {
                List<ModrinthAPI.ModrinthProject> results = api.searchProjects(
                        query, "mod", instance.modLoader, instance.mcVersion, 20, 0);
                Platform.runLater(() -> {
                    if (generation != searchGeneration) return; // superseded
                    searchResults.getChildren().clear();
                    if (results.isEmpty()) {
                        searchResults.getChildren().add(emptyLabel("No compatible mods found."));
                        return;
                    }
                    for (ModrinthAPI.ModrinthProject p : results)
                        searchResults.getChildren().add(buildResultRow(p));
                    Animations.staggerSlideUp(searchResults.getChildren());
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    if (generation != searchGeneration) return;
                    searchResults.getChildren()
                            .setAll(emptyLabel("Search failed: " + e.getMessage()));
                });
            }
        }, "mod-search");
        searchThread.setDaemon(true);
        searchThread.start();
    }

    private HBox buildResultRow(ModrinthAPI.ModrinthProject project) {
        VBox info = new VBox(2);
        Label name = new Label(project.title);
        name.getStyleClass().add("inst-name");
        Label desc = new Label(project.description);
        desc.getStyleClass().add("inst-ver");
        desc.setWrapText(true);
        desc.setMaxHeight(34);
        Label meta = new Label(java.text.NumberFormat.getInstance()
                .format(project.downloads) + " downloads");
        meta.getStyleClass().add("inst-mods");
        info.getChildren().addAll(name, desc, meta);
        HBox.setHgrow(info, Priority.ALWAYS);

        Button install = new Button("Install");
        install.getStyleClass().add("launch-btn");
        Animations.addButtonPress(install);
        install.setOnAction(e -> installMod(project, install));

        HBox row = new HBox(12, info, install);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("instance-card");
        row.setPadding(new Insets(12));
        return row;
    }

    private void installMod(ModrinthAPI.ModrinthProject project, Button install) {
        install.setDisable(true);
        install.setText("Installing…");
        Thread installThread = new Thread(() -> {
            try {
                // Newest version compatible with this instance's loader + MC version.
                List<ModrinthAPI.ModrinthVersion> versions =
                        api.getVersions(project.projectId, instance.modLoader, instance.mcVersion);
                if (versions.isEmpty())
                    throw new RuntimeException("no compatible version");

                ModrinthAPI.ModrinthVersion version = versions.get(0);
                ModrinthAPI.ModrinthFile file = version.files.stream()
                        .filter(f -> f.primary)
                        .findFirst()
                        .orElse(version.files.isEmpty() ? null : version.files.get(0));
                if (file == null) throw new RuntimeException("no files in version");

                Files.createDirectories(instance.modsDir());
                Downloader.fetch(new Downloader.Task(
                        file.url, instance.modsDir().resolve(file.filename), file.sha1, file.size));

                Platform.runLater(() -> {
                    install.setText("Installed ✓");
                    Toast.show(project.title + " " + version.versionNumber + " installed");
                    refreshInstalled();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    install.setDisable(false);
                    install.setText("Install");
                    Toast.error("Install failed: " + ex.getMessage());
                });
            }
        }, "mod-install");
        installThread.setDaemon(true);
        installThread.start();
    }

    // ── Generic content tabs (shaders, resource packs) ───────────────────────

    /**
     * A tab for zip-based content dropped into a folder: installed list with
     * delete, plus a Modrinth search filtered by project type. Shaders also
     * auto-install the Iris mod they need to render.
     */
    private Tab buildAssetTab(String label, String folderPath, String projectType,
                              String loaderFacet, boolean needsIris) {
        java.nio.file.Path folder = java.nio.file.Paths.get(folderPath);
        VBox content = new VBox(10);
        content.setPadding(new Insets(12));

        boolean vanilla = instance.modLoader == null || instance.modLoader.equals("vanilla");
        if (needsIris && vanilla) {
            content.getChildren().add(emptyLabel(
                    "Shaders need a Fabric or Quilt instance — hit ⚡ Boost FPS on the card first "
                    + "(it installs Fabric + Sodium, which Iris shaders run on)."));
            return new Tab(label, content);
        }

        VBox installedBox = new VBox(6);
        Label countLabel = new Label();
        countLabel.getStyleClass().add("form-label");

        Runnable refreshInstalledAssets = () -> refreshAssets(folder, installedBox, countLabel, label);

        Button openFolder = new Button("Open Folder");
        openFolder.getStyleClass().add("filter-btn");
        openFolder.setOnAction(e -> {
            try {
                Files.createDirectories(folder);
                new ProcessBuilder("explorer.exe", folder.toString()).start();
            } catch (IOException ignored) {}
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox toolbar = new HBox(10, countLabel, spacer, openFolder);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        TextField search = new TextField();
        search.setPromptText("Search " + label.toLowerCase() + " for " + instance.mcVersion + "…");
        HBox.setHgrow(search, Priority.ALWAYS);
        Button searchBtn = new Button("Search");
        searchBtn.getStyleClass().add("launch-btn");
        Animations.addButtonPress(searchBtn);
        HBox searchBar = new HBox(8, search, searchBtn);

        VBox results = new VBox(6);
        ScrollPane scroll = new ScrollPane(new VBox(10, installedBox, results));
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        Runnable doSearch = () -> {
            results.getChildren().setAll(emptyLabel("Searching…"));
            Thread assetSearchThread = new Thread(() -> {
                try {
                    List<ModrinthAPI.ModrinthProject> found = api.searchProjects(
                            search.getText(), projectType, loaderFacet, instance.mcVersion, 15, 0);
                    Platform.runLater(() -> {
                        results.getChildren().clear();
                        if (found.isEmpty()) {
                            results.getChildren().add(emptyLabel("Nothing compatible found."));
                            return;
                        }
                        for (ModrinthAPI.ModrinthProject p : found)
                            results.getChildren().add(buildAssetResultRow(
                                    p, folder, loaderFacet, needsIris, refreshInstalledAssets));
                        Animations.staggerSlideUp(results.getChildren());
                    });
                } catch (Exception e) {
                    Platform.runLater(() -> results.getChildren()
                            .setAll(emptyLabel("Search failed: " + e.getMessage())));
                }
            }, "asset-search");
            assetSearchThread.setDaemon(true);
            assetSearchThread.start();
        };
        search.setOnAction(e -> doSearch.run());
        searchBtn.setOnAction(e -> doSearch.run());

        refreshInstalledAssets.run();
        doSearch.run();

        content.getChildren().addAll(toolbar, searchBar, scroll);
        return new Tab(label, content);
    }

    private void refreshAssets(java.nio.file.Path folder, VBox box, Label count, String label) {
        box.getChildren().clear();
        if (!Files.isDirectory(folder)) {
            count.setText("0 installed");
            return;
        }
        try (var stream = Files.list(folder)) {
            List<java.nio.file.Path> items = stream
                    .filter(p -> !p.getFileName().toString().startsWith("."))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase()))
                    .toList();
            count.setText(items.size() + " installed");
            for (java.nio.file.Path item : items) {
                Label name = new Label(item.getFileName().toString());
                name.getStyleClass().add("inst-name");

                Button delete = new Button("✕");
                delete.setStyle("-fx-background-color: transparent; -fx-text-fill: #444; -fx-cursor: hand;");
                delete.setOnAction(e -> {
                    try {
                        Files.deleteIfExists(item);
                        refreshAssets(folder, box, count, label);
                    } catch (IOException ex) {
                        Toast.error("Couldn't delete " + item.getFileName());
                    }
                });

                Region rs = new Region();
                HBox.setHgrow(rs, Priority.ALWAYS);
                HBox row = new HBox(10, name, rs, new Label(fileSize(item)), delete);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("instance-card");
                row.setPadding(new Insets(8, 12, 8, 12));
                box.getChildren().add(row);
            }
        } catch (IOException ignored) {}
    }

    private HBox buildAssetResultRow(ModrinthAPI.ModrinthProject project,
                                     java.nio.file.Path folder, String loaderFacet,
                                     boolean needsIris, Runnable onInstalled) {
        VBox info = new VBox(2);
        Label name = new Label(project.title);
        name.getStyleClass().add("inst-name");
        Label desc = new Label(project.description);
        desc.getStyleClass().add("inst-ver");
        desc.setWrapText(true);
        desc.setMaxHeight(34);
        info.getChildren().addAll(name, desc);
        HBox.setHgrow(info, Priority.ALWAYS);

        Button install = new Button("Install");
        install.getStyleClass().add("launch-btn");
        Animations.addButtonPress(install);
        install.setOnAction(e -> {
            install.setDisable(true);
            install.setText("Installing…");
            Thread assetInstallThread = new Thread(() -> {
                try {
                    List<ModrinthAPI.ModrinthVersion> versions =
                            api.getVersions(project.projectId, loaderFacet, instance.mcVersion);
                    if (versions.isEmpty()) throw new RuntimeException("no compatible version");
                    ModrinthAPI.ModrinthVersion version = versions.get(0);
                    ModrinthAPI.ModrinthFile file = version.files.stream()
                            .filter(f -> f.primary).findFirst()
                            .orElse(version.files.isEmpty() ? null : version.files.get(0));
                    if (file == null) throw new RuntimeException("no files");

                    Files.createDirectories(folder);
                    Downloader.fetch(new Downloader.Task(
                            file.url, folder.resolve(file.filename), file.sha1, file.size));

                    if (needsIris) ensureIrisInstalled();

                    Platform.runLater(() -> {
                        install.setText("Installed ✓");
                        Toast.show(project.title + " installed");
                        onInstalled.run();
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        install.setDisable(false);
                        install.setText("Install");
                        Toast.error("Install failed: " + ex.getMessage());
                    });
                }
            }, "asset-install");
            assetInstallThread.setDaemon(true);
            assetInstallThread.start();
        });

        HBox row = new HBox(12, info, install);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("instance-card");
        row.setPadding(new Insets(12));
        return row;
    }

    /** Shaders render through the Iris mod — install it alongside the first shader pack. */
    private void ensureIrisInstalled() {
        try {
            Files.createDirectories(instance.modsDir());
            try (var stream = Files.list(instance.modsDir())) {
                if (stream.anyMatch(p -> p.getFileName().toString().toLowerCase().contains("iris")))
                    return;
            }
            List<ModrinthAPI.ModrinthVersion> versions =
                    api.getVersions("iris", instance.modLoader, instance.mcVersion);
            if (versions.isEmpty() && instance.modLoader.equals("quilt"))
                versions = api.getVersions("iris", "fabric", instance.mcVersion);
            if (versions.isEmpty()) return;
            ModrinthAPI.ModrinthFile file = versions.get(0).files.stream()
                    .filter(f -> f.primary).findFirst()
                    .orElse(versions.get(0).files.isEmpty() ? null : versions.get(0).files.get(0));
            if (file == null) return;
            Downloader.fetch(new Downloader.Task(
                    file.url, instance.modsDir().resolve(file.filename), file.sha1, file.size));
            Toast.show("Iris (shader engine) installed too");
        } catch (Exception ignored) {
            // Shader still lands in the folder; Iris can be added manually.
        }
    }

    private static Label emptyLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("hero-meta");
        l.setWrapText(true);
        return l;
    }

    private static String fileSize(Path p) {
        try {
            long bytes = Files.size(p);
            if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
            return String.format("%.1f MB", bytes / 1024.0 / 1024.0);
        } catch (IOException e) {
            return "";
        }
    }
}

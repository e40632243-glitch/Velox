package gg.velox.launcher.ui;

import gg.velox.launcher.game.Instance;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Per-world save manager: back up a single world, restore any backup, delete
 * worlds — the safety net people want right before updating a modpack.
 * Backups are zips relative to {@code saves/}, so restoring is a plain unzip.
 */
public class WorldsDialog {

    private final Instance instance;
    private final Path savesDir;
    private final Path backupsDir;
    private final VBox worldsBox = new VBox(6);
    private final VBox backupsBox = new VBox(6);

    private WorldsDialog(Instance instance) {
        this.instance = instance;
        this.savesDir = Paths.get(instance.installPath, "saves");
        this.backupsDir = Paths.get(instance.installPath, "backups");
    }

    public static void show(Stage owner, Instance instance) {
        new WorldsDialog(instance).open(owner);
    }

    private void open(Stage owner) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle("Worlds — " + instance.name);

        Label worldsHeader = new Label("WORLDS");
        worldsHeader.getStyleClass().add("section-label");
        Label backupsHeader = new Label("BACKUPS");
        backupsHeader.getStyleClass().add("section-label");

        VBox content = new VBox(12, worldsHeader, worldsBox, backupsHeader, backupsBox);
        content.setPadding(new Insets(16));

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");

        VBox root = new VBox(scroll);
        root.getStyleClass().add("dialog-root");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        refreshWorlds();
        refreshBackups();

        Scene scene = new Scene(root, 640, 480);
        scene.getStylesheets().add(Objects.requireNonNull(
                WorldsDialog.class.getResource("/css/velox.css")).toExternalForm());
        dialog.setScene(scene);
        dialog.show();
    }

    // ── Worlds ────────────────────────────────────────────────────────────────

    private void refreshWorlds() {
        worldsBox.getChildren().clear();
        if (!Files.isDirectory(savesDir)) {
            worldsBox.getChildren().add(emptyLabel("No worlds yet — play the instance first."));
            return;
        }
        try (var stream = Files.list(savesDir)) {
            List<Path> worlds = stream.filter(Files::isDirectory)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase()))
                    .toList();
            if (worlds.isEmpty()) {
                worldsBox.getChildren().add(emptyLabel("No worlds yet — play the instance first."));
                return;
            }
            for (Path world : worlds) worldsBox.getChildren().add(worldRow(world));
            Animations.staggerSlideUp(worldsBox.getChildren());
        } catch (IOException e) {
            worldsBox.getChildren().add(emptyLabel("Couldn't read saves: " + e.getMessage()));
        }
    }

    private HBox worldRow(Path world) {
        VBox info = new VBox(2);
        Label name = new Label(world.getFileName().toString());
        name.getStyleClass().add("inst-name");
        Label meta = new Label("…");
        meta.getStyleClass().add("inst-ver");
        info.getChildren().addAll(name, meta);
        HBox.setHgrow(info, Priority.ALWAYS);

        // Size can be slow on big worlds — compute off-thread.
        new Thread(() -> {
            String size = folderSize(world);
            Platform.runLater(() -> meta.setText(size));
        }, "world-size").start();

        Button backup = new Button("Backup");
        backup.getStyleClass().add("filter-btn");
        backup.setOnAction(e -> {
            backup.setDisable(true);
            backup.setText("Zipping…");
            new Thread(() -> {
                try {
                    backupWorld(world);
                    Platform.runLater(() -> {
                        backup.setDisable(false);
                        backup.setText("Backup");
                        Toast.show("\"" + world.getFileName() + "\" backed up");
                        refreshBackups();
                    });
                } catch (IOException ex) {
                    Platform.runLater(() -> {
                        backup.setDisable(false);
                        backup.setText("Backup");
                        Toast.error("Backup failed: " + ex.getMessage());
                    });
                }
            }, "world-backup").start();
        });

        Button open = new Button("Open");
        open.getStyleClass().add("filter-btn");
        open.setOnAction(e -> {
            try {
                new ProcessBuilder("explorer.exe", world.toString()).start();
            } catch (IOException ignored) {}
        });

        Button delete = new Button("✕");
        delete.setStyle("-fx-background-color: transparent; -fx-text-fill: #444; -fx-cursor: hand;");
        delete.setOnAction(e -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Delete world \"" + world.getFileName() + "\"? This cannot be undone "
                    + "(make a backup first!).", ButtonType.YES, ButtonType.NO);
            confirm.getDialogPane().getStylesheets().add(Objects.requireNonNull(
                    getClass().getResource("/css/velox.css")).toExternalForm());
            confirm.showAndWait().ifPresent(bt -> {
                if (bt != ButtonType.YES) return;
                Thread deleteThread = new Thread(() -> {
                    boolean fullyDeleted = deleteRecursive(world);
                    Platform.runLater(() -> {
                        if (fullyDeleted) {
                            Toast.show("World deleted");
                        } else {
                            Toast.error("Couldn't fully delete — is the game running? "
                                    + "Close it and try again.");
                        }
                        refreshWorlds();
                    });
                }, "world-delete");
                deleteThread.setDaemon(true);
                deleteThread.start();
            });
        });

        HBox row = new HBox(8, info, backup, open, delete);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("instance-card");
        row.setPadding(new Insets(10, 12, 10, 12));
        return row;
    }

    // ── Backups ───────────────────────────────────────────────────────────────

    private void refreshBackups() {
        backupsBox.getChildren().clear();
        if (!Files.isDirectory(backupsDir)) {
            backupsBox.getChildren().add(emptyLabel("No backups yet."));
            return;
        }
        try (var stream = Files.list(backupsDir)) {
            List<Path> zips = stream.filter(p -> p.getFileName().toString().endsWith(".zip"))
                    .sorted(Comparator.comparing((Path p) -> p.toFile().lastModified()).reversed())
                    .toList();
            if (zips.isEmpty()) {
                backupsBox.getChildren().add(emptyLabel("No backups yet."));
                return;
            }
            for (Path zip : zips) backupsBox.getChildren().add(backupRow(zip));
        } catch (IOException ignored) {}
    }

    private HBox backupRow(Path zip) {
        VBox info = new VBox(2);
        Label name = new Label(zip.getFileName().toString());
        name.getStyleClass().add("inst-name");
        Label meta = new Label(fileSize(zip) + " · "
                + new SimpleDateFormat("MMM d, HH:mm").format(new Date(zip.toFile().lastModified())));
        meta.getStyleClass().add("inst-ver");
        info.getChildren().addAll(name, meta);
        HBox.setHgrow(info, Priority.ALWAYS);

        Button restore = new Button("Restore");
        restore.getStyleClass().add("filter-btn");
        restore.setOnAction(e -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Restore this backup into saves/? Files with the same names are overwritten.",
                    ButtonType.YES, ButtonType.NO);
            confirm.getDialogPane().getStylesheets().add(Objects.requireNonNull(
                    getClass().getResource("/css/velox.css")).toExternalForm());
            confirm.showAndWait().ifPresent(bt -> {
                if (bt != ButtonType.YES) return;
                restore.setDisable(true);
                restore.setText("Restoring…");
                new Thread(() -> {
                    try {
                        restoreBackup(zip);
                        Platform.runLater(() -> {
                            restore.setDisable(false);
                            restore.setText("Restore");
                            Toast.show("Backup restored");
                            refreshWorlds();
                        });
                    } catch (IOException ex) {
                        Platform.runLater(() -> {
                            restore.setDisable(false);
                            restore.setText("Restore");
                            Toast.error("Restore failed: " + ex.getMessage());
                        });
                    }
                }, "world-restore").start();
            });
        });

        Button delete = new Button("✕");
        delete.setStyle("-fx-background-color: transparent; -fx-text-fill: #444; -fx-cursor: hand;");
        delete.setOnAction(e -> {
            try {
                Files.deleteIfExists(zip);
                refreshBackups();
            } catch (IOException ignored) {}
        });

        HBox row = new HBox(8, info, restore, delete);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("instance-card");
        row.setPadding(new Insets(10, 12, 10, 12));
        return row;
    }

    // ── File ops ──────────────────────────────────────────────────────────────

    private void backupWorld(Path world) throws IOException {
        Files.createDirectories(backupsDir);
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        Path zipFile = backupsDir.resolve(world.getFileName() + "-" + stamp + ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(
                new BufferedOutputStream(Files.newOutputStream(zipFile)));
             var stream = Files.walk(world)) {
            for (Path p : stream.filter(Files::isRegularFile).toList()) {
                // Entries relative to saves/ so restore is a plain unzip into saves/.
                zos.putNextEntry(new ZipEntry(
                        savesDir.relativize(p).toString().replace('\\', '/')));
                Files.copy(p, zos);
                zos.closeEntry();
            }
        }
    }

    private void restoreBackup(Path zip) throws IOException {
        Files.createDirectories(savesDir);
        try (ZipInputStream zis = new ZipInputStream(
                new BufferedInputStream(Files.newInputStream(zip)))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                Path out = savesDir.resolve(entry.getName()).normalize();
                if (!out.startsWith(savesDir))
                    throw new IOException("Unsafe zip entry: " + entry.getName());
                if (entry.isDirectory()) {
                    Files.createDirectories(out);
                } else {
                    Files.createDirectories(out.getParent());
                    Files.copy(zis, out, StandardCopyOption.REPLACE_EXISTING);
                }
                zis.closeEntry();
            }
        }
    }

    /** @return true only if everything was actually deleted (locked files survive) */
    private static boolean deleteRecursive(Path dir) {
        boolean[] ok = { true };
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder())
                    .forEach(p -> {
                        try { Files.delete(p); }
                        catch (IOException e) { ok[0] = false; }
                    });
        } catch (IOException e) {
            ok[0] = false;
        }
        return ok[0] && !Files.exists(dir);
    }

    private static String folderSize(Path dir) {
        try (var stream = Files.walk(dir)) {
            long bytes = stream.filter(Files::isRegularFile)
                    .mapToLong(p -> { try { return Files.size(p); } catch (IOException e) { return 0; } })
                    .sum();
            return formatBytes(bytes);
        } catch (IOException e) {
            return "?";
        }
    }

    private static String fileSize(Path p) {
        try { return formatBytes(Files.size(p)); } catch (IOException e) { return "?"; }
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        if (bytes < 1024L * 1024 * 1024) return (bytes / 1024 / 1024) + " MB";
        return String.format("%.1f GB", bytes / 1024.0 / 1024.0 / 1024.0);
    }

    private static Label emptyLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("hero-meta");
        l.setWrapText(true);
        return l;
    }
}

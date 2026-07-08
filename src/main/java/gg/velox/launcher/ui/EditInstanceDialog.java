package gg.velox.launcher.ui;

import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.InstanceManager;
import gg.velox.launcher.ui.Toast;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;

/**
 * Per-instance settings: rename, RAM allocation, JVM performance profile and a
 * shortcut to the instance folder. Before this dialog existed an instance was
 * frozen with whatever the global defaults were at creation time.
 */
public class EditInstanceDialog {

    public static void show(Stage owner, Instance instance, Runnable onSaved) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle("Edit " + instance.name);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(14);
        grid.setPadding(new Insets(20));
        grid.getStyleClass().add("dialog-root");

        Label title = new Label(instance.name);
        title.getStyleClass().add("form-title");
        grid.add(title, 0, 0, 2, 1);

        TextField nameField = new TextField(instance.name);

        Label ramValue = new Label(instance.allocatedRamMb + " MB");
        ramValue.getStyleClass().add("form-label");
        Slider ramSlider = new Slider(512, 16384, instance.allocatedRamMb);
        ramSlider.setMajorTickUnit(1024);
        ramSlider.setSnapToTicks(true);
        ramSlider.setMinorTickCount(1);
        ramSlider.setPrefWidth(280);
        ramSlider.valueProperty().addListener((o, ov, nv) -> {
            int mb = (nv.intValue() / 512) * 512;
            ramValue.setText(mb + " MB");
        });
        HBox ramRow = new HBox(10, ramSlider, ramValue);
        ramRow.setAlignment(Pos.CENTER_LEFT);

        ChoiceBox<String> profileBox = new ChoiceBox<>();
        profileBox.getItems().addAll("potato", "balanced", "max_fps");
        profileBox.setValue(instance.jvmProfile == null ? "balanced" : instance.jvmProfile);

        Button openFolder = new Button("Open Folder");
        openFolder.getStyleClass().add("filter-btn");
        openFolder.setOnAction(e -> {
            try {
                Path dir = Paths.get(instance.installPath);
                Files.createDirectories(dir);
                new ProcessBuilder("explorer.exe", dir.toString()).start();
            } catch (IOException ignored) {}
        });

        Button backupBtn = new Button("Backup Worlds");
        backupBtn.getStyleClass().add("filter-btn");
        backupBtn.setOnAction(e -> backupWorlds(instance, backupBtn));

        Button screenshotsBtn = new Button("Screenshots");
        screenshotsBtn.getStyleClass().add("filter-btn");
        screenshotsBtn.setOnAction(e -> ScreenshotsDialog.show(owner, instance));

        Button exportBtn = new Button("Export…");
        exportBtn.getStyleClass().add("filter-btn");
        exportBtn.setOnAction(e -> exportInstance(instance, exportBtn, dialog));

        Button duplicateBtn = new Button("Duplicate");
        duplicateBtn.getStyleClass().add("filter-btn");
        duplicateBtn.setOnAction(e -> {
            Instance copy = new Instance(instance.name + " (copy)",
                    instance.mcVersion, instance.modLoader);
            copy.modLoaderVersion = instance.modLoaderVersion;
            copy.allocatedRamMb = instance.allocatedRamMb;
            copy.jvmProfile = instance.jvmProfile;
            InstanceManager.shared().addInstance(copy);
            Toast.show("Duplicated as \"" + copy.name + "\" (fresh folder)");
            if (onSaved != null) onSaved.run();
            dialog.close();
        });

        Button worldsBtn = new Button("Worlds…");
        worldsBtn.getStyleClass().add("filter-btn");
        worldsBtn.setOnAction(e -> WorldsDialog.show(owner, instance));

        Button repairBtn = new Button("Repair");
        repairBtn.getStyleClass().add("filter-btn");
        javafx.scene.control.Tooltip.install(repairBtn, new javafx.scene.control.Tooltip(
                "Clear cached game files so they re-verify + re-download next launch "
                + "(worlds, mods and settings are kept)"));
        repairBtn.setOnAction(e -> {
            repairBtn.setDisable(true);
            repairBtn.setText("Repairing…");
            Thread t = new Thread(() -> {
                try {
                    String summary = gg.velox.launcher.game.RepairService.repair(instance, msg -> {});
                    javafx.application.Platform.runLater(() -> {
                        repairBtn.setDisable(false);
                        repairBtn.setText("Repair");
                        Toast.show("🔧 " + summary);
                    });
                } catch (Exception ex) {
                    javafx.application.Platform.runLater(() -> {
                        repairBtn.setDisable(false);
                        repairBtn.setText("Repair");
                        Toast.error("Repair failed: " + ex.getMessage());
                    });
                }
            }, "instance-repair");
            t.setDaemon(true);
            t.start();
        });

        HBox filesRow = new HBox(8, openFolder, screenshotsBtn, backupBtn);
        HBox toolsRow = new HBox(8, worldsBtn, duplicateBtn, exportBtn, repairBtn);

        TextField jvmArgsField = new TextField(
                instance.customJvmArgs == null ? "" : instance.customJvmArgs);
        jvmArgsField.setPromptText("e.g. -XX:+UseZGC (this instance only)");
        jvmArgsField.setPrefWidth(280);

        TextField groupField = new TextField(instance.group == null ? "" : instance.group);
        groupField.setPromptText("e.g. SMP, Modded, Testing (optional)");
        groupField.setPrefWidth(280);

        grid.addRow(1, formLabel("Name:"), nameField);
        grid.addRow(2, formLabel("Group:"), groupField);
        grid.addRow(3, formLabel("RAM:"), ramRow);
        grid.addRow(4, formLabel("Performance:"), profileBox);
        grid.addRow(5, formLabel("JVM args:"), jvmArgsField);
        grid.addRow(6, formLabel("Files:"), filesRow);
        grid.addRow(7, formLabel("Tools:"), toolsRow);

        Button saveBtn = new Button("Save");
        saveBtn.getStyleClass().add("launch-btn");
        Button cancelBtn = new Button("Cancel");
        cancelBtn.getStyleClass().add("filter-btn");
        cancelBtn.setOnAction(e -> dialog.close());

        saveBtn.setOnAction(e -> {
            String newName = nameField.getText().trim();
            if (!newName.isEmpty()) instance.name = newName;
            instance.allocatedRamMb = (((int) ramSlider.getValue()) / 512) * 512;
            instance.jvmProfile = profileBox.getValue();
            instance.customJvmArgs = jvmArgsField.getText() == null
                    ? null : jvmArgsField.getText().trim();
            String g = groupField.getText() == null ? "" : groupField.getText().trim();
            instance.group = g.isEmpty() ? null : g;
            InstanceManager.shared().updateInstance(instance);
            if (onSaved != null) onSaved.run();
            dialog.close();
        });

        HBox buttons = new HBox(10, saveBtn, cancelBtn);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        grid.add(buttons, 0, 8, 2, 1);

        Scene scene = new Scene(grid);
        scene.getStylesheets().add(Objects.requireNonNull(
                EditInstanceDialog.class.getResource("/css/velox.css")).toExternalForm());
        dialog.setScene(scene);
        dialog.show();
    }

    /** Share the instance as a .volexpack zip (mods + configs, no worlds/logs). */
    private static void exportInstance(Instance instance, Button trigger, Stage dialog) {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Export Instance");
        chooser.setInitialFileName(instance.name.replaceAll("[\\\\/:*?\"<>|]", "_") + ".volexpack");
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("Volex pack", "*.volexpack"));
        java.io.File dest = chooser.showSaveDialog(dialog);
        if (dest == null) return;

        trigger.setDisable(true);
        trigger.setText("Exporting…");
        Thread t = new Thread(() -> {
            try {
                gg.velox.launcher.game.InstanceExporter.export(instance, dest.toPath());
                javafx.application.Platform.runLater(() -> {
                    trigger.setDisable(false);
                    trigger.setText("Export…");
                    Toast.show("Exported — share " + dest.getName() + " with anyone on Volex");
                });
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() -> {
                    trigger.setDisable(false);
                    trigger.setText("Export…");
                    Toast.error("Export failed: " + ex.getMessage());
                });
            }
        }, "instance-export");
        t.setDaemon(true);
        t.start();
    }

    /** Zip {@code saves/} into {@code backups/worlds-<timestamp>.zip} off the FX thread. */
    private static void backupWorlds(Instance instance, Button trigger) {
        Path saves = Paths.get(instance.installPath, "saves");
        if (!Files.isDirectory(saves)) {
            Toast.show("No worlds to back up yet.");
            return;
        }
        trigger.setDisable(true);
        trigger.setText("Backing up…");
        new Thread(() -> {
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss")
                    .format(new java.util.Date());
            Path zipFile = Paths.get(instance.installPath, "backups", "worlds-" + stamp + ".zip");
            try {
                Files.createDirectories(zipFile.getParent());
                try (var zos = new java.util.zip.ZipOutputStream(
                        new java.io.BufferedOutputStream(Files.newOutputStream(zipFile)));
                     var stream = Files.walk(saves)) {
                    for (Path p : stream.filter(Files::isRegularFile).toList()) {
                        zos.putNextEntry(new java.util.zip.ZipEntry(
                                saves.relativize(p).toString().replace('\\', '/')));
                        Files.copy(p, zos);
                        zos.closeEntry();
                    }
                }
                javafx.application.Platform.runLater(() -> {
                    trigger.setDisable(false);
                    trigger.setText("Backup Worlds");
                    Toast.show("Worlds backed up to backups\\" + zipFile.getFileName());
                });
            } catch (IOException ex) {
                javafx.application.Platform.runLater(() -> {
                    trigger.setDisable(false);
                    trigger.setText("Backup Worlds");
                    Toast.error("Backup failed: " + ex.getMessage());
                });
            }
        }, "world-backup").start();
    }

    private static Label formLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("form-label");
        return l;
    }
}

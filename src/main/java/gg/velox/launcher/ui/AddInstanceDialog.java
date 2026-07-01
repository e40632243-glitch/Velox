package gg.velox.launcher.ui;

import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.ModLoaderApi;
import gg.velox.launcher.game.VersionManifest;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public class AddInstanceDialog {

    public static void show(Stage owner, Consumer<Instance> onCreate) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle("Add Instance");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(12);
        grid.setPadding(new Insets(20));

        TextField nameField = new TextField();
        nameField.setPromptText("My Modpack");

        ComboBox<VersionManifest.VersionEntry> versionBox = new ComboBox<>();
        versionBox.setPromptText("Loading versions...");
        versionBox.setDisable(true);

        ComboBox<String> loaderBox = new ComboBox<>();
        loaderBox.getItems().addAll("Vanilla", "Fabric", "Forge", "Quilt");
        loaderBox.setValue("Vanilla");

        ComboBox<String> loaderVersionBox = new ComboBox<>();
        loaderVersionBox.setPromptText("N/A");
        loaderVersionBox.setDisable(true);

        Label status = new Label("");

        grid.addRow(0, new Label("Name:"), nameField);
        grid.addRow(1, new Label("Minecraft Version:"), versionBox);
        grid.addRow(2, new Label("Mod Loader:"), loaderBox);
        grid.addRow(3, new Label("Loader Version:"), loaderVersionBox);
        grid.add(status, 0, 4, 2, 1);

        Button createBtn = new Button("Create");
        createBtn.setDisable(true);
        Button cancelBtn = new Button("Cancel");
        cancelBtn.setOnAction(e -> dialog.close());

        HBox buttons = new HBox(10, createBtn, cancelBtn);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        grid.add(buttons, 0, 5, 2, 1);

        VersionManifest manifest = new VersionManifest();
        ModLoaderApi loaderApi = new ModLoaderApi();

        // Load MC versions
        CompletableFuture.supplyAsync(() -> {
            try {
                return manifest.fetchReleaseVersions();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).thenAccept(versions -> Platform.runLater(() -> {
            versionBox.getItems().addAll(versions);
            versionBox.setDisable(false);
            versionBox.setPromptText("Select version");
            if (!versions.isEmpty()) versionBox.setValue(versions.get(0));
        })).exceptionally(ex -> {
            Platform.runLater(() -> status.setText("Failed to load versions: " + ex.getMessage()));
            return null;
        });

        Runnable refreshLoaderVersions = () -> {
            String loader = loaderBox.getValue();
            VersionManifest.VersionEntry mcVersion = versionBox.getValue();
            loaderVersionBox.getItems().clear();
            loaderVersionBox.setDisable(true);

            if (loader.equals("Vanilla") || mcVersion == null) {
                loaderVersionBox.setPromptText("N/A");
                return;
            }

            loaderVersionBox.setPromptText("Loading...");
            CompletableFuture.supplyAsync(() -> {
                try {
                    switch (loader) {
                        case "Fabric": return loaderApi.fetchFabricLoaderVersions();
                        case "Quilt": return loaderApi.fetchQuiltLoaderVersions();
                        case "Forge":
                            String recommended = loaderApi.fetchForgeRecommended(mcVersion.id);
                            return recommended != null ? List.of(recommended) : List.<String>of();
                        default: return List.<String>of();
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }).thenAccept(versionsList -> Platform.runLater(() -> {
                loaderVersionBox.getItems().addAll(versionsList);
                if (!versionsList.isEmpty()) {
                    loaderVersionBox.setValue(versionsList.get(0));
                    loaderVersionBox.setDisable(false);
                    loaderVersionBox.setPromptText("Select version");
                } else {
                    loaderVersionBox.setPromptText("No builds available for this MC version");
                }
            })).exceptionally(ex -> {
                Platform.runLater(() -> loaderVersionBox.setPromptText("Failed to load"));
                return null;
            });
        };

        loaderBox.setOnAction(e -> refreshLoaderVersions.run());
        versionBox.setOnAction(e -> refreshLoaderVersions.run());

        Runnable validate = () -> {
            boolean nameOk = !nameField.getText().trim().isEmpty();
            boolean versionOk = versionBox.getValue() != null;
            boolean loaderOk = loaderBox.getValue().equals("Vanilla") || loaderVersionBox.getValue() != null;
            createBtn.setDisable(!(nameOk && versionOk && loaderOk));
        };
        nameField.textProperty().addListener((o, old, nw) -> validate.run());
        versionBox.valueProperty().addListener((o, old, nw) -> validate.run());
        loaderBox.valueProperty().addListener((o, old, nw) -> validate.run());
        loaderVersionBox.valueProperty().addListener((o, old, nw) -> validate.run());

        createBtn.setOnAction(e -> {
            Instance instance = new Instance(
                    nameField.getText().trim(),
                    versionBox.getValue().id,
                    loaderBox.getValue().toLowerCase()
            );
            if (!loaderBox.getValue().equals("Vanilla")) {
                instance.modLoaderVersion = loaderVersionBox.getValue();
            }
            onCreate.accept(instance);
            dialog.close();
        });

        dialog.setScene(new Scene(grid));
        dialog.show();
    }
}
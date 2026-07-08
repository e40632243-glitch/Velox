package gg.velox.launcher.ui;

import gg.velox.launcher.game.Instance;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Screenshot gallery per instance — browse, copy to clipboard (paste straight
 * into Discord), open, delete. Thumbnails decode at reduced size on background
 * threads so even hundreds of 4K screenshots stay smooth on a weak machine.
 */
public class ScreenshotsDialog {

    private static final int THUMB_WIDTH = 220;

    private final Instance instance;
    private final Path shotsDir;
    private final FlowPane grid = new FlowPane(10, 10);
    private final Label status = new Label();

    private ScreenshotsDialog(Instance instance) {
        this.instance = instance;
        this.shotsDir = Paths.get(instance.installPath, "screenshots");
    }

    public static void show(Stage owner, Instance instance) {
        new ScreenshotsDialog(instance).open(owner);
    }

    private void open(Stage owner) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.NONE); // browsing screenshots shouldn't block the app
        dialog.setTitle("Screenshots — " + instance.name);

        Label title = new Label("Screenshots");
        title.getStyleClass().add("form-title");
        status.getStyleClass().add("form-label");

        Button openFolder = new Button("Open Folder");
        openFolder.getStyleClass().add("filter-btn");
        openFolder.setOnAction(e -> {
            try {
                Files.createDirectories(shotsDir);
                new ProcessBuilder("explorer.exe", shotsDir.toString()).start();
            } catch (IOException ignored) {}
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(10, title, spacer, status, openFolder);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(16, 16, 8, 16));

        grid.setPadding(new Insets(8, 16, 16, 16));
        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");

        VBox root = new VBox(header, scroll);
        root.getStyleClass().add("dialog-root");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        refresh();

        Scene scene = new Scene(root, 780, 540);
        scene.getStylesheets().add(Objects.requireNonNull(
                ScreenshotsDialog.class.getResource("/css/velox.css")).toExternalForm());
        dialog.setScene(scene);
        dialog.show();
    }

    private void refresh() {
        grid.getChildren().clear();
        List<Path> shots;
        try (var stream = Files.isDirectory(shotsDir) ? Files.list(shotsDir) : null) {
            shots = stream == null ? List.of()
                    : stream.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".png"))
                            .sorted(Comparator.comparing((Path p) -> {
                                try { return Files.getLastModifiedTime(p); }
                                catch (IOException e) { return java.nio.file.attribute.FileTime.fromMillis(0); }
                            }).reversed())
                            .toList();
        } catch (IOException e) {
            shots = List.of();
        }

        status.setText(shots.isEmpty() ? "" : shots.size() + " screenshots");
        if (shots.isEmpty()) {
            Label empty = new Label("No screenshots yet — press F2 in game to take one.");
            empty.getStyleClass().add("hero-meta");
            grid.getChildren().add(empty);
            return;
        }
        for (Path shot : shots) grid.getChildren().add(buildTile(shot));
        Animations.staggerSlideUp(grid.getChildren());
    }

    private VBox buildTile(Path shot) {
        // backgroundLoading + requested width keeps decode cost tiny (a 4K PNG
        // never materializes at full size just for a thumbnail).
        Image thumb = new Image(shot.toUri().toString(), THUMB_WIDTH, 0, true, true, true);
        ImageView view = new ImageView(thumb);
        view.setFitWidth(THUMB_WIDTH);
        view.setPreserveRatio(true);

        Label name = new Label(shot.getFileName().toString());
        name.getStyleClass().add("inst-ver");
        name.setMaxWidth(THUMB_WIDTH);

        Button copy = new Button("Copy");
        copy.getStyleClass().add("filter-btn");
        copy.setOnAction(e -> {
            // Full-resolution copy, decoded off-thread — the thumbnail would
            // paste blurry into Discord.
            copy.setDisable(true);
            Thread t = new Thread(() -> {
                Image full = new Image(shot.toUri().toString());
                Platform.runLater(() -> {
                    ClipboardContent content = new ClipboardContent();
                    content.putImage(full);
                    content.putFiles(List.of(shot.toFile()));
                    Clipboard.getSystemClipboard().setContent(content);
                    copy.setDisable(false);
                    Toast.show("Screenshot copied — paste it anywhere");
                });
            }, "screenshot-copy");
            t.setDaemon(true);
            t.start();
        });

        Button open = new Button("Open");
        open.getStyleClass().add("filter-btn");
        open.setOnAction(e -> {
            try {
                new ProcessBuilder("explorer.exe", shot.toString()).start();
            } catch (IOException ignored) {}
        });

        Button delete = new Button("✕");
        delete.setStyle("-fx-background-color: transparent; -fx-text-fill: #666; -fx-cursor: hand;");
        delete.setOnAction(e -> {
            try {
                Files.deleteIfExists(shot);
                refresh();
            } catch (IOException ex) {
                Toast.error("Couldn't delete: " + ex.getMessage());
            }
        });

        HBox actions = new HBox(6, copy, open, delete);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox tile = new VBox(6, view, name, actions);
        tile.getStyleClass().add("instance-card");
        tile.setPadding(new Insets(8));
        return tile;
    }
}

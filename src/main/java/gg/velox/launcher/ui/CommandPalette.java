package gg.velox.launcher.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.*;

import java.util.List;
import java.util.function.Supplier;

/**
 * A Ctrl+K command palette — the "premium launcher" flourish. Fuzzy-search
 * every view, every instance and a handful of actions, then run the top hit
 * with Enter. Renders as a dim overlay on the scene root (a {@link StackPane}),
 * so it floats above whatever's on screen.
 */
public final class CommandPalette {

    public record Command(String label, String category, Runnable action) {}

    private CommandPalette() {}

    /** Bind Ctrl+K on a scene; {@code provider} is re-queried each time it opens
     *  so the instance list and actions are always current. */
    public static void install(Scene scene, Supplier<List<Command>> provider) {
        scene.getAccelerators().put(
                new KeyCodeCombination(KeyCode.K, KeyCombination.CONTROL_DOWN),
                () -> open(scene, provider.get()));
    }

    private static void open(Scene scene, List<Command> commands) {
        if (!(scene.getRoot() instanceof StackPane root)) return;
        // Already open? Don't stack a second one.
        if (root.lookup("#command-palette") != null) return;

        TextField search = new TextField();
        search.setPromptText("Search views, instances, actions…");
        search.getStyleClass().add("text-field");
        search.setPrefWidth(520);

        ListView<Command> list = new ListView<>();
        list.getStyleClass().add("console-list");
        list.setPrefHeight(320);
        list.setMaxWidth(520);
        list.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(Command c, boolean empty) {
                super.updateItem(c, empty);
                if (empty || c == null) { setText(null); setGraphic(null); return; }
                Label label = new Label(c.label());
                label.getStyleClass().add("inst-name");
                Label cat = new Label(c.category());
                cat.getStyleClass().add("inst-ver");
                Region sp = new Region();
                HBox.setHgrow(sp, Priority.ALWAYS);
                HBox row = new HBox(10, label, sp, cat);
                row.setAlignment(Pos.CENTER_LEFT);
                setGraphic(row);
            }
        });

        Runnable refilter = () -> {
            String q = search.getText() == null ? "" : search.getText().trim().toLowerCase();
            List<Command> hits = commands.stream()
                    .filter(c -> q.isEmpty()
                            || c.label().toLowerCase().contains(q)
                            || c.category().toLowerCase().contains(q))
                    .limit(200)
                    .toList();
            list.getItems().setAll(hits);
            if (!hits.isEmpty()) list.getSelectionModel().select(0);
        };
        refilter.run();
        search.textProperty().addListener((o, ov, nv) -> refilter.run());

        VBox panel = new VBox(10, search, list);
        panel.setId("command-palette");
        panel.getStyleClass().add("dialog-root");
        panel.setPadding(new Insets(16));
        panel.setMaxSize(560, 400);
        panel.setStyle("-fx-background-radius: 14px; -fx-border-radius: 14px;");

        StackPane overlay = new StackPane(panel);
        overlay.setId("command-palette-overlay");
        overlay.setStyle("-fx-background-color: rgba(0,0,0,0.55);");
        StackPane.setAlignment(panel, Pos.TOP_CENTER);
        StackPane.setMargin(panel, new Insets(90, 0, 0, 0));

        Runnable close = () -> root.getChildren().remove(overlay);
        Runnable runSelected = () -> {
            Command c = list.getSelectionModel().getSelectedItem();
            close.run();
            if (c != null) Platform.runLater(c.action());
        };

        // Clicking the dim area (but not the panel) closes.
        overlay.setOnMouseClicked(e -> { if (e.getTarget() == overlay) close.run(); });

        search.setOnKeyPressed(e -> {
            switch (e.getCode()) {
                case ESCAPE -> { close.run(); e.consume(); }
                case ENTER  -> { runSelected.run(); e.consume(); }
                case DOWN -> {
                    int i = list.getSelectionModel().getSelectedIndex();
                    if (i < list.getItems().size() - 1) list.getSelectionModel().select(i + 1);
                    e.consume();
                }
                case UP -> {
                    int i = list.getSelectionModel().getSelectedIndex();
                    if (i > 0) list.getSelectionModel().select(i - 1);
                    e.consume();
                }
                default -> {}
            }
        });
        list.setOnMouseClicked(e -> { if (e.getClickCount() == 2) runSelected.run(); });

        root.getChildren().add(overlay);
        search.requestFocus();
    }
}

package gg.velox.launcher.ui.views;

import gg.velox.launcher.ui.Animations;
import gg.velox.launcher.ui.Toast;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Game/launcher log console. A virtualized {@link ListView} instead of one giant
 * TextArea: cheap with thousands of lines, and each line can be color-coded
 * (errors red, warnings yellow, launcher messages green).
 */
public class ConsoleView extends VBox {

    private static final int MAX_LINES = 5000;
    private static final int TRIM_CHUNK = 1000;

    private final ListView<String> logList = new ListView<>();
    private final CheckBox autoScroll = new CheckBox("Auto-scroll");

    public ConsoleView() {
        setSpacing(8);
        setPadding(new Insets(16));

        logList.getStyleClass().add("console-list");
        logList.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        VBox.setVgrow(logList, Priority.ALWAYS);
        logList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(String line, boolean empty) {
                super.updateItem(line, empty);
                if (empty || line == null) {
                    setText(null);
                    setStyle("");
                    return;
                }
                setText(line);
                setStyle("-fx-text-fill: " + colorFor(line) + ";"
                        + "-fx-font-family: 'Consolas', 'Courier New', monospace;"
                        + "-fx-font-size: 12px;");
            }
        });

        Label titleLabel = new Label(">_ Console");
        titleLabel.getStyleClass().add("section-label");

        autoScroll.setSelected(true);
        autoScroll.getStyleClass().add("console-toggle");

        Button copyBtn = toolbarButton("Copy");
        copyBtn.setOnAction(e -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(String.join("\n", logList.getItems()));
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
            Toast.show("Log copied to clipboard");
        });

        Button shareBtn = toolbarButton("Share");
        shareBtn.setOnAction(e -> shareLog(shareBtn));

        Button clearBtn = toolbarButton("Clear");
        clearBtn.setOnAction(e -> logList.getItems().clear());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox toolbar = new HBox(10, titleLabel, spacer, autoScroll, shareBtn, copyBtn, clearBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(0, 0, 6, 0));

        getChildren().addAll(toolbar, logList);
        Animations.fadeIn(this);
    }

    /**
     * Upload the log to mclo.gs (the community log-paste service) and copy the
     * share URL — turns "my game crashed, help" into a pasteable link.
     */
    private void shareLog(Button shareBtn) {
        String log = String.join("\n", logList.getItems());
        if (log.isBlank()) {
            Toast.show("Nothing to share yet.");
            return;
        }
        shareBtn.setDisable(true);
        Thread shareThread = new Thread(() -> {
            try {
                String body = "content=" + java.net.URLEncoder.encode(
                        log, java.nio.charset.StandardCharsets.UTF_8);
                String response = gg.velox.launcher.util.Http.postForm(
                        "https://api.mclo.gs/1/log", body);
                var json = com.google.gson.JsonParser.parseString(response).getAsJsonObject();
                if (json.has("success") && json.get("success").getAsBoolean()) {
                    String url = json.get("url").getAsString();
                    Platform.runLater(() -> {
                        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
                        content.putString(url);
                        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
                        Toast.show("Log shared — " + url + " copied to clipboard");
                        shareBtn.setDisable(false);
                    });
                } else {
                    throw new RuntimeException(json.has("error")
                            ? json.get("error").getAsString() : "unknown error");
                }
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    Toast.error("Share failed: " + ex.getMessage());
                    shareBtn.setDisable(false);
                });
            }
        }, "log-share");
        shareThread.setDaemon(true);
        shareThread.start();
    }

    private static String colorFor(String line) {
        String u = line.toUpperCase();
        if (u.contains("ERROR") || u.contains("FATAL") || u.contains("EXCEPTION"))
            return "#ef4444";
        if (u.contains("WARN"))
            return "#eab308";
        if (line.startsWith("[Volex]") || line.startsWith("[Modrinth]"))
            return "#00cc66";
        return "#8f8f8f";
    }

    private static Button toolbarButton(String text) {
        Button btn = new Button(text);
        String base = "-fx-background-color: #141414; -fx-text-fill: #555; " +
                "-fx-font-size: 11px; -fx-padding: 4 10 4 10; " +
                "-fx-background-radius: 4; -fx-cursor: hand;";
        String hover = "-fx-background-color: #1e1e1e; -fx-text-fill: #aaa; " +
                "-fx-font-size: 11px; -fx-padding: 4 10 4 10; " +
                "-fx-background-radius: 4; -fx-cursor: hand;";
        btn.setStyle(base);
        btn.setOnMouseEntered(e -> btn.setStyle(hover));
        btn.setOnMouseExited(e -> btn.setStyle(base));
        Animations.addButtonPress(btn);
        return btn;
    }

    public void appendLog(String line) {
        if (line == null) return;
        Platform.runLater(() -> {
            var items = logList.getItems();
            items.add(line);
            if (items.size() > MAX_LINES)
                items.remove(0, TRIM_CHUNK);
            if (autoScroll.isSelected())
                logList.scrollTo(items.size() - 1);
        });
    }

    public void clear() {
        Platform.runLater(() -> logList.getItems().clear());
    }
}

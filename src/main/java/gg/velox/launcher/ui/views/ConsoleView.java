package gg.velox.launcher.ui.views;

import gg.velox.launcher.ui.Animations;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.control.Label;

public class ConsoleView extends VBox {

    private final TextArea logArea = new TextArea();
    private int lineCount = 0;

    public ConsoleView() {
        setSpacing(8);
        setPadding(new Insets(16));

        logArea.setEditable(false);
        logArea.setWrapText(false);
        logArea.getStyleClass().add("console-log");
        VBox.setVgrow(logArea, Priority.ALWAYS);

        Label titleLabel = new Label(">_ Console");
        titleLabel.getStyleClass().add("section-label");

        Button clearBtn = new Button("Clear");
        clearBtn.setStyle("-fx-background-color: #141414; -fx-text-fill: #555; " +
                "-fx-font-size: 11px; -fx-padding: 4 10 4 10; " +
                "-fx-background-radius: 4; -fx-cursor: hand;");
        clearBtn.setOnMouseEntered(e -> clearBtn.setStyle(
                "-fx-background-color: #1e1e1e; -fx-text-fill: #aaa; " +
                        "-fx-font-size: 11px; -fx-padding: 4 10 4 10; " +
                        "-fx-background-radius: 4; -fx-cursor: hand;"));
        clearBtn.setOnMouseExited(e -> clearBtn.setStyle(
                "-fx-background-color: #141414; -fx-text-fill: #555; " +
                        "-fx-font-size: 11px; -fx-padding: 4 10 4 10; " +
                        "-fx-background-radius: 4; -fx-cursor: hand;"));
        Animations.addButtonPress(clearBtn);
        clearBtn.setOnAction(e -> {
            logArea.clear();
            lineCount = 0;
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox toolbar = new HBox(10, titleLabel, spacer, clearBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(0, 0, 6, 0));

        getChildren().addAll(toolbar, logArea);
        Animations.fadeIn(this);
    }

    public void appendLog(String line) {
        if (line == null) return;
        Platform.runLater(() -> {
            logArea.appendText(line + "\n");
            logArea.setScrollTop(Double.MAX_VALUE);
            lineCount++;
        });
    }

    public void clear() {
        Platform.runLater(() -> {
            logArea.clear();
            lineCount = 0;
        });
    }
}
package gg.velox.launcher.ui.views;

import gg.velox.launcher.auth.MinecraftProfile;
import gg.velox.launcher.game.GameLauncher;
import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.InstanceManager;
import gg.velox.launcher.ui.AddInstanceDialog;
import gg.velox.launcher.ui.Animations;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.util.Duration;

public class InstancesView extends VBox {

    private final InstanceManager instanceManager = new InstanceManager();
    private final FlowPane cardContainer = new FlowPane();
    private Stage ownerStage;
    private MinecraftProfile profile;
    private ConsoleView consoleView;

    public InstancesView() {
        setSpacing(20);
        setPadding(new Insets(24));

        HBox header = new HBox();
        header.setAlignment(Pos.CENTER_LEFT);

        Label title = new Label("Instances");
        title.getStyleClass().add("hero-name");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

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

        header.getChildren().addAll(title, spacer, addBtn);
        cardContainer.setHgap(12);
        cardContainer.setVgap(12);

        getChildren().addAll(header, cardContainer);
        refreshCards();
    }

    public void setOwnerStage(Stage stage) { this.ownerStage = stage; }
    public void setProfile(MinecraftProfile profile) { this.profile = profile; }
    public void setConsoleView(ConsoleView consoleView) { this.consoleView = consoleView; }

    public void refreshCards() {
        instanceManager.reload();
        cardContainer.getChildren().clear();

        if (instanceManager.getInstances().isEmpty()) {
            Label placeholder = new Label("No instances yet — click \"+ Add Instance\" or install a modpack from Modrinth.");
            placeholder.getStyleClass().add("hero-meta");
            Animations.fadeIn(placeholder);
            cardContainer.getChildren().add(placeholder);
            return;
        }

        for (Instance instance : instanceManager.getInstances()) {
            cardContainer.getChildren().add(buildCard(instance));
        }

        Animations.staggerSlideUp(cardContainer.getChildren());
    }

    private VBox buildCard(Instance instance) {
        VBox card = new VBox(8);
        card.getStyleClass().add("instance-card");
        card.setPadding(new Insets(14));
        card.setPrefWidth(220);

        Label name = new Label(instance.name);
        name.getStyleClass().add("inst-name");
        name.setWrapText(true);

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

        Label ram = new Label(instance.allocatedRamMb + " MB RAM");
        ram.getStyleClass().add("inst-ver");

        Button playBtn = new Button("▶ Play");
        playBtn.getStyleClass().add("launch-btn");
        playBtn.setMaxWidth(Double.MAX_VALUE);
        Animations.addButtonPress(playBtn);
        playBtn.setOnAction(e -> launchInstance(instance, playBtn));

        Button deleteBtn = new Button("✕");
        deleteBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #444; -fx-font-size: 11px; -fx-cursor: hand;");
        deleteBtn.setOnMouseEntered(e -> deleteBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #dc2626; -fx-font-size: 11px; -fx-cursor: hand;"));
        deleteBtn.setOnMouseExited(e -> deleteBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #444; -fx-font-size: 11px; -fx-cursor: hand;"));
        deleteBtn.setOnAction(e -> {
            Animations.shake(card);
            PauseTransition pause = new PauseTransition(Duration.millis(250));
            pause.setOnFinished(ev -> {
                instanceManager.removeInstance(instance.id);
                refreshCards();
            });
            pause.play();
        });

        HBox footer = new HBox(deleteBtn);
        footer.setAlignment(Pos.CENTER_RIGHT);

        card.getChildren().addAll(name, version, ram, playBtn, footer);
        Animations.addCardHover(card);
        return card;
    }

    private void launchInstance(Instance instance, Button playBtn) {
        playBtn.setDisable(true);
        playBtn.setText("Launching...");

        String accessToken = profile != null ? profile.minecraftAccessToken : "dev-fake-token";
        String username    = profile != null ? profile.username : "DevTester";
        String uuid        = profile != null ? profile.uuid : "00000000-0000-0000-0000-000000000000";

        if (consoleView != null) consoleView.clear();

        new Thread(() -> {
            try {
                GameLauncher launcher = new GameLauncher();
                launcher.launch(instance, accessToken, username, uuid,
                        progress -> Platform.runLater(() -> {
                            playBtn.setText(truncate(progress, 18));
                            if (consoleView != null) consoleView.appendLog("[Volex] " + progress);
                        }),
                        log -> {
                            if (consoleView != null) consoleView.appendLog(log);
                        }
                );
                Platform.runLater(() -> {
                    playBtn.setText("▶ Play");
                    playBtn.setDisable(false);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    playBtn.setText("▶ Play");
                    playBtn.setDisable(false);
                    if (consoleView != null)
                        consoleView.appendLog("[ERROR] " + ex.getMessage());
                    ex.printStackTrace();
                });
            }
        }, "mc-launch").start();
    }

    private String capitalize(String s) {
        if (s == null || s.isBlank()) return s;
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }

    private String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
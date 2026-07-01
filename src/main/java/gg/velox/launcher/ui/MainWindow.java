package gg.velox.launcher.ui;

import gg.velox.launcher.auth.MicrosoftAuth;
import gg.velox.launcher.auth.MinecraftProfile;
import gg.velox.launcher.auth.TokenCache;
import gg.velox.launcher.ui.views.*;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.stage.Stage;

import java.util.Objects;

public class MainWindow extends BorderPane {

    private final NewsView newsView = new NewsView();
    private StackPane contentArea;
    private Label pageTitle;
    private StackPane activeNavItem;
    private VBox mainVBox;
    private Stage ownerStage;

    private final MicrosoftAuth microsoftAuth = new MicrosoftAuth();

    private final HomeView homeView = new HomeView();
    private final InstancesView instancesView = new InstancesView();
    private final ModrinthView modrinthView = new ModrinthView();
    private final ConsoleView consoleView = new ConsoleView();
    private final SettingsView settingsView = new SettingsView();
    private final ServersView serversView = new ServersView();
    private final ProfileView profileView = new ProfileView();

    public MainWindow() {
        setLeft(buildSidebar());
        setCenter(buildMain());
        instancesView.setConsoleView(consoleView);
        modrinthView.setConsoleView(consoleView);
        modrinthView.setOnInstanceInstalled(() -> {
            instancesView.refreshCards();
            homeView.refresh();
        });
        homeView.setOnGoToInstances(() -> showView("Instances", findNavItem("Instances")));
        homeView.setOnGoToProfile(() -> showView("Profile", findNavItem("Profile")));
        profileView.setOnLogin(this::handleLogin);
        profileView.setOnLogout(() -> setProfile(null));
        showView("Home", findNavItem("Home"));
    }

    public void setOwnerStage(Stage stage) {
        this.ownerStage = stage;
        instancesView.setOwnerStage(stage);
        if (mainVBox != null)
            mainVBox.getChildren().set(0, buildTitleBar(stage));
    }

    public void setProfile(MinecraftProfile profile) {
        instancesView.setProfile(profile);
        settingsView.setProfile(profile);
        profileView.setProfile(profile);
        homeView.setProfile(profile);
    }

    private void handleLogin() {
        microsoftAuth.login().whenComplete((profile, err) -> Platform.runLater(() -> {
            if (err != null) {
                profileView.refresh();
                System.err.println("[MainWindow] Login failed: " + err.getMessage());
                return;
            }
            setProfile(profile);
        }));
    }

    private VBox buildSidebar() {
        VBox sidebar = new VBox();
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(64);
        sidebar.setPadding(new Insets(12, 0, 16, 0));

        Node logo = buildLogo();

        VBox navTop = new VBox(4);
        navTop.setPadding(new Insets(12, 0, 0, 0));
        navTop.getChildren().addAll(
                navItem("⌂", "Home"),
                navItem("⊞", "Instances"),
                navItem("⬡", "Modrinth"),
                navItem("⚑", "Servers"),
                navItem(">_", "Console"),
                navItem("📰", "News")
        );

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        VBox navBottom = new VBox(4);
        navBottom.getChildren().addAll(
                navItem("◉", "Profile"),
                navItem("⚙", "Settings")
        );

        sidebar.getChildren().addAll(logo, navTop, spacer, navBottom);
        return sidebar;
    }

    private Node buildLogo() {
        try {
            Image img = new Image(Objects.requireNonNull(
                    getClass().getResourceAsStream("/gg/velox/launcher/logo.png")));
            ImageView iv = new ImageView(img);
            iv.setFitWidth(36);
            iv.setFitHeight(36);
            iv.setPreserveRatio(true);
            iv.setSmooth(true);

            StackPane wrapper = new StackPane(iv);
            wrapper.setPadding(new Insets(4, 0, 4, 14));
            wrapper.setAlignment(Pos.CENTER_LEFT);
            wrapper.setMinHeight(44);
            return wrapper;
        } catch (Exception e) {
            Label fallback = new Label("V");
            fallback.getStyleClass().add("logo");
            return fallback;
        }
    }

    private StackPane navItem(String icon, String label) {
        Label lbl = new Label(icon);
        lbl.getStyleClass().add("nav-icon");

        StackPane item = new StackPane(lbl);
        item.getStyleClass().add("nav-item");
        item.setId("nav-" + label);
        item.setOnMouseClicked(e -> {
            Animations.navPulse(item);
            showView(label, item);
        });
        Tooltip.install(item, new Tooltip(label));
        return item;
    }

    private StackPane findNavItem(String label) {
        return (StackPane) lookup("#nav-" + label);
    }

    private HBox buildTitleBar(Stage stage) {
        HBox bar = new HBox();
        bar.getStyleClass().add("title-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(0, 0, 0, 16));
        bar.setPrefHeight(32);
        bar.setMinHeight(32);
        bar.setMaxHeight(32);

        Label title = new Label("VOLEX");
        title.getStyleClass().add("title-bar-label");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button minimizeBtn = new Button("−");
        Button maximizeBtn = new Button("□");
        Button closeBtn    = new Button("✕");

        minimizeBtn.getStyleClass().add("title-bar-btn");
        maximizeBtn.getStyleClass().add("title-bar-btn");
        closeBtn.getStyleClass().addAll("title-bar-btn", "title-bar-close");

        minimizeBtn.setOnAction(e -> stage.setIconified(true));
        maximizeBtn.setOnAction(e -> stage.setMaximized(!stage.isMaximized()));
        closeBtn.setOnAction(e -> stage.close());

        final double[] dragDelta = new double[2];
        bar.setOnMousePressed(e -> {
            dragDelta[0] = stage.getX() - e.getScreenX();
            dragDelta[1] = stage.getY() - e.getScreenY();
        });
        bar.setOnMouseDragged(e -> {
            if (!stage.isMaximized()) {
                stage.setX(e.getScreenX() + dragDelta[0]);
                stage.setY(e.getScreenY() + dragDelta[1]);
            }
        });
        bar.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2)
                stage.setMaximized(!stage.isMaximized());
        });

        bar.getChildren().addAll(title, spacer, minimizeBtn, maximizeBtn, closeBtn);
        return bar;
    }

    private HBox buildPlaceholderTitleBar() {
        HBox bar = new HBox();
        bar.getStyleClass().add("title-bar");
        bar.setPrefHeight(32);
        bar.setMinHeight(32);
        bar.setMaxHeight(32);
        bar.setPadding(new Insets(0, 0, 0, 16));
        bar.setAlignment(Pos.CENTER_LEFT);

        Label title = new Label("VOLEX");
        title.getStyleClass().add("title-bar-label");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button minimizeBtn = new Button("−");
        Button maximizeBtn = new Button("□");
        Button closeBtn    = new Button("✕");

        minimizeBtn.getStyleClass().add("title-bar-btn");
        maximizeBtn.getStyleClass().add("title-bar-btn");
        closeBtn.getStyleClass().addAll("title-bar-btn", "title-bar-close");

        minimizeBtn.setOnAction(e -> { if (ownerStage != null) ownerStage.setIconified(true); });
        maximizeBtn.setOnAction(e -> { if (ownerStage != null) ownerStage.setMaximized(!ownerStage.isMaximized()); });
        closeBtn.setOnAction(e -> { if (ownerStage != null) ownerStage.close(); });

        bar.getChildren().addAll(title, spacer, minimizeBtn, maximizeBtn, closeBtn);
        return bar;
    }

    private VBox buildMain() {
        mainVBox = new VBox();
        mainVBox.getStyleClass().add("main");

        mainVBox.getChildren().add(buildPlaceholderTitleBar());

        HBox topbar = new HBox();
        topbar.getStyleClass().add("topbar");
        topbar.setAlignment(Pos.CENTER_LEFT);
        topbar.setPadding(new Insets(0, 24, 0, 24));

        pageTitle = new Label("Home");
        pageTitle.getStyleClass().add("page-title");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        topbar.getChildren().addAll(pageTitle, spacer);

        contentArea = new StackPane();
        contentArea.getStyleClass().add("content-area");
        VBox.setVgrow(contentArea, Priority.ALWAYS);

        mainVBox.getChildren().addAll(topbar, contentArea);
        return mainVBox;
    }

    private void showView(String name, StackPane navItemClicked) {
        pageTitle.setText(name);

        if (activeNavItem != null)
            activeNavItem.getStyleClass().remove("nav-active");
        if (navItemClicked != null) {
            navItemClicked.getStyleClass().add("nav-active");
            activeNavItem = navItemClicked;
        }

        if (name.equals("Home")) homeView.refresh();
        if (name.equals("Profile")) profileView.refresh();

        Node view;
        switch (name) {
            case "Console" -> view = consoleView;
            case "Settings" -> {
                ScrollPane scroll = new ScrollPane(settingsView);
                scroll.setFitToWidth(true);
                scroll.getStyleClass().add("content-scroll");
                view = scroll;
            }
            case "Instances" -> {
                ScrollPane scroll = new ScrollPane(instancesView);
                scroll.setFitToWidth(true);
                scroll.getStyleClass().add("content-scroll");
                view = scroll;
            }
            case "Modrinth" -> {
                ScrollPane scroll = new ScrollPane(modrinthView);
                scroll.setFitToWidth(true);
                scroll.getStyleClass().add("content-scroll");
                view = scroll;
            }
            case "Servers" -> {
                ScrollPane scroll = new ScrollPane(serversView);
                scroll.setFitToWidth(true);
                scroll.getStyleClass().add("content-scroll");
                view = scroll;
            }
            case "News" -> {
                ScrollPane scroll = new ScrollPane(newsView);
                scroll.setFitToWidth(true);
                scroll.getStyleClass().add("content-scroll");
                view = scroll;
            }
            case "Profile" -> {
                ScrollPane scroll = new ScrollPane(profileView);
                scroll.setFitToWidth(true);
                scroll.getStyleClass().add("content-scroll");
                view = scroll;
            }
            default -> {
                ScrollPane scroll = new ScrollPane(homeView);
                scroll.setFitToWidth(true);
                scroll.getStyleClass().add("content-scroll");
                view = scroll;
            }
        }

        Animations.switchView(contentArea, view);
    }
}
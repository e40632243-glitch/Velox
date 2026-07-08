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
    private MinecraftProfile currentProfile;

    private final HomeView homeView = new HomeView();
    private final InstancesView instancesView = new InstancesView();
    private final ModrinthView modrinthView = new ModrinthView();
    private final ConsoleView consoleView = new ConsoleView();
    private final SettingsView settingsView = new SettingsView();
    private final ServersView serversView = new ServersView();
    private final ProfileView profileView = new ProfileView();
    private final FriendsView friendsView = new FriendsView();

    public MainWindow() {
        setLeft(buildSidebar());
        setCenter(buildMain());
        instancesView.setConsoleView(consoleView);
        modrinthView.setConsoleView(consoleView);
        serversView.setConsoleView(consoleView);
        modrinthView.setOnInstanceInstalled(() -> {
            instancesView.refreshCards();
            homeView.refresh();
        });
        homeView.setOnGoToInstances(() -> showView("Instances", findNavItem("Instances")));
        homeView.setOnGoToProfile(() -> showView("Profile", findNavItem("Profile")));
        homeView.setOnLaunchInstance(instance -> {
            showView("Instances", findNavItem("Instances"));
            instancesView.launchById(instance.id);
        });
        homeView.setOnInstantPlay(this::instantPlay);
        profileView.setOnLogin(this::handleLogin);
        profileView.setOnLogout(() -> setProfile(null));
        profileView.setOnAccountSwitch(this::switchAccount);
        showView("Home", findNavItem("Home"));

        // Bind Ctrl+K once we're attached to a scene; show the welcome on first run.
        sceneProperty().addListener((o, old, scene) -> {
            if (scene != null) {
                CommandPalette.install(scene, this::buildCommands);
                if (!OnboardingWizard.alreadyDone())
                    Platform.runLater(() -> OnboardingWizard.show(ownerStage, this::instantPlay));
            }
        });

        // Live "playing" dot on the Instances tab whenever a game is running.
        gg.velox.launcher.game.RunningGames.addListener(
                () -> Platform.runLater(this::updateRunningBadge));
        // Broadcast play/idle presence to friends.
        gg.velox.launcher.game.RunningGames.addListener(this::updatePresence);
    }

    private void updateRunningBadge() {
        StackPane item = findNavItem("Instances");
        if (item == null) return;
        item.getChildren().removeIf(n -> "running-badge".equals(n.getId()));
        if (gg.velox.launcher.game.RunningGames.count() > 0) {
            Label dot = new Label("●");
            dot.setId("running-badge");
            dot.setStyle("-fx-text-fill: #22c55e; -fx-font-size: 9px;");
            StackPane.setAlignment(dot, Pos.TOP_RIGHT);
            dot.setTranslateX(-4);
            dot.setTranslateY(4);
            item.getChildren().add(dot);
            Tooltip.install(item, new Tooltip(
                    gg.velox.launcher.game.RunningGames.count() + " running"));
        }
    }

    /** The command palette's action list — rebuilt each time it opens. */
    private java.util.List<CommandPalette.Command> buildCommands() {
        java.util.List<CommandPalette.Command> cmds = new java.util.ArrayList<>();

        for (String label : java.util.List.of("Home", "Instances", "Modrinth",
                "Servers", "Friends", "Console", "News", "Profile", "Settings")) {
            cmds.add(new CommandPalette.Command("Go to " + label, "View",
                    () -> showView(label, findNavItem(label))));
        }

        cmds.add(new CommandPalette.Command("Add Instance", "Action", () -> {
            if (ownerStage != null)
                AddInstanceDialog.show(ownerStage, instance -> {
                    gg.velox.launcher.game.InstanceManager.shared().addInstance(instance);
                    instancesView.refreshCards();
                });
        }));
        cmds.add(new CommandPalette.Command("⚡ Instant Play", "Action", this::instantPlay));
        cmds.add(new CommandPalette.Command("🎨 Theme Studio", "Action", () -> {
            if (getScene() != null)
                ThemeStudio.show(ownerStage, getScene().getRoot(), null);
        }));
        cmds.add(new CommandPalette.Command("📊 Your Stats & Achievements", "Action",
                () -> StatsDialog.show(ownerStage)));

        for (var inst : gg.velox.launcher.game.InstanceManager.shared().getInstances()) {
            String id = inst.id;
            cmds.add(new CommandPalette.Command("Launch " + inst.name,
                    "Instance · " + inst.mcVersion, () -> {
                showView("Instances", findNavItem("Instances"));
                instancesView.launchById(id);
            }));
        }
        return cmds;
    }

    public void setOwnerStage(Stage stage) {
        this.ownerStage = stage;
        instancesView.setOwnerStage(stage);
        // The title bar reads the ownerStage field lazily, so no rebuild is needed.
    }

    public void setProfile(MinecraftProfile profile) {
        this.currentProfile = profile;
        instancesView.setProfile(profile);
        settingsView.setProfile(profile);
        profileView.setProfile(profile);
        homeView.setProfile(profile);
        serversView.setProfile(profile);

        // Sign in to the friends relay (if a server is configured).
        if (profile != null && profile.uuid != null) {
            gg.velox.launcher.social.FriendsClient.shared()
                    .setIdentity(profile.uuid, profile.username, profile.minecraftAccessToken);
        }
        friendsView.refresh();
    }

    /** Reflect running state to friends: "playing <instance>" or idle. */
    private void updatePresence() {
        var running = gg.velox.launcher.game.RunningGames.names().values();
        if (running.isEmpty())
            gg.velox.launcher.social.FriendsClient.shared().setPresence("idle", "");
        else
            gg.velox.launcher.social.FriendsClient.shared()
                    .setPresence("playing", running.iterator().next());
    }

    /**
     * First-run magic: build a "Volex Optimized" instance (latest release +
     * Fabric + the FPS mod suite) and launch it — zero decisions required.
     */
    private void instantPlay() {
        gg.velox.launcher.ui.Toast.show("⚡ Building your optimized instance…");
        Thread instantPlayThread = new Thread(() -> {
            try {
                String version = new gg.velox.launcher.game.VersionManifest()
                        .fetchReleaseVersions().get(0).id;
                gg.velox.launcher.game.Instance instance =
                        new gg.velox.launcher.game.Instance("Volex Optimized", version, "fabric");
                var loaders = new gg.velox.launcher.game.ModLoaderApi().fetchFabricLoaderVersions();
                if (loaders.isEmpty()) throw new IllegalStateException("Fabric meta unreachable");
                instance.modLoaderVersion = loaders.get(0);
                gg.velox.launcher.game.InstanceManager.shared().addInstance(instance);

                var result = gg.velox.launcher.game.FpsOptimizer.install(instance,
                        p -> consoleView.appendLog("[Volex] " + p));

                Platform.runLater(() -> {
                    instancesView.refreshCards();
                    homeView.refresh();
                    showView("Instances", findNavItem("Instances"));
                    gg.velox.launcher.ui.Toast.show("⚡ Ready (" + result.summary() + ") — launching!");
                    instancesView.launchById(instance.id);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    homeView.refresh(); // re-enable the hero button
                    gg.velox.launcher.ui.Toast.error("Instant Play failed: " + ex.getMessage());
                });
            }
        }, "instant-play");
        instantPlayThread.setDaemon(true);
        instantPlayThread.start();
    }

    private void switchAccount(MinecraftProfile account) {
        setProfile(account); // show the switch immediately
        gg.velox.launcher.ui.Toast.show("Switched to " + account.username);
        // The stored access token may be hours old — refresh it in the background.
        if (account.refreshToken != null && !account.refreshToken.isBlank()) {
            Thread refreshThread = new Thread(() -> {
                try {
                    MinecraftProfile refreshed = microsoftAuth.refresh(account.refreshToken);
                    Platform.runLater(() -> {
                        if (refreshed == null) {
                            gg.velox.launcher.ui.Toast.error(
                                    account.username + "'s session expired — sign in again from Profile.");
                        } else if (currentProfile != null && refreshed.uuid.equals(currentProfile.uuid)) {
                            // Only apply if the user hasn't switched again meanwhile.
                            setProfile(refreshed);
                        }
                    });
                } catch (Exception transientFailure) {
                    // Offline etc. — the stored token stays; launching may still work.
                    System.err.println("[MainWindow] Switch refresh unavailable: "
                            + transientFailure.getMessage());
                }
            }, "account-switch-refresh");
            refreshThread.setDaemon(true);
            refreshThread.start();
        }
    }

    private void handleLogin() {
        microsoftAuth.login().whenComplete((profile, err) -> Platform.runLater(() -> {
            if (err != null) {
                profileView.refresh();
                Throwable cause = err.getCause() != null ? err.getCause() : err;
                gg.velox.launcher.ui.Toast.error("Sign-in failed: " + cause.getMessage());
                return;
            }
            setProfile(profile);
        }));
    }

    private static final java.util.prefs.Preferences prefs =
            java.util.prefs.Preferences.userRoot().node("gg.velox.launcher");

    // Default top-nav order; the user can drag to rearrange and it's remembered.
    private static final java.util.List<String> DEFAULT_NAV =
            java.util.List.of("Home", "Instances", "Modrinth", "Servers", "Friends", "Console", "News");

    private VBox buildSidebar() {
        VBox sidebar = new VBox();
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(64);
        sidebar.setPadding(new Insets(12, 0, 16, 0));

        Node logo = buildLogo();

        java.util.Map<String, String> icons = java.util.Map.of(
                "Home", "⌂", "Instances", "⊞", "Modrinth", "⬡",
                "Servers", "⚑", "Friends", "👥", "Console", ">_", "News", "📰");

        VBox navTop = new VBox(4);
        navTop.setPadding(new Insets(12, 0, 0, 0));
        for (String label : savedNavOrder())
            navTop.getChildren().add(navItem(icons.get(label), label));

        // Drag any tab to reorder; persist the new order immediately.
        DragReorder.enable(navTop, (from, to) -> saveNavOrder(navTop));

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

    /** Saved order, filtered to known tabs, with any missing tabs appended. */
    private java.util.List<String> savedNavOrder() {
        String saved = prefs.get("nav_order", "");
        java.util.List<String> order = new java.util.ArrayList<>();
        for (String s : saved.split(","))
            if (DEFAULT_NAV.contains(s) && !order.contains(s)) order.add(s);
        for (String d : DEFAULT_NAV) if (!order.contains(d)) order.add(d);
        return order;
    }

    private void saveNavOrder(VBox navTop) {
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (Node n : navTop.getChildren())
            if (n.getId() != null && n.getId().startsWith("nav-"))
                labels.add(n.getId().substring("nav-".length()));
        prefs.put("nav_order", String.join(",", labels));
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

    private HBox buildTitleBar() {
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

        minimizeBtn.setOnAction(e -> { if (ownerStage != null) ownerStage.setIconified(true); });
        maximizeBtn.setOnAction(e -> toggleMaximize());
        closeBtn.setOnAction(e -> { if (ownerStage != null) ownerStage.close(); });

        final double[] dragDelta = new double[2];
        bar.setOnMousePressed(e -> {
            if (ownerStage == null) return;
            dragDelta[0] = ownerStage.getX() - e.getScreenX();
            dragDelta[1] = ownerStage.getY() - e.getScreenY();
        });
        bar.setOnMouseDragged(e -> {
            if (ownerStage != null && !isPseudoMaximized()) {
                ownerStage.setX(e.getScreenX() + dragDelta[0]);
                ownerStage.setY(e.getScreenY() + dragDelta[1]);
            }
        });
        bar.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) toggleMaximize();
        });

        bar.getChildren().addAll(title, spacer, minimizeBtn, maximizeBtn, closeBtn);
        return bar;
    }

    // Undecorated stages ignore the taskbar when setMaximized(true) — they cover
    // the whole screen. Instead we snap to the *visible* screen bounds and restore
    // the previous geometry on toggle.
    private double[] restoreBounds;

    /** Key other components (WindowResizer) read to know we're pseudo-maximized. */
    public static final String MAXIMIZED_PROP = "volex.maximized";

    private boolean isPseudoMaximized() {
        return restoreBounds != null;
    }

    private void toggleMaximize() {
        if (ownerStage == null) return;
        if (isPseudoMaximized()) {
            ownerStage.setX(restoreBounds[0]);
            ownerStage.setY(restoreBounds[1]);
            ownerStage.setWidth(restoreBounds[2]);
            ownerStage.setHeight(restoreBounds[3]);
            restoreBounds = null;
            ownerStage.getProperties().put(MAXIMIZED_PROP, false);
        } else {
            restoreBounds = new double[]{
                    ownerStage.getX(), ownerStage.getY(),
                    ownerStage.getWidth(), ownerStage.getHeight()};
            javafx.geometry.Rectangle2D b = javafx.stage.Screen.getScreensForRectangle(
                            ownerStage.getX(), ownerStage.getY(), 1, 1).stream()
                    .findFirst().orElse(javafx.stage.Screen.getPrimary())
                    .getVisualBounds();
            ownerStage.setX(b.getMinX());
            ownerStage.setY(b.getMinY());
            ownerStage.setWidth(b.getWidth());
            ownerStage.setHeight(b.getHeight());
            ownerStage.getProperties().put(MAXIMIZED_PROP, true);
        }
    }

    private VBox buildMain() {
        mainVBox = new VBox();
        mainVBox.getStyleClass().add("main");

        mainVBox.getChildren().add(buildTitleBar());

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

        if (name.equals("Modrinth")) gg.velox.launcher.util.DiscordRPC.setBrowsingModrinth();
        else gg.velox.launcher.util.DiscordRPC.setIdle();

        if (activeNavItem != null)
            activeNavItem.getStyleClass().remove("nav-active");
        if (navItemClicked != null) {
            navItemClicked.getStyleClass().add("nav-active");
            activeNavItem = navItemClicked;
        }

        if (name.equals("Home")) homeView.refresh();
        if (name.equals("Profile")) profileView.refresh();
        if (name.equals("Friends")) friendsView.refresh();

        Node view;
        switch (name) {
            case "Console" -> view = consoleView;
            case "Friends" -> view = friendsView;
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
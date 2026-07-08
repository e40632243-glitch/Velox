package gg.velox.launcher.ui.views;

import gg.velox.launcher.auth.MinecraftProfile;
import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.InstanceManager;
import gg.velox.launcher.ui.Animations;
import gg.velox.launcher.util.DiscordRPC;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.*;
import javafx.util.Duration;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public class ServersView extends VBox {

    record Server(String name, String ip, String description, String players,
                  String category, String color) {}

    private static final List<Server> SERVERS = List.of(
            new Server("Hypixel",          "mc.hypixel.net",        "The most popular server. BedWars, SkyWars, and more.",       "100,000+", "Mini-Games", "#FFB800"),
            new Server("Mineplex",         "us.mineplex.com",       "Classic mini-games with a huge variety of modes.",            "5,000+",   "Mini-Games", "#2563EB"),
            new Server("CubeCraft",        "play.cubecraft.net",    "BedWars, EggWars, SkyWars across Java and Bedrock.",         "30,000+",  "Mini-Games", "#7C3AED"),
            new Server("PvP Legacy",       "pvplegacy.net",         "Competitive PvP with classic 1.7 and 1.8 combat.",           "2,000+",   "PvP",        "#DC2626"),
            new Server("Lunar Network",    "play.lunarclient.com",  "Competitive PvP server by the Lunar Client team.",           "10,000+",  "PvP",        "#0EA5E9"),
            new Server("Wynncraft",        "play.wynncraft.com",    "The largest MMORPG server. Quests, classes, open world.",    "5,000+",   "RPG",        "#16A34A"),
            new Server("ManaCube",         "play.manacube.com",     "Parkour, Skyblock, Survival and more.",                      "3,000+",   "Survival",   "#D97706"),
            new Server("Hypixel SkyBlock", "mc.hypixel.net",        "The most played Skyblock experience ever made.",             "100,000+", "Skyblock",   "#FFB800"),
            new Server("2b2t",             "2b2t.org",              "The oldest anarchy server in Minecraft. No rules.",          "500+",     "Anarchy",    "#450A0A"),
            new Server("Complex Gaming",   "mc.complex.games",      "Pixelmon, SkyBlock, Factions and more.",                     "5,000+",   "Network",    "#0F766E"),
            new Server("SkyBlock SMP",     "play.skyblocksmp.com",  "Popular SkyBlock network with a huge community.",            "2,000+",   "Skyblock",   "#15803D"),
            new Server("Pika Network",     "play.pika-network.net", "BedWars, SkyBlock, Prison and more.",                        "20,000+",  "Network",    "#7C3AED")
    );

    private static final Path FAVORITES_FILE =
            Paths.get(System.getProperty("user.home"), ".velox", "favorites.json");
    private static final Path CUSTOM_SERVERS_FILE =
            Paths.get(System.getProperty("user.home"), ".velox", "custom-servers.json");
    private static final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private final List<Server> customServers = new ArrayList<>();
    private Set<String> favorites = new HashSet<>();
    private final InstanceManager instanceManager = InstanceManager.shared();
    private String currentCategory = "All";
    private FlowPane grid;
    private MinecraftProfile profile;
    private ConsoleView consoleView;

    public void setProfile(MinecraftProfile profile) { this.profile = profile; }
    public void setConsoleView(ConsoleView consoleView) { this.consoleView = consoleView; }

    public ServersView() {
        setSpacing(20);
        setPadding(new Insets(24));
        loadFavorites();
        loadCustomServers();
        build();
    }

    private void loadFavorites() {
        try {
            if (Files.exists(FAVORITES_FILE)) {
                String json = Files.readString(FAVORITES_FILE);
                Set<String> loaded = gson.fromJson(json, new TypeToken<Set<String>>(){}.getType());
                if (loaded != null) favorites = loaded;
            }
        } catch (IOException ignored) {}
    }

    private void loadCustomServers() {
        try {
            if (Files.exists(CUSTOM_SERVERS_FILE)) {
                List<Server> loaded = gson.fromJson(Files.readString(CUSTOM_SERVERS_FILE),
                        new TypeToken<List<Server>>(){}.getType());
                customServers.clear();
                if (loaded != null) customServers.addAll(loaded);
            }
        } catch (IOException ignored) {}
    }

    private void saveCustomServers() {
        try {
            Files.createDirectories(CUSTOM_SERVERS_FILE.getParent());
            Files.writeString(CUSTOM_SERVERS_FILE, gson.toJson(customServers));
        } catch (IOException ignored) {}
    }

    /** Built-in showcase servers plus everything the user added. */
    private List<Server> allServers() {
        List<Server> all = new ArrayList<>(SERVERS);
        all.addAll(customServers);
        return all;
    }

    private void saveFavorites() {
        try {
            Files.createDirectories(FAVORITES_FILE.getParent());
            Files.writeString(FAVORITES_FILE, gson.toJson(favorites));
        } catch (IOException ignored) {}
    }

    private void toggleFavorite(String ip) {
        if (favorites.contains(ip)) favorites.remove(ip);
        else favorites.add(ip);
        saveFavorites();
    }

    private void build() {
        Label title = new Label("Servers");
        title.getStyleClass().add("hero-name");

        Label subtitle = new Label("Popular servers — star your favorites, copy IP or launch directly");
        subtitle.getStyleClass().add("hero-meta");

        HBox filters = new HBox(8);
        filters.setAlignment(Pos.CENTER_LEFT);
        String[] categories = {"All", "⭐ Favorites", "Custom", "Mini-Games", "PvP", "RPG", "Survival", "Skyblock", "Network", "Anarchy"};

        grid = new FlowPane();
        grid.setHgap(12);
        grid.setVgap(12);
        showCategory("All");

        for (String cat : categories) {
            Button btn = new Button(cat);
            btn.getStyleClass().add(cat.equals("All") ? "launch-btn" : "filter-btn");
            btn.setOnAction(e -> {
                filters.getChildren().forEach(node -> {
                    if (node instanceof Button b && !b.getText().equals("+ Add Server"))
                        b.getStyleClass().setAll("filter-btn");
                });
                btn.getStyleClass().setAll("launch-btn");
                currentCategory = cat;
                showCategory(cat);
            });
            filters.getChildren().add(btn);
        }

        Region filterSpacer = new Region();
        HBox.setHgrow(filterSpacer, Priority.ALWAYS);
        Button addServerBtn = new Button("+ Add Server");
        addServerBtn.getStyleClass().add("filter-btn");
        addServerBtn.setOnAction(e -> showAddServerDialog());
        filters.getChildren().addAll(filterSpacer, addServerBtn);

        getChildren().addAll(title, subtitle, filters, grid);
    }

    private void showAddServerDialog() {
        javafx.scene.control.TextInputDialog nameDialog = new javafx.scene.control.TextInputDialog();
        nameDialog.setTitle("Add Server");
        nameDialog.setHeaderText("Server name");
        nameDialog.getDialogPane().getStylesheets().add(
                getClass().getResource("/css/velox.css").toExternalForm());
        String name = nameDialog.showAndWait().map(String::trim).orElse("");
        if (name.isEmpty()) return;

        javafx.scene.control.TextInputDialog ipDialog = new javafx.scene.control.TextInputDialog();
        ipDialog.setTitle("Add Server");
        ipDialog.setHeaderText("Server address (host or host:port)");
        ipDialog.getDialogPane().getStylesheets().add(
                getClass().getResource("/css/velox.css").toExternalForm());
        String ip = ipDialog.showAndWait().map(String::trim).orElse("");
        if (ip.isEmpty()) return;

        customServers.add(new Server(name, ip, "Added by you", "?", "Custom", "#dc2626"));
        saveCustomServers();
        gg.velox.launcher.ui.Toast.show("\"" + name + "\" added");
        showCategory(currentCategory);
    }

    private void showCategory(String category) {
        grid.getChildren().clear();
        List<Server> all = allServers();
        List<Server> filtered;
        if (category.equals("⭐ Favorites")) {
            filtered = all.stream().filter(s -> favorites.contains(s.ip())).toList();
        } else if (category.equals("All")) {
            filtered = all;
        } else {
            filtered = all.stream().filter(s -> s.category().equals(category)).toList();
        }
        if (filtered.isEmpty()) {
            Label empty = new Label(category.equals("⭐ Favorites")
                    ? "No favorites yet — click ⭐ on a server to save it."
                    : "No servers in this category.");
            empty.getStyleClass().add("hero-meta");
            grid.getChildren().add(empty);
            return;
        }
        for (Server server : filtered) {
            grid.getChildren().add(buildCard(server));
        }
        Animations.staggerSlideUp(grid.getChildren());
    }

    private VBox buildCard(Server server) {
        VBox card = new VBox(10);
        card.getStyleClass().add("instance-card");
        card.setPadding(new Insets(16));
        card.setPrefWidth(290);

        // ── Header ────────────────────────────────────────────────────────────
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        StackPane iconPane = buildServerIcon(server);

        VBox nameBox = new VBox(3);
        Label name = new Label(server.name());
        name.getStyleClass().add("inst-name");

        Label categoryLabel = new Label(server.category());
        categoryLabel.setStyle(
                "-fx-background-color: #1a1a1a;" +
                        "-fx-text-fill: " + server.color() + ";" +
                        "-fx-font-size: 10px;" +
                        "-fx-padding: 2 6 2 6;" +
                        "-fx-background-radius: 4px;"
        );
        nameBox.getChildren().addAll(name, categoryLabel);

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        // Star button
        boolean isFav = favorites.contains(server.ip());
        Button starBtn = new Button(isFav ? "⭐" : "☆");
        starBtn.setStyle(
                "-fx-background-color: transparent;" +
                        "-fx-font-size: 16px;" +
                        "-fx-cursor: hand;" +
                        "-fx-padding: 0 4 0 4;" +
                        "-fx-border-width: 0;"
        );
        starBtn.setOnAction(e -> {
            toggleFavorite(server.ip());
            starBtn.setText(favorites.contains(server.ip()) ? "⭐" : "☆");
            if (currentCategory.equals("⭐ Favorites")) showCategory(currentCategory);
        });

        header.getChildren().addAll(iconPane, nameBox, headerSpacer, starBtn);

        if (server.category().equals("Custom")) {
            Button removeBtn = new Button("✕");
            removeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #444; -fx-cursor: hand;");
            removeBtn.setOnMouseEntered(e -> removeBtn.setStyle(
                    "-fx-background-color: transparent; -fx-text-fill: #dc2626; -fx-cursor: hand;"));
            removeBtn.setOnMouseExited(e -> removeBtn.setStyle(
                    "-fx-background-color: transparent; -fx-text-fill: #444; -fx-cursor: hand;"));
            removeBtn.setOnAction(e -> {
                customServers.removeIf(s -> s.ip().equals(server.ip()) && s.name().equals(server.name()));
                saveCustomServers();
                showCategory(currentCategory);
            });
            header.getChildren().add(removeBtn);
        }

        // ── Description ───────────────────────────────────────────────────────
        Label desc = new Label(server.description());
        desc.getStyleClass().add("inst-ver");
        desc.setWrapText(true);
        desc.setMaxHeight(52);

        // ── IP + players ──────────────────────────────────────────────────────
        HBox meta = new HBox(8);
        meta.setAlignment(Pos.CENTER_LEFT);

        Label ip = new Label(server.ip());
        ip.setStyle("-fx-text-fill: #444; -fx-font-size: 11px; -fx-font-family: 'Consolas', monospace;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label players = new Label("● pinging…");
        players.setStyle("-fx-text-fill: #555; -fx-font-size: 11px;");
        meta.getChildren().addAll(ip, spacer, players);

        // Live status via Server List Ping — replaces the old hardcoded counts.
        Thread pingThread = new Thread(() -> {
            gg.velox.launcher.util.ServerPinger.Status status =
                    gg.velox.launcher.util.ServerPinger.ping(server.ip(), 3000);
            javafx.application.Platform.runLater(() -> {
                if (status.online()) {
                    players.setText("● " + java.text.NumberFormat.getInstance()
                            .format(status.players()) + " online · " + status.pingMs() + "ms");
                    players.setStyle("-fx-text-fill: #22c55e; -fx-font-size: 11px;");
                } else {
                    players.setText("● offline");
                    players.setStyle("-fx-text-fill: #6b2222; -fx-font-size: 11px;");
                }
            });
        }, "ping-" + server.name());
        pingThread.setDaemon(true);
        pingThread.start();

        // ── Buttons ───────────────────────────────────────────────────────────
        Button copyBtn = new Button("Copy IP");
        copyBtn.getStyleClass().add("filter-btn");
        copyBtn.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(copyBtn, Priority.ALWAYS);
        copyBtn.setOnAction(e -> {
            javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(server.ip());
            clipboard.setContent(content);
            copyBtn.setText("✓ Copied!");
            PauseTransition pause = new PauseTransition(Duration.seconds(2));
            pause.setOnFinished(ev -> copyBtn.setText("Copy IP"));
            pause.play();
        });

        Button playBtn = new Button("▶ Play");
        playBtn.getStyleClass().add("launch-btn");
        playBtn.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(playBtn, Priority.ALWAYS);
        playBtn.setOnAction(e -> showInstancePicker(server, playBtn));

        HBox btnRow = new HBox(8, copyBtn, playBtn);
        btnRow.setFillHeight(true);

        card.getChildren().addAll(header, desc, meta, btnRow);
        Animations.addCardHover(card);
        return card;
    }

    private StackPane buildServerIcon(Server server) {
        Rectangle bg = new Rectangle(44, 44);
        bg.setArcWidth(10);
        bg.setArcHeight(10);
        try {
            bg.setFill(Color.web(server.color() + "22"));
        } catch (Exception e) {
            bg.setFill(Color.web("#1a1a1a"));
        }

        Text letter = new Text(server.name().substring(0, 1).toUpperCase());
        letter.setFont(Font.font("System", FontWeight.BOLD, 20));
        try {
            letter.setFill(Color.web(server.color()));
        } catch (Exception e) {
            letter.setFill(Color.WHITE);
        }

        StackPane icon = new StackPane(bg, letter);
        icon.setMinSize(44, 44);
        icon.setMaxSize(44, 44);
        return icon;
    }

    private void showInstancePicker(Server server, Button playBtn) {
        instanceManager.reload();
        List<Instance> instances = instanceManager.getInstances();

        if (instances.isEmpty()) {
            Alert alert = new Alert(Alert.AlertType.INFORMATION,
                    "No instances found. Create one in the Instances tab first.",
                    ButtonType.OK);
            alert.setTitle("No Instances");
            alert.setHeaderText(null);
            alert.showAndWait();
            return;
        }

        ContextMenu menu = new ContextMenu();

        Label header = new Label("Select instance:");
        header.setStyle("-fx-text-fill: #666; -fx-font-size: 11px; -fx-padding: 4 8 4 8;");
        CustomMenuItem headerItem = new CustomMenuItem(header, false);
        headerItem.setHideOnClick(false);
        menu.getItems().add(headerItem);
        menu.getItems().add(new SeparatorMenuItem());

        for (Instance instance : instances) {
            String loaderLabel = (instance.modLoader == null || instance.modLoader.equals("vanilla"))
                    ? "Vanilla"
                    : capitalize(instance.modLoader) + " "
                      + (instance.modLoaderVersion != null ? instance.modLoaderVersion : "");
            MenuItem item = new MenuItem(instance.name + "  —  " + instance.mcVersion + " · " + loaderLabel);
            item.setOnAction(e -> launchWithServer(instance, server));
            menu.getItems().add(item);
        }

        menu.show(playBtn, javafx.geometry.Side.BOTTOM, 0, 4);
    }

    /** Instances currently launching/running from this view — blocks double launches. */
    private final java.util.Set<String> busyInstanceIds =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private void launchWithServer(Instance instance, Server server) {
        if (!busyInstanceIds.add(instance.id)) {
            gg.velox.launcher.ui.Toast.show(instance.name + " is already launching or running.");
            return;
        }
        // Use the signed-in account when there is one — the previous version
        // always launched with a fake dev token, even for logged-in users.
        String accessToken = profile != null ? profile.minecraftAccessToken : "dev-fake-token";
        String username    = profile != null ? profile.username : "Player";
        String uuid        = profile != null ? profile.uuid : "00000000-0000-0000-0000-000000000000";

        instanceManager.touchLastPlayed(instance.id);
        DiscordRPC.setLaunching(instance.name);
        gg.velox.launcher.ui.Toast.show("Launching " + instance.name + " → " + server.name());

        Thread launchThread = new Thread(() -> {
            try {
                // Quick Play (1.20+) or --server (older) drops the player straight
                // onto the server — no more copy-the-IP-and-Direct-Connect dance.
                Process process = new gg.velox.launcher.game.GameLauncher().launch(
                        instance, accessToken, username, uuid, server.ip(),
                        p -> { if (consoleView != null) consoleView.appendLog("[Volex] " + p); },
                        log -> { if (consoleView != null) consoleView.appendLog(log); },
                        null
                );
                long sessionStart = System.currentTimeMillis();
                DiscordRPC.setPlaying(instance.name, instance.mcVersion, instance.modLoader);
                process.onExit().thenAccept(p -> {
                    busyInstanceIds.remove(instance.id);
                    instanceManager.addPlaytime(instance.id,
                            System.currentTimeMillis() - sessionStart);
                    DiscordRPC.setGameEnded();
                    if (consoleView != null)
                        consoleView.appendLog("[Volex] Game exited (code " + p.exitValue() + ")");
                });
            } catch (Exception ex) {
                busyInstanceIds.remove(instance.id);
                DiscordRPC.setGameEnded();
                if (consoleView != null) consoleView.appendLog("[ERROR] " + ex.getMessage());
                gg.velox.launcher.ui.Toast.error("Launch failed — see Console");
            }
        }, "server-launch");
        launchThread.setDaemon(true);
        launchThread.start();
    }

    private String capitalize(String s) {
        if (s == null || s.isBlank()) return s;
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }
}
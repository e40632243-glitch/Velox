package gg.velox.launcher.ui.views;

import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.InstanceManager;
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
    private static final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private Set<String> favorites = new HashSet<>();
    private final InstanceManager instanceManager = new InstanceManager();
    private String currentCategory = "All";
    private FlowPane grid;

    public ServersView() {
        setSpacing(20);
        setPadding(new Insets(24));
        loadFavorites();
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
        String[] categories = {"All", "⭐ Favorites", "Mini-Games", "PvP", "RPG", "Survival", "Skyblock", "Network", "Anarchy"};

        grid = new FlowPane();
        grid.setHgap(12);
        grid.setVgap(12);
        showCategory("All");

        for (String cat : categories) {
            Button btn = new Button(cat);
            btn.getStyleClass().add(cat.equals("All") ? "launch-btn" : "filter-btn");
            btn.setOnAction(e -> {
                filters.getChildren().forEach(node -> {
                    if (node instanceof Button b) b.getStyleClass().setAll("filter-btn");
                });
                btn.getStyleClass().setAll("launch-btn");
                currentCategory = cat;
                showCategory(cat);
            });
            filters.getChildren().add(btn);
        }

        getChildren().addAll(title, subtitle, filters, grid);
    }

    private void showCategory(String category) {
        grid.getChildren().clear();
        List<Server> filtered;
        if (category.equals("⭐ Favorites")) {
            filtered = SERVERS.stream().filter(s -> favorites.contains(s.ip())).toList();
        } else if (category.equals("All")) {
            filtered = SERVERS;
        } else {
            filtered = SERVERS.stream().filter(s -> s.category().equals(category)).toList();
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

        Label players = new Label("● " + server.players());
        players.setStyle("-fx-text-fill: #22c55e; -fx-font-size: 11px;");
        meta.getChildren().addAll(ip, spacer, players);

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

    private void launchWithServer(Instance instance, Server server) {
        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(server.ip());
        clipboard.setContent(content);

        Alert info = new Alert(Alert.AlertType.INFORMATION,
                "Launching " + instance.name + "...\n\n" +
                        server.name() + "'s IP has been copied to your clipboard.\n" +
                        "Once in-game go to Multiplayer → Direct Connect and paste it.",
                ButtonType.OK);
        info.setTitle("Launching");
        info.setHeaderText("Connecting to " + server.name());
        info.showAndWait();

        new Thread(() -> {
            try {
                new gg.velox.launcher.game.GameLauncher().launch(
                        instance, "dev-fake-token", "Player",
                        "00000000-0000-0000-0000-000000000000",
                        p -> {}, log -> {}
                );
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() ->
                        new Alert(Alert.AlertType.ERROR, "Launch failed: " + ex.getMessage(),
                                ButtonType.OK).showAndWait());
            }
        }, "server-launch").start();
    }

    private String capitalize(String s) {
        if (s == null || s.isBlank()) return s;
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }
}
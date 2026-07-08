package gg.velox.launcher.ui.views;

import gg.velox.launcher.auth.MinecraftProfile;
import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.InstanceManager;
import gg.velox.launcher.ui.Animations;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;

import java.util.ArrayList;
import java.util.List;

public class HomeView extends VBox {

    private final InstanceManager instanceManager = InstanceManager.shared();
    private Runnable onGoToInstances;
    private Runnable onGoToProfile;
    private Runnable onInstantPlay;
    private java.util.function.Consumer<Instance> onLaunchInstance;
    private MinecraftProfile profile;

    public HomeView() {
        setSpacing(20);
        setPadding(new Insets(24));
        refresh();
    }

    public void refresh() {
        instanceManager.reload();
        getChildren().clear();

        Node hero      = buildHero();
        Node instances = buildInstancesSection();
        Node stats     = buildStatsSection();

        getChildren().addAll(hero, instances, stats);
        Animations.staggerSlideUp(List.of(hero, instances, stats));
    }

    public void setOnGoToInstances(Runnable r) {
        this.onGoToInstances = r;
    }

    public void setOnGoToProfile(Runnable r) {
        this.onGoToProfile = r;
    }

    /** Called with the most recent instance when the hero LAUNCH button is pressed. */
    public void setOnLaunchInstance(java.util.function.Consumer<Instance> c) {
        this.onLaunchInstance = c;
    }

    /** First-run: one click builds an optimized instance and launches it. */
    public void setOnInstantPlay(Runnable r) {
        this.onInstantPlay = r;
    }

    /** Instances ordered most-recently-played first; never-played ones follow, newest-added first. */
    private List<Instance> recentFirst() {
        List<Instance> all = new ArrayList<>(instanceManager.getInstances());
        java.util.Collections.reverse(all); // newest-added first as the stable-sort baseline
        all.sort((a, b) -> Long.compare(b.lastPlayed, a.lastPlayed));
        return all;
    }

    public void setProfile(MinecraftProfile profile) {
        this.profile = profile;
        refresh();
    }

    // ── Hero ──────────────────────────────────────────────────────────────────

    private HBox buildHero() {
        HBox hero = new HBox(20);
        hero.getStyleClass().add("hero-card");
        hero.setAlignment(Pos.CENTER_LEFT);
        hero.setPadding(new Insets(24));

        List<Instance> orderedForIcon = recentFirst();
        if (!orderedForIcon.isEmpty())
            hero.getChildren().add(gg.velox.launcher.ui.InstanceIcons.tile(orderedForIcon.get(0), 56));

        VBox info = new VBox(6);
        Label sublabel = new Label("MOST RECENT INSTANCE");
        sublabel.getStyleClass().add("hero-sublabel");

        List<Instance> ordered = recentFirst();
        Instance latest = ordered.isEmpty() ? null : ordered.get(0);

        Label name = new Label(latest != null ? latest.name : "No instances yet");
        name.getStyleClass().add("hero-name");

        String metaText = latest != null
                ? latest.mcVersion + "  ·  " + capitalize(latest.modLoader)
                  + (latest.modLoaderVersion != null && !latest.modLoaderVersion.isBlank()
                     ? " " + latest.modLoaderVersion : "")
                  + "  ·  " + latest.allocatedRamMb + " MB RAM"
                  + "  ·  " + lastPlayedText(latest.lastPlayed)
                : "One click: latest Minecraft + Fabric + the full FPS mod suite, launched";

        Label meta = new Label(metaText);
        meta.getStyleClass().add("hero-meta");
        info.getChildren().addAll(sublabel, name, meta);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button btn = latest != null ? new Button("▶  LAUNCH") : new Button("⚡ INSTANT PLAY");
        btn.getStyleClass().add("launch-btn");
        Animations.addButtonPress(btn);
        Instance heroTarget = latest;
        btn.setOnAction(e -> {
            if (heroTarget != null && onLaunchInstance != null) {
                onLaunchInstance.accept(heroTarget);
            } else if (heroTarget == null && onInstantPlay != null) {
                btn.setDisable(true);
                btn.setText("Setting up…");
                onInstantPlay.run();
            } else if (onGoToInstances != null) {
                onGoToInstances.run();
            }
        });

        Node avatar = buildCornerAvatar();

        hero.getChildren().addAll(info, spacer, btn, avatar);
        Animations.addCardHover(hero);
        return hero;
    }

    private Node buildCornerAvatar() {
        StackPane wrapper = new StackPane();
        wrapper.setMinSize(40, 40);
        wrapper.setPrefSize(40, 40);
        wrapper.setMaxSize(40, 40);
        wrapper.getStyleClass().add("instance-card");
        wrapper.setCursor(Cursor.HAND);

        if (profile != null && profile.skinUrl != null && !profile.skinUrl.isBlank()) {
            try {
                Image skin = new Image(profile.skinUrl, true);
                ImageView iv = new ImageView(skin);
                // Crop just the 8x8 face region from the skin sheet and scale it up
                // unsmoothed, so the pixel art reads crisp instead of blurry.
                iv.setViewport(new Rectangle2D(8, 8, 8, 8));
                iv.setFitWidth(24);
                iv.setFitHeight(24);
                iv.setSmooth(false);
                iv.setPreserveRatio(true);
                wrapper.getChildren().add(iv);
            } catch (Exception ex) {
                wrapper.getChildren().add(fallbackGlyph());
            }
        } else {
            wrapper.getChildren().add(fallbackGlyph());
        }

        Tooltip.install(wrapper, new Tooltip(profile != null ? profile.username : "Sign in"));
        wrapper.setOnMouseClicked(e -> { if (onGoToProfile != null) onGoToProfile.run(); });
        Animations.addCardHover(wrapper);
        return wrapper;
    }

    private Label fallbackGlyph() {
        Label glyph = new Label("?");
        glyph.getStyleClass().add("hero-name");
        return glyph;
    }

    // ── Recent instances ──────────────────────────────────────────────────────

    private VBox buildInstancesSection() {
        VBox section = new VBox(12);

        Label header = new Label("RECENT INSTANCES");
        header.getStyleClass().add("section-label");

        List<Instance> ordered = recentFirst();
        List<Instance> recent = ordered.size() <= 3 ? ordered : ordered.subList(0, 3);

        if (recent.isEmpty()) {
            Label empty = new Label("No instances yet — install a modpack from Modrinth or add one manually.");
            empty.getStyleClass().add("hero-meta");
            section.getChildren().addAll(header, empty);
            return section;
        }

        HBox cards = new HBox(10);
        List<Node> cardList = new ArrayList<>();
        for (Instance instance : recent) {
            cardList.add(instanceCard(instance));
        }
        cards.getChildren().addAll(cardList);
        Animations.staggerSlideUp(cardList);

        section.getChildren().addAll(header, cards);
        return section;
    }

    private Node instanceCard(Instance instance) {
        VBox card = new VBox(8);
        card.getStyleClass().add("instance-card");
        card.setPadding(new Insets(14));
        HBox.setHgrow(card, Priority.ALWAYS);

        Label n = new Label(instance.name);
        n.getStyleClass().add("inst-name");
        n.setWrapText(true);

        HBox headerRow = new HBox(10,
                gg.velox.launcher.ui.InstanceIcons.tile(instance, 28), n);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        String loaderLabel = (instance.modLoader == null || instance.modLoader.equals("vanilla"))
                ? "Vanilla"
                : capitalize(instance.modLoader)
                  + (instance.modLoaderVersion != null && !instance.modLoaderVersion.isBlank()
                     ? " " + instance.modLoaderVersion : "");

        Label v = new Label(instance.mcVersion + " · " + loaderLabel);
        v.getStyleClass().add("inst-ver");

        Label ram = new Label(instance.allocatedRamMb + " MB RAM");
        ram.getStyleClass().add("inst-mods");

        Label s = new Label("● " + lastPlayedText(instance.lastPlayed));
        s.getStyleClass().add("badge-idle");

        card.getChildren().addAll(headerRow, v, ram, s);
        Animations.addCardHover(card);
        return card;
    }

    // ── Stats ─────────────────────────────────────────────────────────────────

    private HBox buildStatsSection() {
        List<Instance> all = instanceManager.getInstances();

        int totalInstances = all.size();

        long modpackCount = all.stream()
                .filter(i -> i.modLoader != null && !i.modLoader.equals("vanilla"))
                .count();

        int defaultRam = gg.velox.launcher.ui.views.SettingsView.getDefaultRam();
        String defaultRamStr = defaultRam >= 1024
                ? String.format("%.1f GB", defaultRam / 1024.0)
                : defaultRam + " MB";

        HBox stats = new HBox(10);
        List<Node> cards = new ArrayList<>();
        String profileName = switch (SettingsView.getDefaultProfile()) {
            case "potato"  -> "Potato";
            case "max_fps" -> "Max FPS";
            default        -> "Balanced";
        };

        long totalPlaytimeMins = all.stream().mapToLong(i -> i.playtimeMs).sum() / 60_000;
        String playtimeStr = totalPlaytimeMins < 60
                ? totalPlaytimeMins + " min"
                : String.format("%.1f h", totalPlaytimeMins / 60.0);

        cards.add(statCard("INSTANCES",   String.valueOf(totalInstances), "total"));
        cards.add(statCard("MODPACKS",    String.valueOf(modpackCount),   "with mod loader"));
        cards.add(statCard("TIME PLAYED", playtimeStr,                    "across all instances"));
        cards.add(statCard("DEFAULT RAM", defaultRamStr,                  "per new instance"));
        cards.add(statCard("JVM PROFILE", profileName,                    "for new instances"));
        stats.getChildren().addAll(cards);
        Animations.staggerSlideUp(cards);
        return stats;
    }

    private Node statCard(String label, String value, String sub) {
        VBox card = new VBox(4);
        card.getStyleClass().add("stat-card");
        card.setPadding(new Insets(14));
        HBox.setHgrow(card, Priority.ALWAYS);

        Label l = new Label(label);
        l.getStyleClass().add("stat-label");
        Label v = new Label(value);
        v.getStyleClass().add("stat-value");
        Label s = new Label(sub);
        s.getStyleClass().add("stat-sub");

        card.getChildren().addAll(l, v, s);
        Animations.addCardHover(card);
        return card;
    }

    private String capitalize(String s) {
        if (s == null || s.isBlank()) return s;
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }

    private static String lastPlayedText(long lastPlayed) {
        if (lastPlayed <= 0) return "Never played";
        long mins = (System.currentTimeMillis() - lastPlayed) / 60_000;
        if (mins < 1)      return "Played just now";
        if (mins < 60)     return "Played " + mins + "m ago";
        if (mins < 1440)   return "Played " + (mins / 60) + "h ago";
        return "Played " + (mins / 1440) + "d ago";
    }
}
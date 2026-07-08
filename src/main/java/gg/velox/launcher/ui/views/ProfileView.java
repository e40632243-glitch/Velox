package gg.velox.launcher.ui.views;

import gg.velox.launcher.auth.MicrosoftAuth;
import gg.velox.launcher.auth.MinecraftProfile;
import gg.velox.launcher.auth.SkinService;
import gg.velox.launcher.auth.TokenCache;
import gg.velox.launcher.ui.Animations;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class ProfileView extends VBox {

    private final SkinService skinService = new SkinService();
    private final MicrosoftAuth microsoftAuth = new MicrosoftAuth();

    private MinecraftProfile profile;
    private Runnable onLogin;
    private Runnable onLogout;
    private java.util.function.Consumer<MinecraftProfile> onAccountSwitch;

    private Label skinStatusLabel;
    private TextField skinUrlField;
    private ToggleGroup variantGroup;

    public ProfileView() {
        setSpacing(20);
        setPadding(new Insets(24));
        refresh();
    }

    public void setProfile(MinecraftProfile profile) {
        this.profile = profile;
        refresh();
    }

    public void setOnLogin(Runnable r) {
        this.onLogin = r;
    }

    public void setOnLogout(Runnable r) {
        this.onLogout = r;
    }

    /** Called with the newly selected profile when the user switches accounts. */
    public void setOnAccountSwitch(java.util.function.Consumer<MinecraftProfile> c) {
        this.onAccountSwitch = c;
    }

    public void refresh() {
        getChildren().clear();

        Node account = buildAccountCard();
        Node session = buildSessionSection();

        List<Node> sections = new ArrayList<>(List.of(account, session));

        List<MinecraftProfile> accounts = TokenCache.loadAll();
        if (accounts.size() > 1 || (accounts.size() == 1 && profile == null)) {
            sections.add(buildAccountsSection(accounts));
        }

        if (profile != null) {
            Node skin = buildSkinSection();
            sections.add(skin);
        }

        getChildren().addAll(sections);
        Animations.staggerSlideUp(sections);
    }

    // ── Saved accounts / switcher ────────────────────────────────────────────

    private VBox buildAccountsSection(List<MinecraftProfile> accounts) {
        VBox section = new VBox(12);

        Label header = new Label("SAVED ACCOUNTS");
        header.getStyleClass().add("section-label");
        section.getChildren().add(header);

        VBox rows = new VBox(6);
        for (MinecraftProfile account : accounts) {
            boolean isActive = profile != null && profile.uuid != null
                    && profile.uuid.equals(account.uuid);

            Label name = new Label(account.username);
            name.getStyleClass().add("inst-name");

            Label status = new Label(isActive ? "● Active" : "");
            status.setStyle("-fx-text-fill: #22c55e; -fx-font-size: 10px; -fx-font-weight: bold;");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            HBox row = new HBox(10, name, status, spacer);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("instance-card");
            row.setPadding(new Insets(10, 14, 10, 14));

            if (!isActive) {
                Button useBtn = new Button("Use");
                useBtn.getStyleClass().add("filter-btn");
                useBtn.setOnAction(e -> {
                    TokenCache.setActive(account.uuid);
                    if (onAccountSwitch != null) onAccountSwitch.accept(account);
                });

                Button removeBtn = new Button("✕");
                removeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #444; -fx-cursor: hand;");
                removeBtn.setOnMouseEntered(e -> removeBtn.setStyle(
                        "-fx-background-color: transparent; -fx-text-fill: #dc2626; -fx-cursor: hand;"));
                removeBtn.setOnMouseExited(e -> removeBtn.setStyle(
                        "-fx-background-color: transparent; -fx-text-fill: #444; -fx-cursor: hand;"));
                removeBtn.setOnAction(e -> {
                    TokenCache.remove(account.uuid);
                    refresh();
                });
                row.getChildren().addAll(useBtn, removeBtn);
            }
            rows.getChildren().add(row);
        }

        Button addAccount = new Button("+ Add Account");
        addAccount.getStyleClass().add("filter-btn");
        Animations.addButtonPress(addAccount);
        addAccount.setOnAction(e -> { if (onLogin != null) onLogin.run(); });

        section.getChildren().addAll(rows, addAccount);
        return section;
    }

    // ── Account card ─────────────────────────────────────────────────────────

    private HBox buildAccountCard() {
        HBox card = new HBox(20);
        card.getStyleClass().add("hero-card");
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(24));

        Node avatar = buildAvatar();

        VBox info = new VBox(6);
        Label sublabel = new Label(profile != null ? "MICROSOFT ACCOUNT" : "NOT SIGNED IN");
        sublabel.getStyleClass().add("hero-sublabel");

        Label name = new Label(profile != null ? profile.username : "No account linked");
        name.getStyleClass().add("hero-name");

        Label meta = new Label(profile != null
                ? "UUID " + profile.uuid
                : "Sign in with Microsoft to launch premium instances");
        meta.getStyleClass().add("hero-meta");

        info.getChildren().addAll(sublabel, name, meta);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button action = new Button(profile != null ? "Sign Out" : "Sign In with Microsoft");
        action.getStyleClass().add("launch-btn");
        Animations.addButtonPress(action);
        action.setOnAction(e -> {
            if (profile != null) {
                TokenCache.clear(); // removes only the active account
                this.profile = null;
                MinecraftProfile next = TokenCache.load();
                if (next != null && onAccountSwitch != null) {
                    onAccountSwitch.accept(next); // fall back to the next saved account
                    return;
                }
                refresh();
                if (onLogout != null) onLogout.run();
            } else {
                action.setDisable(true);
                action.setText("Signing in…");
                if (onLogin != null) onLogin.run();
            }
        });

        card.getChildren().addAll(avatar, info, spacer, action);
        Animations.addCardHover(card);
        return card;
    }

    private Node buildAvatar() {
        StackPane wrapper = new StackPane();
        wrapper.setMinSize(64, 64);
        wrapper.setPrefSize(64, 64);
        wrapper.setMaxSize(64, 64);
        wrapper.getStyleClass().add("instance-card");

        if (profile != null && profile.skinUrl != null && !profile.skinUrl.isBlank()) {
            try {
                Image skin = new Image(profile.skinUrl, true);
                ImageView iv = new ImageView(skin);
                iv.setViewport(new Rectangle2D(8, 8, 8, 8));
                iv.setFitWidth(40);
                iv.setFitHeight(40);
                iv.setSmooth(false);
                iv.setPreserveRatio(true);
                wrapper.getChildren().add(iv);
            } catch (Exception ex) {
                wrapper.getChildren().add(fallbackGlyph());
            }
        } else {
            wrapper.getChildren().add(fallbackGlyph());
        }

        return wrapper;
    }

    private Label fallbackGlyph() {
        Label glyph = new Label("?");
        glyph.getStyleClass().add("hero-name");
        return glyph;
    }

    // ── Session info ─────────────────────────────────────────────────────────

    private VBox buildSessionSection() {
        VBox section = new VBox(12);

        Label header = new Label("SESSION");
        header.getStyleClass().add("section-label");

        HBox stats = new HBox(10);
        List<Node> cards = new ArrayList<>();
        cards.add(statCard("STATUS", profile != null ? "Signed in" : "Signed out",
                profile != null ? "ready to launch" : "limited to offline play"));
        cards.add(statCard("PROVIDER", "Microsoft", "Xbox Live / XSTS"));
        cards.add(statCard("AUTO RE-LOGIN", TokenCache.load() != null ? "Enabled" : "Disabled",
                "via cached refresh token"));
        stats.getChildren().addAll(cards);
        Animations.staggerSlideUp(cards);

        section.getChildren().addAll(header, stats);
        return section;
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

    // ── Skin viewer / changer ────────────────────────────────────────────────

    private VBox buildSkinSection() {
        VBox section = new VBox(12);

        Label header = new Label("SKIN");
        header.getStyleClass().add("section-label");

        HBox card = new HBox(24);
        card.getStyleClass().add("hero-card");
        card.setPadding(new Insets(24));
        card.setAlignment(Pos.TOP_LEFT);

        // Live, rotating 3D model of the player's skin — the default skin view.
        StackPane previewWrapper = new StackPane();
        previewWrapper.getStyleClass().add("instance-card");
        previewWrapper.setMinSize(150, 260);
        previewWrapper.setPrefSize(150, 260);
        previewWrapper.setMaxSize(150, 260);
        javafx.scene.control.Tooltip.install(previewWrapper,
                new javafx.scene.control.Tooltip("Drag to rotate · double-click for a bigger view"));
        previewWrapper.setOnMouseClicked(e -> { if (e.getClickCount() == 2) open3DModel(); });
        load3DInline(previewWrapper);

        VBox controls = new VBox(10);
        HBox.setHgrow(controls, Priority.ALWAYS);

        Label urlLabel = new Label("SKIN URL");
        urlLabel.getStyleClass().add("hero-sublabel");

        skinUrlField = new TextField();
        skinUrlField.setPromptText("https://example.com/skin.png");

        HBox variantRow = new HBox(12);
        variantGroup = new ToggleGroup();
        RadioButton classic = new RadioButton("Classic (Steve)");
        RadioButton slim = new RadioButton("Slim (Alex)");
        classic.setToggleGroup(variantGroup);
        slim.setToggleGroup(variantGroup);
        classic.setSelected(true);
        variantRow.getChildren().addAll(classic, slim);

        HBox actionRow = new HBox(10);

        Button applyUrlBtn = new Button("Apply from URL");
        applyUrlBtn.getStyleClass().add("launch-btn");
        Animations.addButtonPress(applyUrlBtn);
        applyUrlBtn.setOnAction(e -> {
            String url = skinUrlField.getText();
            if (url == null || url.isBlank()) {
                setSkinStatus("Enter a skin URL first.");
                return;
            }
            boolean slimSelected = slim.isSelected();
            applyUrlBtn.setDisable(true);
            setSkinStatus("Refreshing session…");
            Thread applyUrlThread = new Thread(() -> {
                try {
                    String freshToken = ensureFreshToken();
                    setSkinStatus("Applying skin…");
                    String newUrl = skinService.applyFromUrl(freshToken, url, slimSelected);
                    onSkinApplied(newUrl, applyUrlBtn);
                } catch (Exception ex) {
                    onSkinFailed(ex, applyUrlBtn);
                }
            }, "skin-apply-url");
            applyUrlThread.setDaemon(true);
            applyUrlThread.start();
        });

        Button uploadBtn = new Button("Upload File…");
        uploadBtn.getStyleClass().add("filter-btn");
        Animations.addButtonPress(uploadBtn);
        uploadBtn.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Choose a skin (64x64 PNG)");
            chooser.getExtensionFilters().add(
                    new FileChooser.ExtensionFilter("PNG image", "*.png"));
            Window owner = getScene() != null ? getScene().getWindow() : null;
            File file = chooser.showOpenDialog(owner);
            if (file == null) return;

            boolean slimSelected = slim.isSelected();
            uploadBtn.setDisable(true);
            setSkinStatus("Refreshing session…");
            Thread uploadThread = new Thread(() -> {
                try {
                    String freshToken = ensureFreshToken();
                    setSkinStatus("Uploading skin…");
                    String newUrl = skinService.applyFromFile(freshToken, file, slimSelected);
                    onSkinApplied(newUrl, uploadBtn);
                } catch (Exception ex) {
                    onSkinFailed(ex, uploadBtn);
                }
            }, "skin-apply-file");
            uploadThread.setDaemon(true);
            uploadThread.start();
        });

        actionRow.getChildren().addAll(applyUrlBtn, uploadBtn);

        // ── Steal a skin from any player ─────────────────────────────────────
        Label stealLabel = new Label("COPY FROM PLAYER");
        stealLabel.getStyleClass().add("hero-sublabel");

        TextField playerField = new TextField();
        playerField.setPromptText("Minecraft username");
        HBox.setHgrow(playerField, Priority.ALWAYS);

        Button stealBtn = new Button("Steal Skin");
        stealBtn.getStyleClass().add("launch-btn");
        Animations.addButtonPress(stealBtn);
        Runnable steal = () -> {
            String who = playerField.getText();
            if (who == null || who.isBlank()) { setSkinStatus("Enter a username first."); return; }
            stealBtn.setDisable(true);
            setSkinStatus("Looking up " + who.trim() + "…");
            Thread t = new Thread(() -> {
                try {
                    var found = gg.velox.launcher.auth.SkinLookup.byUsername(who);
                    setSkinStatus("Applying " + found.username() + "'s skin…");
                    String freshToken = ensureFreshToken();
                    String newUrl = skinService.applyFromUrl(freshToken, found.skinUrl(), found.slim());
                    onSkinApplied(newUrl, stealBtn);
                } catch (Exception ex) {
                    onSkinFailed(ex, stealBtn);
                }
            }, "skin-steal");
            t.setDaemon(true);
            t.start();
        };
        stealBtn.setOnAction(e -> steal.run());
        playerField.setOnAction(e -> steal.run());
        HBox stealRow = new HBox(10, playerField, stealBtn);
        stealRow.setAlignment(Pos.CENTER_LEFT);

        skinStatusLabel = new Label(" ");
        skinStatusLabel.getStyleClass().add("hero-meta");

        controls.getChildren().addAll(urlLabel, skinUrlField, variantRow, actionRow,
                stealLabel, stealRow, skinStatusLabel, buildSkinLibrary(slim));

        // Skin editing needs a real Microsoft token. On an offline/dev account
        // disable the controls and say why, up front, instead of letting a click
        // 401. (Reading skins still works — but applying them doesn't.)
        if (!isOnlineAccount()) {
            skinUrlField.setDisable(true);
            applyUrlBtn.setDisable(true);
            uploadBtn.setDisable(true);
            playerField.setDisable(true);
            stealBtn.setDisable(true);

            Label offlineBanner = new Label(
                    "⚠ Offline account — sign in with Microsoft to change your skin.");
            offlineBanner.getStyleClass().add("form-label");
            offlineBanner.setWrapText(true);
            offlineBanner.setStyle("-fx-text-fill: #f59e0b;");
            controls.getChildren().add(1, offlineBanner); // just under the SKIN URL label
        }

        card.getChildren().addAll(previewWrapper, controls);
        Animations.addCardHover(card);

        section.getChildren().addAll(header, card);
        return section;
    }

    // ── Skin library ─────────────────────────────────────────────────────────

    private static class SavedSkin {
        String name;
        String url;
        boolean slim;
    }

    private static final java.nio.file.Path SKINS_FILE = java.nio.file.Paths.get(
            System.getProperty("user.home"), ".velox", "skins.json");
    private static final com.google.gson.Gson skinGson = new com.google.gson.Gson();

    private VBox buildSkinLibrary(RadioButton slimToggle) {
        VBox box = new VBox(8);
        box.setPadding(new Insets(10, 0, 0, 0));

        Label header = new Label("SKIN LIBRARY");
        header.getStyleClass().add("hero-sublabel");

        VBox rows = new VBox(6);
        List<SavedSkin> skins = loadSkinLibrary();
        if (skins.isEmpty()) {
            Label empty = new Label("No saved skins — apply one, then save it here for one-click swaps.");
            empty.getStyleClass().add("hero-meta");
            rows.getChildren().add(empty);
        }
        for (SavedSkin skin : skins) {
            Label name = new Label(skin.name + (skin.slim ? "  (slim)" : ""));
            name.getStyleClass().add("inst-ver");
            name.setStyle("-fx-text-fill: #999;");

            Button apply = new Button("Apply");
            apply.getStyleClass().add("filter-btn");
            apply.setOnAction(e -> {
                apply.setDisable(true);
                setSkinStatus("Applying " + skin.name + "…");
                Thread libraryApplyThread = new Thread(() -> {
                    try {
                        String token = ensureFreshToken();
                        String newUrl = skinService.applyFromUrl(token, skin.url, skin.slim);
                        onSkinApplied(newUrl, apply);
                        gg.velox.launcher.ui.Toast.show("Skin \"" + skin.name + "\" applied");
                    } catch (Exception ex) {
                        onSkinFailed(ex, apply);
                    }
                }, "skin-library-apply");
                libraryApplyThread.setDaemon(true);
                libraryApplyThread.start();
            });

            Button remove = new Button("✕");
            remove.setStyle("-fx-background-color: transparent; -fx-text-fill: #444; -fx-cursor: hand;");
            remove.setOnAction(e -> {
                List<SavedSkin> updated = loadSkinLibrary();
                updated.removeIf(s -> s.name.equals(skin.name));
                saveSkinLibrary(updated);
                refresh();
            });

            Region rowSpacer = new Region();
            HBox.setHgrow(rowSpacer, Priority.ALWAYS);
            HBox row = new HBox(10, name, rowSpacer, apply, remove);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("instance-card");
            row.setPadding(new Insets(8, 12, 8, 12));
            rows.getChildren().add(row);
        }

        TextField saveName = new TextField();
        saveName.setPromptText("Name this skin…");
        saveName.setPrefWidth(160);

        Button saveBtn = new Button("Save current skin");
        saveBtn.getStyleClass().add("filter-btn");
        saveBtn.setOnAction(e -> {
            String name = saveName.getText() == null ? "" : saveName.getText().trim();
            if (name.isEmpty()) { setSkinStatus("Give the skin a name first."); return; }
            if (profile == null || profile.skinUrl == null || profile.skinUrl.isBlank()) {
                setSkinStatus("No active skin to save.");
                return;
            }
            List<SavedSkin> updated = loadSkinLibrary();
            updated.removeIf(s -> s.name.equals(name));
            SavedSkin s = new SavedSkin();
            s.name = name;
            s.url = profile.skinUrl;
            s.slim = slimToggle.isSelected();
            updated.add(s);
            saveSkinLibrary(updated);
            gg.velox.launcher.ui.Toast.show("Skin saved as \"" + name + "\"");
            refresh();
        });

        HBox saveRow = new HBox(8, saveName, saveBtn);
        saveRow.setAlignment(Pos.CENTER_LEFT);

        box.getChildren().addAll(header, rows, saveRow);
        return box;
    }

    private List<SavedSkin> loadSkinLibrary() {
        try {
            if (java.nio.file.Files.exists(SKINS_FILE)) {
                List<SavedSkin> loaded = skinGson.fromJson(
                        java.nio.file.Files.readString(SKINS_FILE),
                        new com.google.gson.reflect.TypeToken<List<SavedSkin>>(){}.getType());
                if (loaded != null) return new ArrayList<>(loaded);
            }
        } catch (Exception ignored) {}
        return new ArrayList<>();
    }

    private void saveSkinLibrary(List<SavedSkin> skins) {
        try {
            java.nio.file.Files.createDirectories(SKINS_FILE.getParent());
            java.nio.file.Files.writeString(SKINS_FILE, skinGson.toJson(skins));
        } catch (Exception ignored) {}
    }

    /**
     * Minecraft access tokens last roughly 24 hours. Rather than trust whatever's
     * sitting in profile.minecraftAccessToken (which may have been loaded straight
     * from disk via TokenCache), refresh it using the saved refresh token before
     * any call to an authenticated endpoint like the skins API.
     */
    private String ensureFreshToken() throws Exception {
        if (profile.refreshToken == null || profile.refreshToken.isBlank()) {
            // No refresh token = offline / dev login. Its token isn't valid for
            // Mojang's authenticated APIs (skins), so say so plainly instead of
            // letting it fail with a raw 401.
            throw new IllegalStateException(
                    "You're playing offline — sign in with Microsoft to change your skin.");
        }

        MinecraftProfile refreshed = microsoftAuth.refresh(profile.refreshToken);
        if (refreshed == null) {
            throw new IllegalStateException("Session expired — please sign in again.");
        }

        profile.minecraftAccessToken = refreshed.minecraftAccessToken;
        profile.refreshToken = refreshed.refreshToken;
        TokenCache.save(profile);
        return profile.minecraftAccessToken;
    }

    /** A real signed-in Microsoft account (offline/dev logins have no refresh token). */
    private boolean isOnlineAccount() {
        return profile != null && profile.refreshToken != null
                && !profile.refreshToken.isBlank();
    }

    /** Resolve the player's skin off-thread and embed the rotating 3D model. */
    private void load3DInline(StackPane wrapper) {
        Label loading = new Label("loading 3D…");
        loading.getStyleClass().add("hero-meta");
        wrapper.getChildren().setAll(loading);
        if (profile == null) { loading.setText("Sign in to see your skin"); return; }

        Thread t = new Thread(() -> {
            String url;
            boolean slim = false;
            try {
                var found = gg.velox.launcher.auth.SkinLookup.byUsername(profile.username);
                url = found.skinUrl();
                slim = found.slim();
            } catch (Exception ex) {
                url = (profile.skinUrl != null && !profile.skinUrl.isBlank())
                        ? profile.skinUrl : "https://crafatar.com/skins/" + profile.uuid;
            }
            // Load synchronously off the FX thread so the mesh has real texel dims.
            javafx.scene.image.Image img = new javafx.scene.image.Image(url);
            boolean slimF = slim;
            Platform.runLater(() -> {
                if (img.isError() || img.getWidth() <= 0) {
                    loading.setText("No skin to preview");
                    return;
                }
                wrapper.getChildren().setAll(
                        gg.velox.launcher.ui.SkinModel3D.viewer(img, slimF, 150, 260));
            });
        }, "skin-3d-inline");
        t.setDaemon(true);
        t.start();
    }

    /** Pop the rotating 3D skin model bigger. Resolves the player's real skin + model. */
    private void open3DModel() {
        if (profile == null) return;
        javafx.stage.Window w = getScene() != null ? getScene().getWindow() : null;
        javafx.stage.Stage owner = w instanceof javafx.stage.Stage s ? s : null;
        Thread t = new Thread(() -> {
            String url;
            boolean slim = false;
            try {
                var found = gg.velox.launcher.auth.SkinLookup.byUsername(profile.username);
                url = found.skinUrl();
                slim = found.slim();
            } catch (Exception ex) {
                // Offline / lookup failed — fall back to the raw skin texture.
                url = (profile.skinUrl != null && !profile.skinUrl.isBlank())
                        ? profile.skinUrl : "https://crafatar.com/skins/" + profile.uuid;
            }
            javafx.scene.image.Image img = new javafx.scene.image.Image(url, true);
            boolean slimF = slim;
            Platform.runLater(() ->
                    gg.velox.launcher.ui.SkinModel3D.show(owner, img, slimF, profile.username));
        }, "skin-3d-load");
        t.setDaemon(true);
        t.start();
    }

    private void onSkinApplied(String newUrl, Button triggerButton) {
        Platform.runLater(() -> {
            if (newUrl != null) {
                profile.skinUrl = newUrl;
                TokenCache.save(profile);
            }
            setSkinStatus(newUrl != null ? "Skin updated." : "Skin updated — refresh to confirm.");
            triggerButton.setDisable(false);
            refresh();
        });
    }

    private void onSkinFailed(Exception ex, Button triggerButton) {
        Platform.runLater(() -> {
            String raw = ex.getMessage() == null ? "" : ex.getMessage();
            String message;
            if (ex instanceof IllegalStateException) {
                message = raw; // already a clear, human message
            } else if (raw.contains("401") || raw.contains("403")) {
                message = "Session expired — sign out and back in with Microsoft, "
                        + "then try again. (Offline accounts can't change skins.)";
            } else {
                message = "Couldn't update skin — try again.";
            }
            setSkinStatus(message);
            triggerButton.setDisable(false);
            System.err.println("[ProfileView] Skin update failed: " + raw);
        });
    }

    private void setSkinStatus(String text) {
        if (skinStatusLabel == null) return;
        // Called from skin worker threads too — marshal onto the FX thread.
        if (Platform.isFxApplicationThread()) {
            skinStatusLabel.setText(text);
        } else {
            Platform.runLater(() -> skinStatusLabel.setText(text));
        }
    }
}
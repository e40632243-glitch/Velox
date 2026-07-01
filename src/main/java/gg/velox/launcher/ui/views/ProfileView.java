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

    private Label skinStatusLabel;
    private ImageView bodyPreview;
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

    public void refresh() {
        getChildren().clear();

        Node account = buildAccountCard();
        Node session = buildSessionSection();

        List<Node> sections = new ArrayList<>(List.of(account, session));

        if (profile != null) {
            Node skin = buildSkinSection();
            sections.add(skin);
        }

        getChildren().addAll(sections);
        Animations.staggerSlideUp(sections);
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
                TokenCache.clear();
                this.profile = null;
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

        // Full-body render, keyed off the player's UUID via Crafatar.
        StackPane previewWrapper = new StackPane();
        previewWrapper.getStyleClass().add("instance-card");
        previewWrapper.setMinSize(110, 220);
        previewWrapper.setPrefSize(110, 220);
        previewWrapper.setMaxSize(110, 220);

        bodyPreview = new ImageView();
        bodyPreview.setFitWidth(96);
        bodyPreview.setFitHeight(192);
        bodyPreview.setPreserveRatio(true);
        bodyPreview.setSmooth(false);
        loadBodyPreview();
        previewWrapper.getChildren().add(bodyPreview);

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
            new Thread(() -> {
                try {
                    String freshToken = ensureFreshToken();
                    setSkinStatus("Applying skin…");
                    String newUrl = skinService.applyFromUrl(freshToken, url, slimSelected);
                    onSkinApplied(newUrl, applyUrlBtn);
                } catch (Exception ex) {
                    onSkinFailed(ex, applyUrlBtn);
                }
            }, "skin-apply-url").start();
        });

        Button uploadBtn = new Button("Upload File…");
        uploadBtn.getStyleClass().add("nav-item");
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
            new Thread(() -> {
                try {
                    String freshToken = ensureFreshToken();
                    setSkinStatus("Uploading skin…");
                    String newUrl = skinService.applyFromFile(freshToken, file, slimSelected);
                    onSkinApplied(newUrl, uploadBtn);
                } catch (Exception ex) {
                    onSkinFailed(ex, uploadBtn);
                }
            }, "skin-apply-file").start();
        });

        actionRow.getChildren().addAll(applyUrlBtn, uploadBtn);

        skinStatusLabel = new Label(" ");
        skinStatusLabel.getStyleClass().add("hero-meta");

        controls.getChildren().addAll(urlLabel, skinUrlField, variantRow, actionRow, skinStatusLabel);

        card.getChildren().addAll(previewWrapper, controls);
        Animations.addCardHover(card);

        section.getChildren().addAll(header, card);
        return section;
    }

    /**
     * Minecraft access tokens last roughly 24 hours. Rather than trust whatever's
     * sitting in profile.minecraftAccessToken (which may have been loaded straight
     * from disk via TokenCache), refresh it using the saved refresh token before
     * any call to an authenticated endpoint like the skins API.
     */
    private String ensureFreshToken() throws Exception {
        if (profile.refreshToken == null || profile.refreshToken.isBlank()) {
            // Nothing to refresh with — fall back to whatever token we already have.
            return profile.minecraftAccessToken;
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

    private void loadBodyPreview() {
        if (profile == null || profile.uuid == null) return;
        String renderUrl = "https://crafatar.com/renders/body/" + profile.uuid + "?overlay";
        try {
            bodyPreview.setImage(new Image(renderUrl, true));
        } catch (Exception ignored) {
            // Leave the preview blank if the render service is unreachable.
        }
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
            String message = (ex instanceof IllegalStateException)
                    ? ex.getMessage()
                    : "Couldn't update skin — try again.";
            setSkinStatus(message);
            triggerButton.setDisable(false);
            System.err.println("[ProfileView] Skin update failed: " + ex.getMessage());
        });
    }

    private void setSkinStatus(String text) {
        if (skinStatusLabel != null) skinStatusLabel.setText(text);
    }
}
package gg.velox.launcher.ui.views;

import gg.velox.launcher.social.FriendsClient;
import gg.velox.launcher.social.FriendsClient.Dm;
import gg.velox.launcher.social.FriendsClient.Friend;
import gg.velox.launcher.ui.Animations;
import gg.velox.launcher.ui.Toast;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Friends, presence and 1:1 DMs — a chat client backed by {@link FriendsClient}
 * and the self-hosted relay. Left: friends list with live online/playing dots
 * and an add box. Right: the conversation with the selected friend.
 */
public class FriendsView extends VBox implements FriendsClient.Listener {

    private final FriendsClient client = FriendsClient.shared();
    private final Map<String, List<Dm>> conversations = new LinkedHashMap<>();

    private final VBox friendList = new VBox(6);
    private final VBox requestsBox = new VBox(6);
    private final VBox requestsSection = new VBox(6);
    private final VBox messages = new VBox(6);
    private final ScrollPane messageScroll = new ScrollPane(messages);
    private final TextField dmField = new TextField();
    private final Label chatHeader = new Label("Select a friend");
    private final Label statusDot = new Label("●");
    private final VBox chatPane = new VBox(10);
    private final Label notConfigured = new Label();

    private String selectedUuid;
    private String selectedName;

    public FriendsView() {
        setSpacing(16);
        setPadding(new Insets(24));

        Label title = new Label("Friends");
        title.getStyleClass().add("hero-name");
        statusDot.setStyle("-fx-text-fill: #555; -fx-font-size: 10px;");
        Label statusText = new Label();
        statusText.getStyleClass().add("hero-meta");
        statusText.setId("friends-status-text");
        HBox header = new HBox(10, title, statusDot, statusText);
        header.setAlignment(Pos.CENTER_LEFT);

        // ── Left: add + friends list ─────────────────────────────────────────
        TextField addField = new TextField();
        addField.setPromptText("Add friend by username");
        HBox.setHgrow(addField, Priority.ALWAYS);
        Button addBtn = new Button("Add");
        addBtn.getStyleClass().add("launch-btn");
        Runnable add = () -> {
            String n = addField.getText();
            if (n != null && !n.isBlank()) { client.addFriend(n.trim()); addField.clear(); }
        };
        addBtn.setOnAction(e -> add.run());
        addField.setOnAction(e -> add.run());
        HBox addRow = new HBox(8, addField, addBtn);

        // Pending friend requests (hidden until there are any).
        Label reqHeader = new Label("FRIEND REQUESTS");
        reqHeader.getStyleClass().add("section-label");
        requestsSection.getChildren().addAll(reqHeader, requestsBox);
        requestsSection.setVisible(false);
        requestsSection.setManaged(false);

        Label friendsHeader = new Label("FRIENDS");
        friendsHeader.getStyleClass().add("section-label");

        ScrollPane listScroll = new ScrollPane(friendList);
        listScroll.setFitToWidth(true);
        listScroll.getStyleClass().add("content-scroll");
        VBox.setVgrow(listScroll, Priority.ALWAYS);

        VBox left = new VBox(10, addRow, requestsSection, friendsHeader, listScroll);
        left.setPrefWidth(280);
        left.setMinWidth(280);

        // ── Right: conversation ──────────────────────────────────────────────
        chatHeader.getStyleClass().add("form-title");
        messageScroll.setFitToWidth(true);
        messageScroll.getStyleClass().add("content-scroll");
        VBox.setVgrow(messageScroll, Priority.ALWAYS);
        messages.setPadding(new Insets(4));
        // Keep pinned to the newest message.
        messages.heightProperty().addListener((o, ov, nv) -> messageScroll.setVvalue(1.0));

        dmField.setPromptText("Message…");
        dmField.setDisable(true);
        HBox.setHgrow(dmField, Priority.ALWAYS);
        Button sendBtn = new Button("Send");
        sendBtn.getStyleClass().add("launch-btn");
        sendBtn.setDisable(true);
        Runnable send = () -> {
            String text = dmField.getText();
            if (selectedUuid != null && text != null && !text.isBlank()) {
                client.sendDm(selectedUuid, text.trim());
                dmField.clear();
            }
        };
        sendBtn.setOnAction(e -> send.run());
        dmField.setOnAction(e -> send.run());
        HBox inputRow = new HBox(8, dmField, sendBtn);

        chatPane.getChildren().addAll(chatHeader, messageScroll, inputRow);
        VBox.setVgrow(messageScroll, Priority.ALWAYS);
        HBox.setHgrow(chatPane, Priority.ALWAYS);
        dmField.disableProperty().addListener((o, ov, nv) -> sendBtn.setDisable(nv));

        HBox body = new HBox(20, left, chatPane);
        VBox.setVgrow(body, Priority.ALWAYS);

        notConfigured.getStyleClass().add("hero-meta");
        notConfigured.setWrapText(true);
        notConfigured.setText("No friends server set. Add one in Settings → Friends "
                + "(paste the URL of your Volex Friends server), then restart.");

        getChildren().addAll(header, notConfigured, body);

        client.setListener(this);
        refreshConfiguredState();
        onFriends(client.currentFriends()); // seed from cache
    }

    /** Called when the tab becomes visible / account changes. */
    public void refresh() {
        refreshConfiguredState();
        onFriends(client.currentFriends());
    }

    private void refreshConfiguredState() {
        boolean configured = FriendsClient.isConfigured();
        notConfigured.setVisible(!configured);
        notConfigured.setManaged(!configured);
        updateStatus(client.isConnected());
    }

    private void updateStatus(boolean connected) {
        statusDot.setStyle("-fx-font-size: 10px; -fx-text-fill: "
                + (connected ? "#22c55e" : "#555") + ";");
        Label t = (Label) lookup("#friends-status-text");
        if (t != null) t.setText(!FriendsClient.isConfigured() ? "not set up"
                : connected ? "connected" : "connecting…");
    }

    // ── FriendsClient.Listener (marshalled to the FX thread) ─────────────────

    @Override public void onConnected(boolean connected) {
        Platform.runLater(() -> updateStatus(connected));
    }

    @Override public void onFriends(List<Friend> friends) {
        Platform.runLater(() -> {
            friendList.getChildren().clear();
            List<Friend> sorted = new ArrayList<>(friends);
            sorted.sort((a, b) -> a.online() == b.online()
                    ? a.name().compareToIgnoreCase(b.name())
                    : Boolean.compare(b.online(), a.online()));
            if (sorted.isEmpty()) {
                Label empty = new Label("No friends yet — add one above.");
                empty.getStyleClass().add("hero-meta");
                friendList.getChildren().add(empty);
                return;
            }
            for (Friend f : sorted) friendList.getChildren().add(friendRow(f));
        });
    }

    @Override public void onRequests(List<FriendsClient.Request> requests) {
        Platform.runLater(() -> {
            requestsBox.getChildren().clear();
            boolean any = requests != null && !requests.isEmpty();
            requestsSection.setVisible(any);
            requestsSection.setManaged(any);
            if (any) for (var r : requests) requestsBox.getChildren().add(requestRow(r));
        });
    }

    @Override public void onDm(Dm dm) {
        Platform.runLater(() -> {
            String other = dm.out() ? dm.to() : dm.from();
            conversations.computeIfAbsent(other, k -> new ArrayList<>()).add(dm);
            if (other.equals(selectedUuid)) {
                messages.getChildren().add(bubble(dm));
            } else if (!dm.out()) {
                Toast.show("💬 " + dm.fromName() + ": " + preview(dm.text()));
            }
        });
    }

    @Override public void onInfo(String message) {
        Platform.runLater(() -> Toast.show(message));
    }

    @Override public void onError(String message) {
        Platform.runLater(() -> Toast.error(message));
    }

    // ── Rendering ─────────────────────────────────────────────────────────────

    private HBox friendRow(Friend f) {
        StackPane avatar = avatar(f.uuid(), f.online());

        Label name = new Label(f.name());
        name.getStyleClass().add("inst-name");
        Label sub = new Label(f.online()
                ? ("playing".equals(f.state()) && !f.detail().isBlank()
                        ? "🎮 " + f.detail() : "● Online")
                : "Offline");
        sub.getStyleClass().add("inst-ver");
        if (f.online()) sub.setStyle("-fx-text-fill: #22c55e;");
        VBox text = new VBox(1, name, sub);
        HBox.setHgrow(text, Priority.ALWAYS);

        Button remove = new Button("✕");
        remove.setStyle("-fx-background-color: transparent; -fx-text-fill: #555; "
                + "-fx-border-width: 0; -fx-cursor: hand;");
        javafx.scene.control.Tooltip.install(remove,
                new javafx.scene.control.Tooltip("Remove friend"));
        remove.setOnAction(e -> client.removeFriend(f.uuid()));

        HBox row = new HBox(10, avatar, text, remove);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("instance-card");
        row.setPadding(new Insets(9, 12, 9, 10));
        row.setStyle("-fx-cursor: hand;");
        row.setOnMouseClicked(e -> selectFriend(f));
        if (f.uuid().equals(selectedUuid)) row.getStyleClass().add("instance-card-active");
        return row;
    }

    private HBox requestRow(FriendsClient.Request r) {
        StackPane avatar = avatar(r.uuid(), false);
        Label name = new Label(r.name());
        name.getStyleClass().add("inst-name");
        Label sub = new Label("wants to be friends");
        sub.getStyleClass().add("inst-ver");
        VBox text = new VBox(1, name, sub);
        HBox.setHgrow(text, Priority.ALWAYS);

        Button accept = new Button("✓");
        accept.getStyleClass().add("launch-btn");
        javafx.scene.control.Tooltip.install(accept, new javafx.scene.control.Tooltip("Accept"));
        accept.setOnAction(e -> client.acceptRequest(r.uuid()));

        Button decline = new Button("✕");
        decline.getStyleClass().add("filter-btn");
        javafx.scene.control.Tooltip.install(decline, new javafx.scene.control.Tooltip("Decline"));
        decline.setOnAction(e -> client.declineRequest(r.uuid()));

        HBox row = new HBox(8, avatar, text, accept, decline);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("instance-card");
        row.setPadding(new Insets(9, 10, 9, 10));
        return row;
    }

    /** Minecraft head avatar (Crafatar) with a coloured presence ring. */
    private StackPane avatar(String uuid, boolean online) {
        StackPane wrap = new StackPane();
        wrap.setMinSize(34, 34);
        wrap.setMaxSize(34, 34);
        try {
            javafx.scene.image.ImageView head = new javafx.scene.image.ImageView(
                    new javafx.scene.image.Image(
                            "https://crafatar.com/avatars/" + uuid + "?size=32&overlay",
                            32, 32, true, false, true));
            head.setFitWidth(30);
            head.setFitHeight(30);
            wrap.getChildren().add(head);
        } catch (Exception ignored) {}
        wrap.setStyle("-fx-border-color: " + (online ? "#22c55e" : "#333")
                + "; -fx-border-width: 2px; -fx-border-radius: 6px; -fx-background-radius: 6px;");
        return wrap;
    }

    private void selectFriend(Friend f) {
        selectedUuid = f.uuid();
        selectedName = f.name();
        chatHeader.setText(f.name());
        dmField.setDisable(false);
        messages.getChildren().clear();
        for (Dm dm : conversations.getOrDefault(f.uuid(), List.of()))
            messages.getChildren().add(bubble(dm));
        onFriends(client.currentFriends()); // re-highlight selection
    }

    private HBox bubble(Dm dm) {
        Label text = new Label(dm.text());
        text.setWrapText(true);
        text.setMaxWidth(360);
        text.getStyleClass().add("inst-name");
        VBox box = new VBox(text);
        box.getStyleClass().add(dm.out() ? "instance-card-active" : "instance-card");
        box.setPadding(new Insets(8, 12, 8, 12));
        HBox line = new HBox(box);
        line.setAlignment(dm.out() ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        return line;
    }

    private static String preview(String s) {
        return s.length() <= 40 ? s : s.substring(0, 40) + "…";
    }
}

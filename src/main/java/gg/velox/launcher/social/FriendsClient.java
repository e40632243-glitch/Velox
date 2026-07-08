package gg.velox.launcher.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.util.Http;

import java.net.URI;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

/**
 * WebSocket client for the Volex Friends relay (see {@code friends-server/}).
 *
 * <p><b>Baked-in, public network.</b> The launcher ships with one relay address
 * ({@link #DEFAULT_SERVER_URL}); every copy auto-connects to it using the
 * signed-in Minecraft account, so any player can friend and DM any other with
 * zero setup. A per-user override lives in Settings for testing/self-hosting.
 *
 * <p><b>Why a relay and not a shared database key:</b> the relay only ever
 * delivers your messages to <i>your</i> connection, so no one can read other
 * people's DMs — unlike a baked-in DB key, which would expose everything.
 *
 * <p><b>Identity:</b> on connect the client runs Minecraft's standard
 * {@code join} handshake (the same one multiplayer servers use) so the relay
 * can verify the account via {@code hasJoined} — without the access token ever
 * touching the relay. Offline accounts can't verify and so can't use friends.
 */
public final class FriendsClient {

    /**
     * Baked-in relay address for the public network. The launcher operator sets
     * this once (edit this constant before building, OR deploy and paste the URL
     * into Settings → Friends). Empty = friends dormant until a URL is set.
     */
    public static final String DEFAULT_SERVER_URL = "wss://velox-43nf.onrender.com";

    public record Friend(String uuid, String name, boolean online, String state, String detail) {}
    public record Dm(String from, String fromName, String to, String text, long ts, boolean out) {}
    public record Request(String uuid, String name) {}

    public interface Listener {
        void onConnected(boolean connected);
        void onFriends(List<Friend> friends);
        void onRequests(List<Request> requests);
        void onDm(Dm dm);
        void onInfo(String message);
        void onError(String message);
    }

    private static final FriendsClient SHARED = new FriendsClient();
    public static FriendsClient shared() { return SHARED; }

    private static final Preferences prefs = Preferences.userRoot().node("gg.velox.launcher");

    private final ScheduledExecutorService exec =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "friends-ws");
                t.setDaemon(true);
                return t;
            });

    private volatile WebSocket ws;
    private volatile boolean connected;
    private volatile boolean wantConnection;
    private volatile String uuid, name, accessToken;
    private volatile String lastState = "idle", lastDetail = "";
    private Listener listener;
    private final StringBuilder rxBuffer = new StringBuilder();
    private final List<Friend> friends = new ArrayList<>();

    private FriendsClient() {}

    // ── Configuration ───────────────────────────────────────────────────────────

    /** Baked-in URL wins; otherwise the Settings override. */
    public static String serverUrl() {
        if (!DEFAULT_SERVER_URL.isBlank()) return DEFAULT_SERVER_URL;
        return prefs.get("friends_server_url", "").trim();
    }
    public static void setServerUrl(String url) {
        prefs.put("friends_server_url", url == null ? "" : url.trim());
    }
    public static boolean isConfigured() { return !serverUrl().isBlank(); }
    /** True when the address is compiled in (end users can't/needn't change it). */
    public static boolean isBakedIn() { return !DEFAULT_SERVER_URL.isBlank(); }

    public boolean isConnected() { return connected; }
    public void setListener(Listener l) { this.listener = l; }
    public List<Friend> currentFriends() { synchronized (friends) { return new ArrayList<>(friends); } }

    /** Set identity from the signed-in profile and connect. Needs a real MS token. */
    public void setIdentity(String uuid, String name, String accessToken) {
        this.uuid = uuid;
        this.name = name;
        this.accessToken = accessToken;
        if (isConfigured() && uuid != null) start();
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    public void start() {
        wantConnection = true;
        exec.execute(this::openSocket);
    }

    public void stop() {
        wantConnection = false;
        WebSocket w = ws;
        if (w != null) w.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
        ws = null;
        connected = false;
    }

    public void reconnect() {
        exec.execute(() -> {
            WebSocket w = ws;
            if (w != null) try { w.abort(); } catch (Exception ignored) {}
            ws = null;
            connected = false;
            if (isConfigured() && uuid != null) { wantConnection = true; openSocket(); }
        });
    }

    private void openSocket() {
        if (!wantConnection || !isConfigured() || uuid == null) return;
        try {
            Http.client().newWebSocketBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(10))
                .buildAsync(URI.create(serverUrl()), new WsListener())
                .whenComplete((socket, err) -> { if (err != null) scheduleReconnect(); });
        } catch (Exception e) {
            scheduleReconnect();
        }
    }

    private void scheduleReconnect() {
        connected = false;
        notifyConnected(false);
        if (wantConnection) exec.schedule(this::openSocket, 8, TimeUnit.SECONDS);
    }

    // ── Outgoing ────────────────────────────────────────────────────────────────

    public void addFriend(String username)  { send(msg("add").putStr("name", username)); }
    public void acceptRequest(String uuid)  { send(msg("accept").putStr("uuid", uuid)); }
    public void declineRequest(String uuid) { send(msg("decline").putStr("uuid", uuid)); }
    public void removeFriend(String uuid)    { send(msg("remove").putStr("uuid", uuid)); }
    public void sendDm(String to, String text) {
        send(msg("dm").putStr("to", to).putStr("text", text));
    }

    public void setPresence(String state, String detail) {
        lastState = state;
        lastDetail = detail == null ? "" : detail;
        send(msg("presence").putStr("state", lastState).putStr("detail", lastDetail));
    }

    private void send(Msg m) {
        exec.execute(() -> {
            WebSocket w = ws;
            if (w != null && connected) {
                try { w.sendText(m.obj.toString(), true); } catch (Exception ignored) {}
            }
        });
    }

    // ── Minecraft join handshake — proves account ownership without leaking the
    //    token to the relay (relay confirms via sessionserver hasJoined). ────────
    private String joinAndGetServerId() {
        if (accessToken == null || accessToken.isBlank()
                || accessToken.equals("offline-token") || accessToken.equals("dev-fake-token"))
            return null; // offline/dev — can't verify
        try {
            String serverId = UUID.randomUUID().toString().replace("-", "")
                    + UUID.randomUUID().toString().replace("-", "");
            JsonObject body = new JsonObject();
            body.addProperty("accessToken", accessToken);
            body.addProperty("selectedProfile", uuid.replace("-", ""));
            body.addProperty("serverId", serverId);
            HttpResponse<String> res = Http.client().send(
                    Http.request("https://sessionserver.mojang.com/session/minecraft/join")
                            .header("Content-Type", "application/json")
                            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body.toString()))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            return res.statusCode() / 100 == 2 ? serverId : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ── Incoming ────────────────────────────────────────────────────────────────

    private final class WsListener implements WebSocket.Listener {
        @Override public void onOpen(WebSocket webSocket) {
            ws = webSocket;
            connected = true;
            webSocket.request(1);
            // Do the (blocking) join handshake off the callback, then say hello.
            exec.execute(() -> {
                String serverId = joinAndGetServerId();
                JsonObject hello = new JsonObject();
                hello.addProperty("t", "hello");
                hello.addProperty("uuid", uuid);
                hello.addProperty("name", name);
                hello.addProperty("state", lastState);
                hello.addProperty("detail", lastDetail);
                if (serverId != null) hello.addProperty("serverId", serverId);
                try { webSocket.sendText(hello.toString(), true); } catch (Exception ignored) {}
                notifyConnected(true);
            });
        }

        @Override public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            rxBuffer.append(data);
            if (last) {
                String full = rxBuffer.toString();
                rxBuffer.setLength(0);
                try { handle(JsonParser.parseString(full).getAsJsonObject()); } catch (Exception ignored) {}
            }
            webSocket.request(1);
            return null;
        }

        @Override public CompletionStage<?> onClose(WebSocket webSocket, int code, String reason) {
            scheduleReconnect();
            return null;
        }

        @Override public void onError(WebSocket webSocket, Throwable error) {
            scheduleReconnect();
        }
    }

    private void handle(JsonObject m) {
        String t = m.has("t") ? m.get("t").getAsString() : "";
        switch (t) {
            case "friends" -> {
                List<Friend> list = new ArrayList<>();
                JsonArray arr = m.getAsJsonArray("friends");
                for (int i = 0; i < arr.size(); i++) {
                    JsonObject f = arr.get(i).getAsJsonObject();
                    list.add(new Friend(str(f, "uuid"), str(f, "name"),
                            f.has("online") && f.get("online").getAsBoolean(),
                            str(f, "state"), str(f, "detail")));
                }
                synchronized (friends) { friends.clear(); friends.addAll(list); }
                if (listener != null) listener.onFriends(list);
            }
            case "presence" -> {
                String u = str(m, "uuid");
                synchronized (friends) {
                    for (int i = 0; i < friends.size(); i++) {
                        if (friends.get(i).uuid().equals(u)) {
                            friends.set(i, new Friend(u, str(m, "name"),
                                    m.has("online") && m.get("online").getAsBoolean(),
                                    str(m, "state"), str(m, "detail")));
                        }
                    }
                }
                if (listener != null) listener.onFriends(currentFriends());
            }
            case "requests" -> {
                List<Request> reqs = new ArrayList<>();
                JsonArray arr = m.getAsJsonArray("requests");
                for (int i = 0; i < arr.size(); i++) {
                    JsonObject r = arr.get(i).getAsJsonObject();
                    reqs.add(new Request(str(r, "uuid"), str(r, "name")));
                }
                if (listener != null) listener.onRequests(reqs);
            }
            case "dm" -> {
                if (listener != null)
                    listener.onDm(new Dm(str(m, "from"), str(m, "fromName"), str(m, "to"),
                            str(m, "text"), m.has("ts") ? m.get("ts").getAsLong() : 0,
                            m.has("out") && m.get("out").getAsBoolean()));
            }
            case "info"  -> { if (listener != null) listener.onInfo(str(m, "message")); }
            case "error" -> { if (listener != null) listener.onError(str(m, "message")); }
            default -> { /* hello_ok etc. */ }
        }
    }

    private void notifyConnected(boolean c) { if (listener != null) listener.onConnected(c); }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static Msg msg(String type) { return new Msg(type); }
    private static final class Msg {
        final JsonObject obj = new JsonObject();
        Msg(String type) { obj.addProperty("t", type); }
        Msg putStr(String k, String v) { obj.addProperty(k, v); return this; }
    }
}

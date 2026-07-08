package gg.velox.launcher.util;

import com.google.gson.JsonObject;

import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public class DiscordRPC {

    private static final long CLIENT_ID = 1520784685549092944L;
    private static final AtomicBoolean connected = new AtomicBoolean(false);
    private static final AtomicBoolean running = new AtomicBoolean(false);
    // While the game is running, launcher navigation (idle/browsing) must not
    // clobber the "Playing ..." presence.
    private static final AtomicBoolean playing = new AtomicBoolean(false);
    private static RandomAccessFile pipe;
    private static final long startTime = System.currentTimeMillis() / 1000L;

    public static void start() {
        Thread connectThread = new Thread(() -> {
            try {
                connect();
            } catch (Exception e) {
                System.err.println("[Discord RPC] Startup error: " + e.getMessage());
            }
        }, "discord-rpc-connect");
        connectThread.setDaemon(true);
        connectThread.start();
    }

    private static void connect() {
        // Try all 10 Discord pipe slots
        for (int i = 0; i <= 9; i++) {
            try {
                pipe = new RandomAccessFile("\\\\.\\pipe\\discord-ipc-" + i, "rw");
                System.out.println("[Discord RPC] Found pipe at discord-ipc-" + i);
                break;
            } catch (Exception ignored) {}
        }

        if (pipe == null) {
            System.err.println("[Discord RPC] Discord pipe not found — is Discord running?");
            return;
        }

        try {
            running.set(true);

            // Handshake
            sendPacket(0, "{\"v\":1,\"client_id\":\"" + CLIENT_ID + "\"}");

            // Read handshake response (blocking but on background thread)
            readPacket();
            connected.set(true);
            System.out.println("[Discord RPC] Connected!");

            // Start background read loop — keeps connection alive
            Thread readThread = new Thread(() -> {
                while (running.get()) {
                    try {
                        readPacket(); // Discord sends pings we need to drain
                    } catch (Exception e) {
                        if (running.get()) {
                            System.err.println("[Discord RPC] Disconnected: " + e.getMessage());
                        }
                        connected.set(false);
                        running.set(false);
                        break;
                    }
                }
            }, "discord-rpc-read");
            readThread.setDaemon(true); // won't block JVM shutdown
            readThread.start();

            setIdle();

        } catch (Exception e) {
            System.err.println("[Discord RPC] Connection failed: " + e.getMessage());
            connected.set(false);
            running.set(false);
            try { if (pipe != null) pipe.close(); } catch (Exception ignored) {}
            pipe = null;
        }
    }

    public static void setIdle() {
        if (playing.get()) return;
        updatePresence("In the launcher", "Browsing Volex");
    }

    public static void setLaunching(String instanceName) {
        updatePresence("Launching " + instanceName, "Starting up...");
    }

    public static void setPlaying(String instanceName, String mcVersion, String modLoader) {
        playing.set(true);
        updatePresence("Playing " + instanceName,
                mcVersion + " · " + capitalize(modLoader));
    }

    /** Call when the game process exits — re-enables idle/browsing updates. */
    public static void setGameEnded() {
        playing.set(false);
        setIdle();
    }

    public static void setBrowsingModrinth() {
        if (playing.get()) return;
        updatePresence("Browsing Modrinth", "Looking for modpacks");
    }

    public static void stop() {
        running.set(false);
        connected.set(false);
        RandomAccessFile p = pipe;
        pipe = null;
        if (p != null) {
            // close() can block forever: the read loop is parked inside a native
            // ReadFile on the same descriptor, and closing it from this thread
            // deadlocks on Windows. Hand it to a daemon thread — stop() is on
            // the FX thread during shutdown, and hanging here leaves a zombie
            // JVM after every launcher close while Discord is running.
            Thread closer = new Thread(() -> {
                try { p.close(); } catch (Exception ignored) {}
            }, "discord-rpc-close");
            closer.setDaemon(true);
            closer.start();
        }
    }

    /**
     * Single-threaded so presence packets are written in call order — a fresh
     * thread per update could deliver "In the launcher" before "Playing X",
     * leaving Discord stuck on a stale status after a fast game crash.
     */
    private static final java.util.concurrent.ExecutorService PRESENCE_EXEC =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "discord-rpc-update");
                t.setDaemon(true);
                return t;
            });

    private static void updatePresence(String details, String state) {
        if (!connected.get() || pipe == null) return;

        PRESENCE_EXEC.submit(() -> {
            try {
                JsonObject activity = new JsonObject();
                activity.addProperty("details", details);
                activity.addProperty("state", state);

                JsonObject timestamps = new JsonObject();
                timestamps.addProperty("start", startTime);
                activity.add("timestamps", timestamps);

                JsonObject assets = new JsonObject();
                assets.addProperty("large_image", "volex_logo");
                assets.addProperty("large_text", "Volex Launcher");
                activity.add("assets", assets);

                JsonObject args = new JsonObject();
                args.addProperty("pid", (int) ProcessHandle.current().pid());
                args.add("activity", activity);

                JsonObject payload = new JsonObject();
                payload.addProperty("cmd", "SET_ACTIVITY");
                payload.addProperty("nonce", UUID.randomUUID().toString());
                payload.add("args", args);

                sendPacket(1, payload.toString());
            } catch (Exception e) {
                System.err.println("[Discord RPC] Presence update failed: " + e.getMessage());
                connected.set(false);
            }
        });
    }

    private static synchronized void sendPacket(int op, String json) throws Exception {
        byte[] data = json.getBytes("UTF-8");
        ByteBuffer buf = ByteBuffer.allocate(8 + data.length)
                .order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(op);
        buf.putInt(data.length);
        buf.put(data);
        pipe.write(buf.array());
    }

    private static String readPacket() throws Exception {
        byte[] header = new byte[8];
        pipe.readFully(header);
        ByteBuffer buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        buf.getInt(); // op
        int length = buf.getInt();
        byte[] data = new byte[length];
        pipe.readFully(data);
        return new String(data, "UTF-8");
    }

    private static String capitalize(String s) {
        if (s == null || s.isBlank()) return s;
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }
}
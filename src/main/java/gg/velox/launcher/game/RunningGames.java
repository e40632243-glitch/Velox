package gg.velox.launcher.game;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide registry of instances that are currently running. One source of
 * truth so any view can ask "is this running?" (double-launch guard), stop a
 * game, and the sidebar can show a live "playing" indicator.
 */
public final class RunningGames {

    private static final Map<String, Process> RUNNING = new ConcurrentHashMap<>();
    private static final Map<String, String> NAMES = new ConcurrentHashMap<>();
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    private RunningGames() {}

    public static void register(String instanceId, String name, Process process) {
        RUNNING.put(instanceId, process);
        NAMES.put(instanceId, name == null ? instanceId : name);
        notifyListeners();
    }

    public static void unregister(String instanceId) {
        RUNNING.remove(instanceId);
        NAMES.remove(instanceId);
        notifyListeners();
    }

    public static boolean isRunning(String instanceId) {
        return RUNNING.containsKey(instanceId);
    }

    public static int count() {
        return RUNNING.size();
    }

    /** Ask the game process to close; the launcher's onExit handler unregisters. */
    public static void stop(String instanceId) {
        Process p = RUNNING.get(instanceId);
        if (p != null) p.destroy();
    }

    public static java.util.Map<String, String> names() {
        return new java.util.HashMap<>(NAMES);
    }

    /** Register a callback fired (on the caller's thread) whenever the set changes. */
    public static void addListener(Runnable r) {
        LISTENERS.add(r);
    }

    private static void notifyListeners() {
        for (Runnable r : LISTENERS) {
            try { r.run(); } catch (Exception ignored) {}
        }
    }
}

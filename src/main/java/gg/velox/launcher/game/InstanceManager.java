package gg.velox.launcher.game;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Owns the list of instances persisted to {@code ~/.velox/instances.json}.
 *
 * <p>This is now a <b>single shared instance</b>. Previously every view
 * ({@code HomeView}, {@code InstancesView}, {@code ServersView},
 * {@code ModrinthView}) created its own manager, each with its own in-memory
 * copy. Because they all wrote the same file, a save from one clobbered the
 * others (last-writer-wins), and the UI needed manual {@code reload()} calls to
 * paper over it. One shared, synchronized owner removes that whole class of
 * lost-write bugs. Writes are also atomic (temp file + move) so a crash mid-save
 * can't truncate the list.
 */
public class InstanceManager {

    private static final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DATA_DIR = Paths.get(System.getProperty("user.home"), ".velox");
    private static final Path INSTANCES_FILE = DATA_DIR.resolve("instances.json");

    private static final InstanceManager SHARED = new InstanceManager();

    private final List<Instance> instances = new ArrayList<>();

    private InstanceManager() {
        load();
    }

    /** The one manager everything should use. */
    public static InstanceManager shared() {
        return SHARED;
    }

    /** Snapshot copy — safe to iterate on the UI thread while installs mutate the list. */
    public synchronized List<Instance> getInstances() {
        return new ArrayList<>(instances);
    }

    public synchronized Instance addInstance(Instance instance) {
        instances.removeIf(i -> i.id.equals(instance.id));
        instances.add(instance);
        save();
        return instance;
    }

    public synchronized void removeInstance(String id) {
        instances.removeIf(i -> i.id.equals(id));
        save();
    }

    /** Replace an instance in place (keeps list order, unlike add-remove). */
    public synchronized void updateInstance(Instance instance) {
        for (int i = 0; i < instances.size(); i++) {
            if (instances.get(i).id.equals(instance.id)) {
                instances.set(i, instance);
                save();
                return;
            }
        }
        addInstance(instance);
    }

    /**
     * Reorder the persisted list to match {@code idOrder}. Ids not present are
     * ignored; instances missing from the list are left in their old relative
     * position at the end, so a stale/partial order can't drop instances.
     */
    public synchronized void reorder(List<String> idOrder) {
        List<Instance> reordered = new ArrayList<>(instances.size());
        for (String id : idOrder)
            instances.stream().filter(i -> i.id.equals(id)).findFirst()
                    .ifPresent(reordered::add);
        for (Instance i : instances)
            if (reordered.stream().noneMatch(r -> r.id.equals(i.id))) reordered.add(i);
        instances.clear();
        instances.addAll(reordered);
        save();
    }

    /** Record that an instance was just launched. */
    public synchronized void touchLastPlayed(String id) {
        for (Instance i : instances) {
            if (i.id.equals(id)) {
                i.lastPlayed = System.currentTimeMillis();
                save();
                return;
            }
        }
    }

    /** Add a finished session's duration to the instance's total playtime. */
    public synchronized void addPlaytime(String id, long ms) {
        if (ms <= 0) return;
        for (Instance i : instances) {
            if (i.id.equals(id)) {
                i.playtimeMs += ms;
                save();
                return;
            }
        }
    }

    /** Re-read from disk. Rarely needed now that there is a single owner. */
    public synchronized void reload() {
        load();
    }

    private void load() {
        try {
            if (Files.exists(INSTANCES_FILE)) {
                String json = Files.readString(INSTANCES_FILE);
                Type listType = new TypeToken<List<Instance>>(){}.getType();
                List<Instance> loaded = gson.fromJson(json, listType);
                instances.clear();
                if (loaded != null) instances.addAll(loaded);
            }
        } catch (IOException | RuntimeException e) {
            // RuntimeException matters: a JsonSyntaxException escaping the static
            // initializer would brick the app permanently (ExceptionInInitializerError
            // on every InstanceManager.shared() call). Back the file up instead.
            System.err.println("Failed to load instances: " + e.getMessage());
            try {
                if (Files.exists(INSTANCES_FILE)) {
                    Files.copy(INSTANCES_FILE, INSTANCES_FILE.resolveSibling("instances.json.corrupt"),
                            StandardCopyOption.REPLACE_EXISTING);
                    System.err.println("Backed up unreadable instances.json to instances.json.corrupt");
                }
            } catch (IOException ignored) {}
        }
    }

    private void save() {
        try {
            Files.createDirectories(DATA_DIR);
            Path tmp = INSTANCES_FILE.resolveSibling("instances.json.tmp");
            Files.writeString(tmp, gson.toJson(instances));
            Files.move(tmp, INSTANCES_FILE,
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            System.err.println("Failed to save instances: " + e.getMessage());
        }
    }
}

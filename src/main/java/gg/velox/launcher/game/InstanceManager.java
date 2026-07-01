package gg.velox.launcher.game;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

public class InstanceManager {

    private static final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DATA_DIR = Paths.get(System.getProperty("user.home"), ".velox");
    private static final Path INSTANCES_FILE = DATA_DIR.resolve("instances.json");

    private List<Instance> instances = new ArrayList<>();

    public InstanceManager() {
        load();
    }

    public List<Instance> getInstances() {
        return instances;
    }

    public Instance addInstance(Instance instance) {
        // Avoid duplicates if somehow called twice for same id
        instances.removeIf(i -> i.id.equals(instance.id));
        instances.add(instance);
        save();
        return instance;
    }

    public void removeInstance(String id) {
        instances.removeIf(i -> i.id.equals(id));
        save();
    }

    // Re-reads from disk — call this before refreshing the UI
    // so installs from ModrinthView (which has its own InstanceManager instance) show up
    public void reload() {
        load();
    }

    private void load() {
        try {
            if (Files.exists(INSTANCES_FILE)) {
                String json = Files.readString(INSTANCES_FILE);
                Type listType = new TypeToken<List<Instance>>(){}.getType();
                List<Instance> loaded = gson.fromJson(json, listType);
                if (loaded != null) instances = loaded;
            }
        } catch (IOException e) {
            System.err.println("Failed to load instances: " + e.getMessage());
        }
    }

    private void save() {
        try {
            Files.createDirectories(DATA_DIR);
            Files.writeString(INSTANCES_FILE, gson.toJson(instances));
        } catch (IOException e) {
            System.err.println("Failed to save instances: " + e.getMessage());
        }
    }
}
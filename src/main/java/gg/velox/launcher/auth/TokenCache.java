package gg.velox.launcher.auth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class TokenCache {

    private static final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CACHE_FILE =
            Paths.get(System.getProperty("user.home"), ".velox", "token.json");

    public static void save(MinecraftProfile profile) {
        try {
            Files.createDirectories(CACHE_FILE.getParent());
            Files.writeString(CACHE_FILE, gson.toJson(profile));
        } catch (IOException e) {
            System.err.println("[TokenCache] Failed to save: " + e.getMessage());
        }
    }

    public static MinecraftProfile load() {
        try {
            if (Files.exists(CACHE_FILE)) {
                return gson.fromJson(Files.readString(CACHE_FILE), MinecraftProfile.class);
            }
        } catch (IOException e) {
            System.err.println("[TokenCache] Failed to load: " + e.getMessage());
        }
        return null;
    }

    public static void clear() {
        try {
            Files.deleteIfExists(CACHE_FILE);
        } catch (IOException e) {
            System.err.println("[TokenCache] Failed to clear: " + e.getMessage());
        }
    }
}
package gg.velox.launcher.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

public class VersionManifest {

    private static final String MANIFEST_URL =
            "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private final HttpClient http = HttpClient.newHttpClient();

    public static class VersionEntry {
        public String id;
        public String type;

        public VersionEntry(String id, String type) {
            this.id = id;
            this.type = type;
        }

        @Override
        public String toString() { return id; }
    }

    public List<VersionEntry> fetchReleaseVersions() throws IOException, InterruptedException {
        List<VersionEntry> result = new ArrayList<>();
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(MANIFEST_URL)).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
        JsonArray versions = root.getAsJsonArray("versions");
        for (int i = 0; i < versions.size(); i++) {
            JsonObject v = versions.get(i).getAsJsonObject();
            if (v.get("type").getAsString().equals("release")) {
                result.add(new VersionEntry(v.get("id").getAsString(), "release"));
            }
        }
        return result;
    }

    // Static version used by GameLauncher
    public static String resolveVersionJsonUrl(String mcVersion)
            throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(MANIFEST_URL)).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
        JsonArray versions = root.getAsJsonArray("versions");
        for (int i = 0; i < versions.size(); i++) {
            JsonObject v = versions.get(i).getAsJsonObject();
            if (v.get("id").getAsString().equals(mcVersion)) {
                return v.get("url").getAsString();
            }
        }
        throw new RuntimeException("Version not found: " + mcVersion);
    }
}
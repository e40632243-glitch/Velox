package gg.velox.launcher.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.util.Http;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class VersionManifest {

    private static final String MANIFEST_URL =
            "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    // Memoized for the session. The old code fetched (and re-parsed) the full
    // ~1 MB manifest on every launch AND every "add instance" dialog open; now
    // it's fetched at most once.
    private static volatile JsonObject cachedManifest;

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

    private static JsonObject manifest() throws IOException, InterruptedException {
        JsonObject m = cachedManifest;
        if (m == null) {
            synchronized (VersionManifest.class) {
                if (cachedManifest == null)
                    cachedManifest = JsonParser.parseString(Http.getString(MANIFEST_URL)).getAsJsonObject();
                m = cachedManifest;
            }
        }
        return m;
    }

    public List<VersionEntry> fetchReleaseVersions() throws IOException, InterruptedException {
        List<VersionEntry> result = new ArrayList<>();
        JsonArray versions = manifest().getAsJsonArray("versions");
        for (int i = 0; i < versions.size(); i++) {
            JsonObject v = versions.get(i).getAsJsonObject();
            if (v.get("type").getAsString().equals("release"))
                result.add(new VersionEntry(v.get("id").getAsString(), "release"));
        }
        return result;
    }

    // Static version used by GameLauncher
    public static String resolveVersionJsonUrl(String mcVersion)
            throws IOException, InterruptedException {
        JsonArray versions = manifest().getAsJsonArray("versions");
        for (int i = 0; i < versions.size(); i++) {
            JsonObject v = versions.get(i).getAsJsonObject();
            if (v.get("id").getAsString().equals(mcVersion))
                return v.get("url").getAsString();
        }
        throw new RuntimeException("Version not found: " + mcVersion);
    }
}

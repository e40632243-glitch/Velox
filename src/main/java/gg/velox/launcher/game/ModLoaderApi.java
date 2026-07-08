package gg.velox.launcher.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.util.Http;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ModLoaderApi {

    private static final Pattern VERSION_TAG = Pattern.compile("<version>([^<]+)</version>");

    public List<String> fetchFabricLoaderVersions() throws IOException, InterruptedException {
        List<String> result = new ArrayList<>();
        JsonArray arr = getJsonArray("https://meta.fabricmc.net/v2/versions/loader");
        for (int i = 0; i < arr.size(); i++)
            result.add(arr.get(i).getAsJsonObject().get("version").getAsString());
        return result;
    }

    public List<String> fetchQuiltLoaderVersions() throws IOException, InterruptedException {
        List<String> result = new ArrayList<>();
        JsonArray arr = getJsonArray("https://meta.quiltmc.org/v3/versions/loader");
        for (int i = 0; i < arr.size(); i++)
            result.add(arr.get(i).getAsJsonObject().get("version").getAsString());
        return result;
    }

    /**
     * All Forge builds for a Minecraft version, newest first, with the
     * promoted "recommended" build moved to the front when one exists.
     * <p>
     * Note: {@code promotions_slim.json} is served from
     * {@code files.minecraftforge.net} — the same path on
     * {@code maven.minecraftforge.net} 404s.
     */
    public List<String> fetchForgeVersions(String mcVersion) throws IOException, InterruptedException {
        String xml = Http.getString(
                "https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml");
        List<String> builds = new ArrayList<>();
        String prefix = mcVersion + "-";
        Matcher m = VERSION_TAG.matcher(xml);
        while (m.find()) {
            String v = m.group(1);
            if (v.startsWith(prefix)) builds.add(v.substring(prefix.length()));
        }
        Collections.reverse(builds); // metadata is oldest→newest

        // Best-effort: float the promoted recommended build to the top.
        try {
            JsonObject root = getJsonObject(
                    "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json");
            JsonObject promos = root.getAsJsonObject("promos");
            if (promos != null && promos.has(mcVersion + "-recommended")) {
                String rec = promos.get(mcVersion + "-recommended").getAsString();
                if (builds.remove(rec)) builds.add(0, rec);
            }
        } catch (Exception ignored) {
            // promos endpoint down — newest-first list is still fully usable
        }
        return builds;
    }

    /**
     * All NeoForge builds for a Minecraft version, newest first, stable builds
     * before betas. NeoForge numbering mirrors MC: 21.1.x targets 1.21.1,
     * 20.4.x targets 1.20.4, etc.
     */
    public List<String> fetchNeoForgeVersions(String mcVersion) throws IOException, InterruptedException {
        String[] parts = mcVersion.split("\\.");
        if (parts.length < 2) return List.of();
        String prefix = parts[1] + "." + (parts.length > 2 ? parts[2] : "0") + ".";

        String xml = Http.getString(
                "https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml");
        List<String> stable = new ArrayList<>(), beta = new ArrayList<>();
        Matcher m = VERSION_TAG.matcher(xml);
        while (m.find()) {
            String v = m.group(1);
            if (!v.startsWith(prefix)) continue;
            (v.contains("beta") ? beta : stable).add(v);
        }
        Collections.reverse(stable);
        Collections.reverse(beta);
        stable.addAll(beta);
        return stable;
    }

    private JsonArray getJsonArray(String url) throws IOException, InterruptedException {
        return JsonParser.parseString(Http.getString(url)).getAsJsonArray();
    }

    private JsonObject getJsonObject(String url) throws IOException, InterruptedException {
        return JsonParser.parseString(Http.getString(url)).getAsJsonObject();
    }
}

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

public class ModLoaderApi {

    private final HttpClient http = HttpClient.newHttpClient();

    public List<String> fetchFabricLoaderVersions() throws IOException, InterruptedException {
        List<String> result = new ArrayList<>();
        JsonArray arr = getJsonArray("https://meta.fabricmc.net/v2/versions/loader");
        for (int i = 0; i < arr.size(); i++) {
            result.add(arr.get(i).getAsJsonObject().get("version").getAsString());
        }
        return result;
    }

    public List<String> fetchQuiltLoaderVersions() throws IOException, InterruptedException {
        List<String> result = new ArrayList<>();
        JsonArray arr = getJsonArray("https://meta.quiltmc.org/v3/versions/loader");
        for (int i = 0; i < arr.size(); i++) {
            result.add(arr.get(i).getAsJsonObject().get("version").getAsString());
        }
        return result;
    }

    // Returns the recommended/latest Forge build for a given MC version, or null if none exists
    public String fetchForgeRecommended(String mcVersion) throws IOException, InterruptedException {
        JsonObject root = getJsonObject("https://maven.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json");
        JsonObject promos = root.getAsJsonObject("promos");

        String recommendedKey = mcVersion + "-recommended";
        String latestKey = mcVersion + "-latest";

        if (promos.has(recommendedKey)) return promos.get(recommendedKey).getAsString();
        if (promos.has(latestKey)) return promos.get(latestKey).getAsString();
        return null;
    }

    private JsonArray getJsonArray(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url)).GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        return JsonParser.parseString(response.body()).getAsJsonArray();
    }

    private JsonObject getJsonObject(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url)).GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }
}
package gg.velox.launcher.auth;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.util.Http;

import java.io.File;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

/**
 * Applies a skin to the currently signed-in Minecraft profile via the
 * Minecraft Services API. Supports setting a skin from a hosted URL or
 * by uploading a local PNG file directly.
 */
public class SkinService {

    private static final String SKINS_ENDPOINT = "https://api.minecraftservices.com/minecraft/profile/skins";

    /**
     * Sets the active skin from a publicly reachable URL.
     *
     * @param accessToken the Minecraft access token (profile.minecraftAccessToken)
     * @param skinUrl     a direct URL to a 64x64 skin PNG
     * @param slim        true for the slim ("Alex") arm model, false for classic ("Steve")
     * @return the new skin URL reported back by Mojang, or null if the response didn't include one
     */
    public String applyFromUrl(String accessToken, String skinUrl, boolean slim)
            throws IOException, InterruptedException {

        // Users paste URLs with surrounding quotes/whitespace surprisingly often;
        // strip them, then let Gson handle JSON escaping properly.
        String cleaned = skinUrl.trim().replaceAll("^[\"']+|[\"']+$", "");
        JsonObject payload = new JsonObject();
        payload.addProperty("variant", slim ? "slim" : "classic");
        payload.addProperty("url", cleaned);
        String body = payload.toString();

        HttpRequest req = Http.request(SKINS_ENDPOINT)
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> res = Http.client().send(req, HttpResponse.BodyHandlers.ofString());
        return extractSkinUrl(res, "applyFromUrl");
    }

    /**
     * Uploads a local PNG file and sets it as the active skin.
     *
     * @param accessToken the Minecraft access token (profile.minecraftAccessToken)
     * @param file        a local 64x64 skin PNG
     * @param slim        true for the slim ("Alex") arm model, false for classic ("Steve")
     * @return the new skin URL reported back by Mojang, or null if the response didn't include one
     */
    public String applyFromFile(String accessToken, File file, boolean slim)
            throws IOException, InterruptedException {

        String variant = slim ? "slim" : "classic";
        String boundary = "VolexBoundary" + UUID.randomUUID();
        byte[] fileBytes = Files.readAllBytes(file.toPath());

        byte[] multipartBody = buildMultipartBody(boundary, variant, file.getName(), fileBytes);

        HttpRequest req = Http.request(SKINS_ENDPOINT)
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                .build();

        HttpResponse<String> res = Http.client().send(req, HttpResponse.BodyHandlers.ofString());
        return extractSkinUrl(res, "applyFromFile");
    }

    private byte[] buildMultipartBody(String boundary, String variant, String fileName, byte[] fileBytes) {
        String prefix =
                "--" + boundary + "\r\n" +
                        "Content-Disposition: form-data; name=\"variant\"\r\n\r\n" +
                        variant + "\r\n" +
                        "--" + boundary + "\r\n" +
                        "Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n" +
                        "Content-Type: image/png\r\n\r\n";

        String suffix = "\r\n--" + boundary + "--\r\n";

        byte[] prefixBytes = prefix.getBytes(StandardCharsets.UTF_8);
        byte[] suffixBytes = suffix.getBytes(StandardCharsets.UTF_8);

        byte[] result = new byte[prefixBytes.length + fileBytes.length + suffixBytes.length];
        System.arraycopy(prefixBytes, 0, result, 0, prefixBytes.length);
        System.arraycopy(fileBytes, 0, result, prefixBytes.length, fileBytes.length);
        System.arraycopy(suffixBytes, 0, result, prefixBytes.length + fileBytes.length, suffixBytes.length);
        return result;
    }

    private String extractSkinUrl(HttpResponse<String> res, String callerLabel) throws IOException {
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IOException("[SkinService] " + callerLabel + " failed ("
                    + res.statusCode() + "): " + res.body());
        }

        JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
        if (!json.has("skins")) return null;

        JsonArray skins = json.getAsJsonArray("skins");
        for (int i = 0; i < skins.size(); i++) {
            JsonObject skin = skins.get(i).getAsJsonObject();
            if (skin.has("state") && skin.get("state").getAsString().equalsIgnoreCase("ACTIVE")
                    && skin.has("url")) {
                return skin.get("url").getAsString();
            }
        }
        return null;
    }
}

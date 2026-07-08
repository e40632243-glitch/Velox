package gg.velox.launcher.auth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.util.Http;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Looks up any Minecraft player's public skin by username, via Mojang's public
 * APIs (no auth needed). Powers the "steal a skin" feature — resolve the URL
 * here, then apply it to the signed-in account with {@link SkinService}.
 */
public final class SkinLookup {

    /** A resolved player skin: the texture URL and whether it's the slim model. */
    public record PlayerSkin(String username, String uuid, String skinUrl, boolean slim) {}

    private SkinLookup() {}

    public static PlayerSkin byUsername(String username)
            throws IOException, InterruptedException {
        String clean = username == null ? "" : username.trim();
        if (!clean.matches("\\w{1,16}"))
            throw new IOException("\"" + username + "\" isn't a valid Minecraft username.");

        // 1) username -> UUID
        HttpResponse<String> idRes = Http.client().send(
                Http.request("https://api.mojang.com/users/profiles/minecraft/" + clean)
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (idRes.statusCode() == 404 || idRes.body() == null || idRes.body().isBlank())
            throw new IOException("No Minecraft player named \"" + clean + "\".");
        if (idRes.statusCode() / 100 != 2)
            throw new IOException("Mojang lookup failed (HTTP " + idRes.statusCode() + ").");
        JsonObject idJson = JsonParser.parseString(idRes.body()).getAsJsonObject();
        String uuid = idJson.get("id").getAsString();
        String name = idJson.has("name") ? idJson.get("name").getAsString() : clean;

        // 2) UUID -> profile with base64 texture blob
        JsonObject profile = JsonParser.parseString(Http.getString(
                "https://sessionserver.mojang.com/session/minecraft/profile/" + uuid))
                .getAsJsonObject();
        String base64 = null;
        for (var el : profile.getAsJsonArray("properties")) {
            JsonObject prop = el.getAsJsonObject();
            if ("textures".equals(prop.get("name").getAsString())) {
                base64 = prop.get("value").getAsString();
                break;
            }
        }
        if (base64 == null) throw new IOException("\"" + name + "\" has no skin data.");

        // 3) decode -> texture URL + model
        JsonObject textures = JsonParser.parseString(
                new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonObject("textures");
        if (textures == null || !textures.has("SKIN"))
            throw new IOException("\"" + name + "\" uses a default skin — nothing to copy.");

        JsonObject skin = textures.getAsJsonObject("SKIN");
        String url = skin.get("url").getAsString();
        boolean slim = skin.has("metadata")
                && "slim".equalsIgnoreCase(
                        skin.getAsJsonObject("metadata").get("model").getAsString());
        return new PlayerSkin(name, uuid, url, slim);
    }
}

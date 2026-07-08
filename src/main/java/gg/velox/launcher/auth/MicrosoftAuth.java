package gg.velox.launcher.auth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import gg.velox.launcher.util.Http;

import java.awt.Desktop;
import java.io.IOException;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

public class MicrosoftAuth {

    private static final String CLIENT_ID = "109197a2-bfef-4983-ba1b-437543e3ce62";
    private static final int PREFERRED_PORT = 8080;

    // Full browser login flow
    public CompletableFuture<MinecraftProfile> login() {
        CompletableFuture<MinecraftProfile> result = new CompletableFuture<>();
        HttpServer serverRef = null;

        try {
            // Prefer 8080 (the port most likely allow-listed in the app registration),
            // but fall back to an OS-assigned loopback port if it's busy. Microsoft's
            // identity platform ignores the port when matching loopback redirect URIs.
            HttpServer server = bindLoopback();
            serverRef = server;
            int port = server.getAddress().getPort();
            String redirectUri = "http://localhost:" + port;

            server.createContext("/", exchange -> {
                String query = exchange.getRequestURI().getQuery();
                String code  = extractParam(query, "code");
                String error = extractParam(query, "error");

                if (code == null && error == null) {
                    exchange.sendResponseHeaders(204, -1);
                    exchange.close();
                    return;
                }

                String response = "<html><body><h2>Logged in — you can close this tab.</h2></body></html>";
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }

                if (error != null) {
                    result.completeExceptionally(new RuntimeException("Microsoft error: " + error));
                    return;
                }
                try {
                    MinecraftProfile profile = runAuthChain(code, redirectUri);
                    TokenCache.save(profile);
                    result.complete(profile);
                } catch (Exception e) {
                    result.completeExceptionally(e);
                }
            });
            server.start();

            String authUrl = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize"
                    + "?client_id=" + CLIENT_ID
                    + "&response_type=code"
                    + "&redirect_uri=" + URLEncoder.encode(redirectUri, StandardCharsets.UTF_8)
                    + "&scope=" + URLEncoder.encode("XboxLive.signin offline_access", StandardCharsets.UTF_8);

            Desktop.getDesktop().browse(new URI(authUrl));

        } catch (Exception e) {
            result.completeExceptionally(e);
        }

        // The user can abandon the browser flow — without a timeout the future
        // never completes and the login UI stays stuck forever. Cleanup of the
        // loopback server happens on every exit path (success, error, timeout).
        result.orTimeout(5, java.util.concurrent.TimeUnit.MINUTES);
        if (serverRef != null) {
            HttpServer s = serverRef;
            result.whenComplete((p, t) -> {
                try { s.stop(0); } catch (Exception ignored) {}
            });
        }
        return result;
    }

    private static HttpServer bindLoopback() throws IOException {
        try {
            return HttpServer.create(new InetSocketAddress("127.0.0.1", PREFERRED_PORT), 0);
        } catch (BindException busy) {
            return HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); // ephemeral port
        }
    }

    /**
     * Silent refresh using a saved refresh token.
     *
     * <p>Returns {@code null} <b>only</b> when Microsoft definitively rejected
     * the token ({@code invalid_grant} — revoked or expired). Transient
     * problems (no network, endpoint down) throw {@link IOException} instead,
     * so callers must NOT delete the account on an exception — the token is
     * probably still good.
     */
    public MinecraftProfile refresh(String refreshToken) throws IOException, InterruptedException {
        String tokenBody = "client_id=" + CLIENT_ID
                + "&refresh_token=" + URLEncoder.encode(refreshToken, StandardCharsets.UTF_8)
                + "&grant_type=refresh_token";

        JsonObject msToken = postForm(
                "https://login.microsoftonline.com/consumers/oauth2/v2.0/token", tokenBody);
        if (!msToken.has("access_token")) {
            String error = msToken.has("error") ? msToken.get("error").getAsString() : "";
            if (error.equals("invalid_grant")) return null; // definitively revoked
            throw new IOException("Token refresh failed: "
                    + (error.isEmpty() ? msToken.toString() : error));
        }

        String msAccessToken   = msToken.get("access_token").getAsString();
        String newRefreshToken = msToken.has("refresh_token")
                ? msToken.get("refresh_token").getAsString() : refreshToken;

        MinecraftProfile profile = runXboxChain(msAccessToken, newRefreshToken);
        // update(), not save(): a background refresh must never steal the
        // "active" slot from an account the user has since switched to.
        TokenCache.update(profile);
        return profile;
    }

    // auth code -> MS token -> Xbox -> XSTS -> Minecraft
    private MinecraftProfile runAuthChain(String authCode, String redirectUri)
            throws IOException, InterruptedException {
        String tokenBody = "client_id=" + CLIENT_ID
                + "&code=" + URLEncoder.encode(authCode, StandardCharsets.UTF_8)
                + "&grant_type=authorization_code"
                + "&redirect_uri=" + URLEncoder.encode(redirectUri, StandardCharsets.UTF_8);

        JsonObject msToken = postForm(
                "https://login.microsoftonline.com/consumers/oauth2/v2.0/token", tokenBody);
        if (!msToken.has("access_token"))
            throw new RuntimeException("MS token failed: " + msToken);

        String msAccessToken   = msToken.get("access_token").getAsString();
        String newRefreshToken = msToken.has("refresh_token")
                ? msToken.get("refresh_token").getAsString() : null;

        return runXboxChain(msAccessToken, newRefreshToken);
    }

    // MS access token -> Xbox -> XSTS -> Minecraft profile
    private MinecraftProfile runXboxChain(String msAccessToken, String refreshToken)
            throws IOException, InterruptedException {

        String xblBody = """
            {
              "Properties": {
                "AuthMethod": "RPS",
                "SiteName": "user.auth.xboxlive.com",
                "RpsTicket": "d=%s"
              },
              "RelyingParty": "http://auth.xboxlive.com",
              "TokenType": "JWT"
            }
            """.formatted(msAccessToken);

        JsonObject xblResponse = postJson("https://user.auth.xboxlive.com/user/authenticate", xblBody);
        if (!xblResponse.has("Token"))
            throw new RuntimeException("Xbox Live failed: " + xblResponse);

        String xblToken = xblResponse.get("Token").getAsString();
        String userHash = xblResponse.getAsJsonObject("DisplayClaims")
                .getAsJsonArray("xui").get(0).getAsJsonObject()
                .get("uhs").getAsString();

        String xstsBody = """
            {
              "Properties": {
                "SandboxId": "RETAIL",
                "UserTokens": ["%s"]
              },
              "RelyingParty": "rp://api.minecraftservices.com/",
              "TokenType": "JWT"
            }
            """.formatted(xblToken);

        JsonObject xstsResponse = postJson("https://xsts.auth.xboxlive.com/xsts/authorize", xstsBody);
        if (!xstsResponse.has("Token"))
            throw new RuntimeException("XSTS failed: " + xstsResponse);

        String xstsToken = xstsResponse.get("Token").getAsString();

        String mcBody = """
            { "identityToken": "XBL3.0 x=%s;%s" }
            """.formatted(userHash, xstsToken);

        JsonObject mcResponse = postJson(
                "https://api.minecraftservices.com/authentication/login_with_xbox", mcBody);
        if (!mcResponse.has("access_token"))
            throw new RuntimeException("Minecraft login failed: " + mcResponse);

        String mcAccessToken = mcResponse.get("access_token").getAsString();

        HttpResponse<String> profileRes = Http.client().send(
                Http.request("https://api.minecraftservices.com/minecraft/profile")
                        .header("Authorization", "Bearer " + mcAccessToken)
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (profileRes.statusCode() == 404)
            throw new RuntimeException("This Microsoft account owns no Minecraft profile "
                    + "(Game Pass users need to create one in the official launcher first).");
        JsonObject profileJson = parseObject(profileRes.body(),
                "https://api.minecraftservices.com/minecraft/profile");

        if (!profileJson.has("name") || !profileJson.has("id"))
            throw new RuntimeException("Profile fetch failed: " + profileJson);

        String username = profileJson.get("name").getAsString();
        String uuid     = profileJson.get("id").getAsString();
        String skinUrl  = null;
        if (profileJson.has("skins") && profileJson.getAsJsonArray("skins").size() > 0) {
            skinUrl = profileJson.getAsJsonArray("skins")
                    .get(0).getAsJsonObject().get("url").getAsString();
        }

        return new MinecraftProfile(username, uuid, mcAccessToken, skinUrl, refreshToken);
    }

    // Auth endpoints put error details in JSON bodies with non-2xx codes, so we
    // parse whatever comes back — but a proxy/captive portal can return HTML,
    // which used to surface as a bewildering JsonSyntaxException.
    private JsonObject postForm(String url, String body) throws IOException, InterruptedException {
        return parseObject(Http.postForm(url, body), url);
    }

    private JsonObject postJson(String url, String body) throws IOException, InterruptedException {
        return parseObject(Http.postJson(url, body), url);
    }

    private static JsonObject parseObject(String raw, String url) throws IOException {
        try {
            return JsonParser.parseString(raw).getAsJsonObject();
        } catch (Exception e) {
            String snippet = raw == null ? "null"
                    : raw.substring(0, Math.min(raw.length(), 120)).replaceAll("\\s+", " ");
            throw new IOException("Unexpected non-JSON response from " + url
                    + " (proxy or captive portal?): " + snippet);
        }
    }

    private String extractParam(String query, String key) {
        if (query == null) return null;
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv[0].equals(key))
                return kv.length > 1
                        ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8)
                        : "";
        }
        return null;
    }
}

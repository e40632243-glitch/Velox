package gg.velox.launcher.auth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.awt.Desktop;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

public class MicrosoftAuth {

    private static final String CLIENT_ID   = "109197a2-bfef-4983-ba1b-437543e3ce62";
    private static final String REDIRECT_URI = "http://localhost:8080";
    private final HttpClient http = HttpClient.newHttpClient();

    // Full browser login flow
    public CompletableFuture<MinecraftProfile> login() {
        CompletableFuture<MinecraftProfile> result = new CompletableFuture<>();

        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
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
                OutputStream os = exchange.getResponseBody();
                os.write(bytes);
                os.close();
                server.stop(1);

                if (error != null) {
                    result.completeExceptionally(new RuntimeException("Microsoft error: " + error));
                    return;
                }

                try {
                    MinecraftProfile profile = runAuthChain(code, false);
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
                    + "&redirect_uri=" + URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)
                    + "&scope=" + URLEncoder.encode("XboxLive.signin offline_access", StandardCharsets.UTF_8);

            Desktop.getDesktop().browse(new URI(authUrl));

        } catch (Exception e) {
            result.completeExceptionally(e);
        }

        return result;
    }

    // Silent refresh using saved refresh token — returns null if it fails
    public MinecraftProfile refresh(String refreshToken) {
        try {
            String tokenBody = "client_id=" + CLIENT_ID
                    + "&refresh_token=" + URLEncoder.encode(refreshToken, StandardCharsets.UTF_8)
                    + "&grant_type=refresh_token";

            JsonObject msToken = postForm(
                    "https://login.microsoftonline.com/consumers/oauth2/v2.0/token", tokenBody);

            if (!msToken.has("access_token")) return null;

            String msAccessToken  = msToken.get("access_token").getAsString();
            String newRefreshToken = msToken.has("refresh_token")
                    ? msToken.get("refresh_token").getAsString() : refreshToken;

            MinecraftProfile profile = runXboxChain(msAccessToken, newRefreshToken);
            TokenCache.save(profile);
            return profile;
        } catch (Exception e) {
            System.err.println("[MicrosoftAuth] Silent refresh failed: " + e.getMessage());
            return null;
        }
    }

    // auth code -> MS token -> Xbox -> XSTS -> Minecraft
    private MinecraftProfile runAuthChain(String authCode, boolean isRefresh)
            throws IOException, InterruptedException {
        String tokenBody = "client_id=" + CLIENT_ID
                + "&code=" + authCode
                + "&grant_type=authorization_code"
                + "&redirect_uri=" + URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8);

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

        // Xbox Live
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

        // XSTS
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

        // Minecraft login
        String mcBody = """
            { "identityToken": "XBL3.0 x=%s;%s" }
            """.formatted(userHash, xstsToken);

        JsonObject mcResponse = postJson(
                "https://api.minecraftservices.com/authentication/login_with_xbox", mcBody);
        if (!mcResponse.has("access_token"))
            throw new RuntimeException("Minecraft login failed: " + mcResponse);

        String mcAccessToken = mcResponse.get("access_token").getAsString();

        // Minecraft profile
        HttpRequest profileReq = HttpRequest.newBuilder()
                .uri(URI.create("https://api.minecraftservices.com/minecraft/profile"))
                .header("Authorization", "Bearer " + mcAccessToken)
                .GET().build();

        HttpResponse<String> profileRes = http.send(profileReq, HttpResponse.BodyHandlers.ofString());
        JsonObject profileJson = JsonParser.parseString(profileRes.body()).getAsJsonObject();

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

    private JsonObject postForm(String url, String body) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return JsonParser.parseString(
                http.send(req, HttpResponse.BodyHandlers.ofString()).body()).getAsJsonObject();
    }

    private JsonObject postJson(String url, String body) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return JsonParser.parseString(
                http.send(req, HttpResponse.BodyHandlers.ofString()).body()).getAsJsonObject();
    }

    private String extractParam(String query, String key) {
        if (query == null) return null;
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv[0].equals(key)) return kv[1];
        }
        return null;
    }
}
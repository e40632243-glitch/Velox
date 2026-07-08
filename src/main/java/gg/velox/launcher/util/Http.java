package gg.velox.launcher.util;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Single shared {@link HttpClient} for the whole launcher.
 * <p>
 * Previously every service ({@code GameLauncher}, {@code JavaManager},
 * {@code ModrinthAPI}, {@code MicrosoftAuth}, ...) built its own client — five
 * separate connection pools, and {@code GameLauncher} even pinned a 64-thread
 * executor that was never used because all sends are synchronous. One client
 * with HTTP/2 keep-alive and connection pooling is both faster (reused TLS
 * sessions) and far lighter on resources.
 */
public final class Http {

    public static final String USER_AGENT = "VolexLauncher/1.0";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_2)
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private Http() {}

    public static HttpClient client() {
        return CLIENT;
    }

    /** Pre-configured request builder (User-Agent + a generous per-request timeout). */
    public static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(5))
                .header("User-Agent", USER_AGENT);
    }

    public static String getString(String url) throws IOException, InterruptedException {
        HttpResponse<String> res = CLIENT.send(
                request(url).GET().build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() / 100 != 2)
            throw new IOException("HTTP " + res.statusCode() + " for " + url);
        return res.body();
    }

    public static String postForm(String url, String body)
            throws IOException, InterruptedException {
        HttpResponse<String> res = CLIENT.send(request(url)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
        return res.body();
    }

    public static String postJson(String url, String body)
            throws IOException, InterruptedException {
        HttpResponse<String> res = CLIENT.send(request(url)
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
        return res.body();
    }
}

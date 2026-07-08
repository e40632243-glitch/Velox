package gg.velox.launcher.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.VeloxApp;

/**
 * Checks GitHub Releases for a newer launcher build. Point {@link #REPO} at the
 * real repository once releases are published — until then every check comes
 * back "up to date" quietly.
 */
public final class UpdateChecker {

    /** owner/repo on GitHub. TODO: set when the release repo exists. */
    private static final String REPO = "YOUR_GITHUB/volex-releases";

    public record Update(String version, String url) {}

    private UpdateChecker() {}

    /** Newest release if it's newer than this build, else null. Never throws. */
    public static Update check() {
        try {
            String json = Http.getString(
                    "https://api.github.com/repos/" + REPO + "/releases/latest");
            JsonObject release = JsonParser.parseString(json).getAsJsonObject();
            String tag = release.get("tag_name").getAsString().replaceFirst("^v", "");
            String url = release.has("html_url")
                    ? release.get("html_url").getAsString()
                    : "https://github.com/" + REPO + "/releases";
            if (isNewer(tag, VeloxApp.VERSION)) return new Update(tag, url);
        } catch (Exception ignored) {
            // No repo / no network — stay quiet, checking again next start.
        }
        return null;
    }

    /** Numeric dot-segment compare: "1.2.10" > "1.2.9" > "1.2". */
    static boolean isNewer(String candidate, String current) {
        String[] a = candidate.split("\\.");
        String[] b = current.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? parse(a[i]) : 0;
            int y = i < b.length ? parse(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D.*$", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}

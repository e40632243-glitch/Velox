package gg.velox.launcher.ui;

import javafx.scene.Parent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.prefs.Preferences;
import java.util.regex.Pattern;

/**
 * Community-moddable themes, read from {@code ~/.velox/themes/*.theme}.
 *
 * <p>A theme file is a tiny hand-editable format (own reader, no dependencies):
 * <pre>
 * # comment (also // and ;)
 * name: Midnight
 * accent: #8b5cf6
 * bg: #0a0912          &lt;- window background (gradient dark end)
 * bgTop: #120f1d       &lt;- gradient light end (top-left)
 * glow: #2a1a4a        &lt;- radial glow bleeding from the top
 * panel: rgba(255,255,255,0.05)   &lt;- card/input fill
 * border: rgba(255,255,255,0.09)  &lt;- card/input border
 * text: #ecebf5
 * textDim: #9c96b8
 * </pre>
 * {@code :} or {@code =} both work as separators. Every key is optional — the
 * built-in Volex Red CSS defaults fill the gaps. Values are validated against
 * a strict color grammar so a typo can't inject broken CSS into the scene.
 *
 * <p>Colors land as JavaFX looked-up colors on the scene root, so a theme
 * switch restyles the whole app live without touching velox.css.
 */
public final class ThemeManager {

    public record Theme(String name, Map<String, String> colors) {
        @Override public String toString() { return name; }
    }

    /** Theme key → the looked-up CSS color it drives. */
    private static final Map<String, String> CSS_VARS = new LinkedHashMap<>();
    static {
        CSS_VARS.put("accent",  "-volex-accent");
        CSS_VARS.put("bg",      "-volex-bg");
        CSS_VARS.put("bgTop",   "-volex-bg-top");
        CSS_VARS.put("glow",    "-volex-glow");
        CSS_VARS.put("panel",   "-volex-panel");
        CSS_VARS.put("border",  "-volex-panel-border");
        CSS_VARS.put("text",    "-volex-text");
        CSS_VARS.put("textDim", "-volex-text-dim");
    }

    /** #rgb/#rrggbb/#rrggbbaa, rgb()/rgba() with numbers/dots/percent, or 'transparent'. */
    private static final Pattern SAFE_COLOR = Pattern.compile(
            "(?i)^(#[0-9a-f]{3}|#[0-9a-f]{6}|#[0-9a-f]{8}"
            + "|rgba?\\([0-9.,\\s%]{1,40}\\)|transparent)$");

    public static final String DEFAULT_THEME = "Volex Red (built-in)";

    private static final Path THEMES_DIR =
            Paths.get(System.getProperty("user.home"), ".velox", "themes");
    private static final Preferences prefs =
            Preferences.userRoot().node("gg.velox.launcher");

    private ThemeManager() {}

    // ── Loading ───────────────────────────────────────────────────────────────

    /** Built-in default first, then every parseable .theme file, name-sorted. */
    public static List<Theme> loadAll() {
        List<Theme> themes = new ArrayList<>();
        themes.add(new Theme(DEFAULT_THEME, Map.of())); // pure CSS defaults
        if (Files.isDirectory(THEMES_DIR)) {
            try (var stream = Files.list(THEMES_DIR)) {
                stream.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".theme"))
                        .sorted()
                        .forEach(p -> {
                            Theme t = parse(p);
                            if (t != null) themes.add(t);
                        });
            } catch (IOException ignored) {}
        }
        return themes;
    }

    /**
     * The custom .theme reader. Forgiving on purpose — themes are hand-written
     * by users: blank lines, {@code #}/{@code //}/{@code ;} comments, either
     * separator, stray whitespace, unknown keys and bad colors are all
     * tolerated (bad values are skipped, not fatal).
     */
    static Theme parse(Path file) {
        try {
            String name = null;
            Map<String, String> colors = new LinkedHashMap<>();
            for (String raw : Files.readAllLines(file)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")
                        || line.startsWith("//") || line.startsWith(";")) continue;

                int sep = indexOfSeparator(line);
                if (sep <= 0) continue;
                String key = line.substring(0, sep).trim();
                String value = line.substring(sep + 1).trim();
                // Allow trailing inline comments: "accent: #fff  // neat"
                int comment = value.indexOf("//");
                if (comment >= 0) value = value.substring(0, comment).trim();

                if (key.equalsIgnoreCase("name")) {
                    if (!value.isEmpty()) name = value;
                } else if (CSS_VARS.containsKey(key) && SAFE_COLOR.matcher(value).matches()) {
                    colors.put(key, value);
                }
            }
            if (name == null) { // fall back to the filename, prettified
                String base = file.getFileName().toString();
                name = base.substring(0, base.length() - ".theme".length()).replace('-', ' ');
            }
            return colors.isEmpty() ? null : new Theme(name, colors);
        } catch (IOException e) {
            return null;
        }
    }

    private static int indexOfSeparator(String line) {
        int colon = line.indexOf(':'), equals = line.indexOf('=');
        if (colon < 0) return equals;
        if (equals < 0) return colon;
        return Math.min(colon, equals);
    }

    // ── Applying ──────────────────────────────────────────────────────────────

    /** Compose the active theme (+ the user's accent override) onto the root. */
    public static void applyTo(Parent root) {
        if (root == null) return;
        Theme active = activeTheme();

        StringBuilder style = new StringBuilder();
        active.colors().forEach((key, value) ->
                style.append(CSS_VARS.get(key)).append(": ").append(value).append("; "));

        // Accent picked in Settings wins over the theme's accent.
        String accentOverride = prefs.get("accent_color", "");
        if (!accentOverride.isBlank() && SAFE_COLOR.matcher(accentOverride).matches())
            style.append("-volex-accent: ").append(accentOverride).append(";");

        root.setStyle(style.toString());
    }

    public static Theme activeTheme() {
        String wanted = prefs.get("theme_name", DEFAULT_THEME);
        return loadAll().stream()
                .filter(t -> t.name().equals(wanted))
                .findFirst()
                .orElse(new Theme(DEFAULT_THEME, Map.of()));
    }

    public static void setActive(String themeName) {
        prefs.put("theme_name", themeName);
        prefs.remove("accent_color"); // a fresh theme brings its own accent
    }

    public static Path themesDir() {
        return THEMES_DIR;
    }

    // ── Theme Studio support ────────────────────────────────────────────────────

    /** The editable keys, in display order — drives the Theme Studio's rows. */
    public static List<String> editableKeys() {
        return new ArrayList<>(CSS_VARS.keySet());
    }

    /** Human labels for the studio's rows. */
    public static String labelFor(String key) {
        return switch (key) {
            case "accent"  -> "Accent";
            case "bg"      -> "Background (bottom)";
            case "bgTop"   -> "Background (top)";
            case "glow"    -> "Accent glow";
            case "panel"   -> "Panel / card fill";
            case "border"  -> "Panel border";
            case "text"    -> "Text";
            case "textDim" -> "Text (dim)";
            default        -> key;
        };
    }

    /** True for keys that are meant to be semi-transparent (alpha slider shown). */
    public static boolean isTranslucentKey(String key) {
        return key.equals("panel") || key.equals("border") || key.equals("glow");
    }

    public static boolean isValidColor(String value) {
        return value != null && SAFE_COLOR.matcher(value.trim()).matches();
    }

    /** Live-preview an arbitrary palette on a root without persisting anything. */
    public static void previewOn(Parent root, Map<String, String> colors) {
        if (root == null) return;
        StringBuilder style = new StringBuilder();
        colors.forEach((key, value) -> {
            if (CSS_VARS.containsKey(key) && isValidColor(value))
                style.append(CSS_VARS.get(key)).append(": ").append(value.trim()).append("; ");
        });
        root.setStyle(style.toString());
    }

    /** Serialize a palette to .theme text (the same format the reader parses). */
    public static String toThemeText(String name, Map<String, String> colors) {
        StringBuilder sb = new StringBuilder("# Made in Volex Theme Studio\n");
        sb.append("name: ").append(name).append('\n');
        for (String key : CSS_VARS.keySet()) {
            String v = colors.get(key);
            if (v != null && !v.isBlank()) sb.append(key).append(": ").append(v.trim()).append('\n');
        }
        return sb.toString();
    }

    /**
     * Save a palette as {@code <slug>.theme} in the themes folder and make it
     * active. Returns the written path.
     */
    public static Path saveTheme(String name, Map<String, String> colors) throws IOException {
        Files.createDirectories(THEMES_DIR);
        String slug = name.trim().toLowerCase().replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        if (slug.isBlank()) slug = "custom";
        Path file = THEMES_DIR.resolve(slug + ".theme");
        Files.writeString(file, toThemeText(name, colors));
        setActive(name);
        return file;
    }

    // ── Starter themes ────────────────────────────────────────────────────────

    /** Write example themes on first run — they double as format documentation. */
    public static void seedDefaults() {
        if (Files.isDirectory(THEMES_DIR)) return;
        try {
            Files.createDirectories(THEMES_DIR);
            write("midnight.theme", """
                    # Volex theme — edit freely, pick it in Settings > Appearance.
                    # Colors: #hex, rgb()/rgba(), or 'transparent'. Every key is optional.
                    name: Midnight
                    accent: #8b5cf6
                    bg: #0a0912
                    bgTop: #130f1e
                    glow: #2a1a4a
                    panel: rgba(255,255,255,0.05)
                    border: rgba(255,255,255,0.09)
                    text: #ecebf5
                    textDim: #9c96b8
                    """);
            write("oled-black.theme", """
                    # True black — for OLED screens and battery life.
                    name: OLED Black
                    bg: #000000
                    bgTop: #000000
                    glow: transparent
                    panel: rgba(255,255,255,0.06)
                    border: rgba(255,255,255,0.12)
                    """);
            write("emerald.theme", """
                    name: Emerald
                    accent: #22c55e
                    bg: #06100a
                    bgTop: #0a1710
                    glow: #103622
                    text: #e6f2e9
                    textDim: #8fac97
                    """);
            write("arctic.theme", """
                    name: Arctic
                    accent: #60a5fa
                    bg: #0a0f17
                    bgTop: #101828
                    glow: #142440
                    text: #e5ecf6
                    textDim: #94a3b8
                    """);
        } catch (IOException ignored) {
            // No themes folder just means the dropdown only shows the built-in.
        }
    }

    private static void write(String filename, String content) throws IOException {
        Files.writeString(THEMES_DIR.resolve(filename), content);
    }
}

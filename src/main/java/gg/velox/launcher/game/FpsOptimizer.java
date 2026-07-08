package gg.velox.launcher.game;

import gg.velox.launcher.modrinth.ModrinthAPI;
import gg.velox.launcher.util.Downloader;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * One-click FPS boost: installs the community-standard performance mod suite
 * from Modrinth, matched to the instance's loader and Minecraft version.
 *
 * <p>These are pure optimization mods — no gameplay changes, no cheats:
 * <ul>
 *   <li><b>Sodium</b> — rewrites the renderer; the single biggest FPS win (often 2-4×)</li>
 *   <li><b>Lithium</b> — game-logic/tick optimizations</li>
 *   <li><b>FerriteCore</b> — big memory-footprint reduction</li>
 *   <li><b>EntityCulling</b> — skips rendering entities you can't see</li>
 *   <li><b>ImmediatelyFast</b> — batches immediate-mode rendering (UI, text)</li>
 *   <li><b>Krypton</b> — network stack optimization</li>
 *   <li><b>ModernFix</b> — faster launch + lower memory across the board</li>
 *   <li><b>Dynamic FPS</b> — drops FPS when the window is unfocused, freeing the GPU</li>
 * </ul>
 */
public final class FpsOptimizer {

    /** Fabric API first — several of the mods below depend on it. */
    private static final List<String> FABRIC_MODS = List.of(
            "fabric-api", "sodium", "lithium", "ferrite-core", "entityculling",
            "immediatelyfast", "krypton", "modernfix", "dynamic-fps");

    /**
     * Forge/NeoForge equivalents. Sodium ships native NeoForge builds on modern
     * MC; Embeddium covers the older Forge range; Canary is the Lithium port.
     * Whatever has no build for the instance's loader + MC version simply lands
     * in {@code unavailable} — the list is a superset on purpose.
     */
    private static final List<String> FORGE_MODS = List.of(
            "sodium", "embeddium", "lithium", "canary", "ferrite-core",
            "entityculling", "immediatelyfast", "modernfix", "dynamic-fps");

    /** Renderer mods that must never be installed together. */
    private static final List<List<String>> EXCLUSIVE = List.of(
            List.of("sodium", "embeddium"),   // Embeddium is a Sodium fork
            List.of("lithium", "canary"));    // Canary is a Lithium fork

    public record Result(List<String> installed, List<String> skipped, List<String> unavailable) {
        public String summary() {
            return installed.size() + " installed, " + skipped.size() + " already present"
                    + (unavailable.isEmpty() ? "" : ", " + unavailable.size() + " not available");
        }
    }

    private FpsOptimizer() {}

    public static boolean supports(Instance instance) {
        return true; // vanilla gets Fabric attached; every loader has a suite now
    }

    /**
     * Make a vanilla instance moddable by attaching the latest Fabric loader.
     * The loader itself is downloaded lazily at next launch like any Fabric instance.
     */
    public static void attachFabric(Instance instance) throws IOException, InterruptedException {
        List<String> loaderVersions = new ModLoaderApi().fetchFabricLoaderVersions();
        if (loaderVersions.isEmpty())
            throw new IOException("Couldn't fetch Fabric loader versions");
        instance.modLoader = "fabric";
        instance.modLoaderVersion = loaderVersions.get(0);
        InstanceManager.shared().updateInstance(instance);
    }

    /** Install every suite mod that has a build for this loader + MC version. */
    public static Result install(Instance instance, Consumer<String> onProgress)
            throws IOException {
        ModrinthAPI api = new ModrinthAPI();
        Files.createDirectories(instance.modsDir());

        Set<String> existing = new HashSet<>();
        try (var stream = Files.list(instance.modsDir())) {
            stream.forEach(p -> existing.add(p.getFileName().toString().toLowerCase()));
        }

        List<String> installed = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<String> unavailable = new ArrayList<>();

        boolean forgeLike = "forge".equals(instance.modLoader)
                || "neoforge".equals(instance.modLoader);
        List<String> suite = forgeLike ? FORGE_MODS : FABRIC_MODS;

        for (String slug : suite) {
            if (existing.stream().anyMatch(name -> matchesSlug(name, slug))) {
                skipped.add(slug);
                continue;
            }
            // Never install both halves of an exclusive pair (Sodium/Embeddium…).
            String rival = rivalOf(slug);
            if (rival != null && (installed.contains(rival)
                    || existing.stream().anyMatch(n -> matchesSlug(n, rival)))) {
                skipped.add(slug);
                continue;
            }
            try {
                onProgress.accept("Resolving " + slug + "…");
                List<ModrinthAPI.ModrinthVersion> versions =
                        api.getVersions(slug, instance.modLoader, instance.mcVersion);
                // Quilt runs most Fabric builds — fall back if no native Quilt build.
                if (versions.isEmpty() && instance.modLoader.equals("quilt"))
                    versions = api.getVersions(slug, "fabric", instance.mcVersion);
                if (versions.isEmpty()) {
                    unavailable.add(slug);
                    continue;
                }
                ModrinthAPI.ModrinthVersion version = versions.get(0);
                ModrinthAPI.ModrinthFile file = version.files.stream()
                        .filter(f -> f.primary)
                        .findFirst()
                        .orElse(version.files.isEmpty() ? null : version.files.get(0));
                if (file == null) {
                    unavailable.add(slug);
                    continue;
                }
                onProgress.accept("Installing " + slug + " " + version.versionNumber + "…");
                Downloader.fetch(new Downloader.Task(
                        file.url, instance.modsDir().resolve(file.filename), file.sha1, file.size));
                installed.add(slug);
            } catch (Exception e) {
                unavailable.add(slug);
                onProgress.accept("Couldn't install " + slug + ": " + e.getMessage());
            }
        }
        return new Result(installed, skipped, unavailable);
    }

    /**
     * A jar counts as "this mod" only if its name <b>starts</b> with the slug
     * (with or without dashes). Plain containment used to skip Sodium because
     * {@code reeses-sodium-options-*.jar} was present.
     */
    private static boolean matchesSlug(String filename, String slug) {
        return filename.startsWith(slug) || filename.startsWith(slug.replace("-", ""));
    }

    private static String rivalOf(String slug) {
        for (List<String> pair : EXCLUSIVE) {
            if (pair.get(0).equals(slug)) return pair.get(1);
            if (pair.get(1).equals(slug)) return pair.get(0);
        }
        return null;
    }
}

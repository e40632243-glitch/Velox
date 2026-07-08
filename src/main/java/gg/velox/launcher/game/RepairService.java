package gg.velox.launcher.game;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.function.Consumer;

/**
 * "Repair" an instance by clearing the derived game files it launches from, so
 * the next launch re-fetches them — and every re-fetched file is SHA-1 verified
 * by {@link gg.velox.launcher.util.Downloader}. This fixes the common
 * corrupt-jar / won't-start cases without touching worlds, mods, configs or
 * options.
 *
 * <p>Deliberately conservative: it removes the client jar, version + loader
 * profile JSONs, and extracted natives for this instance's version, plus the
 * instance's temp junk. It does NOT wipe the shared asset store (tens of
 * thousands of tiny files that re-verify cheaply on launch anyway).
 */
public final class RepairService {

    private static final Path BASE = Paths.get(System.getProperty("user.home"), ".velox");

    private RepairService() {}

    /** @return a short human summary of what was cleared */
    public static String repair(Instance instance, Consumer<String> onLog) throws IOException {
        int removed = 0;
        Path versionDir = BASE.resolve("versions").resolve(instance.mcVersion);

        // Client jar + version JSON + cached loader profile + natives.
        removed += delete(versionDir.resolve(instance.mcVersion + ".jar"), onLog);
        removed += delete(versionDir.resolve(instance.mcVersion + ".json"), onLog);
        removed += delete(versionDir.resolve("fabric-loader.json"), onLog);
        removed += deleteTree(versionDir.resolve("natives"), onLog);

        // Corrupt asset index re-downloads if we drop it (small, verified).
        // Leave the objects/ store alone — it's huge and self-verifies per file.

        // Instance-local temp junk.
        removed += deleteTree(Paths.get(instance.installPath, ".mrpack-temp"), onLog);

        onLog.accept("[Volex] Repair complete — " + removed
                + " item(s) cleared. Everything re-downloads (verified) on next launch.");
        return removed + " file(s) cleared — relaunch to re-verify and re-download.";
    }

    private static int delete(Path p, Consumer<String> onLog) throws IOException {
        if (!Files.exists(p)) return 0;
        Files.delete(p);
        onLog.accept("[Volex] Removed " + BASE.relativize(safeRel(p)));
        return 1;
    }

    private static int deleteTree(Path root, Consumer<String> onLog) throws IOException {
        if (!Files.exists(root)) return 0;
        int[] n = {0};
        try (var walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.delete(p); n[0]++; } catch (IOException ignored) {}
            });
        }
        onLog.accept("[Volex] Cleared " + root.getFileName());
        return n[0];
    }

    // Instance install paths may live outside BASE (imported .minecraft) — don't
    // crash relativize on those.
    private static Path safeRel(Path p) {
        return p.startsWith(BASE) ? p : BASE.resolve(p.getFileName());
    }
}

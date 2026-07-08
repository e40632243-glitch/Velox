package gg.velox.launcher.game;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 🥔 One-click low-end preset. Applies everything Volex knows about squeezing
 * FPS out of a weak machine to a single instance:
 * <ul>
 *   <li>potato JVM profile (lean G1, fast startup) + a modest 2 GB heap</li>
 *   <li>performance video settings <b>force-merged</b> into options.txt
 *       (unlike first-launch seeding, which never touches an existing file)</li>
 *   <li>the FPS mod suite for the instance's loader (skipped for vanilla —
 *       the ⚡ button handles attaching Fabric with its own confirmation)</li>
 * </ul>
 */
public final class PotatoMode {

    /** Video settings worth forcing. Keys the file already has are overwritten. */
    private static final Map<String, String> OPTIONS = new LinkedHashMap<>();
    static {
        OPTIONS.put("enableVsync", "false");
        OPTIONS.put("maxFps", "260");
        OPTIONS.put("graphicsMode", "0");
        OPTIONS.put("fancyGraphics", "false");
        OPTIONS.put("renderDistance", "8");
        OPTIONS.put("simulationDistance", "6");
        OPTIONS.put("particles", "2");           // 2 = minimal
        OPTIONS.put("entityShadows", "false");
        OPTIONS.put("biomeBlendRadius", "0");
        OPTIONS.put("cloudStatus", "false");
        OPTIONS.put("clouds", "false");
        OPTIONS.put("mipmapLevels", "0");
        OPTIONS.put("entityDistanceScaling", "0.75");
        OPTIONS.put("screenEffectScale", "0.5");
    }

    public record Result(boolean modsInstalled, String modsSummary) {}

    private PotatoMode() {}

    public static Result apply(Instance instance, Consumer<String> onProgress)
            throws IOException {

        onProgress.accept("Setting potato JVM profile + 2 GB heap…");
        instance.jvmProfile = "potato";
        instance.allocatedRamMb = Math.min(Math.max(instance.allocatedRamMb, 1024), 2048);
        InstanceManager.shared().updateInstance(instance);

        onProgress.accept("Applying low-end video settings…");
        mergeOptions(Paths.get(instance.installPath, "options.txt"));

        boolean moddable = instance.modLoader != null && !instance.modLoader.equals("vanilla");
        if (!moddable) {
            return new Result(false,
                    "video + JVM applied — use ⚡ to add Fabric performance mods");
        }
        try {
            FpsOptimizer.Result mods = FpsOptimizer.install(instance, onProgress);
            return new Result(true, mods.summary());
        } catch (Exception e) {
            // Mods are the cherry on top — the JVM/options half already landed.
            return new Result(false, "mods skipped (" + e.getMessage() + ")");
        }
    }

    /**
     * Merge {@link #OPTIONS} into options.txt, overwriting only those keys and
     * preserving everything else (keybinds, sound, language…). Creates the file
     * if the instance has never launched.
     */
    private static void mergeOptions(Path optionsFile) throws IOException {
        Map<String, String> merged = new LinkedHashMap<>();
        if (Files.exists(optionsFile)) {
            for (String line : Files.readAllLines(optionsFile)) {
                int colon = line.indexOf(':');
                if (colon > 0) merged.put(line.substring(0, colon), line.substring(colon + 1));
                // Non key:value lines are dropped; vanilla never writes any.
            }
        }
        merged.putAll(OPTIONS);

        StringBuilder sb = new StringBuilder(merged.size() * 24);
        merged.forEach((k, v) -> sb.append(k).append(':').append(v).append('\n'));
        Files.createDirectories(optionsFile.getParent());
        Files.writeString(optionsFile, sb.toString());
    }
}

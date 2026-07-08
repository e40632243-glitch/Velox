package gg.velox.launcher.util;

import gg.velox.launcher.game.Instance;
import gg.velox.launcher.ui.views.SettingsView;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the JVM arguments for the launched Minecraft process.
 *
 * <p>This used to be an empty placeholder, with a 60-line hardcoded arg list
 * living inside {@code GameLauncher}. That list carried several flags that did
 * nothing for this launcher:
 * <ul>
 *   <li>{@code -Dfml.*} are <b>Forge</b> properties — Volex installs Fabric/Quilt.</li>
 *   <li>{@code -Dsun.java2d.*} target the AWT/Java2D pipeline — Minecraft renders
 *       through LWJGL/GLFW, so they have no effect.</li>
 *   <li>{@code -XX:+UseCompressedClassPointers} is on by default below 32 GB.</li>
 * </ul>
 * Those are gone. What remains is meaningful, plus the per-instance performance
 * profile ({@link Instance#jvmProfile}, which the old code ignored entirely) and
 * user-supplied custom args from Settings.
 */
public final class JvmArgs {

    private JvmArgs() {}

    public static List<String> build(Instance instance, String nativesDir, int javaVersion) {
        List<String> a = new ArrayList<>(48);

        // Older/hand-edited instances.json entries can lack the RAM field —
        // Gson leaves it 0, and "-Xmx0M" refuses to start.
        int ram = instance.allocatedRamMb > 0 ? instance.allocatedRamMb : 4096;
        a.add("-Xms" + ram + "M");
        a.add("-Xmx" + ram + "M");

        String profile = instance.jvmProfile == null ? "balanced" : instance.jvmProfile;
        switch (profile) {
            case "potato"  -> potato(a);
            case "max_fps" -> maxFps(a, javaVersion);
            default        -> aikarG1(a);   // "balanced"
        }

        // Universal, genuinely-useful properties.
        a.add("-Djava.net.preferIPv4Stack=true");                 // skip IPv6 resolution stalls
        a.add("-Dorg.lwjgl.util.Debug=false");                    // correct LWJGL3 debug toggle
        a.add("-Dfile.encoding=UTF-8");
        a.add("-Djava.library.path=" + nativesDir);
        a.add("-Dminecraft.launcher.brand=volex");
        a.add("-Dminecraft.launcher.version=1.0.0");

        // User overrides last, so they win over our defaults; per-instance args
        // come after the global ones so they win over both.
        a.addAll(SettingsView.getCustomJvmArgs());
        if (instance.customJvmArgs != null && !instance.customJvmArgs.isBlank()) {
            for (String s : instance.customJvmArgs.trim().split("\\s+"))
                if (!s.isBlank()) a.add(s);
        }
        return a;
    }

    /** Aikar's flags — the community-standard G1GC tune for Minecraft. Great all-rounder. */
    private static void aikarG1(List<String> a) {
        a.add("-XX:+UseG1GC");
        a.add("-XX:+ParallelRefProcEnabled");
        a.add("-XX:MaxGCPauseMillis=200");
        a.add("-XX:+UnlockExperimentalVMOptions");
        a.add("-XX:+DisableExplicitGC");
        a.add("-XX:+AlwaysPreTouch");
        a.add("-XX:G1NewSizePercent=30");
        a.add("-XX:G1MaxNewSizePercent=40");
        a.add("-XX:G1HeapRegionSize=8M");
        a.add("-XX:G1ReservePercent=20");
        a.add("-XX:G1HeapWastePercent=5");
        a.add("-XX:G1MixedGCCountTarget=4");
        a.add("-XX:InitiatingHeapOccupancyPercent=15");
        a.add("-XX:G1MixedGCLiveThresholdPercent=90");
        a.add("-XX:G1RSetUpdatingPauseTimePercent=5");
        a.add("-XX:SurvivorRatio=32");
        a.add("-XX:+PerfDisableSharedMem");
        a.add("-XX:MaxTenuringThreshold=1");
        a.add("-XX:+UseStringDeduplication");                     // G1-only; trims duplicate Strings
    }

    /**
     * Low-end machines: G1 but tuned to <b>start fast and stay lean</b>.
     * Drops {@code AlwaysPreTouch} (which commits+zeroes the whole heap up front,
     * adding seconds of startup on a slow disk) and relaxes the pause target so
     * the GC does less bookkeeping.
     */
    private static void potato(List<String> a) {
        a.add("-XX:+UseG1GC");
        a.add("-XX:+ParallelRefProcEnabled");
        a.add("-XX:MaxGCPauseMillis=100");
        a.add("-XX:+UnlockExperimentalVMOptions");
        a.add("-XX:+DisableExplicitGC");
        a.add("-XX:G1HeapRegionSize=4M");
        a.add("-XX:G1ReservePercent=15");
        a.add("-XX:+PerfDisableSharedMem");
    }

    /**
     * Smoothest frametimes on a capable machine. On Java 21+ uses generational
     * ZGC (sub-millisecond, concurrent pauses → fewer frame hitches) and
     * pre-touches the heap so allocation never stalls mid-game. Falls back to
     * Aikar G1 on older Javas that lack ZGC generational mode.
     */
    private static void maxFps(List<String> a, int javaVersion) {
        if (javaVersion >= 21) {
            a.add("-XX:+UseZGC");
            if (javaVersion <= 23) {
                // Generational ZGC is experimental in 21–23 and the default from 24 on.
                a.add("-XX:+UnlockExperimentalVMOptions");
                a.add("-XX:+ZGenerational");
            }
            a.add("-XX:+AlwaysPreTouch");
            a.add("-XX:+DisableExplicitGC");
            a.add("-XX:+PerfDisableSharedMem");
        } else {
            aikarG1(a);
        }
    }
}

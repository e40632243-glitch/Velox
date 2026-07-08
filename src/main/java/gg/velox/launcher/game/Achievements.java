package gg.velox.launcher.game;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Launcher achievements, derived entirely from data Volex already tracks
 * (instance count, playtime, loaders, mods, backups). Pure milestones — cheap
 * dopamine that costs nothing to maintain. Evaluate off the FX thread; the mod
 * and backup checks touch the disk.
 */
public final class Achievements {

    public record Achievement(String icon, String name, String description, boolean earned) {}

    private Achievements() {}

    public static List<Achievement> evaluate() {
        List<Instance> instances = InstanceManager.shared().getInstances();
        int count = instances.size();
        long totalMs = instances.stream().mapToLong(i -> i.playtimeMs).sum();
        double hours = totalMs / 3_600_000.0;

        boolean anyMods = false, anyModded = false, anyBackup = false, anyOptimized = false;
        int totalMods = 0;
        for (Instance i : instances) {
            if (i.modLoader != null && !i.modLoader.equals("vanilla")) anyModded = true;
            if ("max_fps".equals(i.jvmProfile) || "potato".equals(i.jvmProfile)) anyOptimized = true;
            totalMods += countJars(i.modsDir());
            if (hasBackup(i)) anyBackup = true;
        }
        anyMods = totalMods > 0;

        List<Achievement> out = new ArrayList<>();
        out.add(a("🎮", "First Steps", "Create your first instance", count >= 1));
        out.add(a("📦", "Collector", "Have 5 instances", count >= 5));
        out.add(a("🗂️", "Hoarder", "Have 15 instances", count >= 15));
        out.add(a("🧩", "Tinkerer", "Use a mod loader (Fabric/Forge/…)", anyModded));
        out.add(a("🔧", "Modder", "Install at least one mod", anyMods));
        out.add(a("🛠️", "Mod Army", "Install 50+ mods total", totalMods >= 50));
        out.add(a("⚡", "Optimized", "Tune an instance for performance", anyOptimized));
        out.add(a("💾", "Safe Keeper", "Back up a world", anyBackup));
        out.add(a("⏱️", "Getting Into It", "Play for 1 hour", hours >= 1));
        out.add(a("🌙", "Dedicated", "Play for 24 hours", hours >= 24));
        out.add(a("🏆", "Veteran", "Play for 100 hours", hours >= 100));
        return out;
    }

    public static int earnedCount(List<Achievement> list) {
        return (int) list.stream().filter(Achievement::earned).count();
    }

    private static Achievement a(String icon, String name, String desc, boolean earned) {
        return new Achievement(icon, name, desc, earned);
    }

    private static int countJars(java.nio.file.Path modsDir) {
        if (!Files.isDirectory(modsDir)) return 0;
        try (var s = Files.list(modsDir)) {
            return (int) s.filter(p -> {
                String n = p.getFileName().toString().toLowerCase();
                return n.endsWith(".jar") || n.endsWith(".jar.disabled");
            }).count();
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean hasBackup(Instance i) {
        java.nio.file.Path backups = java.nio.file.Paths.get(i.installPath, "backups");
        if (!Files.isDirectory(backups)) return false;
        try (var s = Files.list(backups)) {
            return s.anyMatch(p -> p.getFileName().toString().endsWith(".zip"));
        } catch (Exception e) {
            return false;
        }
    }
}

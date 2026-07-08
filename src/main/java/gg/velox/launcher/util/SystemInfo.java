package gg.velox.launcher.util;

import java.lang.management.ManagementFactory;

/** System capability detection — used to auto-tune defaults for the machine. */
public final class SystemInfo {

    private SystemInfo() {}

    public static int physicalRamMb() {
        try {
            var os = (com.sun.management.OperatingSystemMXBean)
                    ManagementFactory.getOperatingSystemMXBean();
            return (int) (os.getTotalMemorySize() / (1024L * 1024L));
        } catch (Exception e) {
            return 8192; // sane middle-ground if the bean is unavailable
        }
    }

    /**
     * Recommended per-instance heap: roughly half of physical RAM, clamped to
     * [2048, 8192] MB. More heap than ~8 GB hurts Minecraft (longer GC pauses),
     * and low-RAM machines need headroom for the OS + the game's off-heap use.
     */
    public static int recommendedRamMb() {
        int half = physicalRamMb() / 2;
        return Math.max(2048, Math.min(8192, half));
    }

    /**
     * The JVM profile that fits this machine: {@code potato} under 6 GB of
     * physical RAM (lean startup, small GC footprint), {@code balanced} otherwise.
     */
    public static String recommendedJvmProfile() {
        return physicalRamMb() < 6144 ? "potato" : "balanced";
    }
}

package gg.velox.launcher.game;

import gg.velox.launcher.ui.views.SettingsView;

public class Instance {
    public String id;
    public String name;
    public String mcVersion;
    public String modLoader;        // "vanilla", "fabric", "forge", "quilt"
    public String modLoaderVersion; // null for vanilla
    public String installPath;
    public int allocatedRamMb;
    public String jvmProfile = "balanced"; // "potato", "balanced", "max_fps"
    public long lastPlayed = 0;

    public Instance() {} // needed for Gson deserialization

    public Instance(String name, String mcVersion, String modLoader) {
        this.id = java.util.UUID.randomUUID().toString();
        this.name = name;
        this.mcVersion = mcVersion;
        this.modLoader = modLoader;
        this.installPath = System.getProperty("user.home") + "/.velox/instances/" + this.id;
        this.allocatedRamMb = SettingsView.getDefaultRam();
    }
}
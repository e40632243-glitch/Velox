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
    public long playtimeMs = 0; // accumulated across sessions
    public String customJvmArgs; // per-instance extras, win over global custom args
    public String group;         // optional folder/category on the Instances tab

    // Set when installed from Modrinth — enables update checks. Null for manual instances.
    public String modrinthProjectId;
    public String modrinthVersionId;

    /** Pack icon downloaded at install time; may not exist for manual instances. */
    public java.nio.file.Path iconFile() {
        return java.nio.file.Paths.get(installPath, "volex-icon.png");
    }

    public java.nio.file.Path modsDir() {
        return java.nio.file.Paths.get(installPath, "mods");
    }

    public Instance() {} // needed for Gson deserialization

    public Instance(String name, String mcVersion, String modLoader) {
        this.id = java.util.UUID.randomUUID().toString();
        this.name = name;
        this.mcVersion = mcVersion;
        this.modLoader = modLoader;
        this.installPath = System.getProperty("user.home") + "/.velox/instances/" + this.id;
        this.allocatedRamMb = SettingsView.getDefaultRam();
        this.jvmProfile = SettingsView.getDefaultProfile();
    }
}
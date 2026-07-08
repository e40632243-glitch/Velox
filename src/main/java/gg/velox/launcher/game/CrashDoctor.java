package gg.velox.launcher.game;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads a crash report / game log and translates the common failure signatures
 * into a plain-English fix. Not a decompiler — a curated list of the crashes
 * that actually generate support tickets, matched most-specific first.
 */
public final class CrashDoctor {

    private record Rule(Pattern pattern, String diagnosis) {}

    // Ordered: more specific signatures before generic ones.
    private static final List<Rule> RULES = List.of(
            rule("(?i)(OutOfMemoryError|GC overhead limit|unable to create new native thread)",
                    "Out of memory — open Edit on this instance and raise the RAM slider "
                    + "(or run 🥔 Potato Mode to lower the game's memory use)."),
            rule("(?i)UnsupportedClassVersionError",
                    "Wrong Java version — this build needs a different Java. Set it in "
                    + "Settings → Java (or let Volex auto-download the right one)."),
            rule("(?i)(DuplicateModsFoundException|Duplicate mods|found a duplicate mod)",
                    "Two copies of the same mod are installed — open Mods and remove the "
                    + "older duplicate."),
            rule("(?i)(Mixin apply failed|MixinApplyError|MixinTransformerError|Mixin\\s.*failed)",
                    "A mod conflict (Mixin failure) — a mod couldn't patch the game. Disable "
                    + "recently added mods one at a time in Mods to find the culprit."),
            rule("(?i)(requires fabric api|fabric api.*required|net\\.fabricmc\\.fabric-api)",
                    "A mod needs Fabric API — install it from Mods (or run ⚡ FPS Boost, which "
                    + "adds it)."),
            rule("(?i)(requires.*version|is incompatible with|requires minecraft|only compatible with)",
                    "A mod doesn't match this Minecraft version — check Mods for one flagged as "
                    + "outdated and update or remove it."),
            rule("(?i)(Incompatible magic value|Invalid or corrupt jarfile|zip file is invalid|"
                    + "ZipException)",
                    "A mod or library file is corrupt — delete it in Mods and reinstall, or "
                    + "re-run the download."),
            rule("(?i)(NoClassDefFoundError|ClassNotFoundException|missing dependenc)",
                    "A mod is missing a dependency it needs — the crash log names the missing "
                    + "class; install the library/API mod it belongs to."),
            rule("(?i)(Pixel format not accelerated|Failed to create window|GLFW error|"
                    + "OpenGL|could not create.*context|WGL)",
                    "A graphics/driver problem — update your GPU drivers. If you're on a laptop, "
                    + "make sure Minecraft runs on the dedicated GPU."),
            rule("(?i)(LWJGL|failed to load.*natives|natives)",
                    "A native-library problem — try Repair/relaunch so Volex re-extracts the "
                    + "game's native files."),
            rule("(?i)(Address already in use|Failed to bind|port .* in use)",
                    "A network port is busy — close other Minecraft instances or servers and "
                    + "try again.")
    );

    private CrashDoctor() {}

    /** @return a one-line human fix for the first signature found, or null. */
    public static String diagnose(String logText) {
        if (logText == null || logText.isBlank()) return null;
        for (Rule r : RULES)
            if (r.pattern().matcher(logText).find()) return r.diagnosis();
        return null;
    }

    private static Rule rule(String regex, String diagnosis) {
        return new Rule(Pattern.compile(regex), diagnosis);
    }
}

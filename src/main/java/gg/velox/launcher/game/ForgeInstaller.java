package gg.velox.launcher.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.util.Downloader;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Forge / NeoForge support.
 *
 * <p>Their client installs run "processor" jars that patch the vanilla client —
 * far too much machinery to reimplement. Instead we do what other third-party
 * launchers do: download the <b>official installer</b> and run it headlessly
 * ({@code --installClient}) against Volex's data dir. The installer writes a
 * launcher-style version profile (mainClass + extra libraries + the module-path
 * JVM args modern Forge needs), which we then merge into the launch command.
 */
public final class ForgeInstaller {

    /** What the generated profile contributes to the launch command. */
    public record LoaderProfile(String mainClass, List<Path> libraries,
                                List<String> jvmArgs, List<String> gameArgs) {}

    private ForgeInstaller() {}

    /**
     * Install (first time only) and load the loader profile.
     *
     * @param javaExe a resolved Java runtime used to run the installer
     */
    public static LoaderProfile ensureInstalled(Instance instance, Path baseDir, String javaExe,
                                                Consumer<String> onProgress, Consumer<String> onLog)
            throws IOException, InterruptedException {

        Path versionJson = findInstalledJson(baseDir, instance);
        if (versionJson == null) {
            runInstaller(instance, baseDir, javaExe, onProgress, onLog);
            versionJson = findInstalledJson(baseDir, instance);
            if (versionJson == null)
                throw new IOException(instance.modLoader
                        + " installer finished but no version profile was found");
        }
        return parseProfile(versionJson, baseDir, onLog);
    }

    // ── Install ───────────────────────────────────────────────────────────────

    private static void runInstaller(Instance instance, Path baseDir, String javaExe,
                                     Consumer<String> onProgress, Consumer<String> onLog)
            throws IOException, InterruptedException {

        String url = installerUrl(instance);
        Path installerJar = baseDir.resolve("installers")
                .resolve(instance.modLoader + "-" + instance.modLoaderVersion + "-installer.jar");

        onProgress.accept("Downloading " + instance.modLoader + " installer…");
        Downloader.fetch(new Downloader.Task(url, installerJar));

        // The installer refuses to run without a launcher_profiles.json present.
        Path profiles = baseDir.resolve("launcher_profiles.json");
        if (!Files.exists(profiles))
            Files.writeString(profiles, "{\"profiles\":{},\"settings\":{},\"version\":3}");

        onProgress.accept("Running " + instance.modLoader + " installer (takes a minute)…");
        Process proc = new ProcessBuilder(
                javaExe, "-jar", installerJar.toString(), "--installClient", baseDir.toString())
                .redirectErrorStream(true)
                .directory(baseDir.toFile())
                .start();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                onLog.accept("[Installer] " + line);
            }
        }
        int exit = proc.waitFor();
        if (exit != 0)
            throw new IOException(instance.modLoader + " installer failed (exit " + exit
                    + ") — see console output above");
    }

    private static String installerUrl(Instance instance) {
        if (instance.modLoader.equals("neoforge")) {
            return "https://maven.neoforged.net/releases/net/neoforged/neoforge/"
                    + instance.modLoaderVersion + "/neoforge-" + instance.modLoaderVersion
                    + "-installer.jar";
        }
        String full = instance.mcVersion + "-" + instance.modLoaderVersion;
        return "https://maven.minecraftforge.net/net/minecraftforge/forge/"
                + full + "/forge-" + full + "-installer.jar";
    }

    /** Locate the version profile the installer generated (naming differs per loader). */
    private static Path findInstalledJson(Path baseDir, Instance instance) throws IOException {
        Path versionsDir = baseDir.resolve("versions");
        if (!Files.isDirectory(versionsDir)) return null;
        try (var stream = Files.list(versionsDir)) {
            for (Path dir : stream.filter(Files::isDirectory).toList()) {
                String name = dir.getFileName().toString().toLowerCase();
                if (!name.contains(instance.modLoader)) continue;
                if (!name.contains(instance.modLoaderVersion.toLowerCase())) continue;
                Path json = dir.resolve(dir.getFileName() + ".json");
                if (Files.exists(json)) return json;
            }
        }
        return null;
    }

    // ── Profile parsing ───────────────────────────────────────────────────────

    private static LoaderProfile parseProfile(Path jsonPath, Path baseDir, Consumer<String> onLog)
            throws IOException {
        JsonObject profile = JsonParser.parseString(Files.readString(jsonPath)).getAsJsonObject();
        Path libDir = baseDir.resolve("libraries");
        String versionId = profile.has("id")
                ? profile.get("id").getAsString()
                : jsonPath.getParent().getFileName().toString();

        String mainClass = profile.get("mainClass").getAsString();

        List<Path> libraries = new ArrayList<>();
        List<Downloader.Task> missing = new ArrayList<>();
        if (profile.has("libraries")) {
            for (JsonElement el : profile.getAsJsonArray("libraries")) {
                JsonObject lib = el.getAsJsonObject();
                if (!lib.has("downloads")) continue;
                JsonObject artifact = lib.getAsJsonObject("downloads").getAsJsonObject("artifact");
                if (artifact == null || !artifact.has("path")) continue;
                Path libPath = libDir.resolve(
                        artifact.get("path").getAsString().replace("/", File.separator));
                libraries.add(libPath);
                // Installer usually downloads everything; self-heal if not.
                String url = artifact.has("url") ? artifact.get("url").getAsString() : "";
                if (!Files.exists(libPath) && !url.isBlank()) {
                    String sha1 = artifact.has("sha1") ? artifact.get("sha1").getAsString() : null;
                    long size = artifact.has("size") ? artifact.get("size").getAsLong() : -1;
                    missing.add(new Downloader.Task(url, libPath, sha1, size));
                }
            }
        }
        if (!missing.isEmpty()) {
            onLog.accept("[Volex] Fetching " + missing.size() + " missing loader libraries…");
            Downloader.fetchAll(missing, null);
        }

        List<String> jvmArgs = new ArrayList<>();
        List<String> gameArgs = new ArrayList<>();
        if (profile.has("arguments")) {
            JsonObject args = profile.getAsJsonObject("arguments");
            if (args.has("jvm")) {
                for (JsonElement el : args.getAsJsonArray("jvm"))
                    if (el.isJsonPrimitive())
                        jvmArgs.add(substitute(el.getAsString(), libDir, versionId));
            }
            if (args.has("game")) {
                for (JsonElement el : args.getAsJsonArray("game"))
                    if (el.isJsonPrimitive()) gameArgs.add(el.getAsString());
            }
        }
        return new LoaderProfile(mainClass, libraries, jvmArgs, gameArgs);
    }

    private static String substitute(String arg, Path libDir, String versionId) {
        return arg
                .replace("${library_directory}", libDir.toString())
                .replace("${classpath_separator}", File.pathSeparator)
                .replace("${version_name}", versionId);
    }
}

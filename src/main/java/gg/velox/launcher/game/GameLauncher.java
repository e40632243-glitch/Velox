package gg.velox.launcher.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.util.Downloader;
import gg.velox.launcher.util.Http;
import gg.velox.launcher.util.JvmArgs;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.jar.JarFile;

public class GameLauncher {

    private static final Path BASE_DIR = Paths.get(System.getProperty("user.home"), ".velox");

    public Process launch(Instance instance, String accessToken, String username, String uuid,
                          Consumer<String> onProgress, Consumer<String> onLog) throws Exception {
        return launch(instance, accessToken, username, uuid, null, onProgress, onLog, null);
    }

    /**
     * @param serverAddress optional {@code host[:port]} — joins that server right after
     *                      boot (Quick Play on 1.20+, {@code --server/--port} before that)
     * @param onFraction    optional 0..1 download progress for a real progress bar
     */
    public Process launch(Instance instance, String accessToken, String username, String uuid,
                          String serverAddress,
                          Consumer<String> onProgress, Consumer<String> onLog,
                          Consumer<Double> onFraction) throws Exception {

        // Step 1: fetch version JSON (cache to disk)
        onProgress.accept("Fetching version info...");
        Path versionDir = BASE_DIR.resolve("versions").resolve(instance.mcVersion);
        Files.createDirectories(versionDir);
        Path versionJsonPath = versionDir.resolve(instance.mcVersion + ".json");

        String versionJsonStr = null;
        if (Files.exists(versionJsonPath)) {
            versionJsonStr = Files.readString(versionJsonPath);
            // A crash during a past write can leave a truncated file — treat
            // unparseable cache as absent instead of failing every launch.
            if (!isParseableObject(versionJsonStr)) versionJsonStr = null;
        }
        if (versionJsonStr == null) {
            versionJsonStr = Http.getString(VersionManifest.resolveVersionJsonUrl(instance.mcVersion));
            atomicWrite(versionJsonPath, versionJsonStr);
        }
        JsonObject versionJson = JsonParser.parseString(versionJsonStr).getAsJsonObject();

        // Step 2: collect every download (client jar, libraries, natives, assets)
        // into a single batch so they all fetch in parallel, verified and atomic.
        Path libDir     = BASE_DIR.resolve("libraries");
        Path assetsDir  = BASE_DIR.resolve("assets");
        List<Path> classpath  = new ArrayList<>();
        List<Path> nativeJars = new ArrayList<>();
        List<Downloader.Task> tasks = new ArrayList<>();

        JsonObject clientDl = versionJson.getAsJsonObject("downloads").getAsJsonObject("client");
        Path clientJar = versionDir.resolve(instance.mcVersion + ".jar");
        tasks.add(dl(clientDl, clientJar));

        for (JsonElement el : versionJson.getAsJsonArray("libraries")) {
            JsonObject lib = el.getAsJsonObject();
            if (!isLibraryAllowed(lib) || !lib.has("downloads")) continue;
            JsonObject downloads = lib.getAsJsonObject("downloads");

            if (downloads.has("artifact")) {
                JsonObject artifact = downloads.getAsJsonObject("artifact");
                Path libPath = libDir.resolve(
                        artifact.get("path").getAsString().replace("/", java.io.File.separator));
                tasks.add(dl(artifact, libPath));
                classpath.add(libPath);
            }
            if (downloads.has("classifiers")) {
                JsonObject classifiers = downloads.getAsJsonObject("classifiers");
                if (classifiers.has("natives-windows")) {
                    JsonObject na = classifiers.getAsJsonObject("natives-windows");
                    Path nativePath = libDir.resolve(
                            na.get("path").getAsString().replace("/", java.io.File.separator));
                    tasks.add(dl(na, nativePath));
                    nativeJars.add(nativePath);
                }
            }
        }

        // Assets — read/cache the index, then queue every object.
        JsonObject assetIndex = versionJson.getAsJsonObject("assetIndex");
        String assetIndexId   = assetIndex.get("id").getAsString();
        Path indexFile = assetsDir.resolve("indexes").resolve(assetIndexId + ".json");
        String indexJson = null;
        if (Files.exists(indexFile)) {
            indexJson = Files.readString(indexFile);
            if (!isParseableObject(indexJson)) indexJson = null; // truncated cache
        }
        if (indexJson == null) {
            Files.createDirectories(indexFile.getParent());
            indexJson = Http.getString(assetIndex.get("url").getAsString());
            atomicWrite(indexFile, indexJson);
        }
        JsonObject objects = JsonParser.parseString(indexJson)
                .getAsJsonObject().getAsJsonObject("objects");
        Path objectsDir = assetsDir.resolve("objects");
        for (String key : objects.keySet()) {
            JsonObject obj = objects.getAsJsonObject(key);
            String hash    = obj.get("hash").getAsString();
            long size      = obj.has("size") ? obj.get("size").getAsLong() : -1;
            Path assetPath = objectsDir.resolve(hash.substring(0, 2)).resolve(hash);
            // Size-only cache check for assets (fast); the filename IS the sha1,
            // so a fresh download is still verified against `hash`.
            tasks.add(new Downloader.Task(
                    "https://resources.download.minecraft.net/" + hash.substring(0, 2) + "/" + hash,
                    assetPath, hash, size));
        }

        // Step 3: download everything, bounded + verified. Fails loudly if any
        // required file cannot be fetched, rather than launching a broken game.
        onProgress.accept("Downloading game files...");
        Downloader.fetchAll(tasks, (done, total) -> {
            if (onFraction != null) onFraction.accept(done / (double) total);
            if (done % 25 == 0 || done == total)
                onProgress.accept("Downloading: " + done + "/" + total);
        });

        classpath.add(0, clientJar); // client jar first on classpath

        // Step 4: extract natives
        onProgress.accept("Extracting natives...");
        Path nativesDir = versionDir.resolve("natives");
        Files.createDirectories(nativesDir);
        extractNatives(nativeJars, nativesDir, onLog);

        // Step 5: resolve Java first — the Forge installer needs a JVM to run.
        int javaOverride = gg.velox.launcher.ui.views.SettingsView.getJavaOverride();
        int javaVersion  = javaOverride > 0 ? javaOverride
                : versionJson.has("javaVersion")
                    ? versionJson.getAsJsonObject("javaVersion").get("majorVersion").getAsInt()
                    : 21;
        String javaExe = JavaManager.resolveJava(javaVersion, onProgress);

        // Step 6: mod loader
        ForgeInstaller.LoaderProfile forgeProfile = null;
        if (instance.modLoader != null && !instance.modLoader.equals("vanilla")) {
            onProgress.accept("Installing " + instance.modLoader + "...");
            if (instance.modLoader.equals("forge") || instance.modLoader.equals("neoforge")) {
                forgeProfile = ForgeInstaller.ensureInstalled(
                        instance, BASE_DIR, javaExe, onProgress, onLog);
                // Loader libraries go before vanilla ones so their (patched/newer)
                // classes win; the client jar stays first.
                classpath.addAll(1, forgeProfile.libraries());
            } else {
                installFabricOrQuilt(instance, versionDir, classpath, onLog);
            }
        }

        // Step 7: launch
        onProgress.accept("Launching...");
        Path instanceDir = Paths.get(instance.installPath);
        Files.createDirectories(instanceDir);
        seedPerformanceOptions(instanceDir, onLog);

        String mainClass = forgeProfile != null
                ? forgeProfile.mainClass()
                : resolveMainClass(versionJson, instance, versionDir);
        String cp = String.join(java.io.File.pathSeparator,
                classpath.stream().map(Path::toString).distinct().toList());

        List<String> cmd = new ArrayList<>();
        cmd.add(javaExe);
        cmd.addAll(JvmArgs.build(instance, nativesDir.toString(), javaVersion));
        if (forgeProfile != null)
            cmd.addAll(forgeProfile.jvmArgs()); // module-path args modern Forge requires
        cmd.add("-cp");
        cmd.add(cp);
        cmd.add(mainClass);
        cmd.addAll(buildGameArgs(versionJson, instance, accessToken, username, uuid,
                instanceDir, assetsDir, assetIndexId));
        if (forgeProfile != null)
            for (String arg : forgeProfile.gameArgs())
                cmd.add(resolveArg(arg, instance, accessToken, username, uuid,
                        instanceDir, assetsDir, assetIndexId));
        if (serverAddress != null && !serverAddress.isBlank())
            cmd.addAll(serverJoinArgs(instance.mcVersion, serverAddress.trim()));

        onLog.accept("[Volex] Java " + javaVersion + ": " + cmd.get(0));
        onLog.accept("[Volex] Main: " + mainClass);
        onLog.accept("[Volex] Launching " + instance.name + "...");

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(instanceDir.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();

        boostProcessPriority(process, instance.jvmProfile, onLog);

        // Log reader — low priority so it never steals CPU from the game.
        Thread logThread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()), 8192)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    final String l = line;
                    javafx.application.Platform.runLater(() -> onLog.accept(l));
                }
            } catch (IOException e) {
                javafx.application.Platform.runLater(() ->
                        onLog.accept("[ERROR] Log stream: " + e.getMessage()));
            }
        }, "mc-log");
        logThread.setDaemon(true);
        logThread.setPriority(Thread.MIN_PRIORITY);
        logThread.start();

        return process;
    }

    /**
     * First launch only: write a performance-leaning {@code options.txt} so a fresh
     * instance starts fast out of the box (VSync off, uncapped FPS, fast graphics,
     * fewer particles). Never touches an existing file — user settings are sacred.
     * Keys unknown to a given MC version are ignored harmlessly.
     */
    private static void seedPerformanceOptions(Path instanceDir, Consumer<String> onLog) {
        try {
            Path options = instanceDir.resolve("options.txt");
            if (Files.exists(options)) return;
            Files.writeString(options, String.join("\n",
                    "enableVsync:false",
                    "maxFps:260",
                    "graphicsMode:0",
                    "fancyGraphics:false",
                    "renderDistance:10",
                    "simulationDistance:8",
                    "particles:1",
                    "entityShadows:false",
                    "biomeBlendRadius:2",
                    "cloudStatus:fast",
                    "clouds:fast",
                    "mipmapLevels:2") + "\n");
            onLog.accept("[Volex] Applied performance defaults (options.txt)");
        } catch (IOException ignored) {
            // Cosmetic optimization — never block a launch over it.
        }
    }

    /**
     * Bump the game's OS scheduling priority so background apps can't steal frames.
     * {@code max_fps} gets High; everything else AboveNormal (safer default).
     */
    private static void boostProcessPriority(Process process, String jvmProfile,
                                             Consumer<String> onLog) {
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) return;
        String priority = "max_fps".equals(jvmProfile) ? "High" : "AboveNormal";
        try {
            new ProcessBuilder("powershell", "-NoProfile", "-Command",
                    "(Get-Process -Id " + process.pid() + ").PriorityClass='" + priority + "'")
                    .start();
            onLog.accept("[Volex] Game process priority set to " + priority);
        } catch (IOException ignored) {
            // Best-effort; the game runs fine at Normal priority.
        }
    }

    /** Build a verified download task from a Mojang {@code downloads} entry. */
    private static Downloader.Task dl(JsonObject node, Path dest) {
        String sha1 = node.has("sha1") ? node.get("sha1").getAsString() : null;
        long size   = node.has("size") ? node.get("size").getAsLong() : -1;
        return new Downloader.Task(node.get("url").getAsString(), dest, sha1, size);
    }

    private void extractNatives(List<Path> nativeJars, Path nativesDir, Consumer<String> onLog) {
        for (Path jarPath : nativeJars) {
            if (!Files.exists(jarPath)) continue;
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                jar.stream()
                        .filter(e -> !e.isDirectory())
                        .filter(e -> {
                            String n = e.getName().toLowerCase();
                            return n.endsWith(".dll") || n.endsWith(".so") || n.endsWith(".dylib");
                        })
                        .filter(e -> !e.getName().contains("/"))
                        .forEach(e -> {
                            Path dest = nativesDir.resolve(e.getName());
                            if (!Files.exists(dest)) {
                                try (var in = new BufferedInputStream(jar.getInputStream(e))) {
                                    Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
                                } catch (IOException ex) {
                                    onLog.accept("[WARN] Failed to extract native: " + e.getName());
                                }
                            }
                        });
            } catch (IOException e) {
                onLog.accept("[WARN] Could not open native jar: " + jarPath.getFileName());
            }
        }
    }

    private void installFabricOrQuilt(Instance instance, Path versionDir,
                                      List<Path> classpath, Consumer<String> onLog)
            throws IOException, InterruptedException {
        String metaBase = instance.modLoader.equals("quilt")
                ? "https://meta.quiltmc.org/v3"
                : "https://meta.fabricmc.net/v2";

        String profileUrl = metaBase + "/versions/loader/"
                + instance.mcVersion + "/" + instance.modLoaderVersion + "/profile/json";

        // Offline-friendly: the profile was cached on the first launch — only
        // hit the meta server when the cache is missing or is for a different
        // loader version. Previously every launch required the network.
        Path cacheFile = versionDir.resolve("fabric-loader.json");
        String cachedJson = null;
        if (Files.exists(cacheFile)) {
            String raw = Files.readString(cacheFile);
            if (isParseableObject(raw)) cachedJson = raw;
        }
        boolean cacheMatches = false;
        if (cachedJson != null && instance.modLoaderVersion != null) {
            JsonObject cached = JsonParser.parseString(cachedJson).getAsJsonObject();
            String id = cached.has("id") ? cached.get("id").getAsString() : "";
            cacheMatches = id.contains(instance.modLoaderVersion);
        }

        String profileJson;
        if (cacheMatches) {
            profileJson = cachedJson;
        } else {
            try {
                profileJson = Http.getString(profileUrl);
            } catch (IOException network) {
                if (cachedJson == null) throw network;
                onLog.accept("[Volex] " + instance.modLoader
                        + " meta unreachable — using cached loader profile");
                profileJson = cachedJson;
            }
        }
        JsonObject profile = JsonParser.parseString(profileJson).getAsJsonObject();

        Path libDir = BASE_DIR.resolve("libraries");
        List<Downloader.Task> tasks = new ArrayList<>();
        List<Path> loaderPaths = new ArrayList<>();

        for (JsonElement el : profile.getAsJsonArray("libraries")) {
            JsonObject lib = el.getAsJsonObject();
            if (!lib.has("url") || !lib.has("name")) continue;
            String name    = lib.get("name").getAsString();
            String baseUrl = lib.get("url").getAsString();
            String path    = mavenNameToPath(name);
            String url     = baseUrl.endsWith("/") ? baseUrl + path : baseUrl + "/" + path;
            Path libPath   = libDir.resolve(path.replace("/", java.io.File.separator));
            String sha1    = lib.has("sha1") ? lib.get("sha1").getAsString() : null;
            loaderPaths.add(libPath);
            tasks.add(new Downloader.Task(url, libPath, sha1, -1));
        }

        Downloader.fetchAll(tasks, null);
        classpath.addAll(loaderPaths);

        atomicWrite(cacheFile, profileJson);
        onLog.accept("[Volex] " + instance.modLoader + " " + instance.modLoaderVersion + " ready");
    }

    /** Write-then-rename so a crash mid-write can't leave a truncated cache file. */
    private static void atomicWrite(Path target, String content) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content);
        try {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static boolean isParseableObject(String json) {
        try {
            return JsonParser.parseString(json).isJsonObject();
        } catch (Exception e) {
            return false;
        }
    }

    private String resolveMainClass(JsonObject versionJson, Instance instance,
                                    Path versionDir) throws IOException {
        if (instance.modLoader != null && !instance.modLoader.equals("vanilla")) {
            Path loaderProfile = versionDir.resolve("fabric-loader.json");
            if (Files.exists(loaderProfile)) {
                JsonObject profile = JsonParser.parseString(Files.readString(loaderProfile))
                        .getAsJsonObject();
                if (profile.has("mainClass")) return profile.get("mainClass").getAsString();
            }
        }
        return versionJson.get("mainClass").getAsString();
    }

    private List<String> buildGameArgs(JsonObject versionJson, Instance instance,
                                       String accessToken, String username, String uuid,
                                       Path gameDir, Path assetsDir, String assetIndexId) {
        List<String> args = new ArrayList<>();
        if (versionJson.has("arguments") &&
                versionJson.getAsJsonObject("arguments").has("game")) {
            for (JsonElement el : versionJson.getAsJsonObject("arguments").getAsJsonArray("game")) {
                if (el.isJsonPrimitive())
                    args.add(resolveArg(el.getAsString(), instance, accessToken,
                            username, uuid, gameDir, assetsDir, assetIndexId));
            }
        } else if (versionJson.has("minecraftArguments")) {
            for (String part : versionJson.get("minecraftArguments").getAsString().split(" "))
                args.add(resolveArg(part, instance, accessToken,
                        username, uuid, gameDir, assetsDir, assetIndexId));
        }
        return args;
    }

    private String resolveArg(String arg, Instance instance, String accessToken,
                              String username, String uuid,
                              Path gameDir, Path assetsDir, String assetIndexId) {
        return arg
                .replace("${auth_player_name}", username)
                .replace("${version_name}", instance.mcVersion)
                .replace("${game_directory}", gameDir.toString())
                .replace("${assets_root}", assetsDir.toString())
                .replace("${assets_index_name}", assetIndexId)
                .replace("${auth_uuid}", uuid)
                .replace("${auth_access_token}", accessToken)
                .replace("${user_type}", "msa")
                .replace("${version_type}", "release")
                .replace("${clientid}", "volex")
                .replace("${auth_xuid}", "0")
                .replace("${user_properties}", "{}");
    }

    private boolean isLibraryAllowed(JsonObject lib) {
        if (!lib.has("rules")) return true;
        for (JsonElement ruleEl : lib.getAsJsonArray("rules")) {
            JsonObject rule = ruleEl.getAsJsonObject();
            String action   = rule.get("action").getAsString();
            if (rule.has("os")) {
                String os     = rule.getAsJsonObject("os").get("name").getAsString();
                boolean isWin = os.equals("windows");
                if (action.equals("allow")    && !isWin) return false;
                if (action.equals("disallow") &&  isWin) return false;
            }
        }
        return true;
    }

    /**
     * Args that make the game join a server straight from boot. 1.20 introduced
     * Quick Play and removed the old {@code --server}/{@code --port} flags.
     */
    private static List<String> serverJoinArgs(String mcVersion, String address) {
        if (isAtLeast(mcVersion, 1, 20)) {
            return List.of("--quickPlayMultiplayer", address);
        }
        String host = address;
        String port = "25565";
        int colon = address.lastIndexOf(':');
        if (colon > 0) {
            host = address.substring(0, colon);
            port = address.substring(colon + 1);
        }
        return List.of("--server", host, "--port", port);
    }

    /** Lenient release-version compare; snapshots/odd ids are treated as modern. */
    private static boolean isAtLeast(String version, int major, int minor) {
        try {
            String[] parts = version.split("\\.");
            int maj = Integer.parseInt(parts[0]);
            int min = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            return maj > major || (maj == major && min >= minor);
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private String mavenNameToPath(String name) {
        String[] parts  = name.split(":");
        String group    = parts[0].replace(".", "/");
        String artifact = parts[1];
        String version  = parts[2];
        return group + "/" + artifact + "/" + version + "/" + artifact + "-" + version + ".jar";
    }
}

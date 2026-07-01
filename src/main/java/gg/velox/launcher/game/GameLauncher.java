package gg.velox.launcher.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public class GameLauncher {

    private static final Path BASE_DIR = Paths.get(System.getProperty("user.home"), ".velox");

    // Shared HTTP client with HTTP/2 and connection pooling
    private static final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_2)
            .connectTimeout(java.time.Duration.ofSeconds(10))
            .executor(Executors.newFixedThreadPool(64))
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .build();

    public void launch(Instance instance, String accessToken, String username, String uuid,
                       Consumer<String> onProgress, Consumer<String> onLog) throws Exception {

        // Step 1: fetch version JSON (cache to disk)
        onProgress.accept("Fetching version info...");
        Path versionDir = BASE_DIR.resolve("versions").resolve(instance.mcVersion);
        Files.createDirectories(versionDir);
        Path versionJsonPath = versionDir.resolve(instance.mcVersion + ".json");

        String versionJsonStr;
        if (Files.exists(versionJsonPath)) {
            versionJsonStr = Files.readString(versionJsonPath);
        } else {
            versionJsonStr = fetch(VersionManifest.resolveVersionJsonUrl(instance.mcVersion));
            Files.writeString(versionJsonPath, versionJsonStr);
        }
        JsonObject versionJson = JsonParser.parseString(versionJsonStr).getAsJsonObject();

        // Step 2 + 3: download client JAR and all libraries in parallel
        onProgress.accept("Downloading game files...");
        List<Path> classpath = new ArrayList<>();
        List<Path> nativeJars = new ArrayList<>();
        Path libDir = BASE_DIR.resolve("libraries");

        JsonObject clientDl = versionJson.getAsJsonObject("downloads").getAsJsonObject("client");
        Path clientJar = versionDir.resolve(instance.mcVersion + ".jar");

        // Collect all downloads into one parallel batch
        record DownloadTask(String url, Path dest, boolean isNative) {}
        List<DownloadTask> downloadTasks = new ArrayList<>();
        downloadTasks.add(new DownloadTask(clientDl.get("url").getAsString(), clientJar, false));

        JsonArray libraries = versionJson.getAsJsonArray("libraries");
        for (JsonElement el : libraries) {
            JsonObject lib = el.getAsJsonObject();
            if (!isLibraryAllowed(lib) || !lib.has("downloads")) continue;
            JsonObject downloads = lib.getAsJsonObject("downloads");

            if (downloads.has("artifact")) {
                JsonObject artifact = downloads.getAsJsonObject("artifact");
                String path = artifact.get("path").getAsString();
                Path libPath = libDir.resolve(path.replace("/", java.io.File.separator));
                downloadTasks.add(new DownloadTask(artifact.get("url").getAsString(), libPath, false));
                synchronized (classpath) { classpath.add(libPath); }
            }

            if (downloads.has("classifiers")) {
                JsonObject classifiers = downloads.getAsJsonObject("classifiers");
                if (classifiers.has("natives-windows")) {
                    JsonObject na = classifiers.getAsJsonObject("natives-windows");
                    Path nativePath = libDir.resolve(
                            na.get("path").getAsString().replace("/", java.io.File.separator));
                    downloadTasks.add(new DownloadTask(na.get("url").getAsString(), nativePath, true));
                    synchronized (nativeJars) { nativeJars.add(nativePath); }
                }
            }
        }

        // Run all JAR + library downloads in parallel
        ExecutorService pool = Executors.newFixedThreadPool(64);
        AtomicInteger dlDone = new AtomicInteger(0);
        int dlTotal = downloadTasks.size();
        List<Future<?>> dlFutures = new ArrayList<>();

        for (DownloadTask task : downloadTasks) {
            dlFutures.add(pool.submit(() -> {
                try {
                    downloadIfMissing(task.url(), task.dest());
                    int n = dlDone.incrementAndGet();
                    if (n % 10 == 0 || n == dlTotal)
                        onProgress.accept("Files: " + n + "/" + dlTotal);
                } catch (Exception e) {
                    onLog.accept("[WARN] Download failed: " + task.dest().getFileName() + " — " + e.getMessage());
                }
                return null;
            }));
        }

        // Step 4: assets — kick off in parallel while JAR/libs are still downloading
        onProgress.accept("Downloading assets...");
        JsonObject assetIndex = versionJson.getAsJsonObject("assetIndex");
        String assetIndexId  = assetIndex.get("id").getAsString();
        Path assetsDir = BASE_DIR.resolve("assets");
        Path indexDir  = assetsDir.resolve("indexes");
        Files.createDirectories(indexDir);
        Path indexFile = indexDir.resolve(assetIndexId + ".json");
        if (!Files.exists(indexFile))
            Files.writeString(indexFile, fetch(assetIndex.get("url").getAsString()));

        JsonObject objects = JsonParser.parseString(Files.readString(indexFile))
                .getAsJsonObject().getAsJsonObject("objects");
        Path objectsDir = assetsDir.resolve("objects");
        AtomicInteger assetDone = new AtomicInteger(0);
        int assetTotal = objects.size();
        List<Future<?>> assetFutures = new ArrayList<>();

        for (String key : objects.keySet()) {
            JsonObject obj  = objects.getAsJsonObject(key);
            String hash     = obj.get("hash").getAsString();
            String prefix   = hash.substring(0, 2);
            Path assetPath  = objectsDir.resolve(prefix).resolve(hash);

            assetFutures.add(pool.submit(() -> {
                try {
                    downloadIfMissing(
                            "https://resources.download.minecraft.net/" + prefix + "/" + hash,
                            assetPath);
                    int n = assetDone.incrementAndGet();
                    if (n % 100 == 0 || n == assetTotal)
                        onProgress.accept("Assets: " + n + "/" + assetTotal);
                } catch (Exception e) {
                    onLog.accept("[WARN] Asset failed: " + hash);
                }
                return null;
            }));
        }

        // Wait for everything
        for (Future<?> f : dlFutures)    { try { f.get(); } catch (Exception ignored) {} }
        for (Future<?> f : assetFutures) { try { f.get(); } catch (Exception ignored) {} }
        pool.shutdown();

        classpath.add(0, clientJar); // client jar first on classpath

        // Step 5: extract natives
        onProgress.accept("Extracting natives...");
        Path nativesDir = versionDir.resolve("natives");
        Files.createDirectories(nativesDir);
        extractNatives(nativeJars, nativesDir, onLog);

        // Step 6: mod loader
        if (instance.modLoader != null && !instance.modLoader.equals("vanilla")) {
            onProgress.accept("Installing " + instance.modLoader + "...");
            installFabricOrQuilt(instance, versionDir, classpath, onLog);
        }

        // Step 7: resolve java
        int javaOverride = gg.velox.launcher.ui.views.SettingsView.getJavaOverride();
        int javaVersion  = javaOverride > 0 ? javaOverride :
                versionJson.has("javaVersion")
                ? versionJson.getAsJsonObject("javaVersion").get("majorVersion").getAsInt()
                : 21;

        // Step 8: launch
        onProgress.accept("Launching...");
        Path instanceDir = Paths.get(instance.installPath);
        Files.createDirectories(instanceDir);

        String mainClass = resolveMainClass(versionJson, instance, versionDir);
        String cp = String.join(java.io.File.pathSeparator,
                classpath.stream().map(Path::toString).toList());

        List<String> cmd = new ArrayList<>();
        cmd.add(JavaManager.resolveJava(javaVersion, onProgress));
        cmd.addAll(buildJvmArgs(instance, nativesDir.toString(), javaVersion));
        cmd.add("-cp");
        cmd.add(cp);
        cmd.add(mainClass);
        cmd.addAll(buildGameArgs(versionJson, instance, accessToken, username, uuid,
                instanceDir, assetsDir, assetIndexId));

        onLog.accept("[Volex] Java " + javaVersion + ": " + cmd.get(0));
        onLog.accept("[Volex] Main: " + mainClass);
        onLog.accept("[Volex] Launching " + instance.name + "...");

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(instanceDir.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();

        // High-priority log reader thread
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
        logThread.setPriority(Thread.MIN_PRIORITY); // don't let log reading steal CPU from the game
        logThread.start();
    }

    private List<String> buildJvmArgs(Instance instance, String nativesDir, int javaVersion) {
        int ram = instance.allocatedRamMb;
        List<String> args = new ArrayList<>();

        // Memory
        args.add("-Xms" + ram + "M");
        args.add("-Xmx" + ram + "M");

        // G1GC — Aikar's flags (the gold standard for Minecraft)
        args.add("-XX:+UseG1GC");
        args.add("-XX:+ParallelRefProcEnabled");
        args.add("-XX:MaxGCPauseMillis=200");
        args.add("-XX:+UnlockExperimentalVMOptions");
        args.add("-XX:+DisableExplicitGC");
        args.add("-XX:+AlwaysPreTouch");
        args.add("-XX:G1NewSizePercent=30");
        args.add("-XX:G1MaxNewSizePercent=40");
        args.add("-XX:G1HeapRegionSize=8M");
        args.add("-XX:G1ReservePercent=20");
        args.add("-XX:G1HeapWastePercent=5");
        args.add("-XX:G1MixedGCCountTarget=4");
        args.add("-XX:InitiatingHeapOccupancyPercent=15");
        args.add("-XX:G1MixedGCLiveThresholdPercent=90");
        args.add("-XX:G1RSetUpdatingPauseTimePercent=5");
        args.add("-XX:SurvivorRatio=32");
        args.add("-XX:+PerfDisableSharedMem");
        args.add("-XX:MaxTenuringThreshold=1");

        // Java 21+ extras — ZGC alternative and virtual thread hints
        if (javaVersion >= 21) {
            args.add("-XX:+UseStringDeduplication");      // deduplicate identical strings in heap
            args.add("-XX:+UseCompressedClassPointers");  // compress class pointers
        }

        // JIT compiler tuning
        args.add("-XX:+TieredCompilation");               // use C1+C2 JIT pipeline
        // more room for JIT-compiled code



        // Network + IO
        args.add("-Djava.net.preferIPv4Stack=true");      // skip IPv6 resolution delay

        // Rendering hints
        args.add("-Dsun.java2d.opengl=false");            // JavaFX uses OpenGL; MC uses LWJGL directly
        args.add("-Dsun.java2d.noddraw=true");            // disable DirectDraw fallback
        args.add("-Dsun.java2d.d3d=false");               // disable Java2D D3D pipeline (MC doesn't use it)

        // LWJGL / OpenGL
        args.add("-Dorg.lwjgl.opengl.Display.allowSoftwareOpenGL=false");
        // skip LWJGL safety checks (perf gain)
        args.add("-Dorg.lwjgl.util.DebugLoader=false");

        // Minecraft-specific
        args.add("-Dfml.ignorePatchDiscrepancies=true");
        args.add("-Dfml.ignoreInvalidMinecraftCertificates=true");
        args.add("-Djava.library.path=" + nativesDir);
        args.add("-Dminecraft.launcher.brand=volex");
        args.add("-Dminecraft.launcher.version=1.0.0");

        return args;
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
        String profileJson = fetch(profileUrl);
        JsonObject profile = JsonParser.parseString(profileJson).getAsJsonObject();

        Path libDir = BASE_DIR.resolve("libraries");

        // Download Fabric/Quilt libs in parallel too
        JsonArray libs = profile.getAsJsonArray("libraries");
        ExecutorService pool = Executors.newFixedThreadPool(16);
        List<Future<?>> futures = new ArrayList<>();
        List<Path> loaderPaths = new CopyOnWriteArrayList<>();

        for (JsonElement el : libs) {
            JsonObject lib = el.getAsJsonObject();
            if (!lib.has("url") || !lib.has("name")) continue;
            String name    = lib.get("name").getAsString();
            String baseUrl = lib.get("url").getAsString();
            String path    = mavenNameToPath(name);
            String url     = baseUrl.endsWith("/") ? baseUrl + path : baseUrl + "/" + path;
            Path libPath   = libDir.resolve(path.replace("/", java.io.File.separator));
            loaderPaths.add(libPath);

            futures.add(pool.submit(() -> {
                try { downloadIfMissing(url, libPath); } catch (Exception e) {
                    onLog.accept("[WARN] Loader lib failed: " + name);
                }
                return null;
            }));
        }

        for (Future<?> f : futures) { try { f.get(); } catch (Exception ignored) {} }
        pool.shutdown();
        classpath.addAll(loaderPaths);

        Files.writeString(versionDir.resolve("fabric-loader.json"), profileJson);
        onLog.accept("[Volex] " + instance.modLoader + " " + instance.modLoaderVersion + " ready");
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
            JsonObject rule   = ruleEl.getAsJsonObject();
            String action     = rule.get("action").getAsString();
            if (rule.has("os")) {
                String os       = rule.getAsJsonObject("os").get("name").getAsString();
                boolean isWin   = os.equals("windows");
                if (action.equals("allow")    && !isWin) return false;
                if (action.equals("disallow") &&  isWin) return false;
            }
        }
        return true;
    }

    private String mavenNameToPath(String name) {
        String[] parts   = name.split(":");
        String group     = parts[0].replace(".", "/");
        String artifact  = parts[1];
        String version   = parts[2];
        return group + "/" + artifact + "/" + version + "/" + artifact + "-" + version + ".jar";
    }

    private void downloadIfMissing(String url, Path target)
            throws IOException, InterruptedException {
        if (Files.exists(target)) return;
        Files.createDirectories(target.getParent());
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("User-Agent", "VeloxLauncher/1.0")
                .GET().build();
        HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        try (var in = res.body()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private String fetch(String url) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("User-Agent", "VeloxLauncher/1.0")
                .GET().build();
        return http.send(req, HttpResponse.BodyHandlers.ofString()).body();
    }
}
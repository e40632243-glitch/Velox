package gg.velox.launcher.modrinth;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.InstanceManager;

import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class ModrinthInstaller {

    private static final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .build();

    public static Instance install(ModrinthAPI.ModrinthProject project,
                                   ModrinthAPI.ModrinthVersion version,
                                   InstanceManager instanceManager,
                                   Consumer<String> onProgress) throws Exception {

        // Find the primary .mrpack file
        ModrinthAPI.ModrinthFile mrpackFile = version.files.stream()
                .filter(f -> f.primary || f.filename.endsWith(".mrpack"))
                .findFirst()
                .orElseThrow(() -> new RuntimeException("No .mrpack file found"));

        // Use mc version and loader from the version metadata
        String mcVersion = version.gameVersions.isEmpty() ? "1.21.1" : version.gameVersions.get(0);
        String loader = version.loaders.isEmpty() ? "vanilla" : version.loaders.get(0);

        // Create the instance
        Instance instance = new Instance(project.title, mcVersion, loader);
        Path instanceDir = Paths.get(instance.installPath);
        Files.createDirectories(instanceDir);

        // Download .mrpack
        onProgress.accept("Downloading " + project.title + "...");
        Path mrpackPath = instanceDir.resolve("pack.mrpack");
        downloadFile(mrpackFile.url, mrpackPath);

        // Process mrpack — reads index, downloads mods, copies overrides
        // also fills in the real loader version from the index
        onProgress.accept("Reading modpack index...");
        processMrpack(mrpackPath, instanceDir, instance, onProgress);
        Files.deleteIfExists(mrpackPath);

        // Save to instances list
        instanceManager.addInstance(instance);
        onProgress.accept("Done! \"" + project.title + "\" is ready to play.");
        return instance;
    }

    private static void processMrpack(Path mrpackPath, Path instanceDir,
                                      Instance instance, Consumer<String> onProgress) throws Exception {
        Path tempDir = instanceDir.resolve(".mrpack-temp");
        Files.createDirectories(tempDir);

        // Extract zip
        try (ZipInputStream zis = new ZipInputStream(
                new BufferedInputStream(Files.newInputStream(mrpackPath)))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                Path out = tempDir.resolve(entry.getName()).normalize();
                if (!out.startsWith(tempDir)) { zis.closeEntry(); continue; }
                if (entry.isDirectory()) Files.createDirectories(out);
                else {
                    Files.createDirectories(out.getParent());
                    Files.copy(zis, out, StandardCopyOption.REPLACE_EXISTING);
                }
                zis.closeEntry();
            }
        }

        // Read modrinth.index.json
        Path indexPath = tempDir.resolve("modrinth.index.json");
        if (!Files.exists(indexPath)) throw new RuntimeException("modrinth.index.json not found in mrpack");
        JsonObject index = JsonParser.parseString(Files.readString(indexPath)).getAsJsonObject();

        // Pull the real mc version and loader version from the index
        if (index.has("dependencies")) {
            JsonObject deps = index.getAsJsonObject("dependencies");
            if (deps.has("minecraft"))
                instance.mcVersion = deps.get("minecraft").getAsString();
            if (deps.has("fabric-loader")) {
                instance.modLoader = "fabric";
                instance.modLoaderVersion = deps.get("fabric-loader").getAsString();
            } else if (deps.has("quilt-loader")) {
                instance.modLoader = "quilt";
                instance.modLoaderVersion = deps.get("quilt-loader").getAsString();
            } else if (deps.has("forge")) {
                instance.modLoader = "forge";
                instance.modLoaderVersion = deps.get("forge").getAsString();
            } else if (deps.has("neoforge")) {
                instance.modLoader = "neoforge";
                instance.modLoaderVersion = deps.get("neoforge").getAsString();
            }
        }

        // Download all mods listed in the index
        JsonArray files = index.getAsJsonArray("files");
        int total = files.size(), done = 0;
        onProgress.accept("Downloading mods: 0/" + total);
        for (int i = 0; i < files.size(); i++) {
            JsonObject file = files.get(i).getAsJsonObject();
            String path = file.get("path").getAsString();
            JsonArray downloads = file.getAsJsonArray("downloads");
            if (downloads.isEmpty()) continue;
            String url = downloads.get(0).getAsString();
            Path dest = instanceDir.resolve(path.replace("/", File.separator));
            Files.createDirectories(dest.getParent());
            if (!Files.exists(dest)) downloadFile(url, dest);
            done++;
            if (done % 5 == 0 || done == total)
                onProgress.accept("Downloading mods: " + done + "/" + total);
        }

        // Copy overrides (configs, resource packs, etc.)
        Path overrides = tempDir.resolve("overrides");
        if (Files.exists(overrides)) {
            onProgress.accept("Copying overrides...");
            copyDirectory(overrides, instanceDir);
        }

        // Cleanup
        deleteDirectory(tempDir);
    }

    private static void downloadFile(String url, Path dest)
            throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("User-Agent", "VeloxLauncher/1.0")
                .GET().build();
        http.send(req, HttpResponse.BodyHandlers.ofFile(dest));
    }

    private static void copyDirectory(Path src, Path dest) throws IOException {
        try (var stream = Files.walk(src)) {
            for (Path path : stream.toList()) {
                Path target = dest.resolve(src.relativize(path));
                if (Files.isDirectory(path)) Files.createDirectories(target);
                else Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void deleteDirectory(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder())
                    .forEach(p -> { try { Files.delete(p); } catch (IOException ignored) {} });
        }
    }
}
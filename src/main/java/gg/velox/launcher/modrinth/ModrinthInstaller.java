package gg.velox.launcher.modrinth;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.InstanceManager;
import gg.velox.launcher.util.Downloader;

import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class ModrinthInstaller {

    public static Instance install(ModrinthAPI.ModrinthProject project,
                                   ModrinthAPI.ModrinthVersion version,
                                   InstanceManager instanceManager,
                                   Consumer<String> onProgress) throws Exception {

        // Find the primary .mrpack file
        ModrinthAPI.ModrinthFile mrpackFile = version.files.stream()
                .filter(f -> f.primary || f.filename.endsWith(".mrpack"))
                .findFirst()
                .orElseThrow(() -> new RuntimeException("No .mrpack file found"));

        String mcVersion = version.gameVersions.isEmpty() ? "1.21.1" : version.gameVersions.get(0);
        String loader    = version.loaders.isEmpty() ? "vanilla" : version.loaders.get(0);

        Instance instance = new Instance(project.title, mcVersion, loader);
        instance.modrinthProjectId = project.projectId;
        instance.modrinthVersionId = version.versionId;
        Path instanceDir = Paths.get(instance.installPath);
        Files.createDirectories(instanceDir);

        downloadIcon(project, instance);

        // Download the pack archive (verified against Modrinth's SHA-1).
        onProgress.accept("Downloading " + project.title + "...");
        Path mrpackPath = instanceDir.resolve("pack.mrpack");
        Downloader.fetch(new Downloader.Task(mrpackFile.url, mrpackPath, mrpackFile.sha1, mrpackFile.size));

        onProgress.accept("Reading modpack index...");
        processMrpack(mrpackPath, instanceDir, instance, onProgress);
        Files.deleteIfExists(mrpackPath);

        instanceManager.addInstance(instance);
        onProgress.accept("Done! \"" + project.title + "\" is ready to play.");
        return instance;
    }

    /**
     * Update an existing Modrinth instance in place: the old {@code mods/} folder is
     * replaced by the new pack's mod list, overrides are re-applied; worlds, options
     * and other user data are untouched.
     */
    public static void update(Instance instance,
                              ModrinthAPI.ModrinthVersion newVersion,
                              InstanceManager instanceManager,
                              Consumer<String> onProgress) throws Exception {

        ModrinthAPI.ModrinthFile mrpackFile = newVersion.files.stream()
                .filter(f -> f.primary || f.filename.endsWith(".mrpack"))
                .findFirst()
                .orElseThrow(() -> new RuntimeException("No .mrpack file found"));

        Path instanceDir = Paths.get(instance.installPath);
        Files.createDirectories(instanceDir);

        onProgress.accept("Downloading update...");
        Path mrpackPath = instanceDir.resolve("pack.mrpack");
        Downloader.fetch(new Downloader.Task(mrpackFile.url, mrpackPath, mrpackFile.sha1, mrpackFile.size));

        // Replace the pack-managed mods wholesale; leftovers from the old version
        // would otherwise cause duplicate-mod crashes.
        onProgress.accept("Removing old mods...");
        deleteDirectory(instanceDir.resolve("mods"));

        onProgress.accept("Installing new version...");
        processMrpack(mrpackPath, instanceDir, instance, onProgress);
        Files.deleteIfExists(mrpackPath);

        if (!newVersion.gameVersions.isEmpty()) instance.mcVersion = newVersion.gameVersions.get(0);
        instance.modrinthVersionId = newVersion.versionId;
        instanceManager.updateInstance(instance);
        onProgress.accept("Updated \"" + instance.name + "\" to " + newVersion.versionNumber);
    }

    private static void downloadIcon(ModrinthAPI.ModrinthProject project, Instance instance) {
        if (project.iconUrl == null) return;
        try {
            Downloader.fetch(new Downloader.Task(project.iconUrl, instance.iconFile()));
        } catch (Exception ignored) {
            // Icon is cosmetic — never fail an install over it.
        }
    }

    private static void processMrpack(Path mrpackPath, Path instanceDir,
                                      Instance instance, Consumer<String> onProgress) throws Exception {
        Path tempDir = instanceDir.resolve(".mrpack-temp");
        Files.createDirectories(tempDir);

        // Extract zip (guard against zip-slip — fail hard on a malicious entry
        // rather than silently skipping it).
        try (ZipInputStream zis = new ZipInputStream(
                new BufferedInputStream(Files.newInputStream(mrpackPath), 65536))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                Path out = tempDir.resolve(entry.getName()).normalize();
                if (!out.startsWith(tempDir))
                    throw new IOException("Unsafe mrpack entry (zip-slip): " + entry.getName());
                if (entry.isDirectory()) {
                    Files.createDirectories(out);
                } else {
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

        // Queue every mod for a parallel, verified download (was sequential before).
        JsonArray files = index.getAsJsonArray("files");
        List<Downloader.Task> tasks = new ArrayList<>(files.size());
        for (int i = 0; i < files.size(); i++) {
            JsonObject file = files.get(i).getAsJsonObject();
            JsonArray downloads = file.getAsJsonArray("downloads");
            if (downloads.isEmpty()) continue;

            // The mrpack spec requires validating these paths — a malicious pack
            // could otherwise write anywhere on disk via "path": "../../…".
            String relPath = file.get("path").getAsString();
            Path dest = instanceDir.resolve(relPath.replace("/", File.separator)).normalize();
            if (!dest.startsWith(instanceDir.normalize()))
                throw new IOException("Unsafe mrpack file path: " + relPath);
            String sha1 = null;
            if (file.has("hashes") && file.getAsJsonObject("hashes").has("sha1"))
                sha1 = file.getAsJsonObject("hashes").get("sha1").getAsString();
            long size = file.has("fileSize") ? file.get("fileSize").getAsLong() : -1;
            tasks.add(new Downloader.Task(downloads.get(0).getAsString(), dest, sha1, size));
        }

        int total = tasks.size();
        onProgress.accept("Downloading mods: 0/" + total);
        Downloader.fetchAll(tasks, (done, t) -> {
            if (done % 5 == 0 || done == t) onProgress.accept("Downloading mods: " + done + "/" + t);
        });

        // Copy overrides (configs, resource packs, etc.)
        Path overrides = tempDir.resolve("overrides");
        if (Files.exists(overrides)) {
            onProgress.accept("Copying overrides...");
            copyDirectory(overrides, instanceDir);
        }

        deleteDirectory(tempDir);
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

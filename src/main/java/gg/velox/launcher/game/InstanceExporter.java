package gg.velox.launcher.game;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Share an instance as a single {@code .volexpack} zip (mods, configs, options,
 * resource packs — everything needed to reproduce the setup) and import one
 * back into a fresh instance. Worlds, logs and backups are excluded to keep
 * packs small and shareable.
 */
public final class InstanceExporter {

    /** Metadata entry inside the zip that makes it a Volex export. */
    private static final String META_ENTRY = "volex-instance.json";

    /** Folders that don't belong in a shared pack. */
    private static final Set<String> EXCLUDED_TOP_LEVEL = Set.of(
            "saves", "logs", "crash-reports", "backups", ".mrpack-temp", "screenshots");

    private InstanceExporter() {}

    public static Path export(Instance instance, Path destZip) throws IOException {
        Path root = Paths.get(instance.installPath);
        if (!Files.isDirectory(root))
            throw new IOException("Instance folder doesn't exist yet — launch it once first.");

        Files.createDirectories(destZip.getParent());
        try (ZipOutputStream zos = new ZipOutputStream(
                new BufferedOutputStream(Files.newOutputStream(destZip), 65536))) {

            zos.putNextEntry(new ZipEntry(META_ENTRY));
            zos.write(metadataFor(instance).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zos.closeEntry();

            try (var walk = Files.walk(root)) {
                for (Path p : walk.filter(Files::isRegularFile).toList()) {
                    Path rel = root.relativize(p);
                    String top = rel.getName(0).toString().toLowerCase();
                    if (EXCLUDED_TOP_LEVEL.contains(top)) continue;
                    zos.putNextEntry(new ZipEntry(rel.toString().replace('\\', '/')));
                    Files.copy(p, zos);
                    zos.closeEntry();
                }
            }
        }
        return destZip;
    }

    /** Create a brand-new instance from a {@code .volexpack}. */
    public static Instance importPack(Path zip) throws IOException {
        JsonObject meta = readMetadata(zip);
        if (meta == null)
            throw new IOException("Not a Volex instance pack (missing " + META_ENTRY + ").");

        Instance instance = new Instance(
                meta.get("name").getAsString(),
                meta.get("mcVersion").getAsString(),
                meta.has("modLoader") ? meta.get("modLoader").getAsString() : "vanilla");
        if (meta.has("modLoaderVersion") && !meta.get("modLoaderVersion").isJsonNull())
            instance.modLoaderVersion = meta.get("modLoaderVersion").getAsString();
        if (meta.has("allocatedRamMb")) instance.allocatedRamMb = meta.get("allocatedRamMb").getAsInt();
        if (meta.has("jvmProfile")) instance.jvmProfile = meta.get("jvmProfile").getAsString();

        Path dest = Paths.get(instance.installPath);
        Files.createDirectories(dest);
        try (ZipInputStream zis = new ZipInputStream(
                new BufferedInputStream(Files.newInputStream(zip), 65536))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.getName().equals(META_ENTRY) || entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                Path out = dest.resolve(entry.getName()).normalize();
                if (!out.startsWith(dest))
                    throw new IOException("Unsafe pack entry (zip-slip): " + entry.getName());
                Files.createDirectories(out.getParent());
                Files.copy(zis, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                zis.closeEntry();
            }
        }
        return instance;
    }

    private static JsonObject metadataFor(Instance instance) {
        JsonObject meta = new JsonObject();
        meta.addProperty("format", 1);
        meta.addProperty("name", instance.name);
        meta.addProperty("mcVersion", instance.mcVersion);
        meta.addProperty("modLoader", instance.modLoader);
        if (instance.modLoaderVersion != null)
            meta.addProperty("modLoaderVersion", instance.modLoaderVersion);
        meta.addProperty("allocatedRamMb", instance.allocatedRamMb);
        meta.addProperty("jvmProfile", instance.jvmProfile);
        return meta;
    }

    private static JsonObject readMetadata(Path zip) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(
                new BufferedInputStream(Files.newInputStream(zip), 65536))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.getName().equals(META_ENTRY)) {
                    String json = new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    return JsonParser.parseString(json).getAsJsonObject();
                }
                zis.closeEntry();
            }
        }
        return null;
    }
}

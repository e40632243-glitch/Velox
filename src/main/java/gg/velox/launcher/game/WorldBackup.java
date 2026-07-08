package gg.velox.launcher.game;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Zips an instance's {@code saves/} into {@code backups/worlds-<stamp>.zip}.
 * Used by the Edit dialog's manual button and by the optional
 * back-up-before-every-launch setting — the insurance policy for hardcore
 * worlds, where a crash mid-save is unrecoverable.
 */
public final class WorldBackup {

    /** Keep this many launch-triggered backups per instance; older ones rotate out. */
    private static final int KEEP = 5;

    private WorldBackup() {}

    /** @return the created zip, or null when there are no worlds to back up */
    public static Path backupAll(Instance instance) throws IOException {
        Path saves = Paths.get(instance.installPath, "saves");
        if (!Files.isDirectory(saves)) return null;
        try (var s = Files.list(saves)) {
            if (s.findAny().isEmpty()) return null;
        }

        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        Path zipFile = Paths.get(instance.installPath, "backups", "worlds-" + stamp + ".zip");
        Files.createDirectories(zipFile.getParent());

        try (ZipOutputStream zos = new ZipOutputStream(
                new BufferedOutputStream(Files.newOutputStream(zipFile), 65536));
             var walk = Files.walk(saves)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                zos.putNextEntry(new ZipEntry(
                        saves.relativize(p).toString().replace('\\', '/')));
                Files.copy(p, zos);
                zos.closeEntry();
            }
        }
        rotate(zipFile.getParent());
        return zipFile;
    }

    /** Launch-triggered backups accumulate fast — keep the newest {@link #KEEP}. */
    private static void rotate(Path backupsDir) {
        try (var stream = Files.list(backupsDir)) {
            var zips = stream
                    .filter(p -> p.getFileName().toString().matches("worlds-\\d{8}-\\d{6}\\.zip"))
                    .sorted()
                    .toList();
            for (int i = 0; i < zips.size() - KEEP; i++)
                Files.deleteIfExists(zips.get(i));
        } catch (IOException ignored) {}
    }
}

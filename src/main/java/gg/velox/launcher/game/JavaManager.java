package gg.velox.launcher.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class JavaManager {

    private static final Path JAVA_DIR =
            Paths.get(System.getProperty("user.home"), ".velox", "java");
    private static final HttpClient http = HttpClient.newBuilder()
            .followRedirects(java.net.http.HttpClient.Redirect.ALWAYS)
            .build();

    public static String resolveJava(int majorVersion, Consumer<String> onProgress)
            throws IOException, InterruptedException {

        // 1. Check our own cache
        Path javaHome = JAVA_DIR.resolve("jdk-" + majorVersion);
        if (Files.exists(javaHome)) {
            Path cached = findJavaExe(javaHome);
            if (cached != null) {
                onProgress.accept("Java " + majorVersion + " cached.");
                return cached.toString();
            }
        }

        // 2. Check system installs
        String system = findSystemJava(majorVersion);
        if (system != null) {
            onProgress.accept("Using system Java " + majorVersion + ": " + system);
            return system;
        }

        // 3. Download from Adoptium
        onProgress.accept("Looking up Java " + majorVersion + " on Adoptium...");
        String url = fetchDownloadUrl(majorVersion);
        onProgress.accept("Downloading Java " + majorVersion + " — this will take a minute...");

        Files.createDirectories(JAVA_DIR);
        Path zipPath = JAVA_DIR.resolve("jdk-" + majorVersion + ".zip");

        // Delete any partial download
        Files.deleteIfExists(zipPath);

        // Download directly to file, following redirects
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("User-Agent", "VeloxLauncher/1.0")
                .GET()
                .build();

        HttpResponse<Path> resp = http.send(req, HttpResponse.BodyHandlers.ofFile(zipPath));
        long size = Files.size(zipPath);
        onProgress.accept("Downloaded " + (size / 1024 / 1024) + " MB");

        if (size < 1_000_000) {
            String body = Files.readString(zipPath);
            Files.deleteIfExists(zipPath);
            throw new RuntimeException("Java download failed (got " + size + " bytes): " + body);
        }

        // Extract
        onProgress.accept("Extracting Java " + majorVersion + "...");
        Files.createDirectories(javaHome);
        extractZip(zipPath, javaHome);
        Files.deleteIfExists(zipPath);

        // Find java.exe anywhere inside extracted dir
        Path found = findJavaExe(javaHome);
        if (found == null) {
            // Log what's there so we can debug
            StringBuilder sb = new StringBuilder();
            try (var s = Files.walk(javaHome).limit(40)) {
                s.forEach(p -> sb.append("\n  ").append(p));
            }
            throw new RuntimeException(
                    "java.exe not found after extraction. Tree:" + sb);
        }

        onProgress.accept("Java " + majorVersion + " ready.");
        return found.toString();
    }

    private static String fetchDownloadUrl(int majorVersion)
            throws IOException, InterruptedException {
        String api = "https://api.adoptium.net/v3/assets/latest/" + majorVersion
                + "/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(api))
                .header("User-Agent", "VeloxLauncher/1.0")
                .GET()
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        JsonArray arr = JsonParser.parseString(resp.body()).getAsJsonArray();
        if (arr.isEmpty())
            throw new RuntimeException("Adoptium has no Java " + majorVersion + " for windows/x64");
        JsonObject binary = arr.get(0).getAsJsonObject().getAsJsonObject("binary");
        JsonObject pkg = binary.getAsJsonObject("package");
        return pkg.get("link").getAsString();
    }

    private static String findSystemJava(int majorVersion) {
        String[] roots = {
                System.getenv("JAVA_HOME"),
                "C:\\Program Files\\Eclipse Adoptium",
                "C:\\Program Files\\Microsoft",
                "C:\\Program Files\\Java",
                System.getProperty("user.home") + "\\.jdks"
        };
        for (String root : roots) {
            if (root == null) continue;
            File dir = new File(root);
            if (!dir.exists()) continue;
            // root itself might be the JDK
            File direct = new File(dir, "bin\\java.exe");
            if (direct.exists() && root.contains(String.valueOf(majorVersion)))
                return direct.getAbsolutePath();
            // subdirectories
            File[] children = dir.listFiles();
            if (children == null) continue;
            for (File child : children) {
                File exe = new File(child, "bin\\java.exe");
                if (exe.exists() && child.getName().contains(String.valueOf(majorVersion)))
                    return exe.getAbsolutePath();
            }
        }
        return null;
    }

    private static void extractZip(Path zipFile, Path targetDir) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(
                new BufferedInputStream(Files.newInputStream(zipFile), 65536))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                // Strip the top-level folder from zip paths
                // e.g. "jdk-25+XX/bin/java.exe" -> "bin/java.exe"
                String name = entry.getName();
                int slash = name.indexOf('/');
                if (slash >= 0) name = name.substring(slash + 1);
                if (name.isEmpty()) { zis.closeEntry(); continue; }

                Path out = targetDir.resolve(name).normalize();
                if (!out.startsWith(targetDir))
                    throw new IOException("Zip slip: " + entry.getName());

                if (entry.isDirectory()) {
                    Files.createDirectories(out);
                } else {
                    Files.createDirectories(out.getParent());
                    Files.copy(zis, out, StandardCopyOption.REPLACE_EXISTING);
                }
                zis.closeEntry();
            }
        }
    }

    private static Path findJavaExe(Path root) throws IOException {
        if (!Files.exists(root)) return null;
        // First try the expected location directly
        Path expected = root.resolve("bin").resolve("java.exe");
        if (Files.exists(expected)) return expected;
        // Fall back to walking the tree
        try (var stream = Files.walk(root)) {
            return stream
                    .filter(p -> p.getFileName().toString().equals("java.exe"))
                    .filter(p -> p.getParent().getFileName().toString().equals("bin"))
                    .findFirst()
                    .orElse(null);
        }
    }
}
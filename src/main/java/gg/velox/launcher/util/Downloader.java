package gg.velox.launcher.util;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Robust file downloader.
 *
 * <p>Every download is:
 * <ul>
 *   <li><b>Verified</b> — if a SHA-1 is known (Mojang/Modrinth provide one for
 *       every artifact) the finished file is checksummed; a cached file that
 *       fails the check is re-downloaded. This is the fix for the class of
 *       "corrupt jar / game won't start and never self-heals" bugs.</li>
 *   <li><b>Atomic</b> — bytes land in a {@code .part} sibling and are only
 *       moved into place after verification, so a killed process or dropped
 *       connection can never leave a truncated file that later passes an
 *       existence check.</li>
 *   <li><b>Retried</b> — transient network failures retry a few times.</li>
 * </ul>
 *
 * <p>Batches run on virtual threads bounded by a {@link Semaphore}, replacing
 * the old fixed 64-thread pools. Concurrency is capped at a CDN-friendly level
 * rather than spawning dozens of OS threads that mostly wait on IO.
 */
public final class Downloader {

    /** A single file to fetch. {@code sha1}/{@code size} may be null/-1 if unknown. */
    public record Task(String url, Path dest, String sha1, long size) {
        public Task(String url, Path dest) { this(url, dest, null, -1); }
    }

    /** Progress callback: (completed, total). */
    public interface Progress { void update(int done, int total); }

    private static final int MAX_CONCURRENCY = 24;
    private static final int MAX_RETRIES = 3;
    private static final Semaphore GATE = new Semaphore(MAX_CONCURRENCY);

    private Downloader() {}

    /**
     * Download every task, bounded and in parallel. Failures are collected and
     * surfaced as one exception <b>after</b> the batch — the launcher must not
     * start the game with missing files (the old code logged a warning and
     * launched anyway, producing a cryptic in-game crash).
     */
    public static void fetchAll(List<Task> tasks, Progress progress) throws IOException {
        // Mojang asset indexes list the same object under many names, producing
        // duplicate destinations — dedupe or concurrent fetches race on the file.
        java.util.LinkedHashMap<Path, Task> unique = new java.util.LinkedHashMap<>();
        for (Task t : tasks) unique.putIfAbsent(t.dest(), t);
        tasks = new ArrayList<>(unique.values());

        if (tasks.isEmpty()) return;
        AtomicInteger done = new AtomicInteger();
        int total = tasks.size();
        List<String> failures = new ArrayList<>();

        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>(total);
            for (Task t : tasks) {
                futures.add(exec.submit(() -> {
                    GATE.acquire();
                    try {
                        fetch(t);
                    } finally {
                        GATE.release();
                    }
                    if (progress != null) progress.update(done.incrementAndGet(), total);
                    return null;
                }));
            }
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (ExecutionException e) {
                    Throwable c = e.getCause();
                    synchronized (failures) { failures.add(c == null ? e.toString() : c.getMessage()); }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Download interrupted", e);
                }
            }
        }

        if (!failures.isEmpty()) {
            int show = Math.min(failures.size(), 8);
            throw new IOException(failures.size() + " download(s) failed:\n  "
                    + String.join("\n  ", failures.subList(0, show))
                    + (failures.size() > show ? "\n  …" : ""));
        }
    }

    /**
     * Download one file if it is missing or fails its checksum. Safe to call
     * for a single file (e.g. a modpack archive) — no batch/gate required.
     */
    public static void fetch(Task t) throws IOException, InterruptedException {
        if (isValid(t.dest(), t.sha1(), t.size())) return;

        Files.createDirectories(t.dest().getParent());
        // Unique .part name so two threads fetching the same dest (possible when
        // fetch() is called outside a deduped batch) never interleave writes.
        Path part = t.dest().resolveSibling(t.dest().getFileName() + "."
                + Long.toHexString(Thread.currentThread().threadId()) + ".part");

        IOException last = null;
        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            try {
                HttpResponse<InputStream> res = Http.client().send(
                        Http.request(t.url()).GET().build(),
                        HttpResponse.BodyHandlers.ofInputStream());
                if (res.statusCode() / 100 != 2)
                    throw new IOException("HTTP " + res.statusCode() + " for " + t.url());
                try (InputStream in = res.body()) {
                    Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
                }
                if (t.size() >= 0 && Files.size(part) != t.size())
                    throw new IOException("size mismatch for " + t.dest().getFileName());
                if (t.sha1() != null && !t.sha1().equalsIgnoreCase(sha1(part)))
                    throw new IOException("checksum mismatch for " + t.dest().getFileName());

                Files.move(part, t.dest(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (IOException e) {
                last = e;
                Files.deleteIfExists(part);
                // A concurrent fetch may have won the race and installed a valid
                // copy — that's success, not a failure worth retrying.
                if (isValid(t.dest(), t.sha1(), t.size())) return;
                if (attempt < MAX_RETRIES) Thread.sleep(200L * attempt);
            }
        }
        throw new IOException("failed after " + MAX_RETRIES + " attempts: "
                + t.dest().getFileName() + " (" + (last == null ? "?" : last.getMessage()) + ")", last);
    }

    /**
     * A cached file is trusted only if it exists and matches whatever we know
     * about it. Size is a cheap {@code stat}; SHA-1 is a full read. Callers pass
     * a SHA-1 for jars/libraries (worth the full check) but only a size for the
     * thousands of tiny asset files, so re-launches stay fast while still
     * catching truncated downloads.
     */
    private static boolean isValid(Path file, String sha1, long size) {
        if (!Files.exists(file)) return false;
        try {
            if (size >= 0 && Files.size(file) != size) return false;
            if (sha1 != null && !sha1.equalsIgnoreCase(sha1(file))) return false;
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static String sha1(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder(40);
            for (byte b : md.digest()) sb.append(Character.forDigit((b >> 4) & 0xF, 16))
                                          .append(Character.forDigit(b & 0xF, 16));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-1 unavailable", e); // never happens on a standard JRE
        }
    }
}

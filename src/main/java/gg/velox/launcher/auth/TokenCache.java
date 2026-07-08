package gg.velox.launcher.auth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Persists signed-in accounts to {@code ~/.velox/accounts.json}.
 *
 * <p>Now supports <b>multiple accounts</b> with one marked active. The legacy
 * single-profile {@code token.json} is migrated automatically on first load.
 * All methods are synchronized on the class — they're called from both the FX
 * thread and auth worker threads.
 */
public class TokenCache {

    private static final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DIR = Paths.get(System.getProperty("user.home"), ".velox");
    private static final Path ACCOUNTS_FILE = DIR.resolve("accounts.json");
    private static final Path LEGACY_FILE = DIR.resolve("token.json");

    private static class Store {
        @SerializedName("activeUuid") String activeUuid;
        @SerializedName("accounts")  List<MinecraftProfile> accounts = new ArrayList<>();
    }

    /** Upsert by uuid and mark it the active account. */
    public static synchronized void save(MinecraftProfile profile) {
        Store store = read();
        store.accounts.removeIf(a -> a.uuid != null && a.uuid.equals(profile.uuid));
        store.accounts.add(profile);
        store.activeUuid = profile.uuid;
        write(store);
    }

    /**
     * Upsert by uuid WITHOUT touching the active slot (unless no account is
     * active yet). Background token refreshes use this so a slow refresh of
     * account A can't steal "active" from account B the user just switched to.
     */
    public static synchronized void update(MinecraftProfile profile) {
        Store store = read();
        store.accounts.removeIf(a -> a.uuid != null && a.uuid.equals(profile.uuid));
        store.accounts.add(profile);
        if (store.activeUuid == null) store.activeUuid = profile.uuid;
        write(store);
    }

    /** The active account, or null if none. */
    public static synchronized MinecraftProfile load() {
        Store store = read();
        if (store.activeUuid != null) {
            for (MinecraftProfile a : store.accounts)
                if (store.activeUuid.equals(a.uuid)) return a;
        }
        return store.accounts.isEmpty() ? null : store.accounts.get(0);
    }

    /** Every saved account, active first. */
    public static synchronized List<MinecraftProfile> loadAll() {
        Store store = read();
        List<MinecraftProfile> out = new ArrayList<>(store.accounts);
        if (store.activeUuid != null)
            out.sort((a, b) -> Boolean.compare(
                    store.activeUuid.equals(b.uuid), store.activeUuid.equals(a.uuid)));
        return out;
    }

    public static synchronized void setActive(String uuid) {
        Store store = read();
        store.activeUuid = uuid;
        write(store);
    }

    /** Remove one account; if it was active, the first remaining becomes active. */
    public static synchronized void remove(String uuid) {
        Store store = read();
        store.accounts.removeIf(a -> uuid != null && uuid.equals(a.uuid));
        if (uuid != null && uuid.equals(store.activeUuid))
            store.activeUuid = store.accounts.isEmpty() ? null : store.accounts.get(0).uuid;
        write(store);
    }

    /** Sign out the active account (kept for existing callers). */
    public static synchronized void clear() {
        MinecraftProfile active = load();
        if (active != null) remove(active.uuid);
    }

    private static Store read() {
        try {
            if (Files.exists(ACCOUNTS_FILE)) {
                Store s = gson.fromJson(Files.readString(ACCOUNTS_FILE), Store.class);
                if (s != null) {
                    if (s.accounts == null) s.accounts = new ArrayList<>();
                    return s;
                }
            }
            // One-time migration from the pre-multi-account format.
            if (Files.exists(LEGACY_FILE)) {
                MinecraftProfile legacy =
                        gson.fromJson(Files.readString(LEGACY_FILE), MinecraftProfile.class);
                Store s = new Store();
                if (legacy != null) {
                    s.accounts.add(legacy);
                    s.activeUuid = legacy.uuid;
                }
                write(s);
                Files.deleteIfExists(LEGACY_FILE);
                return s;
            }
        } catch (IOException | com.google.gson.JsonSyntaxException e) {
            System.err.println("[TokenCache] Failed to load: " + e.getMessage());
            // Preserve the unreadable file — returning an empty store means the
            // next write would otherwise permanently destroy every account.
            try {
                if (Files.exists(ACCOUNTS_FILE)) {
                    Files.copy(ACCOUNTS_FILE, ACCOUNTS_FILE.resolveSibling("accounts.json.corrupt"),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    System.err.println("[TokenCache] Backed up unreadable file to accounts.json.corrupt");
                }
            } catch (IOException ignored) {}
        }
        return new Store();
    }

    private static void write(Store store) {
        try {
            Files.createDirectories(DIR);
            Path tmp = ACCOUNTS_FILE.resolveSibling("accounts.json.tmp");
            Files.writeString(tmp, gson.toJson(store));
            try {
                Files.move(tmp, ACCOUNTS_FILE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailed) {
                // Windows: AV/indexer can hold the target briefly — a plain
                // replace is better than silently losing a fresh refresh token
                // (Microsoft rotates them; the on-disk one may already be dead).
                Files.move(tmp, ACCOUNTS_FILE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            System.err.println("[TokenCache] Failed to save: " + e.getMessage());
        }
    }
}

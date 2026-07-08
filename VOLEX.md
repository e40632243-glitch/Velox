# VOLEX — Session Report & Handoff Notes

> Full codebase review + optimization/feature pass. Written for the next session — read this first.

## Naming convention (important)

- **Volex** = the brand. Everything user-facing: window title, login screen, Discord presence, log prefixes, jpackage installer name, pom `<name>`.
- **velox** = the internal name. Package `gg.velox.launcher`, artifact id, data folder `~/.velox`, CSS file `css/velox.css`, main class `VeloxApp`.
- This split is **intentional** — do not "fix" it by renaming packages or the data dir (renaming `~/.velox` would orphan every user's instances, tokens and JDKs).

## How to build / run

```powershell
# JAVA_HOME must be set first (nothing global is configured on this machine):
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\ms-21.0.11"
.\mvnw.cmd compile          # build
.\mvnw.cmd javafx:run       # run the launcher
.\mvnw.cmd javafx:jlink javafx:jpackage   # Windows installer (needs WiX + logo.ico, see Known Issues)
```

Stack: Java 21, JavaFX 21 (Maven), Gson. No FXML in practice (the one `hello-view.fxml` is leftover template cruft). All UI is built in code, styled by `src/main/resources/css/velox.css` (dark red/black theme, `#dc2626` accent).

## Architecture map

| Area | Files | Notes |
|---|---|---|
| Entry | `VeloxApp` | Undecorated stage → LoginScreen → MainWindow |
| Auth | `MicrosoftAuth`, `TokenCache`, `MinecraftProfile`, `SkinService` | MS OAuth (loopback :8080 w/ ephemeral fallback) → XBL → XSTS → MC token; refresh-token silent login |
| Game | `GameLauncher`, `VersionManifest`, `JavaManager`, `ModLoaderApi`, `Instance`, `InstanceManager` | Mojang piston-meta, parallel verified downloads, Adoptium auto-JDK, Fabric/Quilt |
| Modrinth | `ModrinthAPI`, `ModrinthInstaller` | Modpack search + `.mrpack` install (zip-slip guarded) |
| Util | `Http` (shared HttpClient), `Downloader` (SHA-1-verified, atomic, retried, bounded), `JvmArgs` (3 GC profiles), `DiscordRPC` (raw named-pipe IPC) |
| UI | `MainWindow`, `LoginScreen`, `Animations`, `WindowResizer`, `AddInstanceDialog`, `EditInstanceDialog`, `views/*` (Home, Instances, Modrinth, Servers, News, Console, Profile, Settings) |

The codebase had already received one optimization pass before this session (single shared `HttpClient`, verified/atomic `Downloader`, singleton `InstanceManager` with atomic saves, cleaned-up `JvmArgs` with potato/balanced/max_fps profiles, memoized version manifest). This session built on top of that.

## Bugs found & fixed this session

1. **`ModrinthView.java` was in the wrong directory** — declared `package gg.velox.launcher.ui.views` but lived in `modrinth/`. Compiled by luck; moved to `ui/views/`.
2. **Discord RPC never closed on exit** — the custom title-bar ✕ calls `stage.close()`, which does *not* fire `onCloseRequest`, so `DiscordRPC.stop()` never ran. Moved cleanup to `Application.stop()`, which runs on every exit path.
3. **Discord presence states were dead code** — `setLaunching` / `setPlaying` / `setBrowsingModrinth` existed but were never called. Now wired: launching → playing (with instance name/version/loader) → idle on game exit; browsing-Modrinth on that tab. Added a `playing` guard so launcher navigation can't clobber the "Playing …" status mid-game.
4. **Window could never be resized** — the stage is `UNDECORATED`, which removes OS resize handles; `setMinWidth/Height` implied resizability that didn't exist. New `WindowResizer` adds 6px edge/corner drag zones with proper cursors.
5. **Forge/NeoForge instances crashed cryptically** — any non-vanilla loader was routed through the *Fabric* meta API, so Forge picks (offered in Add Instance, or via Forge `.mrpack`s) died with an opaque 404 at launch. Now fails fast with a clear "not supported yet — use Fabric/Quilt" message.
6. **Settings froze the UI** — folder-size calculation walked all of `~/.velox` (potentially GBs) on the FX thread every time Settings opened. Now computed on a background thread ("calculating…" placeholder).
7. **ServersView launched with a fake dev token even when signed in**, and discarded all launch logs. Now uses the real profile and streams to the Console view.
8. **Console grew without bound** — long sessions would accumulate unlimited log text. Capped at 2000 lines (trims oldest 500 in one pass).
9. **Deleting an instance was instant and silent** — one misclick removed it, and its folder (worlds!) was orphaned on disk forever. Now a styled confirmation offers *Remove Only* / *Remove + Delete Files* / *Cancel*.
10. **`Instance.lastPlayed` was never written** — "Most recent instance" on Home actually meant "last added". Launching now records `lastPlayed`; Home sorts by it.
11. **Auth code wasn't URL-encoded** in the OAuth token exchange body.
12. **Add Instance dialog was unstyled** — plain white default JavaFX. Now themed (stylesheet attached, form/button classes).

## Features added this session

- **Edit Instance dialog** (✎ on each card): rename, RAM slider, JVM performance profile, Open Folder. Previously an instance was frozen with creation-time defaults forever.
- **Home hero ▶ LAUNCH actually launches** the most-recent instance (previously it just navigated to the Instances tab).
- **Live "● Running" state** on the play button until the game process exits, with the exit code logged to the console (`GameLauncher.launch` now returns the `Process`).
- **"Played Xm/h/d ago"** on Home cards and hero, from the new `lastPlayed` tracking.
- **Console: Copy button** (whole log to clipboard).
- **Animations pass**: view switching now fades+slides; login screen has a staggered entrance; News articles and Server cards got the stagger + hover treatment the other views already had.
- **CSS**: new styles for ChoiceBox, RadioButton, CheckBox, dialog forms (`.dialog-root`, `.form-label`, `.form-title`) — these controls were unstyled before.
- **Home stats** now show the real default JVM profile instead of hardcoded "Aikar's".
- `InstanceManager` gained `updateInstance` (in-place, order-preserving) and `touchLastPlayed`.
- **`logo.ico` generated** from `logo.png` (256/64/48/32/16 px, PNG-compressed entries) — jpackage can now build the Windows installer.
- **Dead dependencies removed**: `javafx-fxml`, ControlsFX, Ikonli (×2) were declared and jlinked but never imported anywhere; `hello-view.fxml` template leftover deleted. Smaller image, faster startup.
- **Taskbar-aware maximize** — `setMaximized` on an undecorated stage covers the Windows taskbar, so the title bar now snaps to the screen's *visual* bounds and restores previous geometry on toggle (double-click works too).
- **Title-bar dedup** — the placeholder and real title bars were near-identical copies; now one builder that reads the owner stage lazily.

## Feature wave 2 ("go crazy" pass)

- **Quick Play server join** — Servers ▶ Play now boots the game straight onto the server: `--quickPlayMultiplayer` on 1.20+, `--server/--port` on older versions (`GameLauncher.serverJoinArgs`). The copy-IP-and-Direct-Connect dialog is gone.
- **Mod manager per instance** (`ModsDialog`, "Mods" on each card): lists `mods/` with enable/disable (renames to `.jar.disabled`), delete, open-folder — plus a **Browse Modrinth** tab that searches mods filtered to the instance's loader + MC version and installs the newest compatible version (SHA-1 verified).
- **Modpack updates** — instances installed from Modrinth store `modrinthProjectId`/`modrinthVersionId`; cards check for newer versions (session-cached) and show a green **⬆ version** badge. One click runs `ModrinthInstaller.update`: wipes pack-managed `mods/`, re-applies the new pack + overrides, keeps worlds/options.
- **Real download progress bar** on instance cards during launch (new `onFraction` callback threaded from `Downloader` through `GameLauncher`), indeterminate during non-download phases.
- **Multiple accounts** — `TokenCache` rewrote to `accounts.json` (list + active uuid, auto-migrates legacy `token.json`). Profile view gained a *Saved Accounts* section: switch (with background token refresh), remove, add account. Sign-out falls back to the next saved account.
- **Toast notifications** (`Toast.show/error`, bottom-right, animated) — replaces blocking Alerts for copy/install/update/backup/crash feedback.
- **Instance icons** — Modrinth pack icons downloaded at install time (`volex-icon.png`) and shown on Instances + Home cards (hero shows it at 56px); manual instances get a stable colored-letter tile (`InstanceIcons`).
- **World backups** — Edit Instance → *Backup Worlds* zips `saves/` to `backups/worlds-<timestamp>.zip` off-thread.
- **Colored console** — rewritten as a virtualized ListView: errors red, warnings yellow, launcher lines green; auto-scroll toggle; 5000-line cap; copy-all.
- **Instance search box** in the Instances header (live filter).
- **Crash toast** — non-zero game exit pops "crashed (exit N) — see Console".
- **System-RAM-aware settings** — RAM slider max = physical RAM − 2 GB (requires `jdk.management`).
- **CSS** — fixed **`.hero-card` which was referenced by three views but never defined** (hero sections had no card styling at all); new styles for progress bar, update badge, toasts, console list, tabs.
- `ModrinthAPI` gained `searchProjects(type, …)` and loader/version-filtered `getVersions`.

## Feature wave 3 — FPS / performance

- **`FpsOptimizer`** (`game/FpsOptimizer.java`) — one-click install of the community performance suite from Modrinth, matched to loader + MC version: Fabric API, **Sodium** (renderer rewrite, the big win), Lithium, FerriteCore, EntityCulling, ImmediatelyFast, Krypton, ModernFix, Dynamic FPS. Skips already-installed mods (filename match), falls back to Fabric builds for Quilt, reports installed/skipped/unavailable.
- **⚡ button on every instance card** — for Fabric/Quilt installs the suite; for **vanilla instances it attaches the latest Fabric loader first** (with a clear confirmation), which is the only legitimate way vanilla gets a massive FPS jump. Forge instances get a polite refusal.
- **Add Instance dialog** — "⚡ Install FPS boost mods" checkbox (default on) appears when Fabric/Quilt is selected; mods download in the background after creation.
- **Performance `options.txt` seeding** — first launch of a fresh instance writes VSync off, maxFps 260 (uncapped), fast graphics, renderDistance 10, simulationDistance 8, reduced particles, no entity shadows, fast clouds. **Only when options.txt doesn't exist** — user settings are never overwritten. Unknown keys are ignored by older MC versions.
- **Process priority boost** — after spawning the game, its Windows priority is raised via PowerShell (`High` for the max_fps JVM profile, `AboveNormal` otherwise) so background apps can't steal frames. Best-effort, silent on failure.
- These stack with the existing per-instance JVM profiles (Aikar G1 / potato / generational-ZGC max_fps) from the first optimization pass.

## Feature wave 4 — "do everything" pass

- **Playtime tracking** — sessions are timed (launch → exit) and accumulated in `Instance.playtimeMs`; shown on instance cards ("3.5h played") and as a TIME PLAYED stat on Home.
- **Offline mode** — the login screen's dev-skip became a real "Play offline" flow: pick a username (validated, remembered in prefs), UUID derived the same way vanilla servers do (`OfflinePlayer:<name>`), works for singleplayer.
- **Import .minecraft** — button in the Instances header points a Volex instance at the official launcher's folder (worlds, resource packs and options come along; folder is referenced, not copied). **Delete-guard**: "Remove + Delete Files" only ever erases folders inside `~/.velox/instances` — imported/external folders are never touched.
- **Modrinth filters + pagination** — loader (Fabric/Quilt/Forge/NeoForge) and MC version dropdowns feed the existing facet search; "Load more" pages 20 at a time.
- **Skin library** — save the active skin under a name in `~/.velox/skins.json`, one-click re-apply (with token refresh), remove. Lives under Profile → Skin. Needed `opens gg.velox.launcher.ui.views to com.google.gson`.
- **Minimize while playing** — new Behavior setting (default on): launcher iconifies when the game starts and restores when it exits.
- **Crash-report surfacing** — on a non-zero exit the newest file in `crash-reports/` is located and its first 12 lines are echoed into the console alongside the crash toast.
- **Instance tools** — Edit dialog gained **Duplicate** (same version/loader/RAM/profile, fresh folder) and a **Screenshots** folder shortcut.

## Feature wave 5 — "leave other clients" pass

- **⚡ Instant Play** — first-run hero button: one click fetches the latest release, attaches Fabric, installs the full FPS suite and launches. Zero decisions from install to playing (`MainWindow.instantPlay`).
- **Live server status** — real Server List Ping implementation (`util/ServerPinger`, handshake → status JSON): server cards show actual online counts + latency, or a red "offline" dot. Replaces the hardcoded player counts.
- **Custom servers** — "+ Add Server" on the Servers tab (name + address dialogs), persisted to `~/.velox/custom-servers.json`, own "Custom" category, removable per card.
- **Shaders & resource packs** — the Mods dialog grew two tabs (generic content-tab builder): browse/install Modrinth shaders (auto-installs the Iris engine mod alongside the first pack) and resource packs; installed lists with delete + open-folder. Vanilla instances get pointed at ⚡ first for shaders.
- **World manager** (`WorldsDialog`, Edit → Worlds…) — per-world size/backup/open/delete plus a backups list with one-click restore (zips relative to `saves/`, zip-slip-guarded on restore).
- **Share logs** — Console → Share uploads to mclo.gs and copies the paste URL to the clipboard.
- **Window memory** — size/position persisted in prefs and restored (clamped to a visible screen so a missing monitor can't strand the window).
- **Accent themes** — all accent usages in velox.css converted to a `-volex-accent` looked-up color (hover/pressed via `derive()`); Settings → Appearance offers 7 accents, applied live via one inline style on the scene root and persisted.
- **Per-instance JVM args** — `Instance.customJvmArgs`, editable in the Edit dialog, appended last so they win over global custom args.

## Feature wave 6 — Forge/NeoForge + updates

- **Forge & NeoForge support** (`game/ForgeInstaller.java`) — the pragmatic, battle-tested route: download the **official installer** and run it headlessly (`--installClient`) into `~/.velox` (a stub `launcher_profiles.json` satisfies it), then parse the version profile it generates. The profile contributes mainClass, extra libraries (self-healing re-download if missing), the module-path JVM args modern Forge needs (`${library_directory}`/`${classpath_separator}`/`${version_name}` substituted), and extra game args. `GameLauncher` merges all of that; loader libs go before vanilla libs on the classpath so patched classes win. Java is now resolved *before* the loader step since the installer needs a JVM. Installer output streams to the console.
- **NeoForge in Add Instance** — new loader option; `ModLoaderApi.fetchNeoForgeLatest` maps MC version → NeoForge numbering (1.21.1 → 21.1.x) via the maven metadata, preferring stable over beta.
- **Forge/NeoForge modpacks from Modrinth** now install *and launch* (the `.mrpack` path already recorded loader + version; only the launch step was missing).
- **Update checker** (`util/UpdateChecker.java`) — polls GitHub Releases at startup (toast if newer) and on demand via Settings → About → Check for Updates (opens the release page). ⚠️ `REPO` constant is a placeholder (`YOUR_GITHUB/volex-releases`) — set it when the release repo exists; until then checks quietly no-op.
- ⚠️ **Untested end-to-end**: the Forge path compiles and follows the known-good installer contract, but no game was actually launched from this machine this session — first real test should be a vanilla-adjacent Forge version (e.g. 1.20.1-forge-47.x) with the console open.

## Session 2026-07-02 — bug-sweep + beta-prep pass

**The user-reported "Loader Version: Failed to load" bug is FIXED.** Root cause:
`promotions_slim.json` 404s on `maven.minecraftforge.net` — it lives on
`files.minecraftforge.net`. While in there, `ModLoaderApi` was upgraded:
`fetchForgeVersions`/`fetchNeoForgeVersions` now return **full build lists**
(newest first, Forge's promoted-recommended floated to top, NeoForge stable
before beta) instead of a single build, and `AddInstanceDialog` logs + shows
the real exception in the status label instead of swallowing it.

**Three parallel code reviews found 29 bugs; all the real ones are fixed**, including:
- Security: `.mrpack` `"path"` traversal in `ModrinthInstaller` (zip entries were guarded, index paths weren't)
- Data loss: offline start deleted the MS account (`refresh()` now returns null ONLY on `invalid_grant`, throws on network errors — callers updated); corrupt `accounts.json`/`instances.json` now backed up as `.corrupt` instead of being overwritten with empty state (the instances one used to `ExceptionInInitializerError`-brick the app permanently)
- **Discord RPC shutdown deadlock** (caught live via jstack): `pipe.close()` from `Application.stop()` blocks forever while the read thread sits in native `readFully` on the same fd → zombie JVM after every close while Discord runs. Close now happens on a daemon thread. Presence updates also go through a single-thread executor so a fast crash can't leave Discord stuck on "Playing…"
- `JavaManager`: substring version match (`jdk-18`.contains("8")!) → proper major-version regex; extraction now staged + atomically moved
- `Downloader`: dedupe by destination (Mojang asset indexes repeat hashes) + unique `.part` names + winner-check on retry
- Fabric/Quilt launches now use the cached `fabric-loader.json` (offline launches work); version JSON/asset index writes are atomic and self-heal if truncated
- UI: play-button state survives card rebuilds (no double launch), Modrinth search generation tokens kill stale results, settings cache-clear off-thread, world-delete reports honestly, WindowResizer respects pseudo-maximize (via `stage.getProperties()` key `volex.maximized`), login/switch failures surface as toasts, all worker threads daemonized (27 call sites) except world backup/restore
- `-Xmx0M` guard in `JvmArgs` (RAM ≤ 0 → 4096)

**New this session:**
- **FPS suite for Forge/NeoForge** (`FORGE_MODS` in FpsOptimizer: sodium/embeddium/canary/lithium/etc. with EXCLUSIVE pairs guard); ⚡ works on every loader now; slug matching is startsWith-based
- **Auto-tuned defaults** (`util/SystemInfo`): default RAM = half physical clamped 2048–8192; sub-6GB machines default to the potato profile (only when the user hasn't set prefs)
- **`.volexpack` export/import** (`game/InstanceExporter`, Edit → Export…, Instances → Import Pack): zips instance minus saves/logs/backups/screenshots + `volex-instance.json` metadata; import is zip-slip-guarded
- **Screenshots gallery** (`ui/ScreenshotsDialog`, Edit → Screenshots): thumbnails decoded at reduced size, full-res copy-to-clipboard, open, delete
- **Glassy CSS pass**: root gets a dark gradient + accent radial glow; panels/cards/inputs are translucent white-tint layers with light borders. NOTE: looked-up colors don't work inside `-fx-effect` — shadows use rgba literals on purpose
- MainWindow gained `currentProfile` field + `MAXIMIZED_PROP` constant

**Feature wave 7 (2026-07-03) — priority picks:**
- **Per-mod update checker** — `ModrinthAPI.latestForHashes` (POST `/version_files/update`,
  SHA-1 bulk lookup, verified live against old Sodium → returns 0.5.13). ModsDialog:
  Check Updates button, per-row ⬆ buttons, Update All; preserves `.disabled` state,
  checksum-verified downloads. `pendingUpdates` map drives the row badges.
- **🥔 Potato Mode** (`game/PotatoMode`) — per-instance one-click low-end preset:
  potato profile + 2 GB heap + **force-merged** options.txt performance keys
  (unlike first-launch seeding, overwrites perf keys but preserves all others)
  + FPS suite for moddable loaders. 🥔 ghost button on every instance card.
- **⏱ Boot timer** — in `InstancesView.launchInstance`'s log callback: t0 at
  "[Volex] Launching", stop at "Sound engine started" (title-screen marker,
  MC 1.14+), reports toast + console line with the JVM profile named.
- CHANGELOG.md is the community-facing update log (Discord format — bold emoji
  headers, blank line between bullets). Keep internals here, hype there.
- **🎨 Theme system** (`ui/ThemeManager`) — custom `.theme` file reader
  (`~/.velox/themes/*.theme`): key:value or key=value, #/;/// comments, inline
  `//` comments, values validated against a strict color regex (hex/rgb[a]/
  transparent) so bad input can't inject CSS (parser verified via jshell,
  including a `javascript:` injection attempt). Keys: name, accent, bg, bgTop,
  glow, panel, border, text, textDim → looked-up colors `-volex-*` defined in
  `.root` (velox.css now derives cards/inputs/major text from them). Applied as
  ONE inline style on the scene root; accent picker = override on top of theme
  ("Theme default" entry clears it). 4 starter themes seeded on first run
  (Midnight/OLED Black/Emerald/Arctic — they double as format docs).
  Settings → Appearance: theme dropdown + accent + Open Themes Folder + Reload.
- **🛡️ Backup-on-launch** (`game/WorldBackup`, pref `backup_on_launch`, default
  off, Settings → Behavior) — zips saves/ before every launch, keeps newest 5
  per instance (rotation by filename sort). EditInstanceDialog's manual backup
  still uses its own inline zipper (dedupe candidate for later).
- **Pre-stream smoke test** (2026-07-03): headless driver booted the latest
  vanilla release (26.2) end-to-end via GameLauncher with an offline profile —
  reached the title screen (title-screen marker fired), confirming the full
  download → Java-resolve → launch path. Shared caches (~/.velox
  assets/libraries) pre-warmed for a fast first on-stream launch.

**Feature wave 8 (2026-07-03) — full customization:**
- **🖌️ Theme Studio** (`ui/ThemeStudio`) — visual editor, one ColorPicker per
  theme key, LIVE preview via `ThemeManager.previewOn(root, colors)` on the real
  scene (non-modal dialog). Save → `ThemeManager.saveTheme` (writes .theme +
  makes active); Export → FileChooser; Cancel/✕ restores the captured
  `originalStyle`. Translucent keys (panel/border/glow) emit `rgba(...)`, others
  `#rrggbb`; verified `Color.web` round-trips both. ThemeManager gained
  `editableKeys/labelFor/isTranslucentKey/isValidColor/previewOn/toThemeText/
  saveTheme`. Button in Settings → Appearance.
- **↕️ Drag-to-reorder** (`ui/DragReorder`, reusable Pane-children helper using
  a private `application/x-volex-reorder` DataFormat carrying the source index):
  - Sidebar tabs — MainWindow builds navTop from `savedNavOrder()` (pref
    `nav_order`, CSV of labels, unknown/missing tabs handled), persists via
    `saveNavOrder` on drop. navBottom (Profile/Settings) is fixed.
  - Instance cards — each card `setUserData(instance.id)`; reorder enabled ONLY
    when the search filter is empty (so reordering a filtered subset can't
    scramble hidden instances) → `InstanceManager.reorder(idOrder)` (order-safe:
    unknown ids ignored, missing instances appended, never dropped).

**Feature wave 9 (2026-07-03) — "premium" batch:**
- **⌘ Command palette** (`ui/CommandPalette`) — Ctrl+K accelerator installed on
  the scene (MainWindow `sceneProperty` listener → `CommandPalette.install`).
  Overlays the scene-root StackPane (dim + centered panel), fuzzy filter, arrow
  keys + Enter, Esc/click-out to close. Command list rebuilt each open via
  `MainWindow.buildCommands()` (nav to each view, Add Instance, Instant Play,
  Theme Studio, Launch <each instance>).
- **🕵️ Skin stealer** (`auth/SkinLookup`) — username → UUID
  (api.mojang.com) → session profile → base64 textures blob → skin URL + slim.
  ProfileView "Copy from player" row applies it via existing
  `ensureFreshToken` + `SkinService.applyFromUrl`.
- **🧊 Inline 3D skin model** (`ui/SkinModel3D`) — custom `TriangleMesh` boxes,
  canonical MC skin-atlas UV unwrap (`addFace` computes the 6 face rects from
  anchor+dims; verified formula against head/body). Base + inflated overlay
  layers, `CullFace.NONE` (winding-agnostic visibility), auto-spin
  RotateTransition + drag-to-rotate, resumes spin 2s after release.
  `viewer(img,slim,w,h)` returns an embeddable Region; ProfileView shows it
  inline as the DEFAULT skin view (`load3DInline`, resolves skin sync off-thread
  so texel dims are real), double-click → bigger `SkinModel3D.show` dialog.
  ⚠️ mesh is compile-clean + UV formula checked, but texel alignment /
  transparency sorting is best eyeballed in the running app.
- **🩺 Crash Doctor** (`game/CrashDoctor`) — regex signature list (OOM, wrong
  Java, duplicate mods, Mixin conflict, missing Fabric API, version mismatch,
  corrupt jar, missing dependency, GPU/driver, natives, port-in-use), most-
  specific first. Wired into `InstancesView.reportCrash` — reads the crash file,
  appends "🩺 Crash Doctor: <fix>" to console + error toast. All 9 signatures
  verified matching via jshell, no false positive on unrelated text.
- **White-element sweep**: velox.css got a base `.button` style (dark, declared
  before `.launch-btn`/`.filter-btn` so those win) + `.color-picker`/
  `.color-palette` styling so the Theme Studio pickers and any unclassed button
  aren't default-white. Upload File button reclassed nav-item → filter-btn.

**Feature wave 10 (2026-07-03) — "do everything" batch + Friends:**
- **👥 Friends/DMs subsystem** — FINAL design: **PUBLIC, baked-in hosted relay**
  (the user wants every launcher user able to friend/DM anyone, zero setup).
  Requirements evolved: private group → self-host → Supabase → **public baked-in
  relay**. Supabase was rejected for the public case because a baked-in anon key
  exposes all DMs; the WS relay keeps DMs private (only routes to the recipient's
  connection).
  - `social/FriendsClient` — JDK WebSocket relay client (reverted from the brief
    Supabase version). `DEFAULT_SERVER_URL` constant = baked-in relay address
    (EMPTY until the operator deploys + sets it); falls back to pref
    `friends_server_url` override. `setIdentity(uuid, name, accessToken)`. On
    connect runs Minecraft's **join handshake** (POST sessionserver/join with the
    token → serverId) so the relay can verify via hasJoined WITHOUT the token
    touching the relay. `isBakedIn()` hides the Settings field for end users.
  - `friends-server/` Node relay: hello/add/remove/presence/dm(+offline queue),
    JSON persistence. **Verified working** via 2-client test (presence + DM relay
    + echo all pass — that test was pre-auth). Added `VERIFY` env: when `1`,
    verifies each hello via sessionserver `hasJoined` (anti-impersonation); OFF
    by default so it works out of the box. `Dockerfile` (portable to any free
    host: Fly/Koyeb/Cloud Run/VPS). README covers deploy + bake-in + VERIFY.
  - ⚠️ TODO for the operator: deploy one relay instance, set `DEFAULT_SERVER_URL`
    to its `wss://` URL, rebuild. ⚠️ The join/hasJoined VERIFY path is
    compile-correct but UNTESTED with a real MS account — test before enabling
    VERIFY=1 (a misconfig rejects everyone).
  - Relay mechanics reference:
  - `friends-server/` — single-file Node `ws` relay (index.js + package.json +
    README + .gitignore). Keys everything by MC UUID. hello/add(resolves
    username→uuid via Mojang)/remove/presence/dm(+offline queue), JSON
    persistence. Reads `process.env.PORT`. **Verified end-to-end** with a
    two-client test: hello, friends list, live presence, DM delivery + echo all
    pass.
  - `social/FriendsClient` — singleton, JDK `java.net.http.WebSocket` (no new
    dep), reconnect w/ backoff, serialized sends, identity = active profile
    uuid+name, prefs `friends_server_url`. Listener callbacks (onConnected/
    onFriends/onDm/onError).
  - `ui/views/FriendsView` — nav tab (👥, in DEFAULT_NAV + icons + showView +
    buildCommands), friends list w/ online-sorted presence dots, add box, DM
    conversation pane, unread → Toast. Marshals callbacks to FX thread.
  - Settings → Friends: server URL field + Save & Connect (reconnect()).
  - Presence hook: MainWindow subscribes RunningGames → setPresence
    playing/idle. Identity set in setProfile.
  - No module change (social pkg uses Gson JsonObject directly, not reflection).
- **🎉 OnboardingWizard** — first-run (pref `onboarded`), theme + RAM +
  Instant Play, shown from MainWindow scene listener.
- **▶ Now Playing** — `game/RunningGames` (static registry: id→Process, names,
  listeners). InstancesView registers/unregisters, running Play btn → "■ Stop"
  (calls RunningGames.stop), double-launch guard. Sidebar green dot on Instances
  via listener. ServersView still has its own busy set (not yet on RunningGames).
- **🗂️ Instance groups** — `Instance.group` field; EditInstanceDialog group
  field; InstancesView renders collapsible group sections (`collapsedGroups`
  set) when any group exists AND not searching, else flat + drag-reorder.
  Grouped mode has no drag-reorder (documented trade-off).
- **📊 StatsDialog** (Wrapped + `game/Achievements`) — totals + achievement grid,
  computed off-thread; Ctrl+K → "Your Stats".
- **🔧 RepairService** — clears client jar/version json/loader cache/natives for
  the instance's version + instance temp; re-verifies on next launch. Edit →
  Repair button. (Chose this safe approach over refactoring GameLauncher.launch.)

## Known issues / next-session roadmap

**High value, not done yet:**
- **NewsView URL is a placeholder** (`YOUR_GITHUB/volex-news`) — every user currently sees the hardcoded fallback articles. Create the repo or point it at a real feed.
- **UpdateChecker REPO is a placeholder** — publish releases and point it there.
- **CurseForge / Prism import** — `.minecraft` import is done; other launchers' instance formats remain.
- **⚡ FPS suite for Forge/NeoForge** — the boost button is still Fabric/Quilt-only; a Forge equivalent list would be Embeddium/ModernFix/FerriteCore/Canary.

**Worth knowing:**
- `~/.velox/accounts.json` stores refresh tokens in **plaintext**. Consider Windows DPAPI (`Crypt32`) encryption.
- Full Microsoft login requires the Azure app (`CLIENT_ID` in `MicrosoftAuth`) to be approved for the Minecraft API scope by Mojang; until then the "Skip Login (Dev)" path is the test route. Remember to hide the dev-skip button for release builds.
- Legacy MC (<1.7.3) "virtual"/legacy asset layouts aren't handled (modern versions fine).
- `GameLauncher.isLibraryAllowed` / natives handling is Windows-x64-only — fine for the current Windows-only launcher, revisit if going cross-platform.
- Two Fabric instances on the same MC version share one cached `fabric-loader.json` (last-installed loader version wins at main-class resolution). Rare edge case.
- Pseudo-maximize edge case: dragging a resize edge while maximized resizes the window but keeps the "maximized" restore-state until the next toggle. Cosmetic.

## Verification

- `mvnw compile` clean after every change (Java 21, module path).
- Not yet run end-to-end this session (GUI app; launch with `javafx:run` and check: resize edges, add/edit/delete instance flows, console cap, Discord presence transitions, Modrinth install).

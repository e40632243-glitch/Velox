package gg.velox.launcher.modrinth;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.velox.launcher.util.Http;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class ModrinthAPI {

    private static final String BASE = "https://api.modrinth.com/v2";

    public static class ModrinthProject {
        public String projectId;
        public String slug;
        public String title;
        public String description;
        public String iconUrl;
        public int downloads;
        public int followers;
        public List<String> gameVersions;
        public List<String> loaders;
        public String projectType;

        @Override
        public String toString() { return title; }
    }

    public static class ModrinthVersion {
        public String versionId;
        public String versionNumber;
        public String name;
        public List<String> gameVersions;
        public List<String> loaders;
        public List<ModrinthFile> files;
    }

    public static class ModrinthFile {
        public String url;
        public String filename;
        public long size;
        public String sha1;
        public boolean primary;
    }

    public List<ModrinthProject> search(String query, String loader, String gameVersion,
                                        int limit, int offset)
            throws IOException, InterruptedException {
        return searchProjects(query, "modpack", loader, gameVersion, limit, offset);
    }

    public List<ModrinthProject> searchProjects(String query, String projectType,
                                                String loader, String gameVersion,
                                                int limit, int offset)
            throws IOException, InterruptedException {

        // Build facets cleanly — one array, multiple groups
        List<String> facetGroups = new ArrayList<>();
        facetGroups.add("[\"project_type:" + projectType + "\"]");

        if (loader != null && !loader.isBlank() && !loader.equals("Any"))
            facetGroups.add("[\"categories:" + loader.toLowerCase() + "\"]");

        if (gameVersion != null && !gameVersion.isBlank() && !gameVersion.equals("Any"))
            facetGroups.add("[\"versions:" + gameVersion + "\"]");

        String facets = URLEncoder.encode(
                "[" + String.join(",", facetGroups) + "]",
                StandardCharsets.UTF_8
        );

        StringBuilder url = new StringBuilder(BASE + "/search");
        url.append("?facets=").append(facets);
        url.append("&limit=").append(limit);
        url.append("&offset=").append(offset);

        if (query != null && !query.isBlank())
            url.append("&query=").append(URLEncoder.encode(query.trim(), StandardCharsets.UTF_8));

        JsonObject root = getJson(url.toString());
        JsonArray hits = root.getAsJsonArray("hits");
        List<ModrinthProject> results = new ArrayList<>();
        for (int i = 0; i < hits.size(); i++) {
            results.add(parseProject(hits.get(i).getAsJsonObject()));
        }
        return results;
    }

    public List<ModrinthVersion> getVersions(String projectId)
            throws IOException, InterruptedException {
        return getVersions(projectId, null, null);
    }

    /** Versions filtered server-side by loader and/or game version (either may be null). */
    public List<ModrinthVersion> getVersions(String projectId, String loader, String gameVersion)
            throws IOException, InterruptedException {
        StringBuilder url = new StringBuilder(BASE + "/project/" + projectId + "/version");
        List<String> params = new ArrayList<>();
        if (loader != null && !loader.isBlank())
            params.add("loaders=" + URLEncoder.encode("[\"" + loader + "\"]", StandardCharsets.UTF_8));
        if (gameVersion != null && !gameVersion.isBlank())
            params.add("game_versions=" + URLEncoder.encode("[\"" + gameVersion + "\"]", StandardCharsets.UTF_8));
        if (!params.isEmpty()) url.append("?").append(String.join("&", params));

        JsonArray arr = getJsonArray(url.toString());
        List<ModrinthVersion> versions = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            versions.add(parseVersion(arr.get(i).getAsJsonObject()));
        }
        return versions;
    }

    public ModrinthProject getProject(String idOrSlug)
            throws IOException, InterruptedException {
        return parseProject(getJson(BASE + "/project/" + idOrSlug));
    }

    /**
     * Bulk update check: for each installed file's SHA-1, Modrinth returns the
     * <b>latest</b> version of that project matching the loader + game version
     * (one POST for the whole mods folder). A jar has an update available when
     * the returned version's primary file hash differs from the input hash.
     */
    public java.util.Map<String, ModrinthVersion> latestForHashes(
            java.util.Collection<String> sha1s, String loader, String gameVersion)
            throws IOException, InterruptedException {
        JsonObject body = new JsonObject();
        JsonArray hashes = new JsonArray();
        sha1s.forEach(hashes::add);
        body.add("hashes", hashes);
        body.addProperty("algorithm", "sha1");
        if (loader != null && !loader.isBlank()) {
            JsonArray loaders = new JsonArray();
            loaders.add(loader);
            body.add("loaders", loaders);
        }
        if (gameVersion != null && !gameVersion.isBlank()) {
            JsonArray gv = new JsonArray();
            gv.add(gameVersion);
            body.add("game_versions", gv);
        }

        String res = Http.postJson(BASE + "/version_files/update", body.toString());
        JsonObject root = JsonParser.parseString(res).getAsJsonObject();
        java.util.Map<String, ModrinthVersion> out = new java.util.HashMap<>();
        for (String hash : root.keySet())
            out.put(hash, parseVersion(root.getAsJsonObject(hash)));
        return out;
    }

    private ModrinthProject parseProject(JsonObject obj) {
        ModrinthProject p = new ModrinthProject();
        p.projectId = obj.has("project_id") ? obj.get("project_id").getAsString()
                : obj.has("id") ? obj.get("id").getAsString() : "";
        p.slug = obj.has("slug") ? obj.get("slug").getAsString() : "";
        p.title = obj.has("title") ? obj.get("title").getAsString() : "Unknown";
        p.description = obj.has("description") ? obj.get("description").getAsString() : "";
        p.iconUrl = (obj.has("icon_url") && !obj.get("icon_url").isJsonNull())
                ? obj.get("icon_url").getAsString() : null;
        p.downloads = obj.has("downloads") ? obj.get("downloads").getAsInt() : 0;
        p.followers = obj.has("follows") ? obj.get("follows").getAsInt() : 0;
        p.projectType = obj.has("project_type") ? obj.get("project_type").getAsString() : "modpack";
        p.gameVersions = new ArrayList<>();
        p.loaders = new ArrayList<>();
        if (obj.has("versions"))
            obj.getAsJsonArray("versions").forEach(v -> p.gameVersions.add(v.getAsString()));
        if (obj.has("loaders"))
            obj.getAsJsonArray("loaders").forEach(l -> p.loaders.add(l.getAsString()));
        return p;
    }

    private ModrinthVersion parseVersion(JsonObject obj) {
        ModrinthVersion v = new ModrinthVersion();
        v.versionId = obj.get("id").getAsString();
        v.versionNumber = obj.get("version_number").getAsString();
        v.name = obj.get("name").getAsString();
        v.gameVersions = new ArrayList<>();
        v.loaders = new ArrayList<>();
        v.files = new ArrayList<>();
        obj.getAsJsonArray("game_versions").forEach(gv -> v.gameVersions.add(gv.getAsString()));
        obj.getAsJsonArray("loaders").forEach(l -> v.loaders.add(l.getAsString()));
        JsonArray filesArr = obj.getAsJsonArray("files");
        for (int i = 0; i < filesArr.size(); i++) {
            JsonObject f = filesArr.get(i).getAsJsonObject();
            ModrinthFile mf = new ModrinthFile();
            mf.url = f.get("url").getAsString();
            mf.filename = f.get("filename").getAsString();
            mf.size = f.get("size").getAsLong();
            mf.sha1 = f.getAsJsonObject("hashes").get("sha1").getAsString();
            mf.primary = f.get("primary").getAsBoolean();
            v.files.add(mf);
        }
        return v;
    }

    private JsonObject getJson(String url) throws IOException, InterruptedException {
        return JsonParser.parseString(Http.getString(url)).getAsJsonObject();
    }

    private JsonArray getJsonArray(String url) throws IOException, InterruptedException {
        return JsonParser.parseString(Http.getString(url)).getAsJsonArray();
    }
}
package net.paraguacraft.mobile;

import android.util.Base64;
import android.util.Log;

import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.value.MinecraftAccount;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Autenticación Yggdrasil compatible con Authlib-Injector (Ely.by, LittleSkin, Blessing Skin, Drasl, etc.)
 * y descarga/caché automática de authlib-injector.jar para inyectar al arrancar Minecraft.
 */
public final class YggdrasilAuth {
    private static final String TAG = "PgYggdrasil";
    public static final String ELY_BY_URL = "https://authserver.ely.by/api/authlib-injector";
    public static final String LITTLESKIN_URL = "https://littleskin.cn/api/yggdrasil";

    private static final String[] AUTHLIB_LATEST_URLS = {
            "https://authlib-injector.yushi.moe/artifact/latest.json",
            "https://bmclapi2.bangbang93.com/mirrors/authlib-injector/artifact/latest.json"
    };
    private static final String FALLBACK_AUTHLIB_JAR_URL =
            "https://github.com/yushijinhun/authlib-injector/releases/download/v1.2.5/authlib-injector-1.2.5.jar";

    private static final int TIMEOUT_MS = 15000;

    private YggdrasilAuth() {}

    public static final class ProfileChoice {
        public final String id;
        public final String name;

        public ProfileChoice(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public static final class AuthResult {
        public final String apiRoot;
        public final String prefetchedBase64;
        public final String accessToken;
        public final String clientToken;
        @Nullable public final ProfileChoice selectedProfile;
        public final List<ProfileChoice> availableProfiles;

        public AuthResult(String apiRoot, String prefetchedBase64, String accessToken, String clientToken,
                          @Nullable ProfileChoice selectedProfile, List<ProfileChoice> availableProfiles) {
            this.apiRoot = apiRoot;
            this.prefetchedBase64 = prefetchedBase64;
            this.accessToken = accessToken;
            this.clientToken = clientToken;
            this.selectedProfile = selectedProfile;
            this.availableProfiles = availableProfiles;
        }
    }

    /** Resolves Authlib-Injector API Location (ALI) header and fetches root metadata JSON. */
    public static String[] resolveApiRootAndPrefetch(String rawUrl) throws IOException {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            throw new IOException("Ingresá la URL del servidor Yggdrasil.");
        }
        String url = rawUrl.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);

        // Step 1: check X-Authlib-Injector-API-Location header (ALI)
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        String resolvedUrl = url;
        String metadata = null;
        try {
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "Paraguacraft-Mobile");
            conn.setInstanceFollowRedirects(true);
            conn.connect();
            String ali = conn.getHeaderField("X-Authlib-Injector-API-Location");
            if (ali != null && !ali.trim().isEmpty()) {
                resolvedUrl = new URL(new URL(url), ali.trim()).toString();
                while (resolvedUrl.endsWith("/")) resolvedUrl = resolvedUrl.substring(0, resolvedUrl.length() - 1);
            } else if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                metadata = Tools.read(conn.getInputStream());
            }
        } finally {
            conn.disconnect();
        }

        if (metadata == null || metadata.trim().isEmpty()) {
            try {
                metadata = DownloadUtils.downloadString(resolvedUrl);
            } catch (IOException e) {
                Log.w(TAG, "No se pudo prefetchear metadata de " + resolvedUrl, e);
                metadata = "";
            }
        }
        String prefetched = metadata.isEmpty() ? ""
                : Base64.encodeToString(metadata.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        return new String[]{resolvedUrl, prefetched};
    }

    public static AuthResult authenticate(String rawServerUrl, String username, String password) throws Exception {
        String[] resolved = resolveApiRootAndPrefetch(rawServerUrl);
        String apiRoot = resolved[0];
        String prefetched = resolved[1];
        String clientToken = UUID.randomUUID().toString().replace("-", "");

        JSONObject agent = new JSONObject();
        agent.put("name", "Minecraft");
        agent.put("version", 1);

        JSONObject req = new JSONObject();
        req.put("agent", agent);
        req.put("username", username.trim());
        req.put("password", password);
        req.put("clientToken", clientToken);
        req.put("requestUser", true);

        JSONObject resp = postJson(apiRoot + "/authserver/authenticate", req);
        String accessToken = resp.getString("accessToken");
        String returnedClientToken = resp.optString("clientToken", clientToken);

        ProfileChoice selected = null;
        JSONObject sp = resp.optJSONObject("selectedProfile");
        if (sp != null && sp.has("id") && sp.has("name")) {
            selected = new ProfileChoice(formatUuid(sp.getString("id")), sp.getString("name"));
        }

        List<ProfileChoice> available = new ArrayList<>();
        JSONArray arr = resp.optJSONArray("availableProfiles");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && o.has("id") && o.has("name")) {
                    available.add(new ProfileChoice(formatUuid(o.getString("id")), o.getString("name")));
                }
            }
        }
        if (selected == null && available.size() == 1) {
            selected = available.get(0);
        }
        if (selected == null && available.isEmpty()) {
            throw new IOException("Esta cuenta no tiene ningún personaje/perfil creado en el servidor.");
        }
        return new AuthResult(apiRoot, prefetched, accessToken, returnedClientToken, selected, available);
    }

    public static MinecraftAccount saveAccount(AuthResult res, ProfileChoice chosen) throws IOException {
        MinecraftAccount acc = new MinecraftAccount();
        acc.username = chosen.name;
        acc.profileId = chosen.id;
        acc.accessToken = res.accessToken;
        acc.clientToken = res.clientToken;
        acc.isMicrosoft = false;
        acc.yggdrasilServer = res.apiRoot;
        acc.yggdrasilPrefetched = res.prefetchedBase64;
        acc.expiresAt = System.currentTimeMillis() + 20L * 60L * 60L * 1000L; // validate/refresh after 20h
        acc.save();
        return acc;
    }

    /** Validates or refreshes an Authlib-Injector / Yggdrasil account token before launch. */
    public static boolean refreshIfNeeded(MinecraftAccount acc) throws Exception {
        if (acc == null || !acc.isYggdrasil()) return false;
        String apiRoot = acc.yggdrasilServer;
        while (apiRoot.endsWith("/")) apiRoot = apiRoot.substring(0, apiRoot.length() - 1);

        // 1. Validate current accessToken
        JSONObject valReq = new JSONObject();
        valReq.put("accessToken", acc.accessToken);
        valReq.put("clientToken", acc.clientToken);
        int valCode = postStatusOnly(apiRoot + "/authserver/validate", valReq);
        if (valCode == 204 || valCode == 200) {
            acc.expiresAt = System.currentTimeMillis() + 12L * 60L * 60L * 1000L;
            acc.save();
            return true;
        }

        // 2. Refresh token
        JSONObject refReq = new JSONObject();
        refReq.put("accessToken", acc.accessToken);
        refReq.put("clientToken", acc.clientToken);
        refReq.put("requestUser", true);
        JSONObject resp = postJson(apiRoot + "/authserver/refresh", refReq);
        acc.accessToken = resp.getString("accessToken");
        acc.clientToken = resp.optString("clientToken", acc.clientToken);
        JSONObject sp = resp.optJSONObject("selectedProfile");
        if (sp != null && sp.has("id") && sp.has("name")) {
            acc.profileId = formatUuid(sp.getString("id"));
            acc.username = sp.getString("name");
        }
        acc.expiresAt = System.currentTimeMillis() + 20L * 60L * 60L * 1000L;
        acc.save();
        return true;
    }

    /** Ensures authlib-injector.jar is downloaded and valid in Tools.DIR_DATA/authlib_injector/. */
    public static File ensureAuthlibInjectorJar() throws IOException {
        File dir = new File(Tools.DIR_DATA, "authlib_injector");
        dir.mkdirs();
        File jar = new File(dir, "authlib-injector.jar");
        if (jar.isFile() && jar.length() > 50_000 && DownloadUtils.isValidZipOrJar(jar)) {
            return jar;
        }

        String downloadUrl = null;
        String expectedSha256 = null;
        for (String metaUrl : AUTHLIB_LATEST_URLS) {
            try {
                String raw = DownloadUtils.downloadString(metaUrl);
                JSONObject jo = new JSONObject(raw);
                downloadUrl = jo.optString("download_url", null);
                JSONObject checksums = jo.optJSONObject("checksums");
                if (checksums != null) expectedSha256 = checksums.optString("sha256", null);
                if (downloadUrl != null && !downloadUrl.isEmpty()) break;
            } catch (Exception e) {
                Log.w(TAG, "authlib-injector meta failed from " + metaUrl + ": " + e.getMessage());
            }
        }
        if (downloadUrl == null || downloadUrl.isEmpty()) {
            downloadUrl = FALLBACK_AUTHLIB_JAR_URL;
        }
        DownloadUtils.downloadFile(downloadUrl, jar);
        if (!DownloadUtils.isValidZipOrJar(jar)) {
            jar.delete();
            throw new IOException("authlib-injector.jar descargado corrupto");
        }
        if (expectedSha256 != null && expectedSha256.length() == 64) {
            try {
                String got = sha256Hex(jar);
                if (!expectedSha256.equalsIgnoreCase(got)) {
                    jar.delete();
                    throw new IOException("SHA-256 de authlib-injector.jar no coincide");
                }
            } catch (IOException ioe) {
                throw ioe;
            } catch (Exception ignored) {}
        }
        return jar;
    }

    private static String sha256Hex(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static JSONObject postJson(String urlStr, JSONObject body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "Paraguacraft-Mobile");
            conn.setRequestProperty("Content-Length", Integer.toString(payload.length));
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                return new JSONObject(Tools.read(conn.getInputStream()));
            }
            InputStream es = conn.getErrorStream();
            String errBody = es != null ? Tools.read(es) : "";
            String errMsg = "HTTP " + code;
            if (!errBody.isEmpty()) {
                try {
                    JSONObject eo = new JSONObject(errBody);
                    errMsg = eo.optString("errorMessage", eo.optString("error", errMsg));
                } catch (Exception ignored) {}
            }
            throw new IOException(errMsg);
        } finally {
            conn.disconnect();
        }
    }

    private static int postStatusOnly(String urlStr, JSONObject body) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("User-Agent", "Paraguacraft-Mobile");
            conn.setRequestProperty("Content-Length", Integer.toString(payload.length));
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            return conn.getResponseCode();
        } finally {
            conn.disconnect();
        }
    }

    public static String formatUuid(String raw) {
        if (raw == null) return "00000000-0000-0000-0000-000000000000";
        String clean = raw.replace("-", "").trim();
        if (clean.length() != 32) return raw;
        return clean.replaceFirst(
                "(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}+)",
                "$1-$2-$3-$4-$5");
    }
}

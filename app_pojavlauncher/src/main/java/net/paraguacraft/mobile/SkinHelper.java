package net.paraguacraft.mobile;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.PojavProfile;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.authenticator.microsoft.MicrosoftBackgroundLogin;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.value.MinecraftAccount;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Skins y capas:
 * - Premium (Microsoft): subida real vía POST /minecraft/profile/skins (classic/slim) + capas Mojang.
 * - No-Premium (Offline): LocalSkin primero en CustomSkinLoader.json + auto-instalación de CustomSkinLoader (Modrinth idMHQ4n2) en perfiles modded.
 */
public final class SkinHelper {
    private static final String TAG = "PgSkins";
    private static final String CSL_PROJECT_ID = "idMHQ4n2";
    private static final int HTTP_TIMEOUT_MS = 15000;
    private static final long MAX_SKIN_PNG_BYTES = 2L * 1024L * 1024L;

    /** LocalSkin FIRST so custom offline PNGs always take precedence over Mojang/Ely.by name collisions. */
    public static final String CSL_JSON = "{\n"
            + "  \"version\": \"14.20\",\n"
            + "  \"buildNumber\": 0,\n"
            + "  \"loadlist\": [\n"
            + "    {\"name\":\"LocalSkin\",\"type\":\"Legacy\",\"checkPNG\":false,"
            + "\"skin\":\"LocalSkin/skins/{USERNAME}.png\",\"cape\":\"LocalSkin/capes/{USERNAME}.png\"},\n"
            + "    {\"name\":\"Mojang\",\"type\":\"MojangAPI\"},\n"
            + "    {\"name\":\"ElyBy\",\"type\":\"ElyByAPI\",\"root\":\"https://skinsystem.ely.by/\"}\n"
            + "  ]\n"
            + "}\n";

    private SkinHelper() {}

    public static File globalSkin() {
        return new File(Tools.DIR_GAME_HOME, "paraguacraft_offline_skin.png");
    }

    public static File globalCape() {
        return new File(Tools.DIR_GAME_HOME, "paraguacraft_offline_cape.png");
    }

    public static File userSkinFile(String username) {
        return new File(Tools.DIR_GAME_HOME, "skins/" + safeName(username) + ".png");
    }

    public static File userCapeFile(String username) {
        return new File(Tools.DIR_GAME_HOME, "capes/" + safeName(username) + ".png");
    }

    private static String safeName(String username) {
        if (username == null || username.isEmpty()) return "Player";
        return username.replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    /** Validates size, PNG format, and Minecraft skin/cape dimensions before decoding full ARGB_8888 bitmap. */
    public static void validateSkinPng(File file, boolean isCape) throws IOException {
        if (file == null || !file.isFile() || file.length() <= 0) {
            throw new IOException("El archivo PNG está vacío o no existe.");
        }
        if (file.length() > MAX_SKIN_PNG_BYTES) {
            throw new IOException("El archivo supera 2 MB. Elegí un PNG de skin de Minecraft (64×64 o 64×32).");
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        int w = opts.outWidth;
        int h = opts.outHeight;
        if (w <= 0 || h <= 0) {
            throw new IOException("El archivo no es una imagen PNG válida.");
        }
        if (w < 64 || w > 1024 || h < 32 || h > 1024) {
            throw new IOException("Dimensiones inválidas (" + w + "×" + h + "). Usá una textura de Minecraft (64×64, 64×32 o HD hasta 1024×1024).");
        }
        if (isCape) {
            if (w != h * 2 && w != h) {
                throw new IOException("La capa debe tener proporción 2:1 (ej. 64×32) o 1:1.");
            }
        } else {
            if (w != h && w != h * 2) {
                throw new IOException("La skin debe ser 64×64, 64×32 o HD con proporción 1:1 o 2:1 (recibido " + w + "×" + h + ").");
            }
        }
    }

    /** Activa la skin/capa de esa cuenta (icono + CSL). No reutiliza la de otro usuario. */
    public static void activateAccount(Context ctx, MinecraftAccount acc) {
        if (acc == null || acc.username == null || acc.username.isEmpty()) return;
        String nick = acc.username;
        File skin = userSkinFile(nick);
        File cape = userCapeFile(nick);
        try {
            boolean local = acc.isLocal();
            File skinsDir = new File(Tools.DIR_GAME_HOME, "skins");
            String[] existing = skinsDir.isDirectory() ? skinsDir.list() : null;
            boolean noneYet = existing == null || existing.length == 0;
            if (local && !skin.isFile() && globalSkin().isFile() && noneYet) {
                copyFile(globalSkin(), skin);
            }
            if (local && !cape.isFile() && globalCape().isFile()) {
                File capesDir = new File(Tools.DIR_GAME_HOME, "capes");
                String[] existingCapes = capesDir.isDirectory() ? capesDir.list() : null;
                boolean noCapes = existingCapes == null || existingCapes.length == 0;
                if (noCapes) copyFile(globalCape(), cape);
            }
            if (local) {
                injectIntoDir(OptimizedInstaller.activeGameDir(), nick, skin, cape);
                File vanilla = new File(Tools.DIR_GAME_NEW);
                if (!vanilla.equals(OptimizedInstaller.activeGameDir())) {
                    injectIntoDir(vanilla, nick, skin, cape);
                }
                Bitmap head = headFromSkinFile(skin);
                if (head != null) {
                    writeHeadCache(nick, head);
                    head.recycle();
                }
            }
        } catch (Exception ignored) {}
    }

    public static String activeUsername(Context ctx) {
        try {
            MinecraftAccount acc = PojavProfile.getCurrentProfileContent(ctx, null);
            if (acc != null && acc.username != null && !acc.username.isEmpty()
                    && !acc.username.startsWith("Demo.")) {
                return acc.username;
            }
        } catch (Exception ignored) {}
        return "Player";
    }

    public static MinecraftAccount activeAccount(Context ctx) {
        try {
            return PojavProfile.getCurrentProfileContent(ctx, null);
        } catch (Exception e) {
            return null;
        }
    }

    public static Bitmap decodePng(File file) {
        if (file == null || !file.isFile()) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        o.inScaled = false;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), o);
    }

    public static void copyFile(File src, File dest) throws Exception {
        if (dest.getParentFile() != null) dest.getParentFile().mkdirs();
        try (FileChannel in = new FileInputStream(src).getChannel();
             FileChannel out = new FileOutputStream(dest).getChannel()) {
            out.transferFrom(in, 0, in.size());
        }
    }

    public static void writeCslConfig(File gameDir) {
        File cfgDir = new File(gameDir, "CustomSkinLoader");
        new File(cfgDir, "LocalSkin/skins").mkdirs();
        new File(cfgDir, "LocalSkin/capes").mkdirs();
        File json = new File(cfgDir, "CustomSkinLoader.json");
        try {
            String existing = json.isFile() ? Tools.read(json.getAbsolutePath()) : "";
            // Upgrade old configs that put Mojang before LocalSkin or used cleartext http:// for Ely.by
            if (existing.contains("https://skinsystem.ely.by/")
                    && existing.indexOf("\"LocalSkin\"") > 0
                    && existing.indexOf("\"LocalSkin\"") < existing.indexOf("\"Mojang\"")) {
                return;
            }
            Tools.write(json.getAbsolutePath(), CSL_JSON);
        } catch (Exception ignored) {}
    }

    public static void injectSkin(Context ctx, File png) throws Exception {
        if (png == null || !png.isFile()) return;
        validateSkinPng(png, false);
        String nick = activeUsername(ctx);
        File dest = userSkinFile(nick);
        if (!png.equals(dest)) copyFile(png, dest);
        copyFile(dest, globalSkin());
        injectIntoDir(OptimizedInstaller.activeGameDir(), nick, dest, userCapeFile(nick));
        File vanilla = new File(Tools.DIR_GAME_NEW);
        if (!vanilla.equals(OptimizedInstaller.activeGameDir())) {
            injectIntoDir(vanilla, nick, dest, userCapeFile(nick));
        }
        Bitmap head = headFromSkinFile(dest);
        if (head != null) {
            writeHeadCache(nick, head);
            head.recycle();
        }
    }

    public static void injectCape(Context ctx, File png) throws Exception {
        if (png == null || !png.isFile()) return;
        validateSkinPng(png, true);
        String nick = activeUsername(ctx);
        File dest = userCapeFile(nick);
        if (!png.equals(dest)) copyFile(png, dest);
        copyFile(dest, globalCape());
        injectIntoDir(OptimizedInstaller.activeGameDir(), nick, userSkinFile(nick), dest);
        File vanilla = new File(Tools.DIR_GAME_NEW);
        if (!vanilla.equals(OptimizedInstaller.activeGameDir())) {
            injectIntoDir(vanilla, nick, userSkinFile(nick), dest);
        }
    }

    /** Uploads a PNG skin directly to Mojang Services API (classic or slim) for Premium Microsoft accounts. */
    public static void uploadPremiumSkin(MinecraftAccount acc, File png, String variant) throws Exception {
        if (acc == null || !acc.isPremium()) {
            throw new IllegalStateException("Solo las cuentas Microsoft Premium pueden subir skins a Mojang.");
        }
        validateSkinPng(png, false);
        String normVariant = "slim".equalsIgnoreCase(variant) ? "slim" : "classic";

        int code = doUploadSkinMultipart(acc.accessToken, png, normVariant);
        if (code == 401 && acc.msaRefreshToken != null && !"0".equals(acc.msaRefreshToken)) {
            MinecraftAccount refreshed = new MicrosoftBackgroundLogin(true, acc.msaRefreshToken, acc.msClientId)
                    .performLoginBlocking(null);
            acc.accessToken = refreshed.accessToken;
            acc.expiresAt = refreshed.expiresAt;
            code = doUploadSkinMultipart(acc.accessToken, png, normVariant);
        }
        if (code < 200 || code >= 300) {
            throw new IOException("Mojang rechazó la skin (HTTP " + code + "). Verificá que sea PNG 64×64 o 64×32.");
        }
        // Cache locally too so head & preview update immediately without waiting on CDN propagation.
        File dest = userSkinFile(acc.username);
        if (!png.equals(dest)) copyFile(png, dest);
        Bitmap head = headFromSkinFile(dest);
        if (head != null) {
            writeHeadCache(acc.username, head);
            head.recycle();
        }
    }

    private static int doUploadSkinMultipart(String token, File png, String variant) throws IOException {
        String boundary = "----ParaguacraftSkin" + System.currentTimeMillis();
        byte[] fileBytes;
        try (FileInputStream fis = new FileInputStream(png);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
            fileBytes = bos.toByteArray();
        }

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        body.write("Content-Disposition: form-data; name=\"variant\"\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        body.write((variant + "\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        body.write("Content-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\n".getBytes(StandardCharsets.UTF_8));
        body.write("Content-Type: image/png\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        body.write(fileBytes);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        byte[] payload = body.toByteArray();

        HttpURLConnection conn = (HttpURLConnection)
                new URL("https://api.minecraftservices.com/minecraft/profile/skins").openConnection();
        try {
            conn.setConnectTimeout(HTTP_TIMEOUT_MS);
            conn.setReadTimeout(HTTP_TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("User-Agent", "Paraguacraft-Mobile");
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            conn.setRequestProperty("Content-Length", Integer.toString(payload.length));
            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload);
            }
            return conn.getResponseCode();
        } finally {
            conn.disconnect();
        }
    }

    /** Reads the active skin URL directly from Mojang profile API for premium accounts. */
    @Nullable
    public static String fetchPremiumSkinUrl(MinecraftAccount acc) {
        if (acc == null || !acc.isPremium()) return null;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("https://api.minecraftservices.com/minecraft/profile").openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("Authorization", "Bearer " + acc.accessToken);
            conn.setRequestProperty("User-Agent", "Paraguacraft-Mobile");
            if (conn.getResponseCode() != 200) return null;
            JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
            JSONArray skins = jo.optJSONArray("skins");
            if (skins != null) {
                for (int i = 0; i < skins.length(); i++) {
                    JSONObject s = skins.optJSONObject(i);
                    if (s != null && "ACTIVE".equalsIgnoreCase(s.optString("state"))) {
                        String u = s.optString("url", "");
                        if (!u.isEmpty()) return u.replace("http://", "https://");
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    public static void ensureForLaunch(Context ctx, File gameDir) {
        ensureForLaunch(ctx, gameDir, null);
    }

    public static void ensureForLaunch(Context ctx, File gameDir, @Nullable String versionId) {
        if (gameDir == null) return;
        try {
            MinecraftAccount acc = activeAccount(ctx);
            if (acc != null && !acc.isLocal() && !acc.isDemo()) {
                writeCslConfig(gameDir);
                return;
            }
            String nick = activeUsername(ctx);
            File skin = userSkinFile(nick);
            File cape = userCapeFile(nick);
            injectIntoDir(gameDir, nick, skin, cape);
            if ((skin.isFile() || cape.isFile()) && ctx != null && Tools.isOnline(ctx)) {
                ensureCustomSkinLoaderMod(gameDir, versionId);
            }
        } catch (Exception e) {
            Log.w(TAG, "ensureForLaunch failed", e);
        }
    }

    /**
     * Auto-downloads CustomSkinLoader (Modrinth idMHQ4n2) into gameDir/mods for Fabric/Forge/NeoForge/Quilt
     * offline profiles so local skins and capes actually render in-game.
     */
    public static boolean ensureCustomSkinLoaderMod(File gameDir, @Nullable String versionId) {
        if (gameDir == null || versionId == null || versionId.isEmpty()) return false;
        String loader = detectLoaderFromVersionId(versionId);
        String mc = detectMcFromVersionId(versionId);
        if (loader == null || mc == null) return false; // Pure Vanilla cannot load mod JARs.

        File modsDir = new File(gameDir, "mods");
        if (!modsDir.exists()) modsDir.mkdirs();
        File[] existing = modsDir.listFiles();
        if (existing != null) {
            for (File f : existing) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (f.isFile() && n.contains("customskinloader") && n.endsWith(".jar")
                        && DownloadUtils.isValidZipOrJar(f)) {
                    return true; // Already installed
                }
            }
        }
        try {
            String loadersParam = URLEncoder.encode("[\"" + loader + "\"]", "UTF-8");
            String mcParam = URLEncoder.encode("[\"" + mc + "\"]", "UTF-8");
            String apiUrl = "https://api.modrinth.com/v2/project/" + CSL_PROJECT_ID
                    + "/version?loaders=" + loadersParam + "&game_versions=" + mcParam;
            String body = DownloadUtils.downloadString(apiUrl);
            JSONArray versions = new JSONArray(body);
            if (versions.length() == 0) {
                Log.i(TAG, "No CustomSkinLoader build on Modrinth for " + loader + " " + mc);
                return false;
            }
            JSONObject first = versions.getJSONObject(0);
            JSONArray files = first.getJSONArray("files");
            JSONObject primary = files.getJSONObject(0);
            for (int i = 0; i < files.length(); i++) {
                JSONObject cand = files.getJSONObject(i);
                if (cand.optBoolean("primary", false)) {
                    primary = cand;
                    break;
                }
            }
            String dlUrl = primary.getString("url");
            String filename = primary.getString("filename");
            JSONObject hashes = primary.optJSONObject("hashes");
            String sha1 = hashes != null ? hashes.optString("sha1", null) : null;
            if (sha1 != null && sha1.length() != 40) sha1 = null;

            File out = new File(modsDir, filename);
            DownloadUtils.ensureSha1(out, sha1, () -> {
                DownloadUtils.downloadFile(dlUrl, out);
                return null;
            });
            Log.i(TAG, "Auto-installed CustomSkinLoader: " + filename);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Could not auto-install CustomSkinLoader for " + loader + " " + mc + ": " + e.getMessage());
            return false;
        }
    }

    @Nullable
    public static String detectLoaderFromVersionId(@Nullable String versionId) {
        if (versionId == null) return null;
        String lower = versionId.toLowerCase(Locale.ROOT);
        if (lower.contains("fabric")) return "fabric";
        if (lower.contains("quilt")) return "quilt";
        if (lower.contains("neoforge")) return "neoforge";
        if (lower.contains("forge")) return "forge";
        return null;
    }

    @Nullable
    public static String detectMcFromVersionId(@Nullable String versionId) {
        if (versionId == null) return null;
        Matcher m = Pattern.compile("(1\\.\\d+(?:\\.\\d+)?|2\\d\\.\\d+(?:\\.\\d+)?)").matcher(versionId);
        return m.find() ? m.group(1) : null;
    }

    public static boolean isActiveProfileModded() {
        try {
            String pid = net.kdt.pojavlaunch.prefs.LauncherPreferences.DEFAULT_PREF
                    .getString(net.kdt.pojavlaunch.prefs.LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null);
            LauncherProfiles.load();
            if (pid == null || LauncherProfiles.mainProfileJson == null) return false;
            MinecraftProfile p = LauncherProfiles.mainProfileJson.profiles.get(pid);
            return p != null && detectLoaderFromVersionId(p.lastVersionId) != null;
        } catch (Exception e) {
            return false;
        }
    }

    private static void injectIntoDir(File gameDir, String nick, File skin, File cape) throws Exception {
        writeCslConfig(gameDir);
        if (skin != null && skin.isFile()) {
            copyFile(skin, new File(gameDir, "CustomSkinLoader/LocalSkin/skins/" + nick + ".png"));
            copyFile(skin, new File(gameDir, "CustomSkinLoader/LocalSkin/" + nick + ".png"));
        }
        if (cape != null && cape.isFile()) {
            copyFile(cape, new File(gameDir, "CustomSkinLoader/LocalSkin/capes/" + nick + ".png"));
        }
    }

    public static void applyUrl(Context ctx, String url, @Nullable String variant) throws Exception {
        File tmp = new File(Tools.DIR_CACHE, "pg_skin_download.png");
        if (tmp.getParentFile() != null) tmp.getParentFile().mkdirs();
        DownloadUtils.downloadFile(url.replace("http://", "https://"), tmp);
        validateSkinPng(tmp, false);
        MinecraftAccount acc = activeAccount(ctx);
        if (acc != null && acc.isPremium()) {
            uploadPremiumSkin(acc, tmp, variant != null ? variant : "classic");
        } else {
            injectSkin(ctx, tmp);
        }
    }

    public static void applyUrl(Context ctx, String url) throws Exception {
        applyUrl(ctx, url, "classic");
    }

    public static void applyCapeUrl(Context ctx, String url) throws Exception {
        File tmp = new File(Tools.DIR_CACHE, "pg_cape_download.png");
        if (tmp.getParentFile() != null) tmp.getParentFile().mkdirs();
        DownloadUtils.downloadFile(url.replace("http://", "https://"), tmp);
        validateSkinPng(tmp, true);
        injectCape(ctx, tmp);
    }

    public static JSONObject fetchMineskinPage(int page) throws Exception {
        try {
            String body = DownloadUtils.downloadString("https://api.mineskin.org/v2/skins?size=12&page=" + Math.max(1, page));
            JSONObject v2 = new JSONObject(body);
            JSONArray skins = v2.optJSONArray("skins");
            if (skins != null && skins.length() > 0) {
                JSONArray normalized = new JSONArray();
                for (int i = 0; i < skins.length(); i++) {
                    JSONObject item = skins.optJSONObject(i);
                    if (item == null) continue;
                    String texUrl = item.optString("texture", "");
                    if (texUrl.isEmpty()) {
                        JSONObject data = item.optJSONObject("data");
                        if (data != null && data.optJSONObject("texture") != null) {
                            texUrl = data.optJSONObject("texture").optString("url", "");
                        }
                    }
                    if (texUrl.isEmpty()) continue;
                    JSONObject norm = new JSONObject();
                    norm.put("name", item.optString("name", ""));
                    norm.put("uuid", item.optString("uuid", item.optString("id", "")));
                    norm.put("url", texUrl);
                    normalized.put(norm);
                }
                if (normalized.length() > 0) {
                    JSONObject out = new JSONObject();
                    out.put("skins", normalized);
                    return out;
                }
            }
        } catch (Exception ignored) {}
        // Fallback to legacy v1 endpoint
        String body = DownloadUtils.downloadString("https://api.mineskin.org/get/list/" + Math.max(1, page));
        return new JSONObject(body);
    }

    public static JSONObject lookupPlayer(String nick) throws Exception {
        String enc = URLEncoder.encode(nick.trim(), "UTF-8");
        String mojang = DownloadUtils.downloadString("https://api.mojang.com/users/profiles/minecraft/" + enc);
        JSONObject idJson = new JSONObject(mojang);
        String id = idJson.optString("id", "");
        if (id.isEmpty()) throw new IllegalStateException("Jugador no encontrado");
        String session = DownloadUtils.downloadString(
                "https://sessionserver.mojang.com/session/minecraft/profile/" + id);
        JSONObject profile = new JSONObject(session);
        JSONArray props = profile.optJSONArray("properties");
        JSONObject out = new JSONObject();
        out.put("username", profile.optString("name", nick));
        out.put("uuid", id);
        if (props != null) {
            for (int i = 0; i < props.length(); i++) {
                JSONObject p = props.getJSONObject(i);
                if (!"textures".equals(p.optString("name"))) continue;
                String raw = new String(android.util.Base64.decode(p.getString("value"), android.util.Base64.DEFAULT),
                        StandardCharsets.UTF_8);
                JSONObject tex = new JSONObject(raw).optJSONObject("textures");
                if (tex == null) break;
                JSONObject skin = tex.optJSONObject("SKIN");
                JSONObject cape = tex.optJSONObject("CAPE");
                if (skin != null) out.put("skinUrl", skin.optString("url").replace("http://", "https://"));
                if (cape != null) out.put("capeUrl", cape.optString("url").replace("http://", "https://"));
            }
        }
        if (!out.has("skinUrl")) {
            out.put("skinUrl", "https://minotar.net/skin/" + enc);
        }
        out.put("previewUrl", "https://crafatar.com/renders/body/" + id + "?overlay");
        return out;
    }

    public static JSONArray premiumCapes(MinecraftAccount acc) throws Exception {
        if (acc == null || !acc.isPremium()) {
            return new JSONArray();
        }
        HttpURLConnection conn = (HttpURLConnection)
                new URL("https://api.minecraftservices.com/minecraft/profile").openConnection();
        try {
            conn.setRequestProperty("Authorization", "Bearer " + acc.accessToken);
            conn.setRequestProperty("User-Agent", "Paraguacraft-Mobile");
            conn.setConnectTimeout(HTTP_TIMEOUT_MS);
            conn.setReadTimeout(HTTP_TIMEOUT_MS);
            if (conn.getResponseCode() != 200) return new JSONArray();
            String raw = Tools.read(conn.getInputStream());
            JSONObject json = new JSONObject(raw);
            JSONArray capes = json.optJSONArray("capes");
            return capes != null ? capes : new JSONArray();
        } finally {
            conn.disconnect();
        }
    }

    public static void equipPremiumCape(MinecraftAccount acc, String capeId) throws Exception {
        if (acc == null || !acc.isPremium()) throw new IllegalStateException("Cuenta no premium");
        int code = doEquipCape(acc.accessToken, capeId);
        if (code == 401 && acc.msaRefreshToken != null && !"0".equals(acc.msaRefreshToken)) {
            MinecraftAccount refreshed = new MicrosoftBackgroundLogin(true, acc.msaRefreshToken, acc.msClientId)
                    .performLoginBlocking(null);
            acc.accessToken = refreshed.accessToken;
            acc.expiresAt = refreshed.expiresAt;
            code = doEquipCape(acc.accessToken, capeId);
        }
        if (code < 200 || code >= 300) {
            throw new IllegalStateException("Mojang no pudo activar la capa (HTTP " + code + ")");
        }
    }

    private static int doEquipCape(String token, String capeId) throws Exception {
        HttpURLConnection conn = (HttpURLConnection)
                new URL("https://api.minecraftservices.com/minecraft/profile/capes/active").openConnection();
        try {
            JSONObject payload = new JSONObject();
            payload.put("capeId", capeId);
            byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
            conn.setConnectTimeout(HTTP_TIMEOUT_MS);
            conn.setReadTimeout(HTTP_TIMEOUT_MS);
            conn.setRequestMethod("PUT");
            conn.setDoOutput(true);
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("User-Agent", "Paraguacraft-Mobile");
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body);
            }
            return conn.getResponseCode();
        } finally {
            conn.disconnect();
        }
    }

    public static String instanceMcHint() {
        try {
            String pid = net.kdt.pojavlaunch.prefs.LauncherPreferences.DEFAULT_PREF
                    .getString(net.kdt.pojavlaunch.prefs.LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null);
            LauncherProfiles.load();
            if (pid == null || LauncherProfiles.mainProfileJson == null) return "";
            MinecraftProfile p = LauncherProfiles.mainProfileJson.profiles.get(pid);
            if (p == null) return "";
            if (p.name != null && !p.name.isEmpty()) return p.name;
            return p.lastVersionId != null ? p.lastVersionId : "";
        } catch (Exception e) {
            return "";
        }
    }

    /** Cabeza 64×64: premium usa cache Mojang; local usa su PNG. Nunca la skin de otro nick. */
    public static Bitmap headBitmap(String username) {
        if (username == null || username.isEmpty()) return null;
        MinecraftAccount acc = MinecraftAccount.load(username);
        boolean local = acc == null || acc.isLocal();
        if (!local) {
            try {
                Bitmap cached = MinecraftAccount.getSkinFace(username);
                if (cached != null) return cached;
            } catch (Exception ignored) {}
            return null;
        }
        Bitmap fromUser = headFromSkinFile(userSkinFile(username));
        if (fromUser != null) return fromUser;
        File csl = new File(Tools.DIR_GAME_NEW, "CustomSkinLoader/LocalSkin/skins/" + username + ".png");
        return headFromSkinFile(csl);
    }

    public static Bitmap headOrSteve(String username) {
        Bitmap head = headBitmap(username);
        return head != null ? head : steveHead();
    }

    public static Bitmap headFromSkinFile(File skinFile) {
        Bitmap skin = decodePng(skinFile);
        if (skin == null) return null;
        try {
            return cropHead(skin);
        } catch (Exception e) {
            return null;
        } finally {
            skin.recycle();
        }
    }

    public static void writeHeadCache(String username, Bitmap head) {
        if (username == null || username.isEmpty() || head == null) return;
        File dest = new File(Tools.DIR_CACHE, username + ".png");
        try {
            if (dest.getParentFile() != null) dest.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(dest)) {
                head.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        } catch (Exception ignored) {}
    }

    private static Bitmap steveHead() {
        Bitmap head = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        int hair = 0xFF2C221B;
        int skin = 0xFFC68642;
        int eye = 0xFF3B6EA5;
        int white = 0xFFFFFFFF;
        int mouth = 0xFFA05A32;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int c = skin;
                if (y < 2) c = hair;
                else if (y == 3 && (x == 2 || x == 5)) c = white;
                else if (y == 3 && (x == 3 || x == 4)) c = eye;
                else if (y == 5 && x >= 2 && x <= 5) c = mouth;
                head.setPixel(x, y, c);
            }
        }
        Bitmap scaled = Bitmap.createScaledBitmap(head, 64, 64, false);
        if (scaled != head) head.recycle();
        return scaled;
    }

    public static Bitmap cropHead(Bitmap skin) {
        int w = skin.getWidth();
        int h = skin.getHeight();
        int unit = Math.max(1, w / 8);
        int x = unit;
        int y = unit;
        int size = unit;
        if (x + size > w || y + size > h) {
            size = Math.min(w, h);
            x = 0;
            y = 0;
        }
        Bitmap head = Bitmap.createBitmap(skin, x, y, size, size);
        Bitmap scaled = Bitmap.createScaledBitmap(head, 64, 64, false);
        if (scaled != head) head.recycle();
        return scaled;
    }

    /** Frente visible de una capa 64×32 (UV 10×16 en 1,1). */
    public static Bitmap cropCapeFront(Bitmap cape) {
        if (cape == null) return null;
        int w = cape.getWidth();
        int h = cape.getHeight();
        int x = Math.max(1, w / 64);
        int y = Math.max(1, h / 32);
        int cw = Math.max(1, (w * 10) / 64);
        int ch = Math.max(1, (h * 16) / 32);
        if (x + cw > w) cw = Math.max(1, w - x);
        if (y + ch > h) ch = Math.max(1, h - y);
        Bitmap front = Bitmap.createBitmap(cape, x, y, cw, ch);
        Bitmap scaled = Bitmap.createScaledBitmap(front, 40, 64, false);
        if (scaled != front) front.recycle();
        return scaled;
    }
}

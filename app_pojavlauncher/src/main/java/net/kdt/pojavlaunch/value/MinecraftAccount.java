package net.kdt.pojavlaunch.value;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.Keep;
import androidx.annotation.Nullable;

import com.google.gson.JsonSyntaxException;

import net.kdt.pojavlaunch.Tools;
import net.paraguacraft.mobile.OfflineUuid;

import java.io.File;
import java.io.IOException;

@SuppressWarnings("IOStreamConstructor")
@Keep
public class MinecraftAccount {
    public String accessToken = "0"; // access token
    public String clientToken = "0"; // clientID: refresh and invalidate
    public String profileId = "00000000-0000-0000-0000-000000000000"; // profile UUID, for obtaining skin
    public String username = "Steve";
    public String selectedVersion = "1.7.10";
    public boolean isMicrosoft = false;
    public String msaRefreshToken = "0";
    public String msClientId;
    public String yggdrasilServer;
    public String yggdrasilPrefetched;
    public String xuid;
    public long expiresAt;
    public String skinFaceBase64;
    private transient Bitmap mFaceCache;

    void updateSkinFace(String uuid) {
        if (uuid == null || uuid.isEmpty() || "00000000-0000-0000-0000-000000000000".equals(uuid)) return;
        File skinFile = getSkinFaceFile(username);
        String cleanUuid = uuid.replace("-", "");
        if (isYggdrasil()) {
            try {
                if (yggdrasilServer != null && yggdrasilServer.toLowerCase().contains("ely.by")) {
                    Tools.downloadFile("https://skinsystem.ely.by/skins/" + username + ".png",
                            new File(Tools.DIR_CACHE, "ygg-" + username + ".png").getAbsolutePath());
                }
            } catch (IOException ignored) {}
            return;
        }
        try {
            Tools.downloadFile("https://crafatar.com/avatars/" + cleanUuid + "?size=100&overlay", skinFile.getAbsolutePath());
            mFaceCache = null;
            Log.i("SkinLoader", "Update skin face success (crafatar)");
            return;
        } catch (IOException e) {
            Log.w("SkinLoader", "Crafatar head fetch failed, trying fallback", e);
        }
        try {
            Tools.downloadFile("https://mc-heads.net/head/" + cleanUuid + "/100", skinFile.getAbsolutePath());
            mFaceCache = null;
            Log.i("SkinLoader", "Update skin face success (mc-heads)");
        } catch (IOException e) {
            Log.w("SkinLoader", "Could not update skin face", e);
        }
    }

    public boolean isYggdrasil() {
        return yggdrasilServer != null && !yggdrasilServer.trim().isEmpty();
    }

    public boolean isLocal() {
        return !isMicrosoft && !isYggdrasil() && !isDemo() && "0".equals(accessToken);
    }

    public boolean isPremium() {
        return isMicrosoft && !isDemo() && accessToken != null && !"0".equals(accessToken);
    }

    public boolean isDemo() {
        return username != null && username.startsWith("Demo.");
    }

    public void updateSkinFace() {
        updateSkinFace(profileId);
    }

    public String save(String outPath) throws IOException {
        Tools.write(outPath, Tools.GLOBAL_GSON.toJson(this));
        return username;
    }

    public String save() throws IOException {
        return save(Tools.DIR_ACCOUNT_NEW + "/" + username + ".json");
    }

    public static MinecraftAccount parse(String content) throws JsonSyntaxException {
        return Tools.GLOBAL_GSON.fromJson(content, MinecraftAccount.class);
    }

    @Nullable
    public static MinecraftAccount load(String name) {
        if (name == null || name.isEmpty() || !accountExists(name)) return null;
        try {
            MinecraftAccount acc = parse(Tools.read(Tools.DIR_ACCOUNT_NEW + "/" + name + ".json"));
            if (acc == null) return null;
            if (acc.accessToken == null) acc.accessToken = "0";
            if (acc.clientToken == null) acc.clientToken = "0";
            if (acc.username == null || acc.username.isEmpty()) acc.username = name;
            if (acc.profileId == null || acc.profileId.isEmpty()) {
                acc.profileId = "00000000-0000-0000-0000-000000000000";
            }
            // Backfill vanilla offline v3 UUID for legacy local accounts that still have the zero UUID.
            if (acc.isLocal() && "00000000-0000-0000-0000-000000000000".equals(acc.profileId)) {
                acc.profileId = OfflineUuid.of(acc.username);
            }
            if (acc.selectedVersion == null) acc.selectedVersion = "1.7.10";
            if (acc.msaRefreshToken == null) acc.msaRefreshToken = "0";
            return acc;
        } catch (NullPointerException | IOException | JsonSyntaxException e) {
            Log.e(MinecraftAccount.class.getName(), "Caught an exception while loading the profile", e);
            return null;
        }
    }

    public Bitmap getSkinFace() {
        if (isLocal()) return null;

        File skinFaceFile = getSkinFaceFile(username);
        if (!skinFaceFile.exists()) {
            if (skinFaceBase64 == null) return null;
            byte[] faceIconBytes = Base64.decode(skinFaceBase64, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(faceIconBytes, 0, faceIconBytes.length);
        } else {
            if (mFaceCache == null) {
                mFaceCache = BitmapFactory.decodeFile(skinFaceFile.getAbsolutePath());
            }
        }
        return mFaceCache;
    }

    public static Bitmap getSkinFace(String username) {
        File f = getSkinFaceFile(username);
        if (!f.isFile()) return null;
        return BitmapFactory.decodeFile(f.getAbsolutePath());
    }

    public static File getSkinFaceFile(String username) {
        return new File(Tools.DIR_CACHE, username + ".png");
    }

    private static boolean accountExists(String username) {
        return new File(Tools.DIR_ACCOUNT_NEW + "/" + username + ".json").exists();
    }
}

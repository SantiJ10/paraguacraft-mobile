package net.kdt.pojavlaunch.tasks;


import static net.kdt.pojavlaunch.Architecture.archAsString;
import static net.kdt.pojavlaunch.Architecture.archAsStringAndroid;
import static net.kdt.pojavlaunch.Architecture.getDeviceArchitecture;
import static net.kdt.pojavlaunch.PojavApplication.sExecutorService;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;
import android.widget.Toast;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.multirt.MultiRTUtils;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

public class AsyncAssetManager {

    private AsyncAssetManager(){}

    /**
     * Attempt to install the java 8 runtime, if necessary
     * @param am App context
     */
    public static void unpackRuntime(AssetManager am) {
        /* Check if JRE is included */
        String rt_version = null;
        String current_rt_version = MultiRTUtils.readInternalRuntimeVersion("Internal");
        try {
            rt_version = Tools.read(am.open("components/jre/version"));
        } catch (IOException e) {
            Log.e("JREAuto", "JRE was not included on this APK.", e);
        }
        String exactJREName = MultiRTUtils.getExactJreName(8);
        if(current_rt_version == null && exactJREName != null && !exactJREName.equals("Internal")/*this clause is for when the internal runtime is goofed*/) return;
        if(rt_version == null) return;
        if(rt_version.equals(current_rt_version)) return;

        // Install the runtime in an async manner, hope for the best
        String finalRt_version = rt_version;
        sExecutorService.execute(() -> {

            try {
                MultiRTUtils.installRuntimeNamedBinpack(
                        am.open("components/jre/universal.tar.xz"),
                        am.open("components/jre/bin-" + archAsString(Tools.DEVICE_ARCHITECTURE) + ".tar.xz"),
                        "Internal", finalRt_version);
                MultiRTUtils.postPrepare("Internal");
            }catch (IOException e) {
                Log.e("JREAuto", "Internal JRE unpack failed", e);
            }
        });
    }

    /** Unpack single files, with no regard to version tracking */
    public static void unpackSingleFiles(Context ctx){
        ProgressLayout.setProgress(ProgressLayout.EXTRACT_SINGLE_FILES, 0);
        sExecutorService.execute(() -> {
            try {
                Tools.copyAssetFile(ctx, "options.txt", Tools.DIR_GAME_NEW, false);

                // This is disgusting, but am lazy. We probably wont be getting any updates to
                // controlmap till rewrite anyway so this is fiiine.
                try (InputStream is = ctx.getAssets().open("default.json")) {
                    String assetSha1 = new String(org.apache.commons.codec.binary.Hex.encodeHex(org.apache.commons.codec.digest.DigestUtils.sha1(is)));
                    if (!Tools.compareSHA1(new File(Tools.CTRLDEF_FILE), assetSha1)) {
                        Tools.copyAssetFile(ctx, "default.json", Tools.CTRLMAP_PATH, "new_default.json" , false);
                    } else if (!new File(Tools.CTRLMAP_PATH+"/new_default.json").exists())
                    Tools.copyAssetFile(ctx, "default.json", Tools.CTRLMAP_PATH, false);
                }

                Tools.copyAssetFile(ctx, "launcher_profiles.json", Tools.DIR_GAME_NEW, false);
                Tools.copyAssetFile(ctx,"resolv.conf",Tools.DIR_DATA, false);
            } catch (IOException e) {
                Log.e("AsyncAssetManager", "Failed to unpack critical components !");
            }
            ProgressLayout.clearProgress(ProgressLayout.EXTRACT_SINGLE_FILES);
        });
    }

    public static void unpackComponents(Context ctx){
        ProgressLayout.setProgress(ProgressLayout.EXTRACT_COMPONENTS, 0);
        sExecutorService.execute(() -> {
            try {
                unpackComponent(ctx, "caciocavallo", false);
                unpackComponent(ctx, "caciocavallo17", false);
                // Since the Java module system doesn't allow multiple JARs to declare the same module,
                // we repack them to a single file here
                unpackLwjglNatives(ctx);
                unpackComponent(ctx, "lwjgl3/3.3.3", false);
                unpackComponent(ctx, "lwjgl3/3.4.1", false);
                unpackComponent(ctx, "security", true);
                unpackComponent(ctx, "arc_dns_injector", true);
                unpackComponent(ctx, "MioLibPatcher", true);
                unpackComponent(ctx, "forge_installer", true);
            } catch (IOException e) {
                Log.e("AsyncAssetManager", "Failed to unpack components !",e );
            }
            ProgressLayout.clearProgress(ProgressLayout.EXTRACT_COMPONENTS);
        });
    }
    public static synchronized void unpackLwjglNatives(Context ctx) throws IOException {
        AssetManager am = ctx.getAssets();
        String rootDir = Tools.DIR_DATA;
        String sArch = archAsStringAndroid(getDeviceArchitecture());

        String[] lwjglVersions = {"3.3.3", "3.4.1"};
        for (String lwjglVer : lwjglVersions) {
            String pathToLwjglNatives = String.format("lwjgl-%s-natives/", lwjglVer) + sArch;
            File nativesDir = new File(rootDir, pathToLwjglNatives);
            File stampFile = new File(nativesDir, "version");
            String expectedVersion;
            try (InputStream is = am.open("components/lwjgl3/" + lwjglVer + "/version")) {
                expectedVersion = Tools.read(is);
            }

            boolean shouldUpdate = true;
            if (stampFile.isFile()) {
                try (FileInputStream fis = new FileInputStream(stampFile)) {
                    if (expectedVersion.equals(Tools.read(fis))) {
                        shouldUpdate = false;
                    }
                } catch (IOException ignored) {}
            }

            if (shouldUpdate) {
                Log.i("UnpackLwjgl", lwjglVer + " natives missing or outdated, unpacking...");
                nativesDir.mkdirs();
                String[] fileList = am.list("components/" + pathToLwjglNatives);
                if (fileList != null) {
                    for (String fileName : fileList) {
                        Tools.copyAssetFile(ctx, "components/" + pathToLwjglNatives + "/" + fileName, rootDir + "/" + pathToLwjglNatives, true);
                    }
                }
                Tools.write(stampFile.getAbsolutePath(), expectedVersion);
            } else {
                Log.i("UnpackLwjgl", lwjglVer + " natives are up-to-date, continuing...");
            }
        }
    }

    public static synchronized void unpackComponent(Context ctx, String component, boolean privateDirectory) throws IOException {
        AssetManager am = ctx.getAssets();
        String rootDir = privateDirectory ? Tools.DIR_DATA : Tools.DIR_GAME_HOME;

        File componentDir = new File(rootDir, component);
        File versionFile = new File(componentDir, "version");
        String expectedVersion;
        try (InputStream is = am.open("components/" + component + "/version")) {
            expectedVersion = Tools.read(is);
        }

        boolean needsUnpack = true;
        if (versionFile.isFile()) {
            try (FileInputStream fis = new FileInputStream(versionFile)) {
                if (expectedVersion.equals(Tools.read(fis))) {
                    needsUnpack = false;
                }
            } catch (IOException ignored) {}
        }

        if (!needsUnpack) {
            Log.i("UnpackPrep", component + ": Pack is up-to-date with the launcher, continuing...");
            return;
        }

        if (componentDir.exists() && componentDir.isDirectory()) {
            FileUtils.deleteDirectory(componentDir);
        }
        componentDir.mkdirs();

        Log.i("UnpackPrep", component + ": Unpacking component...");
        String[] fileList = am.list("components/" + component);
        if (fileList != null) {
            // Copy all payload files BEFORE writing the version stamp so interrupted unpacks are always detected.
            for (String fileName : fileList) {
                if ("version".equals(fileName)) continue;
                Tools.copyAssetFile(ctx, "components/" + component + "/" + fileName, componentDir.getAbsolutePath(), true);
            }
            Tools.copyAssetFile(ctx, "components/" + component + "/version", componentDir.getAbsolutePath(), true);
        }
    }
}

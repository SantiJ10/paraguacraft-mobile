package net.kdt.pojavlaunch;

import static net.kdt.pojavlaunch.prefs.LauncherPreferences.DEFAULT_PREF;

import android.annotation.SuppressLint;
import android.app.ProgressDialog;
import android.content.ClipboardManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;

import com.kdt.LoggerView;

import net.kdt.pojavlaunch.customcontrols.keyboard.AwtCharSender;
import net.kdt.pojavlaunch.customcontrols.keyboard.TouchCharInput;
import net.kdt.pojavlaunch.multirt.MultiRTUtils;
import net.kdt.pojavlaunch.multirt.Runtime;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.utils.JREUtils;
import net.kdt.pojavlaunch.utils.MathUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;
import net.paraguacraft.mobile.DeviceTier;
import net.paraguacraft.mobile.OptimizedInstaller;

import org.apache.commons.io.IOUtils;
import org.lwjgl.glfw.CallbackBridge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class JavaGUILauncherActivity extends BaseActivity implements View.OnTouchListener {

    private AWTCanvasView mTextureView;
    private LoggerView mLoggerView;
    private TouchCharInput mTouchCharInput;

    private LinearLayout mTouchPad;
    private ImageView mMousePointerImageView;
    private GestureDetector mGestureDetector;

    private boolean mIsVirtualMouseEnabled;

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_java_gui_launcher);

        try {
            File latestLogFile = new File(Tools.DIR_GAME_HOME, "latestlog.txt");
            if (!latestLogFile.exists() && !latestLogFile.createNewFile())
                throw new IOException("Failed to create a new log file");
            Logger.begin(latestLogFile.getAbsolutePath());
        } catch (IOException e) {
            Tools.showError(this, e, true);
        }
        MainActivity.GLOBAL_CLIPBOARD = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        mTouchCharInput = findViewById(R.id.awt_touch_char);
        mTouchCharInput.setCharacterSender(new AwtCharSender());

        mTouchPad = findViewById(R.id.main_touchpad);
        mLoggerView = findViewById(R.id.launcherLoggerView);
        mMousePointerImageView = findViewById(R.id.main_mouse_pointer);
        mTextureView = findViewById(R.id.installmod_surfaceview);
        mGestureDetector = new GestureDetector(this, new SingleTapConfirm());
        mTouchPad.setFocusable(false);
        mTouchPad.setVisibility(View.GONE);

        findViewById(R.id.installmod_mouse_pri).setOnTouchListener(this);
        findViewById(R.id.installmod_mouse_sec).setOnTouchListener(this);
        findViewById(R.id.installmod_window_moveup).setOnTouchListener(this);
        findViewById(R.id.installmod_window_movedown).setOnTouchListener(this);
        findViewById(R.id.installmod_window_moveleft).setOnTouchListener(this);
        findViewById(R.id.installmod_window_moveright).setOnTouchListener(this);

        mMousePointerImageView.post(() -> {
            ViewGroup.LayoutParams params = mMousePointerImageView.getLayoutParams();
            params.width = (int) (36 * LauncherPreferences.PREF_MOUSESCALE);
            params.height = (int) (54 * LauncherPreferences.PREF_MOUSESCALE);
        });

        mTouchPad.setOnTouchListener(new View.OnTouchListener() {
            float prevX = 0, prevY = 0;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int action = event.getActionMasked();
                float x = event.getX();
                float y = event.getY();
                float mouseX = mMousePointerImageView.getX();
                float mouseY = mMousePointerImageView.getY();

                if (mGestureDetector.onTouchEvent(event)) {
                    sendScaledMousePosition(mouseX, mouseY);
                    AWTInputBridge.sendMousePress(AWTInputEvent.BUTTON1_DOWN_MASK);
                } else if (action == MotionEvent.ACTION_MOVE) {
                    mouseX = Math.max(0, Math.min(CallbackBridge.physicalWidth, mouseX + x - prevX));
                    mouseY = Math.max(0, Math.min(CallbackBridge.physicalHeight, mouseY + y - prevY));
                    placeMouseAt(mouseX, mouseY);
                    sendScaledMousePosition(mouseX, mouseY);
                }

                prevY = y;
                prevX = x;
                return true;
            }
        });

        mTextureView.setOnTouchListener((v, event) -> {
            float x = event.getX();
            float y = event.getY();
            if (mGestureDetector.onTouchEvent(event)) {
                sendScaledMousePosition(x + mTextureView.getX(), y);
                AWTInputBridge.sendMousePress(AWTInputEvent.BUTTON1_DOWN_MASK);
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                sendScaledMousePosition(x + mTextureView.getX(), y);
            }
            return true;
        });

        try {
            placeMouseAt(CallbackBridge.physicalWidth / 2f, CallbackBridge.physicalHeight / 2f);
            Bundle extras = getIntent().getExtras();
            if (extras == null) {
                finish();
                return;
            }
            final String headlessJar = extras.getString("pgHeadlessJar");
            final String headlessFlag = extras.getString("pgHeadlessFlag", "--installClient");
            final boolean createProfile = extras.getBoolean("pgCreateProfile", true);
            final String modpackFixupId = extras.getString("pgModpackFixupId", null);
            final String javaArgs = extras.getString("javaArgs");
            final Uri resourceUri = extras.getParcelable("modUri");
            if (extras.getBoolean("openLogOutput", false) || headlessJar != null) {
                openLogOutput(null);
            }
            if (headlessJar != null) {
                startHeadlessModloaderInstaller(new File(headlessJar), headlessFlag, createProfile, modpackFixupId);
            } else if (javaArgs != null) {
                startModInstaller(null, javaArgs);
            } else if (resourceUri != null) {
                ProgressDialog barrierDialog = Tools.getWaitingDialog(this, R.string.multirt_progress_caching);
                PojavApplication.sExecutorService.execute(() -> {
                    startModInstallerWithUri(resourceUri);
                    runOnUiThread(barrierDialog::dismiss);
                });
            }
        } catch (Throwable th) {
            Tools.showError(this, th, true);
        }

        getOnBackPressedDispatcher().addCallback(new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                Tools.dialogForceClose(JavaGUILauncherActivity.this);
            }
        });
    }

    private void startHeadlessModloaderInstaller(File installerJar, String cliFlag,
                                                 boolean createProfile, String modpackFixupId) {
        new Thread(() -> {
            Map<String, MinecraftProfile> beforeProfiles = new HashMap<>();
            try {
                LauncherProfiles.load();
                if (LauncherProfiles.mainProfileJson != null && LauncherProfiles.mainProfileJson.profiles != null) {
                    for (Map.Entry<String, MinecraftProfile> e : LauncherProfiles.mainProfileJson.profiles.entrySet()) {
                        if (e.getValue() != null) {
                            beforeProfiles.put(e.getKey(), new MinecraftProfile(e.getValue()));
                        }
                    }
                }
                LauncherProfiles.write();
            } catch (Throwable ignored) {}

            Runtime selectedRuntime = selectRuntime(installerJar);
            if (selectedRuntime == null) return;

            final Set<String> beforeKeys = new HashSet<>(beforeProfiles.keySet());
            JREUtils.sBeforeSuccessExitHook = () -> {
                try {
                    LauncherProfiles.load();
                    if (LauncherProfiles.mainProfileJson == null || LauncherProfiles.mainProfileJson.profiles == null) {
                        return;
                    }
                    Map<String, MinecraftProfile> cur = LauncherProfiles.mainProfileJson.profiles;
                    String targetKey = null;
                    for (String k : cur.keySet()) {
                        if (!beforeKeys.contains(k)) {
                            targetKey = k;
                            break;
                        }
                    }
                    if (targetKey == null) {
                        for (String k : cur.keySet()) {
                            if ("forge".equalsIgnoreCase(k) || "neoforge".equalsIgnoreCase(k)) {
                                targetKey = k;
                                break;
                            }
                        }
                    }
                    MinecraftProfile installed = targetKey != null ? cur.get(targetKey) : null;
                    String installedVerId = installed != null ? installed.lastVersionId : null;

                    if (modpackFixupId != null && installedVerId != null && !installedVerId.isEmpty()) {
                        for (Map.Entry<String, MinecraftProfile> entry : cur.entrySet()) {
                            if (entry.getKey().equals(targetKey) || entry.getValue() == null) continue;
                            if (modpackFixupId.equals(entry.getValue().lastVersionId)) {
                                entry.getValue().lastVersionId = installedVerId;
                                DeviceTier.stampProfile(entry.getValue());
                            }
                        }
                    }

                    if (targetKey != null) {
                        MinecraftProfile prev = beforeProfiles.get(targetKey);
                        if (!createProfile) {
                            if (prev != null) cur.put(targetKey, prev);
                            else cur.remove(targetKey);
                        } else {
                            if (prev != null && prev.lastVersionId != null
                                    && !prev.lastVersionId.equals(installedVerId)) {
                                String copyKey = targetKey + "_" + Math.abs(new Random().nextInt(9000) + 1000);
                                while (cur.containsKey(copyKey)) {
                                    copyKey = targetKey + "_" + Math.abs(new Random().nextInt(9000) + 1000);
                                }
                                cur.put(copyKey, prev);
                            }
                            if (installed != null) {
                                if (installed.name == null || installed.name.isEmpty()
                                        || "forge".equalsIgnoreCase(installed.name)
                                        || "neoforge".equalsIgnoreCase(installed.name)) {
                                    installed.name = installedVerId != null ? installedVerId : targetKey;
                                }
                                DeviceTier.stampProfile(installed);
                                String pendingOpt = DEFAULT_PREF.getString(OptimizedInstaller.PREF_PENDING_FORGE_MC, null);
                                if (pendingOpt == null || pendingOpt.isEmpty()) {
                                    DEFAULT_PREF.edit()
                                            .putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, targetKey)
                                            .commit();
                                }
                            }
                        }
                    }
                    LauncherProfiles.write();
                } catch (Throwable e) {
                    Log.w("JavaGUILauncher", "Failed post-install profile sync", e);
                }
                runOnUiThread(() -> Toast.makeText(
                        JavaGUILauncherActivity.this,
                        "Instalador completado correctamente.",
                        Toast.LENGTH_SHORT).show());
            };

            JREUtils.redirectAndPrintJRELog();
            try {
                List<String> javaArgList = new ArrayList<>();
                javaArgList.add("-Djava.awt.headless=true");
                javaArgList.add("-jar");
                javaArgList.add(installerJar.getAbsolutePath());
                javaArgList.add(cliFlag);
                javaArgList.add(Tools.DIR_GAME_NEW);
                Logger.appendToLog("Paraguacraft Headless Installer: " + Arrays.toString(javaArgList.toArray(new String[0])));
                JREUtils.launchJavaVM(this, selectedRuntime, null, javaArgList, LauncherPreferences.PREF_CUSTOM_JAVA_ARGS);
            } catch (Throwable th) {
                JREUtils.sBeforeSuccessExitHook = null;
                Tools.showError(this, th, true);
            }
        }, "JREMainThread").start();
    }

    private void startModInstallerWithUri(Uri uri) {
        try {
            File cacheFile = new File(getCacheDir(), "mod-installer-temp");
            InputStream contentStream = getContentResolver().openInputStream(uri);
            if (contentStream == null) throw new IOException("Failed to open content stream");
            try (FileOutputStream fileOutputStream = new FileOutputStream(cacheFile)) {
                IOUtils.copy(contentStream, fileOutputStream);
            }
            contentStream.close();
            startModInstaller(cacheFile, null);
        } catch (IOException e) {
            Tools.showError(this, e, true);
        }
    }

    public Runtime selectRuntime(File modFile) {
        int javaVersion = getJavaVersion(modFile);
        if (javaVersion == -1) {
            finalErrorDialog(getString(R.string.execute_jar_failed_to_read_file));
            return null;
        }
        if (javaVersion <= 8 && shouldPreferJava17ForInstaller(modFile)) {
            String jre17 = MultiRTUtils.getExactJreName(17);
            if (jre17 == null) {
                jre17 = MultiRTUtils.getExactJreName(21);
            }
            if (jre17 == null) {
                try {
                    jre17 = NewJREUtil.ensureRuntimeInstalled(this, 17);
                } catch (Exception e) {
                    Log.e("JavaGUILauncher", "Failed to auto-download Java 17 for installer", e);
                }
            }
            if (jre17 != null) {
                Runtime rt17 = MultiRTUtils.forceReread(jre17);
                if (rt17 != null && rt17.javaVersion >= 17 && rt17.javaVersion <= 21) {
                    return rt17;
                }
            }
        }
        int targetMajor = NewJREUtil.mapRequiredJavaMajor(javaVersion);
        String exactRuntime = MultiRTUtils.getExactJreName(targetMajor);
        if (exactRuntime == null && targetMajor == 17) {
            exactRuntime = MultiRTUtils.getExactJreName(21);
        }
        if (exactRuntime == null) {
            try {
                exactRuntime = NewJREUtil.ensureRuntimeInstalled(this, targetMajor);
            } catch (Exception e) {
                Log.e("JavaGUILauncher", "Failed to auto-download Java " + targetMajor + " for installer", e);
            }
        }
        String nearestRuntime = exactRuntime != null ? exactRuntime : MultiRTUtils.getNearestJreName(javaVersion);
        if (nearestRuntime == null) {
            finalErrorDialog(getString(R.string.multirt_nocompatiblert, javaVersion));
            return null;
        }
        return MultiRTUtils.forceReread(nearestRuntime);
    }

    private boolean shouldPreferJava17ForInstaller(File modFile) {
        if (modFile == null || !modFile.isFile()) return false;
        // Inspect install_profile.json inside the JAR first so temp filenames ("mod-installer-temp") work accurately.
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(modFile)) {
            java.util.zip.ZipEntry prof = zf.getEntry("install_profile.json");
            if (prof != null) {
                try (InputStream in = zf.getInputStream(prof)) {
                    String raw = Tools.read(in);
                    com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
                    if (!root.has("spec")) return false; // Legacy Forge v1 (1.7-1.12.2) needs Java 8.
                    String mc = root.has("minecraft") && root.get("minecraft").isJsonPrimitive()
                            ? root.get("minecraft").getAsString() : "";
                    for (int minor = 7; minor <= 16; minor++) {
                        if (mc.equals("1." + minor) || mc.startsWith("1." + minor + ".")) {
                            return false;
                        }
                    }
                    return true;
                }
            }
        } catch (Exception ignored) {}
        String name = modFile.getName().toLowerCase();
        if (!name.contains("forge") && !name.contains("installer")) return false;
        for (int minor = 7; minor <= 16; minor++) {
            if (name.contains("1." + minor + ".") || name.contains("1." + minor + "-")) {
                return false;
            }
        }
        return true;
    }

    private File findModPath(List<String> argList) {
        int argsSize = argList.size();
        for (int i = 0; i < argsSize; i++) {
            if (!argList.get(i).equals("-jar")) continue;
            int pathIndex = i + 1;
            if (pathIndex >= argsSize) return null;
            return new File(argList.get(pathIndex));
        }
        return null;
    }

    private void startModInstaller(File modFile, String javaArgs) {
        new Thread(() -> {
            try {
                LauncherProfiles.load();
                LauncherProfiles.write();
            } catch (Throwable ignored) {}
            List<String> argList = javaArgs != null ? Arrays.asList(javaArgs.split(" ")) : null;
            File selectedMod = modFile;
            if (selectedMod == null && argList != null) {
                selectedMod = findModPath(argList);
            }
            Runtime selectedRuntime;
            if (selectedMod == null || DEFAULT_PREF.getBoolean("disable_autojre_select", false)) {
                selectedRuntime = MultiRTUtils.forceReread(LauncherPreferences.PREF_DEFAULT_RUNTIME);
            } else {
                selectedRuntime = selectRuntime(selectedMod);
                if (selectedRuntime == null) return;
            }
            launchJavaRuntime(selectedRuntime, modFile, argList);
        }, "JREMainThread").start();
    }

    private void finalErrorDialog(CharSequence msg) {
        runOnUiThread(() -> new AlertDialog.Builder(this)
                .setTitle(R.string.global_error)
                .setMessage(msg)
                .setPositiveButton(android.R.string.ok, (d, w) -> this.finish())
                .setCancelable(false)
                .show());
    }

    @Override
    public void onResume() {
        super.onResume();
        final int uiOptions = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
        final View decorView = getWindow().getDecorView();
        decorView.setSystemUiVisibility(uiOptions);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View v, MotionEvent e) {
        boolean isDown;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                isDown = true;
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_UP:
                isDown = false;
                break;
            default:
                return false;
        }

        switch (v.getId()) {
            case R.id.installmod_mouse_pri:
                AWTInputBridge.sendMousePress(AWTInputEvent.BUTTON1_DOWN_MASK, isDown);
                break;
            case R.id.installmod_mouse_sec:
                AWTInputBridge.sendMousePress(AWTInputEvent.BUTTON3_DOWN_MASK, isDown);
                break;
        }
        if (isDown) switch (v.getId()) {
            case R.id.installmod_window_moveup:
                AWTInputBridge.nativeMoveWindow(0, -10);
                break;
            case R.id.installmod_window_movedown:
                AWTInputBridge.nativeMoveWindow(0, 10);
                break;
            case R.id.installmod_window_moveleft:
                AWTInputBridge.nativeMoveWindow(-10, 0);
                break;
            case R.id.installmod_window_moveright:
                AWTInputBridge.nativeMoveWindow(10, 0);
                break;
        }
        return true;
    }

    public void placeMouseAt(float x, float y) {
        mMousePointerImageView.setX(x);
        mMousePointerImageView.setY(y);
    }

    @SuppressWarnings("SuspiciousNameCombination")
    void sendScaledMousePosition(float x, float y) {
        x = androidx.core.math.MathUtils.clamp(x, mTextureView.getX(), mTextureView.getX() + mTextureView.getWidth());
        y = androidx.core.math.MathUtils.clamp(y, mTextureView.getY(), mTextureView.getY() + mTextureView.getHeight());

        AWTInputBridge.sendMousePos(
                (int) MathUtils.map(x, mTextureView.getX(), mTextureView.getX() + mTextureView.getWidth(), 0, AWTCanvasView.AWT_CANVAS_WIDTH),
                (int) MathUtils.map(y, mTextureView.getY(), mTextureView.getY() + mTextureView.getHeight(), 0, AWTCanvasView.AWT_CANVAS_HEIGHT)
        );
    }

    public void forceClose(View v) {
        Tools.dialogForceClose(this);
    }

    public void openLogOutput(View v) {
        mLoggerView.setVisibility(View.VISIBLE);
    }

    public void toggleVirtualMouse(View v) {
        mIsVirtualMouseEnabled = !mIsVirtualMouseEnabled;
        mTouchPad.setVisibility(mIsVirtualMouseEnabled ? View.VISIBLE : View.GONE);
        Toast.makeText(this,
                mIsVirtualMouseEnabled ? R.string.control_mouseon : R.string.control_mouseoff,
                Toast.LENGTH_SHORT).show();
    }

    public void launchJavaRuntime(Runtime runtime, File modFile, List<String> javaArgs) {
        JREUtils.redirectAndPrintJRELog();
        try {
            List<String> javaArgList = new ArrayList<>();
            Tools.getCacioJavaArgs(javaArgList, runtime.javaVersion == 8, this);
            if (javaArgs != null) {
                javaArgList.addAll(javaArgs);
            }
            if (modFile != null) {
                javaArgList.add("-jar");
                javaArgList.add(modFile.getAbsolutePath());
            }

            Logger.appendToLog("Info: Java arguments: " + Arrays.toString(javaArgList.toArray(new String[0])));

            JREUtils.launchJavaVM(this, runtime, null, javaArgList, LauncherPreferences.PREF_CUSTOM_JAVA_ARGS);
        } catch (Throwable th) {
            Tools.showError(this, th, true);
        }
    }

    public void toggleKeyboard(View view) {
        mTouchCharInput.switchKeyboardState();
    }

    public void performCopy(View view) {
        AWTInputBridge.sendKey(' ', AWTInputEvent.VK_CONTROL, 1);
        AWTInputBridge.sendKey(' ', AWTInputEvent.VK_C);
        AWTInputBridge.sendKey(' ', AWTInputEvent.VK_CONTROL, 0);
    }

    public void performPaste(View view) {
        AWTInputBridge.sendKey(' ', AWTInputEvent.VK_CONTROL, 1);
        AWTInputBridge.sendKey(' ', AWTInputEvent.VK_V);
        AWTInputBridge.sendKey(' ', AWTInputEvent.VK_CONTROL, 0);
    }

    public int getJavaVersion(File modFile) {
        try (ZipFile zipFile = new ZipFile(modFile)) {
            ZipEntry manifest = zipFile.getEntry("META-INF/MANIFEST.MF");
            if (manifest == null) return -1;

            String manifestString = Tools.read(zipFile.getInputStream(manifest));
            String mainClass = Tools.extractUntilCharacter(manifestString, "Main-Class:", '\n');
            if (mainClass == null) return -1;

            mainClass = mainClass.trim().replace('.', '/') + ".class";
            ZipEntry mainClassFile = zipFile.getEntry(mainClass);
            if (mainClassFile == null) return -1;

            InputStream classStream = zipFile.getInputStream(mainClassFile);
            byte[] bytesWeNeed = new byte[8];
            int readCount = classStream.read(bytesWeNeed);
            classStream.close();
            if (readCount < 8) return -1;

            ByteBuffer byteBuffer = ByteBuffer.wrap(bytesWeNeed);
            if (byteBuffer.getInt() != 0xCAFEBABE) return -1;
            short minorVersion = byteBuffer.getShort();
            short majorVersion = byteBuffer.getShort();
            Log.i("JavaGUILauncher", majorVersion + "," + minorVersion);
            return classVersionToJavaVersion(majorVersion);
        } catch (Exception e) {
            Log.e("JavaVersion", "Exception thrown", e);
            return -1;
        }
    }

    public static int classVersionToJavaVersion(int majorVersion) {
        if (majorVersion < 46) return 2;
        return majorVersion - 44;
    }
}

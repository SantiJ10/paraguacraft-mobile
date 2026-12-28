package net.paraguacraft.mobile;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;
import android.widget.Toast;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.utils.MCOptionUtils;

import org.json.JSONObject;

import java.io.File;

/**
 * Modo ahorro de batería / térmico reversible: guarda los valores originales de options.txt
 * en .pg_battery_backup.json antes de bajar FPS/distancia/partículas, y los restaura
 * automáticamente cuando el jugador desactiva el modo ahorro.
 */
public final class BatterySaver {
    public static final String PREF_ENABLED = "pgBatterySaver";
    public static final String PREF_FPS = "pgBatterySaverFps";
    private static final String BACKUP_FILE = ".pg_battery_backup.json";
    private static final String[] TRACKED_KEYS = {
            "maxFps", "renderDistance", "simulationDistance", "enableVsync", "particles"
    };
    private static final String TAG = "PgBatterySaver";
    private static Object sThermalListener = null;

    private BatterySaver() {}

    public static boolean isEnabled() {
        return LauncherPreferences.DEFAULT_PREF != null
                && LauncherPreferences.DEFAULT_PREF.getBoolean(PREF_ENABLED, false);
    }

    public static int fpsCap() {
        try {
            return Integer.parseInt(LauncherPreferences.DEFAULT_PREF.getString(PREF_FPS, "45"));
        } catch (Exception e) {
            return 45;
        }
    }

    public static void setConfig(boolean enabled, int fps) {
        if (LauncherPreferences.DEFAULT_PREF == null) return;
        LauncherPreferences.DEFAULT_PREF.edit()
                .putBoolean(PREF_ENABLED, enabled)
                .putString(PREF_FPS, String.valueOf(fps))
                .apply();
        if (!enabled) {
            try {
                restoreIfBackedUp(OptimizedInstaller.activeGameDir());
            } catch (Throwable ignored) {}
        }
    }

    /** Restaura los valores originales de options.txt si fueron bajados por BatterySaver. */
    public static boolean restoreIfBackedUp(File gameDir) {
        if (gameDir == null) return false;
        File backup = new File(gameDir, BACKUP_FILE);
        if (!backup.isFile()) return false;
        try {
            JSONObject saved = new JSONObject(Tools.read(backup.getAbsolutePath()));
            MCOptionUtils.load(gameDir.getAbsolutePath());
            for (String key : TRACKED_KEYS) {
                if (saved.has(key) && !saved.isNull(key)) {
                    String val = saved.optString(key, null);
                    if (val != null && !val.isEmpty()) {
                        MCOptionUtils.set(key, val);
                    }
                }
            }
            MCOptionUtils.save();
            //noinspection ResultOfMethodCallIgnored
            backup.delete();
            Log.i(TAG, "Opciones originales restauradas en " + gameDir.getName());
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "No se pudo restaurar backup de ahorro de batería", e);
            return false;
        }
    }

    /** Aplica los límites al options.txt de la instancia (o restaura si está desactivado). */
    public static void applyToGameDir(File gameDir) {
        if (gameDir == null) return;
        if (!isEnabled()) {
            restoreIfBackedUp(gameDir);
            return;
        }
        try {
            MCOptionUtils.load(gameDir.getAbsolutePath());
            File backup = new File(gameDir, BACKUP_FILE);
            if (!backup.isFile()) {
                JSONObject orig = new JSONObject();
                for (String key : TRACKED_KEYS) {
                    String cur = MCOptionUtils.get(key);
                    if (cur != null) orig.put(key, cur);
                }
                Tools.write(backup.getAbsolutePath(), orig.toString());
            }
            int cap = fpsCap();
            lowerTo("maxFps", cap, 260);
            lowerTo("renderDistance", 6, 12);
            lowerTo("simulationDistance", 5, 12);
            MCOptionUtils.set("enableVsync", "false");
            // particles: 0 = todas, 1 = reducidas, 2 = mínimas
            String particles = MCOptionUtils.get("particles");
            int p = parse(particles, 0);
            if (p < 1) MCOptionUtils.set("particles", "1");
            MCOptionUtils.save();
            Log.i(TAG, "Ahorro de batería aplicado (FPS " + cap + ")");
        } catch (Throwable e) {
            Log.w(TAG, "No se pudo aplicar ahorro de batería", e);
        }
    }

    private static void lowerTo(String key, int max, int defaultValue) {
        int current = parse(MCOptionUtils.get(key), defaultValue);
        if (current <= 0 || current > max) MCOptionUtils.set(key, String.valueOf(max));
    }

    private static int parse(String s, int def) {
        try {
            return s == null ? def : (int) Float.parseFloat(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    /** Avisa cuando el celular está caliente (Android 10+). */
    public static void watchThermal(Activity activity) {
        if (!isEnabled() || sThermalListener != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        try {
            final Context appCtx = activity.getApplicationContext();
            PowerManager pm = (PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            PowerManager.OnThermalStatusChangedListener listener = status -> {
                if (status >= PowerManager.THERMAL_STATUS_SEVERE) {
                    Toast.makeText(appCtx,
                            "El celular está muy caliente: bajá la distancia de render o hacé una pausa.",
                            Toast.LENGTH_LONG).show();
                } else if (status == PowerManager.THERMAL_STATUS_MODERATE) {
                    Toast.makeText(appCtx,
                            "El celular se está calentando. Puede bajar el rendimiento.",
                            Toast.LENGTH_SHORT).show();
                }
            };
            pm.addThermalStatusListener(appCtx.getMainExecutor(), listener);
            sThermalListener = listener;
        } catch (Throwable e) {
            Log.w(TAG, "Thermal listener no disponible", e);
        }
    }

    public static void unwatchThermal(Context ctx) {
        if (sThermalListener == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || ctx == null) return;
        try {
            PowerManager pm = (PowerManager) ctx.getApplicationContext().getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                pm.removeThermalStatusListener((PowerManager.OnThermalStatusChangedListener) sThermalListener);
            }
        } catch (Throwable ignored) {}
        sThermalListener = null;
    }
}

package net.paraguacraft.mobile;

import net.kdt.pojavlaunch.Tools;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Limpia archivos que el launcher y el juego regeneran solos: logs viejos, crash-reports,
 * descargas a medias (.part) e instaladores en caché.
 * NUNCA toca mundos (saves), mods, resourcepacks, shaders, capturas, opciones ni runtimes de Java.
 */
public final class StorageCleaner {
    private static final int MAX_DEPTH = 3;
    private static final long MIN_AGE_MS = 10L * 60L * 1000L; // Never touch files modified in the last 10 minutes.

    private StorageCleaner() {}

    public static final class Result {
        public final List<File> files = new ArrayList<>();
        public long bytes = 0;

        public String humanSize() {
            return formatSize(bytes);
        }
    }

    private static boolean isSafeToDelete(File f, long cutoffMs) {
        if (f == null || !f.isFile()) return false;
        long modified = f.lastModified();
        return modified <= 0L || modified < cutoffMs;
    }

    public static Result scan() {
        Result r = new Result();
        boolean tasksActive = net.kdt.pojavlaunch.progresskeeper.ProgressKeeper.getTaskCount() > 0;
        long cutoff = System.currentTimeMillis() - MIN_AGE_MS;
        File home = new File(Tools.DIR_GAME_HOME);
        // Logs y crash-reports de cada instancia (incluye .minecraft)
        collectGameDirs(home, 0, r, cutoff);
        if (tasksActive) {
            return r; // Do not touch cache/part files while downloads or installs are active.
        }
        // Caché del launcher: instaladores y descargas temporales antiguas
        File cache = Tools.DIR_CACHE;
        if (cache != null && cache.isDirectory()) {
            File[] list = cache.listFiles();
            if (list != null) {
                for (File f : list) {
                    if (!isSafeToDelete(f, cutoff)) continue;
                    String n = f.getName().toLowerCase(Locale.ROOT);
                    if (n.endsWith(".jar") || n.endsWith(".tar.xz") || n.endsWith(".zip")
                            || n.endsWith(".apk") || n.endsWith(".part") || n.endsWith(".tmp") || n.endsWith(".log")) {
                        add(r, f);
                    }
                }
            }
        }
        // Descargas a medias huérfanas (>10 min) en librerías y versiones
        collectPartFiles(new File(Tools.DIR_HOME_LIBRARY), 0, r, cutoff);
        collectPartFiles(new File(Tools.DIR_HOME_VERSION), 0, r, cutoff);
        return r;
    }

    public static long clean(Result r) {
        if (net.kdt.pojavlaunch.progresskeeper.ProgressKeeper.getTaskCount() > 0) {
            return 0;
        }
        long cutoff = System.currentTimeMillis() - MIN_AGE_MS;
        long freed = 0;
        for (File f : r.files) {
            if (!isSafeToDelete(f, cutoff)) continue;
            long len = f.length();
            if (f.delete()) freed += len;
        }
        return freed;
    }

    private static void collectGameDirs(File dir, int depth, Result r, long cutoff) {
        if (dir == null || !dir.isDirectory() || depth > MAX_DEPTH) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) {
            if (!c.isDirectory()) continue;
            String name = c.getName();
            if ("logs".equals(name)) {
                File[] logs = c.listFiles();
                if (logs != null) {
                    for (File l : logs) {
                        // Se conserva latest.log (la sesión actual) y debug.log
                        if (isSafeToDelete(l, cutoff) && (l.getName().endsWith(".log.gz") || l.getName().matches(".*-\\d+\\.log"))) {
                            add(r, l);
                        }
                    }
                }
            } else if ("crash-reports".equals(name)) {
                File[] reports = c.listFiles();
                if (reports != null) for (File f : reports) if (isSafeToDelete(f, cutoff)) add(r, f);
            } else if (isProtected(name)) {
                // no entrar a carpetas de contenido del jugador
            } else {
                collectGameDirs(c, depth + 1, r, cutoff);
            }
        }
    }

    private static boolean isProtected(String name) {
        switch (name) {
            case "saves": case "mods": case "resourcepacks": case "shaderpacks": case "screenshots":
            case "config": case "assets": case "libraries": case "versions": case "schematics":
                return true;
            default:
                return false;
        }
    }

    private static void collectPartFiles(File dir, int depth, Result r, long cutoff) {
        if (dir == null || !dir.isDirectory() || depth > 12) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) {
            if (c.isDirectory()) collectPartFiles(c, depth + 1, r, cutoff);
            else if (c.getName().endsWith(".part") && isSafeToDelete(c, cutoff)) add(r, c);
        }
    }

    private static void add(Result r, File f) {
        r.files.add(f);
        r.bytes += f.length();
    }

    public static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
        if (bytes >= 1024L * 1024) return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.ROOT, "%d KB", bytes / 1024);
    }
}

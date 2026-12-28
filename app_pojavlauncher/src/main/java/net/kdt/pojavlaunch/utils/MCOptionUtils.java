package net.kdt.pojavlaunch.utils;
import static org.lwjgl.glfw.CallbackBridge.windowHeight;
import static org.lwjgl.glfw.CallbackBridge.windowWidth;

import android.os.Build;
import android.os.FileObserver;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.Tools;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

public class MCOptionUtils {
    private static final Object sLock = new Object();
    private static final HashMap<String,String> sParameterMap = new HashMap<>();
    private static final ArrayList<WeakReference<MCOptionListener>> sOptionListeners = new ArrayList<>();
    private static FileObserver sFileObserver;
    private static String sOptionFolderPath = null;
    public interface MCOptionListener {
        /** Called when an option is changed. Don't know which one though */
        void onOptionChanged();
    }


    public static void load(){
        String path;
        synchronized (sLock) {
            path = sOptionFolderPath == null ? Tools.DIR_GAME_NEW : sOptionFolderPath;
        }
        load(path);
    }

    public static void load(@NonNull String folderPath) {
        synchronized (sLock) {
            File optionFile = new File(folderPath + "/options.txt");
            if(!optionFile.exists()) {
                try {
                    File parent = optionFile.getParentFile();
                    if (parent != null) parent.mkdirs();
                    optionFile.createNewFile();
                } catch (IOException e) { e.printStackTrace(); }
            }

            if(sFileObserver == null || !Objects.equals(sOptionFolderPath, folderPath)){
                if (sFileObserver != null) sFileObserver.stopWatching();
                sOptionFolderPath = folderPath;
                setupFileObserver();
            }
            sOptionFolderPath = folderPath;

            sParameterMap.clear();

            try (BufferedReader reader = new BufferedReader(new FileReader(optionFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    int firstColonIndex = line.indexOf(':');
                    if(firstColonIndex < 0) {
                        Log.w(Tools.APP_NAME, "No colon on line \""+line+"\", skipping");
                        continue;
                    }
                    sParameterMap.put(line.substring(0,firstColonIndex), line.substring(firstColonIndex+1));
                }
            } catch (IOException e) {
                Log.w(Tools.APP_NAME, "Could not load options.txt", e);
            }
        }
    }

    public static void set(String key, String value) {
        synchronized (sLock) {
            sParameterMap.put(key, value);
        }
    }

    /** Set an array of String, instead of a simple value. Not supported on all options */
    public static void set(String key, List<String> values){
        synchronized (sLock) {
            sParameterMap.put(key, values.toString());
        }
    }

    public static String get(String key){
        synchronized (sLock) {
            return sParameterMap.get(key);
        }
    }

    /** @return A list of values from an array stored as a string */
    public static List<String> getAsList(String key){
        String value = get(key);

        // Fallback if the value doesn't exist
        if (value == null) return new ArrayList<>();

        // Remove the edges
        value = value.replace("[", "").replace("]", "");
        if (value.isEmpty()) return new ArrayList<>();

        return Arrays.asList(value.split(","));
    }

    public static void save() {
        synchronized (sLock) {
            if (sOptionFolderPath == null) sOptionFolderPath = Tools.DIR_GAME_NEW;
            StringBuilder result = new StringBuilder();
            for(String key : sParameterMap.keySet())
                result.append(key)
                        .append(':')
                        .append(sParameterMap.get(key))
                        .append('\n');

            try {
                if (sFileObserver != null) sFileObserver.stopWatching();
                Tools.write(sOptionFolderPath + "/options.txt", result.toString());
            } catch (IOException e) {
                Log.w(Tools.APP_NAME, "Could not save options.txt", e);
            } finally {
                if (sFileObserver != null) sFileObserver.startWatching();
            }
        }
    }

    /** @return The stored Minecraft GUI scale, also auto-computed if on auto-mode or improper setting */
    public static int getMcScale() {
        String str = MCOptionUtils.get("guiScale");
        int guiScale = 0;
        if (str != null) {
            try { guiScale = Integer.parseInt(str.trim()); } catch (NumberFormatException ignored) {}
        }

        int scale = Math.max(Math.min(windowWidth / 320, windowHeight / 240), 1);
        if(scale < guiScale || guiScale == 0){
            guiScale = scale;
        }

        return guiScale;
    }

    /** Add a file observer to reload options on file change
     * Listeners get notified of the change */
    private static void setupFileObserver(){
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q){
            sFileObserver = new FileObserver(new File(sOptionFolderPath + "/options.txt"), FileObserver.MODIFY) {
                @Override
                public void onEvent(int i, @Nullable String s) {
                    MCOptionUtils.load();
                    notifyListeners();
                }
            };
        }else{
            sFileObserver = new FileObserver(sOptionFolderPath + "/options.txt", FileObserver.MODIFY) {
                @Override
                public void onEvent(int i, @Nullable String s) {
                    MCOptionUtils.load();
                    notifyListeners();
                }
            };
        }

        sFileObserver.startWatching();
    }

    /** Notify the option listeners */
    public static void notifyListeners(){
        List<MCOptionListener> snapshot = new ArrayList<>();
        synchronized (sLock) {
            java.util.Iterator<WeakReference<MCOptionListener>> it = sOptionListeners.iterator();
            while (it.hasNext()) {
                MCOptionListener l = it.next().get();
                if (l == null) it.remove();
                else snapshot.add(l);
            }
        }
        for (MCOptionListener optionListener : snapshot) {
            optionListener.onOptionChanged();
        }
    }

    /** Add an option listener, notice how we don't have a reference to it */
    public static void addMCOptionListener(MCOptionListener listener){
        synchronized (sLock) {
            sOptionListeners.add(new WeakReference<>(listener));
        }
    }

    /** Remove a listener from existence, or at least, its reference here */
    public static void removeMCOptionListener(MCOptionListener listener){
        synchronized (sLock) {
            java.util.Iterator<WeakReference<MCOptionListener>> it = sOptionListeners.iterator();
            while (it.hasNext()) {
                MCOptionListener l = it.next().get();
                if (l == null || l == listener) {
                    it.remove();
                }
            }
        }
    }

}

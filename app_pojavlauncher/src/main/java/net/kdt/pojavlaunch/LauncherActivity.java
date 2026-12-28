package net.kdt.pojavlaunch;

import static android.content.res.Configuration.ORIENTATION_PORTRAIT;
import static net.kdt.pojavlaunch.Tools.getMods;
import static net.kdt.pojavlaunch.Tools.hasMods;
import static net.kdt.pojavlaunch.Tools.isOnline;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.database.Cursor;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.util.Log;
import android.view.View;
import android.widget.ImageButton;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentContainerView;
import androidx.fragment.app.FragmentManager;

import com.kdt.mcgui.ProgressLayout;
import com.kdt.mcgui.mcAccountSpinner;

import net.kdt.pojavlaunch.contracts.OpenDocumentWithExtension;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.extra.ExtraListener;
import net.kdt.pojavlaunch.fragments.GamepadMapperFragment;
import net.kdt.pojavlaunch.fragments.MainMenuFragment;
import net.kdt.pojavlaunch.fragments.MicrosoftLoginFragment;
import net.kdt.pojavlaunch.fragments.SelectAuthFragment;
import net.kdt.pojavlaunch.lifecycle.ContextAwareDoneListener;
import net.kdt.pojavlaunch.lifecycle.ContextExecutor;
import net.kdt.pojavlaunch.modloaders.LWJGL3ifyUtils;
import net.kdt.pojavlaunch.modloaders.modpacks.ModloaderInstallTracker;
import net.kdt.pojavlaunch.modloaders.modpacks.api.CommonApi;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModLoader;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModpackInstaller;
import net.kdt.pojavlaunch.modloaders.modpacks.api.NotificationDownloadListener;
import net.kdt.pojavlaunch.modloaders.modpacks.imagecache.IconCacheJanitor;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.prefs.screens.LauncherPreferenceFragment;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.progresskeeper.TaskCountListener;
import net.kdt.pojavlaunch.services.ProgressServiceKeeper;
import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader;
import net.kdt.pojavlaunch.tasks.AsyncVersionList;
import net.kdt.pojavlaunch.tasks.MinecraftDownloader;
import net.kdt.pojavlaunch.utils.NotificationUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;
import net.paraguacraft.mobile.BrandPack;
import net.paraguacraft.mobile.ControlHubFragment;
import net.paraguacraft.mobile.ControlScheme;
import net.paraguacraft.mobile.DeviceProbe;
import net.paraguacraft.mobile.DeviceTier;
import net.paraguacraft.mobile.MobileCompat;
import net.paraguacraft.mobile.OptimizedInstaller;
import net.paraguacraft.mobile.ParaguaSkinsFragment;
import net.paraguacraft.mobile.SkinHelper;
import net.paraguacraft.mobile.StoreInstall;
import net.paraguacraft.mobile.UpdateCheck;
import net.paraguacraft.mobile.Wallpaper;
import net.paraguacraft.mobile.WorkspaceFragment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;

public class LauncherActivity extends BaseActivity {
    public static final String SETTING_FRAGMENT_TAG = "SETTINGS_FRAGMENT";
    private boolean mIrisAttempted;
    private String mLastIrisProfileKey;
    private boolean mSkipPreLaunchRefresh;

    public final ActivityResultLauncher<Object> modInstallerLauncher =
            registerForActivityResult(new OpenDocumentWithExtension("jar"), (data)->{
                if(data != null) Tools.launchModInstaller(this, data);
            });
    public final ActivityResultLauncher<Object> modpackImportLauncher =
            registerForActivityResult(new OpenDocumentWithExtension(new String[]{"zip", "mrpack"}), (data)->{
                if(data != null) {
                    PojavApplication.sExecutorService.execute(() -> {
                        try {
                            // Copy ZIP file to cache
                            long fileSize = -1;
                            try (Cursor returnCursor = getContentResolver().query(data, new String[]{OpenableColumns.SIZE}, null, null, null)) {
                                if (returnCursor != null && returnCursor.moveToFirst()) {
                                    fileSize = returnCursor.getLong(0);
                                }
                            }
                            File modpackFile = new File(Tools.DIR_CACHE, "import_modpack_placeholdername.cf");
                            try (InputStream inputStream = getContentResolver().openInputStream(data)){
                                FileOutputStream output = new FileOutputStream(modpackFile);
                                byte[] b = new byte[262144];
                                int read;
                                int readTotal = 0;
                                while ((read = inputStream.read(b)) != -1) {
                                    output.write(b, 0, read);
                                    readTotal += read;
                                    String readMB = fileSize > 0 ? String.format(Locale.US, "%.2f", readTotal / (1024.0 * 1024.0)) : "unknown";
                                    String totalMB = fileSize > 0 ? String.format(Locale.US, "%.2f", fileSize / (1024.0 * 1024.0)) : "unknown";
                                    int progress = fileSize > 0 ? (int) ((readTotal * 100L) / fileSize) : 0;
                                    ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, progress, R.string.import_modpack_copy, readMB, totalMB);
                                }
                                output.flush();
                                output.close();
                            }
                            ModLoader loaderInfo = new CommonApi(getString(R.string.curseforge_api_key)).importModpack(modpackFile);
                            modpackFile.delete();
                            if (loaderInfo == null) return;
                            loaderInfo.getDownloadTask(new NotificationDownloadListener(this, loaderInfo)).run();
                        } catch (IOException e) {
                            Tools.showErrorRemote(this, R.string.modpack_install_download_failed, e);
                            ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                        } catch (IllegalArgumentException e) {
                            Tools.showError(this, R.string.not_modpack_file, e);
                            ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                        } catch (NoSuchAlgorithmException e) {
                            ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                            // Should literally never happen because SHA-1 is required Java spec
                            throw new RuntimeException(e);
                        }
                    });
                }
            });

    private mcAccountSpinner mAccountSpinner;
    private FragmentContainerView mFragmentView;
    private ImageButton mSettingsButton;
    private ProgressLayout mProgressLayout;
    private ProgressServiceKeeper mProgressServiceKeeper;
    private ModloaderInstallTracker mInstallTracker;
    private NotificationManager mNotificationManager;

    /* Allows to switch from one button "type" to another */
    private final FragmentManager.FragmentLifecycleCallbacks mFragmentCallbackListener = new FragmentManager.FragmentLifecycleCallbacks() {
        @Override
        public void onFragmentResumed(@NonNull FragmentManager fm, @NonNull Fragment f) {
            mSettingsButton.setImageDrawable(ContextCompat.getDrawable(getBaseContext(), f instanceof MainMenuFragment
                    ? R.drawable.ic_menu_settings : R.drawable.ic_menu_home));
        }
    };

    /* Listener for the back button in settings */
    private final ExtraListener<String> mBackPreferenceListener = (key, value) -> {
        if(value.equals("true")) onBackPressed();
        return false;
    };

    /* Listener for the auth method selection screen */
    private final ExtraListener<Boolean> mSelectAuthMethod = (key, value) -> {
        Fragment fragment = getSupportFragmentManager().findFragmentById(mFragmentView.getId());
        if (fragment instanceof SelectAuthFragment) return false;

        Tools.swapFragment(this, SelectAuthFragment.class, SelectAuthFragment.TAG, null);
        return false;
    };

    /* Listener for the settings fragment */
    private final View.OnClickListener mSettingButtonListener = v -> {
        Fragment fragment = getSupportFragmentManager().findFragmentById(mFragmentView.getId());
        if(fragment instanceof MainMenuFragment){
            Tools.swapFragment(this, LauncherPreferenceFragment.class, SETTING_FRAGMENT_TAG, null);
        } else{
            // The setting button doubles as a home button now
            Tools.backToMainMenu(this);
        }
    };

    private final ExtraListener<Boolean> mLaunchGameListener = (key, value) -> {
        if(ProgressLayout.hasProcesses()){
            Toast.makeText(this, R.string.tasks_ongoing, Toast.LENGTH_LONG).show();
            return false;
        }

        String selectedProfile = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE,"");
        if (LauncherProfiles.mainProfileJson == null || !LauncherProfiles.mainProfileJson.profiles.containsKey(selectedProfile)){
            Toast.makeText(this, R.string.error_no_version, Toast.LENGTH_LONG).show();
            return false;
        }
        MinecraftProfile prof = LauncherProfiles.mainProfileJson.profiles.get(selectedProfile);
        if (prof == null || prof.lastVersionId == null || "Unknown".equals(prof.lastVersionId)){
            Toast.makeText(this, R.string.error_no_version, Toast.LENGTH_LONG).show();
            return false;
        }

        DeviceTier.reconcile(this);
        DeviceProbe.applyToWindow(this);
        BrandPack.inject(this, prof);
        File gameDir = Tools.getGameDirPath(prof);
        try {
            StoreInstall.repairSaves(gameDir);
            String mc = mcVersionOf(prof);
            if (!new File(gameDir, "options.txt").isFile()) {
                OptimizedInstaller.applyFpsOnly(this, gameDir, mc, DeviceTier.current(this));
            }
            if (!selectedProfile.equals(mLastIrisProfileKey)) {
                mLastIrisProfileKey = selectedProfile;
                mIrisAttempted = false;
            }
            if (!mIrisAttempted && OptimizedInstaller.needsIris(gameDir)) {
                mIrisAttempted = true;
                final String irisMc = mc;
                Toast.makeText(this, "Instalando Iris…", Toast.LENGTH_SHORT).show();
                ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.global_waiting);
                PojavApplication.sExecutorService.execute(() -> {
                    try {
                        OptimizedInstaller.ensureFabricIris(this, gameDir, irisMc, msg -> {});
                    } catch (Exception e) {
                        Log.w("PgLaunch", "Iris", e);
                    }
                    ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                    Tools.runOnUiThread(() -> ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true));
                });
                return false;
            }
        } catch (Exception ignored) {}
        if (prof.name != null && prof.name.startsWith("Optimized ")) {
            try {
                String mc = mcVersionOf(prof);
                OptimizedInstaller.applyOptionsIfNeeded(this, gameDir, mc, DeviceTier.current(this));
            } catch (Exception ignored) {}
        }

        net.kdt.pojavlaunch.value.MinecraftAccount activeAcc = mAccountSpinner.getSelectedAccount();
        if (activeAcc == null) {
            Toast.makeText(this, R.string.no_saved_accounts, Toast.LENGTH_LONG).show();
            ExtraCore.setValue(ExtraConstants.SELECT_AUTH_METHOD, true);
            return false;
        }

        // Pre-launch automatic token refresh for expired Microsoft / Yggdrasil sessions.
        if (!mSkipPreLaunchRefresh && isOnline(this) && !activeAcc.isLocal() && !activeAcc.isDemo()
                && System.currentTimeMillis() >= activeAcc.expiresAt) {
            if (activeAcc.isMicrosoft && activeAcc.msaRefreshToken != null && !"0".equals(activeAcc.msaRefreshToken)) {
                Toast.makeText(this, "Renovando sesión de Microsoft…", Toast.LENGTH_SHORT).show();
                new net.kdt.pojavlaunch.authenticator.microsoft.MicrosoftBackgroundLogin(
                        true, activeAcc.msaRefreshToken, activeAcc.msClientId
                ).performLogin(
                        null,
                        refreshed -> {
                            mSkipPreLaunchRefresh = true;
                            ExtraCore.setValue(ExtraConstants.MOJANG_LOGIN_TODO, new String[]{refreshed.username, "__PG_RELOAD__"});
                            ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true);
                        },
                        err -> new androidx.appcompat.app.AlertDialog.Builder(this)
                                .setTitle("No se pudo renovar la sesión")
                                .setMessage("Microsoft no respondió o tu sesión venció (" + err.getMessage() + ").\n¿Querés iniciar igual en modo sin conexión o volver a iniciar sesión?")
                                .setPositiveButton("Iniciar igual", (d, w) -> {
                                    mSkipPreLaunchRefresh = true;
                                    ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true);
                                })
                                .setNeutralButton("Re-iniciar sesión", (d, w) -> ExtraCore.setValue(ExtraConstants.SELECT_AUTH_METHOD, true))
                                .setNegativeButton(android.R.string.cancel, null)
                                .show()
                );
                return false;
            } else if (activeAcc.isYggdrasil()) {
                Toast.makeText(this, "Validando cuenta Yggdrasil…", Toast.LENGTH_SHORT).show();
                ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE_MICROSOFT, 30);
                PojavApplication.sNetworkExecutor.execute(() -> {
                    try {
                        net.paraguacraft.mobile.YggdrasilAuth.refreshIfNeeded(activeAcc);
                        ProgressLayout.clearProgress(ProgressLayout.AUTHENTICATE_MICROSOFT);
                        Tools.runOnUiThread(() -> {
                            mSkipPreLaunchRefresh = true;
                            ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true);
                        });
                    } catch (Exception err) {
                        ProgressLayout.clearProgress(ProgressLayout.AUTHENTICATE_MICROSOFT);
                        Tools.runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            new androidx.appcompat.app.AlertDialog.Builder(this)
                                    .setTitle("Sesión Yggdrasil vencida")
                                    .setMessage("No se pudo validar tu cuenta (" + err.getMessage() + ").")
                                    .setPositiveButton("Iniciar igual", (d, w) -> {
                                        mSkipPreLaunchRefresh = true;
                                        ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true);
                                    })
                                    .setNeutralButton("Volver a iniciar sesión", (d, w) -> ExtraCore.setValue(ExtraConstants.SELECT_AUTH_METHOD, true))
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .show();
                        });
                    }
                });
                return false;
            }
        }
        mSkipPreLaunchRefresh = false;

        // Override whatever version is in use and replace it with lwjgl3ify if needed
        List<File> lwjgl3ifyJars = getMods("lwjgl3ify-3");
        if (!lwjgl3ifyJars.isEmpty()) {
            if (lwjgl3ifyJars.size() > 1) {
                // "Duplicate LWJGL3ify jars found, cannot launch."
                Tools.dialogOnUiThread(this, R.string.global_error, R.string.mc_download_failed);
                return false;
            }

            File lwjgl3ifyJar = lwjgl3ifyJars.get(0);

            // If the version contains lwjgl3ify, its probably someone who knows what they're doing
            // so lets leave that alone
            if (!prof.lastVersionId.toLowerCase().contains("lwjgl3ify")) {
                try {
                    prof.lastVersionId = LWJGL3ifyUtils.installJson(lwjgl3ifyJar).id;
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
                LauncherProfiles.mainProfileJson.profiles.put(selectedProfile, prof);
                LauncherProfiles.write();


            }
            // We just installed a json, we need internet + online acc to download so we add super
            // basic detection whether lwjgl3ify assets were downloaded
            try {
                String jsonPath = LWJGL3ifyUtils.getJsonPath(LWJGL3ifyUtils.getProfileID(lwjgl3ifyJar));
                File lwjgl3ifyClientJar = new File(jsonPath.replace(".json", ".jar"));
                if (!lwjgl3ifyClientJar.exists()){
                    if (mAccountSpinner.getSelectedAccount().isLocal() || !isOnline(this)){
                        Tools.dialogOnUiThread(this, R.string.global_error, R.string.mc_download_failed);
                        return false;
                    }
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        String normalizedVersionId = AsyncMinecraftDownloader.normalizeVersionId(prof.lastVersionId);
        if (normalizedVersionId != null) {
            String lowerId = normalizedVersionId.toLowerCase(Locale.ROOT);
            if (lowerId.startsWith("neoforge-")
                    && !net.kdt.pojavlaunch.modloaders.ForgeUtils.verifyForgeInstallation(normalizedVersionId, false)) {
                String loaderVer = normalizedVersionId.substring("neoforge-".length());
                Toast.makeText(this, "Reparando instalación de NeoForge (" + loaderVer + ")…", Toast.LENGTH_LONG).show();
                ModLoader loaderInfo = new ModLoader(ModLoader.MOD_LOADER_NEOFORGE, loaderVer, "");
                PojavApplication.sExecutorService.execute(
                        new net.kdt.pojavlaunch.modloaders.NeoForgeDownloadTask(
                                new NotificationDownloadListener(this, loaderInfo), loaderVer)
                );
                return false;
            } else if (lowerId.contains("forge")
                    && !net.kdt.pojavlaunch.modloaders.ForgeUtils.verifyForgeInstallation(normalizedVersionId, false)) {
                String fullForgeVer = net.kdt.pojavlaunch.modloaders.ForgeUtils.extractFullForgeVersion(normalizedVersionId);
                if (fullForgeVer != null) {
                    Toast.makeText(this, "Reparando instalación de Forge (" + fullForgeVer + ")…", Toast.LENGTH_LONG).show();
                    String[] parts = fullForgeVer.split("-", 2);
                    ModLoader loaderInfo = new ModLoader(ModLoader.MOD_LOADER_FORGE,
                            parts.length > 1 ? parts[1] : fullForgeVer,
                            parts[0]);
                    PojavApplication.sExecutorService.execute(
                            new net.kdt.pojavlaunch.modloaders.ForgeDownloadTask(
                                    new NotificationDownloadListener(this, loaderInfo), fullForgeVer)
                    );
                    return false;
                }
            }
        }
        JMinecraftVersionList.Version mcVersion = AsyncMinecraftDownloader.getListedVersion(normalizedVersionId);

        new MinecraftDownloader().start(
                this,
                mcVersion,
                normalizedVersionId,
                new ContextAwareDoneListener(this, normalizedVersionId)
        );
        return false;
    };

    private final TaskCountListener mDoubleLaunchPreventionListener = taskCount -> {
        // Hide the notification that starts the game if there are tasks executing.
        // Prevents the user from trying to launch the game with tasks ongoing.
        if(taskCount > 0) {
            Tools.runOnUiThread(() ->
                    mNotificationManager.cancel(NotificationUtils.NOTIFICATION_ID_GAME_START)
            );
        }
    };

    private ActivityResultLauncher<String> mRequestNotificationPermissionLauncher;
    private ActivityResultLauncher<String> mRequestMicrophonePermissionLauncher;
    private WeakReference<Runnable> mRequestNotificationPermissionRunnable;
    private WeakReference<Runnable> mRequestMicrophonePermissionRunnable;

    @Override
    protected boolean shouldIgnoreNotch() {
        return getResources().getConfiguration().orientation == ORIENTATION_PORTRAIT;
    }

    @Override
    public boolean setFullscreen() {
        return false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pojav_launcher);
        FragmentManager fragmentManager = getSupportFragmentManager();
        // If we don't have a back stack root yet...
        if(fragmentManager.getBackStackEntryCount() < 1) {
            // Manually add the first fragment to the backstack to get easily back to it
            // There must be a better way to handle the root though...
            // (artDev: No, there is not. I've spent days researching this for another unrelated project.)
            fragmentManager.beginTransaction()
                    .setReorderingAllowed(true)
                    .addToBackStack("ROOT")
                    .add(R.id.container_fragment, MainMenuFragment.class, null, "ROOT").commit();
        }


        IconCacheJanitor.runJanitor();
        mRequestNotificationPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                isAllowed -> {
                    if(!isAllowed) handleNoNotificationPermission();
                    else {
                        Runnable runnable = Tools.getWeakReference(mRequestNotificationPermissionRunnable);
                        if(runnable != null) runnable.run();
                    }
                }
        );
        mRequestMicrophonePermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                isAllowed -> {
                    if(!isAllowed) handleNoNotificationPermission();
                    else {
                        Runnable runnable = Tools.getWeakReference(mRequestMicrophonePermissionRunnable);
                        if(runnable != null) runnable.run();
                    }
                }
        );
        getWindow().setBackgroundDrawable(null);
        bindViews();
        applyEdgeToEdgeInsets();
        setupPersistentHubHeader();
        Wallpaper.apply(this);
        ControlScheme.applyCurrent(this);
        checkNotificationPermission();
        mNotificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        ProgressKeeper.addTaskCountListener(mDoubleLaunchPreventionListener);
        ProgressKeeper.addTaskCountListener((mProgressServiceKeeper = new ProgressServiceKeeper(this)));

        mSettingsButton.setOnClickListener(mSettingButtonListener);
        View cafecito = findViewById(R.id.pg_cafecito);
        if (cafecito != null) {
            cafecito.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://cafecito.app/amin1001")));
                } catch (Exception e) {
                    Toast.makeText(this, "https://cafecito.app/amin1001", Toast.LENGTH_LONG).show();
                }
            });
        }
        ProgressKeeper.addTaskCountListener(mProgressLayout);
        ExtraCore.addExtraListener(ExtraConstants.BACK_PREFERENCE, mBackPreferenceListener);
        ExtraCore.addExtraListener(ExtraConstants.SELECT_AUTH_METHOD, mSelectAuthMethod);

        ExtraCore.addExtraListener(ExtraConstants.LAUNCH_GAME, mLaunchGameListener);

        new AsyncVersionList().getVersionList(versions -> ExtraCore.setValue(ExtraConstants.RELEASE_TABLE, versions), false);

        mInstallTracker = new ModloaderInstallTracker(this);

        mProgressLayout.observe(ProgressLayout.DOWNLOAD_MINECRAFT);
        UpdateCheck.maybePrompt(this);
        mProgressLayout.observe(ProgressLayout.UNPACK_RUNTIME);
        mProgressLayout.observe(ProgressLayout.INSTALL_MODPACK);
        mProgressLayout.observe(ProgressLayout.AUTHENTICATE_MICROSOFT);
        mProgressLayout.observe(ProgressLayout.DOWNLOAD_VERSION_LIST);
    }

    private void applyEdgeToEdgeInsets() {
        View root = findViewById(R.id.pg_launcher_root);
        View header = findViewById(R.id.pg_launcher_header);
        if (root == null || header == null) return;

        final int hLeft = header.getPaddingLeft();
        final int hTop = header.getPaddingTop();
        final int hRight = header.getPaddingRight();
        final int hBottom = header.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
            );
            header.setPadding(
                    hLeft + safe.left,
                    hTop + safe.top,
                    hRight + safe.right,
                    hBottom
            );
            if (mFragmentView != null) {
                mFragmentView.setPadding(safe.left, 0, safe.right, 0);
            }
            if (mProgressLayout != null) {
                mProgressLayout.setPadding(safe.left, 0, safe.right, safe.bottom);
            }
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    private void setupPersistentHubHeader() {
        View logo = findViewById(R.id.pg_header_logo);
        View title = findViewById(R.id.pg_header_title);
        View.OnClickListener goHome = v -> {
            if (getVisibleFragment("ROOT") == null) {
                Tools.backToMainMenu(this);
            }
        };
        if (logo != null) logo.setOnClickListener(goHome);
        if (title != null) title.setOnClickListener(goHome);

        View library = findViewById(R.id.pg_hub_library);
        View controls = findViewById(R.id.pg_hub_controls);
        View skins = findViewById(R.id.pg_hub_skins);
        if (library != null) {
            library.setOnClickListener(v -> {
                if (getVisibleFragment(WorkspaceFragment.TAG) == null) {
                    Tools.swapFragment(this, WorkspaceFragment.class, WorkspaceFragment.TAG, null);
                }
            });
        }
        if (controls != null) {
            controls.setOnClickListener(v -> {
                if (getVisibleFragment(ControlHubFragment.TAG) == null) {
                    Tools.swapFragment(this, ControlHubFragment.class, ControlHubFragment.TAG, null);
                }
            });
            controls.setOnLongClickListener(v -> {
                if (getVisibleFragment(GamepadMapperFragment.TAG) == null) {
                    Tools.swapFragment(this, GamepadMapperFragment.class, GamepadMapperFragment.TAG, null);
                }
                return true;
            });
        }
        if (skins != null) {
            skins.setOnClickListener(v -> {
                if (getVisibleFragment(ParaguaSkinsFragment.TAG) == null) {
                    Tools.swapFragment(this, ParaguaSkinsFragment.class, ParaguaSkinsFragment.TAG, null);
                }
            });
        }

        // Responsive collapse for narrow landscape phones
        int widthDp = getResources().getConfiguration().screenWidthDp;
        if (widthDp > 0 && widthDp < 680 && title != null) {
            title.setVisibility(View.GONE);
        }
        if (widthDp > 0 && widthDp < 580) {
            View cafecito = findViewById(R.id.pg_cafecito);
            if (cafecito != null) cafecito.setVisibility(View.GONE);
            if (mAccountSpinner != null && mAccountSpinner.getLayoutParams() != null) {
                mAccountSpinner.getLayoutParams().width = Math.round(132 * getResources().getDisplayMetrics().density);
                mAccountSpinner.requestLayout();
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        UpdateCheck.handleInstallerIntent(this, intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ContextExecutor.setActivity(this);
        mInstallTracker.attach();
        UpdateCheck.retryPending(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ContextExecutor.clearActivity();
        mInstallTracker.detach();
    }

    @Override
    protected void onStart() {
        super.onStart();
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(mFragmentCallbackListener, true);
    }

    @Override
    protected void onStop() {
        getSupportFragmentManager().unregisterFragmentLifecycleCallbacks(mFragmentCallbackListener);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mProgressLayout.cleanUpObservers();
        ProgressKeeper.removeTaskCountListener(mProgressLayout);
        ProgressKeeper.removeTaskCountListener(mProgressServiceKeeper);
        ProgressKeeper.removeTaskCountListener(mDoubleLaunchPreventionListener);
        ExtraCore.removeExtraListenerFromValue(ExtraConstants.BACK_PREFERENCE, mBackPreferenceListener);
        ExtraCore.removeExtraListenerFromValue(ExtraConstants.SELECT_AUTH_METHOD, mSelectAuthMethod);
        ExtraCore.removeExtraListenerFromValue(ExtraConstants.LAUNCH_GAME, mLaunchGameListener);
    }

    /** Custom implementation to feel more natural when a backstack isn't present */
    @Override
    public void onBackPressed() {
        MicrosoftLoginFragment fragment = (MicrosoftLoginFragment) getVisibleFragment(MicrosoftLoginFragment.TAG);
        if(fragment != null){
            if(fragment.canGoBack()){
                fragment.goBack();
                return;
            }
        }

        // Check if we are at the root then
        if(getVisibleFragment("ROOT") != null){
            finish();
        }

        super.onBackPressed();
    }

    @Override
    public void onAttachedToWindow() {
        LauncherPreferences.computeNotchSize(this);
    }

    @SuppressWarnings("SameParameterValue")
    private Fragment getVisibleFragment(String tag){
        Fragment fragment = getSupportFragmentManager().findFragmentByTag(tag);
        if(fragment != null && fragment.isVisible()) {
            return fragment;
        }
        return null;
    }

    @SuppressWarnings("unused")
    private Fragment getVisibleFragment(int id){
        Fragment fragment = getSupportFragmentManager().findFragmentById(id);
        if(fragment != null && fragment.isVisible()) {
            return fragment;
        }
        return null;
    }

    private void checkNotificationPermission() {
        if(LauncherPreferences.PREF_SKIP_NOTIFICATION_PERMISSION_CHECK ||
            checkForNotificationPermission()) {
            return;
        }

        if(ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.POST_NOTIFICATIONS)) {
            showNotificationPermissionReasoning();
            return;
        }
        askForNotificationPermission(null);
    }

    private void showNotificationPermissionReasoning() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.notification_permission_dialog_title)
                .setMessage(R.string.notification_permission_dialog_text)
                .setPositiveButton(android.R.string.ok, (d, w) -> askForNotificationPermission(null))
                .setNegativeButton(android.R.string.cancel, (d, w)-> handleNoNotificationPermission())
                .show();
    }

    private void handleNoNotificationPermission() {
        LauncherPreferences.PREF_SKIP_NOTIFICATION_PERMISSION_CHECK = true;
        LauncherPreferences.DEFAULT_PREF.edit()
                .putBoolean(LauncherPreferences.PREF_KEY_SKIP_NOTIFICATION_CHECK, true)
                .apply();
        Toast.makeText(this, R.string.notification_permission_toast, Toast.LENGTH_LONG).show();
    }

    public boolean checkForNotificationPermission() {
        return Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_DENIED;
    }
    public boolean checkForMicrophonePermission() {
        return ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_DENIED;
    }

    public void askForNotificationPermission(Runnable onSuccessRunnable) {
        if(Build.VERSION.SDK_INT < 33) return;
        if(onSuccessRunnable != null) {
            mRequestNotificationPermissionRunnable = new WeakReference<>(onSuccessRunnable);
        }
        mRequestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
    }

    public void askForMicrophonePermission(Runnable onSuccessRunnable) {
        if(onSuccessRunnable != null) {
            mRequestMicrophonePermissionRunnable = new WeakReference<>(onSuccessRunnable);
        }
        mRequestMicrophonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);
    }

    /** Stuff all the view boilerplate here */
    private void bindViews(){
        mFragmentView = findViewById(R.id.container_fragment);
        mSettingsButton = findViewById(R.id.setting_button);
        mAccountSpinner = findViewById(R.id.account_spinner);
        mProgressLayout = findViewById(R.id.progress_layout);
    }

    public static String mcVersionOf(MinecraftProfile p) {
        if (p == null) return "";
        if (p.name != null && p.name.startsWith("Optimized ")) {
            return p.name.substring("Optimized ".length())
                    .replace("Forge", "")
                    .replace("Fabric", "")
                    .trim();
        }
        String id = p.lastVersionId != null ? p.lastVersionId : "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(1\\.\\d+(?:\\.\\d+)?|26\\.\\d+)").matcher(id);
        return m.find() ? m.group(1) : id;
    }
}

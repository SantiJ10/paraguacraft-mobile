package net.paraguacraft.mobile

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import net.kdt.pojavlaunch.LauncherActivity
import net.kdt.pojavlaunch.PojavApplication
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.prefs.LauncherPreferences
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile
import net.paraguacraft.mobile.ui.PgActionTile
import net.paraguacraft.mobile.ui.PgColors
import net.paraguacraft.mobile.ui.PgGlassCard
import net.paraguacraft.mobile.ui.PgPill
import net.paraguacraft.mobile.ui.PgSecondaryButton
import net.paraguacraft.mobile.ui.composeFragmentView
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

/**
 * Asistente pre-launch (nunca in-game). Diálogo Compose Material 3 con scroll
 * para evitar recortes en teléfonos en horizontal.
 */
object ParaguaBot {
    private const val DIALOG_TAG = "PG_PARAGUABOT_DIALOG"

    @JvmStatic
    fun show(ctx: Context) {
        val act = ctx as? FragmentActivity
        if (act != null && !act.isFinishing && !act.isDestroyed) {
            val fm = act.supportFragmentManager
            if (fm.findFragmentByTag(DIALOG_TAG) == null) {
                ParaguaBotDialogFragment().show(fm, DIALOG_TAG)
            }
            return
        }
        Toast.makeText(ctx, contextSummary(ctx), Toast.LENGTH_LONG).show()
    }

    @JvmStatic
    fun contextSummary(ctx: Context): String {
        val tier = DeviceTier.current(ctx)
        var pack = "(ninguno)"
        val id = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null)
        LauncherProfiles.load()
        if (id != null && LauncherProfiles.mainProfileJson != null) {
            val p = LauncherProfiles.mainProfileJson.profiles[id]
            if (p != null) pack = "${p.name} / ${p.lastVersionId}"
        }
        val probe = DeviceTier.probe(ctx)
        val fpsLabel = if (DeviceTier.uncapFps(ctx)) "ilimitado" else "${DeviceTier.fpsCap(ctx)} Hz"
        return "Pack: $pack\n${probe.summary()}\ngama $tier · Xmx ${LauncherPreferences.PREF_RAM_ALLOCATION}M · FPS $fpsLabel"
    }

    internal fun matchPack(man: OptimizedManifest?, p: MinecraftProfile?): OptimizedManifest.Pack? {
        if (man == null || p == null || p.name == null || !p.name.startsWith("Optimized ")) return null
        val tail = p.name.substring("Optimized ".length).trim()
        val wantForge = tail.lowercase().contains("forge") ||
                (p.lastVersionId != null && p.lastVersionId.lowercase().contains("forge"))
        val mc = tail.replace("Forge", "").replace("Fabric", "").trim()
        val packs = man.packs()
        for (cand in packs) {
            if (cand.mc == mc && ("forge" == cand.loader) == wantForge) return cand
        }
        for (cand in packs) {
            if (cand.mc == mc) return cand
        }
        return null
    }

    @JvmStatic
    internal fun heuristic(tail: String): String {
        val lower = tail.lowercase()
        return when {
            lower.contains("outofmemory") || lower.contains("java.lang.outofmemoryerror") ->
                "La JVM se quedó sin RAM. Bajá la gama (Paraguabot → Cambiar gama) o cerrá apps de Android. No uses ZGC."
            lower.contains("could not find or load main class") || lower.contains("no main manifest") ->
                "El loader o el JAR de Minecraft está incompleto. Reinstalá Optimized."
            lower.contains("voxy") || lower.contains("libc.so.6") || lower.contains("linuxlibrary") ->
                "Voxy (y similares) no corren en Android. Paraguacraft los desactiva al jugar. Volvé a entrar."
            lower.contains("mixin") || lower.contains("incompatible") ->
                "Conflicto de mods. En Android se desactivan Voxy/Nvidium (nativos de PC). Reinstalá Optimized si sigue fallando."
            lower.contains("opengl") || lower.contains("glfw") || lower.contains("zink") ->
                "Fallo de renderer. En gama baja usá GL4ES (opengles2), no Vulkan/Zink."
            else -> "Últimas líneas de latest.log:\n\n$tail"
        }
    }
}

class ParaguaBotDialogFragment : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        return dialog
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.92f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = composeFragmentView(requireContext()) {
        ParaguaBotSheet()
    }

    @Composable
    private fun ParaguaBotSheet() {
        val ctx = requireContext()
        val appCtx = ctx.applicationContext
        var refreshTick by remember { mutableIntStateOf(0) }
        val summary = remember(refreshTick) { ParaguaBot.contextSummary(ctx) }
        val uncap = remember(refreshTick) { DeviceTier.uncapFps(ctx) }
        val tier = remember(refreshTick) { DeviceTier.current(ctx) }
        val perfPreset = remember(refreshTick) { DeviceTier.currentPerformancePreset(ctx) }

        var busyTask by remember { mutableStateOf<String?>(null) }
        var taskResult by remember { mutableStateOf<String?>(null) }
        var showTierPicker by remember { mutableStateOf(false) }
        var showReinstallConfirm by remember { mutableStateOf(false) }
        var crashReportText by remember { mutableStateOf<String?>(null) }

        PgGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Paraguabot",
                            style = MaterialTheme.typography.headlineSmall,
                            color = PgColors.Secondary
                        )
                        PgPill(text = "Gama ${tier.uppercase()}", color = PgColors.Accent)
                    }
                    IconButton(onClick = { dismissAllowingStateLoss() }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cerrar",
                            tint = PgColors.TextSecondary
                        )
                    }
                }

                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PgColors.TextSecondary
                )

                // Quick performance preset selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        DeviceTier.PRESET_MAX_FPS to "Máximos FPS",
                        DeviceTier.PRESET_BALANCED to "Equilibrado",
                        DeviceTier.PRESET_BATTERY to "Ahorro de batería"
                    ).forEach { (presetKey, label) ->
                        PgGlassCard(
                            modifier = Modifier.weight(1f),
                            selected = perfPreset == presetKey,
                            onClick = {
                                if (busyTask == null) {
                                    DeviceTier.applyPerformancePreset(requireActivity(), presetKey)
                                    refreshTick++
                                    taskResult = "Perfil activo: $label"
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (perfPreset == presetKey) PgColors.Accent else PgColors.TextPrimary
                            )
                        }
                    }
                }

                // Live progress / result banner
                if (busyTask != null || !taskResult.isNullOrBlank()) {
                    PgGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        selected = busyTask != null,
                        contentPadding = PaddingValues(10.dp)
                    ) {
                        Text(
                            text = busyTask ?: taskResult.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (busyTask != null) PgColors.Accent else PgColors.WarmGold
                        )
                        if (busyTask != null) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = PgColors.Accent,
                                trackColor = PgColors.BorderSubtle
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PgActionTile(
                        icon = Icons.Rounded.Build,
                        title = "Reparar instancia",
                        subtitle = "Limpia mods de PC, repara mundos y verifica Iris.",
                        onClick = {
                            if (busyTask != null) return@PgActionTile
                            busyTask = "Verificando mods, mundos e Iris…"
                            taskResult = null
                            runRepair(appCtx) { finalMsg ->
                                busyTask = null
                                taskResult = finalMsg
                                refreshTick++
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    PgActionTile(
                        icon = Icons.Rounded.Refresh,
                        title = "Reinstalar Optimized",
                        subtitle = "Vuelve a descargar mods oficiales conservando los tuyos.",
                        accent = PgColors.WarmGold,
                        onClick = { if (busyTask == null) showReinstallConfirm = true },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PgActionTile(
                        icon = Icons.Rounded.Tune,
                        title = "Cambiar gama",
                        subtitle = "Ajusta RAM, resolución y renderer (lite / media / alta).",
                        accent = PgColors.Secondary,
                        onClick = { showTierPicker = true },
                        modifier = Modifier.weight(1f)
                    )
                    PgActionTile(
                        icon = Icons.Rounded.Speed,
                        title = if (uncap) "Limitar FPS a pantalla" else "FPS ilimitado",
                        subtitle = if (uncap) "Volver al tope de ${DeviceTier.fpsCap(ctx)} Hz." else "Desbloquear FPS como en PC (260).",
                        accent = PgColors.Accent,
                        onClick = {
                            toggleFps(ctx)
                            refreshTick++
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                PgActionTile(
                    icon = Icons.Rounded.BugReport,
                    title = "Explicar último crash",
                    subtitle = "Analiza latestlog.txt y latest.log con diagnóstico rápido.",
                    accent = PgColors.Danger,
                    onClick = {
                        Toast.makeText(ctx, "Analizando último log…", Toast.LENGTH_SHORT).show()
                        PojavApplication.sExecutorService.execute {
                            val result = buildCrashDiagnosis()
                            Tools.runOnUiThread {
                                if (isAdded) crashReportText = result
                            }
                        }
                    }
                )
            }
        }

        if (showTierPicker) {
            AlertDialog(
                onDismissRequest = { showTierPicker = false },
                containerColor = PgColors.SurfaceElevated,
                titleContentColor = PgColors.TextPrimary,
                textContentColor = PgColors.TextSecondary,
                title = { Text("Elegir gama de rendimiento") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            DeviceTier.LITE to "Lite (2–3 GB RAM · máxima estabilidad)",
                            DeviceTier.MEDIA to "Media (equilibrado)",
                            DeviceTier.ALTA to "Alta (máxima calidad y distancia)"
                        ).forEach { (value, label) ->
                            PgSecondaryButton(
                                text = label,
                                tint = if (tier == value) PgColors.Accent else PgColors.TextPrimary,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    DeviceTier.setTier(ctx, value)
                                    showTierPicker = false
                                    refreshTick++
                                    Toast.makeText(
                                        ctx,
                                        "Gama $value · Xmx ${LauncherPreferences.PREF_RAM_ALLOCATION}M",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            )
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showTierPicker = false }) {
                        Text("Cancelar", color = PgColors.TextSecondary)
                    }
                }
            )
        }

        if (showReinstallConfirm) {
            AlertDialog(
                onDismissRequest = { showReinstallConfirm = false },
                containerColor = PgColors.SurfaceElevated,
                titleContentColor = PgColors.TextPrimary,
                textContentColor = PgColors.TextSecondary,
                title = { Text("Reinstalar mods de Optimized") },
                text = {
                    Text("Se volverán a descargar los mods oficiales del perfil Optimized activo (conservando tus mods propios de la Tienda).")
                },
                confirmButton = {
                    TextButton(onClick = {
                        showReinstallConfirm = false
                        busyTask = "Reinstalando mods oficiales de Optimized…"
                        taskResult = null
                        runReinstall(
                            appCtx = appCtx,
                            onProgress = { msg -> busyTask = msg },
                            onDone = { finalMsg ->
                                busyTask = null
                                taskResult = finalMsg
                                refreshTick++
                            }
                        )
                    }) {
                        Text("Reinstalar", color = PgColors.Accent, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showReinstallConfirm = false }) {
                        Text("Cancelar", color = PgColors.TextSecondary)
                    }
                }
            )
        }

        crashReportText?.let { report ->
            AlertDialog(
                onDismissRequest = { crashReportText = null },
                containerColor = PgColors.SurfaceElevated,
                titleContentColor = PgColors.TextPrimary,
                textContentColor = PgColors.TextSecondary,
                title = { Text("Diagnóstico del último crash") },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(report, style = MaterialTheme.typography.bodyMedium, color = PgColors.TextPrimary)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { crashReportText = null }) {
                        Text("Cerrar", color = PgColors.Accent, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Crash diagnosis", report))
                            Toast.makeText(ctx, "Diagnóstico copiado.", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = PgColors.TextSecondary)
                            Spacer(Modifier.padding(horizontal = 2.dp))
                            Text("Copiar", color = PgColors.TextSecondary)
                        }
                        TextButton(onClick = { Tools.shareLog(ctx) }) {
                            Icon(Icons.Rounded.Share, contentDescription = null, tint = PgColors.WarmGold)
                            Spacer(Modifier.padding(horizontal = 2.dp))
                            Text("Compartir log", color = PgColors.WarmGold)
                        }
                    }
                }
            )
        }
    }

    private fun runRepair(appCtx: Context, onDone: (String) -> Unit) {
        PojavApplication.sExecutorService.execute {
            val dir = OptimizedInstaller.activeGameDir()
            val disabled = MobileCompat.sanitizeGameDir(dir)
            val worlds = StoreInstall.repairSaves(dir)
            try {
                val id = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null)
                LauncherProfiles.load()
                val p = if (id != null && LauncherProfiles.mainProfileJson != null) {
                    LauncherProfiles.mainProfileJson.profiles[id]
                } else null
                if (OptimizedInstaller.needsIris(dir)) {
                    OptimizedInstaller.ensureFabricIris(appCtx, dir, LauncherActivity.mcVersionOf(p)) {}
                }
            } catch (_: Exception) {}
            val mods = File(dir, "mods")
            val n = mods.list()?.size ?: 0
            val iris = OptimizedInstaller.hasIrisJar(dir)
            val msg = buildString {
                append("Instancia: ").append(dir.name).append(" · ").append(n).append(" en mods/")
                if (iris) append(" · Iris OK")
                if (worlds > 0) append(" · ").append(worlds).append(" mundo(s) reparado(s)")
                if (disabled > 0) append(" · ").append(disabled).append(" mods de PC desactivados")
            }
            Tools.runOnUiThread {
                if (isAdded) onDone(msg)
                Toast.makeText(appCtx, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun runReinstall(
        appCtx: Context,
        onProgress: (String) -> Unit,
        onDone: (String) -> Unit
    ) {
        PojavApplication.sExecutorService.execute {
            try {
                val man = OptimizedManifest.load(appCtx)
                val id = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null)
                LauncherProfiles.load()
                val p = if (id != null && LauncherProfiles.mainProfileJson != null) {
                    LauncherProfiles.mainProfileJson.profiles[id]
                } else null
                val pack = ParaguaBot.matchPack(man, p)
                if (pack == null) {
                    Tools.runOnUiThread {
                        if (isAdded) onDone("Seleccioná primero un perfil Optimized.")
                        Toast.makeText(appCtx, "Seleccioná primero un perfil Optimized.", Toast.LENGTH_LONG).show()
                    }
                    return@execute
                }
                OptimizedInstaller.reinstallMods(appCtx, pack) { step ->
                    Tools.runOnUiThread { if (isAdded) onProgress(step) }
                }
                Tools.runOnUiThread {
                    val ok = "Optimized ${pack.displayName()} reinstalado."
                    if (isAdded) onDone(ok)
                    Toast.makeText(appCtx, ok, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Tools.runOnUiThread {
                    val err = e.message ?: "Error al reinstalar Optimized."
                    if (isAdded) onDone(err)
                    Toast.makeText(appCtx, err, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun toggleFps(ctx: Context) {
        val next = !DeviceTier.uncapFps(ctx)
        DeviceTier.setUncapFps(ctx, next)
        val id = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null)
        LauncherProfiles.load()
        val p = if (id != null && LauncherProfiles.mainProfileJson != null) {
            LauncherProfiles.mainProfileJson.profiles[id]
        } else null
        if (p?.name != null && p.name.startsWith("Optimized ")) {
            val mc = p.name.substring("Optimized ".length).replace("Forge", "").replace("Fabric", "").trim()
            OptimizedInstaller.applyFpsOnly(ctx, Tools.getGameDirPath(p), mc, DeviceTier.current(ctx))
        }
        Toast.makeText(
            ctx,
            if (next) "FPS ilimitado." else "FPS limitado a ${DeviceTier.fpsCap(ctx)} Hz.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun buildCrashDiagnosis(): String {
        CrashDiagnosis.diagnose()?.let { return Tools.redactSensitiveLog(it) }
        val id = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null)
        LauncherProfiles.load()
        val p = if (id != null && LauncherProfiles.mainProfileJson != null) {
            LauncherProfiles.mainProfileJson.profiles[id]
        } else null
        val log = if (p != null) OptimizedInstaller.latestLog(p) else File(Tools.DIR_GAME_NEW, "logs/latest.log")
        if (!log.isFile) {
            return "No se encontró ningún latestlog.txt ni latest.log reciente."
        }
        return try {
            RandomAccessFile(log, "r").use { raf ->
                val len = raf.length()
                val start = maxOf(0L, len - 8192L)
                val buf = ByteArray((len - start).toInt())
                raf.seek(start)
                raf.readFully(buf)
                Tools.redactSensitiveLog(ParaguaBot.heuristic(String(buf, StandardCharsets.UTF_8)))
            }
        } catch (e: Exception) {
            e.message ?: "No se pudo leer el log."
        }
    }
}

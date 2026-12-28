package net.paraguacraft.mobile

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.fragment.app.Fragment
import net.kdt.pojavlaunch.PojavApplication
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.prefs.LauncherPreferences
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles
import net.paraguacraft.mobile.ui.PgColors
import net.paraguacraft.mobile.ui.PgGlassCard
import net.paraguacraft.mobile.ui.PgPageHeader
import net.paraguacraft.mobile.ui.PgPill
import net.paraguacraft.mobile.ui.PgPrimaryButton
import net.paraguacraft.mobile.ui.PgSecondaryButton
import net.paraguacraft.mobile.ui.composeFragmentView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pantalla Optimized (Jetpack Compose Material 3):
 * Telemetría real de hardware/gama/renderer, control de límite de FPS y
 * paquetes pre-optimizados de rendimiento (Fabric/Forge) listos en un toque.
 */
class OptimizedFragment : Fragment() {
    companion object {
        @JvmField
        val TAG = "PG_OPTIMIZED"
    }

    private val installingFlag = AtomicBoolean(false)
    private var isInstalling by mutableStateOf(false)
    private var statusMessage by mutableStateOf<String?>(null)
    private var refreshTick by mutableIntStateOf(0)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = composeFragmentView(requireContext()) {
        OptimizedScreen(refreshTick = refreshTick)
    }

    override fun onResume() {
        super.onResume()
        refreshTick++
        checkPendingForge()
    }

    private fun checkPendingForge() {
        val pending = LauncherPreferences.DEFAULT_PREF.getString(OptimizedInstaller.PREF_PENDING_FORGE_MC, null)
        if (pending.isNullOrEmpty()) return
        try {
            for (pack in OptimizedManifest.load(requireContext()).packs()) {
                if (pending != pack.key() && pending != pack.mc) continue
                if (OptimizedInstaller.findForgeVersionId(pack) == null) {
                    statusMessage = "Forge ${pack.displayName()}: terminá el instalador y volvé acá."
                    return
                }
                statusMessage = "Forge listo, bajando mods…"
                startInstall(pack, reinstall = false)
                return
            }
        } catch (e: Exception) {
            statusMessage = e.message
        }
    }

    @Composable
    private fun OptimizedScreen(refreshTick: Int) {
        val ctx = requireContext()
        val probe = remember(refreshTick) { DeviceTier.probe(ctx) }
        val tier = remember(refreshTick) { DeviceTier.current(ctx) }
        val resPct = remember(refreshTick, tier) { DeviceTier.resolutionPercent(ctx, tier) }
        val xmxMb = remember(refreshTick, tier) { DeviceTier.xmxMb(ctx, tier) }
        val rendererName = remember(refreshTick, tier) {
            val r = DeviceTier.renderer(ctx, tier)
            if (r.contains("gl4es") || r == "opengles2") "GL4ES (OpenGL ES 2)" else "MobileGlues (OpenGL 4.x)"
        }
        var uncapFps by remember(refreshTick) { mutableStateOf(DeviceTier.uncapFps(ctx)) }
        val fpsCap = remember(refreshTick) { DeviceTier.fpsCap(ctx) }

        val packsResult = remember(refreshTick) {
            runCatching { OptimizedManifest.load(ctx).packs() }
        }
        var selectedInstalledPack by remember { mutableStateOf<OptimizedManifest.Pack?>(null) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PgPageHeader(
                kicker = "Paraguacraft Optimized",
                title = "Packs optimizados de rendimiento",
                subtitle = "Instalá Fabric o Forge ya ajustado a tu GPU, RAM y tasa de refresco.",
                trailing = {
                    PgPill(text = "Gama ${tier.uppercase()}", color = PgColors.Accent)
                }
            )

            // Hardware telemetry + FPS card
            PgGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PgPill(text = "Res $resPct%", color = PgColors.Accent)
                    PgPill(text = "Xmx ${xmxMb} MB", color = PgColors.Secondary)
                    PgPill(text = rendererName, color = PgColors.WarmGold)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = probe.summary(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PgColors.TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "1.8.9 instala Forge solo. 1.12.2 / 1.20.1 Forge abren una ventana Java; cuando cierre, volvé acá.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PgColors.TextMuted
                )

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "FPS sin tope (modo PC · 260 FPS)",
                            style = MaterialTheme.typography.titleSmall,
                            color = PgColors.TextPrimary
                        )
                        Text(
                            text = if (uncapFps)
                                "FPS ilimitado. Desactivalo para cuidar batería (${fpsCap} Hz)."
                            else
                                "Limitado a la pantalla ($fpsCap Hz). Activalo para máximo rendimiento.",
                            style = MaterialTheme.typography.bodySmall,
                            color = PgColors.TextSecondary
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = uncapFps,
                        onCheckedChange = { next ->
                            uncapFps = next
                            DeviceTier.setUncapFps(ctx, next)
                            applyFpsToActiveProfile()
                            Toast.makeText(
                                ctx,
                                if (next) "FPS ilimitado (260)." else "FPS limitado a ${DeviceTier.fpsCap(ctx)} Hz.",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PgColors.TextPrimary,
                            checkedTrackColor = PgColors.Accent
                        )
                    )
                }
            }

            // Active install banner
            if (isInstalling || !statusMessage.isNullOrBlank()) {
                PgGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    selected = isInstalling
                ) {
                    Text(
                        text = statusMessage ?: "Preparando instalación…",
                        style = MaterialTheme.typography.titleSmall,
                        color = PgColors.Accent
                    )
                    if (isInstalling) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = PgColors.Accent,
                            trackColor = PgColors.BorderSubtle
                        )
                    }
                }
            }

            // Pack cards
            packsResult.onFailure { err ->
                PgGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No se pudo leer el manifesto Optimized: ${err.message}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PgColors.Danger
                    )
                }
            }.onSuccess { packs ->
                packs.forEach { pack ->
                    val installed = remember(refreshTick, isInstalling, pack.key()) {
                        OptimizedInstaller.isInstalled(pack)
                    }
                    val modCount = (pack.modrinth?.length() ?: 0) +
                            (pack.curseforge?.length() ?: 0) +
                            (pack.hosted?.length() ?: 0) +
                            if (pack.optifine != null) 1 else 0
                    val loaderLabel = if (pack.loader == "fabric") "Fabric" else "Forge ${pack.loaderVersion}"

                    PgGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        selected = installed,
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Optimized ${pack.displayName()}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PgColors.TextPrimary
                                    )
                                    PgPill(
                                        text = loaderLabel,
                                        color = if (pack.loader == "fabric") PgColors.Accent else PgColors.WarmGold
                                    )
                                    if (installed) {
                                        PgPill(text = "Instalado", color = PgColors.Accent)
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "$modCount mods optimizados · Java ${pack.javaMajor} · listo para móvil",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgColors.TextSecondary
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            if (installed) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PgPrimaryButton(
                                        text = "Usar",
                                        icon = Icons.Rounded.CheckCircle,
                                        enabled = !isInstalling,
                                        onClick = {
                                            OptimizedInstaller.selectProfile(pack)
                                            Toast.makeText(ctx, "Perfil activo. Pulsá Jugar.", Toast.LENGTH_LONG).show()
                                        }
                                    )
                                    PgSecondaryButton(
                                        text = "Reinstalar",
                                        icon = Icons.Rounded.Refresh,
                                        enabled = !isInstalling,
                                        onClick = { selectedInstalledPack = pack }
                                    )
                                }
                            } else {
                                PgPrimaryButton(
                                    text = "Instalar",
                                    icon = Icons.Rounded.Download,
                                    enabled = !isInstalling,
                                    onClick = { startInstall(pack, reinstall = false) }
                                )
                            }
                        }
                    }
                }
            }
        }

        selectedInstalledPack?.let { pack ->
            AlertDialog(
                onDismissRequest = { selectedInstalledPack = null },
                containerColor = PgColors.SurfaceElevated,
                titleContentColor = PgColors.TextPrimary,
                textContentColor = PgColors.TextSecondary,
                title = { Text("Reinstalar Optimized ${pack.displayName()}") },
                text = {
                    Text("Se volverán a bajar los mods oficiales de este pack (conservando tus mods propios de la Tienda).")
                },
                confirmButton = {
                    TextButton(onClick = {
                        selectedInstalledPack = null
                        startInstall(pack, reinstall = true)
                    }) {
                        Text("Reinstalar", color = PgColors.Accent, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { selectedInstalledPack = null }) {
                        Text("Cancelar", color = PgColors.TextSecondary)
                    }
                }
            )
        }
    }

    private fun applyFpsToActiveProfile() {
        try {
            val id = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null)
            LauncherProfiles.load()
            if (id == null || LauncherProfiles.mainProfileJson == null) return
            val p = LauncherProfiles.mainProfileJson.profiles[id] ?: return
            if (p.name == null || !p.name.startsWith("Optimized ")) return
            val mc = p.name.substring("Optimized ".length).replace("Forge", "").replace("Fabric", "").trim()
            OptimizedInstaller.applyFpsOnly(requireContext(), Tools.getGameDirPath(p), mc, DeviceTier.current(requireContext()))
        } catch (_: Exception) {}
    }

    private fun startInstall(pack: OptimizedManifest.Pack, reinstall: Boolean) {
        if (!installingFlag.compareAndSet(false, true)) {
            Toast.makeText(requireContext(), "Ya hay una instalación en curso…", Toast.LENGTH_SHORT).show()
            return
        }
        val appCtx = requireContext().applicationContext
        isInstalling = true
        statusMessage = if (reinstall) "Reinstalando Optimized ${pack.displayName()}…" else "Instalando Optimized ${pack.displayName()}…"

        PojavApplication.sExecutorService.execute {
            try {
                if (reinstall) {
                    OptimizedInstaller.reinstallMods(appCtx, pack) { msg ->
                        Tools.runOnUiThread { statusMessage = msg }
                    }
                } else {
                    OptimizedInstaller.install(appCtx, pack) { msg ->
                        Tools.runOnUiThread { statusMessage = msg }
                    }
                }
                LauncherPreferences.DEFAULT_PREF.edit().remove(OptimizedInstaller.PREF_PENDING_FORGE_MC).apply()
                Tools.runOnUiThread {
                    installingFlag.set(false)
                    isInstalling = false
                    statusMessage = "Optimized ${pack.displayName()} instalado correctamente."
                    refreshTick++
                    if (isAdded) {
                        Toast.makeText(requireContext(), "Listo. Pulsá Jugar.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (forge: OptimizedInstaller.ForgeGuiNeeded) {
                LauncherPreferences.DEFAULT_PREF.edit()
                    .putString(OptimizedInstaller.PREF_PENDING_FORGE_MC, pack.key())
                    .commit()
                Tools.runOnUiThread {
                    installingFlag.set(false)
                    isInstalling = false
                    statusMessage = "Abriendo instalador Forge ${pack.displayName()}…"
                    if (isAdded) {
                        startActivity(OptimizedInstaller.forgeInstallIntent(requireContext(), forge.installerJar, pack))
                        Toast.makeText(requireContext(), "Cuando el instalador diga éxito, volvé a Optimized.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                Tools.runOnUiThread {
                    installingFlag.set(false)
                    isInstalling = false
                    statusMessage = "Error: ${e.message}"
                    if (isAdded) {
                        Toast.makeText(requireContext(), e.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
}

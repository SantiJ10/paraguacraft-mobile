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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.fragments.ProfileTypeSelectFragment
import net.kdt.pojavlaunch.prefs.LauncherPreferences
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles
import net.paraguacraft.mobile.ui.PgActionTile
import net.paraguacraft.mobile.ui.PgColors
import net.paraguacraft.mobile.ui.PgGlassCard
import net.paraguacraft.mobile.ui.PgPageHeader
import net.paraguacraft.mobile.ui.PgPill
import net.paraguacraft.mobile.ui.PgSecondaryButton
import net.paraguacraft.mobile.ui.composeFragmentView
import java.io.File

/**
 * Biblioteca / Espacio de Paraguacraft migrado a Jetpack Compose Material 3.
 * Grid responsivo, cero I/O en hilo UI y diálogos integrados para Ahorro de batería y Limpiador.
 */
class WorkspaceFragment : Fragment() {
    companion object {
        @JvmField val TAG = "PG_WORKSPACE"
    }

    private data class TileSpec(
        val title: String,
        val subtitle: String,
        val icon: ImageVector,
        val accent: Color = PgColors.Accent,
        val badge: String? = null,
        val onClick: () -> Unit
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = composeFragmentView(requireContext()) {
        WorkspaceScreen()
    }

    @Composable
    private fun WorkspaceScreen() {
        val act = requireActivity()
        val scope = rememberCoroutineScope()
        var instanceName by remember { mutableStateOf("Cargando…") }
        var versionLine by remember { mutableStateOf("") }
        var saverEnabled by remember { mutableStateOf(BatterySaver.isEnabled()) }
        var saverFps by remember { mutableIntStateOf(BatterySaver.fpsCap()) }
        var perfPreset by remember { mutableStateOf(DeviceTier.currentPerformancePreset(act)) }
        var showBatteryDialog by remember { mutableStateOf(false) }
        var cleanerScan by remember { mutableStateOf<StorageCleaner.Result?>(null) }
        var scanningCleaner by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            val (name, ver) = withContext(Dispatchers.IO) {
                LauncherProfiles.load()
                val label = PgShell.instanceLabel()
                val pid = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null)
                val p = pid?.let { LauncherProfiles.mainProfileJson?.profiles?.get(it) }
                val dir = if (p != null) Tools.getGameDirPath(p) else OptimizedInstaller.activeGameDir()
                val mods = File(dir, "mods").listFiles { _, n -> n.endsWith(".jar") }?.size ?: 0
                val verStr = (p?.lastVersionId ?: "Sin versión") + " · $mods mods"
                label to verStr
            }
            instanceName = name
            versionLine = ver
        }

        val tiles = remember(saverEnabled, saverFps) {
            listOf(
                TileSpec("Buscar mods", "Modrinth + CurseForge para la instancia elegida.", Icons.Rounded.Extension) {
                    PgShell.openStore(act, "mod", false)
                },
                TileSpec("Buscar modpacks", "Packs completos listos para jugar en 1 toque.", Icons.Rounded.Inventory2, PgColors.Secondary) {
                    PgShell.openStore(act, "modpack", true)
                },
                TileSpec("Importar modpack", "Abrí un .mrpack o .zip desde tu celular.", Icons.Rounded.UploadFile) {
                    PgShell.importModpack(act)
                },
                TileSpec("Descargar Minecraft", "Optimized, Vanilla, Fabric, Forge, NeoForge y Quilt.", Icons.Rounded.Download, PgColors.WarmGold) {
                    Tools.swapFragment(act, ProfileTypeSelectFragment::class.java, ProfileTypeSelectFragment.TAG, null)
                },
                TileSpec("Instancias y mods", "Jugá, activá/desactivá mods, duplicá o repará.", Icons.Rounded.Layers) {
                    Tools.swapFragment(act, InstancesFragment::class.java, InstancesFragment.TAG, null)
                },
                TileSpec("Skins y capas", "Subida real a Mojang, CustomSkinLoader y galería.", Icons.Rounded.Face, PgColors.Secondary) {
                    Tools.swapFragment(act, ParaguaSkinsFragment::class.java, ParaguaSkinsFragment.TAG, null)
                },
                TileSpec("Paquetes de recursos", "Texturas y UI packs para tus instancias.", Icons.Rounded.Palette) {
                    PgShell.openStore(act, "resourcepack", false)
                },
                TileSpec("Shaders", "Paquetes visuales compatibles con Iris / MobileGlues.", Icons.Rounded.AutoAwesome, PgColors.WarmGold) {
                    PgShell.openStore(act, "shader", false)
                },
                TileSpec("Datapacks", "Instalá datapacks directo en tus mundos.", Icons.Rounded.ViewInAr) {
                    PgShell.openStore(act, "datapack", false)
                },
                TileSpec("Mundos", "Mapas jugables con extracción automática.", Icons.Rounded.Public) {
                    PgShell.openStore(act, "world", false)
                },
                TileSpec("Horizon · Motor Rust", "Motor nativo 26.3 experimental sin Java.", Icons.Rounded.RocketLaunch, PgColors.Secondary, "BETA") {
                    Tools.swapFragment(act, HorizonFragment::class.java, HorizonFragment.TAG, null)
                },
                TileSpec(
                    "Ahorro de batería",
                    if (saverEnabled) "Activo · tope $saverFps FPS y control térmico." else "Desactivado · tocá para limitar FPS y calor.",
                    Icons.Rounded.BatterySaver,
                    if (saverEnabled) PgColors.Accent else PgColors.WarmGold,
                    if (saverEnabled) "${saverFps} FPS" else null
                ) {
                    showBatteryDialog = true
                },
                TileSpec(
                    "Limpiar almacenamiento",
                    if (scanningCleaner) "Escaneando archivos temporales…" else "Borrá caché y logs viejos sin tocar mundos ni mods.",
                    Icons.Rounded.CleaningServices,
                    PgColors.WarmGold
                ) {
                    if (!scanningCleaner) {
                        scanningCleaner = true
                        scope.launch {
                            val res = withContext(Dispatchers.IO) { StorageCleaner.scan() }
                            scanningCleaner = false
                            cleanerScan = res
                        }
                    }
                },
                TileSpec("Archivos", "Explorá la carpeta de la instancia activa.", Icons.Rounded.FolderOpen) {
                    Tools.openPath(act, OptimizedInstaller.activeGameDir(), false)
                },
                TileSpec("ParaguaBot", "Diagnóstico de crashes, FPS y atajos rápidos.", Icons.Rounded.SmartToy, PgColors.Accent) {
                    ParaguaBot.show(act)
                }
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 210.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                PgPageHeader(
                    kicker = "ESPACIO PARAGUACRAFT",
                    title = "Biblioteca y Tienda",
                    subtitle = "Todo tu contenido, mods, instancias y herramientas de optimización en un solo lugar."
                )
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                PgGlassCard(
                    selected = true,
                    onClick = { Tools.swapFragment(act, InstancesFragment::class.java, InstancesFragment.TAG, null) },
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Instancia activa: $instanceName",
                                    color = PgColors.Accent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "$versionLine · tocá para cambiar o gestionar mods",
                                color = PgColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        PgSecondaryButton(
                            text = "Cambiar",
                            onClick = { Tools.swapFragment(act, InstancesFragment::class.java, InstancesFragment.TAG, null) }
                        )
                    }
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                PgGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Perfil rápido:",
                            color = PgColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        listOf(
                            DeviceTier.PRESET_MAX_FPS to "Máximos FPS",
                            DeviceTier.PRESET_BALANCED to "Equilibrado",
                            DeviceTier.PRESET_BATTERY to "Ahorro de batería"
                        ).forEach { (presetKey, label) ->
                            PgGlassCard(
                                selected = perfPreset == presetKey,
                                onClick = {
                                    DeviceTier.applyPerformancePreset(act, presetKey)
                                    perfPreset = presetKey
                                    saverEnabled = BatterySaver.isEnabled()
                                    saverFps = BatterySaver.fpsCap()
                                    Toast.makeText(act, "Perfil activo: $label", Toast.LENGTH_SHORT).show()
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (perfPreset == presetKey) PgColors.Accent else PgColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            items(tiles, key = { it.title }) { tile ->
                PgActionTile(
                    icon = tile.icon,
                    title = tile.title,
                    subtitle = tile.subtitle,
                    accent = tile.accent,
                    badge = tile.badge,
                    onClick = tile.onClick
                )
            }
        }

        if (showBatteryDialog) {
            AlertDialog(
                onDismissRequest = { showBatteryDialog = false },
                containerColor = PgColors.SurfaceElevated,
                title = { Text("Modo ahorro de batería", color = PgColors.TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Activar ahorro térmico y de FPS", color = PgColors.TextPrimary)
                            Switch(
                                checked = saverEnabled,
                                onCheckedChange = {
                                    saverEnabled = it
                                    BatterySaver.setConfig(it, saverFps)
                                    perfPreset = DeviceTier.currentPerformancePreset(act)
                                    DeviceProbe.applyToWindow(act)
                                },
                                colors = SwitchDefaults.colors(checkedTrackColor = PgColors.Accent)
                            )
                        }
                        Text("Límite máximo de FPS:", color = PgColors.TextSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(30, 45, 60).forEach { cap ->
                                PgGlassCard(
                                    selected = saverFps == cap,
                                    onClick = {
                                        saverFps = cap
                                        BatterySaver.setConfig(saverEnabled, cap)
                                    },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text("$cap FPS", fontWeight = FontWeight.Bold, color = PgColors.TextPrimary)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showBatteryDialog = false }) {
                        Text("Listo", color = PgColors.Accent, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        cleanerScan?.let { result ->
            AlertDialog(
                onDismissRequest = { cleanerScan = null },
                containerColor = PgColors.SurfaceElevated,
                title = { Text("Limpiar almacenamiento", color = PgColors.TextPrimary) },
                text = {
                    Text(
                        if (result.files.isEmpty()) "No hay archivos temporales ni logs viejos para borrar."
                        else "Se encontraron ${result.files.size} archivos temporales (${result.humanSize()}).\nTus mundos, mods y configuraciones no se tocan.",
                        color = PgColors.TextSecondary
                    )
                },
                confirmButton = {
                    if (result.files.isNotEmpty()) {
                        TextButton(onClick = {
                            cleanerScan = null
                            scope.launch {
                                val freed = withContext(Dispatchers.IO) { StorageCleaner.clean(result) }
                                Toast.makeText(
                                    requireContext(),
                                    "Se liberaron ${StorageCleaner.formatSize(freed)}.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }) {
                            Text("Liberar ${result.humanSize()}", color = PgColors.Accent, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { cleanerScan = null }) {
                        Text("Cerrar", color = PgColors.TextSecondary)
                    }
                }
            )
        }
    }
}

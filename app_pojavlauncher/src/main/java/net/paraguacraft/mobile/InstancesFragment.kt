package net.paraguacraft.mobile

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.extra.ExtraConstants
import net.kdt.pojavlaunch.extra.ExtraCore
import net.kdt.pojavlaunch.fragments.ProfileTypeSelectFragment
import net.kdt.pojavlaunch.prefs.LauncherPreferences
import net.kdt.pojavlaunch.profiles.ProfileIconCache
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile
import net.paraguacraft.mobile.ui.PgColors
import net.paraguacraft.mobile.ui.PgGlassCard
import net.paraguacraft.mobile.ui.PgPageHeader
import net.paraguacraft.mobile.ui.PgPill
import net.paraguacraft.mobile.ui.PgPrimaryButton
import net.paraguacraft.mobile.ui.PgSecondaryButton
import net.paraguacraft.mobile.ui.composeFragmentView
import java.io.File
import java.util.UUID

/**
 * Gestor moderno de Instancias en Jetpack Compose Material 3:
 * activar, jugar, abrir Gestor de Mods, duplicar, reparar mundos, renombrar y eliminar en background.
 */
class InstancesFragment : Fragment() {
    companion object {
        @JvmField val TAG = "PG_INSTANCES"
    }

    private data class InstanceRow(
        val key: String,
        val profile: MinecraftProfile,
        val displayName: String,
        val versionLabel: String,
        val dir: File,
        val modsCount: Int,
        val worldsCount: Int,
        val active: Boolean
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = composeFragmentView(requireContext()) {
        InstancesScreen()
    }

    @Composable
    private fun InstancesScreen() {
        val scope = rememberCoroutineScope()
        var rows by remember { mutableStateOf<List<InstanceRow>>(emptyList()) }
        var loading by remember { mutableStateOf(true) }
        var reloadKey by remember { mutableIntStateOf(0) }
        var renameTarget by remember { mutableStateOf<InstanceRow?>(null) }
        var renameText by remember { mutableStateOf("") }
        var deleteTarget by remember { mutableStateOf<InstanceRow?>(null) }
        var exportTarget by remember { mutableStateOf<InstanceRow?>(null) }
        var exportingMsg by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(reloadKey) {
            loading = true
            rows = withContext(Dispatchers.IO) { loadInstances() }
            loading = false
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            PgPageHeader(
                kicker = "INSTANCIAS Y PERFILES",
                title = "Tus instalaciones (${rows.size})",
                subtitle = "Jugá directo, gestioná mods/packs, duplicá o repará mundos sin trabar el launcher.",
                trailing = {
                    PgPrimaryButton(
                        text = "Nueva",
                        icon = Icons.Rounded.Add,
                        onClick = {
                            Tools.swapFragment(
                                requireActivity(),
                                ProfileTypeSelectFragment::class.java,
                                ProfileTypeSelectFragment.TAG,
                                null
                            )
                        }
                    )
                }
            )

            Spacer(Modifier.height(12.dp))

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = PgColors.Accent)
                }
            } else if (rows.isEmpty()) {
                PgGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Todavía no tenés instancias creadas. Tocá \"Nueva\" para descargar Minecraft u Optimized.", color = PgColors.TextSecondary)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 290.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 18.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(rows, key = { it.key }) { item ->
                        InstanceCard(
                            item = item,
                            onSelect = {
                                selectProfile(item.key)
                                reloadKey++
                            },
                            onPlay = {
                                selectProfile(item.key)
                                Tools.backToMainMenu(requireActivity())
                                ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true)
                            },
                            onContent = {
                                val args = Bundle().apply {
                                    putString(InstanceContentFragment.ARG_DIR, item.dir.absolutePath)
                                    putString(InstanceContentFragment.ARG_TITLE, item.displayName)
                                }
                                Tools.swapFragment(
                                    requireActivity(),
                                    InstanceContentFragment::class.java,
                                    InstanceContentFragment.TAG,
                                    args
                                )
                            },
                            onDuplicate = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { duplicateProfile(item) }
                                    Toast.makeText(requireContext(), "Instancia duplicada.", Toast.LENGTH_SHORT).show()
                                    reloadKey++
                                }
                            },
                            onRepair = {
                                scope.launch {
                                    val fixed = withContext(Dispatchers.IO) {
                                        val s = StoreInstall.repairSaves(item.dir)
                                        val m = MobileCompat.sanitizeGameDir(item.dir)
                                        s + m
                                    }
                                    Toast.makeText(
                                        requireContext(),
                                        if (fixed > 0) "Se repararon $fixed archivos/mundos." else "Instancia verificada, todo en orden.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            onFolder = { Tools.openPath(requireContext(), item.dir, false) },
                            onExport = { exportTarget = item },
                            onRename = {
                                renameTarget = item
                                renameText = item.displayName
                            },
                            onDelete = { deleteTarget = item }
                        )
                    }
                }
            }
        }

        renameTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { renameTarget = null },
                containerColor = PgColors.SurfaceElevated,
                title = { Text("Renombrar instancia", color = PgColors.TextPrimary) },
                text = {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        singleLine = true,
                        label = { Text("Nombre") }
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val newName = renameText.trim()
                        renameTarget = null
                        if (newName.isNotEmpty()) {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    LauncherProfiles.load()
                                    LauncherProfiles.mainProfileJson?.profiles?.get(target.key)?.name = newName
                                    LauncherProfiles.write()
                                }
                                ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, target.key)
                                reloadKey++
                            }
                        }
                    }) {
                        Text("Guardar", color = PgColors.Accent, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { renameTarget = null }) {
                        Text("Cancelar", color = PgColors.TextSecondary)
                    }
                }
            )
        }

        exportTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { if (exportingMsg == null) exportTarget = null },
                containerColor = PgColors.SurfaceElevated,
                title = { Text("Exportar / Backup · ${target.displayName}", color = PgColors.TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (exportingMsg != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = PgColors.Accent)
                                Text(exportingMsg!!, color = PgColors.TextPrimary)
                            }
                        } else {
                            Text(
                                "Compartí o guardá tu instancia como .mrpack (mods y configs) o respaldá tus mundos en un .zip.",
                                color = PgColors.TextSecondary
                            )
                            PgPrimaryButton(
                                text = "Exportar instancia (.mrpack)",
                                icon = Icons.Rounded.UploadFile,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    exportingMsg = "Empaquetando ${target.displayName}.mrpack…"
                                    scope.launch {
                                        val res = runCatching {
                                            withContext(Dispatchers.IO) {
                                                InstancePortability.exportMrpack(target.profile, target.displayName, target.dir)
                                            }
                                        }
                                        exportingMsg = null
                                        exportTarget = null
                                        if (!isAdded) return@launch
                                        res.onSuccess { file ->
                                            Toast.makeText(requireContext(), "Exportado: ${file.name}", Toast.LENGTH_LONG).show()
                                            Tools.openPath(requireContext(), file, true)
                                        }.onFailure { err ->
                                            Toast.makeText(requireContext(), err.message ?: "Error al exportar", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            )
                            PgSecondaryButton(
                                text = "Backup de mundos (.zip · ${target.worldsCount})",
                                icon = Icons.Rounded.Public,
                                tint = PgColors.WarmGold,
                                enabled = target.worldsCount > 0,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    exportingMsg = "Comprimiendo mundos de ${target.displayName}…"
                                    scope.launch {
                                        val res = runCatching {
                                            withContext(Dispatchers.IO) {
                                                InstancePortability.backupWorlds(target.displayName, target.dir)
                                            }
                                        }
                                        exportingMsg = null
                                        exportTarget = null
                                        if (!isAdded) return@launch
                                        res.onSuccess { file ->
                                            Toast.makeText(requireContext(), "Backup listo: ${file.name}", Toast.LENGTH_LONG).show()
                                            Tools.openPath(requireContext(), file, true)
                                        }.onFailure { err ->
                                            Toast.makeText(requireContext(), err.message ?: "Error al respaldar mundos", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            )
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    if (exportingMsg == null) {
                        TextButton(onClick = { exportTarget = null }) {
                            Text("Cerrar", color = PgColors.TextSecondary)
                        }
                    }
                }
            )
        }

        deleteTarget?.let { target ->
            val extraDir = target.profile.gameDir != null &&
                    (target.profile.gameDir.contains("optimized-")
                            || target.profile.gameDir.contains("custom_instances")
                            || target.profile.gameDir.contains("instances/"))
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                containerColor = PgColors.SurfaceElevated,
                title = { Text("Eliminar ${target.displayName}", color = PgColors.TextPrimary) },
                text = {
                    Text(
                        if (extraDir) "Se borrará el perfil y su carpeta de instancia en segundo plano. No se puede deshacer."
                        else "Se borrará solo el perfil. Los archivos compartidos de Minecraft quedan intactos.",
                        color = PgColors.TextSecondary
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        deleteTarget = null
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                LauncherProfiles.load()
                                LauncherProfiles.mainProfileJson?.profiles?.remove(target.key)
                                LauncherProfiles.write()
                                val selected = LauncherPreferences.DEFAULT_PREF.getString(
                                    LauncherPreferences.PREF_KEY_CURRENT_PROFILE, ""
                                )
                                if (target.key == selected) {
                                    val first = LauncherProfiles.mainProfileJson?.profiles?.keys?.firstOrNull()
                                    if (first != null) selectProfile(first)
                                }
                                if (extraDir && target.dir.isDirectory && target.dir != File(Tools.DIR_GAME_NEW)) {
                                    target.dir.deleteRecursively()
                                }
                                ProfileIconCache.dropIcon(target.key)
                            }
                            reloadKey++
                        }
                    }) {
                        Text("Eliminar", color = PgColors.Danger, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { deleteTarget = null }) {
                        Text("Cancelar", color = PgColors.TextSecondary)
                    }
                }
            )
        }
    }

    @Composable
    private fun InstanceCard(
        item: InstanceRow,
        onSelect: () -> Unit,
        onPlay: () -> Unit,
        onContent: () -> Unit,
        onDuplicate: () -> Unit,
        onRepair: () -> Unit,
        onFolder: () -> Unit,
        onExport: () -> Unit,
        onRename: () -> Unit,
        onDelete: () -> Unit
    ) {
        PgGlassCard(
            selected = item.active,
            onClick = onSelect,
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
                            text = item.displayName,
                            color = PgColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (item.active) {
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            PgPill("ACTIVA", PgColors.Accent)
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "${item.versionLabel} · ${item.modsCount} mods · ${item.worldsCount} mundos",
                        color = PgColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PgPrimaryButton(
                    text = "Jugar",
                    icon = Icons.Rounded.PlayArrow,
                    onClick = onPlay
                )
                PgSecondaryButton(
                    text = "Mods",
                    icon = Icons.Rounded.Extension,
                    onClick = onContent
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDuplicate) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicar", tint = PgColors.TextSecondary)
                }
                IconButton(onClick = onRepair) {
                    Icon(Icons.Rounded.Build, contentDescription = "Reparar", tint = PgColors.WarmGold)
                }
                IconButton(onClick = onFolder) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = "Carpeta", tint = PgColors.TextSecondary)
                }
                IconButton(onClick = onExport) {
                    Icon(Icons.Rounded.IosShare, contentDescription = "Exportar / Backup", tint = PgColors.Accent)
                }
                IconButton(onClick = onRename) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Renombrar", tint = PgColors.TextSecondary)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Eliminar", tint = PgColors.Danger)
                }
            }
        }
    }

    private fun loadInstances(): List<InstanceRow> {
        LauncherProfiles.load()
        val profiles = LauncherProfiles.mainProfileJson?.profiles ?: return emptyList()
        val selected = LauncherPreferences.DEFAULT_PREF.getString(
            LauncherPreferences.PREF_KEY_CURRENT_PROFILE, ""
        )
        return profiles.entries
            .filter { it.value != null }
            .map { (key, p) ->
                val dir = Tools.getGameDirPath(p)
                val name = if (!p.name.isNullOrBlank() && !p.name.equals("New", true)) p.name else key
                val mods = File(dir, "mods").listFiles { _, n -> n.endsWith(".jar") || n.endsWith(".jar.disabled") }?.size ?: 0
                val worlds = File(dir, "saves").listFiles { f -> f.isDirectory && File(f, "level.dat").isFile }?.size ?: 0
                InstanceRow(
                    key = key,
                    profile = p,
                    displayName = name,
                    versionLabel = p.lastVersionId ?: "Sin versión",
                    dir = dir,
                    modsCount = mods,
                    worldsCount = worlds,
                    active = key == selected
                )
            }
            .sortedWith(compareByDescending<InstanceRow> { it.active }.thenBy { it.displayName.lowercase() })
    }

    private fun selectProfile(key: String) {
        LauncherPreferences.DEFAULT_PREF.edit()
            .putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, key)
            .apply()
        ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, key)
    }

    private fun duplicateProfile(item: InstanceRow) {
        LauncherProfiles.load()
        val copy = MinecraftProfile(item.profile)
        copy.name = "${item.displayName} (Copia)"
        val newKey = "pg-copy-" + UUID.randomUUID().toString().substring(0, 8)
        LauncherProfiles.mainProfileJson?.profiles?.put(newKey, copy)
        LauncherProfiles.write()
        ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, newKey)
    }
}

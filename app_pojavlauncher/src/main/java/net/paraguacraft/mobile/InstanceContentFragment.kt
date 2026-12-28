package net.paraguacraft.mobile

import android.graphics.Bitmap
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.Tools
import net.paraguacraft.mobile.ui.PgColors
import net.paraguacraft.mobile.ui.PgGlassCard
import net.paraguacraft.mobile.ui.PgPageHeader
import net.paraguacraft.mobile.ui.PgPill
import net.paraguacraft.mobile.ui.PgSecondaryButton
import net.paraguacraft.mobile.ui.composeFragmentView
import java.io.File

/**
 * Gestor dedicado de Mods, Resource Packs, Shaders y Datapacks en Jetpack Compose.
 * Reemplaza el antiguo AlertDialog apilado con pestañas, búsqueda y switches instantáneos.
 */
class InstanceContentFragment : Fragment() {
    companion object {
        @JvmField val TAG = "PG_INSTANCE_CONTENT"
        const val ARG_DIR = "pg_dir"
        const val ARG_TITLE = "pg_title"
    }

    private data class ContentEntry(
        val file: File,
        val title: String,
        val subtitle: String,
        val icon: Bitmap?,
        val enabled: Boolean
    )

    private val tabs = listOf(
        "mods" to "Mods",
        "resourcepacks" to "Recursos",
        "shaderpacks" to "Shaders",
        "datapacks" to "Datapacks"
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val dirPath = arguments?.getString(ARG_DIR) ?: OptimizedInstaller.activeGameDir().absolutePath
        val instTitle = arguments?.getString(ARG_TITLE) ?: "Instancia"
        val gameDir = File(dirPath)

        return composeFragmentView(requireContext()) {
            ContentManagerScreen(gameDir = gameDir, instanceTitle = instTitle)
        }
    }

    @Composable
    private fun ContentManagerScreen(gameDir: File, instanceTitle: String) {
        val scope = rememberCoroutineScope()
        var selectedTab by remember { mutableIntStateOf(0) }
        var search by remember { mutableStateOf("") }
        var loading by remember { mutableStateOf(true) }
        var items by remember { mutableStateOf<List<ContentEntry>>(emptyList()) }
        var reloadKey by remember { mutableIntStateOf(0) }
        var pendingDelete by remember { mutableStateOf<ContentEntry?>(null) }

        val folderKey = tabs[selectedTab].first

        LaunchedEffect(folderKey, reloadKey) {
            loading = true
            items = withContext(Dispatchers.IO) {
                val folder = File(gameDir, folderKey)
                val list = folder.listFiles { _, n -> !n.startsWith(".") } ?: emptyArray()
                list.filter { it.isFile }
                    .sortedBy { it.name.lowercase() }
                    .map { f ->
                        val meta = ModMeta.fromFile(f)
                        val enabled = !f.name.endsWith(".disabled")
                        ContentEntry(
                            file = f,
                            title = meta.title,
                            subtitle = meta.subtitle,
                            icon = meta.icon,
                            enabled = enabled
                        )
                    }
            }
            loading = false
        }

        val filtered = remember(items, search) {
            val q = search.trim().lowercase()
            if (q.isEmpty()) items
            else items.filter {
                it.title.lowercase().contains(q)
                        || it.subtitle.lowercase().contains(q)
                        || it.file.name.lowercase().contains(q)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            PgPageHeader(
                kicker = "GESTOR DE CONTENIDO",
                title = instanceTitle,
                subtitle = "${items.count { it.enabled }} activos · ${items.size} archivos en ${tabs[selectedTab].second}",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PgSecondaryButton(
                            text = "Carpeta",
                            icon = Icons.Rounded.FolderOpen,
                            onClick = {
                                val target = File(gameDir, folderKey).apply { mkdirs() }
                                Tools.openPath(requireContext(), target, false)
                            }
                        )
                        IconButton(onClick = { reloadKey++ }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Recargar", tint = PgColors.Accent)
                        }
                    }
                }
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color.Transparent,
                    contentColor = PgColors.Accent,
                    edgePadding = 0.dp,
                    modifier = Modifier.weight(1f)
                ) {
                    tabs.forEachIndexed { idx, (_, label) ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = {
                                Text(
                                    label,
                                    fontWeight = if (selectedTab == idx) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selectedTab == idx) PgColors.Accent else PgColors.TextSecondary
                                )
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Filtrar…", fontSize = 13.sp, color = PgColors.TextMuted) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = PgColors.TextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PgColors.Accent,
                        unfocusedBorderColor = PgColors.BorderSubtle,
                        focusedTextColor = PgColors.TextPrimary,
                        unfocusedTextColor = PgColors.TextPrimary
                    ),
                    modifier = Modifier.width(220.dp)
                )
            }

            Spacer(Modifier.height(10.dp))

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = PgColors.Accent)
                }
            } else if (filtered.isEmpty()) {
                PgGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (search.isBlank()) "No hay archivos en ${tabs[selectedTab].second}." else "Sin resultados para \"$search\".",
                        color = PgColors.TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(filtered, key = { it.file.absolutePath }) { entry ->
                        PgGlassCard(
                            selected = entry.enabled,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0x22FFFFFF)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (entry.icon != null) {
                                        Image(
                                            bitmap = entry.icon.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            Icons.Rounded.Extension,
                                            contentDescription = null,
                                            tint = if (entry.enabled) PgColors.Accent else PgColors.TextMuted
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = entry.title,
                                            color = if (entry.enabled) PgColors.TextPrimary else PgColors.TextMuted,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (!entry.enabled) {
                                            Spacer(Modifier.width(6.dp))
                                            PgPill("DESACTIVADO", PgColors.Danger)
                                        }
                                    }
                                    Text(
                                        text = "${entry.subtitle} · ${entry.file.name.removeSuffix(".disabled")}",
                                        color = PgColors.TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Switch(
                                    checked = entry.enabled,
                                    onCheckedChange = { wantEnabled ->
                                        scope.launch {
                                            val updatedFile = withContext(Dispatchers.IO) {
                                                toggleFile(entry.file, wantEnabled)
                                            }
                                            if (updatedFile != null) {
                                                items = items.map {
                                                    if (it.file == entry.file) it.copy(file = updatedFile, enabled = wantEnabled)
                                                    else it
                                                }
                                            }
                                        }
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color(0xFF041F10),
                                        checkedTrackColor = PgColors.Accent
                                    )
                                )
                                IconButton(onClick = { pendingDelete = entry }) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "Eliminar",
                                        tint = PgColors.Danger
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        pendingDelete?.let { target ->
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                containerColor = PgColors.SurfaceElevated,
                title = { Text("Eliminar ${target.title}", color = PgColors.TextPrimary) },
                text = {
                    Text(
                        "Se borrará el archivo ${target.file.name}. Esta acción no se puede deshacer.",
                        color = PgColors.TextSecondary
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingDelete = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { target.file.delete() }
                            if (ok) {
                                items = items.filterNot { it.file == target.file }
                                Toast.makeText(requireContext(), "Eliminado.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) {
                        Text("Eliminar", color = PgColors.Danger, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDelete = null }) {
                        Text("Cancelar", color = PgColors.TextSecondary)
                    }
                }
            )
        }
    }

    private fun toggleFile(f: File, enable: Boolean): File? {
        val name = f.name
        val destName = if (enable) {
            if (name.endsWith(".disabled")) name.removeSuffix(".disabled") else return f
        } else {
            if (!name.endsWith(".disabled")) "$name.disabled" else return f
        }
        val dest = File(f.parentFile, destName)
        if (dest.exists()) dest.delete()
        return if (f.renameTo(dest)) dest else null
    }
}

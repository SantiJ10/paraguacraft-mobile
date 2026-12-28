package net.paraguacraft.mobile

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.CustomControlsActivity
import net.kdt.pojavlaunch.R
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.fragments.GamepadMapperFragment
import net.paraguacraft.mobile.ui.PgActionTile
import net.paraguacraft.mobile.ui.PgColors
import net.paraguacraft.mobile.ui.PgGlassCard
import net.paraguacraft.mobile.ui.PgPageHeader
import net.paraguacraft.mobile.ui.PgPill
import net.paraguacraft.mobile.ui.PgSecondaryButton
import net.paraguacraft.mobile.ui.composeFragmentView
import kotlin.math.roundToInt

/**
 * Hub de controles táctiles adaptativos (Jetpack Compose Material 3):
 * Automático por versión, PvP 1.8.9, Survival 1.20+/26.3, escala sincronizada,
 * auto-ocultamiento con teclado/mouse/mando y acceso al editor + mapper.
 */
class ControlHubFragment : Fragment() {
    companion object {
        @JvmField
        val TAG = "PG_CONTROL_HUB"
    }

    private var refreshTick by mutableIntStateOf(0)

    private val importControlsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null || !isAdded) return@registerForActivityResult
        val ctx = requireContext()
        net.kdt.pojavlaunch.PojavApplication.sExecutorService.execute {
            val res = runCatching { InstancePortability.importControlsBackup(ctx, uri) }
            Tools.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                res.onSuccess { count ->
                    refreshTick++
                    Toast.makeText(
                        ctx,
                        "Se importaron $count diseño(s) de controles correctamente.",
                        Toast.LENGTH_LONG
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(ctx, err.message ?: "No se pudo importar.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = composeFragmentView(requireContext()) {
        ControlHubScreen(refreshTick = refreshTick)
    }

    override fun onResume() {
        super.onResume()
        refreshTick++
    }

    @Composable
    private fun ControlHubScreen(refreshTick: Int) {
        val ctx = requireContext()
        val scope = rememberCoroutineScope()
        var currentScheme by remember(refreshTick) { mutableStateOf(ControlScheme.current()) }
        var scale by remember(refreshTick) {
            mutableIntStateOf(
                ControlScheme.buttonScale(
                    ctx,
                    ControlScheme.resolveForVersion(currentScheme, SkinHelper.instanceMcHint())
                )
            )
        }
        var customScale by remember(refreshTick) { mutableStateOf(ControlScheme.hasCustomScale()) }
        var autoHideTouch by remember(refreshTick) { mutableStateOf(PhysicalInput.isAutoHideEnabled()) }
        var hasExternalHid by remember(refreshTick) {
            PhysicalInput.invalidate()
            mutableStateOf(PhysicalInput.hasExternalControls())
        }
        var showResetDialog by remember { mutableStateOf(false) }

        fun pickScheme(scheme: String) {
            ControlScheme.apply(ctx, scheme)
            currentScheme = ControlScheme.current()
            scale = ControlScheme.buttonScale(
                ctx,
                ControlScheme.resolveForVersion(currentScheme, SkinHelper.instanceMcHint())
            )
            customScale = ControlScheme.hasCustomScale()
            Toast.makeText(ctx, "Activo: ${ControlScheme.label(scheme)}", Toast.LENGTH_SHORT).show()
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PgPageHeader(
                kicker = "Controles táctiles",
                title = "Elegí cómo se siente el toque",
                subtitle = "Adaptamos los botones según juegues PvP 1.8.9 o Survival moderno (1.20+ / 26.3), y podés ajustar el tamaño al instante.",
                trailing = {
                    PgPill(
                        text = ControlScheme.label(currentScheme),
                        color = PgColors.Accent
                    )
                }
            )

            // Featured Auto card
            PgGlassCard(
                modifier = Modifier.fillMaxWidth(),
                selected = currentScheme == ControlScheme.AUTO,
                onClick = { pickScheme(ControlScheme.AUTO) }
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
                                text = "Automático por versión",
                                style = MaterialTheme.typography.titleMedium,
                                color = PgColors.TextPrimary
                            )
                            PgPill(
                                text = if (currentScheme == ControlScheme.AUTO) "Activo · Recomendado" else "Recomendado",
                                color = PgColors.Accent
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Usa el perfil PvP en 1.7 / 1.8.9 y cambia solo a Survival (con 2ª mano y Chat) en 1.12–26.3.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PgColors.TextSecondary
                        )
                    }
                }
            }

            // Row 1: PvP & Survival
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SchemePreviewCard(
                    title = "PvP / 1.8.9",
                    desc = "Atacar y Usar grandes, F5 en el pulgar, Soltar rápido y Correr fijo.",
                    previewRes = R.drawable.pg_ctrl_modern,
                    selected = currentScheme == ControlScheme.PVP,
                    onClick = { pickScheme(ControlScheme.PVP) },
                    modifier = Modifier.weight(1f)
                )
                SchemePreviewCard(
                    title = "Survival 1.20+ / 26.3",
                    desc = "Segunda mano (F), Chat directo, Shift cómodo y vista limpia.",
                    previewRes = R.drawable.pg_ctrl_modern,
                    selected = currentScheme == ControlScheme.SURVIVAL,
                    onClick = { pickScheme(ControlScheme.SURVIVAL) },
                    modifier = Modifier.weight(1f)
                )
            }

            // Row 2: Modern & Classic
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SchemePreviewCard(
                    title = "Modernos",
                    desc = "Zonas táctiles amplias y símbolos limpios.",
                    previewRes = R.drawable.pg_ctrl_modern,
                    selected = currentScheme == ControlScheme.MODERN,
                    onClick = { pickScheme(ControlScheme.MODERN) },
                    modifier = Modifier.weight(1f)
                )
                SchemePreviewCard(
                    title = "Clásicos",
                    desc = "Botones compactos y etiquetas tradicionales.",
                    previewRes = R.drawable.pg_ctrl_classic,
                    selected = currentScheme == ControlScheme.CLASSIC,
                    onClick = { pickScheme(ControlScheme.CLASSIC) },
                    modifier = Modifier.weight(1f)
                )
            }

            // Scale slider card (synced with both ControlScheme and buttonscale)
            PgGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tamaño de botones táctiles",
                            style = MaterialTheme.typography.titleMedium,
                            color = PgColors.TextPrimary
                        )
                        Text(
                            text = "Escala actual: $scale% · " +
                                    if (customScale) "Ajuste manual (sincronizado)" else "Adaptado a tu pantalla",
                            style = MaterialTheme.typography.bodySmall,
                            color = PgColors.TextSecondary
                        )
                    }
                    PgSecondaryButton(
                        text = "Automático",
                        icon = Icons.Rounded.AutoAwesome,
                        enabled = customScale,
                        onClick = {
                            scale = ControlScheme.resetScale(ctx)
                            customScale = false
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Slider(
                    value = scale.toFloat(),
                    onValueChange = { v ->
                        val snapped = (v / 5f).roundToInt() * 5
                        scale = ControlScheme.setScale(ctx, snapped)
                        customScale = true
                    },
                    valueRange = 55f..165f,
                    steps = 21,
                    colors = SliderDefaults.colors(
                        thumbColor = PgColors.Accent,
                        activeTrackColor = PgColors.Accent,
                        inactiveTrackColor = PgColors.BorderSubtle
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("55% (Compacto)", style = MaterialTheme.typography.bodySmall, color = PgColors.TextMuted)
                    Text("110%", style = MaterialTheme.typography.bodySmall, color = PgColors.TextMuted)
                    Text("165% (Grande)", style = MaterialTheme.typography.bodySmall, color = PgColors.TextMuted)
                }
            }

            // Physical HID auto-hide card
            PgGlassCard(modifier = Modifier.fillMaxWidth()) {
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
                                text = "Ocultar táctil al conectar teclado/mouse/mando",
                                style = MaterialTheme.typography.titleSmall,
                                color = PgColors.TextPrimary
                            )
                            PgPill(
                                text = if (hasExternalHid) "Periférico conectado" else "Solo táctil",
                                color = if (hasExternalHid) PgColors.Accent else PgColors.TextMuted
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "El tirador lateral del menú siempre queda accesible aunque los botones estén ocultos.",
                            style = MaterialTheme.typography.bodySmall,
                            color = PgColors.TextSecondary
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = autoHideTouch,
                        onCheckedChange = { enabled ->
                            autoHideTouch = enabled
                            PhysicalInput.setAutoHideEnabled(enabled)
                            hasExternalHid = PhysicalInput.hasExternalControls()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PgColors.TextPrimary,
                            checkedTrackColor = PgColors.Accent
                        )
                    )
                }
            }

            // Quick action tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PgActionTile(
                    icon = Icons.Rounded.Tune,
                    title = "Editor de botones",
                    subtitle = "Mové, agrandá o agregá teclas especiales a tu gusto.",
                    onClick = {
                        ControlScheme.ensureLayoutFiles(ctx)
                        startActivity(Intent(ctx, CustomControlsActivity::class.java))
                    },
                    modifier = Modifier.weight(1f)
                )
                PgActionTile(
                    icon = Icons.Rounded.Gamepad,
                    title = "Mapear mando BT / USB",
                    subtitle = "Asigná botones de un joystick PS, Xbox o genérico.",
                    accent = PgColors.Secondary,
                    onClick = {
                        Tools.swapFragment(
                            requireActivity(),
                            GamepadMapperFragment::class.java,
                            GamepadMapperFragment.TAG,
                            null
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            // Backup / Restore controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PgActionTile(
                    icon = Icons.Rounded.IosShare,
                    title = "Exportar backup de controles",
                    subtitle = "Guardá o compartí todos tus layouts táctiles en un .zip.",
                    accent = PgColors.Accent,
                    onClick = {
                        scope.launch {
                            val res = runCatching {
                                withContext(Dispatchers.IO) { InstancePortability.exportControlsBackup(ctx) }
                            }
                            res.onSuccess { file ->
                                Toast.makeText(ctx, "Backup listo: ${file.name}", Toast.LENGTH_SHORT).show()
                                Tools.openPath(ctx, file, true)
                            }.onFailure { err ->
                                Toast.makeText(ctx, err.message ?: "Error al exportar", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                PgActionTile(
                    icon = Icons.Rounded.Download,
                    title = "Importar controles",
                    subtitle = "Cargá un .zip de backup o un layout .json personalizado.",
                    accent = PgColors.Secondary,
                    onClick = {
                        importControlsLauncher.launch(arrayOf("application/zip", "application/json", "*/*"))
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            PgActionTile(
                icon = Icons.Rounded.RestartAlt,
                title = "Restaurar botones de fábrica",
                subtitle = "Vuelve el esquema activo y la escala al diseño limpio original de Paraguacraft.",
                accent = PgColors.WarmGold,
                onClick = { showResetDialog = true }
            )
        }

        if (showResetDialog) {
            AlertDialog(
                onDismissRequest = { showResetDialog = false },
                containerColor = PgColors.SurfaceElevated,
                titleContentColor = PgColors.TextPrimary,
                textContentColor = PgColors.TextSecondary,
                title = { Text("Restaurar controles") },
                text = { Text("¿Querés volver el esquema activo a su posición, botones y escala originales?") },
                confirmButton = {
                    TextButton(onClick = {
                        ControlScheme.resetActiveLayout(ctx)
                        scale = ControlScheme.resetScale(ctx)
                        customScale = false
                        currentScheme = ControlScheme.current()
                        showResetDialog = false
                        Toast.makeText(ctx, "Controles restaurados.", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Restaurar", color = PgColors.Accent, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showResetDialog = false }) {
                        Text("Cancelar", color = PgColors.TextSecondary)
                    }
                }
            )
        }
    }

    @Composable
    private fun SchemePreviewCard(
        title: String,
        desc: String,
        previewRes: Int,
        selected: Boolean,
        onClick: () -> Unit,
        modifier: Modifier = Modifier
    ) {
        PgGlassCard(
            modifier = modifier,
            selected = selected,
            onClick = onClick,
            contentPadding = PaddingValues(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = PgColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (selected) {
                    PgPill(text = "Activo", color = PgColors.Accent)
                }
            }
            Spacer(Modifier.height(8.dp))
            Image(
                painter = painterResource(id = previewRes),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = PgColors.TextSecondary
            )
        }
    }
}

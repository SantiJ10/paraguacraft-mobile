package net.paraguacraft.mobile

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.extra.ExtraConstants
import net.kdt.pojavlaunch.extra.ExtraCore
import net.paraguacraft.mobile.ui.PgColors
import net.paraguacraft.mobile.ui.PgGlassCard
import net.paraguacraft.mobile.ui.PgPageHeader
import net.paraguacraft.mobile.ui.PgPill
import net.paraguacraft.mobile.ui.PgPrimaryButton
import net.paraguacraft.mobile.ui.PgSecondaryButton
import net.paraguacraft.mobile.ui.composeFragmentView

/**
 * Login con servidores Yggdrasil / Authlib-Injector (Ely.by, LittleSkin, Blessing Skin, Drasl, etc.)
 * migrado a Jetpack Compose Material 3.
 */
class AuthlibLoginFragment : Fragment() {
    companion object {
        @JvmField
        val TAG = "PG_AUTHLIB_LOGIN"
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = composeFragmentView(requireContext()) {
        AuthlibLoginScreen()
    }

    @Composable
    private fun AuthlibLoginScreen() {
        val ctx = requireContext()
        val scope = rememberCoroutineScope()

        var serverUrl by remember { mutableStateOf(YggdrasilAuth.ELY_BY_URL) }
        var username by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var showPassword by remember { mutableStateOf(false) }
        var isLoading by remember { mutableStateOf(false) }
        var statusText by remember { mutableStateOf<String?>(null) }
        var isError by remember { mutableStateOf(false) }
        var pendingProfiles by remember { mutableStateOf<YggdrasilAuth.AuthResult?>(null) }

        val textFieldColors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = PgColors.TextPrimary,
            unfocusedTextColor = PgColors.TextPrimary,
            focusedBorderColor = PgColors.Accent,
            unfocusedBorderColor = PgColors.BorderSubtle,
            focusedLabelColor = PgColors.Accent,
            unfocusedLabelColor = PgColors.TextSecondary,
            cursorColor = PgColors.Accent
        )

        fun saveChosen(res: YggdrasilAuth.AuthResult, chosen: YggdrasilAuth.ProfileChoice) {
            isLoading = true
            isError = false
            statusText = "Guardando cuenta ${chosen.name}…"
            scope.launch {
                val saved = runCatching {
                    withContext(Dispatchers.IO) { YggdrasilAuth.saveAccount(res, chosen) }
                }
                isLoading = false
                saved.onSuccess { acc ->
                    if (!isAdded) return@onSuccess
                    ExtraCore.setValue(ExtraConstants.MOJANG_LOGIN_TODO, arrayOf(acc.username, "__PG_RELOAD__"))
                    Toast.makeText(ctx, "Cuenta ${acc.username} conectada.", Toast.LENGTH_LONG).show()
                    Tools.backToMainMenu(requireActivity())
                }.onFailure { err ->
                    isError = true
                    statusText = "No se pudo guardar la cuenta: ${err.message}"
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PgPageHeader(
                kicker = "Yggdrasil · Authlib-Injector",
                title = "Ely.by · LittleSkin · Servidor propio",
                subtitle = "Al jugar, Paraguacraft descarga e inyecta authlib-injector automáticamente.",
                trailing = { PgPill(text = "Skins compartidas", color = PgColors.Secondary) }
            )

            PgGlassCard(modifier = Modifier.fillMaxWidth()) {
                // Server preset chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val chipColors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = PgColors.AccentContainer,
                        selectedLabelColor = PgColors.Accent,
                        labelColor = PgColors.TextSecondary
                    )
                    FilterChip(
                        selected = serverUrl == YggdrasilAuth.ELY_BY_URL,
                        onClick = { serverUrl = YggdrasilAuth.ELY_BY_URL },
                        label = { Text("Ely.by") },
                        colors = chipColors
                    )
                    FilterChip(
                        selected = serverUrl == YggdrasilAuth.LITTLESKIN_URL,
                        onClick = { serverUrl = YggdrasilAuth.LITTLESKIN_URL },
                        label = { Text("LittleSkin") },
                        colors = chipColors
                    )
                    FilterChip(
                        selected = serverUrl != YggdrasilAuth.ELY_BY_URL && serverUrl != YggdrasilAuth.LITTLESKIN_URL,
                        onClick = { serverUrl = "https://" },
                        label = { Text("Personalizado") },
                        colors = chipColors
                    )
                }

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("URL del servidor Yggdrasil / ALI") },
                    singleLine = true,
                    enabled = !isLoading,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    colors = textFieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Email o usuario") },
                        singleLine = true,
                        enabled = !isLoading,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        colors = textFieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Contraseña") },
                        singleLine = true,
                        enabled = !isLoading,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showPassword) "Ocultar contraseña" else "Ver contraseña",
                                    tint = PgColors.TextSecondary
                                )
                            }
                        },
                        colors = textFieldColors,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (isLoading) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = PgColors.Accent,
                        trackColor = PgColors.BorderSubtle
                    )
                }

                if (!statusText.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = statusText!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isError) PgColors.Danger else PgColors.WarmGold
                    )
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PgPrimaryButton(
                        text = "Iniciar sesión",
                        icon = Icons.Rounded.Login,
                        enabled = !isLoading,
                        onClick = {
                            val srv = serverUrl.trim()
                            val usr = username.trim()
                            if (srv.isEmpty() || usr.isEmpty() || password.isEmpty()) {
                                isError = true
                                statusText = "Completá servidor, usuario y contraseña."
                                return@PgPrimaryButton
                            }
                            isLoading = true
                            isError = false
                            statusText = "Conectando con el servidor Yggdrasil…"
                            scope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) {
                                        YggdrasilAuth.authenticate(srv, usr, password)
                                    }
                                }
                                result.onSuccess { res ->
                                    if (!isAdded) return@onSuccess
                                    if (res.selectedProfile != null && res.availableProfiles.size <= 1) {
                                        saveChosen(res, res.selectedProfile)
                                    } else {
                                        isLoading = false
                                        statusText = null
                                        pendingProfiles = res
                                    }
                                }.onFailure { err ->
                                    isLoading = false
                                    isError = true
                                    statusText = "Error: ${err.message}"
                                }
                            }
                        }
                    )
                    PgSecondaryButton(
                        text = "Volver",
                        enabled = !isLoading,
                        onClick = { requireActivity().supportFragmentManager.popBackStack() }
                    )
                }
            }
        }

        pendingProfiles?.let { res ->
            AlertDialog(
                onDismissRequest = { pendingProfiles = null },
                containerColor = PgColors.SurfaceElevated,
                titleContentColor = PgColors.TextPrimary,
                textContentColor = PgColors.TextSecondary,
                title = { Text("Elegí tu personaje") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        res.availableProfiles.forEach { profile ->
                            PgSecondaryButton(
                                text = profile.name,
                                tint = PgColors.Accent,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    pendingProfiles = null
                                    saveChosen(res, profile)
                                }
                            )
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { pendingProfiles = null }) {
                        Text("Cancelar", color = PgColors.TextSecondary, fontWeight = FontWeight.Medium)
                    }
                }
            )
        }
    }
}

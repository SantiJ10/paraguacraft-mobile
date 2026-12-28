package net.paraguacraft.mobile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.authenticator.microsoft.MicrosoftBackgroundLogin
import net.kdt.pojavlaunch.extra.ExtraConstants
import net.kdt.pojavlaunch.extra.ExtraCore
import net.kdt.pojavlaunch.utils.DownloadUtils
import net.paraguacraft.mobile.ui.PgColors
import net.paraguacraft.mobile.ui.PgGlassCard
import net.paraguacraft.mobile.ui.PgPageHeader
import net.paraguacraft.mobile.ui.PgPill
import net.paraguacraft.mobile.ui.PgPrimaryButton
import net.paraguacraft.mobile.ui.PgSecondaryButton
import net.paraguacraft.mobile.ui.composeFragmentView
import java.io.File
import java.net.URLEncoder

/**
 * Inicio de sesión oficial Microsoft vía Device Code + QR / navegador externo (Jetpack Compose Material 3).
 * Ideal para celulares/tablets donde WebView bloquea passkeys o 2FA.
 */
class MicrosoftDeviceLoginFragment : Fragment() {
    companion object {
        @JvmField
        val TAG = "PG_MS_DEVICE_LOGIN"
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = composeFragmentView(requireContext()) {
        MicrosoftDeviceLoginScreen()
    }

    @Composable
    private fun MicrosoftDeviceLoginScreen() {
        val ctx = requireContext()
        val appCtx = ctx.applicationContext

        var attempt by remember { mutableIntStateOf(0) }
        var userCode by remember { mutableStateOf<String?>(null) }
        var verifyUri by remember { mutableStateOf(MicrosoftBackgroundLogin.VERIFY_URI) }
        var statusText by remember { mutableStateOf("Conectando con Microsoft…") }
        var isPolling by remember { mutableStateOf(true) }
        var isError by remember { mutableStateOf(false) }
        var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

        DisposableEffect(Unit) {
            onDispose {
                qrBitmap?.let { if (!it.isRecycled) it.recycle() }
                qrBitmap = null
            }
        }

        LaunchedEffect(attempt) {
            userCode = null
            verifyUri = MicrosoftBackgroundLogin.VERIFY_URI
            statusText = "Generando código seguro con Microsoft…"
            isPolling = true
            isError = false

            try {
                val info = withContext(Dispatchers.IO) {
                    MicrosoftBackgroundLogin.requestDeviceCode()
                }
                if (!isActive) return@LaunchedEffect

                val uri = if (!info.verificationUri.isNullOrEmpty()) {
                    info.verificationUri
                } else {
                    MicrosoftBackgroundLogin.VERIFY_URI
                }
                userCode = info.userCode
                verifyUri = uri
                statusText = "Abrí $uri e ingresá este código.\nEsperando confirmación…"

                // Fetch QR asynchronously without blocking polling
                launch(Dispatchers.IO) {
                    runCatching {
                        val qrUrl = "https://api.qrserver.com/v1/create-qr-code/?size=256x256&data=" +
                                URLEncoder.encode(uri, "UTF-8")
                        val out = File(Tools.DIR_CACHE, "pg_ms_qr.png")
                        DownloadUtils.downloadFile(qrUrl, out)
                        BitmapFactory.decodeFile(out.absolutePath)
                    }.getOrNull()?.let { bmp ->
                        withContext(Dispatchers.Main) {
                            if (isActive) {
                                qrBitmap?.let { if (!it.isRecycled) it.recycle() }
                                qrBitmap = bmp
                            } else {
                                bmp.recycle()
                            }
                        }
                    }
                }

                val deadline = System.currentTimeMillis() + info.expiresInSec * 1000L
                var intervalMs = maxOf(3000L, info.intervalSec * 1000L)

                while (isActive && System.currentTimeMillis() < deadline) {
                    delay(intervalMs)
                    val poll = withContext(Dispatchers.IO) {
                        MicrosoftBackgroundLogin.pollDeviceCode(info.deviceCode)
                    }
                    if (!isActive) return@LaunchedEffect
                    if (poll.pending) {
                        if (poll.slowDown) intervalMs = minOf(15_000L, intervalMs + 2000L)
                        continue
                    }
                    if (!poll.accessToken.isNullOrEmpty()) {
                        statusText = "Verificando Xbox Live y perfil de Minecraft…"
                        val acc = withContext(Dispatchers.IO) {
                            val login = MicrosoftBackgroundLogin.fromAccessToken(
                                poll.accessToken,
                                poll.refreshToken,
                                MicrosoftBackgroundLogin.DEVICE_CLIENT_ID
                            )
                            login.performLoginBlocking(null)
                        }
                        if (!isActive || !isAdded) return@LaunchedEffect
                        isPolling = false
                        ExtraCore.setValue(
                            ExtraConstants.MOJANG_LOGIN_TODO,
                            arrayOf(acc.username, "__PG_RELOAD__")
                        )
                        Toast.makeText(appCtx, "Sesión iniciada como ${acc.username}", Toast.LENGTH_LONG).show()
                        Tools.backToMainMenu(requireActivity())
                        return@LaunchedEffect
                    }
                    isPolling = false
                    isError = true
                    statusText = poll.errorMessage ?: "Error al iniciar sesión."
                    return@LaunchedEffect
                }

                if (isActive) {
                    isPolling = false
                    isError = true
                    statusText = "El código venció. Tocá Reintentar para generar uno nuevo."
                }
            } catch (e: Exception) {
                if (isActive) {
                    isPolling = false
                    isError = true
                    statusText = "Error: ${e.message}"
                }
            }
        }

        fun copyCode(openBrowser: Boolean) {
            val code = userCode ?: return
            try {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Microsoft Code", code))
                if (openBrowser) {
                    Toast.makeText(ctx, "Código $code copiado. Pegalo en el navegador.", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(verifyUri)))
                } else {
                    Toast.makeText(ctx, "Código $code copiado.", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(ctx, "Abrí $verifyUri e ingresá $code", Toast.LENGTH_LONG).show()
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
                kicker = "Microsoft OAuth v2 · Device Flow",
                title = "Iniciar sesión con código y QR",
                subtitle = "Compatible con 2FA, passkeys y navegador externo sin depender de WebView.",
                trailing = { PgPill(text = "Seguro", color = PgColors.Accent) }
            )

            PgGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left column: code + status + buttons
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "TU CÓDIGO DE VERIFICACIÓN",
                            style = MaterialTheme.typography.labelMedium,
                            color = PgColors.TextMuted
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(PgColors.SurfaceElevated)
                                .clickable(enabled = userCode != null) { copyCode(openBrowser = false) }
                                .padding(horizontal = 18.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = userCode ?: "--------",
                                color = PgColors.Accent,
                                fontSize = 28.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 3.sp
                            )
                        }

                        if (isPolling) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = PgColors.Accent,
                                trackColor = PgColors.BorderSubtle
                            )
                        }

                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isError) PgColors.Danger else PgColors.TextSecondary
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PgPrimaryButton(
                                text = "Copiar y abrir enlace",
                                icon = Icons.Rounded.OpenInBrowser,
                                enabled = userCode != null && isPolling,
                                onClick = { copyCode(openBrowser = true) }
                            )
                            if (userCode != null) {
                                PgSecondaryButton(
                                    text = "Copiar",
                                    icon = Icons.Rounded.ContentCopy,
                                    onClick = { copyCode(openBrowser = false) }
                                )
                            }
                            if (isError) {
                                PgSecondaryButton(
                                    text = "Reintentar",
                                    icon = Icons.Rounded.Refresh,
                                    tint = PgColors.WarmGold,
                                    onClick = { attempt++ }
                                )
                            }
                            PgSecondaryButton(
                                text = "Volver",
                                onClick = { requireActivity().supportFragmentManager.popBackStack() }
                            )
                        }
                    }

                    // Right column: QR preview
                    qrBitmap?.let { bmp ->
                        if (!bmp.isRecycled) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White)
                                        .padding(8.dp)
                                ) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Código QR para $verifyUri",
                                        modifier = Modifier.size(144.dp)
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Escaneá desde otro celular",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgColors.TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

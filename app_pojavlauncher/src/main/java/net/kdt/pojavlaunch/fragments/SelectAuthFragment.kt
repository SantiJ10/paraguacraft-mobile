package net.kdt.pojavlaunch.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import net.kdt.pojavlaunch.Tools
import net.paraguacraft.mobile.AuthlibLoginFragment
import net.paraguacraft.mobile.MicrosoftDeviceLoginFragment
import net.paraguacraft.mobile.ui.PgActionTile
import net.paraguacraft.mobile.ui.PgColors
import net.paraguacraft.mobile.ui.PgPageHeader
import net.paraguacraft.mobile.ui.PgPill
import net.paraguacraft.mobile.ui.composeFragmentView

/**
 * Selector de cuentas moderno (Jetpack Compose Material 3):
 * Microsoft Premium (WebView / OAuth v2), Microsoft Código + QR (navegador externo / 2FA),
 * Cuenta Local (No-Premium) y servidores Yggdrasil / Authlib-Injector (Ely.by, LittleSkin, etc.).
 */
class SelectAuthFragment : Fragment() {
    companion object {
        @JvmField
        val TAG = "AUTH_SELECT_FRAGMENT"
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = composeFragmentView(requireContext()) {
        SelectAuthScreen()
    }

    @Composable
    private fun SelectAuthScreen() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PgPageHeader(
                kicker = "Cuentas · Premium y No-Premium",
                title = "Elegí cómo iniciar sesión",
                subtitle = "Podés usar varias cuentas y cambiar entre Premium, Ely.by / LittleSkin o Local cuando quieras.",
                trailing = {
                    PgPill(text = "OAuth v2 + Yggdrasil", color = PgColors.Accent)
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PgActionTile(
                    icon = Icons.Rounded.AccountCircle,
                    title = "Microsoft Premium",
                    subtitle = "Inicio directo con tu cuenta oficial de Minecraft Java (skins y servidores Premium).",
                    badge = "Oficial",
                    accent = PgColors.Accent,
                    onClick = {
                        Tools.swapFragment(
                            requireActivity(),
                            MicrosoftLoginFragment::class.java,
                            MicrosoftLoginFragment.TAG,
                            null
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
                PgActionTile(
                    icon = Icons.Rounded.QrCode2,
                    title = "Microsoft · Código y QR",
                    subtitle = "Abrí microsoft.com/link en tu navegador o escaneá el QR. Ideal para 2FA, passkeys o TV.",
                    badge = "2FA / QR",
                    accent = PgColors.WarmGold,
                    onClick = {
                        Tools.swapFragment(
                            requireActivity(),
                            MicrosoftDeviceLoginFragment::class.java,
                            MicrosoftDeviceLoginFragment.TAG,
                            null
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PgActionTile(
                    icon = Icons.Rounded.PersonOff,
                    title = "Cuenta Local (No-Premium)",
                    subtitle = "Jugá offline o en servidores No-Premium con skin local vía CustomSkinLoader.",
                    badge = "Offline",
                    accent = PgColors.TextSecondary,
                    onClick = {
                        Tools.swapFragment(
                            requireActivity(),
                            LocalLoginFragment::class.java,
                            LocalLoginFragment.TAG,
                            null
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
                PgActionTile(
                    icon = Icons.Rounded.Hub,
                    title = "Ely.by / LittleSkin / Authlib",
                    subtitle = "Cuentas y skins compartidas con inyección automática de authlib-injector al jugar.",
                    badge = "Yggdrasil",
                    accent = PgColors.Secondary,
                    onClick = {
                        Tools.swapFragment(
                            requireActivity(),
                            AuthlibLoginFragment::class.java,
                            AuthlibLoginFragment.TAG,
                            null
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

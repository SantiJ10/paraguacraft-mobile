package net.paraguacraft.mobile.ui

import android.content.Context
import android.view.View
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object PgColors {
    val Accent = Color(0xFF2ECC71)
    val AccentDim = Color(0xFF1F9D55)
    val AccentContainer = Color(0x2E2ECC71)
    val Secondary = Color(0xFF9B59B6)
    val SecondaryContainer = Color(0x2E9B59B6)
    val WarmGold = Color(0xFFE6B86A)
    val Danger = Color(0xFFE74C3C)
    val DangerContainer = Color(0x2EE74C3C)

    val SurfaceGlass = Color(0xCC0A1812)
    val SurfaceGlassSelected = Color(0xE0112A1F)
    val SurfaceCard = Color(0xD90E1D17)
    val SurfaceElevated = Color(0xEB13261E)
    val BorderSubtle = Color(0x26FFFFFF)
    val BorderAccent = Color(0x992ECC71)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB8C9BE)
    val TextMuted = Color(0xFF83968B)
}

private val ParaguacraftDarkScheme = darkColorScheme(
    primary = PgColors.Accent,
    onPrimary = Color(0xFF041F10),
    primaryContainer = PgColors.AccentContainer,
    onPrimaryContainer = PgColors.Accent,
    secondary = PgColors.Secondary,
    onSecondary = Color.White,
    secondaryContainer = PgColors.SecondaryContainer,
    onSecondaryContainer = Color(0xFFE8C8F5),
    tertiary = PgColors.WarmGold,
    background = Color.Transparent,
    onBackground = PgColors.TextPrimary,
    surface = PgColors.SurfaceCard,
    onSurface = PgColors.TextPrimary,
    surfaceVariant = PgColors.SurfaceElevated,
    onSurfaceVariant = PgColors.TextSecondary,
    outline = PgColors.BorderSubtle,
    error = PgColors.Danger,
    onError = Color.White
)

private val ParaguacraftTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        color = PgColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = PgColors.TextPrimary
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        color = PgColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = PgColors.TextSecondary
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = PgColors.TextMuted
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        letterSpacing = 0.4.sp
    )
)

@Composable
fun ParaguacraftTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ParaguacraftDarkScheme,
        typography = ParaguacraftTypography,
        content = content
    )
}

fun composeFragmentView(context: Context, content: @Composable () -> Unit): View {
    return ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            ParaguacraftTheme {
                content()
            }
        }
    }
}

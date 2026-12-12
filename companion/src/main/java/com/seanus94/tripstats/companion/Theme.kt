package com.seanus94.tripstats.companion

import android.app.Activity
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// Palette taken from the car app's dark "Ocean" theme (app/.../ui/theme/Color.kt).
object Byd {
    val ElectricBlue = Color(0xFF00CCFF)
    val EcoTeal = Color(0xFF00FAD9)
    val EcoTealDeep = Color(0xFF00332E)
    val Azure = Color(0xFF2196F3)
    val AzureDeep = Color(0xFF0D2340)
    val StatusBar = Color(0xFF060B12)
    val Background = Color(0xFF08101A)
    val Surface = Color(0xFF182540)
    val SurfaceVariant = Color(0xFF1D2E4C)
    val TextSecondary = Color(0xFFA0AEC0)
    val Outline = Color(0xFF3B4A5E)
    val OutlineVariant = Color(0xFF2A3648)
    val ErrorRed = Color(0xFFE53935)
    val ErrorRedLight = Color(0xFFFF6B6B)

    // Tile accents, as on the car's dashboard
    val Battery = Color(0xFF42A5F5)
    val Range = Color(0xFFD4E157)
    val Charging = Color(0xFFFFC107)
    val Green = Color(0xFF66BB6A)
    val Orange = Color(0xFFFF9800)
    val Violet = Color(0xFFA78BFA)
    val Rose = Color(0xFFF48FB1)
}

private val Scheme = darkColorScheme(
    primary = Byd.Azure,
    onPrimary = Color.White,
    primaryContainer = Byd.AzureDeep,
    onPrimaryContainer = Byd.ElectricBlue,
    secondary = Byd.EcoTeal,
    onSecondary = Color(0xFF001A16),
    secondaryContainer = Byd.EcoTealDeep,
    onSecondaryContainer = Byd.EcoTeal,
    background = Byd.Background,
    onBackground = Color.White,
    surface = Byd.Surface,
    onSurface = Color.White,
    surfaceVariant = Byd.SurfaceVariant,
    onSurfaceVariant = Byd.TextSecondary,
    outline = Byd.Outline,
    outlineVariant = Byd.OutlineVariant,
    error = Byd.ErrorRedLight,
    onError = Color.White,
)

@Composable
fun CompanionTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Byd.StatusBar.toArgb()
            window.navigationBarColor = Byd.StatusBar.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
        }
    }
    MaterialTheme(colorScheme = Scheme, content = content)
}

private val TileShape = RoundedCornerShape(14.dp)

/** The car dashboard's card: deep-blue fill, thin outline, coloured icon + title. */
@Composable
fun Tile(
    title: String,
    accent: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.border(1.dp, Byd.OutlineVariant, TileShape),
        shape = TileShape,
        colors = CardDefaults.cardColors(containerColor = Byd.AzureDeep, contentColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    title, color = accent, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

/** A figure in white, semibold, with its unit smaller and grey — the car app's ReadingText. */
@Composable
fun Reading(
    value: String,
    unit: String = "",
    size: TextUnit = 24.sp,
    color: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold, fontSize = size)) { append(value) }
            if (unit.isNotEmpty()) {
                withStyle(SpanStyle(color = Byd.TextSecondary, fontSize = size * 0.55f)) { append(" $unit") }
            }
        },
        modifier = modifier,
        maxLines = 1,
    )
}

/** Small grey caption under a reading. */
@Composable
fun Caption(text: String, color: Color = Byd.TextSecondary) =
    Text(text, color = color, style = MaterialTheme.typography.bodySmall)

/** Switch coloured like the car's: azure when on, silver when off. */
@Composable
fun BydSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) =
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedTrackColor = Byd.Azure,
            checkedThumbColor = Color.White,
            uncheckedTrackColor = Color(0xFFBDBDBD),
            uncheckedThumbColor = Color(0xFFF5F5F5),
            uncheckedBorderColor = Color.Transparent,
        )
    )

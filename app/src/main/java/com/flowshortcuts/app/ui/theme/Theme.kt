package com.flowshortcuts.app.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PowerOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.flowshortcuts.app.model.PresetWallpaperTheme
import java.io.File

private val DarkPalette = darkColorScheme(
    primary = Color(0xFF818CF8),
    onPrimary = Color(0xFF0F172A),
    primaryContainer = Color(0xFF312E81),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFF38BDF8),
    secondaryContainer = Color(0xFF0C4A6E),
    tertiary = Color(0xFFF472B6),
    background = Color(0xFF0B0F19),
    surface = Color(0xFF151B2B),
    surfaceVariant = Color(0xFF1E263B),
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF94A3B8)
)

private val LightPalette = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF0284C7),
    secondaryContainer = Color(0xFFE0F2FE),
    tertiary = Color(0xFFDB2777),
    background = Color(0xFFF4F6FB),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE8ECF6),
    onBackground = Color(0xFF0F172A),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569)
)

@Composable
fun FlowShortcutsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkPalette else LightPalette,
        content = content
    )
}

val AccentSwatches: List<Long> = listOf(
    0xFF6366F1, // Indigo
    0xFF8B5CF6, // Violet
    0xFF3B82F6, // iOS Blue
    0xFF0EA5E9, // Sky
    0xFF10B981, // Emerald
    0xFFD97706, // Amber
    0xFFF43F5E, // Rose/Coral
    0xFFEC4899, // Pink
    0xFF14B8A6  // Teal
)

val SelectableIconNames: List<Pair<String, String>> = listOf(
    "Work" to "工作",
    "Bedtime" to "睡眠",
    "MenuBook" to "閱讀",
    "SelfImprovement" to "靜心",
    "FitnessCenter" to "健身",
    "WbSunny" to "日常",
    "Bolt" to "閃電",
    "Code" to "開發",
    "Headphones" to "音樂",
    "SportsEsports" to "遊戲",
    "Flight" to "旅行",
    "Home" to "居家",
    "AutoAwesome" to "智慧"
)

fun iconByName(name: String): ImageVector = when (name) {
    "Work" -> Icons.Rounded.Work
    "Bedtime" -> Icons.Rounded.Bedtime
    "MenuBook" -> Icons.Rounded.MenuBook
    "SelfImprovement" -> Icons.Rounded.SelfImprovement
    "FitnessCenter" -> Icons.Rounded.FitnessCenter
    "WbSunny" -> Icons.Rounded.WbSunny
    "Bolt" -> Icons.Rounded.Bolt
    "Code" -> Icons.Rounded.Code
    "Headphones" -> Icons.Rounded.Headphones
    "SportsEsports" -> Icons.Rounded.SportsEsports
    "Flight" -> Icons.Rounded.Flight
    "Home" -> Icons.Rounded.Home
    "AutoAwesome" -> Icons.Rounded.AutoAwesome
    "CenterFocusStrong" -> Icons.Rounded.CenterFocusStrong
    "Wallpaper" -> Icons.Rounded.Wallpaper
    "DoNotDisturbOn" -> Icons.Rounded.DoNotDisturbOn
    "VolumeUp" -> Icons.Rounded.VolumeUp
    "Brightness6" -> Icons.Rounded.Brightness6
    "FlashlightOn" -> Icons.Rounded.FlashlightOn
    "Vibration" -> Icons.Rounded.Vibration
    "Settings" -> Icons.Rounded.Settings
    "Apps" -> Icons.Rounded.Apps
    "OpenInBrowser" -> Icons.Rounded.OpenInBrowser
    "CloudSync" -> Icons.Rounded.CloudSync
    "Directions" -> Icons.Rounded.Directions
    "Umbrella" -> Icons.Rounded.Umbrella
    "NotificationsActive" -> Icons.Rounded.NotificationsActive
    "ChatBubble" -> Icons.Rounded.ChatBubble
    "RecordVoiceOver" -> Icons.Rounded.RecordVoiceOver
    "ContentCopy" -> Icons.Rounded.ContentCopy
    "Schedule" -> Icons.Rounded.Schedule
    "AccountTree" -> Icons.Rounded.AccountTree
    "BatteryChargingFull" -> Icons.Rounded.BatteryChargingFull
    "PowerOff" -> Icons.Rounded.PowerOff
    "BatteryAlert" -> Icons.Rounded.BatteryAlert
    else -> Icons.Rounded.Bolt
}

fun Long.toComposeColor(): Color = Color(this or 0xFF000000L)

@Composable
fun WallpaperThumbnail(
    uri: String?,
    modifier: Modifier = Modifier
) {
    val preset = PresetWallpaperTheme.fromUri(uri)
    if (preset != null || uri.isNullOrBlank()) {
        val theme = preset ?: PresetWallpaperTheme.MINIMAL_DAYLIGHT
        val c1 = theme.primaryColorHex.toComposeColor()
        val c2 = theme.secondaryColorHex.toComposeColor()
        val c3 = theme.accentColorHex.toComposeColor()

        Canvas(modifier = modifier) {
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(c1, c2, c1),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c3.copy(alpha = 0.65f), Color.Transparent),
                    center = Offset(size.width * 0.76f, size.height * 0.25f),
                    radius = size.width * 0.8f
                ),
                center = Offset(size.width * 0.76f, size.height * 0.25f),
                radius = size.width * 0.8f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c3.copy(alpha = 0.4f), Color.Transparent),
                    center = Offset(size.width * 0.2f, size.height * 0.8f),
                    radius = size.width * 0.75f
                ),
                center = Offset(size.width * 0.2f, size.height * 0.8f),
                radius = size.width * 0.75f
            )
        }
    } else {
        Box(modifier = modifier.background(Color(0xFF1E293B))) {
            val modelData: Any = if (uri.startsWith("/")) File(uri) else uri
            AsyncImage(
                model = modelData,
                contentDescription = "自訂桌布預覽",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

package dev.amtx

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared rendering tokens; no platform glass effect or runtime font download is required. */
internal object WorkbenchPalette {
    val Background = Color(0xFF111214)
    val Surface = Color(0xFF1A1B1E)
    val Raised = Color(0xFF202124)
    val Inset = Color(0xFF252629)
    val Copper = Color(0xFFEDB892)
    val Text = Color(0xFFEAE6DF)
    val Muted = Color(0xFFB9B2A8)
    val Border = Color(0xFF45413E)
    val Selected = Color(0xFF40352D)
}

private fun workbenchType(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, tracking: Float = 0f) = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp,
)

private val WorkbenchTypography = Typography(
    displayLarge = workbenchType(40, 48, FontWeight.Medium, -1f),
    displayMedium = workbenchType(34, 42, FontWeight.Medium, -.8f),
    displaySmall = workbenchType(28, 36, FontWeight.Medium, -.5f),
    headlineLarge = workbenchType(26, 34, FontWeight.Medium, -.5f),
    headlineMedium = workbenchType(23, 31, FontWeight.Medium, -.4f),
    headlineSmall = workbenchType(21, 28, FontWeight.Medium, -.3f),
    titleLarge = workbenchType(19, 26, FontWeight.SemiBold, -.25f),
    titleMedium = workbenchType(15, 22, FontWeight.SemiBold, -.1f),
    titleSmall = workbenchType(13, 20, FontWeight.SemiBold),
    bodyLarge = workbenchType(16, 24),
    bodyMedium = workbenchType(14, 21),
    bodySmall = workbenchType(12, 18, tracking = .1f),
    labelLarge = workbenchType(14, 20, FontWeight.Medium, .1f),
    labelMedium = workbenchType(12, 18, FontWeight.Medium, .15f),
    labelSmall = workbenchType(11, 16, FontWeight.Medium, .25f),
)

@Composable
internal fun AmtWorkbenchTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = WorkbenchPalette.Copper,
            onPrimary = Color(0xFF251B14),
            primaryContainer = WorkbenchPalette.Selected,
            onPrimaryContainer = Color(0xFFFFDBC0),
            secondary = Color(0xFFD0C4B8),
            onSecondary = Color(0xFF302B26),
            secondaryContainer = Color(0xFF38332E),
            onSecondaryContainer = WorkbenchPalette.Text,
            tertiary = Color(0xFFCDC0B3),
            onTertiary = Color(0xFF332B23),
            background = WorkbenchPalette.Background,
            onBackground = WorkbenchPalette.Text,
            surface = WorkbenchPalette.Surface,
            onSurface = WorkbenchPalette.Text,
            surfaceVariant = WorkbenchPalette.Inset,
            onSurfaceVariant = WorkbenchPalette.Muted,
            surfaceTint = WorkbenchPalette.Copper,
            // Essential input boundaries need stronger contrast than decorative separators.
            outline = Color(0xFF82766D),
            outlineVariant = Color(0xFF363330),
            error = Color(0xFFFFB4A9),
            onError = Color(0xFF4A1510),
            errorContainer = Color(0xFF5B2923),
            onErrorContainer = Color(0xFFFFDAD4),
            inverseSurface = WorkbenchPalette.Text,
            inverseOnSurface = WorkbenchPalette.Background,
            inversePrimary = Color(0xFF795034),
            surfaceBright = Color(0xFF393A3D),
            surfaceDim = WorkbenchPalette.Background,
            surfaceContainerLowest = Color(0xFF0D0E10),
            surfaceContainerLow = Color(0xFF17181A),
            surfaceContainer = WorkbenchPalette.Surface,
            surfaceContainerHigh = WorkbenchPalette.Raised,
            surfaceContainerHighest = WorkbenchPalette.Inset,
        ),
        typography = WorkbenchTypography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(6.dp),
            small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(10.dp),
            large = RoundedCornerShape(14.dp),
            extraLarge = RoundedCornerShape(18.dp),
        ),
        content = {
            // Background-only containers also need a readable default foreground.
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
        },
    )
}

/** Decorative connection dock. It deliberately carries no implied device or authentication state. */
@Composable
internal fun WorkbenchDeviceIllustration(modifier: Modifier = Modifier, compact: Boolean = false) {
    Canvas(modifier.fillMaxWidth().height(if (compact) 80.dp else 148.dp)) {
        val scale = minOf(size.width / 400f, size.height / 160f)
        val origin = Offset(size.width / 2f - 200f * scale, size.height / 2f - 80f * scale)
        fun point(x: Float, y: Float) = origin + Offset(x * scale, y * scale)
        fun dimensions(w: Float, h: Float) = Size(w * scale, h * scale)
        // A low-contrast recess grounds the object without creating another content card.
        drawOval(Brush.radialGradient(listOf(Color(0xFF453326).copy(alpha = .42f), Color.Transparent), point(191f, 113f), 190f * scale), point(8f, 50f), dimensions(384f, 105f))
        repeat(5) { layer ->
            drawOval(Color.Black.copy(alpha = .05f + layer * .012f), point(61f + layer * 4f, 119f + layer), dimensions(203f - layer * 8f, 29f - layer * 2f))
        }
        val cable = Path().apply {
            moveTo(point(186f, 130f).x, point(186f, 130f).y)
            cubicTo(point(210f, 160f).x, point(210f, 160f).y, point(277f, 147f).x, point(277f, 147f).y, point(282f, 122f).x, point(282f, 122f).y)
            cubicTo(point(287f, 96f).x, point(287f, 96f).y, point(327f, 102f).x, point(327f, 102f).y, point(339f, 110f).x, point(339f, 110f).y)
        }
        drawPath(cable, Color.Black.copy(alpha = .55f), style = Stroke(8f * scale, cap = StrokeCap.Round))
        drawPath(cable, Color(0xFF9A7D65), style = Stroke(5f * scale, cap = StrokeCap.Round))
        drawPath(cable, WorkbenchPalette.Copper.copy(alpha = .8f), style = Stroke(maxOf(1.dp.toPx(), 1.2f * scale), cap = StrokeCap.Round))
        rotate(-13f, point(158f, 75f)) {
            drawRoundRect(Brush.linearGradient(listOf(Color(0xFFB6A18D), Color(0xFF7E736B), Color(0xFFB38C6C)), point(95f, 10f), point(217f, 138f)), point(99f, 7f), dimensions(117f, 133f), CornerRadius(16f * scale))
            drawRoundRect(Color(0xFF27272A), point(102f, 10f), dimensions(111f, 127f), CornerRadius(13f * scale))
            drawRoundRect(Brush.linearGradient(listOf(Color(0xFF555861), Color(0xFF34373F), Color(0xFF50463F)), point(107f, 15f), point(207f, 130f)), point(107f, 15f), dimensions(101f, 117f), CornerRadius(9f * scale))
            drawRoundRect(Color(0xFF0E1013), point(141f, 19f), dimensions(32f, 5f), CornerRadius(2.5f * scale))
            // Restrained reflection, rather than synthetic telemetry on the screen.
            val reflection = Path().apply {
                moveTo(point(114f, 30f).x, point(114f, 30f).y)
                lineTo(point(200f, 30f).x, point(200f, 30f).y)
                lineTo(point(114f, 111f).x, point(114f, 111f).y)
                close()
            }
            drawPath(reflection, Color.White.copy(alpha = .09f))
            drawRoundRect(WorkbenchPalette.Copper, point(144f, 133f), dimensions(27f, 3f), CornerRadius(1.5f * scale))
        }
        rotate(15f, point(343f, 111f)) {
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFB99A7D), Color(0xFF7D6653))), point(328f, 103f), dimensions(26f, 15f), CornerRadius(4f * scale))
            drawRoundRect(Color(0xFFCAB6A1), point(350f, 105f), dimensions(13f, 11f), CornerRadius(2f * scale))
            drawRoundRect(Color(0xFF272322), point(357f, 108f), dimensions(6f, 5f), CornerRadius(1f * scale))
        }
    }
}

internal enum class WorkbenchSymbol { Device, Activity, Settings, Partition, Firmware, Terminal }

/** One 24-unit stroke vocabulary, used alongside visible navigation labels. */
@Composable
internal fun WorkbenchIcon(symbol: WorkbenchSymbol, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Canvas(modifier.size(22.dp)) {
        val unit = size.minDimension / 24f
        val stroke = Stroke(1.6f * unit, cap = StrokeCap.Round)
        fun at(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun line(x: Float, y: Float, ex: Float, ey: Float) = drawLine(tint, at(x, y), at(ex, ey), stroke.width, StrokeCap.Round)
        fun frame(x: Float, y: Float, w: Float, h: Float, radius: Float = 2f) = drawRoundRect(tint, at(x, y), Size(w * unit, h * unit), CornerRadius(radius * unit), style = stroke)
        when (symbol) {
            WorkbenchSymbol.Device -> { frame(6f, 2f, 12f, 20f, 3f); line(10f, 18f, 14f, 18f) }
            WorkbenchSymbol.Activity -> {
                line(3f, 19f, 21f, 19f); line(5f, 14f, 5f, 16f); line(10f, 9f, 10f, 16f); line(15f, 12f, 15f, 16f); line(20f, 4f, 20f, 16f)
            }
            WorkbenchSymbol.Settings -> {
                line(3f, 6f, 21f, 6f); line(3f, 12f, 21f, 12f); line(3f, 18f, 21f, 18f)
                drawCircle(WorkbenchPalette.Surface, 2.5f * unit, at(8f, 6f)); drawCircle(tint, 2.5f * unit, at(8f, 6f), style = stroke)
                drawCircle(WorkbenchPalette.Surface, 2.5f * unit, at(16f, 12f)); drawCircle(tint, 2.5f * unit, at(16f, 12f), style = stroke)
                drawCircle(WorkbenchPalette.Surface, 2.5f * unit, at(10f, 18f)); drawCircle(tint, 2.5f * unit, at(10f, 18f), style = stroke)
            }
            WorkbenchSymbol.Partition -> { frame(3f, 4f, 18f, 16f); line(3f, 10f, 21f, 10f); line(10f, 10f, 10f, 20f) }
            WorkbenchSymbol.Firmware -> { frame(4f, 3f, 16f, 18f); line(8f, 8f, 16f, 8f); line(8f, 12f, 16f, 12f); line(8f, 16f, 13f, 16f) }
            WorkbenchSymbol.Terminal -> { frame(2f, 4f, 20f, 16f); line(6f, 9f, 9f, 12f); line(9f, 12f, 6f, 15f); line(13f, 15f, 17f, 15f) }
        }
    }
}

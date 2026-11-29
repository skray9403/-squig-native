package dev.squignative.app

import android.app.Activity
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlin.math.abs

@Immutable
data class CurvePalette(
    val measurements: List<Color>,
    val target: Color,
    val postEq: Color
) {
    fun colorFor(curve: ResponseCurve): Color {
        if (curve.kind == CurveKind.TARGET) return target
        val idx = abs(curve.id.hashCode()) % measurements.size
        return measurements[idx]
    }
}

private val LightCurvePalette = CurvePalette(
    measurements = listOf(
        Color(0xFF2C5EE8),
        Color(0xFF0D856B),
        Color(0xFF8F3EC4),
        Color(0xFFC43B57),
        Color(0xFF4D6B1A),
        Color(0xFF007399)
    ),
    target = Color(0xFFC96A00),
    postEq = Color(0xFF1A1B20)
)

private val DarkCurvePalette = CurvePalette(
    measurements = listOf(
        Color(0xFF74ACFF),
        Color(0xFF54D8B9),
        Color(0xFFD79EFF),
        Color(0xFFFF8FA3),
        Color(0xFFA8D96C),
        Color(0xFF62D0F5)
    ),
    target = Color(0xFFFFB95C),
    postEq = Color(0xFFF2F3F8)
)

val LocalCurvePalette = staticCompositionLocalOf { LightCurvePalette }

@Immutable
data class MotionSpec(
    val micro: SpringSpec<Float> = spring(dampingRatio = 0.85f, stiffness = 900f),
    val spatial: SpringSpec<Float> = spring(dampingRatio = 0.80f, stiffness = 450f),
    val expressive: SpringSpec<Float> = spring(dampingRatio = 0.72f, stiffness = 360f),
    val dismiss: SpringSpec<Float> = spring(dampingRatio = 0.88f, stiffness = 650f),
    val microDp: SpringSpec<Dp> = spring(dampingRatio = 0.85f, stiffness = 900f),
    val spatialDp: SpringSpec<Dp> = spring(dampingRatio = 0.80f, stiffness = 450f)
)

object MotionTokens {
    val Default = MotionSpec()
    val FabCollapseScrollThreshold = 28.dp
    const val NoBounceDamping = Spring.DampingRatioNoBouncy
}

val LocalMotionSpec = staticCompositionLocalOf { MotionTokens.Default }

// Monotonic Material 3 Expressive Light Scheme
private val LightScheme = lightColorScheme(
    primary = Color(0xFF2C4EA3),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE5FF),
    onPrimaryContainer = Color(0xFF0E235C),
    secondary = Color(0xFF565B71),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6E0F2),
    onSecondaryContainer = Color(0xFF241D36),
    tertiary = Color(0xFF0D7A5F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD4F0E7),
    onTertiaryContainer = Color(0xFF07382A),
    background = Color(0xFFF6F4F9),
    onBackground = Color(0xFF1A1B20),
    surface = Color(0xFFF6F4F9),
    onSurface = Color(0xFF1A1B20),
    surfaceVariant = Color(0xFFE9E6F0),
    onSurfaceVariant = Color(0xFF525360),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEDE9F4),
    surfaceContainerHigh = Color(0xFFE6E2EE),
    surfaceContainerHighest = Color(0xFFE3DFF0),
    outline = Color(0xFF7E7F8E),
    outlineVariant = Color(0xFFE2DFEA),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
)

// Monotonic Material 3 Expressive OLED Dark Scheme
private val DarkScheme = darkColorScheme(
    primary = Color(0xFFB2C7FF),
    onPrimary = Color(0xFF0D2459),
    primaryContainer = Color(0xFF213B7A),
    onPrimaryContainer = Color(0xFFE2EAFF),
    secondary = Color(0xFFC2C5DD),
    onSecondary = Color(0xFF292E42),
    secondaryContainer = Color(0xFF262836),
    onSecondaryContainer = Color(0xFFE3E2EE),
    tertiary = Color(0xFF72DFC0),
    onTertiary = Color(0xFF00382A),
    tertiaryContainer = Color(0xFF133B30),
    onTertiaryContainer = Color(0xFF8CE8CC),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF2F3F8),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFF2F3F8),
    surfaceVariant = Color(0xFF1B1E26),
    onSurfaceVariant = Color(0xFFA9ACB8),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF14161C),
    surfaceContainer = Color(0xFF1B1E26),
    surfaceContainerHigh = Color(0xFF222530),
    surfaceContainerHighest = Color(0xFF282C38),
    outline = Color(0xFF5E6270),
    outlineVariant = Color(0xFF232630),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF601410),
    onErrorContainer = Color(0xFFF9DEDC)
)

val DisplayFontFamily = FontFamily.SansSerif
val BodyFontFamily = FontFamily.SansSerif

private val ExpressiveTypography = Typography(
    displaySmall = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.02).sp),
    headlineMedium = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.015).sp),
    headlineSmall = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.01).sp),
    titleLarge = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
    labelMedium = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum"),
    labelSmall = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, fontFeatureSettings = "tnum")
)

private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/**
 * Material 3 Expressive segmented pill-row container shape (Pixel Android 16 style):
 * 22.dp outer corners on top/bottom items, 6.dp inner corners between adjacent items.
 */
fun groupedItemShape(index: Int, count: Int, outer: Dp = 22.dp, inner: Dp = 6.dp): Shape {
    if (count <= 1) return RoundedCornerShape(outer)
    return when (index) {
        0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

@Composable
fun ExpressiveNativeTheme(
    darkTheme: Boolean,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkScheme
        else -> LightScheme
    }
    val curvePalette = if (darkTheme) DarkCurvePalette else LightCurvePalette

    CompositionLocalProvider(
        LocalMotionSpec provides MotionTokens.Default,
        LocalCurvePalette provides curvePalette
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ExpressiveTypography,
            shapes = ExpressiveShapes,
            content = content
        )
    }
}

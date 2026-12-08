package dev.squignative.app

import android.app.Activity
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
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

/**
 * Reusable global spacing system shared across all screens.
 */
object AppSpacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 20.dp
    val xxl: Dp = 24.dp
    val xxxl: Dp = 32.dp
    val dockClearance: Dp = 108.dp
}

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
        Color(0xFF285CE6),
        Color(0xFF0B8568),
        Color(0xFF8C3AC4),
        Color(0xFFC73854),
        Color(0xFF4F6F16),
        Color(0xFF00759B)
    ),
    target = Color(0xFFCC6800),
    postEq = Color(0xFF171A21)
)

private val DarkCurvePalette = CurvePalette(
    measurements = listOf(
        Color(0xFF72AAFF),
        Color(0xFF52DAB9),
        Color(0xFFD69CFF),
        Color(0xFFFF8DA1),
        Color(0xFFAAD96A),
        Color(0xFF60D0F7)
    ),
    target = Color(0xFFFFBA59),
    postEq = Color(0xFFF3F5FA)
)

val LocalCurvePalette = staticCompositionLocalOf { LightCurvePalette }

@Immutable
data class MotionSpec(
    val instant: SpringSpec<Float> = spring(dampingRatio = 0.88f, stiffness = 1400f),
    val micro: SpringSpec<Float> = spring(dampingRatio = 0.85f, stiffness = 950f),
    val spatial: SpringSpec<Float> = spring(dampingRatio = 0.80f, stiffness = 480f),
    val dismiss: SpringSpec<Float> = spring(dampingRatio = 0.90f, stiffness = 700f)
)

object MotionTokens {
    val Default = MotionSpec()
    val FabCollapseScrollThreshold = 28.dp
    const val NoBounceDamping = Spring.DampingRatioNoBouncy
}

val LocalMotionSpec = staticCompositionLocalOf { MotionTokens.Default }

// Material 3 Expressive Light Fallback Scheme (used when pre-Android 12)
private val LightScheme = lightColorScheme(
    primary = Color(0xFF264EC7),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD7E2FF),
    onPrimaryContainer = Color(0xFF001947),
    secondary = Color(0xFF535D7E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDFE3FA),
    onSecondaryContainer = Color(0xFF151C36),
    tertiary = Color(0xFF006B58),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC5F2E4),
    onTertiaryContainer = Color(0xFF002019),
    background = Color(0xFFF4F5FA),
    onBackground = Color(0xFF171A21),
    surface = Color(0xFFF4F5FA),
    onSurface = Color(0xFF171A21),
    surfaceVariant = Color(0xFFE3E5F0),
    onSurfaceVariant = Color(0xFF474C5C),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFE9ECF5),
    surfaceContainerHigh = Color(0xFFE1E5F2),
    surfaceContainerHighest = Color(0xFFD7DCEB),
    outline = Color(0xFF767B8C),
    outlineVariant = Color(0xFFD6DAE6),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

// Material 3 Expressive Dark Fallback Scheme (standard M3 dark surface, not harsh OLED black)
private val DarkScheme = darkColorScheme(
    primary = Color(0xFFADC6FF),
    onPrimary = Color(0xFF002D6F),
    primaryContainer = Color(0xFF1B3D86),
    onPrimaryContainer = Color(0xFFDCE5FF),
    secondary = Color(0xFFC0C6DF),
    onSecondary = Color(0xFF283047),
    secondaryContainer = Color(0xFF282E42),
    onSecondaryContainer = Color(0xFFE0E5FA),
    tertiary = Color(0xFF70DFC2),
    onTertiary = Color(0xFF00382C),
    tertiaryContainer = Color(0xFF0C4235),
    onTertiaryContainer = Color(0xFFC5F2E4),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE3E5EE),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE3E5EE),
    surfaceVariant = Color(0xFF1F232E),
    onSurfaceVariant = Color(0xFFA7AEC0),
    surfaceContainerLowest = Color(0xFF0C0E13),
    surfaceContainerLow = Color(0xFF191C24),
    surfaceContainer = Color(0xFF1E222B),
    surfaceContainerHigh = Color(0xFF262B36),
    surfaceContainerHighest = Color(0xFF303644),
    outline = Color(0xFF6B7184),
    outlineVariant = Color(0xFF333947),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF6E1412),
    onErrorContainer = Color(0xFFFFDAD6)
)

val DisplayFontFamily = FontFamily.SansSerif
val BodyFontFamily = FontFamily.SansSerif
val NumericFontFamily = FontFamily.Monospace

private val ExpressiveTypography = Typography(
    displaySmall = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.025).sp),
    headlineMedium = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.02).sp),
    headlineSmall = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.015).sp),
    titleLarge = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
    labelMedium = TextStyle(fontFamily = NumericFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum"),
    labelSmall = TextStyle(fontFamily = NumericFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, fontFeatureSettings = "tnum")
)

private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

fun groupedItemShape(index: Int, count: Int, outer: Dp = 16.dp, inner: Dp = 4.dp): Shape {
    if (count <= 1) return RoundedCornerShape(outer)
    return when (index) {
        0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

/**
 * Always Material 3 Expressive: automatically uses Android 12+ wallpaper Dynamic Color
 * with calibrated Light and standard M3 Dark fallbacks.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveNativeTheme(
    darkTheme: Boolean,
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
    val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (darkTheme) DarkScheme else LightScheme
    }
    val curvePalette = if (darkTheme) DarkCurvePalette else LightCurvePalette

    CompositionLocalProvider(
        LocalMotionSpec provides MotionTokens.Default,
        LocalCurvePalette provides curvePalette
    ) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            typography = ExpressiveTypography,
            shapes = ExpressiveShapes,
            content = content
        )
    }
}

/**
 * Subtle feathered edge fade so scrolling content never clips against a sharp hard line
 * beneath TopAppBars or above floating docks.
 */
@Composable
fun EdgeFeather(
    top: Boolean,
    height: Dp = if (top) 14.dp else 20.dp,
    modifier: Modifier = Modifier
) {
    val bg = MaterialTheme.colorScheme.background
    val stops = if (top) {
        arrayOf(0.0f to bg, 0.45f to bg.copy(alpha = 0.65f), 1.0f to Color.Transparent)
    } else {
        arrayOf(0.0f to Color.Transparent, 0.55f to bg.copy(alpha = 0.65f), 1.0f to bg)
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(Brush.verticalGradient(colorStops = stops))
    )
}

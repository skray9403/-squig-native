package dev.squignative.app

import android.app.Activity
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

val PureWhite = Color(0xFFFFFFFF)
val WarmOffWhite = Color(0xFFF5F1EB)
val WarmStone = Color(0xFFEBE5DC)
val DeepNavy = Color(0xFF020F2C)
val Charcoal = Color(0xFF2B2F2E)
val MutedSlate = Color(0xFF5A605E)
val OledBlack = Color(0xFF000000)
val DarkSurfaceLow = Color(0xFF121417)
val DarkSurfaceHigh = Color(0xFF1C1F22)
val MutedSilver = Color(0xFFB5B9BE)
val HairlineDark = Color(0xFF2E3338)
val HairlineLight = Color(0x262B2F2E)

@Immutable
data class MotionSpec(
    val micro: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 900f),
    val spatial: SpringSpec<Float> = spring(dampingRatio = 0.76f, stiffness = 420f),
    val expressive: SpringSpec<Float> = spring(dampingRatio = 0.64f, stiffness = 320f),
    val dismiss: SpringSpec<Float> = spring(dampingRatio = 0.88f, stiffness = 650f),
    val microDp: SpringSpec<Dp> = spring(dampingRatio = 0.82f, stiffness = 900f),
    val spatialDp: SpringSpec<Dp> = spring(dampingRatio = 0.76f, stiffness = 420f),
    val expressiveDp: SpringSpec<Dp> = spring(dampingRatio = 0.64f, stiffness = 320f),
    val dismissDp: SpringSpec<Dp> = spring(dampingRatio = 0.88f, stiffness = 650f)
)

object MotionTokens {
    val Default = MotionSpec()
    const val FrameBudgetMs = 8.33
    const val MaxTouchToVisualMs = 16L
    const val PredictiveBackMinScale = 0.88f
    val PredictiveBackCornerRadius = 28.dp
    val FabCollapseScrollThreshold = 24.dp
    const val NoBounceDamping = Spring.DampingRatioNoBouncy
}

val LocalMotionSpec = staticCompositionLocalOf { MotionTokens.Default }

private val LightScheme = lightColorScheme(
    primary = DeepNavy,
    onPrimary = PureWhite,
    primaryContainer = WarmStone,
    onPrimaryContainer = DeepNavy,
    secondary = Charcoal,
    onSecondary = PureWhite,
    secondaryContainer = WarmStone,
    onSecondaryContainer = Charcoal,
    tertiary = DeepNavy,
    onTertiary = PureWhite,
    background = WarmOffWhite,
    onBackground = Charcoal,
    surface = PureWhite,
    onSurface = Charcoal,
    surfaceVariant = WarmStone,
    onSurfaceVariant = MutedSlate,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = WarmOffWhite,
    surfaceContainer = WarmStone,
    surfaceContainerHigh = PureWhite,
    surfaceContainerHighest = DeepNavy,
    outline = MutedSlate,
    outlineVariant = HairlineLight
)

private val DarkScheme = darkColorScheme(
    primary = PureWhite,
    onPrimary = DeepNavy,
    primaryContainer = DeepNavy,
    onPrimaryContainer = PureWhite,
    secondary = WarmOffWhite,
    onSecondary = OledBlack,
    secondaryContainer = DarkSurfaceHigh,
    onSecondaryContainer = WarmOffWhite,
    tertiary = PureWhite,
    onTertiary = OledBlack,
    background = OledBlack,
    onBackground = PureWhite,
    surface = DarkSurfaceLow,
    onSurface = PureWhite,
    surfaceVariant = DarkSurfaceHigh,
    onSurfaceVariant = MutedSilver,
    surfaceContainerLowest = OledBlack,
    surfaceContainerLow = DarkSurfaceLow,
    surfaceContainer = DarkSurfaceLow,
    surfaceContainerHigh = DarkSurfaceHigh,
    surfaceContainerHighest = DeepNavy,
    outline = HairlineDark,
    outlineVariant = HairlineDark
)

val DisplayFontFamily = FontFamily.SansSerif
val BodyFontFamily = FontFamily.SansSerif

private val ExpressiveTypography = androidx.compose.material3.Typography(
    displaySmall = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.02).sp),
    headlineSmall = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.02).sp),
    headlineMedium = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = BodyFontFamily, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = BodyFontFamily, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, fontFeatureSettings = "tnum"),
    labelMedium = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, fontFeatureSettings = "tnum"),
    labelSmall = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, fontFeatureSettings = "tnum")
)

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
    CompositionLocalProvider(LocalMotionSpec provides MotionTokens.Default) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ExpressiveTypography,
            content = content
        )
    }
}

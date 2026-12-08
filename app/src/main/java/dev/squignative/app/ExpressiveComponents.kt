package dev.squignative.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Material 3 Expressive DSP/PEQ slider featuring:
 * - Magnetic haptic detent (e.g. 0 dB / Center) with crisp lock-in tick & subtle track notch
 * - Widening expressive pill thumb driven by MaterialTheme.motionScheme.fastSpatialSpec()
 * - Floating value bubble anchored above the thumb while dragging/pressing
 * - CenteredTrack for bipolar ranges (e.g. -12..+12 dB) and standard Track for unipolar ranges
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveDspSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    detentValue: Float? = null,
    detentRadius: Float = ((valueRange.endInclusive - valueRange.start) * 0.03f),
    valueFormatter: (Float) -> String = { String.format(java.util.Locale.US, "%.1f", it) },
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val isDragged by interactionSource.collectIsDraggedAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val isActive = (isDragged || isPressed) && enabled

    val sliderState = rememberSliderState(
        value.coerceIn(valueRange.start, valueRange.endInclusive),
        steps,
        valueRange
    )

    // Keep SliderState synced when value changes externally (e.g., Flat / Center / AutoEQ solve)
    LaunchedEffect(value, valueRange) {
        val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
        if (abs(sliderState.value - clamped) > 1e-4f) {
            sliderState.value = clamped
        }
    }

    var wasAtDetent by remember {
        mutableStateOf(detentValue != null && abs(value - detentValue) <= 1e-3f)
    }

    val isAtDetent = detentValue != null && abs(value - detentValue) <= 1e-3f
    val isBipolarZero = detentValue != null &&
        abs(detentValue) <= 1e-4f &&
        valueRange.start < 0f &&
        valueRange.endInclusive > 0f

    val thumbWidth by animateDpAsState(
        targetValue = when {
            isActive -> 8.dp
            isAtDetent -> 5.dp
            else -> 4.dp
        },
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "dsp_slider_thumb_w"
    )
    val thumbHeight by animateDpAsState(
        targetValue = if (isActive) 34.dp else 28.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "dsp_slider_thumb_h"
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            isAtDetent && isActive -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.primary
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "dsp_slider_thumb_color"
    )

    val colors = SliderDefaults.colors(
        thumbColor = thumbColor,
        activeTrackColor = MaterialTheme.colorScheme.primary,
        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    )

    Slider(
        state = sliderState,
        onValueChange = { raw ->
            val snapped = if (detentValue != null && abs(raw - detentValue) <= detentRadius) {
                detentValue
            } else {
                raw
            }
            val nowAtDetent = detentValue != null && abs(snapped - detentValue) <= 1e-4f
            if (nowAtDetent && !wasAtDetent) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            } else if (!nowAtDetent && wasAtDetent) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            wasAtDetent = nowAtDetent
            sliderState.value = snapped
            onValueChange(snapped)
        },
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
        interactionSource = interactionSource,
        thumb = { _ ->
            Box(
                modifier = Modifier.size(width = 24.dp, height = 36.dp),
                contentAlignment = Alignment.Center
            ) {
                // Floating value bubble above the thumb while dragging/pressing
                if (isActive) {
                    val bubbleYOffset = with(density) { (-44).dp.roundToPx() }
                    Popup(
                        alignment = Alignment.TopCenter,
                        offset = IntOffset(0, bubbleYOffset),
                        properties = PopupProperties(focusable = false, clippingEnabled = false)
                    ) {
                        AnimatedVisibility(
                            visible = isActive,
                            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                scaleIn(
                                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    initialScale = 0.72f,
                                    transformOrigin = TransformOrigin(0.5f, 1f)
                                ),
                            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                scaleOut(
                                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    targetScale = 0.72f,
                                    transformOrigin = TransformOrigin(0.5f, 1f)
                                )
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (isAtDetent) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.inverseSurface,
                                contentColor = if (isAtDetent) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.inverseOnSurface,
                                shadowElevation = 6.dp
                            ) {
                                Text(
                                    text = valueFormatter(value),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                // Widening M3 Expressive pill thumb
                Box(
                    modifier = Modifier
                        .width(thumbWidth)
                        .height(thumbHeight)
                        .background(color = thumbColor, shape = CircleShape)
                )
            }
        },
        track = { state ->
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (isBipolarZero) {
                    SliderDefaults.CenteredTrack(
                        sliderState = state,
                        enabled = enabled,
                        colors = colors
                    )
                } else {
                    SliderDefaults.Track(
                        sliderState = state,
                        enabled = enabled,
                        colors = colors
                    )
                }
                // Crisp magnetic detent tick marker on the track
                if (detentValue != null && valueRange.endInclusive > valueRange.start) {
                    val detentFraction = ((detentValue - valueRange.start) / (valueRange.endInclusive - valueRange.start))
                        .coerceIn(0f, 1f)
                    val notchColor = if (isAtDetent) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                    ) {
                        val x = size.width * detentFraction
                        drawLine(
                            color = notchColor,
                            start = Offset(x, 2.dp.toPx()),
                            end = Offset(x, size.height - 2.dp.toPx()),
                            strokeWidth = if (isAtDetent) 2.2.dp.toPx() else 1.4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }
    )
}

/**
 * Animated odometer rolling text for live audio metrics (RMS error, preamp gain,
 * curve count, frequency/dB inspector readout). Digits roll vertically with tabular
 * numeral alignment so values never jitter horizontally.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OdometerText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null
) {
    var previousText by remember { mutableStateOf(text) }
    val numericCurrent = remember(text) { extractPrimaryNumber(text) }
    val numericPrevious = remember(previousText) { extractPrimaryNumber(previousText) }
    val rollUp = when {
        numericCurrent != null && numericPrevious != null && numericCurrent != numericPrevious ->
            numericCurrent > numericPrevious
        else -> text >= previousText
    }
    SideEffect { previousText = text }

    val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val mergedStyle = style.copy(
        fontFeatureSettings = "tnum",
        fontWeight = fontWeight ?: style.fontWeight
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        text.forEachIndexed { index, ch ->
            if (ch.isDigit() || ch == '+' || ch == '-' || ch == '−') {
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        val enter = slideInVertically(spatialSpec) { h -> if (rollUp) h else -h } +
                            fadeIn(effectsSpec)
                        val exit = slideOutVertically(spatialSpec) { h -> if (rollUp) -h else h } +
                            fadeOut(effectsSpec)
                        (enter togetherWith exit).using(SizeTransform(clip = true))
                    },
                    label = "odometer_slot_$index"
                ) { digit ->
                    Text(
                        text = digit.toString(),
                        style = mergedStyle,
                        color = color,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            } else {
                Text(
                    text = ch.toString(),
                    style = mergedStyle,
                    color = color,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

private fun extractPrimaryNumber(s: String): Double? {
    val match = Regex("[+\\-−]?\\d+(?:\\.\\d+)?").find(s) ?: return null
    return match.value.replace('−', '-').toDoubleOrNull()
}

/**
 * Official Material 3 Expressive Connected Button Group using [ButtonGroupDefaults]
 * and [ToggleButton] with connected leading/middle/trailing shape morphing & haptics.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveConnectedButtonGroup(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabledIndices: Set<Int>? = null,
    compact: Boolean = false
) {
    val haptics = LocalHapticFeedback.current
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        checkedContainerColor = MaterialTheme.colorScheme.primary,
        checkedContentColor = MaterialTheme.colorScheme.onPrimary,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f),
        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    )

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, label ->
            val enabled = enabledIndices == null || index in enabledIndices
            val checked = (index == selectedIndex) && enabled
            val shapes = when {
                options.size == 1 -> ToggleButtonDefaults.shapesFor(if (compact) 36.dp else 40.dp)
                index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }

            ToggleButton(
                checked = checked,
                onCheckedChange = { isChecked ->
                    if (isChecked && !checked) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(index)
                    }
                },
                enabled = enabled,
                shapes = shapes,
                colors = toggleColors,
                contentPadding = if (compact) {
                    PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                } else {
                    PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                },
                modifier = Modifier
                    .then(if (compact) Modifier else Modifier.weight(1f))
                    .height(if (compact) 36.dp else 40.dp)
                    .semantics { role = Role.RadioButton }
            ) {
                Text(
                    text = label,
                    style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

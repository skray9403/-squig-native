package dev.squignative.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable
data class MorphNavDestination(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val contentDescription: String = label
)

/**
 * Reusable Material 3 Expressive tactile press-squash modifier.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun Modifier.expressivePress(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.95f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "expressive_press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Material 3 Expressive Switch with Check/Close thumb glyph and crisp haptic feedback.
 */
@Composable
fun ExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val haptics = LocalHapticFeedback.current
    Switch(
        checked = checked,
        onCheckedChange = { next ->
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCheckedChange(next)
        },
        enabled = enabled,
        modifier = modifier,
        thumbContent = {
            Icon(
                imageVector = if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize)
            )
        }
    )
}

/**
 * Material 3 Expressive morphing polygon LoadingIndicator row (replaces flat LinearProgressIndicator).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveLoadingBar(
    label: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        LoadingIndicator(modifier = Modifier.size(34.dp))
        if (!label.isNullOrBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * SpaceTravel Link-style ADNS Material 3 Expressive Floating Dock + Peer Music Scrub-to-Select:
 * - Symmetrical wrap-content floating capsule (56.dp height, 6.dp equal inset on all 4 sides)
 * - Unselected tabs collapse to compact icon-only pills; selected tab expands smoothly
 *   into a high-contrast primary pill with bouncy icon scaling & tactile press-squash
 * - Scrubbing horizontally across the dock enlarges the floating selector lens (1.10x × 1.18x),
 *   glides continuously with your finger, ticks haptics as you cross each tab, and snaps on release
 * - Optional detached contextual FAB (hidden on tabs like EQ where Copy is removed)
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FloatingMorphingNavigationDock(
    destinations: List<MorphNavDestination>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    isFabCollapsed: Boolean = false,
    showFab: Boolean = true,
    fabLabel: String = "Add curve",
    fabIcon: ImageVector = Icons.Rounded.Add,
    onFabClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    require(destinations.size in 2..3) { "FloatingMorphingNavigationDock supports 2 to 3 primary destinations." }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val bg = MaterialTheme.colorScheme.background

    val scrollScale by animateFloatAsState(
        targetValue = if (isFabCollapsed) 0.96f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "dock_scroll_scale"
    )

    // Peer Music-style scrub-to-select state
    val tabBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() } // index -> (leftPx, widthPx)
    var rowWidthPx by remember { mutableFloatStateOf(0f) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFingerX by remember { mutableFloatStateOf(0f) }
    var scrubHoveredIndex by remember { mutableIntStateOf(selectedIndex) }
    var pressedTabIndex by remember { mutableIntStateOf(-1) }

    val activeVisualIndex = if (isScrubbing) scrubHoveredIndex else selectedIndex
    val activeBounds = tabBounds[activeVisualIndex]

    // Selector pill X & width: tracks finger continuously while scrubbing, snaps smoothly to tab bounds otherwise
    val targetIndicatorW = activeBounds?.second ?: 0f
    val targetIndicatorX = if (isScrubbing && targetIndicatorW > 1f && rowWidthPx > targetIndicatorW) {
        (scrubFingerX - targetIndicatorW / 2f).coerceIn(0f, rowWidthPx - targetIndicatorW)
    } else {
        activeBounds?.first ?: 0f
    }

    val indicatorX by animateFloatAsState(
        targetValue = targetIndicatorX,
        animationSpec = if (isScrubbing) {
            spring(dampingRatio = 0.85f, stiffness = 1400f)
        } else {
            spring(dampingRatio = 0.76f, stiffness = 460f)
        },
        label = "scrub_selector_x"
    )
    val indicatorW by animateFloatAsState(
        targetValue = targetIndicatorW,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 500f),
        label = "scrub_selector_w"
    )
    // Peer Music magnifying enlargement when scrubbing across the navbar
    val selectorScaleX by animateFloatAsState(
        targetValue = if (isScrubbing) 1.09f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "scrub_scale_x"
    )
    val selectorScaleY by animateFloatAsState(
        targetValue = if (isScrubbing) 1.18f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "scrub_scale_y"
    )
    val dockLiftScale by animateFloatAsState(
        targetValue = if (isScrubbing) 1.025f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "dock_scrub_lift"
    )

    val fabInteraction = remember { MutableInteractionSource() }
    val fabPressed by fabInteraction.collectIsPressedAsState()
    val fabScale by animateFloatAsState(
        targetValue = if (fabPressed) 0.90f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "dock_fab_press_scale"
    )
    val fabCorner by animateDpAsState(
        targetValue = if (fabPressed) 16.dp else 28.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "dock_fab_corner"
    )

    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val fastSpatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val sizeSpatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()

    fun findTabAtX(xPx: Float): Int {
        var bestIdx = selectedIndex
        var bestDist = Float.MAX_VALUE
        for (i in destinations.indices) {
            val b = tabBounds[i] ?: continue
            if (xPx >= b.first && xPx <= b.first + b.second) return i
            val center = b.first + b.second / 2f
            val d = abs(xPx - center)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.00f to Color.Transparent,
                        0.45f to bg.copy(alpha = 0.84f),
                        1.00f to bg
                    )
                )
            )
    ) {
        Spacer(Modifier.height(20.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AppSpacing.lg, vertical = 12.dp)
                .graphicsLayer {
                    scaleX = scrollScale
                    scaleY = scrollScale
                },
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Symmetrical wrap-content ADNS-inspired M3 Expressive floating dock with scrub-to-select lens
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = if (isScrubbing) 8.dp else 4.dp,
                shadowElevation = if (isScrubbing) 12.dp else 8.dp,
                modifier = Modifier
                    .wrapContentWidth()
                    .height(56.dp)
                    .graphicsLayer {
                        scaleX = dockLiftScale
                        scaleY = dockLiftScale
                        clip = false
                    }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(6.dp)
                        .onGloballyPositioned { coords ->
                            rowWidthPx = coords.size.width.toFloat()
                        }
                        .pointerInput(destinations.size, selectedIndex) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downX = down.position.x
                                var moved = false
                                val initialIdx = findTabAtX(downX)
                                pressedTabIndex = initialIdx
                                scrubFingerX = downX
                                scrubHoveredIndex = initialIdx

                                val touchSlop = viewConfiguration.touchSlop * 0.65f
                                var lastX = downX

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        val finalIdx = if (moved) scrubHoveredIndex else findTabAtX(lastX)
                                        isScrubbing = false
                                        pressedTabIndex = -1
                                        if (finalIdx != selectedIndex) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSelectIndex(finalIdx)
                                        }
                                        break
                                    }
                                    val x = change.position.x
                                    lastX = x
                                    if (!moved && abs(x - downX) > touchSlop) {
                                        moved = true
                                        isScrubbing = true
                                        pressedTabIndex = -1
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    if (moved) {
                                        change.consume()
                                        scrubFingerX = x
                                        val hovered = findTabAtX(x)
                                        if (hovered != scrubHoveredIndex) {
                                            scrubHoveredIndex = hovered
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.CenterStart
                ) {
                    // Floating gliding & magnifying selector pill (tracks finger on scrub, snaps cleanly on tap/release)
                    if (indicatorW > 1f) {
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(indicatorX.roundToInt(), 0) }
                                .width(with(density) { indicatorW.toDp() })
                                .fillMaxHeight()
                                .graphicsLayer {
                                    scaleX = selectorScaleX
                                    scaleY = selectorScaleY
                                }
                                .shadow(
                                    elevation = if (isScrubbing) 8.dp else 0.dp,
                                    shape = CircleShape,
                                    ambientColor = MaterialTheme.colorScheme.primary,
                                    spotColor = MaterialTheme.colorScheme.primary
                                )
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .selectableGroup()
                            .animateContentSize(
                                animationSpec = spring(
                                    dampingRatio = 0.80f,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        destinations.forEachIndexed { index, destination ->
                            val selected = index == activeVisualIndex
                            val tabPressed = pressedTabIndex == index

                            val activeFg by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                animationSpec = spring(
                                    dampingRatio = 0.82f,
                                    stiffness = Spring.StiffnessMediumLow
                                ),
                                label = "adns_tab_fg_$index"
                            )
                            val itemPadH by animateDpAsState(
                                targetValue = if (selected) 16.dp else 13.dp,
                                animationSpec = spring(
                                    dampingRatio = 0.82f,
                                    stiffness = Spring.StiffnessMediumLow
                                ),
                                label = "adns_tab_pad_$index"
                            )
                            val iconScale by animateFloatAsState(
                                targetValue = when {
                                    selected && isScrubbing -> 1.18f
                                    selected -> 1.10f
                                    else -> 1.0f
                                },
                                animationSpec = spring(
                                    dampingRatio = 0.68f,
                                    stiffness = Spring.StiffnessMediumLow
                                ),
                                label = "adns_icon_bounce_$index"
                            )
                            val pressScale by animateFloatAsState(
                                targetValue = if (tabPressed) 0.92f else 1f,
                                animationSpec = spring(
                                    dampingRatio = 0.78f,
                                    stiffness = Spring.StiffnessHigh
                                ),
                                label = "adns_press_$index"
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .onGloballyPositioned { coords ->
                                        tabBounds[index] = coords.positionInParent().x to coords.size.width.toFloat()
                                    }
                                    .graphicsLayer {
                                        scaleX = pressScale
                                        scaleY = pressScale
                                    }
                                    .clip(CircleShape)
                                    .padding(horizontal = itemPadH),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = destination.icon,
                                        contentDescription = destination.contentDescription,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .graphicsLayer {
                                                scaleX = iconScale
                                                scaleY = iconScale
                                            },
                                        tint = activeFg
                                    )
                                    AnimatedVisibility(
                                        visible = selected,
                                        enter = expandHorizontally(
                                            animationSpec = spring(
                                                dampingRatio = 0.78f,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        ) + fadeIn(tween(140)),
                                        exit = shrinkHorizontally(
                                            animationSpec = spring(
                                                dampingRatio = 0.85f,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        ) + fadeOut(tween(90))
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = destination.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = activeFg,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showFab,
                enter = expandHorizontally(sizeSpatial) + fadeIn(fastEffects) + scaleIn(fastSpatial, initialScale = 0.82f),
                exit = shrinkHorizontally(sizeSpatial) + fadeOut(fastEffects) + scaleOut(fastSpatial, targetScale = 0.82f)
            ) {
                Surface(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onFabClick()
                    },
                    interactionSource = fabInteraction,
                    shape = RoundedCornerShape(fabCorner),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    tonalElevation = 4.dp,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .size(56.dp)
                        .graphicsLayer {
                            scaleX = fabScale
                            scaleY = fabScale
                        }
                        .semantics { contentDescription = fabLabel }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = fabIcon,
                            transitionSpec = {
                                (fadeIn(fastEffects) + scaleIn(fastSpatial, initialScale = 0.75f)) togetherWith
                                    (fadeOut(fastEffects) + scaleOut(fastSpatial, targetScale = 0.75f))
                            },
                            label = "dock_fab_icon"
                        ) { icon ->
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Material 3 Expressive tactile pill toggle group with spring press-squash & corner-radius morphing.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveToggleGroup(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabledIndices: Set<Int>? = null,
    compact: Boolean = false
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, label ->
            val enabled = enabledIndices == null || index in enabledIndices
            val selected = (index == selectedIndex) && enabled
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()

            val pressScale by animateFloatAsState(
                targetValue = if (pressed && enabled) 0.94f else 1f,
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "toggle_press_$index"
            )
            val containerColor by animateColorAsState(
                targetValue = when {
                    !enabled -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
                    selected -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "toggle_bg_$index"
            )
            val contentColor by animateColorAsState(
                targetValue = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    selected -> MaterialTheme.colorScheme.onPrimary
                    else -> MaterialTheme.colorScheme.onSurface
                },
                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "toggle_fg_$index"
            )
            val cornerRadius by animateDpAsState(
                targetValue = when {
                    pressed && enabled -> 10.dp
                    selected -> if (compact) 12.dp else 14.dp
                    else -> 24.dp
                },
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "toggle_radius_$index"
            )

            Surface(
                color = containerColor,
                contentColor = contentColor,
                shape = RoundedCornerShape(cornerRadius),
                modifier = Modifier
                    .then(if (compact) Modifier else Modifier.weight(1f))
                    .height(if (compact) 38.dp else 44.dp)
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .clip(RoundedCornerShape(cornerRadius))
                    .selectable(
                        selected = selected,
                        enabled = enabled,
                        interactionSource = interaction,
                        indication = null,
                        role = Role.RadioButton,
                        onClick = {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(index)
                            }
                        }
                    )
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = if (compact) 14.dp else 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

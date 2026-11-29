package dev.squignative.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import kotlin.math.roundToInt

@Immutable
data class MorphNavDestination(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val contentDescription: String = label
)

/**
 * Pixel Android 16 Widgets-style Floating Navigation Dock with a SINGLE gliding pill indicator
 * that smoothly springs horizontally between destinations (zero blinking/clunky fade-swap).
 */
@Composable
fun FloatingMorphingNavigationDock(
    destinations: List<MorphNavDestination>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    isFabCollapsed: Boolean = false,
    fabLabel: String = "Add curve",
    fabIcon: ImageVector = Icons.Rounded.Add,
    onFabClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    require(destinations.size in 2..3) { "FloatingMorphingNavigationDock supports 2 to 3 primary destinations." }
    val motion = LocalMotionSpec.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    val dockScale by animateFloatAsState(
        targetValue = if (isFabCollapsed) 0.96f else 1f,
        animationSpec = motion.spatial,
        label = "dock_scroll_scale"
    )
    val bg = MaterialTheme.colorScheme.background

    // Measured (leftPx, widthPx) of each tab inside the inner Row for silky gliding indicator
    val tabBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val targetBounds = tabBounds[selectedIndex]
    val indicatorX by animateFloatAsState(
        targetValue = targetBounds?.first ?: 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 540f),
        label = "sliding_pill_x"
    )
    val indicatorW by animateFloatAsState(
        targetValue = targetBounds?.second ?: 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 540f),
        label = "sliding_pill_w"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.00f to Color.Transparent,
                        0.28f to bg.copy(alpha = 0.42f),
                        0.60f to bg.copy(alpha = 0.86f),
                        1.00f to bg
                    )
                )
            )
    ) {
        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AppSpacing.lg, vertical = 10.dp)
                .graphicsLayer {
                    scaleX = dockScale
                    scaleY = dockScale
                },
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = CircleShape,
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .height(60.dp)
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 5.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    // Single shared gliding indicator pill behind the tabs (Pixel Widgets style)
                    if (indicatorW > 1f) {
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(indicatorX.roundToInt(), 0) }
                                .width(with(density) { indicatorW.toDp() })
                                .height(50.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer)
                        )
                    }

                    Row(
                        modifier = Modifier.selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        destinations.forEachIndexed { index, destination ->
                            val selected = index == selectedIndex
                            ExpressiveDockTabItem(
                                destination = destination,
                                selected = selected,
                                onClick = {
                                    if (!selected) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectIndex(index)
                                    }
                                },
                                modifier = Modifier
                                    .onGloballyPositioned { coords ->
                                        tabBounds[index] = coords.positionInParent().x to coords.size.width.toFloat()
                                    }
                                    .animateContentSize(
                                        spring(dampingRatio = 0.82f, stiffness = 540f)
                                    )
                            )
                        }
                    }
                }
            }

            FloatingActionButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onFabClick()
                },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(
                    defaultElevation = 4.dp,
                    pressedElevation = 6.dp
                ),
                modifier = Modifier
                    .size(60.dp)
                    .semantics { contentDescription = fabLabel }
            ) {
                AnimatedContent(
                    targetState = fabIcon,
                    transitionSpec = { fadeIn(tween(100)) togetherWith fadeOut(tween(80)) },
                    label = "dock_fab_icon"
                ) { icon ->
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(25.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpressiveDockTabItem(
    destination: MorphNavDestination,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 700f),
        label = "tab_fg"
    )

    Box(
        modifier = modifier
            .height(50.dp)
            .widthIn(min = 66.dp)
            .clip(CircleShape)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab
            )
            .padding(horizontal = if (selected) 16.dp else 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            AnimatedVisibility(
                visible = selected,
                enter = expandHorizontally(spring<IntSize>(dampingRatio = 0.82f, stiffness = 540f)) + fadeIn(tween(110)),
                exit = shrinkHorizontally(spring<IntSize>(dampingRatio = 0.85f, stiffness = 620f)) + fadeOut(tween(80))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = destination.icon,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                }
            }
            Text(
                text = destination.label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = fg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Material 3 Expressive borderless pill toggle group modeled after the Android 16 Photo Picker
 * ("Photos | Collections") and M3E Connected Button Group ("Android | Web"):
 * - Zero 1dp outline strokes or vertical dividers
 * - Clean gap between segments
 * - Selected segment fills with primary/onPrimary and morphs corner radius smoothly
 * - Unselected segment sits on a soft tonal surfaceContainerHigh surface
 */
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
            val selected = index == selectedIndex
            val enabled = enabledIndices == null || index in enabledIndices
            val containerColor by animateColorAsState(
                targetValue = when {
                    selected -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 700f),
                label = "toggle_bg_$index"
            )
            val contentColor by animateColorAsState(
                targetValue = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    selected -> MaterialTheme.colorScheme.onPrimary
                    else -> MaterialTheme.colorScheme.onSurface
                },
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 700f),
                label = "toggle_fg_$index"
            )
            val cornerRadius by animateDpAsState(
                targetValue = if (selected) (if (compact) 12.dp else 14.dp) else 24.dp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 600f),
                label = "toggle_radius_$index"
            )

            Surface(
                color = containerColor,
                contentColor = contentColor,
                shape = RoundedCornerShape(cornerRadius),
                modifier = Modifier
                    .then(if (compact) Modifier else Modifier.weight(1f))
                    .height(if (compact) 38.dp else 44.dp)
                    .clip(RoundedCornerShape(cornerRadius))
                    .selectable(
                        selected = selected,
                        enabled = enabled,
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

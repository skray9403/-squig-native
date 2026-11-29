package dev.squignative.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

@Immutable
data class MorphNavDestination(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val contentDescription: String = label
)

/**
 * Instant-response Material 3 Expressive Floating Navigation Dock + Detached Circular FAB.
 * - Zero drag-gesture touch-slop delay: taps dispatch on the immediate frame
 * - Soft feathered vertical fade above the dock removes any sharp cutout edge
 * - Pure tonal elevation (surfaceContainerHigh), zero harsh outline borders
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

    val dockScale by animateFloatAsState(
        targetValue = if (isFabCollapsed) 0.96f else 1f,
        animationSpec = motion.spatial,
        label = "dock_scroll_scale"
    )
    val bg = MaterialTheme.colorScheme.background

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
        // Feathered lead-in zone above the floating dock so scrolling content fades softly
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
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = CircleShape,
                tonalElevation = 3.dp,
                shadowElevation = 3.dp,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .height(60.dp)
            ) {
                Row(
                    modifier = Modifier
                        .selectableGroup()
                        .padding(horizontal = 5.dp, vertical = 5.dp),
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
                            modifier = Modifier.animateContentSize(
                                spring(dampingRatio = 0.86f, stiffness = 1200f)
                            )
                        )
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
                    defaultElevation = 3.dp,
                    pressedElevation = 5.dp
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
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 1400f),
        label = "tab_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 1400f),
        label = "tab_fg"
    )

    Box(
        modifier = modifier
            .height(50.dp)
            .widthIn(min = 66.dp)
            .clip(CircleShape)
            .background(bg)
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
                enter = expandHorizontally(spring<IntSize>(dampingRatio = 0.88f, stiffness = 1400f)) + fadeIn(tween(90)),
                exit = shrinkHorizontally(spring<IntSize>(dampingRatio = 0.90f, stiffness = 1400f)) + fadeOut(tween(70))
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

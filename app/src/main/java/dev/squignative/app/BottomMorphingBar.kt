package dev.squignative.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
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
 * Material 3 Expressive Floating Navigation Capsule + Detached Circular Action FAB
 * modeled after Google Photos and Google Messages Android 16 navigation chrome:
 * - Active tab displays an inner primaryContainer pill with icon + horizontal label
 * - Inactive tabs display crisp text labels with full 48dp+ touch targets and Role.Tab semantics
 * - Detached 64dp circular FloatingActionButton binds strictly to MaterialTheme.colorScheme
 * - Compact scroll state proportionally scales the dock (zero-sum morph) without hiding labels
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
    var drag by remember { mutableFloatStateOf(0f) }

    val dockScale by animateFloatAsState(
        targetValue = if (isFabCollapsed) 0.94f else 1f,
        animationSpec = motion.spatial,
        label = "dock_scroll_scale"
    )

    val scrimColor = MaterialTheme.colorScheme.background
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, scrimColor.copy(alpha = 0.88f), scrimColor)
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .graphicsLayer {
                scaleX = dockScale
                scaleY = dockScale
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = CircleShape,
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .weight(1f, fill = false)
                .height(64.dp)
                .pointerInput(destinations.size, selectedIndex) {
                    val threshold = 32.dp.toPx()
                    var triggered = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            drag = 0f
                            triggered = false
                        },
                        onDragEnd = {
                            drag = 0f
                            triggered = false
                        },
                        onDragCancel = {
                            drag = 0f
                            triggered = false
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            if (triggered) return@detectHorizontalDragGestures
                            drag += amount
                            if (drag <= -threshold && selectedIndex < destinations.lastIndex) {
                                triggered = true
                                drag = 0f
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectIndex(selectedIndex + 1)
                            } else if (drag >= threshold && selectedIndex > 0) {
                                triggered = true
                                drag = 0f
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectIndex(selectedIndex - 1)
                            }
                        }
                    )
                }
        ) {
            Row(
                modifier = Modifier
                    .selectableGroup()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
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
                            spring(dampingRatio = 0.80f, stiffness = 450f)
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
                defaultElevation = 4.dp,
                pressedElevation = 6.dp
            ),
            modifier = Modifier
                .size(64.dp)
                .semantics { contentDescription = fabLabel }
        ) {
            AnimatedContent(
                targetState = fabIcon,
                transitionSpec = { fadeIn(motion.micro) togetherWith fadeOut(motion.micro) },
                label = "dock_fab_icon"
            ) { icon ->
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp)
                )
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
    val motion = LocalMotionSpec.current
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 450f),
        label = "tab_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 900f),
        label = "tab_fg"
    )

    Box(
        modifier = modifier
            .height(52.dp)
            .widthIn(min = 68.dp)
            .clip(CircleShape)
            .background(bg)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab
            )
            .padding(horizontal = if (selected) 18.dp else 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            AnimatedVisibility(
                visible = selected,
                enter = expandHorizontally(spring<IntSize>(dampingRatio = 0.80f, stiffness = 450f)) + fadeIn(motion.micro),
                exit = shrinkHorizontally(spring<IntSize>(dampingRatio = 0.88f, stiffness = 650f)) + fadeOut(motion.micro)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = destination.icon,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(7.dp))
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

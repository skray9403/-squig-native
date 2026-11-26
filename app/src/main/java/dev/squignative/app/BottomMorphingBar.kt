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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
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

@Composable
fun FloatingMorphingNavigationDock(
    destinations: List<MorphNavDestination>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    isFabCollapsed: Boolean = false,
    fabLabel: String = "Import",
    fabIcon: ImageVector = Icons.Outlined.Add,
    onFabClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    require(destinations.size in 2..3) { "FloatingMorphingNavigationDock supports 2 to 3 primary destinations." }
    val motion = LocalMotionSpec.current
    val haptics = LocalHapticFeedback.current
    var drag by remember { mutableFloatStateOf(0f) }
    var pressed by remember { mutableStateOf(false) }
    val radius by animateFloatAsState(if (isFabCollapsed) 30f else 20f, motion.spatial, label = "fab_radius")
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else if (isFabCollapsed) 0.96f else 1f,
        animationSpec = motion.micro,
        label = "fab_scale"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = CircleShape,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .height(60.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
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
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                destinations.forEachIndexed { i, d ->
                    val selected = i == selectedIndex
                    MorphNavTabItem(
                        destination = d,
                        selected = selected,
                        onClick = {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectIndex(i)
                            }
                        },
                        modifier = Modifier
                            .animateContentSize(spring(dampingRatio = 0.76f, stiffness = 420f))
                    )
                }
            }
        }

        val shape = RoundedCornerShape(radius.dp)
        Box(
            modifier = Modifier
                .height(60.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(shape)
                .background(DeepNavy)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                .animateContentSize(spring(dampingRatio = 0.76f, stiffness = 420f))
                .pointerInput(onFabClick) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            tryAwaitRelease()
                            pressed = false
                        },
                        onTap = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onFabClick()
                        }
                    )
                }
                .padding(horizontal = if (isFabCollapsed) 18.dp else 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                AnimatedContent(
                    targetState = fabIcon,
                    transitionSpec = { fadeIn(motion.micro) togetherWith fadeOut(motion.micro) },
                    label = "fab_icon"
                ) { icon ->
                    Icon(icon, fabLabel, tint = PureWhite, modifier = Modifier.size(22.dp))
                }
                AnimatedVisibility(
                    visible = !isFabCollapsed,
                    enter = expandHorizontally(spring<IntSize>(dampingRatio = 0.76f, stiffness = 420f)) + fadeIn(motion.micro),
                    exit = shrinkHorizontally(spring<IntSize>(dampingRatio = 0.88f, stiffness = 650f)) + fadeOut(motion.micro)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = fabLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = WarmOffWhite,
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

@Composable
private fun MorphNavTabItem(
    destination: MorphNavDestination,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = LocalMotionSpec.current
    val bg by animateColorAsState(
        targetValue = if (selected) DeepNavy else Color.Transparent,
        animationSpec = spring(dampingRatio = 0.64f, stiffness = 320f),
        label = "nav_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) PureWhite else MaterialTheme.colorScheme.onSurface,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 900f),
        label = "nav_fg"
    )
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = if (selected) 14.dp else 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(destination.icon, destination.contentDescription, tint = fg, modifier = Modifier.size(22.dp))
            AnimatedVisibility(
                visible = selected,
                enter = expandHorizontally(spring(dampingRatio = 0.76f, stiffness = 420f)) + fadeIn(motion.micro),
                exit = shrinkHorizontally(spring(dampingRatio = 0.88f, stiffness = 650f)) + fadeOut(motion.micro)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = destination.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

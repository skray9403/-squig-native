package dev.squignative.app

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

private data class SmoothingPreset(val label: String, val shortLabel: String, val amount: Float)

private val SmoothingPresets = listOf(
    SmoothingPreset("Off", "Off", 0f),
    SmoothingPreset("1/24 oct", "1/24", 0.004f),
    SmoothingPreset("1/12 oct", "1/12", 0.094f),
    SmoothingPreset("1/6 oct", "1/6", 0.275f),
    SmoothingPreset("1/3 oct", "1/3", 0.638f)
)

private val OCTAVE_LANDMARKS = doubleArrayOf(
    31.5, 63.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0
)

private const val MORPH_GRID_SIZE = 128

private val MORPH_LOG_FREQS: DoubleArray = DoubleArray(MORPH_GRID_SIZE) { i ->
    20.0 * exp(i.toDouble() / (MORPH_GRID_SIZE - 1) * ln(20000.0 / 20.0))
}

private fun resampleOnMorphGrid(points: List<ResponsePoint>): FloatArray {
    if (points.isEmpty()) return FloatArray(MORPH_GRID_SIZE) { 0f }
    return FloatArray(MORPH_GRID_SIZE) { i ->
        CurveMath.interpolate(points, MORPH_LOG_FREQS[i]).toFloat()
    }
}

private class MorphCurveState(
    var fromDb: FloatArray,
    var toDb: FloatArray,
    var color: Color,
    var isTarget: Boolean,
    val morphProgress: Animatable<Float, *> = Animatable(1f),
    val alpha: Animatable<Float, *> = Animatable(0f)
) {
    fun currentDbArray(): FloatArray {
        val t = morphProgress.value.coerceIn(0f, 1f)
        return FloatArray(MORPH_GRID_SIZE) { i ->
            fromDb[i] + (toDb[i] - fromDb[i]) * t
        }
    }
}

private fun nearestSmoothingPreset(amount: Float): SmoothingPreset =
    SmoothingPresets.minByOrNull { abs(it.amount - amount) } ?: SmoothingPresets[2]

@Composable
fun GraphScreen(
    curves: List<ResponseCurve>,
    enabledSourceIds: List<String> = SquigCatalogSources.defaultBrowsableIds,
    smoothing: Float,
    onSmoothingChange: (Float) -> Unit,
    normalized: Boolean,
    onNormalizedChange: (Boolean) -> Unit,
    onCurveChange: (ResponseCurve) -> Unit,
    onDelete: (ResponseCurve) -> Unit,
    onQuickAddCurve: (ResponseCurve) -> Unit = {},
    onAddCurve: () -> Unit,
    bottomPadding: Dp = 96.dp,
    onFabCollapseChange: (Boolean) -> Unit = {}
) {
    val scrollState = rememberScrollState()
    val thresholdPx = with(LocalDensity.current) { MotionTokens.FabCollapseScrollThreshold.toPx() }
    LaunchedEffect(scrollState.value) {
        onFabCollapseChange(scrollState.value > thresholdPx)
    }

    val curvePalette = LocalCurvePalette.current
    val curveColorMap = remember(curves, curvePalette) {
        var mIdx = 0
        curves.associate { c ->
            c.id to if (c.kind == CurveKind.TARGET) curvePalette.target
            else curvePalette.measurements[mIdx++ % curvePalette.measurements.size]
        }
    }
    var smoothingMenuOpen by remember { mutableStateOf(false) }
    val activeSmoothing = remember(smoothing) { nearestSmoothingPreset(smoothing) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero chart immediately at the top of the screen
        ResponseChart(
            curves = curves.filter { it.visible },
            smoothing = smoothing,
            normalized = normalized,
            chartHeight = 236.dp,
            colorMap = curveColorMap,
            headerLabel = if (normalized) "500 Hz normalized · Drag to inspect" else "Raw SPL · Drag to inspect"
        )

        // Connected M3 Expressive button groups for Normalization & Smoothing
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Norm",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(46.dp)
                )
                ExpressiveConnectedButtonGroup(
                    options = listOf("500 Hz", "Raw SPL"),
                    selectedIndex = if (normalized) 0 else 1,
                    onSelect = { idx -> onNormalizedChange(idx == 0) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Smooth",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(46.dp)
                )
                ExpressiveConnectedButtonGroup(
                    options = SmoothingPresets.map { it.shortLabel },
                    selectedIndex = SmoothingPresets.indexOf(activeSmoothing).coerceAtLeast(0),
                    onSelect = { idx -> onSmoothingChange(SmoothingPresets[idx].amount) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Inline Search bar (local downloaded curves + Online toggle right from Graph)
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var graphSearch by remember { mutableStateOf("") }
        var searchOnline by remember { mutableStateOf(false) }
        var onlineLoading by remember { mutableStateOf(false) }
        var onlineResults by remember { mutableStateOf<List<Pair<SquigCatalogSource, SquigCatalogEntry>>>(emptyList()) }
        var quickAddingKey by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(searchOnline, graphSearch, enabledSourceIds) {
            if (!searchOnline || graphSearch.trim().length < 2) {
                onlineResults = emptyList()
                return@LaunchedEffect
            }
            if (CatalogSearchMatcher.tokenize(graphSearch).isEmpty()) return@LaunchedEffect
            onlineLoading = true
            val sources = enabledSourceIds.mapNotNull { SquigCatalogSources.byId(it) }.filter { it.canBrowse }
            onlineResults = withContext(Dispatchers.IO) {
                coroutineScope {
                    sources.mapIndexed { prio, src ->
                        async {
                            val list = SquigCatalogRepository.loadCachedCatalogue(context, src).ifEmpty {
                                runCatching { SquigCatalogRepository.refreshCatalogue(context, src) }.getOrDefault(emptyList())
                            }
                            list.asSequence()
                                .mapNotNull { e ->
                                    val score = CatalogSearchMatcher.scoreMatch(graphSearch, "${e.brand} ${e.model}")
                                        ?: CatalogSearchMatcher.scoreMatch(graphSearch, "${e.brand} ${e.model} ${src.name}")?.plus(15)
                                    if (score != null) Triple(score, prio, src to e) else null
                                }
                                .sortedBy { it.first }
                                .take(8)
                                .toList()
                        }
                    }.awaitAll().flatten()
                        .sortedWith(compareBy<Triple<Int, Int, Pair<SquigCatalogSource, SquigCatalogEntry>>> { it.first }.thenBy { it.second })
                        .map { it.third }
                        .take(20)
                }
            }
            onlineLoading = false
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                value = graphSearch,
                onValueChange = { graphSearch = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                shape = CircleShape,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = if (graphSearch.isNotEmpty()) {
                    {
                        IconButton(onClick = { graphSearch = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                } else null,
                placeholder = { Text(if (searchOnline) "Search online…" else "Search curves") },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                )
            )
            FilterChip(
                selected = searchOnline,
                onClick = { searchOnline = !searchOnline },
                shape = CircleShape,
                border = null,
                leadingIcon = { Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Online") },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }

        if (searchOnline && onlineLoading) {
            ExpressiveLoadingBar(label = "Searching online…")
        }

        if (searchOnline && onlineResults.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                onlineResults.forEachIndexed { idx, (src, entry) ->
                    val key = "${src.id}|${entry.fileName}"
                    Surface(
                        shape = groupedItemShape(idx, onlineResults.size),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${entry.brand} ${entry.model}".trim(),
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    src.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            FilledTonalButton(
                                enabled = quickAddingKey == null,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                onClick = {
                                    quickAddingKey = key
                                    scope.launch {
                                        runCatching {
                                            val loaded = withContext(Dispatchers.IO) {
                                                SquigCatalogRepository.loadMeasurement(context, src, entry)
                                            }
                                            loaded.forEach(onQuickAddCurve)
                                        }
                                        quickAddingKey = null
                                    }
                                }
                            ) { Text(if (quickAddingKey == key) "…" else "+ Add") }
                        }
                    }
                }
            }
        }

        val displayedCurves = remember(curves, graphSearch, searchOnline) {
            if (searchOnline || graphSearch.isBlank()) curves
            else {
                val tokens = graphSearch.lowercase().trim().split(" ").filter { it.isNotBlank() }
                curves.filter { c ->
                    val hay = "${c.name} ${c.source}".lowercase()
                    tokens.all { hay.contains(it) }
                }
            }
        }

        // Active curves header + Master Select all / Deselect all button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val selectedCount = curves.count { it.visible }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Curves (",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OdometerText(
                    text = "$selectedCount/${curves.size}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = ")",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (displayedCurves.isNotEmpty()) {
                val allSelected = displayedCurves.all { it.visible }
                TextButton(
                    onClick = {
                        val next = !allSelected
                        displayedCurves.forEach { onCurveChange(it.copy(visible = next)) }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(if (allSelected) "Deselect all" else "Select all")
                }
            }
        }

        if (curves.isEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "No curves in your graph yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Browse 19 online measurement databases or import a local TXT/CSV file.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(onClick = onAddCurve) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add your first curve")
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                displayedCurves.forEachIndexed { index, curve ->
                    val accent = curveColorMap[curve.id] ?: curvePalette.colorFor(curve)
                    CurveListRow(
                        curve = curve,
                        accentColor = accent,
                        shape = groupedItemShape(index, displayedCurves.size),
                        onCurveChange = onCurveChange,
                        onDelete = { onDelete(curve) }
                    )
                }
            }
        }

        // Clear space for floating bottom dock
        Spacer(Modifier.height(bottomPadding + 16.dp))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CurveListRow(
    curve: ResponseCurve,
    accentColor: Color,
    shape: androidx.compose.ui.graphics.Shape,
    onCurveChange: (ResponseCurve) -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val rowInteraction = remember { MutableInteractionSource() }

    Surface(
        onClick = { onCurveChange(curve.copy(visible = !curve.visible)) },
        interactionSource = rowInteraction,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .expressivePress(rowInteraction, pressedScale = 0.97f)
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = curve.visible,
                onCheckedChange = { onCurveChange(curve.copy(visible = it)) }
            )
            Canvas(Modifier.size(10.dp)) {
                if (curve.kind == CurveKind.TARGET) {
                    drawCircle(
                        color = accentColor,
                        style = Stroke(width = 2.4.dp.toPx())
                    )
                } else {
                    drawCircle(accentColor)
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val channelTag = when {
                    curve.name.endsWith(" · L") -> "L"
                    curve.name.endsWith(" · R") -> "R"
                    else -> null
                }
                val displayName = if (channelTag != null) curve.name.dropLast(4) else curve.name
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (curve.hasStereoChannels) {
                        Surface(
                            onClick = { onCurveChange(curve.copy(channelMode = curve.channelMode.next())) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = curve.channelMode.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    } else if (channelTag != null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = channelTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                val cleanSource = curve.source
                    .removePrefix("Target · ")
                    .removePrefix("Measurement · ")
                    .substringBefore(" · data/")
                val subtitle = buildString {
                    append(if (curve.kind == CurveKind.TARGET) "Target" else "Measurement")
                    if (cleanSource.isNotBlank()) {
                        append(" · ")
                        append(cleanSource)
                    }
                    if (curve.synthetic) append(" · Demo")
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Curve options for ${curve.name}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(if (curve.visible) "Hide curve" else "Show curve") },
                        onClick = {
                            menuOpen = false
                            onCurveChange(curve.copy(visible = !curve.visible))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Remove", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ResponseChart(
    curves: List<ResponseCurve>,
    smoothing: Float,
    normalized: Boolean,
    chartHeight: Dp = 220.dp,
    colorMap: Map<String, Color>? = null,
    headerLabel: String? = null,
    badgeLabel: String? = null,
    badgeIsTertiary: Boolean = false,
    onBadgeClick: (() -> Unit)? = null,
    postEqPoints: List<ResponsePoint>? = null,
    interactive: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    val curvePalette = LocalCurvePalette.current
    val haptics = LocalHapticFeedback.current
    var inspectFreqHz by remember { mutableStateOf<Double?>(null) }
    var lastOctaveBucket by remember { mutableIntStateOf(-1) }

    val processedCurves = remember(curves, smoothing, normalized, curvePalette, colorMap) {
        var mIdx = 0
        curves.map { curve ->
            val raw = if (normalized) CurveMath.normalizeAt(curve.activePoints) else curve.activePoints
            val smoothed = CurveMath.smooth(raw, smoothing)
            val color = colorMap?.get(curve.id) ?: if (curve.kind == CurveKind.TARGET) {
                curvePalette.target
            } else {
                curvePalette.measurements[mIdx++ % curvePalette.measurements.size]
            }
            Triple(curve, smoothed, color)
        }
    }

    val processedPostEq = remember(postEqPoints, smoothing, normalized) {
        postEqPoints?.let { pts ->
            val raw = if (normalized) CurveMath.normalizeAt(pts) else pts
            CurveMath.smooth(raw, smoothing)
        }
    }

    // Fluid curve fade & morph state per curve ID
    val morphCurves = remember { mutableStateMapOf<String, MorphCurveState>() }
    val morphSpatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val morphEffectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    LaunchedEffect(processedCurves) {
        val activeIds = processedCurves.map { it.first.id }.toSet()
        // Update or add active curves
        processedCurves.forEach { (curve, pts, color) ->
            val sampled = resampleOnMorphGrid(pts)
            val existing = morphCurves[curve.id]
            if (existing == null) {
                val created = MorphCurveState(
                    fromDb = sampled,
                    toDb = sampled,
                    color = color,
                    isTarget = curve.kind == CurveKind.TARGET
                )
                morphCurves[curve.id] = created
                launch { created.alpha.animateTo(1f, morphEffectsSpec) }
            } else {
                existing.color = color
                existing.isTarget = curve.kind == CurveKind.TARGET
                val current = existing.currentDbArray()
                existing.fromDb = current
                existing.toDb = sampled
                launch {
                    existing.morphProgress.snapTo(0f)
                    existing.morphProgress.animateTo(1f, morphSpatialSpec)
                }
                launch {
                    if (existing.alpha.targetValue < 1f) {
                        existing.alpha.animateTo(1f, morphEffectsSpec)
                    }
                }
            }
        }
        // Fade out removed curves gracefully
        val removedIds = morphCurves.keys.filter { it !in activeIds }
        removedIds.forEach { id ->
            val state = morphCurves[id] ?: return@forEach
            launch {
                state.alpha.animateTo(0f, morphEffectsSpec)
                if (id !in processedCurves.map { it.first.id }) {
                    morphCurves.remove(id)
                }
            }
        }
    }

    // Fluid fade & morph for optional predicted Post-EQ curve
    var postEqMorph by remember { mutableStateOf<MorphCurveState?>(null) }
    LaunchedEffect(processedPostEq) {
        val pts = processedPostEq
        if (pts == null || pts.size < 2) {
            postEqMorph?.let { st ->
                launch {
                    st.alpha.animateTo(0f, morphEffectsSpec)
                    if (processedPostEq == null) postEqMorph = null
                }
            }
        } else {
            val sampled = resampleOnMorphGrid(pts)
            val existing = postEqMorph
            if (existing == null) {
                val created = MorphCurveState(
                    fromDb = sampled,
                    toDb = sampled,
                    color = curvePalette.postEq,
                    isTarget = false
                )
                postEqMorph = created
                launch { created.alpha.animateTo(1f, morphEffectsSpec) }
            } else {
                existing.fromDb = existing.currentDbArray()
                existing.toDb = sampled
                launch {
                    existing.morphProgress.snapTo(0f)
                    existing.morphProgress.animateTo(1f, morphSpatialSpec)
                }
                launch {
                    if (existing.alpha.targetValue < 1f) {
                        existing.alpha.animateTo(1f, morphEffectsSpec)
                    }
                }
            }
        }
    }

    // Auto-center Y-axis when normalization is disabled so raw SPL curves (~70-100 dB) never clip
    val targetCenterDb = remember(processedCurves, normalized) {
        if (normalized || processedCurves.isEmpty()) {
            0.0
        } else {
            val midSamples = processedCurves.map { (_, pts, _) -> CurveMath.interpolate(pts, 500.0) }
            (midSamples.average() / 5.0).roundToInt() * 5.0
        }
    }
    val animatedCenterDb by animateFloatAsState(
        targetValue = targetCenterDb.toFloat(),
        animationSpec = morphSpatialSpec,
        label = "chart_center_db"
    )
    val centerDb = animatedCenterDb.toDouble()
    val minDb = centerDb - 15.0
    val maxDb = centerDb + 15.0

    val accessibilitySummary = remember(processedCurves, inspectFreqHz, normalized) {
        if (processedCurves.isEmpty()) {
            "Frequency response chart. No visible curves."
        } else {
            val names = processedCurves.joinToString(", ") { it.first.name }
            val cursor = inspectFreqHz?.let { f ->
                val fLabel = if (f >= 1000.0) String.format(Locale.US, "%.2f kilohertz", f / 1000.0)
                else String.format(Locale.US, "%.0f hertz", f)
                " Inspecting at $fLabel."
            } ?: ""
            "Frequency response chart showing $names from 20 hertz to 20 kilohertz.${cursor}"
        }
    }

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = accessibilitySummary }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top readout / badge bar
            val activeReadout = inspectFreqHz?.let { f ->
                val fLabel = if (f >= 1000.0) String.format(Locale.US, "%.2f kHz", f / 1000.0)
                else String.format(Locale.US, "%.0f Hz", f)
                val vals = processedCurves.take(2).joinToString(" · ") { (c, pts, _) ->
                    val db = CurveMath.interpolate(pts, f)
                    "${c.name.substringBefore(" ·").take(14)} ${String.format(Locale.US, "%+.1f", db)}"
                }
                "$fLabel · $vals dB"
            } ?: headerLabel

            if (activeReadout != null || badgeLabel != null || inspectFreqHz != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val readoutText = activeReadout ?: "Tap or drag graph to inspect"
                    val hasNumericMetric = inspectFreqHz != null || readoutText.any { it.isDigit() }
                    if (hasNumericMetric) {
                        OdometerText(
                            text = readoutText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (inspectFreqHz != null) colors.primary else colors.onSurface,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                    } else {
                        Text(
                            text = readoutText,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                    }
                    if (inspectFreqHz != null) {
                        Surface(
                            onClick = { inspectFreqHz = null },
                            shape = CircleShape,
                            color = colors.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Clear",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onPrimaryContainer
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear cursor",
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    } else if (badgeLabel != null) {
                        val bg = if (badgeIsTertiary) colors.tertiaryContainer else colors.primaryContainer
                        val fg = if (badgeIsTertiary) colors.onTertiaryContainer else colors.onPrimaryContainer
                        if (onBadgeClick != null) {
                            Surface(onClick = onBadgeClick, shape = CircleShape, color = bg) {
                                OdometerText(
                                    text = badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = fg,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        } else {
                            Surface(shape = CircleShape, color = bg) {
                                OdometerText(
                                    text = badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = fg,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Plot row: Y-axis ticks + Canvas
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeight),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .width(34.dp)
                        .fillMaxHeight()
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    val yLabels = listOf(maxDb, centerDb, minDb).map { v ->
                        if (normalized) {
                            when {
                                v > 0.0 -> "+${v.toInt()}"
                                v < 0.0 -> "−${abs(v.toInt())}"
                                else -> "0"
                            }
                        } else {
                            "${v.toInt()}"
                        }
                    }
                    yLabels.forEach { label ->
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }
                }

                val canvasModifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .let { base ->
                        if (!interactive) base else base
                            .pointerInput(Unit) {
                                fun octaveBucketFor(freq: Double): Int {
                                    var bucket = 0
                                    for (i in OCTAVE_LANDMARKS.indices) {
                                        if (freq >= OCTAVE_LANDMARKS[i]) bucket = i + 1
                                    }
                                    return bucket
                                }
                                fun updateInspect(offsetX: Float, fireHaptic: Boolean) {
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val frac = (offsetX / w).coerceIn(0f, 1f)
                                    val freq = 20.0 * exp(frac * ln(20000.0 / 20.0))
                                    val bucket = octaveBucketFor(freq)
                                    if (fireHaptic && lastOctaveBucket != -1 && bucket != lastOctaveBucket) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    lastOctaveBucket = bucket
                                    inspectFreqHz = freq
                                }
                                detectTapGestures(
                                    onTap = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        updateInspect(it.x, fireHaptic = false)
                                    },
                                    onDoubleTap = {
                                        inspectFreqHz = null
                                        lastOctaveBucket = -1
                                    }
                                )
                            }
                            .pointerInput(Unit) {
                                fun octaveBucketFor(freq: Double): Int {
                                    var bucket = 0
                                    for (i in OCTAVE_LANDMARKS.indices) {
                                        if (freq >= OCTAVE_LANDMARKS[i]) bucket = i + 1
                                    }
                                    return bucket
                                }
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val frac = (offset.x / w).coerceIn(0f, 1f)
                                        val freq = 20.0 * exp(frac * ln(20000.0 / 20.0))
                                        lastOctaveBucket = octaveBucketFor(freq)
                                        inspectFreqHz = freq
                                    },
                                    onDragEnd = { lastOctaveBucket = -1 },
                                    onDragCancel = { lastOctaveBucket = -1 },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val frac = (change.position.x / w).coerceIn(0f, 1f)
                                        val freq = 20.0 * exp(frac * ln(20000.0 / 20.0))
                                        val bucket = octaveBucketFor(freq)
                                        if (lastOctaveBucket != -1 && bucket != lastOctaveBucket) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        lastOctaveBucket = bucket
                                        inspectFreqHz = freq
                                    }
                                )
                            }
                    }

                Canvas(modifier = canvasModifier) {
                    val left = 2.dp.toPx()
                    val right = size.width - 2.dp.toPx()
                    val top = 6.dp.toPx()
                    val bottom = size.height - 6.dp.toPx()
                    val width = (right - left).coerceAtLeast(1f)
                    val height = (bottom - top).coerceAtLeast(1f)

                    val xOf = { freq: Double ->
                        left + ((ln(freq.coerceIn(20.0, 20000.0)) - ln(20.0)) / (ln(20000.0) - ln(20.0))).toFloat() * width
                    }
                    val yOf = { db: Double ->
                        bottom - (((db.coerceIn(minDb, maxDb) - minDb) / (maxDb - minDb)).toFloat() * height)
                    }

                    // Horizontal gridlines
                    val gridSteps = listOf(maxDb, centerDb + 7.5, centerDb, centerDb - 7.5, minDb)
                    gridSteps.forEach { dbLevel ->
                        val isCenter = abs(dbLevel - centerDb) < 0.01
                        drawLine(
                            color = colors.outlineVariant.copy(alpha = if (isCenter) 0.95f else 0.55f),
                            start = Offset(left, yOf(dbLevel)),
                            end = Offset(right, yOf(dbLevel)),
                            strokeWidth = if (isCenter) 1.3.dp.toPx() else 0.8.dp.toPx()
                        )
                    }

                    // Logarithmic vertical gridlines matching the X-axis labels exactly
                    val gridFreqs = listOf(20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0, 20000.0)
                    gridFreqs.forEach { f ->
                        drawLine(
                            color = colors.outlineVariant.copy(alpha = 0.55f),
                            start = Offset(xOf(f), top),
                            end = Offset(xOf(f), bottom),
                            strokeWidth = 0.8.dp.toPx()
                        )
                    }

                    if (normalized) {
                        drawCircle(
                            color = colors.primary.copy(alpha = 0.65f),
                            radius = 3.dp.toPx(),
                            center = Offset(xOf(500.0), yOf(0.0))
                        )
                    }

                    // Draw fluidly morphing & fading measurements & targets (targets dashed for colorblind clarity)
                    val targetDash = PathEffect.dashPathEffect(floatArrayOf(14f, 9f), 0f)
                    morphCurves.values.forEach { state ->
                        val alpha = state.alpha.value.coerceIn(0f, 1f)
                        if (alpha > 0.01f) {
                            val t = state.morphProgress.value.coerceIn(0f, 1f)
                            val path = Path()
                            for (i in 0 until MORPH_GRID_SIZE) {
                                val db = state.fromDb[i] + (state.toDb[i] - state.fromDb[i]) * t
                                val px = xOf(MORPH_LOG_FREQS[i])
                                val py = yOf(db.toDouble())
                                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                            }
                            drawPath(
                                path = path,
                                color = state.color.copy(alpha = alpha),
                                style = Stroke(
                                    width = if (state.isTarget) 2.1.dp.toPx() else 2.5.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                    pathEffect = if (state.isTarget) targetDash else null
                                )
                            )
                        }
                    }

                    // Optional fluidly morphing Predicted Post-EQ curve overlay
                    postEqMorph?.let { state ->
                        val alpha = state.alpha.value.coerceIn(0f, 1f)
                        if (alpha > 0.01f) {
                            val t = state.morphProgress.value.coerceIn(0f, 1f)
                            val path = Path()
                            for (i in 0 until MORPH_GRID_SIZE) {
                                val db = state.fromDb[i] + (state.toDb[i] - state.fromDb[i]) * t
                                val px = xOf(MORPH_LOG_FREQS[i])
                                val py = yOf(db.toDouble())
                                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                            }
                            drawPath(
                                path = path,
                                color = curvePalette.postEq.copy(alpha = alpha),
                                style = Stroke(
                                    width = 2.4.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                    }

                    // Active frequency cursor
                    inspectFreqHz?.let { f ->
                        val ix = xOf(f)
                        drawLine(
                            color = colors.primary,
                            start = Offset(ix, top),
                            end = Offset(ix, bottom),
                            strokeWidth = 1.4.dp.toPx()
                        )
                        processedCurves.firstOrNull()?.let { (_, pts, _) ->
                            val iy = yOf(CurveMath.interpolate(pts, f))
                            drawCircle(colors.primaryContainer, radius = 6.dp.toPx(), center = Offset(ix, iy))
                            drawCircle(colors.primary, radius = 3.5.dp.toPx(), center = Offset(ix, iy))
                        }
                    }
                }
            }

            // True logarithmically positioned X-axis labels (aligned 1:1 with vertical gridlines)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 34.dp)
                    .height(16.dp)
            ) {
                val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
                val tickMarks = listOf(
                    20.0 to "20",
                    100.0 to "100",
                    500.0 to "500",
                    1000.0 to "1k",
                    5000.0 to "5k",
                    20000.0 to "20k"
                )
                tickMarks.forEach { (freq, label) ->
                    val frac = ((ln(freq) - ln(20.0)) / (ln(20000.0) - ln(20.0))).toFloat()
                    val xOffset = when (freq) {
                        20.0 -> 0
                        20000.0 -> (widthPx - with(LocalDensity.current) { 24.dp.toPx() }).roundToInt().coerceAtLeast(0)
                        else -> (frac * widthPx - with(LocalDensity.current) { 12.dp.toPx() }).roundToInt().coerceAtLeast(0)
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.offset { IntOffset(xOffset, 0) }
                    )
                }
            }
        }
    }
}

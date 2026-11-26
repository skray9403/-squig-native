package dev.squignative.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln

private val MeasurementPalette = listOf(
    Color(0xFF63A8FF),
    Color(0xFF61C7AB),
    Color(0xFFD88CFF),
    Color(0xFFE58A91)
)
private val TargetColor = Color(0xFFFFB45C)

@Composable
fun GraphScreen(
    curves: List<ResponseCurve>,
    status: String,
    smoothing: Float,
    onSmoothingChange: (Float) -> Unit,
    normalized: Boolean,
    onNormalizedChange: (Boolean) -> Unit,
    onImport: (Boolean) -> Unit,
    onCurveChange: (ResponseCurve) -> Unit,
    onDelete: (String) -> Unit,
    onFabCollapseChange: (Boolean) -> Unit = {},
    onBrowseCatalog: () -> Unit = {}
) {
    val scrollState = rememberScrollState()
    val thresholdPx = with(LocalDensity.current) { MotionTokens.FabCollapseScrollThreshold.toPx() }
    LaunchedEffect(scrollState.value) {
        onFabCollapseChange(scrollState.value > thresholdPx)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Frequency response", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Compare measurements against targets on a logarithmic 20 Hz–20 kHz axis.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { onImport(false) }, modifier = Modifier.weight(1f)) {
                Text("Import measurement")
            }
            OutlinedButton(onClick = { onImport(true) }, modifier = Modifier.weight(1f)) {
                Text("Import target")
            }
        }
        OutlinedButton(
            onClick = onBrowseCatalog,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Browse online measurement catalogue")
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ResponseChart(
                    curves = curves.filter { it.visible },
                    smoothing = smoothing,
                    normalized = normalized
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("500 Hz normalisation", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = normalized, onCheckedChange = onNormalizedChange)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Smoothing", style = MaterialTheme.typography.labelMedium)
                    Text(
                        String.format(Locale.US, "1/%.0f oct", 1.0 / CurveMath.sigmaOctaves(smoothing)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Slider(value = smoothing, onValueChange = onSmoothingChange, valueRange = 0f..1f)
            }
        }

        if (status.isNotBlank()) {
            Card {
                Text(status, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Curves (${curves.size})", style = MaterialTheme.typography.titleLarge)
            if (curves.isNotEmpty()) {
                val allVisible = curves.all { it.visible }
                OutlinedButton(
                    onClick = {
                        val next = !allVisible
                        curves.forEach { onCurveChange(it.copy(visible = next)) }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(if (allVisible) "Hide all" else "Show all", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (curves.isEmpty()) {
            Text("No curves yet. Import a measurement or generate a target.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            var mIdx = 0
            curves.forEach { curve ->
                val color = if (curve.kind == CurveKind.TARGET) TargetColor else MeasurementPalette[mIdx++ % MeasurementPalette.size]
                CurveListRow(curve, color, onCurveChange, onDelete)
            }
        }
    }
}

@Composable
fun LibraryScreen(
    curves: List<ResponseCurve>,
    onImport: (Boolean) -> Unit,
    onCurveChange: (ResponseCurve) -> Unit,
    onDelete: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Curve library (${curves.size})", style = MaterialTheme.typography.headlineSmall)
            if (curves.isNotEmpty()) {
                val allVisible = curves.all { it.visible }
                OutlinedButton(
                    onClick = {
                        val next = !allVisible
                        curves.forEach { onCurveChange(it.copy(visible = next)) }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(if (allVisible) "Hide all" else "Show all")
                }
            }
        }
        Text(
            "Imported files and generated targets stored locally on this device.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { onImport(false) }, modifier = Modifier.weight(1f)) {
                Text("Add measurement")
            }
            OutlinedButton(onClick = { onImport(true) }, modifier = Modifier.weight(1f)) {
                Text("Add target")
            }
        }
        if (curves.isEmpty()) {
            Text("Your local library is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            var mIdx = 0
            curves.forEach { curve ->
                val color = if (curve.kind == CurveKind.TARGET) TargetColor else MeasurementPalette[mIdx++ % MeasurementPalette.size]
                CurveListRow(curve, color, onCurveChange, onDelete)
            }
        }
    }
}

@Composable
private fun CurveListRow(
    curve: ResponseCurve,
    accentColor: Color,
    onCurveChange: (ResponseCurve) -> Unit,
    onDelete: (String) -> Unit
) {
    Card {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = curve.visible, onCheckedChange = { onCurveChange(curve.copy(visible = it)) })
            Canvas(Modifier.size(10.dp)) { drawCircle(accentColor) }
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(curve.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    (if (curve.kind == CurveKind.TARGET) "Target" else "Measurement") +
                        " · " + curve.source + if (curve.synthetic) " · SYNTHETIC DEMO" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(onClick = { onDelete(curve.id) }) { Text("Remove") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResponseChart(
    curves: List<ResponseCurve>,
    smoothing: Float,
    normalized: Boolean
) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val colors = MaterialTheme.colorScheme
    var inspectFreqHz by remember { mutableStateOf<Double?>(null) }

    val processedCurves = remember(curves, smoothing, normalized) {
        var mIdx = 0
        curves.map { curve ->
            val raw = if (normalized) CurveMath.normalizeAt(curve.points) else curve.points
            val smoothed = CurveMath.smooth(raw, smoothing)
            val color = if (curve.kind == CurveKind.TARGET) TargetColor
            else MeasurementPalette[mIdx++ % MeasurementPalette.size]
            Triple(curve, smoothed, color)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        inspectFreqHz?.let { f ->
            val fLabel = if (f >= 1000.0) String.format(Locale.US, "%.2f kHz", f / 1000.0) else String.format(Locale.US, "%.0f Hz", f)
            val readouts = processedCurves.joinToString("  ·  ") { (c, pts, _) ->
                val db = CurveMath.interpolate(pts, f)
                "${c.name.take(12)}: ${String.format(Locale.US, "%+.1f dB", db)}"
            }
            Text(
                text = "$fLabel  |  $readouts",
                style = MaterialTheme.typography.labelSmall,
                color = colors.primary
            )
        }

        Row(Modifier.fillMaxWidth().height(244.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .width(34.dp)
                    .fillMaxHeight()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("+20", "+10", "0", "−10", "−20").forEach {
                    Text(it, fontSize = 10.sp, color = colors.onSurfaceVariant)
                }
            }
            Canvas(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        fun updateInspect(offsetX: Float) {
                            val left = 1.dp.toPx()
                            val right = size.width - 2.dp.toPx()
                            val width = (right - left).coerceAtLeast(1f)
                            val frac = ((offsetX - left) / width).coerceIn(0f, 1f)
                            inspectFreqHz = 20.0 * exp(frac * ln(20000.0 / 20.0))
                        }
                        detectTapGestures(
                            onTap = { offset -> updateInspect(offset.x) },
                            onDoubleTap = { inspectFreqHz = null }
                        )
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDrag = { change, _ ->
                                change.consume()
                                val left = 1.dp.toPx()
                                val right = size.width - 2.dp.toPx()
                                val width = (right - left).coerceAtLeast(1f)
                                val frac = ((change.position.x - left) / width).coerceIn(0f, 1f)
                                inspectFreqHz = 20.0 * exp(frac * ln(20000.0 / 20.0))
                            }
                        )
                    }
            ) {
                val left = 1.dp.toPx()
                val right = size.width - 2.dp.toPx()
                val top = 5.dp.toPx()
                val bottom = size.height - 5.dp.toPx()
                val width = right - left
                val height = bottom - top
                val frequencies = listOf(20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0, 20000.0)
                val x = { frequency: Double ->
                    left + ((ln(frequency) - ln(20.0)) / (ln(20000.0) - ln(20.0))).toFloat() * width
                }
                val y = { db: Double ->
                    bottom - (((db.coerceIn(-20.0, 20.0) + 20.0) / 40.0).toFloat() * height)
                }

                for (tick in -20..20 step 10) {
                    drawLine(
                        color = if (tick == 0) grid.copy(alpha = 0.9f) else grid,
                        start = Offset(left, y(tick.toDouble())),
                        end = Offset(right, y(tick.toDouble())),
                        strokeWidth = if (tick == 0) 1.3.dp.toPx() else 0.9.dp.toPx()
                    )
                }
                frequencies.forEach { frequency ->
                    drawLine(
                        color = grid.copy(alpha = 0.55f),
                        start = Offset(x(frequency), top),
                        end = Offset(x(frequency), bottom),
                        strokeWidth = 0.7.dp.toPx()
                    )
                }

                if (normalized) {
                    drawCircle(
                        color = colors.primary.copy(alpha = 0.75f),
                        radius = 3.5.dp.toPx(),
                        center = Offset(x(500.0), y(0.0))
                    )
                }

                processedCurves.forEach { (_, points, color) ->
                    if (points.size >= 2) {
                        val path = Path()
                        points.forEachIndexed { pointIndex, point ->
                            val px = x(point.frequencyHz)
                            val py = y(point.db)
                            if (pointIndex == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        drawPath(
                            path = path,
                            color = color,
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }

                inspectFreqHz?.let { f ->
                    val ix = x(f)
                    drawLine(
                        color = colors.primary,
                        start = Offset(ix, top),
                        end = Offset(ix, bottom),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
                    )
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 36.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("20", "50", "100", "500", "1k", "5k", "10k", "20k").forEach {
                Text(it, fontSize = 9.sp, color = colors.onSurfaceVariant)
            }
        }

        if (processedCurves.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.Center) {
                Text("Import curves to draw a response.", color = colors.onSurfaceVariant)
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                processedCurves.forEach { (curve, _, markerColor) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.width(9.dp).height(9.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) { drawCircle(markerColor) }
                        }
                        Text(curve.name.take(22), fontSize = 10.sp, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

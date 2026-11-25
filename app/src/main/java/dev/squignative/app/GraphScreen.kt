package dev.squignative.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.exp
import kotlin.math.ln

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
    onDelete: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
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

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ResponseChart(
                    curves = curves.filter { it.visible },
                    smoothing = smoothing,
                    normalized = normalized
                )
                Text("Frequency (Hz)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("500 Hz normalisation", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = normalized, onCheckedChange = onNormalizedChange)
                }
                Text("Smoothing", style = MaterialTheme.typography.labelMedium)
                Slider(value = smoothing, onValueChange = onSmoothingChange, valueRange = 0f..1f)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { onImport(false) }, modifier = Modifier.weight(1f)) {
                Text("Import measurement")
            }
            OutlinedButton(onClick = { onImport(true) }, modifier = Modifier.weight(1f)) {
                Text("Import target")
            }
        }

        if (status.isNotBlank()) {
            Card {
                Text(status, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        Text("Curves", style = MaterialTheme.typography.titleLarge)
        if (curves.isEmpty()) {
            Text("No curves yet. Import a measurement or generate a target.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            curves.forEach { curve ->
                CurveListRow(curve, onCurveChange, onDelete)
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
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Curve library", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Imported files and generated targets are stored locally on this device.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onImport(false) }) { Text("Add measurement") }
            OutlinedButton(onClick = { onImport(true) }) { Text("Add target") }
        }
        if (curves.isEmpty()) {
            Text("Your local library is empty.")
        } else {
            curves.forEach { curve -> CurveListRow(curve, onCurveChange, onDelete) }
        }
    }
}

@Composable
private fun CurveListRow(
    curve: ResponseCurve,
    onCurveChange: (ResponseCurve) -> Unit,
    onDelete: (String) -> Unit
) {
    Card {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = curve.visible, onCheckedChange = { onCurveChange(curve.copy(visible = it)) })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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

@Composable
fun ResponseChart(
    curves: List<ResponseCurve>,
    smoothing: Float,
    normalized: Boolean
) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().height(244.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.width(34.dp).fillMaxHeight().padding(vertical = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("+20", "+10", "0", "−10", "−20").forEach {
                    Text(it, fontSize = 10.sp, color = colors.onSurfaceVariant)
                }
            }
            Canvas(
                Modifier.weight(1f).fillMaxHeight().pointerInput(curves) {
                    detectTapGestures { }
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
                    drawLine(grid, Offset(left, y(tick.toDouble())), Offset(right, y(tick.toDouble())), 1.dp.toPx())
                }
                frequencies.forEach { frequency ->
                    drawLine(grid.copy(alpha = 0.55f), Offset(x(frequency), top), Offset(x(frequency), bottom), 0.7.dp.toPx())
                }
                curves.forEachIndexed { index, curve ->
                    val raw = if (normalized) CurveMath.normalizeAt(curve.points) else curve.points
                    val points = CurveMath.smooth(raw, smoothing)
                    if (points.size >= 2) {
                        val path = Path()
                        points.forEachIndexed { pointIndex, point ->
                            val px = x(point.frequencyHz)
                            val py = y(point.db)
                            if (pointIndex == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        val color = if (curve.kind == CurveKind.TARGET) {
                            Color(0xFFFFB45C)
                        } else {
                            val palette = listOf(Color(0xFF63A8FF), Color(0xFF61C7AB), Color(0xFFD88CFF), Color(0xFFE58A91))
                            palette[index % palette.size]
                        }
                        drawPath(
                            path = path,
                            color = color,
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 36.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("20", "50", "100", "500", "1k", "5k", "10k", "20k").forEach {
                Text(it, fontSize = 9.sp, color = colors.onSurfaceVariant)
            }
        }
        if (curves.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
                Text("Import curves to draw a response.", color = colors.onSurfaceVariant)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                curves.forEach { curve ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val marker = if (curve.kind == CurveKind.TARGET) Color(0xFFFFB45C) else Color(0xFF63A8FF)
                        Box(Modifier.width(9.dp).height(9.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) { drawCircle(marker) }
                        }
                        Text(curve.name.take(18), fontSize = 10.sp, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

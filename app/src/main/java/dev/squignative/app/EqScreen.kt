package dev.squignative.app

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqScreen(
    curves: List<ResponseCurve>,
    externalExportTrigger: Int = 0
) {
    val context = LocalContext.current
    val measurements = remember(curves) { curves.filter { it.kind == CurveKind.MEASUREMENT } }
    val targets = remember(curves) { curves.filter { it.kind == CurveKind.TARGET } }

    var selectedMeasurementId by remember { mutableStateOf<String?>(null) }
    var selectedTargetId by remember { mutableStateOf<String?>(null) }

    val measurement = measurements.firstOrNull { it.id == selectedMeasurementId }
        ?: measurements.firstOrNull { it.visible }
        ?: measurements.firstOrNull()
    val target = targets.firstOrNull { it.id == selectedTargetId }
        ?: targets.firstOrNull { it.visible }
        ?: targets.firstOrNull()

    val result = remember(measurement, target) {
        if (measurement != null && target != null) EqGenerator.generate(measurement, target) else null
    }

    LaunchedEffect(externalExportTrigger) {
        if (externalExportTrigger > 0 && result != null) {
            shareText(context, EqGenerator.parametricText(result), "Export parametric EQ")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("EQ studio", style = MaterialTheme.typography.headlineSmall)
        Text(
            "10-band digital biquad peaking EQ solved against your selected target.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Measurement", style = MaterialTheme.typography.labelLarge)
                if (measurements.isEmpty()) {
                    Text("Import a measurement first.", style = MaterialTheme.typography.bodySmall)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        measurements.forEach { item ->
                            FilterChip(
                                selected = item.id == measurement?.id,
                                onClick = { selectedMeasurementId = item.id },
                                label = { Text(item.name.take(24)) }
                            )
                        }
                    }
                }

                Text("Target", style = MaterialTheme.typography.labelLarge)
                if (targets.isEmpty()) {
                    Text("Generate or import a target first.", style = MaterialTheme.typography.bodySmall)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        targets.forEach { item ->
                            FilterChip(
                                selected = item.id == target?.id,
                                onClick = { selectedTargetId = item.id },
                                label = { Text(item.name.take(24)) }
                            )
                        }
                    }
                }
            }
        }

        if (result != null && measurement != null && target != null) {
            Card {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Solved filters", style = MaterialTheme.typography.titleMedium)
                        Text(
                            String.format(Locale.US, "RMS %.2f → %.2f dB", result.rmsErrorBeforeDb, result.rmsErrorAfterDb),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        "Preamp: " + String.format(Locale.US, "%.2f dB", result.preampDb),
                        style = MaterialTheme.typography.labelLarge
                    )
                    if (result.filters.isEmpty()) {
                        Text("Curves are already within ±0.45 dB across all bands.")
                    } else {
                        result.filters.forEach { filter ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("PK ${filter.index} · ${filter.frequencyHz.toInt()} Hz")
                                Text(String.format(Locale.US, "%+.2f dB · Q %.2f", filter.gainDb, filter.q))
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { shareText(context, EqGenerator.parametricText(result), "Export parametric EQ") },
                    modifier = Modifier.weight(1f)
                ) { Text("Export PEQ") }
                Button(
                    onClick = {
                        shareText(
                            context,
                            EqGenerator.graphicEqText(measurement, target),
                            "Export GraphicEQ"
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Export GraphicEQ") }
            }
        }
    }
}

private fun shareText(context: Context, text: String, title: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, title))
}

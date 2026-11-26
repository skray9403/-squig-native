package dev.squignative.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
    val targets = remember(curves) {
        curves.filter { it.kind == CurveKind.TARGET } + curves.filter { it.kind == CurveKind.MEASUREMENT }.map { curve ->
            curve.copy(
                kind = CurveKind.TARGET,
                id = "measurement-reference-${curve.id}",
                source = "${curve.source} · measurement reference"
            )
        }
    }

    var selectedMeasurementId by remember { mutableStateOf<String?>(null) }
    var selectedTargetId by remember { mutableStateOf<String?>(null) }
    var pendingDocumentText by remember { mutableStateOf("") }

    val measurement = measurements.firstOrNull { it.id == selectedMeasurementId }
        ?: measurements.firstOrNull { it.visible }
        ?: measurements.firstOrNull()
    val target = targets.firstOrNull { it.id == selectedTargetId }
        ?: targets.firstOrNull { it.visible }
        ?: targets.firstOrNull()

    val result = remember(measurement, target) {
        if (measurement != null && target != null) EqGenerator.generate(measurement, target) else null
    }

    val saveDocument = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error("Could not open the selected destination.")
                output.bufferedWriter(Charsets.UTF_8).use { it.write(pendingDocumentText) }
            }.onFailure {
                android.widget.Toast.makeText(
                    context,
                    "Export failed: ${it.message ?: "unknown error"}",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }.onSuccess {
                android.widget.Toast.makeText(context, "EQ template saved.", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun export(destination: EqExportTarget) {
        val currentMeasurement = measurement ?: return
        val currentTarget = target ?: return
        val currentResult = result ?: return
        val document = EqExportEngine.create(destination, currentMeasurement, currentTarget, currentResult)
        pendingDocumentText = buildString {
            append(document.text)
            if (document.warnings.isNotEmpty()) {
                appendLine()
                appendLine("# Compatibility notes")
                document.warnings.forEach { appendLine("# $it") }
            }
        }
        saveDocument.launch(destination.fileName)
    }

    LaunchedEffect(externalExportTrigger) {
        if (externalExportTrigger > 0 && result != null) {
            export(EqExportTarget.MOONDROP_LINK)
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
            "Generate a correction for the selected measurement and target, then export it for a companion app.",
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
                    Text("Choose a saved target or use any imported measurement as the reference curve.", style = MaterialTheme.typography.bodySmall)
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

            Card {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Export templates", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Save each destination's template as a .txt file. Fixed-band exports are approximate and include compatibility notes.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = { export(EqExportTarget.MOONDROP_LINK) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save Moondrop Link PEQ") }
                    OutlinedButton(
                        onClick = { export(EqExportTarget.ROSELINK_OTHER) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save RoseLink · Other RoseSelsa model") }
                    OutlinedButton(
                        onClick = { export(EqExportTarget.JBL_TUNE_520BT) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save JBL Tune 520BT values") }
                }
            }
        } else {
            Text(
                "Select at least one measurement and one target to generate an export.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

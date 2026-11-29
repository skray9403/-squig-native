package dev.squignative.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

private data class ExportOption(
    val title: String,
    val note: String,
    val fileName: String,
    val buildContent: (ResponseCurve, ResponseCurve, PeqResult) -> String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqScreen(
    curves: List<ResponseCurve>,
    selectedMeasurementId: String?,
    onSelectMeasurementId: (String?) -> Unit,
    selectedTargetId: String?,
    onSelectTargetId: (String?) -> Unit,
    externalCopyTrigger: Int = 0,
    onShowMessage: (String) -> Unit,
    onFabCollapseChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val thresholdPx = with(LocalDensity.current) { MotionTokens.FabCollapseScrollThreshold.toPx() }
    LaunchedEffect(scrollState.value) {
        onFabCollapseChange(scrollState.value > thresholdPx)
    }

    val measurements = remember(curves) {
        curves.filter { it.kind == CurveKind.MEASUREMENT }.ifEmpty { curves }
    }
    val measurement = measurements.firstOrNull { it.id == selectedMeasurementId }
        ?: measurements.firstOrNull { it.visible }
        ?: measurements.firstOrNull()

    // Allow matching to any Target curve OR another device Measurement (device-to-device AutoEQ)
    val targetCandidates = remember(curves, measurement?.id) {
        val others = curves.filter { it.id != measurement?.id }
        val targetCurves = others.filter { it.kind == CurveKind.TARGET }
        val otherDevices = others.filter { it.kind == CurveKind.MEASUREMENT }
        targetCurves + otherDevices
    }
    val target = targetCandidates.firstOrNull { it.id == selectedTargetId }
        ?: targetCandidates.firstOrNull { it.visible }
        ?: targetCandidates.firstOrNull()

    val result = remember(measurement, target) {
        if (measurement != null && target != null) EqGenerator.generate(measurement, target) else null
    }
    val postEqPoints = remember(measurement, result) {
        if (measurement != null && result != null) {
            EqGenerator.applyFilters(CurveMath.normalizeAt(measurement.points), result.filters)
        } else null
    }

    var pendingDocumentText by remember { mutableStateOf("") }
    var measExpanded by remember { mutableStateOf(false) }
    var targetExpanded by remember { mutableStateOf(false) }

    val saveDocument = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error("Could not open the selected destination.")
                output.bufferedWriter(Charsets.UTF_8).use { it.write(pendingDocumentText) }
            }.onFailure {
                onShowMessage("Export failed: ${it.message ?: "unknown error"}")
            }.onSuccess {
                onShowMessage("EQ profile saved.")
            }
        }
    }

    fun copyPeqToClipboard() {
        val currentResult = result ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(
            ClipData.newPlainText("Squig Native PEQ", EqGenerator.parametricText(currentResult))
        )
        onShowMessage("Copied 10-band PEQ to clipboard.")
    }

    LaunchedEffect(externalCopyTrigger) {
        if (externalCopyTrigger > 0 && result != null) {
            copyPeqToClipboard()
        }
    }

    val exportOptions = remember {
        listOf(
            ExportOption(
                title = "Moondrop Link PEQ",
                note = "10-slot PEQ · verify manual slots on FreeDSP versions",
                fileName = EqExportTarget.MOONDROP_LINK.fileName
            ) { m, t, r ->
                val doc = EqExportEngine.create(EqExportTarget.MOONDROP_LINK, m, t, r)
                buildString {
                    append(doc.text)
                    if (doc.warnings.isNotEmpty()) {
                        appendLine()
                        appendLine("# Compatibility notes")
                        doc.warnings.forEach { appendLine("# $it") }
                    }
                }
            },
            ExportOption(
                title = "Wavelet 127-band GraphicEQ",
                note = "Standard 127-band AutoEQ text import for Wavelet",
                fileName = "SquigNative_Wavelet_GraphicEQ.txt"
            ) { m, t, _ ->
                EqGenerator.graphicEqText(m, t)
            },
            ExportOption(
                title = "Generic 10-band PEQ",
                note = "Equalizer APO, Poweramp EQ & Peace compatible",
                fileName = "SquigNative_Generic_PEQ.txt"
            ) { _, _, r ->
                EqGenerator.parametricText(r)
            },
            ExportOption(
                title = "JBL Tune 520BT",
                note = "Approximate 10-band manual-entry values for JBL app",
                fileName = EqExportTarget.JBL_TUNE_520BT.fileName
            ) { m, t, r ->
                val doc = EqExportEngine.create(EqExportTarget.JBL_TUNE_520BT, m, t, r)
                buildString {
                    append(doc.text)
                    if (doc.warnings.isNotEmpty()) {
                        appendLine()
                        appendLine("# Compatibility notes")
                        doc.warnings.forEach { appendLine("# $it") }
                    }
                }
            },
            ExportOption(
                title = "RoseLink · Other RoseSelsa model",
                note = "Approximate 10-band reference only; verify model bands",
                fileName = EqExportTarget.ROSELINK_OTHER.fileName
            ) { m, t, r ->
                val doc = EqExportEngine.create(EqExportTarget.ROSELINK_OTHER, m, t, r)
                buildString {
                    append(doc.text)
                    if (doc.warnings.isNotEmpty()) {
                        appendLine()
                        appendLine("# Compatibility notes")
                        doc.warnings.forEach { appendLine("# $it") }
                    }
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Side-by-side Measurement & Target ExposedDropdownMenuBox pickers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ExposedDropdownMenuBox(
                expanded = measExpanded,
                onExpandedChange = { if (measurements.isNotEmpty()) measExpanded = it },
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = measurement?.name ?: "None",
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("My device") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = measExpanded) },
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = measExpanded,
                    onDismissRequest = { measExpanded = false }
                ) {
                    measurements.forEach { item ->
                        DropdownMenuItem(
                            text = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            onClick = {
                                onSelectMeasurementId(item.id)
                                measExpanded = false
                            }
                        )
                    }
                }
            }

            ExposedDropdownMenuBox(
                expanded = targetExpanded,
                onExpandedChange = { if (targetCandidates.isNotEmpty()) targetExpanded = it },
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = target?.name ?: "None",
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Match target / device") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = targetExpanded) },
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = targetExpanded,
                    onDismissRequest = { targetExpanded = false }
                ) {
                    targetCandidates.forEach { item ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (item.kind == CurveKind.TARGET) "Target" else "Device · ${item.source}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            onClick = {
                                onSelectTargetId(item.id)
                                targetExpanded = false
                            }
                        )
                    }
                }
            }
        }

        if (result != null && measurement != null && target != null) {
            if (measurement.kind == CurveKind.MEASUREMENT &&
                target.kind == CurveKind.MEASUREMENT &&
                measurement.source != target.source
            ) {
                Text(
                    text = "Tip: Matching works most accurately when both devices come from the same measurement database/coupler.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            // Before / After EQ Overlay Chart (target displayed dashed even when matching another device)
            ResponseChart(
                curves = listOf(measurement, target.copy(kind = CurveKind.TARGET)),
                smoothing = 0.094f,
                normalized = true,
                chartHeight = 160.dp,
                headerLabel = String.format(
                    Locale.US,
                    "RMS %.2f → %.2f dB",
                    result.rmsErrorBeforeDb,
                    result.rmsErrorAfterDb
                ),
                badgeLabel = String.format(Locale.US, "Preamp %.1f dB", result.preampDb),
                badgeIsTertiary = true,
                postEqPoints = postEqPoints,
                interactive = true
            )

            // Solved Filters header + Copy PEQ pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Solved filters (${result.filters.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FilledTonalButton(
                    onClick = ::copyPeqToClipboard,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("Copy PEQ", style = MaterialTheme.typography.labelMedium)
                }
            }

            // Tabular 3-column filter card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (result.filters.isEmpty()) {
                        Text(
                            text = "Curves are already within ±0.45 dB across all bands.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        result.filters.forEach { filter ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "PK ${filter.index}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(0.9f)
                                )
                                Text(
                                    text = "${filter.frequencyHz.toInt()} Hz",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1.2f)
                                )
                                Text(
                                    text = String.format(Locale.US, "%+.2f dB", filter.gainDb),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1.2f)
                                )
                                Text(
                                    text = String.format(Locale.US, "Q %.2f", filter.q),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1.0f)
                                )
                            }
                        }
                    }
                }
            }

            // Export profile (.txt) segmented pill-row list (all 5 formats)
            Text(
                text = "Export profile (.txt)",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                exportOptions.forEachIndexed { index, option ->
                    Surface(
                        shape = groupedItemShape(index, exportOptions.size),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = option.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = option.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    pendingDocumentText = option.buildContent(measurement, target, result)
                                    saveDocument.launch(option.fileName)
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                            ) {
                                Text("Save", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Add at least two curves (a device plus a target or second device) to generate an AutoEQ match.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp)
                )
            }
        }

        Spacer(Modifier.height(92.dp))
    }
}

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
    val isManualEntry: Boolean,
    val buildContent: (ResponseCurve, ResponseCurve, PeqResult) -> String
)

private data class ManualGuideState(
    val title: String,
    val subtitle: String,
    val fileName: String,
    val rows: List<Triple<String, String, String>>, // Band/Slot, Freq/Label, Gain & Q
    val rawText: String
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

    // Unified Curve Pool: ANY curve (earphone measurement or target) can be chosen in EITHER dropdown
    val sourceCurve = curves.firstOrNull { it.id == selectedMeasurementId }
        ?: curves.firstOrNull { it.visible && it.kind == CurveKind.MEASUREMENT }
        ?: curves.firstOrNull()

    val targetCurve = curves.firstOrNull { it.id == selectedTargetId && it.id != sourceCurve?.id }
        ?: curves.firstOrNull { it.id != sourceCurve?.id && it.visible }
        ?: curves.firstOrNull { it.id != sourceCurve?.id }

    var solvedResult by remember { mutableStateOf<PeqResult?>(null) }
    var solvedPairKey by remember { mutableStateOf<String?>(null) }
    val currentPairKey = remember(sourceCurve?.id, targetCurve?.id) {
        if (sourceCurve != null && targetCurve != null) "${sourceCurve.id}|${targetCurve.id}" else null
    }

    // Clear stale solved result when curve pair changes so user can tap AutoEQ (or auto-solve on first load)
    LaunchedEffect(currentPairKey) {
        if (currentPairKey != solvedPairKey) {
            solvedResult = null
        }
    }

    fun runAutoEq() {
        val m = sourceCurve ?: return
        val t = targetCurve ?: return
        solvedResult = EqGenerator.generate(m, t)
        solvedPairKey = "${m.id}|${t.id}"
        onShowMessage("AutoEQ solved: ${solvedResult?.filters?.size ?: 0} bands.")
    }

    val postEqPoints = remember(sourceCurve, solvedResult) {
        if (sourceCurve != null && solvedResult != null) {
            EqGenerator.applyFilters(CurveMath.normalizeAt(sourceCurve.points), solvedResult!!.filters)
        } else null
    }

    var pendingDocumentText by remember { mutableStateOf("") }
    var measExpanded by remember { mutableStateOf(false) }
    var targetExpanded by remember { mutableStateOf(false) }
    var manualGuide by remember { mutableStateOf<ManualGuideState?>(null) }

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

    fun copyText(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        onShowMessage("Copied $label to clipboard.")
    }

    LaunchedEffect(externalCopyTrigger) {
        if (externalCopyTrigger > 0) {
            val active = solvedResult ?: run {
                if (sourceCurve != null && targetCurve != null) {
                    val res = EqGenerator.generate(sourceCurve, targetCurve)
                    solvedResult = res
                    solvedPairKey = currentPairKey
                    res
                } else null
            }
            if (active != null) {
                copyText("10-band PEQ", EqGenerator.parametricText(active))
            }
        }
    }

    val directImportOptions = remember {
        listOf(
            ExportOption(
                title = "Wavelet (127-band GraphicEQ)",
                note = "Direct import: Wavelet → AutoEq → Import .txt",
                fileName = "SquigNative_Wavelet_GraphicEQ.txt",
                isManualEntry = false
            ) { m, t, _ -> EqGenerator.graphicEqText(m, t) },
            ExportOption(
                title = "Poweramp EQ / JamesDSP (PEQ)",
                note = "Standard 10-band parametric EQ .txt import",
                fileName = "SquigNative_Generic_PEQ.txt",
                isManualEntry = false
            ) { _, _, r -> EqGenerator.parametricText(r) }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Unified Curve Pool dropdowns + Swap button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExposedDropdownMenuBox(
                expanded = measExpanded,
                onExpandedChange = { if (curves.isNotEmpty()) measExpanded = it },
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = sourceCurve?.name ?: "None",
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
                    curves.forEach { item ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (item.kind == CurveKind.TARGET) "Target" else item.source,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            onClick = {
                                if (item.id == targetCurve?.id) {
                                    onSelectTargetId(sourceCurve?.id)
                                }
                                onSelectMeasurementId(item.id)
                                measExpanded = false
                            }
                        )
                    }
                }
            }

            FilledTonalIconButton(
                onClick = {
                    val oldM = sourceCurve?.id
                    val oldT = targetCurve?.id
                    onSelectMeasurementId(oldT)
                    onSelectTargetId(oldM)
                },
                enabled = sourceCurve != null && targetCurve != null,
                modifier = Modifier.size(40.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = "Swap device and target")
            }

            ExposedDropdownMenuBox(
                expanded = targetExpanded,
                onExpandedChange = { if (curves.size >= 2) targetExpanded = it },
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = targetCurve?.name ?: "None",
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Match to") },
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
                    curves.forEach { item ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (item.kind == CurveKind.TARGET) "Target" else item.source,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            onClick = {
                                if (item.id == sourceCurve?.id) {
                                    onSelectMeasurementId(targetCurve?.id)
                                }
                                onSelectTargetId(item.id)
                                targetExpanded = false
                            }
                        )
                    }
                }
            }
        }

        // Explicit AutoEQ button
        Button(
            onClick = ::runAutoEq,
            enabled = sourceCurve != null && targetCurve != null,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (solvedResult == null) "Run AutoEQ" else "Re-run AutoEQ")
        }

        if (sourceCurve != null && targetCurve != null) {
            if (sourceCurve.kind == CurveKind.MEASUREMENT &&
                targetCurve.kind == CurveKind.MEASUREMENT &&
                sourceCurve.source != targetCurve.source
            ) {
                Text(
                    text = "Tip: Matching works most accurately when both devices come from the same measurement database/coupler.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            // Before / After EQ Overlay Chart
            ResponseChart(
                curves = listOf(sourceCurve, targetCurve.copy(kind = CurveKind.TARGET)),
                smoothing = 0.094f,
                normalized = true,
                chartHeight = 164.dp,
                headerLabel = solvedResult?.let {
                    String.format(Locale.US, "RMS %.2f → %.2f dB", it.rmsErrorBeforeDb, it.rmsErrorAfterDb)
                } ?: "Tap Run AutoEQ to calculate correction",
                badgeLabel = solvedResult?.let {
                    String.format(Locale.US, "Preamp %.1f dB", it.preampDb)
                },
                badgeIsTertiary = true,
                postEqPoints = postEqPoints,
                interactive = true
            )

            solvedResult?.let { result ->
                Text(
                    text = "Solved filters (${result.filters.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp)
                )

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

                // Direct file-import apps (Wavelet / Poweramp EQ)
                Text(
                    text = "Direct file import (.txt)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    directImportOptions.forEachIndexed { index, option ->
                        Surface(
                            shape = groupedItemShape(index, directImportOptions.size),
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
                                    Text(option.title, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        option.note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        pendingDocumentText = option.buildContent(sourceCurve, targetCurve, result)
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

                // Companion apps without .txt import: Guided Manual Entry sheets
                Text(
                    text = "Manual entry guides (companion apps)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp)
                )
                val manualApps = listOf(
                    Triple(
                        "Moondrop Link PEQ",
                        "No .txt import in Link — view band-by-band Fc / Gain / Q to type in Custom EQ",
                        EqExportTarget.MOONDROP_LINK
                    ),
                    Triple(
                        "JBL Tune 520BT (10-band)",
                        "Fixed 32 Hz–16 kHz slider values for JBL Headphones app",
                        EqExportTarget.JBL_TUNE_520BT
                    ),
                    Triple(
                        "RoseLink (10-band reference)",
                        "Approximate 10-band values for RoseSelsa custom EQ",
                        EqExportTarget.ROSELINK_OTHER
                    )
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    manualApps.forEachIndexed { index, (title, note, dest) ->
                        Surface(
                            shape = groupedItemShape(index, manualApps.size),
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
                                    Text(title, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        val doc = EqExportEngine.create(dest, sourceCurve, targetCurve, result)
                                        val rows = when (dest) {
                                            EqExportTarget.MOONDROP_LINK -> result.filters.take(10).map { f ->
                                                Triple(
                                                    "Band ${f.index}",
                                                    "${f.frequencyHz.toInt()} Hz",
                                                    String.format(Locale.US, "%+.1f dB · Q %.2f", f.gainDb, f.q)
                                                )
                                            }
                                            EqExportTarget.JBL_TUNE_520BT -> EqExportEngine.toFixedBands(
                                                result,
                                                listOf(32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
                                            ).mapIndexed { i, b ->
                                                Triple(
                                                    "Band ${i + 1}",
                                                    "${b.frequencyHz} Hz",
                                                    String.format(Locale.US, "%+.1f dB", b.gainDb)
                                                )
                                            }
                                            EqExportTarget.ROSELINK_OTHER -> EqExportEngine.toFixedBands(
                                                result,
                                                listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
                                            ).mapIndexed { i, b ->
                                                Triple(
                                                    "Band ${i + 1}",
                                                    "${b.frequencyHz} Hz",
                                                    String.format(Locale.US, "%+.1f dB", b.gainDb)
                                                )
                                            }
                                        }
                                        manualGuide = ManualGuideState(
                                            title = title,
                                            subtitle = dest.compatibilityNote,
                                            fileName = dest.fileName,
                                            rows = rows,
                                            rawText = doc.text
                                        )
                                    },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                                ) {
                                    Text("Guide", style = MaterialTheme.typography.labelMedium)
                                }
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
                    text = "Add at least two curves (any earphones or targets) to run AutoEQ.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp)
                )
            }
        }

        Spacer(Modifier.height(108.dp))
    }

    manualGuide?.let { guide ->
        ModalBottomSheet(
            onDismissRequest = { manualGuide = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(guide.title, style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = guide.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        guide.rows.forEach { (slot, freq, valStr) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(slot, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(freq, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                                Text(valStr, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { copyText(guide.title, guide.rawText) },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy values")
                    }
                    OutlinedButton(
                        onClick = {
                            pendingDocumentText = guide.rawText
                            saveDocument.launch(guide.fileName)
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save .txt")
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

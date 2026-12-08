package dev.squignative.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun TargetScreen(
    referenceMeasurement: ResponseCurve? = null,
    externalSaveTrigger: Int = 0,
    onSaveTarget: (ResponseCurve) -> Unit,
    bottomPadding: Dp = 96.dp,
    onFabCollapseChange: (Boolean) -> Unit = {}
) {
    var name by rememberSaveable { mutableStateOf("Balanced") }
    var bass by rememberSaveable { mutableFloatStateOf(3f) }
    var ear by rememberSaveable { mutableFloatStateOf(6f) }
    var center by rememberSaveable { mutableFloatStateOf(3000f) }
    var tilt by rememberSaveable { mutableFloatStateOf(-0.6f) }
    var air by rememberSaveable { mutableFloatStateOf(0f) }
    var selectedPresetId by rememberSaveable { mutableStateOf<String?>(TargetPresetCatalog.presets.first().id) }
    var showOverlay by rememberSaveable { mutableStateOf(true) }

    val scrollState = rememberScrollState()
    val thresholdPx = with(LocalDensity.current) { MotionTokens.FabCollapseScrollThreshold.toPx() }
    LaunchedEffect(scrollState.value) {
        onFabCollapseChange(scrollState.value > thresholdPx)
    }

    val liveTargetCurve = remember(bass, ear, center, tilt, air, name) {
        TargetDesigner.generate(
            TargetConfig(bass, ear, center, tilt, air),
            name.trim().ifEmpty { "Custom target" }
        )
    }

    fun applyPreset(preset: TargetPreset) {
        name = preset.name
        bass = preset.config.bassGainDb
        ear = preset.config.earGainDb
        center = preset.config.earGainCenterHz
        tilt = preset.config.trebleTiltDbPerOctave
        air = preset.config.airShelfDb
        selectedPresetId = preset.id
    }

    var lastHandledSave by remember { mutableIntStateOf(externalSaveTrigger) }
    LaunchedEffect(externalSaveTrigger) {
        if (externalSaveTrigger > lastHandledSave) {
            lastHandledSave = externalSaveTrigger
            onSaveTarget(liveTargetCurve)
        }
    }

    val previewCurves = remember(liveTargetCurve, referenceMeasurement, showOverlay) {
        buildList {
            if (showOverlay && referenceMeasurement != null) add(referenceMeasurement)
            add(liveTargetCurve)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live acoustic preview pinned at top of Target Designer
        ResponseChart(
            curves = previewCurves,
            smoothing = 0.094f,
            normalized = true,
            chartHeight = 168.dp,
            headerLabel = "Live preview · 500 Hz normalized",
            badgeLabel = if (referenceMeasurement != null) {
                if (showOverlay) "Overlay ✓" else "Overlay off"
            } else null,
            onBadgeClick = if (referenceMeasurement != null) {
                { showOverlay = !showOverlay }
            } else null,
            interactive = true
        )

        // Borderless tonal Target Name field (M3 medium 14dp shape)
        TextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Target name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            )
        )

        // Horizontal preset chips
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 2.dp)
        ) {
            items(TargetPresetCatalog.presets, key = { it.id }) { preset ->
                FilterChip(
                    selected = selectedPresetId == preset.id,
                    onClick = { applyPreset(preset) },
                    shape = CircleShape,
                    border = null,
                    label = { Text(preset.name) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }

        // 5 Segmented pill-row acoustic sliders
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ExpressiveSliderRow(
                label = "Bass shelf",
                value = bass,
                range = 0f..12f,
                unit = " dB",
                shape = groupedItemShape(0, 5),
                onValueChange = { bass = it; selectedPresetId = null }
            )
            ExpressiveSliderRow(
                label = "Ear-gain amount",
                value = ear,
                range = 0f..12f,
                unit = " dB",
                shape = groupedItemShape(1, 5),
                onValueChange = { ear = it; selectedPresetId = null }
            )
            ExpressiveSliderRow(
                label = "Ear-gain centre",
                value = center,
                range = 2000f..5000f,
                unit = " Hz",
                decimals = 0,
                shape = groupedItemShape(2, 5),
                onValueChange = { center = it; selectedPresetId = null }
            )
            ExpressiveSliderRow(
                label = "Treble tilt",
                value = tilt,
                range = -2.5f..2.5f,
                unit = " dB/oct",
                shape = groupedItemShape(3, 5),
                onValueChange = { tilt = it; selectedPresetId = null }
            )
            ExpressiveSliderRow(
                label = "Air shelf",
                value = air,
                range = -6f..6f,
                unit = " dB",
                shape = groupedItemShape(4, 5),
                onValueChange = { air = it; selectedPresetId = null }
            )
        }

        Spacer(Modifier.height(bottomPadding + 16.dp))
    }
}

@Composable
private fun ExpressiveSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    decimals: Int = 1,
    shape: androidx.compose.ui.graphics.Shape,
    onValueChange: (Float) -> Unit
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val formatted = if (decimals == 0) {
                String.format(Locale.US, "%.0f%s", value, unit)
            } else {
                String.format(Locale.US, "%+.${decimals}f%s", value, unit)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OdometerText(
                    text = formatted,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            ExpressiveDspSlider(
                value = value,
                onValueChange = onValueChange,
                valueRange = range,
                detentValue = if (range.start < 0f && range.endInclusive > 0f) 0f else null,
                valueFormatter = { v ->
                    String.format(Locale.US, if (v >= 0f) "+%.1f dB" else "%.1f dB", v)
                }
            )
        }
    }
}

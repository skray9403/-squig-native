package dev.squignative.app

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TargetScreen(
    externalSaveTrigger: Int = 0,
    onSaveTarget: (ResponseCurve) -> Unit
) {
    var name by rememberSaveable { mutableStateOf("Custom target") }
    var bass by rememberSaveable { mutableFloatStateOf(3f) }
    var ear by rememberSaveable { mutableFloatStateOf(6f) }
    var center by rememberSaveable { mutableFloatStateOf(3000f) }
    var tilt by rememberSaveable { mutableFloatStateOf(-0.6f) }
    var air by rememberSaveable { mutableFloatStateOf(0f) }
    var selectedPresetId by rememberSaveable { mutableStateOf<String?>(TargetPresetCatalog.presets.first().id) }

    fun applyPreset(preset: TargetPreset) {
        name = preset.name
        bass = preset.config.bassGainDb
        ear = preset.config.earGainDb
        center = preset.config.earGainCenterHz
        tilt = preset.config.trebleTiltDbPerOctave
        air = preset.config.airShelfDb
        selectedPresetId = preset.id
    }

    fun emitSave() {
        val safeName = name.trim().ifEmpty { "Custom target" }
        onSaveTarget(
            TargetDesigner.generate(
                TargetConfig(bass, ear, center, tilt, air),
                safeName
            )
        )
    }

    LaunchedEffect(externalSaveTrigger) {
        if (externalSaveTrigger > 0) emitSave()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Target designer", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Build a custom reference curve from independent tonal controls.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Target name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Card {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Built-in target presets", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TargetPresetCatalog.presets.forEach { preset ->
                        FilterChip(
                            selected = selectedPresetId == preset.id,
                            onClick = { applyPreset(preset) },
                            label = { Text(preset.name) }
                        )
                    }
                }
                val selectedPreset = TargetPresetCatalog.presets.firstOrNull { it.id == selectedPresetId }
                Text(
                    selectedPreset?.description
                        ?: "Custom settings. Adjust the controls to shape your own target.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                SliderSetting("Bass shelf", bass, 0f..12f, " dB") {
                    bass = it
                    selectedPresetId = null
                }
                SliderSetting("Ear-gain amount", ear, 0f..12f, " dB") {
                    ear = it
                    selectedPresetId = null
                }
                SliderSetting("Ear-gain centre", center, 2000f..5000f, " Hz", decimals = 0) {
                    center = it
                    selectedPresetId = null
                }
                SliderSetting("Treble tilt", tilt, -2.5f..2.5f, " dB/oct") {
                    tilt = it
                    selectedPresetId = null
                }
                SliderSetting("Air shelf", air, -6f..6f, " dB") {
                    air = it
                    selectedPresetId = null
                }
            }
        }

        Card {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Curve model", style = MaterialTheme.typography.titleMedium)
                Text(
                    "The generated curve uses a low-frequency shelf, a bell-shaped ear-gain region, a logarithmic treble tilt and an optional high shelf.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Button(
            onClick = ::emitSave,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Generate and add target")
        }
    }
}

@Composable
private fun SliderSetting(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    decimals: Int = 1,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val shown = String.format(Locale.US, "%." + decimals + "f", value)
        Row {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(shown + unit, style = MaterialTheme.typography.labelLarge)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}

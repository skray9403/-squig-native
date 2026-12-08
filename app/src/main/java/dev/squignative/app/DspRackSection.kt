package dev.squignative.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import kotlin.math.abs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Collapsible Material 3 Expressive DSP Rack providing Wavelet & Poweramp EQ parity:
 * - Tone (Bass / Treble) + 9-Band Manual Graphic EQ + Auto Preamp Attenuator
 * - Continuous ISO 226 Equal Loudness
 * - L/R Channel Balance
 * - Bass Tuner (Natural / Transient / Sustain MBC) + Full Configurable Limiter
 * - Reverberation & Virtualizer
 * - ADB DUMP Enhanced Session Detection helper
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DspRackSection(
    config: DspRackConfig,
    hasDumpPermission: Boolean,
    onUpdate: (DspRackConfig) -> Unit,
    onCopyAdbCommand: () -> Unit
) {
    var expandToneGeq by remember { mutableStateOf(false) }
    var expandLoudnessBal by remember { mutableStateOf(false) }
    var expandBassLimiter by remember { mutableStateOf(false) }
    var expandSpatialDump by remember { mutableStateOf(false) }

    Text(
        text = "DSP Rack & Effects",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 4.dp)
    )

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        // Card 0: Tone (Bass/Treble), 9-Band Graphic EQ & Preamp Attenuator
        Surface(
            onClick = { expandToneGeq = !expandToneGeq },
            shape = groupedItemShape(0, 4),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text("Tone & 9-Band Graphic EQ", style = MaterialTheme.typography.titleSmall)
                            val activeSummary = buildList {
                                if (abs(config.bassToneDb) > 0.1f) add("Bass ${fmtSigned(config.bassToneDb)}")
                                if (abs(config.trebleToneDb) > 0.1f) add("Treble ${fmtSigned(config.trebleToneDb)}")
                                if (config.graphicEqEnabled) add("9-band ON")
                            }.joinToString(" · ").ifBlank { "Flat · Auto preamp ${if (config.autoPreampEnabled) "ON" else "OFF"}" }
                            Text(activeSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Icon(if (expandToneGeq) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                }

                AnimatedVisibility(visible = expandToneGeq) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SliderLabelRow("Bass tone (110 Hz)", "${fmtSigned(config.bassToneDb)} dB")
                        ExpressiveDspSlider(
                            value = config.bassToneDb,
                            onValueChange = { onUpdate(config.copy(bassToneDb = it)) },
                            valueRange = -12f..12f,
                            detentValue = 0f,
                            valueFormatter = { "${fmtSigned(it)} dB" }
                        )
                        SliderLabelRow("Treble tone (6.5 kHz)", "${fmtSigned(config.trebleToneDb)} dB")
                        ExpressiveDspSlider(
                            value = config.trebleToneDb,
                            onValueChange = { onUpdate(config.copy(trebleToneDb = it)) },
                            valueRange = -12f..12f,
                            detentValue = 0f,
                            valueFormatter = { "${fmtSigned(it)} dB" }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto preamp attenuator", style = MaterialTheme.typography.bodySmall)
                            ExpressiveSwitch(
                                checked = config.autoPreampEnabled,
                                onCheckedChange = { onUpdate(config.copy(autoPreampEnabled = it)) }
                            )
                        }
                        SliderLabelRow("Manual preamp offset", "${fmtSigned(config.manualPreampDb)} dB")
                        ExpressiveDspSlider(
                            value = config.manualPreampDb,
                            onValueChange = { onUpdate(config.copy(manualPreampDb = it)) },
                            valueRange = -12f..12f,
                            detentValue = 0f,
                            valueFormatter = { "${fmtSigned(it)} dB" }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("9-Band Graphic EQ", style = MaterialTheme.typography.titleSmall)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    onClick = {
                                        onUpdate(config.copy(graphicBandsDb = List(9) { 0f }, bassToneDb = 0f, trebleToneDb = 0f))
                                    },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        "Flat",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                                ExpressiveSwitch(
                                    checked = config.graphicEqEnabled,
                                    onCheckedChange = { onUpdate(config.copy(graphicEqEnabled = it)) }
                                )
                            }
                        }

                        if (config.graphicEqEnabled) {
                            DspRackMath.GRAPHIC_BAND_LABELS.forEachIndexed { idx, label ->
                                val db = config.graphicBandsDb.getOrElse(idx) { 0f }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "$label Hz",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.width(46.dp)
                                    )
                                    ExpressiveDspSlider(
                                        value = db,
                                        onValueChange = { v ->
                                            val next = config.graphicBandsDb.toMutableList()
                                            while (next.size < 9) next.add(0f)
                                            next[idx] = v
                                            onUpdate(config.copy(graphicBandsDb = next))
                                        },
                                        valueRange = -12f..12f,
                                        detentValue = 0f,
                                        valueFormatter = { "${fmtSigned(it)} dB" },
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = fmtSigned(db),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.width(38.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Card 1: Continuous ISO 226 Equal Loudness & L/R Channel Balance
        Surface(
            onClick = { expandLoudnessBal = !expandLoudnessBal },
            shape = groupedItemShape(1, 4),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Equal Loudness (ISO 226) & L/R Balance", style = MaterialTheme.typography.titleSmall)
                        val balText = when {
                            config.channelBalance < -0.02f -> "L ${(abs(config.channelBalance) * 100).roundToInt()}%"
                            config.channelBalance > 0.02f -> "R ${(config.channelBalance * 100).roundToInt()}%"
                            else -> "Center"
                        }
                        val eqL = if (config.equalLoudnessEnabled) "ISO 226 ON (<${config.equalLoudnessThreshold}%)" else "ISO 226 OFF"
                        Text("$eqL · Balance: $balText", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(if (expandLoudnessBal) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                }

                AnimatedVisibility(visible = expandLoudnessBal) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("ISO 226 Equal Loudness", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "ISO 226:2003 contour estimated from Android volume % (not calibrated SPL)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            ExpressiveSwitch(
                                checked = config.equalLoudnessEnabled,
                                onCheckedChange = { onUpdate(config.copy(equalLoudnessEnabled = it)) }
                            )
                        }
                        if (config.equalLoudnessEnabled) {
                            SliderLabelRow("Reference volume threshold", "${config.equalLoudnessThreshold}%")
                            ExpressiveDspSlider(
                                value = config.equalLoudnessThreshold.toFloat(),
                                onValueChange = { onUpdate(config.copy(equalLoudnessThreshold = it.roundToInt())) },
                                valueRange = 15f..100f,
                                valueFormatter = { "${it.roundToInt()}%" }
                            )
                            SliderLabelRow("Compensation strength", "${(config.equalLoudnessStrength * 100).roundToInt()}%")
                            ExpressiveDspSlider(
                                value = config.equalLoudnessStrength,
                                onValueChange = { onUpdate(config.copy(equalLoudnessStrength = it)) },
                                valueRange = 0f..1f,
                                valueFormatter = { "${(it * 100).roundToInt()}%" }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("L/R Channel Balance", style = MaterialTheme.typography.bodyMedium)
                            Surface(
                                onClick = { onUpdate(config.copy(channelBalance = 0f)) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Text(
                                    "Center",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                        ExpressiveDspSlider(
                            value = config.channelBalance,
                            onValueChange = { onUpdate(config.copy(channelBalance = it)) },
                            valueRange = -1f..1f,
                            detentValue = 0f,
                            detentRadius = 0.06f,
                            valueFormatter = { v ->
                                if (abs(v) < 0.01f) "Center"
                                else String.format(Locale.US, "%+.0f%%", v * 100f)
                            }
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Left", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("0 (Center)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Right", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Card 2: Bass Tuner (Natural / Transient / Sustain MBC) & Full Configurable Limiter
        Surface(
            onClick = { expandBassLimiter = !expandBassLimiter },
            shape = groupedItemShape(2, 4),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bass Tuner & Limiter", style = MaterialTheme.typography.titleSmall)
                        val bassTxt = if (config.bassTunerEnabled) "Bass ${config.bassTunerMode.label} (${fmtSigned(config.bassTunerPostGainDb)} dB)" else "Bass Tuner OFF"
                        val limTxt = if (config.limiterEnabled) "Limiter ${String.format(Locale.US, "%.1f", config.limiterThresholdDb)} dB" else "Limiter OFF"
                        Text("$bassTxt · $limTxt", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(if (expandBassLimiter) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                }

                AnimatedVisibility(visible = expandBassLimiter) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Bass Tuner (MBC)", style = MaterialTheme.typography.bodyMedium)
                            ExpressiveSwitch(
                                checked = config.bassTunerEnabled,
                                onCheckedChange = { onUpdate(config.copy(bassTunerEnabled = it)) }
                            )
                        }
                        if (config.bassTunerEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                BassTunerMode.entries.forEach { mode ->
                                    val sel = config.bassTunerMode == mode
                                    Surface(
                                        onClick = { onUpdate(config.copy(bassTunerMode = mode)) },
                                        shape = CircleShape,
                                        color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = mode.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                            SliderLabelRow("Cutoff frequency", "${config.bassTunerCutoffHz.roundToInt()} Hz")
                            ExpressiveDspSlider(
                                value = config.bassTunerCutoffHz,
                                onValueChange = { onUpdate(config.copy(bassTunerCutoffHz = it)) },
                                valueRange = 60f..200f,
                                valueFormatter = { "${it.roundToInt()} Hz" }
                            )
                            SliderLabelRow("Bass post-gain", "${fmtSigned(config.bassTunerPostGainDb)} dB")
                            ExpressiveDspSlider(
                                value = config.bassTunerPostGainDb,
                                onValueChange = { onUpdate(config.copy(bassTunerPostGainDb = it)) },
                                valueRange = -9f..9f,
                                detentValue = 0f,
                                valueFormatter = { "${fmtSigned(it)} dB" }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Output Limiter", style = MaterialTheme.typography.bodyMedium)
                            ExpressiveSwitch(
                                checked = config.limiterEnabled,
                                onCheckedChange = { onUpdate(config.copy(limiterEnabled = it)) }
                            )
                        }
                        if (config.limiterEnabled) {
                            SliderLabelRow("Threshold", "${String.format(Locale.US, "%.1f", config.limiterThresholdDb)} dB")
                            ExpressiveDspSlider(
                                value = config.limiterThresholdDb,
                                onValueChange = { onUpdate(config.copy(limiterThresholdDb = it)) },
                                valueRange = -20f..0f,
                                valueFormatter = { String.format(Locale.US, "%.1f dB", it) }
                            )
                            SliderLabelRow("Attack / Release", "${config.limiterAttackMs.roundToInt()} ms / ${config.limiterReleaseMs.roundToInt()} ms")
                            ExpressiveDspSlider(
                                value = config.limiterAttackMs,
                                onValueChange = { onUpdate(config.copy(limiterAttackMs = it)) },
                                valueRange = 1f..50f,
                                valueFormatter = { "${it.roundToInt()} ms" }
                            )
                            ExpressiveDspSlider(
                                value = config.limiterReleaseMs,
                                onValueChange = { onUpdate(config.copy(limiterReleaseMs = it)) },
                                valueRange = 10f..300f,
                                valueFormatter = { "${it.roundToInt()} ms" }
                            )
                            SliderLabelRow("Ratio / Post-gain", "${String.format(Locale.US, "%.1f", config.limiterRatio)}:1 · ${fmtSigned(config.limiterPostGainDb)} dB")
                            ExpressiveDspSlider(
                                value = config.limiterRatio,
                                onValueChange = { onUpdate(config.copy(limiterRatio = it)) },
                                valueRange = 1f..10f,
                                valueFormatter = { String.format(Locale.US, "%.1f:1", it) }
                            )
                            ExpressiveDspSlider(
                                value = config.limiterPostGainDb,
                                onValueChange = { onUpdate(config.copy(limiterPostGainDb = it)) },
                                valueRange = -6f..6f,
                                detentValue = 0f,
                                valueFormatter = { "${fmtSigned(it)} dB" }
                            )
                        }
                    }
                }
            }
        }

        // Card 3: Reverberation, Virtualizer & ADB DUMP Enhanced Session Detection
        Surface(
            onClick = { expandSpatialDump = !expandSpatialDump },
            shape = groupedItemShape(3, 4),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Column {
                            Text("Reverb, Virtualizer & ADB Detection", style = MaterialTheme.typography.titleSmall)
                            val dumpTxt = if (hasDumpPermission) "DUMP active" else "Standard sessions"
                            Text(
                                "Reverb: ${config.reverbPreset.label} · Virt: ${if (config.virtualizerEnabled) "${(config.virtualizerStrength * 100).roundToInt()}%" else "Off"} · $dumpTxt",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(if (expandSpatialDump) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                }

                AnimatedVisibility(visible = expandSpatialDump) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Reverberation", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ReverbPresetOption.entries) { preset ->
                                val sel = config.reverbPreset == preset
                                Surface(
                                    onClick = { onUpdate(config.copy(reverbPreset = preset)) },
                                    shape = CircleShape,
                                    color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Virtualizer (Stereo Widening)", style = MaterialTheme.typography.bodyMedium)
                            ExpressiveSwitch(
                                checked = config.virtualizerEnabled,
                                onCheckedChange = { onUpdate(config.copy(virtualizerEnabled = it)) }
                            )
                        }
                        if (config.virtualizerEnabled) {
                            SliderLabelRow("Virtualizer strength", "${(config.virtualizerStrength * 100).roundToInt()}%")
                            ExpressiveDspSlider(
                                value = config.virtualizerStrength,
                                onValueChange = { onUpdate(config.copy(virtualizerStrength = it)) },
                                valueRange = 0f..1f,
                                valueFormatter = { "${(it * 100).roundToInt()}%" }
                            )
                        }

                        // ADB DUMP Enhanced Session Detection
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (hasDumpPermission) "Enhanced session detection: Active (DUMP granted)"
                                    else "Enhanced session detection (ADB DUMP)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (hasDumpPermission) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (hasDumpPermission) "Squig Native automatically detects YouTube, browsers, and stubborn players."
                                    else "Optional one-time ADB grant lets Squig Native catch players that don't announce audio sessions (like YouTube or Chrome).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!hasDumpPermission) {
                                    FilledTonalButton(
                                        onClick = onCopyAdbCommand,
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Copy ADB DUMP command")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SliderLabelRow(label: String, valueText: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        OdometerText(
            text = valueText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

private fun fmtSigned(v: Float): String =
    String.format(Locale.US, if (v >= 0f) "+%.1f" else "%.1f", v)

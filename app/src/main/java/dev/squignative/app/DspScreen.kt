package dev.squignative.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Dedicated DSP Tab (replaces Target tab in the bottom dock):
 * - System-Wide EQ (Bluetooth / USB-C / 3.5 mm) + Modes + Volume-level auto-switching + Saved slots
 * - Full Wavelet / Poweramp DSP Rack (Tone & 9-Band GEQ, ISO 226 Equal Loudness, L/R Balance,
 *   MBC Bass Tuner, Full Limiter, Reverb, Virtualizer, ADB DUMP session detection)
 */
@Composable
fun DspScreen(
    externalToggleTrigger: Int = 0,
    bottomPadding: Dp = 96.dp,
    onShowMessage: (String) -> Unit,
    onFabCollapseChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val thresholdPx = with(LocalDensity.current) { MotionTokens.FabCollapseScrollThreshold.toPx() }
    LaunchedEffect(scrollState.value) {
        onFabCollapseChange(scrollState.value > thresholdPx)
    }

    val systemEqStatus by SystemEqService.status.collectAsState()
    var detectedOutput by remember { mutableStateOf(SystemEqService.probeCurrentOutput(context)) }
    var liveVolumePercent by remember { mutableIntStateOf(SystemEqService.probeVolumePercent(context)) }
    var autoSwitchEnabled by remember { mutableStateOf(DeviceProfileStore.loadAutoSwitchEnabled(context)) }
    var savedProfiles by remember { mutableStateOf(DeviceProfileStore.loadProfiles(context)) }
    var selectedMode by remember { mutableStateOf(DeviceProfileStore.loadActiveMode(context)) }
    var selectedVolumeTier by remember { mutableStateOf(VolumeTier.ANY) }
    var dspConfig by remember { mutableStateOf(DspRackStore.load(context)) }

    // Reload profiles whenever screen enters composition (e.g. after applying from EQ Studio)
    LaunchedEffect(Unit) {
        savedProfiles = DeviceProfileStore.loadProfiles(context)
        detectedOutput = SystemEqService.probeCurrentOutput(context)
        liveVolumePercent = SystemEqService.probeVolumePercent(context)
        dspConfig = DspRackStore.load(context)
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        SystemEqService.start(context)
    }

    fun startSystemEq() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            SystemEqService.start(context)
        }
    }

    var lastHandledToggle by remember { mutableIntStateOf(externalToggleTrigger) }
    LaunchedEffect(externalToggleTrigger) {
        if (externalToggleTrigger > lastHandledToggle) {
            lastHandledToggle = externalToggleTrigger
            detectedOutput = SystemEqService.probeCurrentOutput(context)
            liveVolumePercent = SystemEqService.probeVolumePercent(context)
            if (systemEqStatus.running) {
                SystemEqService.toggleBypass(context)
                onShowMessage(if (systemEqStatus.eqEnabled) "System EQ bypassed." else "System EQ enabled.")
            } else {
                startSystemEq()
                onShowMessage("System EQ started.")
            }
        }
    }

    fun bindActiveProfileToSlot() {
        val active = systemEqStatus.activeProfile ?: savedProfiles.firstOrNull()
        if (active == null) {
            onShowMessage("Solve and apply an AutoEQ in the EQ tab first.")
            return
        }
        val out = if (systemEqStatus.running) systemEqStatus.connectedOutput else detectedOutput
        val existing = savedProfiles.toMutableList()
        existing.removeAll {
            it.boundDeviceKey == out.deviceKey &&
                it.modeName.equals(selectedMode, ignoreCase = true) &&
                it.volumeTier == selectedVolumeTier
        }
        val bound = active.copy(
            id = java.util.UUID.randomUUID().toString(),
            boundDeviceKey = out.deviceKey,
            boundDeviceLabel = out.label,
            modeName = selectedMode,
            volumeTier = selectedVolumeTier
        )
        existing.add(0, bound)
        savedProfiles = existing
        DeviceProfileStore.saveProfiles(context, existing)
        DeviceProfileStore.saveActiveMode(context, selectedMode)
        DeviceProfileStore.savePrefs(context, bound.id, dspConfig.limiterEnabled, autoSwitchEnabled)
        if (!systemEqStatus.running) startSystemEq() else SystemEqService.refresh(context)
        onShowMessage("Bound to ${out.label} ($selectedMode · ${selectedVolumeTier.shortLabel})")
    }

    val liveOutput = if (systemEqStatus.running) systemEqStatus.connectedOutput else detectedOutput
    val displayedVol = if (systemEqStatus.running) systemEqStatus.volumePercent else liveVolumePercent
    val currentVolTier = VolumeTier.forPercent(displayedVol)
    val sysCardCount = if (savedProfiles.isNotEmpty()) 3 else 2

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "System-Wide EQ (All Apps)",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // Card 0: Output status, Master Switch, Mode Pills, Volume Tier, Bind Slot
            Surface(
                shape = groupedItemShape(0, sysCardCount),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = if (systemEqStatus.running && systemEqStatus.eqEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${liveOutput.transport} · ${liveOutput.label}",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (systemEqStatus.running) {
                                    val stateTxt = when {
                                        !systemEqStatus.hasEffectControl -> "Preempted by another EQ"
                                        !systemEqStatus.eqEnabled -> "Bypassed"
                                        else -> systemEqStatus.activeProfile?.name ?: "No matching profile"
                                    }
                                    "$stateTxt · ${currentVolTier.shortLabel} ($displayedVol%)"
                                } else "Off · 3.5 mm, USB-C & Bluetooth · ${currentVolTier.shortLabel} ($displayedVol%)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        ExpressiveSwitch(
                            checked = systemEqStatus.running,
                            onCheckedChange = { on ->
                                detectedOutput = SystemEqService.probeCurrentOutput(context)
                                liveVolumePercent = SystemEqService.probeVolumePercent(context)
                                if (on) startSystemEq() else SystemEqService.stop(context)
                            }
                        )
                    }

                    // Mode switcher pills
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Mode",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(DeviceProfileStore.DEFAULT_MODES) { mode ->
                                val isSelected = selectedMode.equals(mode, ignoreCase = true)
                                Surface(
                                    onClick = {
                                        selectedMode = mode
                                        SystemEqService.setMode(context, mode)
                                    },
                                    shape = CircleShape,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = mode,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Volume-level rule pills
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Volume level rule",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            VolumeTier.entries.forEach { tier ->
                                val isSelected = selectedVolumeTier == tier
                                Surface(
                                    onClick = { selectedVolumeTier = tier },
                                    shape = CircleShape,
                                    color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = tier.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    FilledTonalButton(
                        onClick = ::bindActiveProfileToSlot,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 10.dp)
                    ) {
                        Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Bind active EQ to ${liveOutput.label} ($selectedMode · ${selectedVolumeTier.shortLabel})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Card 1: Quick Limiter & Auto-Switch toggles
            Surface(
                shape = groupedItemShape(1, sysCardCount),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Limiter", style = MaterialTheme.typography.bodySmall)
                        ExpressiveSwitch(
                            checked = dspConfig.limiterEnabled,
                            onCheckedChange = { on ->
                                dspConfig = dspConfig.copy(limiterEnabled = on)
                                DspRackStore.save(context, dspConfig)
                                DeviceProfileStore.savePrefs(context, systemEqStatus.activeProfile?.id, on, autoSwitchEnabled)
                                SystemEqService.refresh(context)
                            }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Auto-switch", style = MaterialTheme.typography.bodySmall)
                        ExpressiveSwitch(
                            checked = autoSwitchEnabled,
                            onCheckedChange = { on ->
                                autoSwitchEnabled = on
                                DeviceProfileStore.savePrefs(context, systemEqStatus.activeProfile?.id, dspConfig.limiterEnabled, on)
                                SystemEqService.refresh(context)
                            }
                        )
                    }
                }
            }

            // Card 2: Saved Mode & Volume Slots
            if (savedProfiles.isNotEmpty()) {
                Surface(
                    shape = groupedItemShape(2, sysCardCount),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Saved device, mode & volume slots (${savedProfiles.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        savedProfiles.take(8).forEach { prof ->
                            val isActive = systemEqStatus.activeProfile?.id == prof.id
                            Surface(
                                onClick = {
                                    selectedMode = prof.modeName
                                    selectedVolumeTier = prof.volumeTier
                                    DeviceProfileStore.saveActiveMode(context, prof.modeName)
                                    DeviceProfileStore.savePrefs(context, prof.id, dspConfig.limiterEnabled, autoSwitchEnabled)
                                    if (systemEqStatus.running) SystemEqService.refresh(context) else startSystemEq()
                                    onShowMessage("Activated ${prof.name}")
                                },
                                shape = MaterialTheme.shapes.small,
                                color = if (isActive) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = prof.name,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val devLabel = prof.boundDeviceLabel ?: "All devices"
                                        Text(
                                            text = "$devLabel · ${prof.modeName} · ${prof.volumeTier.shortLabel} (${prof.volumeTier.rangeLabel})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val updated = savedProfiles.filterNot { it.id == prof.id }
                                            savedProfiles = updated
                                            DeviceProfileStore.saveProfiles(context, updated)
                                            if (systemEqStatus.running) SystemEqService.refresh(context)
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Delete profile slot",
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Full Wavelet & Poweramp DSP Rack
        DspRackSection(
            config = dspConfig,
            hasDumpPermission = if (systemEqStatus.running) systemEqStatus.hasDumpPermission else SystemEqService.hasDumpPermission(context),
            onUpdate = { next ->
                dspConfig = next
                DspRackStore.save(context, next)
                DeviceProfileStore.savePrefs(context, systemEqStatus.activeProfile?.id, next.limiterEnabled, autoSwitchEnabled)
                SystemEqService.refresh(context)
            },
            onCopyAdbCommand = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(
                    ClipData.newPlainText("ADB DUMP command", "adb shell pm grant dev.squignative.app android.permission.DUMP")
                )
                onShowMessage("Copied ADB DUMP command to clipboard.")
            }
        )

        Spacer(Modifier.height(bottomPadding))
    }
}

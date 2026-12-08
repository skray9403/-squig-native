package dev.squignative.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import android.os.Build
import android.Manifest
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
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.rotate
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.Switch
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln

private data class ExportOption(
    val title: String,
    val note: String,
    val fileName: String,
    val buildContent: (ResponseCurve, ResponseCurve, PeqResult) -> String
)

private data class ManualGuideState(
    val title: String,
    val subtitle: String,
    val fileName: String,
    val rows: List<Triple<String, String, String>>,
    val rawText: String
)

private enum class SoundMode { NONE, MUSIC, PINK_NOISE, TONE }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EqScreen(
    curves: List<ResponseCurve>,
    selectedMeasurementId: String?,
    onSelectMeasurementId: (String?) -> Unit,
    selectedTargetId: String?,
    onSelectTargetId: (String?) -> Unit,
    externalCopyTrigger: Int = 0,
    bottomPadding: Dp = 96.dp,
    enabledSourceIds: List<String> = SquigCatalogSources.defaultBrowsableIds,
    onAddCurve: (ResponseCurve) -> Unit = {},
    onOpenDsp: () -> Unit = {},
    onShowMessage: (String) -> Unit,
    onFabCollapseChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val thresholdPx = with(LocalDensity.current) { MotionTokens.FabCollapseScrollThreshold.toPx() }
    LaunchedEffect(scrollState.value) {
        onFabCollapseChange(scrollState.value > thresholdPx)
    }

    // Native A/B Sound Lab engine
    val audioEngine = remember { AudioAbEngine(context) }
    DisposableEffect(Unit) {
        onDispose { audioEngine.release() }
    }

    var abUseEq by remember { mutableStateOf(false) }
    var activeSound by remember { mutableStateOf(SoundMode.NONE) }
    var loadedMusicName by remember { mutableStateOf<String?>(null) }
    var loudnessNorm by remember { mutableStateOf(true) }
    var masterVolume by remember { mutableFloatStateOf(0.85f) }
    var musicPosMs by remember { mutableIntStateOf(0) }
    var musicDurMs by remember { mutableIntStateOf(0) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var swapSpins by remember { mutableIntStateOf(0) }
    val swapRotation by animateFloatAsState(
        targetValue = swapSpins * 180f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "swap_rotate"
    )

    // System-Wide EQ Service state (Wavelet / Poweramp mode)
    val systemEqStatus by SystemEqService.status.collectAsState()
    var detectedOutput by remember { mutableStateOf(SystemEqService.probeCurrentOutput(context)) }
    var limiterEnabled by remember { mutableStateOf(DeviceProfileStore.loadLimiterEnabled(context)) }
    var autoSwitchEnabled by remember { mutableStateOf(DeviceProfileStore.loadAutoSwitchEnabled(context)) }
    var savedProfiles by remember { mutableStateOf(DeviceProfileStore.loadProfiles(context)) }
    var selectedMode by remember { mutableStateOf(DeviceProfileStore.loadActiveMode(context)) }
    var selectedVolumeTier by remember { mutableStateOf(VolumeTier.ANY) }
    var liveVolumePercent by remember { mutableIntStateOf(SystemEqService.probeVolumePercent(context)) }
    var dspConfig by remember { mutableStateOf(DspRackStore.load(context)) }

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

    // Collapsible Advanced AutoEQ constraints menu (hidden by default)
    var showAdvancedConstraints by remember { mutableStateOf(false) }
    var maxFilters by remember { mutableFloatStateOf(10f) }
    var maxFreqHz by remember { mutableFloatStateOf(8000f) }
    var maxGainDb by remember { mutableFloatStateOf(12f) }
    var qScale by remember { mutableFloatStateOf(1.0f) }
    var allowLowShelf by remember { mutableStateOf(true) }
    var allowHighShelf by remember { mutableStateOf(true) }

    var toneSlider by remember { mutableFloatStateOf(0.566f) }
    val toneHz = remember(toneSlider) { 20.0 * exp(toneSlider.toDouble() * ln(20000.0 / 20.0)) }

    LaunchedEffect(toneHz) { audioEngine.setToneFrequency(toneHz) }
    LaunchedEffect(abUseEq) { audioEngine.setEqEnabled(abUseEq) }
    LaunchedEffect(loudnessNorm) { audioEngine.setLoudnessNormalize(loudnessNorm) }
    LaunchedEffect(masterVolume) { audioEngine.setMasterVolume(masterVolume) }
    LaunchedEffect(activeSound, loadedMusicName) {
        while (loadedMusicName != null) {
            if (!isScrubbing) {
                val dur = audioEngine.durationMs()
                val pos = audioEngine.currentPositionMs()
                musicDurMs = dur
                musicPosMs = pos
                scrubFraction = if (dur > 0) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
            }
            delay(250)
        }
    }

    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Local track"
            loadedMusicName = name
            audioEngine.loadMusic(
                uri = uri,
                onPrepared = {
                    val playing = audioEngine.toggleMusicPlay()
                    activeSound = if (playing) SoundMode.MUSIC else SoundMode.NONE
                },
                onError = { onShowMessage(it) }
            )
        }
    }

    // Unified Curve Pool: ANY curve (earphone or target) can be chosen in EITHER dropdown
    val rawSourceCurve = curves.firstOrNull { it.id == selectedMeasurementId }
        ?: curves.firstOrNull { it.visible && it.kind == CurveKind.MEASUREMENT }
        ?: curves.firstOrNull()

    val rawTargetCurve = curves.firstOrNull { it.id == selectedTargetId && it.id != rawSourceCurve?.id }
        ?: curves.firstOrNull { it.id != rawSourceCurve?.id && it.visible }
        ?: curves.firstOrNull { it.id != rawSourceCurve?.id }

    var sourceChannel by remember(rawSourceCurve?.id) { mutableStateOf(rawSourceCurve?.channelMode ?: ChannelMode.AVG) }
    var targetChannel by remember(rawTargetCurve?.id) { mutableStateOf(rawTargetCurve?.channelMode ?: ChannelMode.AVG) }

    val sourceCurve = remember(rawSourceCurve, sourceChannel) {
        rawSourceCurve?.copy(channelMode = sourceChannel)
    }
    val targetCurve = remember(rawTargetCurve, targetChannel) {
        rawTargetCurve?.copy(channelMode = targetChannel)
    }

    var rigMatchOnly by remember { mutableStateOf(false) }
    var showOnlineRigSearch by remember { mutableStateOf(false) }
    var rigSearchQuery by remember { mutableStateOf("") }
    var rigOnlineMatches by remember { mutableStateOf<List<SquigCatalogRepository.RigOnlineMatch>>(emptyList()) }
    var rigSearchLoading by remember { mutableStateOf(false) }
    var rigDownloadingKey by remember { mutableStateOf<String?>(null) }

    val sourceRig = sourceCurve?.rigFamily ?: RigFamily.UNKNOWN
    val targetRig = targetCurve?.rigFamily ?: RigFamily.UNKNOWN
    val rigMatchedLocalCurves = remember(curves, sourceCurve?.id, sourceRig) {
        if (sourceRig == RigFamily.UNKNOWN) curves.filter { it.id != sourceCurve?.id }
        else curves.filter { it.id != sourceCurve?.id && it.rigFamily == sourceRig }
    }
    val matchDropdownCurves = if (rigMatchOnly && sourceRig != RigFamily.UNKNOWN) rigMatchedLocalCurves else curves

    fun triggerOnlineRigSearch(queryText: String = rigSearchQuery) {
        if (sourceRig == RigFamily.UNKNOWN) {
            onShowMessage("Selected curve has no known rig family.")
            return
        }
        showOnlineRigSearch = true
        rigSearchLoading = true
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching {
                    SquigCatalogRepository.searchRigMatchedOnline(context, sourceRig, enabledSourceIds, queryText)
                }.getOrDefault(emptyList())
            }
            rigOnlineMatches = found
            rigSearchLoading = false
        }
    }

    var showPairMatcherSheet by remember { mutableStateOf(false) }
    var pairSearchLoading by remember { mutableStateOf(false) }
    var pairSearchResult by remember { mutableStateOf<SquigCatalogRepository.RigPairSearchResult?>(null) }
    var pairDownloadingKey by remember { mutableStateOf<String?>(null) }

    fun triggerSameRigPairSearch() {
        val src = sourceCurve ?: return
        val tgt = targetCurve ?: return
        showPairMatcherSheet = true
        pairSearchLoading = true
        pairSearchResult = null
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    SquigCatalogRepository.findSameRigPairs(
                        context = context,
                        sourceName = src.name,
                        targetName = tgt.name,
                        sourceRig = sourceRig,
                        targetRig = targetRig,
                        preferredSourceIds = enabledSourceIds
                    )
                }.getOrDefault(
                    SquigCatalogRepository.RigPairSearchResult(emptyList(), emptyList(), emptyList())
                )
            }
            pairSearchResult = res
            pairSearchLoading = false
        }
    }

    var solvedResult by remember { mutableStateOf<PeqResult?>(null) }
    var solvedPairKey by remember { mutableStateOf<String?>(null) }
    val currentPairKey = remember(sourceCurve?.id, targetCurve?.id, sourceChannel, targetChannel) {
        if (sourceCurve != null && targetCurve != null) "${sourceCurve.id}:${sourceChannel.name}|${targetCurve.id}:${targetChannel.name}" else null
    }

    LaunchedEffect(currentPairKey) {
        if (currentPairKey != solvedPairKey) {
            solvedResult = null
            abUseEq = false
            audioEngine.setPeq(null)
        }
    }

    var showRigMismatchDialog by remember { mutableStateOf(false) }

    fun executeAutoEq() {
        val m = sourceCurve ?: return
        val t = targetCurve ?: return
        val constraints = EqConstraints(
            maxFilters = maxFilters.toInt().coerceIn(1, 10),
            maxFreqHz = maxFreqHz.toDouble(),
            maxGainDb = maxGainDb.toDouble(),
            qScale = qScale.toDouble(),
            allowLowShelf = allowLowShelf,
            allowHighShelf = allowHighShelf
        )
        val res = runCatching { EqGenerator.generate(m, t, constraints) }.getOrElse { err ->
            onShowMessage(err.message ?: "Could not solve AutoEQ for these curves.")
            return
        }
        solvedResult = res
        solvedPairKey = "${m.id}:${m.channelMode.name}|${t.id}:${t.channelMode.name}"
        abUseEq = true
        audioEngine.setPeq(res)
        onShowMessage("AutoEQ solved (${res.filters.size} bands).")
    }

    fun runAutoEq() {
        if (sourceRig != RigFamily.UNKNOWN && targetRig != RigFamily.UNKNOWN && sourceRig != targetRig) {
            showRigMismatchDialog = true
        } else {
            executeAutoEq()
        }
    }

    fun applySolvedToSystemEq(bindToCurrentDevice: Boolean) {
        val m = sourceCurve ?: return
        val t = targetCurve ?: return
        val res = solvedResult ?: runCatching { EqGenerator.generate(m, t) }.getOrElse { err ->
            onShowMessage(err.message ?: "Could not solve AutoEQ for these curves.")
            return
        }
        solvedResult = res
        val out = if (systemEqStatus.running) systemEqStatus.connectedOutput else detectedOutput
        val profileName = "${m.name.take(18)} → ${t.name.take(16)}"
        val targetDeviceKey = if (bindToCurrentDevice) out.deviceKey else null
        val targetDeviceLabel = if (bindToCurrentDevice) out.label else null
        val existing = savedProfiles.toMutableList()
        // Replace only an existing slot with the exact same (device, mode, volumeTier)
        existing.removeAll {
            it.boundDeviceKey == targetDeviceKey &&
                it.modeName.equals(selectedMode, ignoreCase = true) &&
                it.volumeTier == selectedVolumeTier
        }
        val profile = SavedEqProfile(
            name = profileName,
            preampDb = res.preampDb,
            filters = res.filters,
            boundDeviceKey = targetDeviceKey,
            boundDeviceLabel = targetDeviceLabel,
            modeName = selectedMode,
            volumeTier = selectedVolumeTier
        )
        existing.add(0, profile)
        savedProfiles = existing
        DeviceProfileStore.saveProfiles(context, existing)
        DeviceProfileStore.saveActiveMode(context, selectedMode)
        DeviceProfileStore.savePrefs(context, profile.id, limiterEnabled, autoSwitchEnabled)
        if (!systemEqStatus.running) {
            startSystemEq()
        } else {
            SystemEqService.refresh(context)
        }
        val slotDesc = "$selectedMode · ${selectedVolumeTier.shortLabel}"
        onShowMessage(
            if (bindToCurrentDevice) "Bound to ${out.label} ($slotDesc)"
            else "System EQ active ($slotDesc)"
        )
    }

    val postEqPoints = remember(sourceCurve, solvedResult) {
        val res = solvedResult
        if (sourceCurve != null && res != null) {
            EqGenerator.applyFilters(CurveMath.normalizeAt(sourceCurve.activePoints, res.referenceHz), res.filters)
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

    var lastHandledCopy by remember { mutableIntStateOf(externalCopyTrigger) }
    LaunchedEffect(externalCopyTrigger) {
        if (externalCopyTrigger > lastHandledCopy) {
            lastHandledCopy = externalCopyTrigger
            val active = solvedResult ?: run {
                if (sourceCurve != null && targetCurve != null) {
                    runCatching { EqGenerator.generate(sourceCurve, targetCurve) }.onFailure { err ->
                        onShowMessage(err.message ?: "Could not solve AutoEQ for these curves.")
                    }.getOrNull()?.also { res ->
                        solvedResult = res
                        solvedPairKey = currentPairKey
                        audioEngine.setPeq(res)
                    }
                } else null
            }
            if (active != null) {
                copyText("10-band PEQ", EqGenerator.parametricText(active))
            }
        }
    }

    val tonalFieldColors = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent
    )

    val directImportOptions = remember {
        listOf(
            ExportOption(
                title = "Wavelet (127-band GraphicEQ)",
                note = "Direct import: Wavelet → AutoEq → Import .txt",
                fileName = "SquigNative_Wavelet_GraphicEQ.txt"
            ) { m, t, _ -> EqGenerator.graphicEqText(m, t) },
            ExportOption(
                title = "Poweramp EQ / JamesDSP (PEQ)",
                note = "Standard 10-band parametric EQ .txt import",
                fileName = "SquigNative_Generic_PEQ.txt"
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
        // Row 1: Full-width borderless tonal My device selector (zero name truncation)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExposedDropdownMenuBox(
                expanded = measExpanded,
                onExpandedChange = { if (curves.isNotEmpty()) measExpanded = it },
                modifier = Modifier.weight(1f)
            ) {
                TextField(
                    value = sourceCurve?.name ?: "Select device",
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("My device") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = measExpanded) },
                    shape = MaterialTheme.shapes.medium,
                    colors = tonalFieldColors,
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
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
                                if (item.id == targetCurve?.id) onSelectTargetId(sourceCurve?.id)
                                onSelectMeasurementId(item.id)
                                measExpanded = false
                            }
                        )
                    }
                }
            }

            FilledTonalIconButton(
                onClick = {
                    swapSpins += 1
                    val oldM = sourceCurve?.id
                    val oldT = targetCurve?.id
                    onSelectMeasurementId(oldT)
                    onSelectTargetId(oldM)
                },
                enabled = sourceCurve != null && targetCurve != null,
                modifier = Modifier.size(48.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(Icons.Rounded.SwapVert, contentDescription = "Swap device and target", modifier = Modifier.rotate(swapRotation))
            }
        }

        // Row 2: Match to dropdown + compact Squig.link-style Auto EQ button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExposedDropdownMenuBox(
                expanded = targetExpanded,
                onExpandedChange = { if (curves.size >= 2) targetExpanded = it },
                modifier = Modifier.weight(1f)
            ) {
                TextField(
                    value = targetCurve?.name ?: "Select target",
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Match to (device or target)") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = targetExpanded) },
                    shape = MaterialTheme.shapes.medium,
                    colors = tonalFieldColors,
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = targetExpanded,
                    onDismissRequest = { targetExpanded = false }
                ) {
                    if (matchDropdownCurves.isEmpty() && rigMatchOnly) {
                        DropdownMenuItem(
                            text = { Text("No local ${sourceRig.shortBadge} curves · Tap to search online") },
                            onClick = {
                                targetExpanded = false
                                triggerOnlineRigSearch("")
                            }
                        )
                    } else {
                        matchDropdownCurves.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val rigTag = if (item.rigFamily != RigFamily.UNKNOWN) " · ${item.rigFamily.shortBadge}" else ""
                                        Text(
                                            text = (if (item.kind == CurveKind.TARGET) "Target" else item.source) + rigTag,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                onClick = {
                                    if (item.id == sourceCurve?.id) onSelectMeasurementId(targetCurve?.id)
                                    onSelectTargetId(item.id)
                                    targetExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            FilledTonalButton(
                onClick = ::runAutoEq,
                enabled = sourceCurve != null && targetCurve != null,
                shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
            ) {
                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Auto EQ")
            }
        }

        if (sourceCurve != null && targetCurve != null) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (sourceRig != RigFamily.UNKNOWN) {
                    item {
                        Surface(
                            onClick = {
                                val next = !rigMatchOnly
                                rigMatchOnly = next
                                if (next) {
                                    if (rigMatchedLocalCurves.isNotEmpty()) {
                                        if (targetRig != sourceRig) {
                                            onSelectTargetId(rigMatchedLocalCurves.first().id)
                                        }
                                        onShowMessage("Filtered to ${sourceRig.shortBadge} rig (${rigMatchedLocalCurves.size} local)")
                                    } else {
                                        onShowMessage("No local ${sourceRig.shortBadge} matches — searching online…")
                                        triggerOnlineRigSearch("")
                                    }
                                } else {
                                    showOnlineRigSearch = false
                                }
                            },
                            shape = CircleShape,
                            color = if (rigMatchOnly) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Verified,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                    tint = if (rigMatchOnly) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Rig match · ${sourceRig.shortBadge}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (rigMatchOnly) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    if (rigMatchOnly) {
                        item {
                            Surface(
                                onClick = { triggerOnlineRigSearch(rigSearchQuery) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Public,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = "Search ${sourceRig.shortBadge} online",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    } else if (targetRig != RigFamily.UNKNOWN && targetRig != sourceRig) {
                        item {
                            val rigPillInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = { triggerSameRigPairSearch() },
                                interactionSource = rigPillInteraction,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier
                                    .expressivePress(rigPillInteraction, pressedScale = 0.94f)
                                    .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                            ) {
                                Text(
                                    text = "Rig mismatch: ${sourceRig.shortBadge} vs ${targetRig.shortBadge} · Match rig",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
                if (sourceCurve.hasStereoChannels) {
                    item {
                        Surface(
                            onClick = { sourceChannel = sourceChannel.next() },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "Device: ${sourceChannel.shortLabel}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                if (targetCurve.hasStereoChannels) {
                    item {
                        Surface(
                            onClick = { targetChannel = targetChannel.next() },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "Match: ${targetChannel.shortLabel}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Inline online rig-matched search panel (auto-opens when Rig Match finds nothing locally)
            AnimatedVisibility(visible = showOnlineRigSearch && sourceRig != RigFamily.UNKNOWN) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Online ${sourceRig.shortBadge} matches",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Filtered strictly to ${sourceRig.label} sources",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { showOnlineRigSearch = false },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close online rig search", modifier = Modifier.size(18.dp))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextField(
                                value = rigSearchQuery,
                                onValueChange = { rigSearchQuery = it },
                                singleLine = true,
                                placeholder = { Text("Search ${sourceRig.shortBadge} target or model") },
                                shape = CircleShape,
                                colors = tonalFieldColors,
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalIconButton(
                                onClick = { triggerOnlineRigSearch(rigSearchQuery) }
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = "Search online")
                            }
                        }

                        if (rigSearchLoading) {
                            ExpressiveLoadingBar(label = "Searching ${sourceRig.shortBadge}…")
                        } else if (rigOnlineMatches.isEmpty()) {
                            Text(
                                text = "No online ${sourceRig.shortBadge} matches found for that query.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            rigOnlineMatches.take(8).forEach { match ->
                                val key = "${match.source.id}:${match.title}"
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(match.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(match.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        FilledTonalButton(
                                            onClick = {
                                                rigDownloadingKey = key
                                                scope.launch {
                                                    val downloaded = withContext(Dispatchers.IO) {
                                                        runCatching {
                                                            if (match.isTarget && match.targetEntry != null) {
                                                                SquigCatalogRepository.loadTarget(context, match.source, match.targetEntry)
                                                            } else if (match.deviceEntry != null) {
                                                                SquigCatalogRepository.loadMeasurement(context, match.source, match.deviceEntry).firstOrNull()
                                                            } else null
                                                        }.getOrNull()
                                                    }
                                                    rigDownloadingKey = null
                                                    if (downloaded != null) {
                                                        onAddCurve(downloaded)
                                                        onSelectTargetId(downloaded.id)
                                                        showOnlineRigSearch = false
                                                        onShowMessage("Loaded ${downloaded.name} (${downloaded.rigFamily.shortBadge})")
                                                    } else {
                                                        onShowMessage("Could not download ${match.title}.")
                                                    }
                                                }
                                            },
                                            enabled = rigDownloadingKey == null,
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text(if (rigDownloadingKey == key) "…" else "+ Match")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Collapsible hidden menu for Advanced AutoEQ Constraints
            Surface(
                onClick = { showAdvancedConstraints = !showAdvancedConstraints },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("AutoEQ constraints", style = MaterialTheme.typography.titleSmall)
                        }
                        Icon(
                            if (showAdvancedConstraints) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Toggle AutoEQ constraints"
                        )
                    }
                    AnimatedVisibility(visible = showAdvancedConstraints) {
                        Column(
                            modifier = Modifier.padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Max filters", style = MaterialTheme.typography.bodySmall)
                                Text("${maxFilters.toInt()}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            ExpressiveDspSlider(
                                value = maxFilters,
                                onValueChange = { maxFilters = it },
                                valueRange = 3f..10f,
                                steps = 6,
                                valueFormatter = { "${it.toInt()} bands" }
                            )

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Max frequency", style = MaterialTheme.typography.bodySmall)
                                OdometerText("${maxFreqHz.toInt()} Hz", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            ExpressiveDspSlider(
                                value = maxFreqHz,
                                onValueChange = { maxFreqHz = it },
                                valueRange = 4000f..20000f,
                                valueFormatter = { "${it.toInt()} Hz" }
                            )

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Max gain", style = MaterialTheme.typography.bodySmall)
                                OdometerText("±${String.format(Locale.US, "%.1f", maxGainDb)} dB", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            ExpressiveDspSlider(
                                value = maxGainDb,
                                onValueChange = { maxGainDb = it },
                                valueRange = 3f..12f,
                                valueFormatter = { "±${String.format(Locale.US, "%.1f", it)} dB" }
                            )

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Q tightness", style = MaterialTheme.typography.bodySmall)
                                OdometerText("${String.format(Locale.US, "%.2f", qScale)}×", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            ExpressiveDspSlider(
                                value = qScale,
                                onValueChange = { qScale = it },
                                valueRange = 0.5f..2.0f,
                                detentValue = 1.0f,
                                detentRadius = 0.06f,
                                valueFormatter = { "${String.format(Locale.US, "%.2f", it)}×" }
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Low shelf (LSC) & High shelf (HSC)", style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("LSC", style = MaterialTheme.typography.labelSmall)
                                    Switch(checked = allowLowShelf, onCheckedChange = { allowLowShelf = it })
                                    Text("HSC", style = MaterialTheme.typography.labelSmall)
                                    Switch(checked = allowHighShelf, onCheckedChange = { allowHighShelf = it })
                                }
                            }
                        }
                    }
                }
            }

            // Hero Before / After EQ Overlay Chart (extraLarge 28dp shape)
            ResponseChart(
                curves = listOf(sourceCurve, targetCurve.copy(kind = CurveKind.TARGET)),
                smoothing = 0.094f,
                normalized = true,
                chartHeight = 166.dp,
                headerLabel = solvedResult?.let {
                    String.format(Locale.US, "RMS %.2f → %.2f dB", it.rmsErrorBeforeDb, it.rmsErrorAfterDb)
                } ?: "Tap Auto EQ to calculate correction",
                badgeLabel = solvedResult?.let {
                    String.format(Locale.US, "Preamp %.1f dB", it.preampDb)
                },
                badgeIsTertiary = true,
                postEqPoints = postEqPoints,
                interactive = true
            )

            // Sleek 1-tap bridge to the dedicated DSP tab (System-Wide EQ & Effects live in the DSP tab)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { applySolvedToSystemEq(bindToCurrentDevice = false) },
                    enabled = solvedResult != null,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Apply to System DSP", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onOpenDsp,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Open DSP")
                }
            }

            // 1-Click Hook to SpaceTravel Link (imports full PEQ and applies to connected earbuds/headset)
            FilledTonalButton(
                onClick = {
                    val active = solvedResult ?: return@FilledTonalButton
                    val apo = EqGenerator.parametricText(active)
                    val uri = Uri.parse("spacetravellink://import-eq")
                        .buildUpon()
                        .appendQueryParameter("apo", apo)
                        .appendQueryParameter("apply", "true")
                        .build()
                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching {
                        context.startActivity(intent)
                        onShowMessage("Sent full EQ to SpaceTravel Link!")
                    }.onFailure {
                        copyText("Equalizer APO", apo)
                        onShowMessage("SpaceTravel Link not found — copied APO to clipboard.")
                    }
                },
                enabled = solvedResult != null,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 11.dp)
            ) {
                Icon(Icons.Rounded.BluetoothConnected, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text("1-Click Send EQ to SpaceTravel Link", maxLines = 1)
            }

            // Native A/B Sound Tools Lab (Music + Pink Noise + Tone Generator)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "A/B Sound Lab",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                ExpressiveConnectedButtonGroup(
                    options = listOf("A · Raw", "B · EQ"),
                    selectedIndex = if (abUseEq) 1 else 0,
                    onSelect = { idx -> abUseEq = (idx == 1) },
                    enabledIndices = if (solvedResult != null) setOf(0, 1) else setOf(0),
                    compact = true
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                // Row 0: Volume Normalization + Manual Volume Slider
                Surface(
                    shape = groupedItemShape(0, 4),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Volume normalization", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Symmetric RMS level matching (A ↔ B)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = loudnessNorm, onCheckedChange = { loudnessNorm = it })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            ExpressiveDspSlider(
                                value = masterVolume,
                                onValueChange = { masterVolume = it },
                                valueRange = 0f..1f,
                                valueFormatter = { "${(it * 100).toInt()}%" },
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${(masterVolume * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Row 1: Local Music A/B + Scrub bar with timestamps
                Surface(
                    shape = groupedItemShape(1, 4),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = loadedMusicName ?: "Test with local music",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (activeSound == SoundMode.MUSIC) {
                                        if (abUseEq) "Playing · B (EQ active)" else "Playing · A (Original)"
                                    } else "Pick MP3/FLAC/WAV to compare A vs B",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (loadedMusicName != null) {
                                FilledTonalIconButton(
                                    onClick = {
                                        val playing = audioEngine.toggleMusicPlay()
                                        activeSound = if (playing) SoundMode.MUSIC else SoundMode.NONE
                                    }
                                ) {
                                    Icon(
                                        if (activeSound == SoundMode.MUSIC) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = "Play or pause music"
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = { musicPicker.launch(arrayOf("audio/*")) },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) { Text(if (loadedMusicName == null) "+ Music" else "Change") }
                        }
                        if (loadedMusicName != null && musicDurMs > 0) {
                            fun fmtMs(ms: Int): String {
                                val sec = (ms / 1000).coerceAtLeast(0)
                                return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
                            }
                            Slider(
                                value = scrubFraction,
                                onValueChange = {
                                    isScrubbing = true
                                    scrubFraction = it
                                },
                                onValueChangeFinished = {
                                    audioEngine.seekTo((scrubFraction * musicDurMs).toInt())
                                    isScrubbing = false
                                },
                                valueRange = 0f..1f
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    fmtMs(if (isScrubbing) (scrubFraction * musicDurMs).toInt() else musicPosMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    fmtMs(musicDurMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Row 2: Pink Noise A/B
                Surface(
                    shape = groupedItemShape(2, 4),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Pink Noise", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (activeSound == SoundMode.PINK_NOISE) {
                                    if (abUseEq) "Playing · B (Biquad EQ)" else "Playing · A (Flat)"
                                } else "Wideband tonal balance check",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalIconButton(
                            onClick = {
                                if (activeSound == SoundMode.PINK_NOISE) {
                                    audioEngine.stopSynth()
                                    activeSound = SoundMode.NONE
                                } else {
                                    audioEngine.startPinkNoise(scope)
                                    activeSound = SoundMode.PINK_NOISE
                                }
                            }
                        ) {
                            Icon(
                                if (activeSound == SoundMode.PINK_NOISE) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play or pause pink noise"
                            )
                        }
                    }
                }

                // Row 3: Sine Tone Generator (20 Hz - 20 kHz)
                Surface(
                    shape = groupedItemShape(3, 4),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Tone Generator", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (toneHz >= 1000.0) String.format(Locale.US, "%.2f kHz", toneHz / 1000.0)
                                    else String.format(Locale.US, "%.0f Hz", toneHz),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            FilledTonalIconButton(
                                onClick = {
                                    if (activeSound == SoundMode.TONE) {
                                        audioEngine.stopSynth()
                                        activeSound = SoundMode.NONE
                                    } else {
                                        audioEngine.startTone(scope)
                                        activeSound = SoundMode.TONE
                                    }
                                }
                            ) {
                                Icon(
                                    if (activeSound == SoundMode.TONE) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "Play or pause tone"
                                )
                            }
                        }
                        ExpressiveDspSlider(
                            value = toneSlider,
                            onValueChange = { toneSlider = it },
                            valueRange = 0f..1f,
                            valueFormatter = { f ->
                                val hz = 20.0 * exp(f.toDouble() * ln(20000.0 / 20.0))
                                if (hz >= 1000.0) String.format(Locale.US, "%.2f kHz", hz / 1000.0)
                                else "${hz.toInt()} Hz"
                            }
                        )
                    }
                }
            }

            // Solved Filters & Exports (interactive expandable PEQ band rows)
            solvedResult?.let { result ->
                var expandedBandIdx by remember(result.filters.size) { mutableStateOf<Int?>(null) }

                fun updatePeqBand(bandIndex: Int, updated: PeqFilter) {
                    val nextFilters = result.filters.map { if (it.index == bandIndex) updated else it }
                    val peakBoost = EqGenerator.computePeakPositiveBoostDb(nextFilters)
                    val nextPreamp = if (peakBoost > 0.0) -(peakBoost + 0.1) else 0.0
                    val measNorm = CurveMath.normalizeAt(sourceCurve.activePoints, result.referenceHz)
                    val targNorm = CurveMath.normalizeAt(targetCurve.activePoints, result.referenceHz)
                    val postNorm = CurveMath.normalizeAt(EqGenerator.applyFilters(measNorm, nextFilters), result.referenceHz)
                    val lo = result.overlapMinHz.coerceAtLeast(20.0)
                    val hi = result.overlapMaxHz.coerceAtMost(20000.0).coerceAtLeast(lo + 1.0)
                    val nSamples = 96
                    var sumSq = 0.0
                    for (s in 0 until nSamples) {
                        val f = lo * exp(s.toDouble() / (nSamples - 1) * ln(hi / lo))
                        val diff = CurveMath.interpolate(postNorm, f) - CurveMath.interpolate(targNorm, f)
                        sumSq += diff * diff
                    }
                    val nextRms = sqrt(sumSq / nSamples)
                    val nextResult = result.copy(
                        preampDb = nextPreamp,
                        filters = nextFilters,
                        rmsErrorAfterDb = nextRms,
                        fullBandRmsAfterDb = nextRms
                    )
                    solvedResult = nextResult
                    audioEngine.setPeq(nextResult)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Solved filters (",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        OdometerText(
                            text = "${result.filters.size}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = ")",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "Tap band to tune",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (result.filters.isEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Curves are already within ±0.45 dB across all bands.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        result.filters.forEachIndexed { idx, filter ->
                            val isExpanded = expandedBandIdx == filter.index
                            val bandInteraction = remember(filter.index) { MutableInteractionSource() }
                            val filterTypes = FilterType.entries

                            Surface(
                                onClick = {
                                    expandedBandIdx = if (isExpanded) null else filter.index
                                },
                                interactionSource = bandInteraction,
                                shape = groupedItemShape(idx, result.filters.size),
                                color = if (isExpanded) {
                                    MaterialTheme.colorScheme.surfaceContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .expressivePress(bandInteraction, pressedScale = 0.97f)
                                    .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${filter.type.code} ${filter.index}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(0.85f)
                                        )
                                        Text(
                                            text = "${filter.frequencyHz.toInt()} Hz",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1.1f)
                                        )
                                        OdometerText(
                                            text = String.format(Locale.US, "%+.2f dB", filter.gainDb),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1.15f)
                                        )
                                        Text(
                                            text = String.format(Locale.US, "Q %.2f", filter.q),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(0.85f)
                                        )
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = if (isExpanded) "Collapse band" else "Expand band",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .padding(start = 6.dp)
                                                .size(18.dp)
                                        )
                                    }

                                    AnimatedVisibility(visible = isExpanded) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            // Connected M3 Expressive button group for Filter Type (PK / LSC / HSC)
                                            ExpressiveConnectedButtonGroup(
                                                options = filterTypes.map { it.code },
                                                selectedIndex = filterTypes.indexOf(filter.type).coerceAtLeast(0),
                                                onSelect = { typeIdx ->
                                                    updatePeqBand(filter.index, filter.copy(type = filterTypes[typeIdx]))
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )

                                            // Frequency slider (log scale 20 Hz - 20 kHz)
                                            val logFreqNorm = ((ln(filter.frequencyHz.coerceIn(20.0, 20000.0)) - ln(20.0)) / (ln(20000.0) - ln(20.0))).toFloat()
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Frequency", style = MaterialTheme.typography.bodySmall)
                                                OdometerText(
                                                    text = if (filter.frequencyHz >= 1000.0) {
                                                        String.format(Locale.US, "%.2f kHz", filter.frequencyHz / 1000.0)
                                                    } else {
                                                        "${filter.frequencyHz.toInt()} Hz"
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            ExpressiveDspSlider(
                                                value = logFreqNorm,
                                                onValueChange = { norm ->
                                                    val hz = 20.0 * exp(norm.toDouble() * ln(20000.0 / 20.0))
                                                    updatePeqBand(filter.index, filter.copy(frequencyHz = hz))
                                                },
                                                valueRange = 0f..1f,
                                                valueFormatter = { norm ->
                                                    val hz = 20.0 * exp(norm.toDouble() * ln(20000.0 / 20.0))
                                                    if (hz >= 1000.0) String.format(Locale.US, "%.2f kHz", hz / 1000.0)
                                                    else "${hz.toInt()} Hz"
                                                }
                                            )

                                            // Gain slider with 0 dB magnetic haptic detent
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Gain", style = MaterialTheme.typography.bodySmall)
                                                OdometerText(
                                                    text = String.format(Locale.US, "%+.2f dB", filter.gainDb),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            ExpressiveDspSlider(
                                                value = filter.gainDb.toFloat().coerceIn(-12f, 12f),
                                                onValueChange = { g ->
                                                    updatePeqBand(filter.index, filter.copy(gainDb = g.toDouble()))
                                                },
                                                valueRange = -12f..12f,
                                                detentValue = 0f,
                                                valueFormatter = { g -> String.format(Locale.US, "%+.1f dB", g) }
                                            )

                                            // Q factor slider
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Q factor", style = MaterialTheme.typography.bodySmall)
                                                OdometerText(
                                                    text = String.format(Locale.US, "Q %.2f", filter.q),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            ExpressiveDspSlider(
                                                value = filter.q.toFloat().coerceIn(0.4f, 8.0f),
                                                onValueChange = { q ->
                                                    updatePeqBand(filter.index, filter.copy(q = q.toDouble()))
                                                },
                                                valueRange = 0.4f..8.0f,
                                                valueFormatter = { q -> String.format(Locale.US, "Q %.2f", q) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "Push to Bluetooth hardware",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp)
                )
                val pushCardInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = {
                        val apo = EqExportEngine.toSpaceTravelLinkApo(result, sourceCurve, targetCurve)
                        val launched = SpaceTravelLinkBridge.launchPushEq(context, apo, autoApply = true)
                        if (!launched) {
                            SpaceTravelLinkBridge.launchShareFallback(context, apo)
                        }
                    },
                    interactionSource = pushCardInteraction,
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .expressivePress(pushCardInteraction, pressedScale = 0.97f)
                        .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "Space Travel Link (Moondrop & JBL)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "One-tap hardware EQ write for MOONDROP Space Travel 2 (GAIA SPP) and JBL Tune 520BT (Harman P3 BLE). Auto-fits 5 hardware bands.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        Button(
                            onClick = {
                                val apo = EqExportEngine.toSpaceTravelLinkApo(result, sourceCurve, targetCurve)
                                val launched = SpaceTravelLinkBridge.launchPushEq(context, apo, autoApply = true)
                                if (!launched) {
                                    SpaceTravelLinkBridge.launchShareFallback(context, apo)
                                }
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text("Push EQ", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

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
                                    Text("Save", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "Manual entry guides (companion apps)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp)
                )
                val manualApps = listOf(
                    Triple(
                        "Moondrop Link PEQ",
                        "Enter Fc / Gain / Q in Custom EQ (or use WebSerial Device PEQ on squig.link)",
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
                                                Triple("Band ${i + 1}", "${b.frequencyHz} Hz", String.format(Locale.US, "%+.1f dB", b.gainDb))
                                            }
                                            EqExportTarget.ROSELINK_OTHER -> EqExportEngine.toFixedBands(
                                                result,
                                                listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
                                            ).mapIndexed { i, b ->
                                                Triple("Band ${i + 1}", "${b.frequencyHz} Hz", String.format(Locale.US, "%+.1f dB", b.gainDb))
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
                                    Text("Guide", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Add at least two curves (any earphones or targets) to run AutoEQ and A/B audio testing.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp)
                )
            }
        }

        Spacer(Modifier.height(bottomPadding + 16.dp))
    }

    if (showRigMismatchDialog && sourceCurve != null && targetCurve != null) {
        AlertDialog(
            onDismissRequest = { showRigMismatchDialog = false },
            title = { Text("Rig mismatch (${sourceRig.shortBadge} vs ${targetRig.shortBadge})") },
            text = {
                Text(
                    "Your device was measured on ${sourceRig.label}, while the selected match uses ${targetRig.label}. " +
                        "AutoEQ across different measurement rigs can skew ear-gain and treble above 3 kHz."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showRigMismatchDialog = false
                    executeAutoEq()
                }) { Text("Run anyway") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showRigMismatchDialog = false
                    triggerSameRigPairSearch()
                }) { Text("Match rig") }
            }
        )
    }

    if (showPairMatcherSheet && sourceCurve != null && targetCurve != null) {
        ModalBottomSheet(
            onDismissRequest = { if (pairDownloadingKey == null) showPairMatcherSheet = false },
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
                Text(
                    text = "Match rig for selected pair",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "${sourceCurve.name} (${sourceRig.shortBadge}) ↔ ${targetCurve.name} (${targetRig.shortBadge})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (pairSearchLoading) {
                    ExpressiveLoadingBar(label = "Searching ${enabledSourceIds.size} databases for same-rig pairs…")
                } else {
                    val res = pairSearchResult
                    val pairs = res?.pairs.orEmpty()
                    if (pairs.isNotEmpty()) {
                        Text(
                            text = "${pairs.size} same-rig ${if (pairs.size == 1) "pair" else "pairs"} found",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        pairs.forEach { pair ->
                            val key = "${pair.rigFamily.name}|${pair.sourceDb.id}:${pair.sourceEntry.fileName}|${pair.targetDb.id}:${pair.targetEntry.fileName}"
                            val srcTitle = "${pair.sourceEntry.brand} ${pair.sourceEntry.model}".trim()
                            val tgtTitle = "${pair.targetEntry.brand} ${pair.targetEntry.model}".trim()
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (pair.sameDatabase) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = if (pair.sameDatabase) "${pair.rigFamily.shortBadge} · Same DB"
                                                else "${pair.rigFamily.shortBadge} · Same Rig",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (pair.sameDatabase) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                        Button(
                                            onClick = {
                                                pairDownloadingKey = key
                                                scope.launch {
                                                    val loaded = withContext(Dispatchers.IO) {
                                                        runCatching {
                                                            val sCurve = SquigCatalogRepository.loadMeasurement(
                                                                context, pair.sourceDb, pair.sourceEntry
                                                            ).firstOrNull()
                                                            val tCurve = SquigCatalogRepository.loadMeasurement(
                                                                context, pair.targetDb, pair.targetEntry
                                                            ).firstOrNull()
                                                            if (sCurve != null && tCurve != null) sCurve to tCurve else null
                                                        }.getOrNull()
                                                    }
                                                    pairDownloadingKey = null
                                                    if (loaded != null) {
                                                        onAddCurve(loaded.first)
                                                        onAddCurve(loaded.second)
                                                        onSelectMeasurementId(loaded.first.id)
                                                        onSelectTargetId(loaded.second.id)
                                                        showPairMatcherSheet = false
                                                        onShowMessage("Loaded ${pair.rigFamily.shortBadge} pair: ${loaded.first.name} → ${loaded.second.name}")
                                                    } else {
                                                        onShowMessage("Could not download that pair right now.")
                                                    }
                                                }
                                            },
                                            enabled = pairDownloadingKey == null,
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                                        ) {
                                            Text(if (pairDownloadingKey == key) "Loading…" else "Use pair")
                                        }
                                    }
                                    Text(
                                        text = "My device: $srcTitle",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = pair.sourceDb.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Match to: $tgtTitle",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = pair.targetDb.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "No shared rig found for these exact two models",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "These two devices were measured on different coupler families (${sourceRig.shortBadge} vs ${targetRig.shortBadge}) and don't both appear on a common rig across your enabled databases.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilledTonalButton(
                                    onClick = {
                                        showPairMatcherSheet = false
                                        rigMatchOnly = true
                                        triggerOnlineRigSearch("")
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Browse ${sourceRig.shortBadge} targets & models instead")
                                }
                            }
                        }

                        val tgtOnSrc = res?.targetOnSourceRig.orEmpty()
                        if (tgtOnSrc.isNotEmpty()) {
                            Text(
                                text = "Matches for ${targetCurve.name} on ${sourceRig.shortBadge}",
                                style = MaterialTheme.typography.titleSmall
                            )
                            tgtOnSrc.forEach { (db, entry) ->
                                val key = "t|${db.id}:${entry.fileName}"
                                val label = "${entry.brand} ${entry.model}".trim()
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(db.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        FilledTonalButton(
                                            onClick = {
                                                pairDownloadingKey = key
                                                scope.launch {
                                                    val loaded = withContext(Dispatchers.IO) {
                                                        runCatching { SquigCatalogRepository.loadMeasurement(context, db, entry).firstOrNull() }.getOrNull()
                                                    }
                                                    pairDownloadingKey = null
                                                    if (loaded != null) {
                                                        onAddCurve(loaded)
                                                        onSelectTargetId(loaded.id)
                                                        showPairMatcherSheet = false
                                                        onShowMessage("Loaded ${loaded.name} (${sourceRig.shortBadge})")
                                                    }
                                                }
                                            },
                                            enabled = pairDownloadingKey == null,
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                        ) {
                                            Text(if (pairDownloadingKey == key) "…" else "Use")
                                        }
                                    }
                                }
                            }
                        }

                        val srcOnTgt = res?.sourceOnTargetRig.orEmpty()
                        if (srcOnTgt.isNotEmpty()) {
                            Text(
                                text = "Matches for ${sourceCurve.name} on ${targetRig.shortBadge}",
                                style = MaterialTheme.typography.titleSmall
                            )
                            srcOnTgt.forEach { (db, entry) ->
                                val key = "s|${db.id}:${entry.fileName}"
                                val label = "${entry.brand} ${entry.model}".trim()
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(db.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        FilledTonalButton(
                                            onClick = {
                                                pairDownloadingKey = key
                                                scope.launch {
                                                    val loaded = withContext(Dispatchers.IO) {
                                                        runCatching { SquigCatalogRepository.loadMeasurement(context, db, entry).firstOrNull() }.getOrNull()
                                                    }
                                                    pairDownloadingKey = null
                                                    if (loaded != null) {
                                                        onAddCurve(loaded)
                                                        onSelectMeasurementId(loaded.id)
                                                        showPairMatcherSheet = false
                                                        onShowMessage("Loaded ${loaded.name} (${targetRig.shortBadge})")
                                                    }
                                                }
                                            },
                                            enabled = pairDownloadingKey == null,
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                        ) {
                                            Text(if (pairDownloadingKey == key) "…" else "Use")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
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
                    shape = MaterialTheme.shapes.large,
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
                                Text(slot, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(freq, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                                Text(valStr, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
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

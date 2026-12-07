package dev.squignative.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var pendingShare by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingShare = intent?.let(::extractIncomingText)
        setContent {
            SquigNativeApp(pendingShare) { pendingShare = null }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingShare = extractIncomingText(intent)
    }

    private fun extractIncomingText(intent: Intent): String? =
        intent.dataString ?: intent.getStringExtra(Intent.EXTRA_TEXT)
}

private enum class PrimaryTab(val title: String, val topBarTitle: String) {
    GRAPH("Graph", "Squig Native"),
    DSP("DSP", "DSP & System EQ"),
    EQ("EQ", "EQ Studio")
}

private enum class OverlayRoute {
    NONE,
    ADD_CURVE,
    TARGET_DESIGNER,
    SETTINGS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SquigNativeApp(pendingShare: String?, onShareConsumed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val systemDark = isSystemInDarkTheme()
    val snackbarHostState = remember { SnackbarHostState() }

    var settings by remember { mutableStateOf(CurveStore.loadSettings(context)) }
    val darkTheme = remember(settings.themeMode, systemDark) {
        when (settings.themeMode) {
            ThemeMode.SYSTEM -> systemDark
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
    }

    val curves = remember { mutableStateListOf<ResponseCurve>() }
    var curvesLoaded by remember { mutableStateOf(false) }
    var repositoryStats by remember { mutableStateOf(LocalRepositoryStats(0, 0, 0)) }

    LaunchedEffect(Unit) {
        val stored = CurveStore.loadCurves(context)
        if (stored.isEmpty()) curves.addAll(DemoData.samples()) else curves.addAll(stored)
        repositoryStats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
        curvesLoaded = true
    }

    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var overlayRoute by rememberSaveable { mutableStateOf(OverlayRoute.NONE) }
    var importAsTarget by rememberSaveable { mutableStateOf(false) }
    var isFabCollapsed by remember { mutableStateOf(false) }
    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }

    var selectedEqMeasurementId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedEqTargetId by rememberSaveable { mutableStateOf<String?>(null) }

    var saveTargetTrigger by remember { mutableIntStateOf(0) }
    var toggleDspTrigger by remember { mutableIntStateOf(0) }
    var copyEqTrigger by remember { mutableIntStateOf(0) }

    fun showMessage(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
        }
    }

    fun updateSettings(newSettings: AppSettings) {
        settings = newSettings
        CurveStore.saveSettings(context, newSettings)
    }

    fun recordRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        val updated = (listOf(clean) + settings.recentSearches.filterNot { it.equals(clean, ignoreCase = true) }).take(6)
        updateSettings(settings.copy(recentSearches = updated))
    }

    fun persistCurves() {
        if (!curvesLoaded) return
        val snapshot = curves.toList()
        scope.launch { CurveStore.saveCurves(context, snapshot) }
    }

    fun addCurve(curve: ResponseCurve, autoLimitVisibleToLastTwo: Boolean = false) {
        // Deduplicate by id or by (name + source) so re-downloading never creates duplicate rows
        curves.removeAll { it.id == curve.id || (it.name == curve.name && it.source == curve.source) }
        curves.add(0, curve.copy(visible = true))
        if (autoLimitVisibleToLastTwo) {
            // Keep only the 2 most recently added curves selected by default
            var kept = 0
            for (idx in curves.indices) {
                val c = curves[idx]
                if (kept < 2) {
                    if (!c.visible) curves[idx] = c.copy(visible = true)
                    kept++
                } else if (c.visible) {
                    curves[idx] = c.copy(visible = false)
                }
            }
        }
        persistCurves()
    }

    fun updateCurve(curve: ResponseCurve) {
        val i = curves.indexOfFirst { it.id == curve.id }
        if (i >= 0) {
            curves[i] = curve
            persistCurves()
        }
    }

    fun deleteCurveWithUndo(curve: ResponseCurve) {
        val removedIndex = curves.indexOfFirst { it.id == curve.id }
        if (removedIndex < 0) return
        curves.removeAt(removedIndex)
        persistCurves()
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val res = snackbarHostState.showSnackbar(
                message = "Removed ${curve.name}",
                actionLabel = "Undo",
                duration = SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed) {
                val restoreAt = removedIndex.coerceIn(0, curves.size)
                curves.add(restoreAt, curve)
                persistCurves()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val body = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: error("Could not read selected file.")
                    }
                    val points = ResponseParser.parse(body)
                    if (points.size < 2) {
                        showMessage("No valid frequency/dB pairs found.")
                    } else {
                        val title = uri.lastPathSegment
                            ?.substringAfterLast('/')
                            ?.substringBeforeLast('.')
                            ?.ifBlank { "Imported curve" }
                            ?: "Imported curve"
                        addCurve(
                            ResponseCurve(
                                name = title,
                                kind = if (importAsTarget) CurveKind.TARGET else CurveKind.MEASUREMENT,
                                points = points,
                                source = "Local file import"
                            )
                        )
                        overlayRoute = OverlayRoute.NONE
                        tabIndex = 0
                        showMessage("Imported $title (${points.size} points).")
                    }
                } catch (e: Exception) {
                    showMessage("Import failed: ${e.message ?: "unknown error"}")
                }
            }
        }
    }

    val requestImport: (Boolean) -> Unit = { asTarget ->
        importAsTarget = asTarget
        importLauncher.launch(arrayOf("text/plain", "text/csv", "application/octet-stream"))
    }

    LaunchedEffect(pendingShare) {
        val link = pendingShare ?: return@LaunchedEffect
        showMessage("Resolving shared Squiglink curves…")
        try {
            val result = withContext(Dispatchers.IO) { SquigShareImporter.loadWithReport(link) }
            result.curves.forEach { addCurve(it, autoLimitVisibleToLastTwo = true) }
            tabIndex = 0
            overlayRoute = OverlayRoute.NONE
            val missingNote = if (result.missingNames.isNotEmpty()) {
                " (${result.missingNames.size} missing: ${result.missingNames.take(2).joinToString()})"
            } else ""
            showMessage("Imported ${result.curves.size} curve(s)$missingNote.")
        } catch (e: Exception) {
            showMessage("Share import failed: ${e.message ?: "unknown error"}")
        } finally {
            onShareConsumed()
        }
    }

    PredictiveBackHandler(enabled = overlayRoute != OverlayRoute.NONE || tabIndex != 0) { progressFlow ->
        try {
            progressFlow.collect { backEvent ->
                predictiveBackProgress = backEvent.progress
            }
            predictiveBackProgress = 0f
            if (overlayRoute != OverlayRoute.NONE) {
                overlayRoute = OverlayRoute.NONE
            } else {
                tabIndex = 0
            }
        } catch (_: CancellationException) {
            predictiveBackProgress = 0f
        }
    }

    val currentTab = PrimaryTab.entries[tabIndex]
    val (fabLabel, fabIcon, fabAction) = when (currentTab) {
        PrimaryTab.GRAPH -> Triple("Add curve", Icons.Rounded.Add) { overlayRoute = OverlayRoute.ADD_CURVE }
        PrimaryTab.DSP -> Triple("Toggle System EQ", Icons.Rounded.GraphicEq) { toggleDspTrigger += 1 }
        PrimaryTab.EQ -> Triple("Copy PEQ", Icons.Rounded.ContentCopy) { copyEqTrigger += 1 }
    }

    ExpressiveNativeTheme(darkTheme = darkTheme) {
        val backScale = 1f - (predictiveBackProgress * 0.10f)
        val backCorner = (predictiveBackProgress * 28f).dp
        val navBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val unifiedBottomClearance = AppSpacing.dockClearance + navBarBottomInset

        AnimatedContent(
            targetState = overlayRoute,
            transitionSpec = {
                if (targetState != OverlayRoute.NONE) {
                    (slideInVertically(tween(220)) { it / 10 } + fadeIn(tween(180))) togetherWith
                        fadeOut(tween(140))
                } else {
                    fadeIn(tween(180)) togetherWith
                        (slideOutVertically(tween(200)) { it / 10 } + fadeOut(tween(140)))
                }
            },
            label = "root_overlay_transition"
        ) { route ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (route != OverlayRoute.NONE && predictiveBackProgress > 0f) {
                            scaleX = backScale
                            scaleY = backScale
                        }
                    }
                    .clip(RoundedCornerShape(if (route != OverlayRoute.NONE) backCorner else 0.dp))
            ) {
                when (route) {
                    OverlayRoute.ADD_CURVE -> {
                        SquigCatalogScreen(
                            enabledSourceIds = settings.enabledSourceIds,
                            recentSearches = settings.recentSearches,
                            onRecordSearch = ::recordRecentSearch,
                            onClearRecentSearches = { updateSettings(settings.copy(recentSearches = emptyList())) },
                            onImported = { imported ->
                                imported.forEach { addCurve(it, autoLimitVisibleToLastTwo = true) }
                                scope.launch {
                                    repositoryStats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                                }
                            },
                            onTargetImported = { imported ->
                                addCurve(imported, autoLimitVisibleToLastTwo = true)
                                scope.launch {
                                    repositoryStats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                                }
                            },
                            onImportLocal = requestImport,
                            onOpenSettings = { overlayRoute = OverlayRoute.SETTINGS },
                            onClose = {
                                overlayRoute = OverlayRoute.NONE
                                tabIndex = 0
                            }
                        )
                    }
                    OverlayRoute.TARGET_DESIGNER -> {
                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            containerColor = MaterialTheme.colorScheme.background,
                            topBar = {
                                TopAppBar(
                                    title = { Text("Target Designer", style = MaterialTheme.typography.headlineSmall) },
                                    navigationIcon = {
                                        FilledTonalIconButton(
                                            onClick = { overlayRoute = OverlayRoute.NONE },
                                            modifier = Modifier.padding(start = 8.dp),
                                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                                contentColor = MaterialTheme.colorScheme.onSurface
                                            )
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                                        }
                                    },
                                    actions = {
                                        Surface(
                                            onClick = { saveTargetTrigger += 1 },
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(end = 12.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimary
                                                )
                                                Text(
                                                    "Save",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                            }
                                        }
                                    },
                                    colors = TopAppBarDefaults.topAppBarColors(
                                        containerColor = MaterialTheme.colorScheme.background
                                    )
                                )
                            }
                        ) { tPad ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = tPad.calculateTopPadding())
                            ) {
                                TargetScreen(
                                    referenceMeasurement = curves.firstOrNull {
                                        it.kind == CurveKind.MEASUREMENT && it.visible
                                    },
                                    externalSaveTrigger = saveTargetTrigger,
                                    onSaveTarget = {
                                        saveTargetTrigger = 0
                                        addCurve(it, autoLimitVisibleToLastTwo = false)
                                        overlayRoute = OverlayRoute.NONE
                                        tabIndex = 0
                                        showMessage("Saved ${it.name}")
                                    },
                                    bottomPadding = navBarBottomInset + 24.dp,
                                    onFabCollapseChange = {}
                                )
                            }
                        }
                    }
                    OverlayRoute.SETTINGS -> {
                        SettingsScreen(
                            themeMode = settings.themeMode,
                            onThemeModeChange = { updateSettings(settings.copy(themeMode = it)) },
                            enabledSourceIds = settings.enabledSourceIds,
                            onEnabledSourceIdsChange = { updateSettings(settings.copy(enabledSourceIds = it)) },
                            repositoryStats = repositoryStats,
                            onClearRepository = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { SquigLocalRepository.clearDownloadedAssets(context) }
                                    repositoryStats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                                    showMessage("Offline cache cleared.")
                                }
                            },
                            onResetDemoData = {
                                curves.clear()
                                curves.addAll(DemoData.samples())
                                persistCurves()
                                overlayRoute = OverlayRoute.NONE
                                tabIndex = 0
                                showMessage("Restored synthetic demo curves.")
                            },
                            onBack = { overlayRoute = OverlayRoute.NONE }
                        )
                    }
                    OverlayRoute.NONE -> {
                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            containerColor = MaterialTheme.colorScheme.background,
                            topBar = {
                                TopAppBar(
                                    title = {
                                        Text(
                                            text = currentTab.topBarTitle,
                                            style = MaterialTheme.typography.headlineMedium
                                        )
                                    },
                                    actions = {
                                        if (currentTab == PrimaryTab.GRAPH) {
                                            Surface(
                                                onClick = { overlayRoute = OverlayRoute.TARGET_DESIGNER },
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                modifier = Modifier.padding(end = 6.dp)
                                            ) {
                                                Text(
                                                    text = "Target",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                                )
                                            }
                                        }
                                        FilledTonalIconButton(
                                            onClick = { overlayRoute = OverlayRoute.SETTINGS },
                                            modifier = Modifier.padding(end = 10.dp),
                                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                                contentColor = MaterialTheme.colorScheme.onSurface
                                            )
                                        ) {
                                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                                        }
                                    },
                                    colors = TopAppBarDefaults.topAppBarColors(
                                        containerColor = MaterialTheme.colorScheme.background
                                    )
                                )
                            }
                        ) { padding ->
                            // Full-bleed Box lets content scroll smoothly under the feathered dock with ZERO cutout
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = padding.calculateTopPadding())
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            if (tabIndex != 0 && predictiveBackProgress > 0f) {
                                                scaleX = backScale
                                                scaleY = backScale
                                            }
                                        }
                                ) {
                                    AnimatedContent(
                                        targetState = currentTab,
                                        transitionSpec = {
                                            fadeIn(tween(110)) togetherWith fadeOut(tween(80))
                                        },
                                        label = "instant_tab_transition"
                                    ) { tab ->
                                        when (tab) {
                                            PrimaryTab.GRAPH -> GraphScreen(
                                                curves = curves.toList(),
                                                enabledSourceIds = settings.enabledSourceIds,
                                                smoothing = settings.smoothing,
                                                onSmoothingChange = { updateSettings(settings.copy(smoothing = it)) },
                                                normalized = settings.normalized,
                                                onNormalizedChange = { updateSettings(settings.copy(normalized = it)) },
                                                onCurveChange = ::updateCurve,
                                                onDelete = ::deleteCurveWithUndo,
                                                onQuickAddCurve = { addCurve(it, autoLimitVisibleToLastTwo = true) },
                                                onAddCurve = { overlayRoute = OverlayRoute.ADD_CURVE },
                                                bottomPadding = unifiedBottomClearance,
                                                onFabCollapseChange = { isFabCollapsed = it }
                                            )
                                            PrimaryTab.DSP -> DspScreen(
                                                externalToggleTrigger = toggleDspTrigger,
                                                bottomPadding = unifiedBottomClearance,
                                                onShowMessage = ::showMessage,
                                                onFabCollapseChange = { isFabCollapsed = it }
                                            )
                                            PrimaryTab.EQ -> EqScreen(
                                                curves = curves.toList(),
                                                selectedMeasurementId = selectedEqMeasurementId,
                                                onSelectMeasurementId = { selectedEqMeasurementId = it },
                                                selectedTargetId = selectedEqTargetId,
                                                onSelectTargetId = { selectedEqTargetId = it },
                                                externalCopyTrigger = copyEqTrigger,
                                                bottomPadding = unifiedBottomClearance,
                                                enabledSourceIds = settings.enabledSourceIds,
                                                onAddCurve = { addCurve(it, autoLimitVisibleToLastTwo = false) },
                                                onOpenDsp = { tabIndex = 1 },
                                                onShowMessage = ::showMessage,
                                                onFabCollapseChange = { isFabCollapsed = it }
                                            )
                                        }
                                    }
                                }

                                EdgeFeather(top = true, modifier = Modifier.align(Alignment.TopCenter))

                                // Sleek M3 Expressive floating pill toast above the dock
                                SnackbarHost(
                                    hostState = snackbarHostState,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = unifiedBottomClearance - 10.dp)
                                ) { data ->
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        tonalElevation = 6.dp,
                                        shadowElevation = 6.dp,
                                        modifier = Modifier.padding(horizontal = AppSpacing.xl)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(
                                                start = 18.dp,
                                                end = if (data.visuals.actionLabel != null) 8.dp else 18.dp,
                                                top = 10.dp,
                                                bottom = 10.dp
                                            ),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = data.visuals.message,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            data.visuals.actionLabel?.let { action ->
                                                TextButton(
                                                    onClick = { data.performAction() },
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                                ) {
                                                    Text(action, color = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        }
                                    }
                                }

                                // Feathered floating dock mounted at BottomCenter (zero hard cutout!)
                                FloatingMorphingNavigationDock(
                                    destinations = listOf(
                                        MorphNavDestination("graph", "Graph", Icons.Filled.ShowChart),
                                        MorphNavDestination("dsp", "DSP", Icons.Filled.Tune),
                                        MorphNavDestination("eq", "EQ", Icons.Filled.Equalizer)
                                    ),
                                    selectedIndex = tabIndex,
                                    onSelectIndex = {
                                        tabIndex = it
                                        isFabCollapsed = false
                                    },
                                    isFabCollapsed = isFabCollapsed,
                                    fabLabel = fabLabel,
                                    fabIcon = fabIcon,
                                    onFabClick = fabAction,
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

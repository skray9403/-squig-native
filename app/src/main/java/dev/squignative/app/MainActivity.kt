package dev.squignative.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
    TARGET("Target", "Target"),
    EQ("EQ", "EQ Studio")
}

private enum class OverlayRoute {
    NONE,
    ADD_CURVE,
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

    // Hoisted EQ selections so switching tabs preserves state
    var selectedEqMeasurementId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedEqTargetId by rememberSaveable { mutableStateOf<String?>(null) }

    var saveTargetTrigger by remember { mutableIntStateOf(0) }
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

    fun persistCurves() {
        if (!curvesLoaded) return
        val snapshot = curves.toList()
        scope.launch { CurveStore.saveCurves(context, snapshot) }
    }

    fun addCurve(curve: ResponseCurve) {
        curves.removeAll { it.id == curve.id }
        curves.add(curve)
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
            val imported = withContext(Dispatchers.IO) { SquigShareImporter.load(link) }
            imported.forEach(::addCurve)
            tabIndex = 0
            overlayRoute = OverlayRoute.NONE
            showMessage("Imported ${imported.size} curve(s) from shared link.")
        } catch (e: Exception) {
            showMessage("Share import failed: ${e.message ?: "unknown error"}")
        } finally {
            onShareConsumed()
        }
    }

    BackHandler(enabled = overlayRoute != OverlayRoute.NONE || tabIndex != 0) {
        if (overlayRoute != OverlayRoute.NONE) {
            overlayRoute = OverlayRoute.NONE
        } else {
            tabIndex = 0
        }
    }

    val currentTab = PrimaryTab.entries[tabIndex]
    val (fabLabel, fabIcon, fabAction) = when (currentTab) {
        PrimaryTab.GRAPH -> Triple("Add curve", Icons.Rounded.Add) { overlayRoute = OverlayRoute.ADD_CURVE }
        PrimaryTab.TARGET -> Triple("Save target", Icons.Rounded.Check) { saveTargetTrigger += 1 }
        PrimaryTab.EQ -> Triple("Copy PEQ", Icons.Rounded.ContentCopy) { copyEqTrigger += 1 }
    }

    ExpressiveNativeTheme(darkTheme = darkTheme, dynamicColor = settings.dynamicColor) {
        when (overlayRoute) {
            OverlayRoute.ADD_CURVE -> {
                SquigCatalogScreen(
                    onImported = { imported ->
                        imported.forEach(::addCurve)
                        scope.launch {
                            repositoryStats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                        }
                    },
                    onTargetImported = { imported ->
                        addCurve(imported)
                        scope.launch {
                            repositoryStats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                        }
                    },
                    onImportLocal = requestImport,
                    onClose = {
                        overlayRoute = OverlayRoute.NONE
                        tabIndex = 0
                    }
                )
            }
            OverlayRoute.SETTINGS -> {
                SettingsScreen(
                    themeMode = settings.themeMode,
                    onThemeModeChange = { updateSettings(settings.copy(themeMode = it)) },
                    dynamicColor = settings.dynamicColor,
                    onDynamicColorChange = { updateSettings(settings.copy(dynamicColor = it)) },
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
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = currentTab.topBarTitle,
                                    style = MaterialTheme.typography.headlineMedium
                                )
                            },
                            actions = {
                                if (currentTab == PrimaryTab.TARGET) {
                                    Button(
                                        onClick = { saveTargetTrigger += 1 },
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                                        modifier = Modifier.padding(end = 12.dp)
                                    ) {
                                        Text("Save")
                                    }
                                } else {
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
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background
                            )
                        )
                    },
                    bottomBar = {
                        FloatingMorphingNavigationDock(
                            destinations = listOf(
                                MorphNavDestination("graph", "Graph", Icons.Filled.ShowChart),
                                MorphNavDestination("target", "Target", Icons.Filled.Tune),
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
                            onFabClick = fabAction
                        )
                    }
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = padding.calculateTopPadding())
                    ) {
                        when (currentTab) {
                            PrimaryTab.GRAPH -> GraphScreen(
                                curves = curves.toList(),
                                smoothing = settings.smoothing,
                                onSmoothingChange = { updateSettings(settings.copy(smoothing = it)) },
                                normalized = settings.normalized,
                                onNormalizedChange = { updateSettings(settings.copy(normalized = it)) },
                                onCurveChange = ::updateCurve,
                                onDelete = ::deleteCurveWithUndo,
                                onAddCurve = { overlayRoute = OverlayRoute.ADD_CURVE },
                                onFabCollapseChange = { isFabCollapsed = it }
                            )
                            PrimaryTab.TARGET -> TargetScreen(
                                referenceMeasurement = curves.firstOrNull {
                                    it.kind == CurveKind.MEASUREMENT && it.visible
                                },
                                externalSaveTrigger = saveTargetTrigger,
                                onSaveTarget = {
                                    addCurve(it)
                                    tabIndex = 0
                                    showMessage("Saved target: ${it.name}")
                                },
                                onFabCollapseChange = { isFabCollapsed = it }
                            )
                            PrimaryTab.EQ -> EqScreen(
                                curves = curves.toList(),
                                selectedMeasurementId = selectedEqMeasurementId,
                                onSelectMeasurementId = { selectedEqMeasurementId = it },
                                selectedTargetId = selectedEqTargetId,
                                onSelectTargetId = { selectedEqTargetId = it },
                                externalCopyTrigger = copyEqTrigger,
                                onShowMessage = ::showMessage,
                                onFabCollapseChange = { isFabCollapsed = it }
                            )
                        }
                    }
                }
            }
        }
    }
}

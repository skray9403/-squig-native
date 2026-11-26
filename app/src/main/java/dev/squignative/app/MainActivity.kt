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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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

private enum class PrimaryTab(val title: String) {
    GRAPH("Graph"),
    TARGET("Target"),
    EQ("EQ")
}

private enum class ActiveSheet {
    NONE,
    LIBRARY,
    SETTINGS,
    CATALOG
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SquigNativeApp(pendingShare: String?, onShareConsumed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val systemDark = isSystemInDarkTheme()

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

    var tabIndex by remember { mutableIntStateOf(0) }
    var activeSheet by remember { mutableStateOf(ActiveSheet.NONE) }
    var status by remember { mutableStateOf("Example curves are synthetic. Import measurements to analyse real IEMs.") }
    var importAsTarget by remember { mutableStateOf(false) }
    var isFabCollapsed by remember { mutableStateOf(false) }

    var saveTargetTrigger by remember { mutableIntStateOf(0) }
    var exportEqTrigger by remember { mutableIntStateOf(0) }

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

    fun deleteCurve(id: String) {
        curves.removeAll { it.id == id }
        persistCurves()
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
                        status = "No valid frequency / dB pairs found. Expected two columns: frequency Hz, level dB."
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
                        status = "Imported $title (${points.size} points)."
                    }
                } catch (e: Exception) {
                    status = "Import failed: ${e.message ?: "unknown error"}"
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
        status = "Resolving shared Squiglink curves…"
        try {
            val imported = withContext(Dispatchers.IO) { SquigShareImporter.load(link) }
            imported.forEach(::addCurve)
            status = "Imported ${imported.size} curve(s) from the shared link."
            tabIndex = 0
        } catch (e: Exception) {
            status = "Share import failed: ${e.message ?: "unknown error"}"
        } finally {
            onShareConsumed()
        }
    }

    BackHandler(enabled = activeSheet != ActiveSheet.NONE || tabIndex != 0) {
        if (activeSheet != ActiveSheet.NONE) {
            activeSheet = ActiveSheet.NONE
        } else {
            tabIndex = 0
        }
    }

    val currentTab = PrimaryTab.entries[tabIndex]
    val (fabLabel, fabIcon, fabAction) = when (currentTab) {
        PrimaryTab.GRAPH -> Triple("Import", Icons.Outlined.Add) { requestImport(false) }
        PrimaryTab.TARGET -> Triple("Save", Icons.Outlined.Check) { saveTargetTrigger += 1 }
        PrimaryTab.EQ -> Triple("Export", Icons.Outlined.Share) { exportEqTrigger += 1 }
    }

    ExpressiveNativeTheme(darkTheme = darkTheme, dynamicColor = settings.dynamicColor) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text("Squig Native", style = MaterialTheme.typography.titleLarge) },
                    actions = {
                        IconButton(onClick = { activeSheet = ActiveSheet.LIBRARY }) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = "Curve library")
                        }
                        IconButton(onClick = { activeSheet = ActiveSheet.SETTINGS }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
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
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (currentTab) {
                    PrimaryTab.GRAPH -> GraphScreen(
                        curves = curves.toList(),
                        status = status,
                        smoothing = settings.smoothing,
                        onSmoothingChange = { updateSettings(settings.copy(smoothing = it)) },
                        normalized = settings.normalized,
                        onNormalizedChange = { updateSettings(settings.copy(normalized = it)) },
                        onImport = requestImport,
                        onCurveChange = ::updateCurve,
                        onDelete = ::deleteCurve,
                        onFabCollapseChange = { isFabCollapsed = it },
                        onBrowseCatalog = { activeSheet = ActiveSheet.CATALOG }
                    )
                    PrimaryTab.TARGET -> TargetScreen(
                        externalSaveTrigger = saveTargetTrigger,
                        onSaveTarget = {
                            addCurve(it)
                            status = "Generated and saved target: ${it.name}"
                            tabIndex = 0
                        }
                    )
                    PrimaryTab.EQ -> EqScreen(
                        curves = curves.toList(),
                        externalExportTrigger = exportEqTrigger
                    )
                }
            }

            if (activeSheet != ActiveSheet.NONE) {
                ModalBottomSheet(
                    onDismissRequest = { activeSheet = ActiveSheet.NONE },
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    when (activeSheet) {
                        ActiveSheet.LIBRARY -> LibraryScreen(
                            curves = curves.toList(),
                            onImport = requestImport,
                            onCurveChange = ::updateCurve,
                            onDelete = ::deleteCurve
                        )
                        ActiveSheet.CATALOG -> SquigCatalogScreen(
                            onImported = { imported ->
                                imported.forEach(::addCurve)
                                status = "Added ${imported.size} measurement curve(s) from the online catalogue."
                                scope.launch {
                                    repositoryStats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                                }
                                activeSheet = ActiveSheet.NONE
                                tabIndex = 0
                            },
                            onTargetImported = { imported ->
                                addCurve(imported)
                                status = "Added target: ${imported.name}. It is now available in Graph and EQ."
                                scope.launch {
                                    repositoryStats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                                }
                                activeSheet = ActiveSheet.NONE
                                tabIndex = 0
                            }
                        )
                        ActiveSheet.SETTINGS -> SettingsScreen(
                            themeMode = settings.themeMode,
                            onThemeModeChange = { updateSettings(settings.copy(themeMode = it)) },
                            dynamicColor = settings.dynamicColor,
                            onDynamicColorChange = { updateSettings(settings.copy(dynamicColor = it)) },
                            smoothing = settings.smoothing,
                            onSmoothingChange = { updateSettings(settings.copy(smoothing = it)) },
                            normalized = settings.normalized,
                            onNormalizedChange = { updateSettings(settings.copy(normalized = it)) },
                            enabledCatalogSourceIds = settings.enabledCatalogSourceIds,
                            onCatalogSourcesChange = { updateSettings(settings.copy(enabledCatalogSourceIds = it)) },
                            repositoryStats = repositoryStats,
                            onClearRepository = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { SquigLocalRepository.clearDownloadedAssets(context) }
                                    repositoryStats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                                    status = "Downloaded source files cleared. Imported curves remain in the local curve library."
                                }
                            },
                            onResetDemoData = {
                                curves.clear()
                                curves.addAll(DemoData.samples())
                                persistCurves()
                                status = "Restored synthetic demo curves."
                            }
                        )
                        ActiveSheet.NONE -> Unit
                    }
                }
            }
        }
    }
}

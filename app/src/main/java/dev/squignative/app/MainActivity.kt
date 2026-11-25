package dev.squignative.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var pendingShare by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingShare = intent?.let(::extractIncomingText)
        setContent {
            SquigNativeApp(
                pendingShare = pendingShare,
                onShareConsumed = { pendingShare = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingShare = extractIncomingText(intent)
    }

    private fun extractIncomingText(intent: Intent): String? {
        return intent.dataString ?: intent.getStringExtra(Intent.EXTRA_TEXT)
    }
}

private enum class AppTab(val title: String) {
    GRAPH("Graph"),
    TARGET("Target"),
    EQ("EQ"),
    LIBRARY("Library")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SquigNativeApp(
    pendingShare: String?,
    onShareConsumed: () -> Unit
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (dark) darkColorScheme() else lightColorScheme()
    }

    val loadedCurves = remember { CurveStore.load(context) }
    val curves = remember {
        mutableStateListOf<ResponseCurve>().apply {
            if (loadedCurves.isEmpty()) addAll(DemoData.samples()) else addAll(loadedCurves)
        }
    }
    val scope = rememberCoroutineScope()
    var tabIndex by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Example curves are synthetic. Import your own measurements to analyse real IEMs.") }
    var importAsTarget by remember { mutableStateOf(false) }

    fun saveLibrary() {
        CurveStore.save(context, curves.toList())
    }

    fun addCurve(curve: ResponseCurve) {
        curves.removeAll { it.id == curve.id }
        curves.add(curve)
        saveLibrary()
    }

    fun updateCurve(curve: ResponseCurve) {
        val index = curves.indexOfFirst { it.id == curve.id }
        if (index >= 0) {
            curves[index] = curve
            saveLibrary()
        }
    }

    fun deleteCurve(id: String) {
        curves.removeAll { it.id == id }
        saveLibrary()
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val body = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: throw IllegalStateException("Could not read the selected file.")
                    }
                    val points = ResponseParser.parse(body)
                    if (points.size < 2) {
                        status = "No valid frequency / dB pairs were found. Expected two columns: frequency Hz, level dB."
                    } else {
                        val title = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                            ?.ifBlank { "Imported curve" } ?: "Imported curve"
                        addCurve(
                            ResponseCurve(
                                name = title,
                                kind = if (importAsTarget) CurveKind.TARGET else CurveKind.MEASUREMENT,
                                points = points,
                                source = "Local file import"
                            )
                        )
                        status = "Imported " + title + " (" + points.size + " points)."
                    }
                } catch (error: Exception) {
                    status = "Import failed: " + (error.message ?: "unknown error")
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
            imported.forEach { addCurve(it) }
            status = "Imported " + imported.size + " curve(s) from the shared link."
            tabIndex = 0
        } catch (error: Exception) {
            status = "Share import failed: " + (error.message ?: "unknown error")
        } finally {
            onShareConsumed()
        }
    }

    MaterialTheme(colorScheme = scheme) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text("Squig Native") },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors()
                )
            },
            bottomBar = {
                NavigationBar {
                    val tabs = AppTab.entries
                    val icons = listOf(Icons.Filled.ShowChart, Icons.Filled.Tune, Icons.Filled.Equalizer, Icons.Filled.FolderOpen)
                    tabs.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = tabIndex == index,
                            onClick = { tabIndex = index },
                            icon = { androidx.compose.material3.Icon(icons[index], contentDescription = tab.title) },
                            label = { Text(tab.title) }
                        )
                    }
                }
            }
        ) { padding ->
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxSize().padding(padding)
            ) {
                when (AppTab.entries[tabIndex]) {
                    AppTab.GRAPH -> GraphScreen(
                        curves = curves.toList(),
                        status = status,
                        smoothing = smoothingValue,
                        onSmoothingChange = { smoothingValue = it },
                        normalized = normalizeAt500,
                        onNormalizedChange = { normalizeAt500 = it },
                        onImport = requestImport,
                        onCurveChange = ::updateCurve,
                        onDelete = ::deleteCurve
                    )
                    AppTab.TARGET -> TargetScreen(onSaveTarget = {
                        addCurve(it)
                        status = "Generated and saved target: " + it.name
                        tabIndex = 0
                    })
                    AppTab.EQ -> EqScreen(curves.toList())
                    AppTab.LIBRARY -> LibraryScreen(
                        curves = curves.toList(),
                        onImport = requestImport,
                        onCurveChange = ::updateCurve,
                        onDelete = ::deleteCurve
                    )
                }
            }
        }
    }
}

private var smoothingValue by androidx.compose.runtime.mutableFloatStateOf(0.18f)
private var normalizeAt500 by androidx.compose.runtime.mutableStateOf(true)

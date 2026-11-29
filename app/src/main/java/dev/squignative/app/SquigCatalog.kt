package dev.squignative.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class CatalogKind { IEM, HEADPHONE }
enum class CatalogTab { MEASUREMENTS, TARGETS }

data class SquigCatalogSource(
    val id: String,
    val name: String,
    val baseUrl: String,
    val kind: CatalogKind = CatalogKind.IEM,
    val dataDirectory: String = "data/",
    val cataloguePath: String? = "data/phone_book.json",
    val description: String = ""
) {
    val canBrowse: Boolean get() = cataloguePath != null
    val measurementDirectories: List<String>
        get() = listOf(dataDirectory + "phones/", dataDirectory).distinct()
    val targetDirectories: List<String>
        get() = listOf(dataDirectory + "targets/", dataDirectory + "target/", dataDirectory).distinct()
}

data class SquigCatalogEntry(
    val brand: String,
    val model: String,
    val fileName: String,
    val sourceId: String
)

data class SquigTargetEntry(
    val name: String,
    val fileName: String,
    val sourceId: String
)

object SquigCatalogSources {
    val all = listOf(
        SquigCatalogSource("super-review", "Super* Review · IEM", "https://squig.link/", description = "Super* Review measurement database"),
        SquigCatalogSource("audio-store", "The Audio Store", "https://theaudiostore.squig.link/", description = "The Audio Store measurements"),
        SquigCatalogSource("audio-discourse-iem", "Audio Discourse · IEM", "https://iems.audiodiscourse.com/", description = "Community IEM database"),
        SquigCatalogSource("bad-guy", "Bad Guy / HBB", "https://hbb.squig.link/", description = "Hawaii Bad Boy measurements"),
        SquigCatalogSource("precogvision", "Precogvision", "https://precog.squig.link/", description = "Precogvision measurements"),
        SquigCatalogSource("rikudou", "Rikudou Goku", "https://rg.squig.link/", description = "Rikudou Goku measurements"),
        SquigCatalogSource("eplv", "EPLV", "https://eplv.squig.link/", description = "Independent Squiglink instance"),
        SquigCatalogSource("bedrock", "Bedrock Reviews", "https://bedrock.squig.link/", description = "Bedrock Reviews measurements"),
        SquigCatalogSource("regancipher", "Regan Cipher", "https://regancipher.squig.link/", description = "Wireless and IEM measurements"),
        SquigCatalogSource("vortex", "Vortex Reviews", "https://vortex.squig.link/", description = "Vortex Reviews measurements"),
        SquigCatalogSource("techiefelix", "TechieFelixLP", "https://techiefelixlp.squig.link/", description = "Independent Squiglink instance"),
        SquigCatalogSource("suporsalad", "SupOrSalad", "https://suporsalad.squig.link/", description = "Independent Squiglink instance"),
        SquigCatalogSource("super-review-hp", "Super* Review · Headphones", "https://squig.link/", CatalogKind.HEADPHONE, "data_hp/", "data_hp/phone_book.json", "Super* Review headphone measurements"),
        SquigCatalogSource("audio-discourse-hp", "Audio Discourse · Headphones", "https://headphones.audiodiscourse.com/", CatalogKind.HEADPHONE, "data/", "data/phone_book.json", "Community headphone database"),
        SquigCatalogSource("crinacle", "Crinacle · In-Ear Fidelity model list", "https://crinacle.com/graphs/iems/", cataloguePath = null, description = "Measurement list is not exposed through the standard Squiglink catalogue format."),
        SquigCatalogSource("crinacle-5128", "Crinacle · 5128 graph tool", "https://graph.hangout.audio/iem/5128/", cataloguePath = null, description = "Crinacle's graph tool using the B&K Type 5128 simulator."),
        SquigCatalogSource("crinacle-711", "Crinacle · 711 graph tool", "https://graph.hangout.audio/iem/711/", cataloguePath = null, description = "Crinacle's graph tool using the IEC 60318-4 711 coupler."),
        SquigCatalogSource("banbeucmas", "Banbeucmas", "https://banbeu.com/graph/tool/", cataloguePath = null, description = "External graph database"),
        SquigCatalogSource("hypethesonics", "HypetheSonics", "https://www.hypethesonics.com/iemdbc/", cataloguePath = null, description = "External IEM database")
    )
}

object SquigCatalogRepository {
    private val fallbackTargets = listOf(
        "Harman IE 2019v2 Target.txt",
        "Harman IE 2017v2 Target.txt",
        "IEF Neutral Target.txt",
        "Diffuse Field Target.txt",
        "Crinacle Target.txt",
        "Free Field Target.txt"
    )

    fun loadCachedCatalogue(context: Context, source: SquigCatalogSource): List<SquigCatalogEntry> {
        val raw = SquigLocalRepository.cachedCatalogue(context, source.id) ?: return emptyList()
        return parseCatalogue(source, raw)
    }

    fun refreshCatalogue(context: Context, source: SquigCatalogSource): List<SquigCatalogEntry> {
        val path = source.cataloguePath ?: throw IllegalArgumentException("This source opens as an external catalogue.")
        val url = source.baseUrl.trimEnd('/') + "/" + path
        val fresh = fetchText(url)
        if (fresh != null) {
            val parsed = parseCatalogue(source, fresh)
            SquigLocalRepository.saveCatalogue(context, source.id, fresh)
            return parsed
        }
        val cached = loadCachedCatalogue(context, source)
        if (cached.isNotEmpty()) return cached
        throw IllegalStateException("Could not download the catalogue from ${source.name}; the site may block direct catalogue access.")
    }

    fun loadCachedTargets(context: Context, source: SquigCatalogSource): List<SquigTargetEntry> {
        val raw = SquigLocalRepository.cachedCatalogue(context, "${source.id}-targets") ?: return emptyList()
        return parseTargets(source, raw)
    }

    fun refreshTargets(context: Context, source: SquigCatalogSource): List<SquigTargetEntry> {
        val config = fetchText(source.baseUrl.trimEnd('/') + "/config.js")
            ?: fetchText(source.baseUrl.trimEnd('/') + "/config_hp.js")
            ?: ""
        val declared = Regex("""(?i)["']([^"']*?Target\.txt)["']""")
            .findAll(config)
            .map { it.groupValues[1] }
            .distinct()
            .toList()

        val candidates = (declared + fallbackTargets).distinct()
        val found = linkedMapOf<String, SquigTargetEntry>()
        for (candidate in candidates) {
            val paths = targetPaths(source, candidate)
            for (path in paths) {
                if (!probe(source.baseUrl.trimEnd('/') + "/" + encodePath(path))) continue
                val fileName = path.substringAfterLast('/')
                val display = fileName.removeSuffix(".txt")
                found.putIfAbsent(fileName, SquigTargetEntry(display, path, source.id))
                break
            }
        }
        val result = found.values.sortedBy { it.name.lowercase() }
        if (result.isNotEmpty()) {
            val json = JSONArray().apply {
                result.forEach { put(JSONObject().put("name", it.name).put("fileName", it.fileName)) }
            }
            SquigLocalRepository.saveCatalogue(context, "${source.id}-targets", json.toString())
            return result
        }
        val cached = loadCachedTargets(context, source)
        if (cached.isNotEmpty()) return cached
        throw IllegalStateException("No public target manifest or discoverable target files were found for ${source.name}.")
    }

    fun loadMeasurement(context: Context, source: SquigCatalogSource, entry: SquigCatalogEntry): List<ResponseCurve> {
        val left = loadMeasurementText(context, source, entry, "L")
        val right = loadMeasurementText(context, source, entry, "R")
        val result = mutableListOf<ResponseCurve>()
        if (left != null) result += ResponseCurve(
            name = "${entry.brand} ${entry.model} · L",
            kind = CurveKind.MEASUREMENT,
            points = ResponseParser.parse(left),
            source = "Squiglink · ${source.name}"
        )
        if (right != null) result += ResponseCurve(
            name = "${entry.brand} ${entry.model} · R",
            kind = CurveKind.MEASUREMENT,
            points = ResponseParser.parse(right),
            source = "Squiglink · ${source.name}"
        )
        if (result.isEmpty()) {
            val single = loadMeasurementText(context, source, entry, "S")
            if (single != null) result += ResponseCurve(
                name = "${entry.brand} ${entry.model}",
                kind = CurveKind.MEASUREMENT,
                points = ResponseParser.parse(single),
                source = "Squiglink · ${source.name}"
            )
        }
        if (result.isEmpty()) throw IllegalStateException("No measurement files were found for ${entry.brand} ${entry.model}.")
        return result
    }

    fun loadTarget(context: Context, source: SquigCatalogSource, entry: SquigTargetEntry): ResponseCurve {
        val cached = SquigLocalRepository.readAsset(
            context, source.id, "target", entry.fileName, "T"
        )
        val body = cached ?: run {
            val text = fetchText(source.baseUrl.trimEnd('/') + "/" + encodePath(entry.fileName))
                ?: throw IllegalStateException("Could not download target ${entry.name}.")
            if (ResponseParser.parse(text).size < 2) throw IllegalStateException("Target ${entry.name} has no valid frequency-response points.")
            SquigLocalRepository.saveAsset(
                context, source.id, "target", "Target", entry.name, entry.fileName, "T", text
            )
            text
        }
        val points = ResponseParser.parse(body)
        if (points.size < 2) throw IllegalStateException("Cached target ${entry.name} is invalid.")
        return ResponseCurve(
            name = entry.name,
            kind = CurveKind.TARGET,
            points = points,
            source = "Target · ${source.name} · ${entry.fileName}"
        )
    }

    fun isMeasurementDownloaded(context: Context, source: SquigCatalogSource, entry: SquigCatalogEntry): Boolean {
        val baseName = entry.fileName.removeSuffix(".txt")
        return SquigLocalRepository.hasAsset(context, source.id, "measurement", baseName, "L") ||
            SquigLocalRepository.hasAsset(context, source.id, "measurement", baseName, "R") ||
            SquigLocalRepository.hasAsset(context, source.id, "measurement", baseName, "S")
    }

    fun isTargetDownloaded(context: Context, source: SquigCatalogSource, entry: SquigTargetEntry): Boolean =
        SquigLocalRepository.hasAsset(context, source.id, "target", entry.fileName, "T")

    private fun parseCatalogue(source: SquigCatalogSource, json: String): List<SquigCatalogEntry> {
        val brands = JSONArray(json)
        val entries = mutableListOf<SquigCatalogEntry>()
        for (i in 0 until brands.length()) {
            val brandObject = brands.optJSONObject(i) ?: continue
            val brand = buildString {
                append(brandObject.optString("name"))
                val suffix = brandObject.optString("suffix")
                if (suffix.isNotBlank() && suffix != "null") append(" ").append(suffix)
            }.trim()
            val phones = brandObject.optJSONArray("phones") ?: continue
            for (j in 0 until phones.length()) {
                val item = phones.opt(j)
                val displayName: String
                val files: List<String>
                val suffixes: List<String>
                if (item is JSONObject) {
                    displayName = item.optString("name").ifBlank { item.optString("file") }
                    files = item.optJSONArray("file")?.strings()
                        ?: listOf(item.optString("file")).filter { it.isNotBlank() }
                    suffixes = item.optJSONArray("suffix")?.strings().orEmpty()
                } else {
                    displayName = item?.toString().orEmpty()
                    files = listOf(displayName)
                    suffixes = emptyList()
                }
                files.forEachIndexed { index, file ->
                    if (file.isNotBlank()) {
                        val suffix = suffixes.getOrNull(index).orEmpty()
                        val shown = if (suffix.isNotBlank()) "$displayName $suffix" else displayName
                        entries += SquigCatalogEntry(brand, shown, file, source.id)
                    }
                }
            }
        }
        return entries.distinctBy { it.brand + "|" + it.model + "|" + it.fileName }
            .sortedWith(Comparator { a, b ->
                val brandOrder = a.brand.compareTo(b.brand, ignoreCase = true)
                if (brandOrder != 0) brandOrder else a.model.compareTo(b.model, ignoreCase = true)
            })
    }

    private fun parseTargets(source: SquigCatalogSource, raw: String): List<SquigTargetEntry> = try {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val name = item.optString("name")
                val fileName = item.optString("fileName")
                if (name.isNotBlank() && fileName.isNotBlank()) add(SquigTargetEntry(name, fileName, source.id))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun loadMeasurementText(
        context: Context,
        source: SquigCatalogSource,
        entry: SquigCatalogEntry,
        channel: String
    ): String? {
        val baseName = entry.fileName.removeSuffix(".txt")
        SquigLocalRepository.readAsset(context, source.id, "measurement", baseName, channel)?.let { cached ->
            if (ResponseParser.parse(cached).size >= 2) return cached
        }
        val suffix = when (channel) {
            "L" -> " L.txt"
            "R" -> " R.txt"
            else -> ".txt"
        }
        for (directory in source.measurementDirectories) {
            val path = directory.trimEnd('/') + "/" + baseName + suffix
            val text = fetchText(source.baseUrl.trimEnd('/') + "/" + encodePath(path)) ?: continue
            if (ResponseParser.parse(text).size < 2) continue
            SquigLocalRepository.saveAsset(
                context,
                source.id,
                "measurement",
                entry.brand,
                entry.model,
                baseName,
                channel,
                text
            )
            return text
        }
        return null
    }

    private fun targetPaths(source: SquigCatalogSource, candidate: String): List<String> {
        val clean = candidate.trim().removePrefix("./").removePrefix("/")
        if (clean.startsWith("data/") || clean.startsWith("data_hp/")) return listOf(clean)
        if (clean.contains('/')) return listOf(clean)
        return source.targetDirectories.map { it.trimEnd('/') + "/" + clean }
    }

    private fun probe(urlText: String): Boolean {
        val connection = runCatching { URL(urlText).openConnection() as HttpURLConnection }.getOrNull() ?: return false
        return try {
            connection.requestMethod = "HEAD"
            connection.connectTimeout = 4_000
            connection.readTimeout = 4_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "SquigNative/0.3 Android")
            connection.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONArray.strings(): List<String> = buildList {
        for (i in 0 until length()) add(optString(i))
    }

    private fun encodePath(value: String): String = value.split("/").joinToString("/") {
        URLEncoder.encode(it, "UTF-8").replace("+", "%20")
    }

    private fun fetchText(urlText: String): String? {
        val connection = runCatching { URL(urlText).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 18_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "SquigNative/0.3 Android")
            connection.setRequestProperty("Accept", "application/json,text/plain,application/javascript,*/*;q=0.8")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (body.length > 8_000_000 || body.trimStart().startsWith("<!DOCTYPE", true) ||
                body.trimStart().startsWith("<html", true)) null else body
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SquigCatalogScreen(
    onImported: (List<ResponseCurve>) -> Unit,
    onTargetImported: (ResponseCurve) -> Unit,
    onImportLocal: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedSource by remember { mutableStateOf(SquigCatalogSources.all.first()) }
    var sourceMenuOpen by remember { mutableStateOf(false) }
    var importMenuOpen by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(CatalogTab.MEASUREMENTS) }
    var search by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<SquigCatalogEntry>>(emptyList()) }
    var targetEntries by remember { mutableStateOf<List<SquigTargetEntry>>(emptyList()) }
    var downloadedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var addedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var addedCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var importingKey by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var stats by remember { mutableStateOf(LocalRepositoryStats(0, 0, 0)) }

    suspend fun computeDownloadedKeys(
        source: SquigCatalogSource,
        meas: List<SquigCatalogEntry>,
        tgts: List<SquigTargetEntry>
    ): Set<String> = withContext(Dispatchers.IO) {
        buildSet {
            meas.forEach { e ->
                if (SquigCatalogRepository.isMeasurementDownloaded(context, source, e)) {
                    add("m:${e.sourceId}:${e.fileName}")
                }
            }
            tgts.forEach { t ->
                if (SquigCatalogRepository.isTargetDownloaded(context, source, t)) {
                    add("t:${t.sourceId}:${t.fileName}")
                }
            }
        }
    }

    fun refresh(source: SquigCatalogSource, tab: CatalogTab = selectedTab) {
        if (!source.canBrowse) return
        loading = true
        error = null
        scope.launch {
            try {
                if (tab == CatalogTab.MEASUREMENTS) {
                    entries = withContext(Dispatchers.IO) { SquigCatalogRepository.refreshCatalogue(context, source) }
                } else {
                    targetEntries = withContext(Dispatchers.IO) { SquigCatalogRepository.refreshTargets(context, source) }
                }
                downloadedKeys = computeDownloadedKeys(source, entries, targetEntries)
                stats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
            } catch (e: Exception) {
                error = e.message ?: "Catalogue refresh failed."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(selectedSource.id) {
        entries = emptyList()
        targetEntries = emptyList()
        downloadedKeys = emptySet()
        error = null
        stats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
        if (selectedSource.canBrowse) {
            loading = true
            try {
                val cachedMeas = withContext(Dispatchers.IO) {
                    SquigCatalogRepository.loadCachedCatalogue(context, selectedSource)
                }
                val cachedTgts = withContext(Dispatchers.IO) {
                    SquigCatalogRepository.loadCachedTargets(context, selectedSource)
                }
                entries = cachedMeas
                targetEntries = cachedTgts
                downloadedKeys = computeDownloadedKeys(selectedSource, cachedMeas, cachedTgts)
                // Only hit network automatically if the active tab has no cached entries yet
                if (selectedTab == CatalogTab.MEASUREMENTS && cachedMeas.isEmpty()) {
                    entries = withContext(Dispatchers.IO) {
                        SquigCatalogRepository.refreshCatalogue(context, selectedSource)
                    }
                    downloadedKeys = computeDownloadedKeys(selectedSource, entries, targetEntries)
                } else if (selectedTab == CatalogTab.TARGETS && cachedTgts.isEmpty()) {
                    targetEntries = withContext(Dispatchers.IO) {
                        SquigCatalogRepository.refreshTargets(context, selectedSource)
                    }
                    downloadedKeys = computeDownloadedKeys(selectedSource, entries, targetEntries)
                }
            } catch (e: Exception) {
                error = e.message ?: "Catalogue unavailable."
            } finally {
                loading = false
            }
        }
    }

    val filteredMeasurements = remember(entries, search) {
        if (search.isBlank()) entries else entries.filter {
            it.brand.contains(search, ignoreCase = true) || it.model.contains(search, ignoreCase = true)
        }
    }
    val filteredTargets = remember(targetEntries, search) {
        if (search.isBlank()) targetEntries else targetEntries.filter {
            it.name.contains(search, ignoreCase = true)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Add curve", style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = onClose,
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
                    Box(modifier = Modifier.padding(end = 12.dp)) {
                        Button(
                            onClick = { importMenuOpen = true },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text("Import file")
                        }
                        DropdownMenu(
                            expanded = importMenuOpen,
                            onDismissRequest = { importMenuOpen = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Local measurement (.txt / .csv)") },
                                onClick = {
                                    importMenuOpen = false
                                    onImportLocal(false)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Local target (.txt / .csv)") },
                                onClick = {
                                    importMenuOpen = false
                                    onImportLocal(true)
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = CircleShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = 2.dp,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 22.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when (addedCount) {
                            0 -> "Select curves to add"
                            1 -> "1 curve added"
                            else -> "$addedCount curves added"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Button(
                        onClick = onClose,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        Text("View graph")
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Compact 19-source dropdown selector (replaces 19 wrapping chips)
            ExposedDropdownMenuBox(
                expanded = sourceMenuOpen,
                onExpandedChange = { sourceMenuOpen = it },
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = selectedSource.name,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Database source (${SquigCatalogSources.all.size})") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = sourceMenuOpen) },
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
                    expanded = sourceMenuOpen,
                    onDismissRequest = { sourceMenuOpen = false }
                ) {
                    SquigCatalogSources.all.forEach { source ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (!source.canBrowse) {
                                        Text(
                                            "External web database",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            },
                            onClick = {
                                selectedSource = source
                                sourceMenuOpen = false
                            }
                        )
                    }
                }
            }

            if (!selectedSource.canBrowse) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(selectedSource.description, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "This source does not expose a public phone_book.json manifest. Open it in your browser or import a downloaded file.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(selectedSource.baseUrl)))
                            },
                            shape = CircleShape
                        ) {
                            Text("Open ${selectedSource.name}")
                        }
                    }
                }
            } else {
                // Measurements | Targets SegmentedButtonRow
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = selectedTab == CatalogTab.MEASUREMENTS,
                        onClick = {
                            selectedTab = CatalogTab.MEASUREMENTS
                            if (entries.isEmpty()) refresh(selectedSource, CatalogTab.MEASUREMENTS)
                        },
                        shape = SegmentedButtonDefaults.itemShape(0, 2)
                    ) { Text("Measurements") }
                    SegmentedButton(
                        selected = selectedTab == CatalogTab.TARGETS,
                        onClick = {
                            selectedTab = CatalogTab.TARGETS
                            if (targetEntries.isEmpty()) refresh(selectedSource, CatalogTab.TARGETS)
                        },
                        shape = SegmentedButtonDefaults.itemShape(1, 2)
                    ) { Text("Targets") }
                }

                // Search pill + Refresh button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = CircleShape,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        placeholder = {
                            Text(if (selectedTab == CatalogTab.MEASUREMENTS) "Search brand or model…" else "Search target…")
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        )
                    )
                    FilledTonalIconButton(
                        onClick = { refresh(selectedSource, selectedTab) },
                        enabled = !loading,
                        modifier = Modifier.size(48.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh catalogue")
                    }
                }

                val shownCount = if (selectedTab == CatalogTab.MEASUREMENTS) filteredMeasurements.size else filteredTargets.size
                Text(
                    text = "$shownCount entries · ${stats.measurementCount + stats.targetCount} cached offline (${stats.totalBytes / 1024} KB)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                error?.let { err ->
                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                if (selectedTab == CatalogTab.MEASUREMENTS) {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        itemsIndexed(
                            items = filteredMeasurements,
                            key = { _, it -> it.sourceId + "|" + it.fileName + "|" + it.model }
                        ) { index, entry ->
                            val itemKey = "m:${entry.sourceId}:${entry.fileName}"
                            val downloaded = itemKey in downloadedKeys
                            val added = itemKey in addedKeys
                            Surface(
                                shape = groupedItemShape(index, filteredMeasurements.size),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = entry.model,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (downloaded) "${entry.brand} · Offline" else entry.brand,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    FilledTonalButton(
                                        enabled = importingKey == null,
                                        shape = CircleShape,
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = if (added) MaterialTheme.colorScheme.tertiaryContainer
                                            else MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = if (added) MaterialTheme.colorScheme.onTertiaryContainer
                                            else MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                        onClick = {
                                            importingKey = itemKey
                                            scope.launch {
                                                try {
                                                    val loaded = withContext(Dispatchers.IO) {
                                                        SquigCatalogRepository.loadMeasurement(context, selectedSource, entry)
                                                    }
                                                    onImported(loaded)
                                                    addedKeys = addedKeys + itemKey
                                                    downloadedKeys = downloadedKeys + itemKey
                                                    addedCount += loaded.size
                                                    stats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                                                } catch (e: Exception) {
                                                    error = e.message ?: "Could not load this measurement."
                                                } finally {
                                                    importingKey = null
                                                }
                                            }
                                        }
                                    ) {
                                        Text(
                                            when {
                                                importingKey == itemKey -> "…"
                                                added -> "Added ✓"
                                                else -> "+ Add"
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        itemsIndexed(
                            items = filteredTargets,
                            key = { _, it -> it.sourceId + "|" + it.fileName }
                        ) { index, entry ->
                            val itemKey = "t:${entry.sourceId}:${entry.fileName}"
                            val downloaded = itemKey in downloadedKeys
                            val added = itemKey in addedKeys
                            Surface(
                                shape = groupedItemShape(index, filteredTargets.size),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = entry.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (downloaded) "${entry.fileName} · Offline" else entry.fileName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    FilledTonalButton(
                                        enabled = importingKey == null,
                                        shape = CircleShape,
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = if (added) MaterialTheme.colorScheme.tertiaryContainer
                                            else MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = if (added) MaterialTheme.colorScheme.onTertiaryContainer
                                            else MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                        onClick = {
                                            importingKey = itemKey
                                            scope.launch {
                                                try {
                                                    val loaded = withContext(Dispatchers.IO) {
                                                        SquigCatalogRepository.loadTarget(context, selectedSource, entry)
                                                    }
                                                    onTargetImported(loaded)
                                                    addedKeys = addedKeys + itemKey
                                                    downloadedKeys = downloadedKeys + itemKey
                                                    addedCount += 1
                                                    stats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                                                } catch (e: Exception) {
                                                    error = e.message ?: "Could not load this target."
                                                } finally {
                                                    importingKey = null
                                                }
                                            }
                                        }
                                    ) {
                                        Text(
                                            when {
                                                importingKey == itemKey -> "…"
                                                added -> "Added ✓"
                                                else -> "+ Add"
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        if (filteredTargets.isEmpty() && !loading) {
                            item {
                                Text(
                                    text = "No target manifest discovered for this source. Use Import file in the top bar for a local target TXT/CSV.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

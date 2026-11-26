package dev.squignative.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SquigCatalogScreen(
    enabledSourceIds: Set<String> = SquigCatalogSources.all.filter { it.canBrowse }.map { it.id }.toSet(),
    onImported: (List<ResponseCurve>) -> Unit,
    onTargetImported: (ResponseCurve) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sources = remember(enabledSourceIds) { SquigCatalogSources.all.filter { it.canBrowse && it.id in enabledSourceIds } }
    var selectedTab by remember { mutableStateOf(CatalogTab.MEASUREMENTS) }
    var search by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<SquigCatalogEntry>>(emptyList()) }
    var targetEntries by remember { mutableStateOf<List<SquigTargetEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var stats by remember { mutableStateOf(SquigLocalRepository.stats(context)) }

    fun refreshAll(tab: CatalogTab = selectedTab) {
        if (sources.isEmpty()) {
            error = "No catalogue sources are enabled. Enable at least one in Settings."
            entries = emptyList(); targetEntries = emptyList(); return
        }
        loading = true; error = null
        scope.launch {
            val failures = mutableListOf<String>()
            if (tab == CatalogTab.MEASUREMENTS) {
                val merged = mutableListOf<SquigCatalogEntry>()
                sources.forEach { source ->
                    runCatching { withContext(Dispatchers.IO) { SquigCatalogRepository.refreshCatalogue(context, source) } }
                        .onSuccess { merged += it }.onFailure { failures += source.name }
                }
                entries = merged.distinctBy { "${it.sourceId}|${it.fileName}|${it.model}" }
            } else {
                val merged = mutableListOf<SquigTargetEntry>()
                sources.forEach { source ->
                    runCatching { withContext(Dispatchers.IO) { SquigCatalogRepository.refreshTargets(context, source) } }
                        .onSuccess { merged += it }.onFailure { failures += source.name }
                }
                targetEntries = merged.distinctBy { "${it.sourceId}|${it.fileName}" }
            }
            if (failures.isNotEmpty()) error = "Some sources could not be refreshed: ${failures.joinToString()}. Showing available results."
            stats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
            loading = false
        }
    }

    LaunchedEffect(sources.map { it.id }, selectedTab) {
        entries = emptyList(); targetEntries = emptyList(); loading = true
        if (sources.isEmpty()) {
            error = "No catalogue sources are enabled. Enable sources in Settings."
            loading = false
        } else {
            val cachedMeasurements = mutableListOf<SquigCatalogEntry>()
            val cachedTargets = mutableListOf<SquigTargetEntry>()
            sources.forEach { source ->
                cachedMeasurements += withContext(Dispatchers.IO) { SquigCatalogRepository.loadCachedCatalogue(context, source) }
                cachedTargets += withContext(Dispatchers.IO) { SquigCatalogRepository.loadCachedTargets(context, source) }
            }
            entries = cachedMeasurements.distinctBy { "${it.sourceId}|${it.fileName}|${it.model}" }
            targetEntries = cachedTargets.distinctBy { "${it.sourceId}|${it.fileName}" }
            loading = false
            refreshAll(selectedTab)
        }
    }

    val filteredMeasurements = remember(entries, search) {
        val q = search.trim()
        entries.filter { q.isBlank() || it.brand.contains(q, true) || it.model.contains(q, true) ||
            it.fileName.contains(q, true) || "${it.brand} ${it.model}".contains(q, true) }
            .sortedWith(compareBy<SquigCatalogEntry>(
                { if (q.isNotBlank() && it.model.equals(q, true)) 0 else 1 },
                { if (q.isNotBlank() && it.model.startsWith(q, true)) 0 else 1 },
                { it.brand.lowercase() }, { it.model.lowercase() }
            ))
    }
    val filteredTargets = remember(targetEntries, search) {
        if (search.isBlank()) targetEntries else targetEntries.filter { it.name.contains(search, true) || it.fileName.contains(search, true) }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Online measurement library", style = MaterialTheme.typography.headlineSmall)
        Text("Searches all enabled catalogues together. Files download only when added and remain available offline.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = selectedTab == CatalogTab.MEASUREMENTS,
                onClick = { selectedTab = CatalogTab.MEASUREMENTS; refreshAll(CatalogTab.MEASUREMENTS) }, label = { Text("Measurements") })
            FilterChip(selected = selectedTab == CatalogTab.TARGETS,
                onClick = { selectedTab = CatalogTab.TARGETS; refreshAll(CatalogTab.TARGETS) }, label = { Text("Targets") })
        }
        OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(if (selectedTab == CatalogTab.MEASUREMENTS) "Search brand, model or filename" else "Search target") })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${if (selectedTab == CatalogTab.MEASUREMENTS) filteredMeasurements.size else filteredTargets.size} results · ${sources.size} sources",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { refreshAll() }, enabled = !loading) { Text("Refresh all") }
        }
        Text("Offline library: ${stats.measurementCount} measurement files · ${stats.targetCount} target files · ${stats.totalBytes / 1024} KB",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (loading) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
        } else if (selectedTab == CatalogTab.MEASUREMENTS) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filteredMeasurements, key = { it.sourceId + it.fileName + it.model }) { entry ->
                    val source = SquigCatalogSources.all.first { it.id == entry.sourceId }
                    val downloaded = SquigCatalogRepository.isMeasurementDownloaded(context, source, entry)
                    Card {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(entry.model, style = MaterialTheme.typography.titleSmall)
                                Text("${entry.brand} · ${source.name}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (downloaded) Text("Available offline", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            }
                            Button(enabled = importing == null, onClick = {
                                importing = entry.fileName
                                scope.launch {
                                    try {
                                        val curves = withContext(Dispatchers.IO) { SquigCatalogRepository.loadMeasurement(context, source, entry) }
                                        onImported(curves)
                                        stats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                                    } catch (e: Exception) { error = e.message ?: "Could not load this measurement." }
                                    finally { importing = null }
                                }
                            }) { Text(if (importing == entry.fileName) "Loading…" else if (downloaded) "Load" else "Add") }
                        }
                    }
                }
                if (filteredMeasurements.isEmpty()) item { Text("No matching measurements. Try a shorter model name or refresh all sources.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filteredTargets, key = { it.sourceId + it.fileName }) { entry ->
                    val source = SquigCatalogSources.all.first { it.id == entry.sourceId }
                    val downloaded = SquigCatalogRepository.isTargetDownloaded(context, source, entry)
                    Card {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(entry.name, style = MaterialTheme.typography.titleSmall)
                                Text(source.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (downloaded) Text("Available offline", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            }
                            Button(enabled = importing == null, onClick = {
                                importing = entry.fileName
                                scope.launch {
                                    try {
                                        val curve = withContext(Dispatchers.IO) { SquigCatalogRepository.loadTarget(context, source, entry) }
                                        onTargetImported(curve)
                                        stats = withContext(Dispatchers.IO) { SquigLocalRepository.stats(context) }
                                    } catch (e: Exception) { error = e.message ?: "Could not load this target." }
                                    finally { importing = null }
                                }
                            }) { Text(if (importing == entry.fileName) "Loading…" else if (downloaded) "Load" else "Add") }
                        }
                    }
                }
                if (filteredTargets.isEmpty()) item { Text("No targets found in enabled sources. You can also import a target TXT/CSV file.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

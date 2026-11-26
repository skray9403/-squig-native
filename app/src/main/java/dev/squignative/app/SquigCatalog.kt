package dev.squignative.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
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
}

data class SquigCatalogEntry(
    val brand: String,
    val model: String,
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
        SquigCatalogSource("vortex", "Vortex Reviews", "https://vortexreviews.squig.link/", description = "Vortex Reviews measurements"),
        SquigCatalogSource("techiefelix", "TechieFelixLP", "https://techiefelixlp.squig.link/", description = "Independent Squiglink instance"),
        SquigCatalogSource("suporsalad", "SupOrSalad", "https://suporsalad.squig.link/", description = "Independent Squiglink instance"),
        SquigCatalogSource("super-review-hp", "Super* Review · Headphones", "https://squig.link/", CatalogKind.HEADPHONE, "data_hp/", "data_hp/phone_book.json", "Super* Review headphone measurements"),
        SquigCatalogSource("audio-discourse-hp", "Audio Discourse · Headphones", "https://headphones.audiodiscourse.com/", CatalogKind.HEADPHONE, "data/", "data/phone_book.json", "Community headphone database"),
        SquigCatalogSource("crinacle", "Crinacle · In-Ear Fidelity model list", "https://crinacle.com/graphs/iems/", cataloguePath = null, description = "Public In-Ear Fidelity measurement list. The measurement files are not exposed through the standard Squiglink catalogue format."),
        SquigCatalogSource("crinacle-5128", "Crinacle · 5128 graph tool", "https://graph.hangout.audio/iem/5128/", cataloguePath = null, description = "Crinacle's graph tool using the B&K Type 5128 simulator."),
        SquigCatalogSource("crinacle-711", "Crinacle · 711 graph tool", "https://graph.hangout.audio/iem/711/", cataloguePath = null, description = "Crinacle's graph tool using the IEC 60318-4 711 coupler."),
        SquigCatalogSource("banbeucmas", "Banbeucmas", "https://banbeu.com/graph/tool/", cataloguePath = null, description = "External graph database"),
        SquigCatalogSource("hypethesonics", "HypetheSonics", "https://www.hypethesonics.com/iemdbc/", cataloguePath = null, description = "External IEM database")
    )
}

object SquigCatalogRepository {
    fun loadCatalogue(source: SquigCatalogSource): List<SquigCatalogEntry> {
        val path = source.cataloguePath ?: throw IllegalArgumentException("This source opens as an external catalogue.")
        val json = fetch(source.baseUrl.trimEnd('/') + "/" + path)
            ?: throw IllegalStateException("Could not download the catalogue from ${source.name}. The site may block direct catalogue access.")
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

    fun loadMeasurement(source: SquigCatalogSource, entry: SquigCatalogEntry): List<ResponseCurve> {
        val base = source.baseUrl.trimEnd('/') + "/" + source.dataDirectory
        val file = encodePath(entry.fileName)
        val left = fetch(base + file + "%20L.txt")?.let(ResponseParser::parse).orEmpty()
        val right = fetch(base + file + "%20R.txt")?.let(ResponseParser::parse).orEmpty()
        val result = mutableListOf<ResponseCurve>()
        if (left.size >= 2) result += ResponseCurve(
            name = "${entry.brand} ${entry.model} · L",
            kind = CurveKind.MEASUREMENT,
            points = left,
            source = "Squiglink · ${source.name}"
        )
        if (right.size >= 2) result += ResponseCurve(
            name = "${entry.brand} ${entry.model} · R",
            kind = CurveKind.MEASUREMENT,
            points = right,
            source = "Squiglink · ${source.name}"
        )
        if (result.isEmpty()) {
            val single = fetch(base + file + ".txt")?.let(ResponseParser::parse).orEmpty()
            if (single.size >= 2) result += ResponseCurve(
                name = "${entry.brand} ${entry.model}",
                kind = CurveKind.MEASUREMENT,
                points = single,
                source = "Squiglink · ${source.name}"
            )
        }
        if (result.isEmpty()) throw IllegalStateException("No measurement files were found for ${entry.brand} ${entry.model}.")
        return result
    }

    private fun JSONArray.strings(): List<String> = buildList {
        for (i in 0 until length()) add(optString(i))
    }

    private fun encodePath(value: String): String = value.split("/").joinToString("/") {
        URLEncoder.encode(it, "UTF-8").replace("+", "%20")
    }

    private fun fetch(urlText: String): String? {
        val connection = runCatching { URL(urlText).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.connectTimeout = 12_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "SquigNative/0.2 Android")
            connection.setRequestProperty("Accept", "application/json,text/plain,*/*;q=0.8")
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
    onImported: (List<ResponseCurve>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedSource by remember { mutableStateOf(SquigCatalogSources.all.first()) }
    var search by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<SquigCatalogEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedSource.id) {
        entries = emptyList()
        error = null
        if (selectedSource.canBrowse) {
            loading = true
            try {
                entries = withContext(Dispatchers.IO) { SquigCatalogRepository.loadCatalogue(selectedSource) }
            } catch (e: Exception) {
                error = e.message ?: "Catalogue unavailable."
            } finally {
                loading = false
            }
        }
    }

    val filtered = remember(entries, search) {
        if (search.isBlank()) entries else entries.filter {
            it.brand.contains(search, true) || it.model.contains(search, true)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Online measurement catalogue", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Choose a measurement source. Results stay attributed to that source because measurement rigs and targets differ.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SquigCatalogSources.all.forEach { source ->
                FilterChip(
                    selected = selectedSource.id == source.id,
                    onClick = { selectedSource = source },
                    label = { Text(source.name, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
        if (!selectedSource.canBrowse) {
            Card {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(selectedSource.description, style = MaterialTheme.typography.bodyMedium)
                    Text("This source is listed separately because it does not expose the standard Squiglink phone_book.json catalogue. Open its own graph database to browse its measurements.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(selectedSource.baseUrl)))
                    }) { Text("Open ${selectedSource.name}") }
                }
            }
        } else {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Search brand or model") }
            )
            Text(
                if (loading) "Loading catalogue…" else "${filtered.size} models · ${selectedSource.name}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (loading) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.sourceId + it.fileName + it.model }) { entry ->
                        Card {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(entry.model, style = MaterialTheme.typography.titleSmall)
                                    Text(entry.brand, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Button(
                                    enabled = importing == null,
                                    onClick = {
                                        importing = entry.fileName
                                        scope.launch {
                                            try {
                                                val curves = withContext(Dispatchers.IO) {
                                                    SquigCatalogRepository.loadMeasurement(selectedSource, entry)
                                                }
                                                onImported(curves)
                                            } catch (e: Exception) {
                                                error = e.message ?: "Could not import this measurement."
                                            } finally {
                                                importing = null
                                            }
                                        }
                                    }
                                ) {
                                    Text(if (importing == entry.fileName) "Loading…" else "Add")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

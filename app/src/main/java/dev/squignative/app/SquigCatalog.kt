package dev.squignative.app
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.IconButton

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
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.AssistChip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.material3.TextButton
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    val description: String = "",
    val rigFamily: RigFamily = RigFamily.IEC_711,
    val rigLabel: String = rigFamily.label,
    val autoEqGitHubPath: String? = null
) {
    val canBrowse: Boolean get() = cataloguePath != null || autoEqGitHubPath != null
    val isAutoEqGitHub: Boolean get() = autoEqGitHubPath != null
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
    private const val AUTOEQ_RAW_BASE = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/"

    val all = listOf(
        SquigCatalogSource("super-review", "Super* Review · IEM", "https://squig.link/", description = "Super* Review IEM database · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("audio-store", "The Audio Store", "https://theaudiostore.squig.link/", description = "The Audio Store measurements · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("audio-discourse-iem", "Audio Discourse · IEM", "https://iems.audiodiscourse.com/", description = "Community IEM database · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("bad-guy", "Bad Guy / HBB", "https://hbb.squig.link/", description = "Hawaii Bad Boy measurements · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("precogvision", "Precogvision", "https://precog.squig.link/", description = "Precogvision measurements · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("rikudou", "Rikudou Goku", "https://rg.squig.link/", description = "Rikudou Goku measurements · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("eplv", "EPLV", "https://eplv.squig.link/", description = "Independent Squiglink instance · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("bedrock", "Bedrock Reviews", "https://bedrock.squig.link/", description = "Bedrock Reviews measurements · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("regancipher", "Regan Cipher", "https://regancipher.squig.link/", description = "Wireless and IEM measurements · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("vortex", "Vortex Reviews", "https://vortex.squig.link/", description = "Vortex Reviews measurements · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("techiefelix", "TechieFelixLP", "https://techiefelixlp.squig.link/", description = "Independent Squiglink instance · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("suporsalad", "SupOrSalad", "https://suporsalad.squig.link/", description = "Independent Squiglink instance · IEC 711", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("super-review-hp", "Super* Review · Headphones", "https://squig.link/", CatalogKind.HEADPHONE, "data_hp/", "data_hp/phone_book.json", "Super* Review headphone measurements · GRAS", rigFamily = RigFamily.GRAS_OE),
        SquigCatalogSource("audio-discourse-hp", "Audio Discourse · Headphones", "https://headphones.audiodiscourse.com/", CatalogKind.HEADPHONE, "data/", "data/phone_book.json", "Community headphone database · GRAS", rigFamily = RigFamily.GRAS_OE),
        // AutoEq GitHub Headphone & IEM Repositories (single case-insensitive tree fetch = 1 API call total)
        SquigCatalogSource("oratory1990-hp", "oratory1990 · Headphones", AUTOEQ_RAW_BASE, CatalogKind.HEADPHONE, cataloguePath = null, description = "520+ over-ear measurements · GRAS 45BC-10", rigFamily = RigFamily.GRAS_OE, rigLabel = "GRAS 45BC-10 (KB5000)", autoEqGitHubPath = "measurements/oratory1990/data/over-ear"),
        SquigCatalogSource("rtings-5128-hp", "RTINGS · Headphones (5128)", AUTOEQ_RAW_BASE, CatalogKind.HEADPHONE, cataloguePath = null, description = "RTINGS modern headphone tests · B&K Type 5128", rigFamily = RigFamily.BK_5128, rigLabel = "B&K Type 5128-B", autoEqGitHubPath = "measurements/rtings/data/over-ear/Bruel & Kjaer 5128"),
        SquigCatalogSource("rtings-hms-hp", "RTINGS · Headphones (HMS II.3)", AUTOEQ_RAW_BASE, CatalogKind.HEADPHONE, cataloguePath = null, description = "RTINGS legacy headphone database · HMS II.3", rigFamily = RigFamily.HMS_II_3, rigLabel = "HEAD HMS II.3", autoEqGitHubPath = "measurements/rtings/data/over-ear/HMS II.3"),
        SquigCatalogSource("rtings-5128-iem", "RTINGS · IEM (5128)", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "RTINGS modern TWS & IEM tests · B&K Type 5128", rigFamily = RigFamily.BK_5128, rigLabel = "B&K Type 5128-B", autoEqGitHubPath = "measurements/rtings/data/in-ear/Bruel & Kjaer 5128"),
        SquigCatalogSource("rtings-hms-iem", "RTINGS · IEM (HMS II.3)", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "RTINGS TWS & IEM database · HMS II.3", rigFamily = RigFamily.HMS_II_3, rigLabel = "HEAD HMS II.3", autoEqGitHubPath = "measurements/rtings/data/in-ear/HMS II.3"),
        SquigCatalogSource("kuulokenurkka-hp", "Kuulokenurkka · Headphones", AUTOEQ_RAW_BASE, CatalogKind.HEADPHONE, cataloguePath = null, description = "260+ over-ear measurements · GRAS", rigFamily = RigFamily.GRAS_OE, rigLabel = "GRAS Over-Ear", autoEqGitHubPath = "measurements/Kuulokenurkka/data/over-ear"),
        SquigCatalogSource("innerfidelity-hp", "InnerFidelity · Headphones", AUTOEQ_RAW_BASE, CatalogKind.HEADPHONE, cataloguePath = null, description = "610+ classic headphone measurements · HMS II.3", rigFamily = RigFamily.HMS_II_3, rigLabel = "HEAD HMS II.3", autoEqGitHubPath = "measurements/Innerfidelity/data/over-ear"),
        SquigCatalogSource("innerfidelity-iem", "InnerFidelity · IEM", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "300+ classic IEM measurements · HMS II.3", rigFamily = RigFamily.HMS_II_3, rigLabel = "HEAD HMS II.3", autoEqGitHubPath = "measurements/Innerfidelity/data/in-ear"),
        SquigCatalogSource("headphone-com-hp", "Headphone.com · Headphones", AUTOEQ_RAW_BASE, CatalogKind.HEADPHONE, cataloguePath = null, description = "225+ over-ear measurements · HMS II.3", rigFamily = RigFamily.HMS_II_3, rigLabel = "HEAD HMS II.3", autoEqGitHubPath = "measurements/Headphone.com Legacy/data/over-ear"),
        SquigCatalogSource("headphone-com-iem", "Headphone.com · IEM", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "90+ IEM measurements · HMS II.3", rigFamily = RigFamily.HMS_II_3, rigLabel = "HEAD HMS II.3", autoEqGitHubPath = "measurements/Headphone.com Legacy/data/in-ear"),
        SquigCatalogSource("filk-hp", "Filk · Headphones", AUTOEQ_RAW_BASE, CatalogKind.HEADPHONE, cataloguePath = null, description = "120+ over-ear measurements · GRAS", rigFamily = RigFamily.GRAS_OE, rigLabel = "GRAS Over-Ear", autoEqGitHubPath = "measurements/Filk/data/over-ear"),
        SquigCatalogSource("kr0mka-hp", "kr0mka · Headphones", AUTOEQ_RAW_BASE, CatalogKind.HEADPHONE, cataloguePath = null, description = "60+ over-ear measurements · GRAS", rigFamily = RigFamily.GRAS_OE, rigLabel = "GRAS Over-Ear", autoEqGitHubPath = "measurements/kr0mka/data/over-ear"),
        SquigCatalogSource("oratory1990-iem", "oratory1990 · IEM", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "oratory1990 IEM database · IEC 711", rigFamily = RigFamily.IEC_711, rigLabel = "IEC 60318-4 (711)", autoEqGitHubPath = "measurements/oratory1990/data/in-ear"),
        SquigCatalogSource("hypethesonics-5128-iem", "HypetheSonics · IEM (5128)", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "HypetheSonics IEM tests · B&K Type 5128", rigFamily = RigFamily.BK_5128, rigLabel = "B&K Type 5128-B", autoEqGitHubPath = "measurements/HypetheSonics/data/in-ear/Bruel & Kjaer 5128"),
        SquigCatalogSource("hypethesonics-gras-iem", "HypetheSonics · IEM (GRAS)", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "150+ IEM measurements · GRAS RA0045", rigFamily = RigFamily.IEC_711, rigLabel = "GRAS RA0045 (711)", autoEqGitHubPath = "measurements/HypetheSonics/data/in-ear/GRAS RA0045"),
        SquigCatalogSource("tonedeafmonk-iem", "ToneDeafMonk · IEM", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "430+ IEM measurements · IEC 711", rigFamily = RigFamily.IEC_711, rigLabel = "IEC 60318-4 (711)", autoEqGitHubPath = "measurements/ToneDeafMonk/data/in-ear"),
        SquigCatalogSource("jaytiss-iem", "Jaytiss · IEM", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "375+ IEM measurements · IEC 711", rigFamily = RigFamily.IEC_711, rigLabel = "IEC 60318-4 (711)", autoEqGitHubPath = "measurements/Jaytiss/data/in-ear"),
        SquigCatalogSource("hiendportable-iem", "Hi End Portable · IEM", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "300+ IEM measurements · IEC 711", rigFamily = RigFamily.IEC_711, rigLabel = "IEC 60318-4 (711)", autoEqGitHubPath = "measurements/Hi End Portable/data/in-ear"),
        SquigCatalogSource("harpo-iem", "Harpo · IEM", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "185+ IEM measurements · IEC 711", rigFamily = RigFamily.IEC_711, rigLabel = "IEC 60318-4 (711)", autoEqGitHubPath = "measurements/Harpo/data/in-ear"),
        SquigCatalogSource("fahryst-iem", "Fahryst · IEM", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "170+ IEM measurements · IEC 711", rigFamily = RigFamily.IEC_711, rigLabel = "IEC 60318-4 (711)", autoEqGitHubPath = "measurements/Fahryst/data/in-ear"),
        SquigCatalogSource("dhrme-iem", "DHRME · IEM", AUTOEQ_RAW_BASE, CatalogKind.IEM, cataloguePath = null, description = "95+ IEM & TWS measurements · IEC 711", rigFamily = RigFamily.IEC_711, rigLabel = "IEC 60318-4 (711)", autoEqGitHubPath = "measurements/DHRME/data/in-ear"),
        // External browser-only links
        SquigCatalogSource("crinacle", "Crinacle · In-Ear Fidelity model list", "https://crinacle.com/graphs/iems/", cataloguePath = null, description = "Measurement list is not exposed through the standard Squiglink catalogue format.", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("crinacle-5128", "Crinacle · 5128 graph tool", "https://graph.hangout.audio/iem/5128/", cataloguePath = null, description = "Crinacle's graph tool using the B&K Type 5128 simulator.", rigFamily = RigFamily.BK_5128),
        SquigCatalogSource("crinacle-711", "Crinacle · 711 graph tool", "https://graph.hangout.audio/iem/711/", cataloguePath = null, description = "Crinacle's graph tool using the IEC 60318-4 711 coupler.", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("banbeucmas", "Banbeucmas", "https://banbeu.com/graph/tool/", cataloguePath = null, description = "External graph database", rigFamily = RigFamily.IEC_711),
        SquigCatalogSource("hypethesonics", "HypetheSonics", "https://www.hypethesonics.com/iemdbc/", cataloguePath = null, description = "External IEM database", rigFamily = RigFamily.BK_5128)
    )
    val defaultBrowsableIds: List<String> = all.filter { it.canBrowse }.map { it.id }
    fun byId(id: String): SquigCatalogSource? = all.firstOrNull { it.id == id }
    fun forRigFamily(rigFamily: RigFamily, preferredIds: List<String>): List<SquigCatalogSource> {
        val ordered = preferredIds.mapNotNull(::byId) + all.filter { it.canBrowse && it.id !in preferredIds }
        return ordered.distinctBy { it.id }.filter { it.canBrowse && it.rigFamily == rigFamily }
    }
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
        return if (source.isAutoEqGitHub) parseAutoEqGitHubCatalogue(source, raw) else parseCatalogue(source, raw)
    }

    private fun autoEqTargetsForRig(source: SquigCatalogSource): List<SquigTargetEntry> {
        val files = when (source.rigFamily) {
            RigFamily.BK_5128 -> listOf(
                "Diffuse field 5128 -1dB per octave.csv",
                "Diffuse field 5128.csv",
                "JM-1 with Harman filters.csv",
                "LMG 5128 0.6.csv"
            )
            RigFamily.GRAS_OE -> listOf(
                "Harman over-ear 2018.csv",
                "Harman over-ear 2018 without bass.csv",
                "Diffuse field GRAS KEMAR.csv"
            )
            RigFamily.HMS_II_3 -> listOf(
                "Rtings Harman over-ear 2018.csv",
                "Rtings original.csv",
                "Innerfidelity Harman over-ear 2018.csv",
                "HMS II.3 Harman over-ear 2018 without bass.csv"
            )
            else -> listOf(
                "Harman in-ear 2019.csv",
                "AutoEq in-ear.csv",
                "Harman in-ear 2017-2.csv"
            )
        }
        return files.map { f -> SquigTargetEntry(f.removeSuffix(".csv"), "targets/$f", source.id) }
    }

    private const val AUTOEQ_TREE_URL = "https://api.github.com/repos/jaakkopasanen/AutoEq/git/trees/master?recursive=1"
    private const val AUTOEQ_TREE_CACHE_KEY = "autoeq-master-tree-v1"
    private val autoEqTreeLock = Any()
    @Volatile private var autoEqTreePaths: List<String>? = null
    @Volatile private var autoEqTreeFetchedAtMs: Long = 0L

    private fun getOrFetchAutoEqTreePaths(context: Context, forceNetwork: Boolean = false): List<String>? {
        val now = System.currentTimeMillis()
        val cachedMem = autoEqTreePaths
        if (!forceNetwork && cachedMem != null && (now - autoEqTreeFetchedAtMs) < 10 * 60_000L) {
            return cachedMem
        }
        synchronized(autoEqTreeLock) {
            val recheck = autoEqTreePaths
            if (!forceNetwork && recheck != null && (System.currentTimeMillis() - autoEqTreeFetchedAtMs) < 10 * 60_000L) {
                return recheck
            }
            val raw = fetchText(AUTOEQ_TREE_URL)
            if (raw != null) {
                val parsed = parseAutoEqTreeCsvPaths(raw)
                if (parsed.isNotEmpty()) {
                    autoEqTreePaths = parsed
                    autoEqTreeFetchedAtMs = System.currentTimeMillis()
                    SquigLocalRepository.saveCatalogue(context, AUTOEQ_TREE_CACHE_KEY, parsed.joinToString("\n"))
                    return parsed
                }
            }
            val diskRaw = SquigLocalRepository.cachedCatalogue(context, AUTOEQ_TREE_CACHE_KEY)
            if (!diskRaw.isNullOrBlank()) {
                val diskPaths = diskRaw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                if (diskPaths.isNotEmpty()) {
                    autoEqTreePaths = diskPaths
                    autoEqTreeFetchedAtMs = System.currentTimeMillis()
                    return diskPaths
                }
            }
            return autoEqTreePaths
        }
    }

    private fun parseAutoEqTreeCsvPaths(treeJson: String): List<String> {
        val root = runCatching { JSONObject(treeJson) }.getOrNull() ?: return emptyList()
        val tree = root.optJSONArray("tree") ?: return emptyList()
        val out = ArrayList<String>(6000)
        for (i in 0 until tree.length()) {
            val obj = tree.optJSONObject(i) ?: continue
            val p = obj.optString("path")
            if (p.startsWith("measurements/", ignoreCase = true) && p.endsWith(".csv", ignoreCase = true)) {
                out.add(p)
            }
        }
        return out
    }

    fun refreshCatalogue(context: Context, source: SquigCatalogSource): List<SquigCatalogEntry> {
        if (source.autoEqGitHubPath != null) {
            val treePaths = getOrFetchAutoEqTreePaths(context, forceNetwork = false)
            if (!treePaths.isNullOrEmpty()) {
                val prefix = source.autoEqGitHubPath.trimEnd('/') + "/"
                val matched = treePaths.mapNotNull { fullPath ->
                    if (!fullPath.startsWith(prefix, ignoreCase = true)) return@mapNotNull null
                    val remainder = fullPath.substring(prefix.length)
                    if (remainder.contains('/')) return@mapNotNull null
                    val model = remainder.removeSuffix(".csv").removeSuffix(".CSV")
                    SquigCatalogEntry(brand = "", model = model, fileName = fullPath, sourceId = source.id)
                }.distinctBy { it.model.lowercase() }
                    .sortedBy { it.model.lowercase() }
                if (matched.isNotEmpty()) {
                    val json = JSONArray().apply {
                        matched.forEach { e ->
                            put(JSONObject().put("name", e.fileName.substringAfterLast('/')).put("path", e.fileName))
                        }
                    }
                    SquigLocalRepository.saveCatalogue(context, source.id, json.toString())
                    return matched
                }
            }
            val apiUrl = "https://api.github.com/repos/jaakkopasanen/AutoEq/contents/" + encodePath(source.autoEqGitHubPath)
            val fresh = fetchText(apiUrl)
            if (fresh != null) {
                val parsed = parseAutoEqGitHubCatalogue(source, fresh)
                if (parsed.isNotEmpty()) {
                    SquigLocalRepository.saveCatalogue(context, source.id, fresh)
                    return parsed
                }
            }
            val cached = loadCachedCatalogue(context, source)
            if (cached.isNotEmpty()) return cached
            throw IllegalStateException("Could not download AutoEq catalogue from ${source.name}.")
        }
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

    private fun parseAutoEqGitHubCatalogue(source: SquigCatalogSource, json: String): List<SquigCatalogEntry> {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val entries = mutableListOf<SquigCatalogEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name")
            val fullPath = obj.optString("path").ifBlank { name }
            if (!name.endsWith(".csv", ignoreCase = true) && !fullPath.endsWith(".csv", ignoreCase = true)) continue
            val leaf = name.ifBlank { fullPath.substringAfterLast('/') }
            val model = leaf.removeSuffix(".csv").removeSuffix(".CSV")
            entries += SquigCatalogEntry(brand = "", model = model, fileName = fullPath, sourceId = source.id)
        }
        return entries.distinctBy { it.model.lowercase() }.sortedBy { it.model.lowercase() }
    }

    fun loadCachedTargets(context: Context, source: SquigCatalogSource): List<SquigTargetEntry> {
        val raw = SquigLocalRepository.cachedCatalogue(context, "${source.id}-targets") ?: return emptyList()
        return parseTargets(source, raw)
    }

    fun refreshTargets(context: Context, source: SquigCatalogSource): List<SquigTargetEntry> {
        if (source.isAutoEqGitHub) {
            return autoEqTargetsForRig(source)
        }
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
        if (source.autoEqGitHubPath != null) {
            val baseName = entry.fileName.substringAfterLast('/').removeSuffix(".csv").removeSuffix(".CSV")
            val cached = SquigLocalRepository.readAsset(context, source.id, "measurement", baseName, "S")
            val body = cached ?: run {
                val relPath = if (entry.fileName.contains('/')) entry.fileName else "${source.autoEqGitHubPath}/${entry.fileName}"
                val url = source.baseUrl.trimEnd('/') + "/" + encodePath(relPath)
                val text = fetchText(url) ?: throw IllegalStateException("Could not download ${entry.model} from ${source.name}.")
                if (ResponseParser.parse(text).size < 2) throw IllegalStateException("Invalid CSV for ${entry.model}.")
                SquigLocalRepository.saveAsset(context, source.id, "measurement", entry.brand, entry.model, baseName, "S", text)
                text
            }
            val pts = ResponseParser.parse(body)
            return listOf(
                ResponseCurve(
                    name = entry.model,
                    kind = CurveKind.MEASUREMENT,
                    points = pts,
                    source = "AutoEq · ${source.name}",
                    rigFamily = source.rigFamily,
                    rigLabel = source.rigLabel
                )
            )
        }
        val leftText = loadMeasurementText(context, source, entry, "L")
        val rightText = loadMeasurementText(context, source, entry, "R")
        val leftPts = leftText?.let { ResponseParser.parse(it) }?.takeIf { it.size >= 2 }
        val rightPts = rightText?.let { ResponseParser.parse(it) }?.takeIf { it.size >= 2 }
        val baseTitle = "${entry.brand} ${entry.model}".trim()

        if (leftPts != null && rightPts != null) {
            val avgPts = CurveMath.average(listOf(leftPts, rightPts))
            return listOf(
                ResponseCurve(
                    name = baseTitle,
                    kind = CurveKind.MEASUREMENT,
                    points = avgPts,
                    source = "Squiglink · ${source.name}",
                    rigFamily = source.rigFamily,
                    rigLabel = source.rigLabel,
                    leftPoints = leftPts,
                    rightPoints = rightPts,
                    channelMode = ChannelMode.AVG
                )
            )
        }
        if (leftPts != null) {
            return listOf(
                ResponseCurve(
                    name = "$baseTitle · L",
                    kind = CurveKind.MEASUREMENT,
                    points = leftPts,
                    source = "Squiglink · ${source.name}",
                    rigFamily = source.rigFamily,
                    rigLabel = source.rigLabel,
                    leftPoints = leftPts,
                    channelMode = ChannelMode.LEFT
                )
            )
        }
        if (rightPts != null) {
            return listOf(
                ResponseCurve(
                    name = "$baseTitle · R",
                    kind = CurveKind.MEASUREMENT,
                    points = rightPts,
                    source = "Squiglink · ${source.name}",
                    rightPoints = rightPts,
                    channelMode = ChannelMode.RIGHT
                )
            )
        }
        val single = loadMeasurementText(context, source, entry, "S")
        val singlePts = single?.let { ResponseParser.parse(it) }?.takeIf { it.size >= 2 }
            ?: throw IllegalStateException("No measurement files were found for $baseTitle.")
        return listOf(
            ResponseCurve(
                name = baseTitle,
                kind = CurveKind.MEASUREMENT,
                points = singlePts,
                source = "Squiglink · ${source.name}",
                rigFamily = source.rigFamily,
                rigLabel = source.rigLabel
            )
        )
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
            source = "Target · ${source.name} · ${entry.fileName}",
            rigFamily = source.rigFamily,
            rigLabel = source.rigLabel
        )
    }

    fun isMeasurementDownloaded(context: Context, source: SquigCatalogSource, entry: SquigCatalogEntry): Boolean {
        val baseName = entry.fileName
            .substringAfterLast('/')
            .removeSuffix(".txt")
            .removeSuffix(".TXT")
            .removeSuffix(".csv")
            .removeSuffix(".CSV")
        return SquigLocalRepository.hasAsset(context, source.id, "measurement", baseName, "L") ||
            SquigLocalRepository.hasAsset(context, source.id, "measurement", baseName, "R") ||
            SquigLocalRepository.hasAsset(context, source.id, "measurement", baseName, "S")
    }

    fun isTargetDownloaded(context: Context, source: SquigCatalogSource, entry: SquigTargetEntry): Boolean =
        SquigLocalRepository.hasAsset(context, source.id, "target", entry.fileName, "T")

    data class RigOnlineMatch(
        val title: String,
        val subtitle: String,
        val isTarget: Boolean,
        val source: SquigCatalogSource,
        val targetEntry: SquigTargetEntry? = null,
        val deviceEntry: SquigCatalogEntry? = null
    )

    /**
     * Searches online strictly within sources sharing the requested RigFamily.
     * Always returns rig-matched Targets first, followed by matching devices/headphones.
     */
    fun searchRigMatchedOnline(
        context: Context,
        rigFamily: RigFamily,
        preferredSourceIds: List<String>,
        query: String = ""
    ): List<RigOnlineMatch> {
        val sources = SquigCatalogSources.forRigFamily(rigFamily, preferredSourceIds)
        if (sources.isEmpty()) return emptyList()
        val matches = mutableListOf<RigOnlineMatch>()
        val seenTargets = mutableSetOf<String>()

        // 1. Gather rig-matched targets (prefer AutoEq canonical rig targets first, then Squiglink targets)
        val targetSources = sources.sortedByDescending { it.isAutoEqGitHub }.take(3)
        for (src in targetSources) {
            val targets = runCatching {
                loadCachedTargets(context, src).ifEmpty { refreshTargets(context, src) }
            }.getOrDefault(emptyList())
            for (t in targets) {
                if (query.isNotBlank() && !t.name.contains(query, ignoreCase = true)) continue
                if (seenTargets.add(t.name.lowercase())) {
                    matches += RigOnlineMatch(
                        title = t.name,
                        subtitle = "Target · ${src.name} · ${src.rigFamily.shortBadge}",
                        isTarget = true,
                        source = src,
                        targetEntry = t
                    )
                }
            }
            if (matches.size >= 6) break
        }

        // 2. If user typed a device query (or we want sample reference devices), search rig-matched catalogues
        val hasQuery = CatalogSearchMatcher.tokenize(query).isNotEmpty()
        for (src in sources.take(6)) {
            val cat = runCatching {
                loadCachedCatalogue(context, src).ifEmpty { refreshCatalogue(context, src) }
            }.getOrDefault(emptyList())
            val filtered = if (!hasQuery) {
                cat.take(6)
            } else {
                cat.mapNotNull { entry ->
                    val score = CatalogSearchMatcher.scoreMatch(query, "${entry.brand} ${entry.model}")
                    if (score != null) score to entry else null
                }.sortedBy { it.first }.take(8).map { it.second }
            }
            for (e in filtered) {
                val label = "${e.brand} ${e.model}".trim()
                matches += RigOnlineMatch(
                    title = label,
                    subtitle = "${src.name} · ${src.rigFamily.shortBadge}",
                    isTarget = false,
                    source = src,
                    deviceEntry = e
                )
            }
            if (matches.size >= 18) break
        }
        return matches
    }

    data class SameRigPairMatch(
        val rigFamily: RigFamily,
        val sourceDb: SquigCatalogSource,
        val sourceEntry: SquigCatalogEntry,
        val targetDb: SquigCatalogSource,
        val targetEntry: SquigCatalogEntry,
        val score: Int,
        val sameDatabase: Boolean
    )

    data class RigPairSearchResult(
        val pairs: List<SameRigPairMatch>,
        val targetOnSourceRig: List<Pair<SquigCatalogSource, SquigCatalogEntry>>,
        val sourceOnTargetRig: List<Pair<SquigCatalogSource, SquigCatalogEntry>>
    )

    internal fun cleanDeviceQuery(raw: String): String =
        raw.replace(Regex("""\s*[·•]\s*(L|R|Avg|Left|Right)$""", RegexOption.IGNORE_CASE), "").trim()

    internal fun pairSameRigCandidates(
        sourceQueryRaw: String,
        targetQueryRaw: String,
        sourceRig: RigFamily,
        targetRig: RigFamily,
        catalogBySource: List<Pair<SquigCatalogSource, List<SquigCatalogEntry>>>
    ): RigPairSearchResult {
        val srcQuery = cleanDeviceQuery(sourceQueryRaw)
        val tgtQuery = cleanDeviceQuery(targetQueryRaw)
        if (CatalogSearchMatcher.tokenize(srcQuery).isEmpty() || CatalogSearchMatcher.tokenize(tgtQuery).isEmpty()) {
            return RigPairSearchResult(emptyList(), emptyList(), emptyList())
        }

        data class ScoredCandidate(
            val source: SquigCatalogSource,
            val entry: SquigCatalogEntry,
            val score: Int
        )

        val srcByRig = mutableMapOf<RigFamily, MutableList<ScoredCandidate>>()
        val tgtByRig = mutableMapOf<RigFamily, MutableList<ScoredCandidate>>()

        for ((db, entries) in catalogBySource) {
            if (db.rigFamily == RigFamily.UNKNOWN) continue
            for (e in entries) {
                val label = "${e.brand} ${e.model}".trim()
                CatalogSearchMatcher.scoreMatch(srcQuery, label)?.let { sc ->
                    srcByRig.getOrPut(db.rigFamily) { mutableListOf() }.add(ScoredCandidate(db, e, sc))
                }
                CatalogSearchMatcher.scoreMatch(tgtQuery, label)?.let { sc ->
                    tgtByRig.getOrPut(db.rigFamily) { mutableListOf() }.add(ScoredCandidate(db, e, sc))
                }
            }
        }

        val pairs = mutableListOf<SameRigPairMatch>()
        val allRigs = (srcByRig.keys intersect tgtByRig.keys)
        for (rig in allRigs) {
            val topSrc = srcByRig[rig].orEmpty()
                .sortedBy { it.score }
                .distinctBy { "${it.source.id}|${it.entry.brand.lowercase()}|${it.entry.model.lowercase()}" }
                .take(4)
            val topTgt = tgtByRig[rig].orEmpty()
                .sortedBy { it.score }
                .distinctBy { "${it.source.id}|${it.entry.brand.lowercase()}|${it.entry.model.lowercase()}" }
                .take(4)

            for (s in topSrc) {
                for (t in topTgt) {
                    val sameEntry = s.source.id == t.source.id &&
                        s.entry.fileName.equals(t.entry.fileName, ignoreCase = true)
                    if (sameEntry) continue
                    val sameDb = s.source.id == t.source.id
                    pairs += SameRigPairMatch(
                        rigFamily = rig,
                        sourceDb = s.source,
                        sourceEntry = s.entry,
                        targetDb = t.source,
                        targetEntry = t.entry,
                        score = s.score + t.score,
                        sameDatabase = sameDb
                    )
                }
            }
        }

        val rankedPairs = pairs
            .sortedWith(
                compareByDescending<SameRigPairMatch> { it.sameDatabase }
                    .thenBy { it.score }
                    .thenBy { it.rigFamily.ordinal }
            )
            .distinctBy {
                "${it.rigFamily.name}|${it.sourceEntry.brand.lowercase()}|${it.sourceEntry.model.lowercase()}|" +
                    "${it.targetEntry.brand.lowercase()}|${it.targetEntry.model.lowercase()}"
            }
            .take(12)

        val targetOnSource = if (sourceRig != RigFamily.UNKNOWN) {
            tgtByRig[sourceRig].orEmpty()
                .sortedBy { it.score }
                .distinctBy { "${it.source.id}|${it.entry.model.lowercase()}" }
                .take(5)
                .map { it.source to it.entry }
        } else emptyList()

        val sourceOnTarget = if (targetRig != RigFamily.UNKNOWN) {
            srcByRig[targetRig].orEmpty()
                .sortedBy { it.score }
                .distinctBy { "${it.source.id}|${it.entry.model.lowercase()}" }
                .take(5)
                .map { it.source to it.entry }
        } else emptyList()

        return RigPairSearchResult(
            pairs = rankedPairs,
            targetOnSourceRig = targetOnSource,
            sourceOnTargetRig = sourceOnTarget
        )
    }

    /**
     * Searches across all enabled browsable sources for same-rig measurement pairs
     * matching the user's two currently selected devices.
     */
    suspend fun findSameRigPairs(
        context: Context,
        sourceName: String,
        targetName: String,
        sourceRig: RigFamily,
        targetRig: RigFamily,
        preferredSourceIds: List<String>
    ): RigPairSearchResult = coroutineScope {
        val ordered = (preferredSourceIds.mapNotNull(SquigCatalogSources::byId) +
            SquigCatalogSources.all.filter { it.canBrowse })
            .distinctBy { it.id }
            .filter { it.canBrowse && it.rigFamily != RigFamily.UNKNOWN }

        val loaded = ordered.map { src ->
            async(Dispatchers.IO) {
                val list = loadCachedCatalogue(context, src).ifEmpty {
                    runCatching { refreshCatalogue(context, src) }.getOrDefault(emptyList())
                }
                src to list
            }
        }.awaitAll()

        pairSameRigCandidates(
            sourceQueryRaw = sourceName,
            targetQueryRaw = targetName,
            sourceRig = sourceRig,
            targetRig = targetRig,
            catalogBySource = loaded
        )
    }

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

private data class IndexedMeasurement(
    val entry: SquigCatalogEntry,
    val source: SquigCatalogSource,
    val priority: Int,
    val searchKey: String
)

private data class IndexedTarget(
    val entry: SquigTargetEntry,
    val source: SquigCatalogSource,
    val priority: Int,
    val searchKey: String
)

object CatalogSearchMatcher {
    private val nonAlnum = Regex("[^a-z0-9]+")
    private val alphaNumBoundary = Regex("(?<=[a-z])(?=[0-9])|(?<=[0-9])(?=[a-z])")

    fun normalize(raw: String): String =
        raw.lowercase().replace(nonAlnum, " ").trim()

    /**
     * Splits on non-alphanumeric separators AND letter<->digit boundaries so queries like
     * `bt520`, `520bt`, `hd650`, `wh1000xm5`, or `space2` match regardless of spacing or order.
     */
    fun tokenize(raw: String): List<String> {
        val norm = normalize(raw)
        if (norm.isEmpty()) return emptyList()
        return norm.split(" ")
            .flatMap { part -> part.split(alphaNumBoundary) }
            .filter { it.isNotEmpty() }
    }

    /**
     * Returns a relevance score (lower is better), or null if the target does not match.
     * Supports case-insensitivity, letter/number boundary splits, out-of-order tokens,
     * prefix/substring matches, and 1-edit Damerau-Levenshtein typo tolerance for tokens >= 4 chars.
     */
    fun scoreMatch(queryRaw: String, targetRaw: String): Int? {
        val qTokens = tokenize(queryRaw)
        if (qTokens.isEmpty()) return 0
        val tNorm = normalize(targetRaw)
        val tTokens = tokenize(targetRaw)
        if (tTokens.isEmpty()) return null
        val qNorm = normalize(queryRaw)
        val tCompact = tNorm.replace(" ", "")
        val qCompact = qNorm.replace(" ", "")

        var tokenCost = 0
        for (qt in qTokens) {
            val best = bestTokenCost(qt, tTokens, tNorm) ?: return null
            tokenCost += best
        }

        val bonus = when {
            tNorm == qNorm || tCompact == qCompact -> 0
            tNorm.startsWith(qNorm) || tCompact.startsWith(qCompact) -> 10
            tNorm.contains(qNorm) || tCompact.contains(qCompact) -> 20
            else -> 40
        }
        return bonus + tokenCost
    }

    private fun bestTokenCost(qt: String, tTokens: List<String>, tNorm: String): Int? {
        var best: Int? = null
        for (tt in tTokens) {
            if (tt == qt) return 0
            if (tt.startsWith(qt)) {
                if (best == null || 1 < best) best = 1
            } else if (tt.contains(qt)) {
                if (best == null || 2 < best) best = 2
            } else if (qt.length >= 4 && kotlin.math.abs(tt.length - qt.length) <= 1 && isWithinOneEdit(qt, tt)) {
                if (best == null || 5 < best) best = 5
            }
        }
        if (best == null && qt.length >= 2 && tNorm.contains(qt)) {
            best = 3
        }
        return best
    }

    private fun isWithinOneEdit(a: String, b: String): Boolean {
        if (a == b) return true
        val la = a.length
        val lb = b.length
        if (kotlin.math.abs(la - lb) > 1) return false
        if (la == lb) {
            var diff1 = -1
            var diff2 = -1
            for (i in 0 until la) {
                if (a[i] != b[i]) {
                    if (diff1 == -1) diff1 = i
                    else if (diff2 == -1) diff2 = i
                    else return false
                }
            }
            if (diff2 == -1) return true // 1 substitution
            return diff2 == diff1 + 1 && a[diff1] == b[diff2] && a[diff2] == b[diff1] // adjacent transposition
        }
        val shorter = if (la < lb) a else b
        val longer = if (la < lb) b else a
        var i = 0
        var j = 0
        var skipped = false
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] == longer[j]) {
                i++
                j++
            } else {
                if (skipped) return false
                skipped = true
                j++
            }
        }
        return true
    }
}

private fun normalizeSearchText(raw: String): String = CatalogSearchMatcher.normalize(raw)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SquigCatalogScreen(
    enabledSourceIds: List<String>,
    recentSearches: List<String> = emptyList(),
    onRecordSearch: (String) -> Unit = {},
    onClearRecentSearches: () -> Unit = {},
    onImported: (List<ResponseCurve>) -> Unit,
    onTargetImported: (ResponseCurve) -> Unit,
    onImportLocal: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importMenuOpen by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(CatalogTab.MEASUREMENTS) }
    var search by remember { mutableStateOf("") }
    var indexedMeasurements by remember { mutableStateOf<List<IndexedMeasurement>>(emptyList()) }
    var indexedTargets by remember { mutableStateOf<List<IndexedTarget>>(emptyList()) }
    var downloadedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var addedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var addedCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var importingKey by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val activeSources = remember(enabledSourceIds) {
        enabledSourceIds.mapNotNull { SquigCatalogSources.byId(it) }.filter { it.canBrowse }
    }

    suspend fun loadAllSources(forceNetwork: Boolean) {
        if (activeSources.isEmpty()) {
            indexedMeasurements = emptyList()
            indexedTargets = emptyList()
            return
        }
        loading = true
        error = null
        try {
            val (measList, tgtList, dlSet) = withContext(Dispatchers.IO) {
                coroutineScope {
                    val perSource = activeSources.mapIndexed { priority, source ->
                        async {
                            val cachedM = SquigCatalogRepository.loadCachedCatalogue(context, source)
                            val meas = if (forceNetwork || cachedM.isEmpty()) {
                                runCatching { SquigCatalogRepository.refreshCatalogue(context, source) }
                                    .getOrDefault(cachedM)
                            } else cachedM

                            val cachedT = SquigCatalogRepository.loadCachedTargets(context, source)
                            val tgts = if ((forceNetwork && selectedTab == CatalogTab.TARGETS) ||
                                (selectedTab == CatalogTab.TARGETS && cachedT.isEmpty())
                            ) {
                                runCatching { SquigCatalogRepository.refreshTargets(context, source) }
                                    .getOrDefault(cachedT)
                            } else cachedT

                            val dl = buildSet {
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
                            Triple(
                                meas.map { e ->
                                    IndexedMeasurement(
                                        entry = e,
                                        source = source,
                                        priority = priority,
                                        searchKey = normalizeSearchText("${e.brand} ${e.model} ${source.name}")
                                    )
                                },
                                tgts.map { t ->
                                    IndexedTarget(
                                        entry = t,
                                        source = source,
                                        priority = priority,
                                        searchKey = normalizeSearchText("${t.name} ${t.fileName} ${source.name}")
                                    )
                                },
                                dl
                            )
                        }
                    }.awaitAll()

                    Triple(
                        perSource.flatMap { it.first },
                        perSource.flatMap { it.second },
                        perSource.flatMap { it.third }.toSet()
                    )
                }
            }
            indexedMeasurements = measList
            indexedTargets = tgtList
            downloadedKeys = dlSet
        } catch (e: Exception) {
            error = e.message ?: "Catalogue sync failed."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(activeSources, selectedTab) {
        loadAllSources(forceNetwork = false)
    }

    val queryTokens = remember(search) {
        CatalogSearchMatcher.tokenize(search)
    }

    val filteredMeasurements = remember(indexedMeasurements, search, queryTokens) {
        if (queryTokens.isEmpty()) {
            indexedMeasurements.take(250)
        } else {
            indexedMeasurements
                .asSequence()
                .mapNotNull { item ->
                    val modelScore = CatalogSearchMatcher.scoreMatch(search, "${item.entry.brand} ${item.entry.model}")
                    val fullScore = modelScore ?: CatalogSearchMatcher.scoreMatch(search, item.searchKey)?.plus(15)
                    if (fullScore != null) fullScore to item else null
                }
                .sortedWith(
                    compareBy<Pair<Int, IndexedMeasurement>> { it.first }
                        .thenBy { it.second.priority }
                        .thenBy { it.second.entry.brand.lowercase() }
                        .thenBy { it.second.entry.model.lowercase() }
                )
                .take(250)
                .map { it.second }
                .toList()
        }
    }

    val filteredTargets = remember(indexedTargets, search, queryTokens) {
        if (queryTokens.isEmpty()) {
            indexedTargets
        } else {
            indexedTargets
                .asSequence()
                .mapNotNull { item ->
                    val score = CatalogSearchMatcher.scoreMatch(search, item.searchKey)
                    if (score != null) score to item else null
                }
                .sortedWith(
                    compareBy<Pair<Int, IndexedTarget>> { it.first }
                        .thenBy { it.second.priority }
                        .thenBy { it.second.entry.name.lowercase() }
                )
                .map { it.second }
                .toList()
        }
    }

    val bgColor = MaterialTheme.colorScheme.background

    Scaffold(
        containerColor = bgColor,
        topBar = {
            TopAppBar(
                title = { Text("Add curve", style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = onClose,
                        modifier = Modifier.padding(start = AppSpacing.sm),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Box(modifier = Modifier.padding(end = AppSpacing.md)) {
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
                colors = TopAppBarDefaults.topAppBarColors(containerColor = bgColor)
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
            ) {
                // 2.1 Borderless M3E pill toggle (Photos / Collections style): Device / Target | Published Targets
                ExpressiveToggleGroup(
                    options = listOf("Device / Target", "Published Targets"),
                    selectedIndex = if (selectedTab == CatalogTab.MEASUREMENTS) 0 else 1,
                    onSelect = { idx ->
                        selectedTab = if (idx == 0) CatalogTab.MEASUREMENTS else CatalogTab.TARGETS
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                // 2.2 Clean single-line borderless tonal Search bar ("Search") + Clear + Refresh
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = CircleShape,
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingIcon = if (search.isNotEmpty()) {
                            {
                                IconButton(onClick = { search = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                        } else null,
                        placeholder = { Text("Search", maxLines = 1) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onRecordSearch(search) }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent
                        )
                    )
                    FilledTonalIconButton(
                        onClick = { scope.launch { loadAllSources(forceNetwork = true) } },
                        enabled = !loading,
                        modifier = Modifier.size(52.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh catalogues")
                    }
                }

                // 2.3 Contextual Recent Searches chips when query is empty
                if (search.isBlank() && recentSearches.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(recentSearches, key = { it }) { recent ->
                            AssistChip(
                                onClick = { search = recent },
                                shape = CircleShape,
                                border = null,
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.History,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(recent, maxLines = 1) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            )
                        }
                        item {
                            TextButton(
                                onClick = onClearRecentSearches,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Clear", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                // 2.4 Non-colliding source metadata & priority link
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val totalIndexed = if (selectedTab == CatalogTab.MEASUREMENTS) indexedMeasurements.size else indexedTargets.size
                    val shownCount = if (selectedTab == CatalogTab.MEASUREMENTS) filteredMeasurements.size else filteredTargets.size
                    val meta = if (search.isBlank()) {
                        "${activeSources.size} sources · $totalIndexed indexed"
                    } else {
                        "$shownCount matches · ${activeSources.size} sources"
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onOpenSettings,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Sources & priority", style = MaterialTheme.typography.labelLarge)
                    }
                }

                if (loading) {
                    ExpressiveLoadingBar(label = "Syncing catalogues…")
                }

                error?.let { err ->
                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                if (activeSources.isEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(AppSpacing.lg),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
                        ) {
                            Text("No catalogue sources enabled", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Enable one or more databases in Settings to search and download curves.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = onOpenSettings, shape = CircleShape) {
                                Text("Open source settings")
                            }
                        }
                    }
                } else {
                    val pullState = rememberPullToRefreshState()
                    PullToRefreshBox(
                        isRefreshing = loading,
                        onRefresh = { scope.launch { loadAllSources(forceNetwork = true) } },
                        state = pullState,
                        indicator = {
                            PullToRefreshDefaults.LoadingIndicator(
                                state = pullState,
                                isRefreshing = loading,
                                modifier = Modifier.align(Alignment.TopCenter)
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                    if (selectedTab == CatalogTab.MEASUREMENTS) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        contentPadding = PaddingValues(bottom = AppSpacing.dockClearance + AppSpacing.xl)
                    ) {
                        itemsIndexed(
                            items = filteredMeasurements,
                            key = { _, it -> "${it.priority}|${it.entry.sourceId}|${it.entry.fileName}|${it.entry.model}" }
                        ) { index, indexed ->
                            val entry = indexed.entry
                            val source = indexed.source
                            val itemKey = "m:${entry.sourceId}:${entry.fileName}"
                            val downloaded = itemKey in downloadedKeys
                            val added = itemKey in addedKeys
                            Surface(
                                shape = groupedItemShape(index, filteredMeasurements.size, outer = 16.dp, inner = 4.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth().animateItem()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
                                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "${entry.brand} ${entry.model}".trim(),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append("#${indexed.priority + 1} · ${source.name}")
                                                if (downloaded) append(" · Offline")
                                            },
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
                                            if (search.isNotBlank()) onRecordSearch(search)
                                            importingKey = itemKey
                                            scope.launch {
                                                try {
                                                    val loaded = withContext(Dispatchers.IO) {
                                                        SquigCatalogRepository.loadMeasurement(context, source, entry)
                                                    }
                                                    onImported(loaded)
                                                    addedKeys = addedKeys + itemKey
                                                    downloadedKeys = downloadedKeys + itemKey
                                                    addedCount += loaded.size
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
                        if (filteredMeasurements.isEmpty() && !loading) {
                            item {
                                Text(
                                    text = "No matches found across your ${activeSources.size} enabled sources.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(AppSpacing.md)
                                )
                            }
                        }
                    }
                    } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        contentPadding = PaddingValues(bottom = AppSpacing.dockClearance + AppSpacing.xl)
                    ) {
                        itemsIndexed(
                            items = filteredTargets,
                            key = { _, it -> "${it.priority}|${it.entry.sourceId}|${it.entry.fileName}" }
                        ) { index, indexed ->
                            val entry = indexed.entry
                            val source = indexed.source
                            val itemKey = "t:${entry.sourceId}:${entry.fileName}"
                            val downloaded = itemKey in downloadedKeys
                            val added = itemKey in addedKeys
                            Surface(
                                shape = groupedItemShape(index, filteredTargets.size, outer = 16.dp, inner = 4.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth().animateItem()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
                                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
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
                                            text = buildString {
                                                append("#${indexed.priority + 1} · ${source.name}")
                                                if (downloaded) append(" · Offline")
                                            },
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
                                            if (search.isNotBlank()) onRecordSearch(search)
                                            importingKey = itemKey
                                            scope.launch {
                                                try {
                                                    val loaded = withContext(Dispatchers.IO) {
                                                        SquigCatalogRepository.loadTarget(context, source, entry)
                                                    }
                                                    onTargetImported(loaded)
                                                    addedKeys = addedKeys + itemKey
                                                    downloadedKeys = downloadedKeys + itemKey
                                                    addedCount += 1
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
                                    text = "No targets discovered yet. Pull to refresh or use Import file in the top bar.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(AppSpacing.md)
                                )
                            }
                        }
                    }
                    }
                    }
                }
            }

            EdgeFeather(top = true, modifier = Modifier.align(Alignment.TopCenter))

            // 2.6 Feathered floating bottom bar (no sharp cutout, never covers last item)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                0.30f to bgColor.copy(alpha = 0.45f),
                                0.65f to bgColor.copy(alpha = 0.88f),
                                1.00f to bgColor
                            )
                        )
                    )
            ) {
                Spacer(Modifier.height(20.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = CircleShape,
                    tonalElevation = 3.dp,
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = AppSpacing.lg, vertical = 10.dp)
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
        }
    }
}

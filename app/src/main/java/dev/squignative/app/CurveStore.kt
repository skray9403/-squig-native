package dev.squignative.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val smoothing: Float = 0.094f,
    val normalized: Boolean = true,
    val enabledSourceIds: List<String> = SquigCatalogSources.defaultBrowsableIds,
    val recentSearches: List<String> = emptyList()
)

object CurveStore {
    private const val PREFS = "squig_native_prefs"
    private const val LEGACY_PREFS = "squig_native_local"
    private const val KEY_CURVES = "curves_v1"
    private const val CURVES_FILE = "curves_v2.json"

    fun loadSettings(context: Context): AppSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val themeMode = runCatching {
            ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
        val validIds = SquigCatalogSources.defaultBrowsableIds.toSet()
        val rawSources = prefs.getString("enabled_sources", null)
        val knownRaw = prefs.getString("known_sources_v2", null)
        val knownSet = knownRaw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()
        val enabledSourceIds = if (rawSources == null) {
            SquigCatalogSources.defaultBrowsableIds
        } else {
            val saved = rawSources.split(",")
                .map { it.trim() }
                .filter { it in validIds }
                .distinct()
            val newlyAdded = SquigCatalogSources.defaultBrowsableIds.filter { it !in knownSet && it !in saved }
            if (newlyAdded.isNotEmpty()) {
                val merged = saved + newlyAdded
                prefs.edit()
                    .putString("enabled_sources", merged.joinToString(","))
                    .putString("known_sources_v2", SquigCatalogSources.defaultBrowsableIds.joinToString(","))
                    .apply()
                merged
            } else {
                if (knownRaw == null) {
                    prefs.edit().putString("known_sources_v2", SquigCatalogSources.defaultBrowsableIds.joinToString(",")).apply()
                }
                saved
            }
        }
        val rawRecent = prefs.getString("recent_searches", "") ?: ""
        val recentSearches = rawRecent.split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(6)

        return AppSettings(
            themeMode = themeMode,
            smoothing = prefs.getFloat("smoothing", 0.094f).coerceIn(0f, 1f),
            normalized = prefs.getBoolean("normalized", true),
            enabledSourceIds = enabledSourceIds,
            recentSearches = recentSearches
        )
    }

    fun saveSettings(context: Context, settings: AppSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("theme_mode", settings.themeMode.name)
            .putFloat("smoothing", settings.smoothing)
            .putBoolean("normalized", settings.normalized)
            .putString("enabled_sources", settings.enabledSourceIds.joinToString(","))
            .putString("recent_searches", settings.recentSearches.take(6).joinToString("\n"))
            .apply()
    }

    suspend fun loadCurves(context: Context): List<ResponseCurve> = withContext(Dispatchers.IO) {
        val file = File(context.filesDir, CURVES_FILE)
        val raw = if (file.exists()) {
            runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
        } else {
            val legacy = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_CURVES, null)
            if (!legacy.isNullOrBlank()) {
                runCatching { file.writeText(legacy, Charsets.UTF_8) }
                context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
                    .edit().remove(KEY_CURVES).apply()
            }
            legacy
        } ?: return@withContext emptyList()

        parseCurvesJson(raw)
    }

    suspend fun saveCurves(context: Context, curves: List<ResponseCurve>) = withContext(Dispatchers.IO) {
        val array = JSONArray()
        curves.forEach { curve ->
            val points = JSONArray()
            curve.points.forEach { point ->
                points.put(JSONArray().put(point.frequencyHz).put(point.db))
            }
            val obj = JSONObject()
                .put("id", curve.id)
                .put("name", curve.name)
                .put("kind", curve.kind.name)
                .put("visible", curve.visible)
                .put("source", curve.source)
                .put("synthetic", curve.synthetic)
                .put("channelMode", curve.channelMode.name)
                .put("rigFamily", curve.rigFamily.name)
                .put("rigLabel", curve.rigLabel)
                .put("points", points)
            curve.leftPoints?.let { lp ->
                val arr = JSONArray()
                lp.forEach { arr.put(JSONArray().put(it.frequencyHz).put(it.db)) }
                obj.put("leftPoints", arr)
            }
            curve.rightPoints?.let { rp ->
                val arr = JSONArray()
                rp.forEach { arr.put(JSONArray().put(it.frequencyHz).put(it.db)) }
                obj.put("rightPoints", arr)
            }
            array.put(obj)
        }
        val file = File(context.filesDir, CURVES_FILE)
        val temp = File(context.filesDir, "$CURVES_FILE.tmp")
        temp.writeText(array.toString(), Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            file.writeText(array.toString(), Charsets.UTF_8)
            temp.delete()
        }
    }

    private fun parseCurvesJson(raw: String): List<ResponseCurve> = try {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val pointArray = item.optJSONArray("points") ?: continue
                val points = buildList {
                    for (j in 0 until pointArray.length()) {
                        val pair = pointArray.optJSONArray(j) ?: continue
                        if (pair.length() >= 2) {
                            val f = pair.optDouble(0)
                            val db = pair.optDouble(1)
                            if (f.isFinite() && db.isFinite()) add(ResponsePoint(f, db))
                        }
                    }
                }
                if (points.size >= 2) {
                    val kind = runCatching {
                        CurveKind.valueOf(item.optString("kind", "MEASUREMENT"))
                    }.getOrDefault(CurveKind.MEASUREMENT)
                    fun parseOptPoints(key: String): List<ResponsePoint>? {
                        val arr = item.optJSONArray(key) ?: return null
                        val out = buildList {
                            for (k in 0 until arr.length()) {
                                val pair = arr.optJSONArray(k) ?: continue
                                if (pair.length() >= 2) {
                                    val f = pair.optDouble(0)
                                    val db = pair.optDouble(1)
                                    if (f.isFinite() && db.isFinite()) add(ResponsePoint(f, db))
                                }
                            }
                        }
                        return out.takeIf { it.size >= 2 }
                    }
                    val chMode = runCatching {
                        ChannelMode.valueOf(item.optString("channelMode", ChannelMode.AVG.name))
                    }.getOrDefault(ChannelMode.AVG)
                    add(
                        ResponseCurve(
                            id = item.optString("id"),
                            name = item.optString("name", "Imported curve"),
                            kind = kind,
                            points = points,
                            visible = item.optBoolean("visible", true),
                            source = item.optString("source", "Local library"),
                            synthetic = item.optBoolean("synthetic", false),
                            leftPoints = parseOptPoints("leftPoints"),
                            rightPoints = parseOptPoints("rightPoints"),
                            channelMode = chMode,
                            rigFamily = runCatching {
                                val rawRig = item.optString("rigFamily", "")
                                if (rawRig.isNotBlank()) RigFamily.valueOf(rawRig)
                                else RigFamily.inferFromSource(item.optString("source", ""))
                            }.getOrDefault(RigFamily.inferFromSource(item.optString("source", ""))),
                            rigLabel = item.optString("rigLabel", "")
                        )
                    )
                }
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

package dev.squignative.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object CurveStore {
    private const val PREFS = "squig_native_local"
    private const val KEY_CURVES = "curves_v1"

    fun load(context: Context): List<ResponseCurve> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CURVES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val pointArray = item.optJSONArray("points") ?: continue
                    val points = buildList {
                        for (j in 0 until pointArray.length()) {
                            val pair = pointArray.optJSONArray(j) ?: continue
                            if (pair.length() >= 2) {
                                add(ResponsePoint(pair.optDouble(0), pair.optDouble(1)))
                            }
                        }
                    }
                    if (points.size >= 2) {
                        val kind = runCatching {
                            CurveKind.valueOf(item.optString("kind", "MEASUREMENT"))
                        }.getOrDefault(CurveKind.MEASUREMENT)
                        add(
                            ResponseCurve(
                                id = item.optString("id"),
                                name = item.optString("name", "Imported curve"),
                                kind = kind,
                                points = points,
                                visible = item.optBoolean("visible", true),
                                source = item.optString("source", "Local library"),
                                synthetic = item.optBoolean("synthetic", false)
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, curves: List<ResponseCurve>) {
        val array = JSONArray()
        curves.forEach { curve ->
            val points = JSONArray()
            curve.points.forEach { point ->
                points.put(JSONArray().put(point.frequencyHz).put(point.db))
            }
            array.put(
                JSONObject()
                    .put("id", curve.id)
                    .put("name", curve.name)
                    .put("kind", curve.kind.name)
                    .put("visible", curve.visible)
                    .put("source", curve.source)
                    .put("synthetic", curve.synthetic)
                    .put("points", points)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CURVES, array.toString())
            .apply()
    }
}

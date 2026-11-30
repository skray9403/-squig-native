package dev.squignative.app

import android.content.Context
import android.media.audiofx.PresetReverb
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.exp
import kotlin.math.ln

enum class BassTunerMode(val label: String) {
    NATURAL("Natural"),
    TRANSIENT("Transient"),
    SUSTAIN("Sustain")
}

enum class ReverbPresetOption(val label: String, val presetId: Short) {
    NONE("Off", PresetReverb.PRESET_NONE),
    SMALL_ROOM("Small Room", PresetReverb.PRESET_SMALLROOM),
    MEDIUM_ROOM("Medium Room", PresetReverb.PRESET_MEDIUMROOM),
    LARGE_ROOM("Large Room", PresetReverb.PRESET_LARGEROOM),
    MEDIUM_HALL("Medium Hall", PresetReverb.PRESET_MEDIUMHALL),
    LARGE_HALL("Large Hall", PresetReverb.PRESET_LARGEHALL),
    PLATE("Plate", PresetReverb.PRESET_PLATE)
}

data class DspRackConfig(
    // Manual 9-band Graphic EQ (63, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz)
    val graphicEqEnabled: Boolean = false,
    val graphicBandsDb: List<Float> = List(9) { 0f },
    // Bass & Treble tone shelves
    val bassToneDb: Float = 0f,
    val trebleToneDb: Float = 0f,
    // Automatic Preamp Attenuator + manual offset (-12..+12 dB)
    val autoPreampEnabled: Boolean = true,
    val manualPreampDb: Float = 0f,
    // Continuous ISO 226 Equal Loudness
    val equalLoudnessEnabled: Boolean = false,
    val equalLoudnessThreshold: Int = 65,
    val equalLoudnessStrength: Float = 0.7f,
    // L/R Channel Balance (-1f = Left, 0f = Center, +1f = Right)
    val channelBalance: Float = 0f,
    // Full Configurable Limiter
    val limiterEnabled: Boolean = true,
    val limiterThresholdDb: Float = -0.5f,
    val limiterAttackMs: Float = 1f,
    val limiterReleaseMs: Float = 40f,
    val limiterRatio: Float = 10f,
    val limiterPostGainDb: Float = 0f,
    // Bass Tuner (MBC / Shelf)
    val bassTunerEnabled: Boolean = false,
    val bassTunerMode: BassTunerMode = BassTunerMode.NATURAL,
    val bassTunerCutoffHz: Float = 100f,
    val bassTunerPostGainDb: Float = 0f,
    // Reverberation & Virtualizer
    val reverbPreset: ReverbPresetOption = ReverbPresetOption.NONE,
    val virtualizerEnabled: Boolean = false,
    val virtualizerStrength: Float = 0.35f
)

object DspRackMath {
    val GRAPHIC_BAND_FREQS = doubleArrayOf(63.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
    val GRAPHIC_BAND_LABELS = listOf("63", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    private val LOG_GRAPHIC_FREQS = DoubleArray(GRAPHIC_BAND_FREQS.size) { ln(GRAPHIC_BAND_FREQS[it]) }

    fun graphicEqDbAt(freqHz: Double, bandsDb: List<Float>): Double {
        if (bandsDb.size < GRAPHIC_BAND_FREQS.size) return 0.0
        val logF = ln(freqHz.coerceIn(20.0, 20000.0))
        if (logF <= LOG_GRAPHIC_FREQS.first()) return bandsDb.first().toDouble()
        if (logF >= LOG_GRAPHIC_FREQS.last()) return bandsDb.last().toDouble()
        for (i in 0 until LOG_GRAPHIC_FREQS.lastIndex) {
            val x0 = LOG_GRAPHIC_FREQS[i]
            val x1 = LOG_GRAPHIC_FREQS[i + 1]
            if (logF in x0..x1) {
                val t = (logF - x0) / (x1 - x0)
                return bandsDb[i] + (bandsDb[i + 1] - bandsDb[i]) * t
            }
        }
        return 0.0
    }

    fun equalLoudnessDbAt(freqHz: Double, config: DspRackConfig, volumePercent: Int): Double {
        if (!config.equalLoudnessEnabled) return 0.0
        val threshold = config.equalLoudnessThreshold.coerceIn(15, 100)
        if (volumePercent >= threshold) return 0.0
        val deficit = ((threshold - volumePercent).toDouble() / threshold.toDouble()).coerceIn(0.0, 1.0)
        val scale = deficit * config.equalLoudnessStrength.toDouble().coerceIn(0.0, 1.0)
        if (scale <= 1e-4) return 0.0

        val lowBoost = EqGenerator.lowShelfMagnitudeDb(freqHz, 130.0, 8.5 * scale, 0.65)
        val highBoost = EqGenerator.highShelfMagnitudeDb(freqHz, 6500.0, 3.2 * scale, 0.70)
        return lowBoost + highBoost
    }

    fun extraGainDbAt(freqHz: Double, config: DspRackConfig, volumePercent: Int): Double {
        var total = 0.0
        if (config.graphicEqEnabled) {
            total += graphicEqDbAt(freqHz, config.graphicBandsDb)
        }
        if (kotlin.math.abs(config.bassToneDb) > 0.05f) {
            total += EqGenerator.lowShelfMagnitudeDb(freqHz, 110.0, config.bassToneDb.toDouble(), 0.71)
        }
        if (kotlin.math.abs(config.trebleToneDb) > 0.05f) {
            total += EqGenerator.highShelfMagnitudeDb(freqHz, 6500.0, config.trebleToneDb.toDouble(), 0.71)
        }
        if (config.equalLoudnessEnabled) {
            total += equalLoudnessDbAt(freqHz, config, volumePercent)
        }
        if (config.bassTunerEnabled && config.bassTunerMode == BassTunerMode.NATURAL &&
            kotlin.math.abs(config.bassTunerPostGainDb) > 0.05f
        ) {
            total += EqGenerator.lowShelfMagnitudeDb(
                freqHz,
                config.bassTunerCutoffHz.toDouble().coerceIn(60.0, 200.0),
                config.bassTunerPostGainDb.toDouble(),
                0.71
            )
        }
        return total
    }

    fun combinedBandGainDb(
        freqHz: Double,
        profile: SavedEqProfile?,
        config: DspRackConfig,
        volumePercent: Int
    ): Double {
        val autoEq = if (profile != null) EqGenerator.combinedResponseDb(freqHz, profile.filters) else 0.0
        return autoEq + extraGainDbAt(freqHz, config, volumePercent)
    }

    /**
     * Calculates smart input gain:
     * - When Limiter is ON, caps automatic attenuation at -6 dB so earphones stay loud & punchy
     *   while the limiter catches rare transient peaks at -0.5 dB.
     * - Manual preamp offset supports -12 dB .. +12 dB for full volume matching.
     */
    fun computeInputGainDb(
        profile: SavedEqProfile?,
        config: DspRackConfig,
        volumePercent: Int
    ): Float {
        var maxPositive = 0.0
        for (i in 0 until 31) {
            val f = 20.0 * exp(i.toDouble() / 30.0 * ln(18000.0 / 20.0))
            val g = combinedBandGainDb(f, profile, config, volumePercent)
            if (g > maxPositive) maxPositive = g
        }
        val maxAutoCut = if (config.limiterEnabled) 6.0 else 12.0
        val autoAtten = if (config.autoPreampEnabled && maxPositive > 0.0) {
            -maxPositive.coerceAtMost(maxAutoCut).toFloat()
        } else 0f
        return (autoAtten + config.manualPreampDb).coerceIn(-18f, 12f)
    }

    fun hasAnyActiveEffect(profile: SavedEqProfile?, config: DspRackConfig): Boolean {
        if (profile != null) return true
        if (config.graphicEqEnabled && config.graphicBandsDb.any { kotlin.math.abs(it) > 0.05f }) return true
        if (kotlin.math.abs(config.bassToneDb) > 0.05f || kotlin.math.abs(config.trebleToneDb) > 0.05f) return true
        if (config.equalLoudnessEnabled) return true
        if (kotlin.math.abs(config.channelBalance) > 0.02f) return true
        if (config.bassTunerEnabled) return true
        if (config.reverbPreset != ReverbPresetOption.NONE) return true
        if (config.virtualizerEnabled) return true
        if (kotlin.math.abs(config.manualPreampDb) > 0.05f) return true
        return false
    }
}

object DspRackStore {
    private const val FILE_NAME = "dsp_rack_v1.json"

    fun load(context: Context): DspRackConfig {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) {
            return DspRackConfig(limiterEnabled = DeviceProfileStore.loadLimiterEnabled(context))
        }
        return runCatching {
            val o = JSONObject(file.readText(Charsets.UTF_8))
            val arr = o.optJSONArray("graphicBandsDb")
            val bands = List(9) { idx ->
                arr?.optDouble(idx, 0.0)?.toFloat()?.coerceIn(-12f, 12f) ?: 0f
            }
            DspRackConfig(
                graphicEqEnabled = o.optBoolean("graphicEqEnabled", false),
                graphicBandsDb = bands,
                bassToneDb = o.optDouble("bassToneDb", 0.0).toFloat().coerceIn(-12f, 12f),
                trebleToneDb = o.optDouble("trebleToneDb", 0.0).toFloat().coerceIn(-12f, 12f),
                autoPreampEnabled = o.optBoolean("autoPreampEnabled", true),
                manualPreampDb = o.optDouble("manualPreampDb", 0.0).toFloat().coerceIn(-12f, 12f),
                equalLoudnessEnabled = o.optBoolean("equalLoudnessEnabled", false),
                equalLoudnessThreshold = o.optInt("equalLoudnessThreshold", 65).coerceIn(15, 100),
                equalLoudnessStrength = o.optDouble("equalLoudnessStrength", 0.7).toFloat().coerceIn(0f, 1f),
                channelBalance = o.optDouble("channelBalance", 0.0).toFloat().coerceIn(-1f, 1f),
                limiterEnabled = o.optBoolean("limiterEnabled", true),
                limiterThresholdDb = o.optDouble("limiterThresholdDb", -0.5).toFloat().coerceIn(-20f, 0f),
                limiterAttackMs = o.optDouble("limiterAttackMs", 1.0).toFloat().coerceIn(1f, 50f),
                limiterReleaseMs = o.optDouble("limiterReleaseMs", 40.0).toFloat().coerceIn(10f, 300f),
                limiterRatio = o.optDouble("limiterRatio", 10.0).toFloat().coerceIn(1f, 10f),
                limiterPostGainDb = o.optDouble("limiterPostGainDb", 0.0).toFloat().coerceIn(-6f, 6f),
                bassTunerEnabled = o.optBoolean("bassTunerEnabled", false),
                bassTunerMode = runCatching {
                    BassTunerMode.valueOf(o.optString("bassTunerMode", BassTunerMode.NATURAL.name))
                }.getOrDefault(BassTunerMode.NATURAL),
                bassTunerCutoffHz = o.optDouble("bassTunerCutoffHz", 100.0).toFloat().coerceIn(60f, 200f),
                bassTunerPostGainDb = o.optDouble("bassTunerPostGainDb", 0.0).toFloat().coerceIn(-9f, 9f),
                reverbPreset = runCatching {
                    ReverbPresetOption.valueOf(o.optString("reverbPreset", ReverbPresetOption.NONE.name))
                }.getOrDefault(ReverbPresetOption.NONE),
                virtualizerEnabled = o.optBoolean("virtualizerEnabled", false),
                virtualizerStrength = o.optDouble("virtualizerStrength", 0.35).toFloat().coerceIn(0f, 1f)
            )
        }.getOrDefault(DspRackConfig())
    }

    fun save(context: Context, config: DspRackConfig) {
        val bandsArr = JSONArray()
        config.graphicBandsDb.forEach { bandsArr.put(it.toDouble()) }
        val o = JSONObject()
            .put("graphicEqEnabled", config.graphicEqEnabled)
            .put("graphicBandsDb", bandsArr)
            .put("bassToneDb", config.bassToneDb.toDouble())
            .put("trebleToneDb", config.trebleToneDb.toDouble())
            .put("autoPreampEnabled", config.autoPreampEnabled)
            .put("manualPreampDb", config.manualPreampDb.toDouble())
            .put("equalLoudnessEnabled", config.equalLoudnessEnabled)
            .put("equalLoudnessThreshold", config.equalLoudnessThreshold)
            .put("equalLoudnessStrength", config.equalLoudnessStrength.toDouble())
            .put("channelBalance", config.channelBalance.toDouble())
            .put("limiterEnabled", config.limiterEnabled)
            .put("limiterThresholdDb", config.limiterThresholdDb.toDouble())
            .put("limiterAttackMs", config.limiterAttackMs.toDouble())
            .put("limiterReleaseMs", config.limiterReleaseMs.toDouble())
            .put("limiterRatio", config.limiterRatio.toDouble())
            .put("limiterPostGainDb", config.limiterPostGainDb.toDouble())
            .put("bassTunerEnabled", config.bassTunerEnabled)
            .put("bassTunerMode", config.bassTunerMode.name)
            .put("bassTunerCutoffHz", config.bassTunerCutoffHz.toDouble())
            .put("bassTunerPostGainDb", config.bassTunerPostGainDb.toDouble())
            .put("reverbPreset", config.reverbPreset.name)
            .put("virtualizerEnabled", config.virtualizerEnabled)
            .put("virtualizerStrength", config.virtualizerStrength.toDouble())

        val file = File(context.filesDir, FILE_NAME)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(o.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(o.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }
}

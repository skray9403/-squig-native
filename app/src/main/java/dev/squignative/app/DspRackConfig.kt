package dev.squignative.app

import android.content.Context
import android.media.audiofx.PresetReverb
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.log10
import kotlin.math.pow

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
    val graphicEqEnabled: Boolean = false,
    val graphicBandsDb: List<Float> = List(9) { 0f },
    val bassToneDb: Float = 0f,
    val trebleToneDb: Float = 0f,
    val autoPreampEnabled: Boolean = true,
    val manualPreampDb: Float = 0f,
    val equalLoudnessEnabled: Boolean = false,
    val equalLoudnessThreshold: Int = 65,
    val equalLoudnessStrength: Float = 0.7f,
    val channelBalance: Float = 0f,
    val limiterEnabled: Boolean = true,
    val limiterThresholdDb: Float = -0.5f,
    val limiterAttackMs: Float = 1f,
    val limiterReleaseMs: Float = 40f,
    val limiterRatio: Float = 10f,
    val limiterPostGainDb: Float = 0f,
    val bassTunerEnabled: Boolean = false,
    val bassTunerMode: BassTunerMode = BassTunerMode.NATURAL,
    val bassTunerCutoffHz: Float = 100f,
    val bassTunerPostGainDb: Float = 0f,
    val reverbPreset: ReverbPresetOption = ReverbPresetOption.NONE,
    val virtualizerEnabled: Boolean = false,
    val virtualizerStrength: Float = 0.35f
)

/**
 * Genuine ISO 226:2003 Equal-Loudness Contour table (29 third-octave frequencies, 20 Hz - 12.5 kHz)
 * with exact standard parameters (alpha_f, L_U, T_f) and phon-dependent SPL calculation.
 */
object Iso226 {
    private val FREQS = doubleArrayOf(
        20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0,
        200.0, 250.0, 315.0, 400.0, 500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0,
        2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0, 10000.0, 12500.0
    )
    private val ALPHA_F = doubleArrayOf(
        0.532, 0.506, 0.480, 0.455, 0.432, 0.409, 0.387, 0.367, 0.349, 0.330,
        0.315, 0.301, 0.288, 0.276, 0.267, 0.259, 0.253, 0.250, 0.246, 0.244,
        0.243, 0.243, 0.243, 0.242, 0.242, 0.245, 0.254, 0.271, 0.301
    )
    private val L_U = doubleArrayOf(
        -31.6, -27.2, -23.0, -19.1, -15.9, -13.0, -10.3, -8.1, -6.2, -4.5,
        -3.1, -2.0, -1.1, -0.4, 0.0, 0.3, 0.5, 0.0, -2.7, -4.1,
        -1.0, 1.7, 2.5, 1.2, -2.1, -7.1, -11.2, -10.7, -3.1
    )
    private val T_F = doubleArrayOf(
        78.5, 68.7, 59.5, 51.1, 44.0, 37.5, 31.5, 26.5, 22.1, 17.9,
        14.4, 11.4, 8.6, 6.2, 4.4, 3.0, 2.2, 2.4, 3.5, 1.7,
        -1.3, -4.2, -6.0, -5.4, -1.5, 6.0, 12.6, 13.9, 12.3
    )
    private val LOG_FREQS = DoubleArray(FREQS.size) { ln(FREQS[it]) }

    /**
     * Exact ISO 226:2003 sound pressure level L_p (dB SPL) at frequency index i for loudness level phon.
     */
    private fun splAtIndex(idx: Int, phon: Double): Double {
        val af = ALPHA_F[idx]
        val lu = L_U[idx]
        val tf = T_F[idx]
        val bf = 0.4 * 10.0.pow(((tf + lu) / 10.0) - 9.0)
        val afTerm = 4.47e-3 * (10.0.pow(0.025 * phon) - 1.15) + bf.pow(af)
        return (10.0 / af) * log10(afTerm.coerceAtLeast(1e-24)) - lu + 94.0
    }

    /**
     * Computes exact ISO 226:2003 relative loudness compensation (dB) normalized to 0 dB at 1 kHz
     * when listening at [currentPhon] compared to [referencePhon].
     */
    fun compensationDb(freqHz: Double, referencePhon: Double, currentPhon: Double): Double {
        if (currentPhon >= referencePhon - 0.1) return 0.0
        val f = freqHz.coerceIn(FREQS.first(), FREQS.last())
        val logF = ln(f)
        val idx1k = 17 // 1000 Hz
        val ref1k = splAtIndex(idx1k, referencePhon)
        val cur1k = splAtIndex(idx1k, currentPhon)

        fun deltaAt(idx: Int): Double {
            val dRef = splAtIndex(idx, referencePhon) - ref1k
            val dCur = splAtIndex(idx, currentPhon) - cur1k
            return dCur - dRef
        }

        if (logF <= LOG_FREQS.first()) return deltaAt(0)
        if (logF >= LOG_FREQS.last()) return deltaAt(FREQS.lastIndex)
        for (i in 0 until LOG_FREQS.lastIndex) {
            if (logF in LOG_FREQS[i]..LOG_FREQS[i + 1]) {
                val t = (logF - LOG_FREQS[i]) / (LOG_FREQS[i + 1] - LOG_FREQS[i])
                return deltaAt(i) + (deltaAt(i + 1) - deltaAt(i)) * t
            }
        }
        return 0.0
    }
}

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

    /**
     * Genuine ISO 226:2003 Equal-Loudness contour compensation:
     * Maps volume below [equalLoudnessThreshold] from 80 phon reference down to 40 phon,
     * scaled by [equalLoudnessStrength].
     */
    fun equalLoudnessDbAt(freqHz: Double, config: DspRackConfig, volumePercent: Int): Double {
        if (!config.equalLoudnessEnabled) return 0.0
        val threshold = config.equalLoudnessThreshold.coerceIn(15, 100)
        if (volumePercent >= threshold) return 0.0
        val deficit = ((threshold - volumePercent).toDouble() / threshold.toDouble()).coerceIn(0.0, 1.0)
        val referencePhon = 80.0
        val currentPhon = (referencePhon - 40.0 * deficit).coerceIn(35.0, referencePhon)
        val rawIsoDb = Iso226.compensationDb(freqHz, referencePhon, currentPhon)
        return (rawIsoDb * config.equalLoudnessStrength.toDouble().coerceIn(0.0, 1.0)).coerceIn(-6.0, 12.0)
    }

    fun extraGainDbAt(freqHz: Double, config: DspRackConfig, volumePercent: Int): Double {
        var total = 0.0
        if (config.graphicEqEnabled) {
            total += graphicEqDbAt(freqHz, config.graphicBandsDb)
        }
        if (abs(config.bassToneDb) > 0.05f) {
            total += EqGenerator.lowShelfMagnitudeDb(freqHz, 110.0, config.bassToneDb.toDouble(), 0.71)
        }
        if (abs(config.trebleToneDb) > 0.05f) {
            total += EqGenerator.highShelfMagnitudeDb(freqHz, 6500.0, config.trebleToneDb.toDouble(), 0.71)
        }
        if (config.equalLoudnessEnabled) {
            total += equalLoudnessDbAt(freqHz, config, volumePercent)
        }
        if (config.bassTunerEnabled && config.bassTunerMode == BassTunerMode.NATURAL &&
            abs(config.bassTunerPostGainDb) > 0.05f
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
     * Computes exact digital headroom attenuation using a 1200-point log sweep + golden-section
     * local maximum refinement around every filter center and coarse peak, PLUS the actual
     * 31-band DynamicsProcessing band gains so high-Q peaks (e.g. Q6 at 365.2 Hz) are never missed.
     */
    fun computeInputGainDb(
        profile: SavedEqProfile?,
        config: DspRackConfig,
        volumePercent: Int
    ): Float {
        if (!config.autoPreampEnabled) {
            return config.manualPreampDb.coerceIn(-24f, 12f)
        }
        val n = 1200
        var maxPositive = 0.0
        val peaksToRefine = mutableListOf<Double>()

        // Check actual 31-band DynamicsProcessing band frequencies
        for (i in 0 until 31) {
            val bf = 20.0 * exp(i.toDouble() / 30.0 * ln(18000.0 / 20.0))
            val bg = combinedBandGainDb(bf, profile, config, volumePercent).coerceIn(-15.0, 15.0)
            if (bg > maxPositive) maxPositive = bg
        }

        // Dense 1200-point log sweep across 20 Hz - 20 kHz
        var prev = Double.NEGATIVE_INFINITY
        var curr = combinedBandGainDb(20.0, profile, config, volumePercent)
        if (curr > maxPositive) maxPositive = curr
        for (i in 1 until n) {
            val f = 20.0 * exp(i.toDouble() / (n - 1) * ln(20000.0 / 20.0))
            val next = combinedBandGainDb(f, profile, config, volumePercent)
            if (next > maxPositive) maxPositive = next
            if (curr > prev && curr > next && curr > 0.0) {
                peaksToRefine += 20.0 * exp((i - 1).toDouble() / (n - 1) * ln(20000.0 / 20.0))
            }
            prev = curr
            curr = next
        }
        profile?.filters?.forEach { if (it.gainDb > 0.0) peaksToRefine += it.frequencyHz.coerceIn(20.0, 20000.0) }

        // Golden-section local peak refinement in log-frequency space
        val invPhi = (sqrt(5.0) - 1.0) / 2.0
        for (center in peaksToRefine) {
            var lo = ln((center * 0.92).coerceAtLeast(20.0))
            var hi = ln((center * 1.08).coerceAtMost(20000.0))
            var x1 = hi - invPhi * (hi - lo)
            var x2 = lo + invPhi * (hi - lo)
            var f1 = combinedBandGainDb(exp(x1), profile, config, volumePercent)
            var f2 = combinedBandGainDb(exp(x2), profile, config, volumePercent)
            repeat(14) {
                if (f1 < f2) {
                    lo = x1; x1 = x2; f1 = f2
                    x2 = lo + invPhi * (hi - lo)
                    f2 = combinedBandGainDb(exp(x2), profile, config, volumePercent)
                } else {
                    hi = x2; x2 = x1; f2 = f1
                    x1 = hi - invPhi * (hi - lo)
                    f1 = combinedBandGainDb(exp(x1), profile, config, volumePercent)
                }
            }
            val refined = max(f1, f2)
            if (refined > maxPositive) maxPositive = refined
        }

        // Include downstream positive gain stages so MBC Bass Tuner and post-limiter gain cannot clip
        val mbcPostBoost = if (config.bassTunerEnabled &&
            config.bassTunerMode != BassTunerMode.NATURAL &&
            config.bassTunerPostGainDb > 0f
        ) {
            config.bassTunerPostGainDb.toDouble()
        } else 0.0
        val limiterPostBoost = if (config.limiterEnabled && config.limiterPostGainDb > 0f) {
            config.limiterPostGainDb.toDouble()
        } else 0.0
        val totalPositivePeak = maxPositive + mbcPostBoost + limiterPostBoost

        val autoAtten = if (totalPositivePeak > 0.0) -(totalPositivePeak + 0.10).toFloat() else 0f
        return (autoAtten + config.manualPreampDb).coerceIn(-24f, 12f)
    }

    fun hasAnyActiveEffect(profile: SavedEqProfile?, config: DspRackConfig): Boolean {
        if (profile != null) return true
        if (config.graphicEqEnabled && config.graphicBandsDb.any { abs(it) > 0.05f }) return true
        if (abs(config.bassToneDb) > 0.05f || abs(config.trebleToneDb) > 0.05f) return true
        if (config.equalLoudnessEnabled) return true
        if (abs(config.channelBalance) > 0.02f) return true
        if (config.bassTunerEnabled) return true
        if (config.reverbPreset != ReverbPresetOption.NONE) return true
        if (config.virtualizerEnabled) return true
        if (abs(config.manualPreampDb) > 0.05f) return true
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

package dev.squignative.app

import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class CurveKind {
    MEASUREMENT,
    TARGET
}

enum class FilterType(val code: String) {
    PK("PK"),
    LSC("LSC"),
    HSC("HSC")
}

data class ResponsePoint(
    val frequencyHz: Double,
    val db: Double
)

enum class RigFamily(val label: String, val shortBadge: String) {
    IEC_711("IEC 60318-4 (711)", "711"),
    GRAS_OE("GRAS Over-Ear (KB5000)", "GRAS"),
    BK_5128("B&K Type 5128", "5128"),
    HMS_II_3("HEAD HMS II.3", "HMS II.3"),
    UNKNOWN("Unspecified rig", "Rig ?");

    companion object {
        fun inferFromSource(source: String): RigFamily {
            val s = source.lowercase()
            return when {
                "5128" in s || "4620" in s -> BK_5128
                "hms" in s || "innerfidelity" in s || ("rtings" in s && "5128" !in s) -> HMS_II_3
                "headphones" in s || "over-ear" in s || "gras" in s || "kuulokenurkka" in s -> GRAS_OE
                "squiglink" in s || "711" in s || "oratory1990 · iem" in s || "target · " in s -> IEC_711
                else -> UNKNOWN
            }
        }
    }
}

enum class ChannelMode(val shortLabel: String) {
    AVG("L+R"),
    LEFT("L"),
    RIGHT("R");

    fun next(): ChannelMode = when (this) {
        AVG -> LEFT
        LEFT -> RIGHT
        RIGHT -> AVG
    }
}

data class ResponseCurve(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: CurveKind,
    val points: List<ResponsePoint>,
    val visible: Boolean = true,
    val source: String = "Imported file",
    val synthetic: Boolean = false,
    val leftPoints: List<ResponsePoint>? = null,
    val rightPoints: List<ResponsePoint>? = null,
    val channelMode: ChannelMode = ChannelMode.AVG,
    val rigFamily: RigFamily = RigFamily.inferFromSource(source),
    val rigLabel: String = ""
) {
    val hasStereoChannels: Boolean
        get() = !leftPoints.isNullOrEmpty() && !rightPoints.isNullOrEmpty()

    val activePoints: List<ResponsePoint>
        get() = when (channelMode) {
            ChannelMode.LEFT -> leftPoints ?: points
            ChannelMode.RIGHT -> rightPoints ?: points
            ChannelMode.AVG -> points
        }
}

data class TargetConfig(
    val bassGainDb: Float = 3.0f,
    val earGainDb: Float = 6.0f,
    val earGainCenterHz: Float = 3000f,
    val trebleTiltDbPerOctave: Float = -0.6f,
    val airShelfDb: Float = 0f
)

data class PeqFilter(
    val index: Int,
    val frequencyHz: Double,
    val gainDb: Double,
    val q: Double = 1.41,
    val type: FilterType = FilterType.PK
)

data class EqConstraints(
    val maxFilters: Int = 10,
    val minFreqHz: Double = 20.0,
    val maxFreqHz: Double = 20000.0,
    val maxGainDb: Double = 12.0,
    val qScale: Double = 1.0,
    val allowLowShelf: Boolean = true,
    val allowHighShelf: Boolean = true
)

data class PeqResult(
    val preampDb: Double,
    val filters: List<PeqFilter>,
    val rmsErrorBeforeDb: Double,
    val rmsErrorAfterDb: Double
)

object ResponseParser {
    fun parse(text: String): List<ResponsePoint> {
        val parsed = text
            .removePrefix("\uFEFF")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("*") && !it.startsWith("//") }
            .mapNotNull { line ->
                val values = line.split(Regex("[,;\\s]+"))
                    .mapNotNull { token -> token.toDoubleOrNull() }
                if (values.size < 2) null else {
                    val frequency = values[0]
                    val db = values[1]
                    if (frequency in 5.0..50000.0 && db in -100.0..100.0 && frequency.isFinite() && db.isFinite()) {
                        ResponsePoint(frequency, db)
                    } else null
                }
            }
            .toList()

        return parsed
            .groupBy { it.frequencyHz }
            .map { (frequency, samples) ->
                ResponsePoint(frequency, samples.map { it.db }.average())
            }
            .sortedBy { it.frequencyHz }
    }
}

object CurveMath {
    private val LN2 = ln(2.0)

    fun interpolate(points: List<ResponsePoint>, frequencyHz: Double): Double {
        if (points.isEmpty()) return 0.0
        if (frequencyHz <= points.first().frequencyHz) return points.first().db
        if (frequencyHz >= points.last().frequencyHz) return points.last().db

        val upper = points.binarySearch { it.frequencyHz.compareTo(frequencyHz) }
        if (upper >= 0) return points[upper].db
        val highIndex = (-upper - 1).coerceIn(1, points.lastIndex)
        val low = points[highIndex - 1]
        val high = points[highIndex]
        val denominator = ln(high.frequencyHz / low.frequencyHz)
        if (denominator == 0.0) return low.db
        val fraction = ln(frequencyHz / low.frequencyHz) / denominator
        return low.db + (high.db - low.db) * fraction
    }

    fun normalizeAt(points: List<ResponsePoint>, frequencyHz: Double = 500.0): List<ResponsePoint> {
        if (points.isEmpty()) return points
        val offset = interpolate(points, frequencyHz)
        return points.map { it.copy(db = it.db - offset) }
    }

    fun sigmaOctaves(amount: Float): Double = 0.04 + amount.coerceIn(0f, 1f) * 0.46

    fun smooth(points: List<ResponsePoint>, amount: Float): List<ResponsePoint> {
        if (amount <= 0.001f || points.size < 3) return points
        val sigma = sigmaOctaves(amount) * LN2
        val maxLogDist = 3.0 * sigma
        val logFreqs = DoubleArray(points.size) { ln(points[it].frequencyHz) }

        return List(points.size) { i ->
            val centerLog = logFreqs[i]
            var weighted = 0.0
            var weightSum = 0.0

            var j = i
            while (j >= 0 && (centerLog - logFreqs[j]) <= maxLogDist) {
                val z = (logFreqs[j] - centerLog) / sigma
                val w = exp(-0.5 * z * z)
                weighted += points[j].db * w
                weightSum += w
                j--
            }
            j = i + 1
            while (j < points.size && (logFreqs[j] - centerLog) <= maxLogDist) {
                val z = (logFreqs[j] - centerLog) / sigma
                val w = exp(-0.5 * z * z)
                weighted += points[j].db * w
                weightSum += w
                j++
            }
            points[i].copy(db = if (weightSum > 0.0) weighted / weightSum else points[i].db)
        }
    }

    fun average(curves: List<List<ResponsePoint>>): List<ResponsePoint> {
        val usable = curves.filter { it.size >= 2 }
        if (usable.isEmpty()) return emptyList()
        val frequencies = usable.first().map { it.frequencyHz }
        return frequencies.map { frequency ->
            val meanPressure = usable.map { curve ->
                10.0.pow(interpolate(curve, frequency) / 20.0)
            }.average()
            ResponsePoint(frequency, 20.0 * log10(meanPressure))
        }
    }
}

object TargetDesigner {
    fun generate(config: TargetConfig, name: String = "Custom target"): ResponseCurve {
        val count = 240
        val points = (0 until count).map { index ->
            val fraction = index.toDouble() / (count - 1)
            val frequency = 20.0 * exp(fraction * ln(20000.0 / 20.0))
            val bass = config.bassGainDb / (1.0 + (frequency / 180.0).pow(4))
            val earDistance = ln(frequency / config.earGainCenterHz.toDouble()) / 0.39
            val earGain = config.earGainDb * exp(-0.5 * earDistance.pow(2))
            val tilt = config.trebleTiltDbPerOctave * (ln(frequency / 1000.0) / ln(2.0))
            val air = config.airShelfDb / (1.0 + (5000.0 / frequency).pow(6))
            ResponsePoint(frequency, bass + earGain + tilt + air)
        }
        return ResponseCurve(
            name = name,
            kind = CurveKind.TARGET,
            points = points,
            source = "Generated locally from editable parameters"
        )
    }
}

object EqGenerator {
    private const val SAMPLE_RATE = 48000.0
    private val LN2 = ln(2.0)

    private fun evalBiquadDb(
        freqHz: Double,
        b0: Double, b1: Double, b2: Double,
        a0: Double, a1: Double, a2: Double,
        sampleRate: Double = SAMPLE_RATE
    ): Double {
        val w = 2.0 * PI * freqHz / sampleRate
        val cosW = cos(w)
        val cos2W = cos(2.0 * w)
        val sinW = sin(w)
        val sin2W = sin(2.0 * w)
        val numRe = b0 + b1 * cosW + b2 * cos2W
        val numIm = -(b1 * sinW + b2 * sin2W)
        val denRe = a0 + a1 * cosW + a2 * cos2W
        val denIm = -(a1 * sinW + a2 * sin2W)
        val magSq = (numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm).coerceAtLeast(1e-24)
        return 10.0 * log10(magSq.coerceAtLeast(1e-24))
    }

    fun peakingMagnitudeDb(
        freqHz: Double,
        centerHz: Double,
        gainDb: Double,
        q: Double,
        sampleRate: Double = SAMPLE_RATE
    ): Double {
        if (abs(gainDb) < 1e-6) return 0.0
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * centerHz / sampleRate
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        return evalBiquadDb(
            freqHz,
            1.0 + alpha * a, -2.0 * cosW0, 1.0 - alpha * a,
            1.0 + alpha / a, -2.0 * cosW0, 1.0 - alpha / a,
            sampleRate
        )
    }

    fun lowShelfMagnitudeDb(
        freqHz: Double,
        centerHz: Double,
        gainDb: Double,
        q: Double = 0.71,
        sampleRate: Double = SAMPLE_RATE
    ): Double {
        if (abs(gainDb) < 1e-6) return 0.0
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * centerHz / sampleRate
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
        return evalBiquadDb(
            freqHz,
            a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha),
            2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0),
            a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha),
            (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha,
            -2.0 * ((a - 1.0) + (a + 1.0) * cosW0),
            (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha,
            sampleRate
        )
    }

    fun highShelfMagnitudeDb(
        freqHz: Double,
        centerHz: Double,
        gainDb: Double,
        q: Double = 0.71,
        sampleRate: Double = SAMPLE_RATE
    ): Double {
        if (abs(gainDb) < 1e-6) return 0.0
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * centerHz / sampleRate
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
        return evalBiquadDb(
            freqHz,
            a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha),
            -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0),
            a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha),
            (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha,
            2.0 * ((a - 1.0) - (a + 1.0) * cosW0),
            (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha,
            sampleRate
        )
    }

    fun filterMagnitudeDb(freqHz: Double, filter: PeqFilter, sampleRate: Double = SAMPLE_RATE): Double =
        when (filter.type) {
            FilterType.PK -> peakingMagnitudeDb(freqHz, filter.frequencyHz, filter.gainDb, filter.q, sampleRate)
            FilterType.LSC -> lowShelfMagnitudeDb(freqHz, filter.frequencyHz, filter.gainDb, filter.q, sampleRate)
            FilterType.HSC -> highShelfMagnitudeDb(freqHz, filter.frequencyHz, filter.gainDb, filter.q, sampleRate)
        }

    fun combinedResponseDb(freqHz: Double, filters: List<PeqFilter>): Double {
        var total = 0.0
        for (filter in filters) {
            total += filterMagnitudeDb(freqHz, filter)
        }
        return total
    }

    fun applyFilters(points: List<ResponsePoint>, filters: List<PeqFilter>): List<ResponsePoint> {
        return points.map { pt ->
            pt.copy(db = pt.db + combinedResponseDb(pt.frequencyHz, filters))
        }
    }

    /**
     * Phase 2 Free-Frequency + Variable-Q + Low/High Shelf AutoEQ Optimizer:
     * 1. Fits optional LSC (105 Hz) & HSC (8000 Hz) shelving filters for broad tonal tilt.
     * 2. Greedily places free-frequency PK filters at the largest remaining error lobes,
     *    estimating Q from lobe half-width.
     * 3. Jointly refines (frequency, gain, Q) via coordinate descent to minimize RMS error.
     */
    fun generate(
        measurement: ResponseCurve,
        target: ResponseCurve,
        constraints: EqConstraints = EqConstraints()
    ): PeqResult {
        val measured = CurveMath.normalizeAt(measurement.activePoints)
        val wanted = CurveMath.normalizeAt(target.activePoints)
        val maxF = constraints.maxFilters.coerceIn(1, 10)
        val maxGain = constraints.maxGainDb.coerceIn(1.0, 15.0)
        val minFreq = constraints.minFreqHz.coerceIn(20.0, 10000.0)
        val maxFreq = constraints.maxFreqHz.coerceIn(minFreq + 50.0, 20000.0)

        val gridSize = 180
        val evalGrid = DoubleArray(gridSize) { i ->
            20.0 * exp(i.toDouble() / (gridSize - 1) * ln(20000.0 / 20.0))
        }
        val inBand = BooleanArray(gridSize) { i -> evalGrid[i] in minFreq..maxFreq }
        val targetError = DoubleArray(gridSize) { i ->
            CurveMath.interpolate(wanted, evalGrid[i]) - CurveMath.interpolate(measured, evalGrid[i])
        }

        val placed = mutableListOf<PeqFilter>()

        fun residualAt(index: Int, ignoreIdx: Int = -1): Double {
            var eq = 0.0
            for (k in placed.indices) {
                if (k != ignoreIdx) eq += filterMagnitudeDb(evalGrid[index], placed[k])
            }
            return targetError[index] - eq
        }

        fun bandRms(candidate: PeqFilter? = null, replaceIdx: Int = -1): Double {
            var sumSq = 0.0
            var count = 0
            for (i in 0 until gridSize) {
                if (!inBand[i]) continue
                var eq = 0.0
                for (k in placed.indices) {
                    val f = if (k == replaceIdx && candidate != null) candidate else placed[k]
                    eq += filterMagnitudeDb(evalGrid[i], f)
                }
                if (replaceIdx < 0 && candidate != null) {
                    eq += filterMagnitudeDb(evalGrid[i], candidate)
                }
                val r = targetError[i] - eq
                sumSq += r * r
                count++
            }
            return if (count > 0) sqrt(sumSq / count) else 0.0
        }

        // Step 1: Optional Low Shelf (105 Hz) & High Shelf (8000 Hz)
        if (constraints.allowLowShelf && placed.size < maxF && 105.0 in minFreq..maxFreq) {
            val bassErr = (0 until gridSize)
                .filter { inBand[it] && evalGrid[it] in 25.0..120.0 }
                .map { residualAt(it) }
                .average()
                .takeIf { it.isFinite() } ?: 0.0
            if (abs(bassErr) >= 1.0) {
                val cand = PeqFilter(placed.size + 1, 105.0, bassErr.coerceIn(-maxGain, maxGain), 0.71, FilterType.LSC)
                if (bandRms(cand) < bandRms() - 0.08) placed += cand
            }
        }
        if (constraints.allowHighShelf && placed.size < maxF && 8000.0 in minFreq..maxFreq) {
            val airErr = (0 until gridSize)
                .filter { inBand[it] && evalGrid[it] in 7000.0..16000.0 }
                .map { residualAt(it) }
                .average()
                .takeIf { it.isFinite() } ?: 0.0
            if (abs(airErr) >= 1.2) {
                val cand = PeqFilter(placed.size + 1, 8000.0, airErr.coerceIn(-maxGain, maxGain), 0.71, FilterType.HSC)
                if (bandRms(cand) < bandRms() - 0.08) placed += cand
            }
        }

        // Step 2: Greedy free-frequency Peak placement
        val qCandidates = listOf(0.8, 1.2, 1.8, 2.8, 4.2).map { (it * constraints.qScale).coerceIn(0.45, 7.5) }
        while (placed.size < maxF) {
            var bestIdx = -1
            var bestAbs = 0.0
            for (i in 0 until gridSize) {
                if (!inBand[i]) continue
                val a = abs(residualAt(i))
                if (a > bestAbs) {
                    bestAbs = a
                    bestIdx = i
                }
            }
            if (bestIdx < 0 || bestAbs < 0.55) break

            val fc = evalGrid[bestIdx]
            val rawGain = residualAt(bestIdx).coerceIn(-maxGain, maxGain)
            val baseRms = bandRms()
            var bestFilter: PeqFilter? = null
            var bestRms = baseRms

            for (q in qCandidates) {
                for (gScale in listOf(0.75, 1.0)) {
                    val cand = PeqFilter(placed.size + 1, fc, (rawGain * gScale).coerceIn(-maxGain, maxGain), q, FilterType.PK)
                    val rms = bandRms(cand)
                    if (rms < bestRms) {
                        bestRms = rms
                        bestFilter = cand
                    }
                }
            }
            if (bestFilter != null && bestRms < baseRms - 0.03) {
                placed += bestFilter
            } else {
                break
            }
        }

        // Step 3: Coordinate-descent joint refinement over (fc, gain, Q)
        repeat(2) {
            for (k in placed.indices) {
                var cur = placed[k]
                var curRms = bandRms()
                // Refine gain
                for (dg in listOf(-1.2, -0.5, 0.5, 1.2)) {
                    val cand = cur.copy(gainDb = (cur.gainDb + dg).coerceIn(-maxGain, maxGain))
                    val r = bandRms(cand, replaceIdx = k)
                    if (r < curRms) { cur = cand; curRms = r }
                }
                // Refine frequency for PK filters
                if (cur.type == FilterType.PK) {
                    for (ratio in listOf(0.88, 0.94, 1.06, 1.14)) {
                        val nf = (cur.frequencyHz * ratio).coerceIn(minFreq, maxFreq)
                        val cand = cur.copy(frequencyHz = nf)
                        val r = bandRms(cand, replaceIdx = k)
                        if (r < curRms) { cur = cand; curRms = r }
                    }
                    // Refine Q
                    for (qMul in listOf(0.75, 1.35)) {
                        val nq = (cur.q * qMul).coerceIn(0.45, 7.5)
                        val cand = cur.copy(q = nq)
                        val r = bandRms(cand, replaceIdx = k)
                        if (r < curRms) { cur = cand; curRms = r }
                    }
                }
                placed[k] = cur
            }
        }

        val activeFilters = placed
            .filter { abs(it.gainDb) >= 0.40 }
            .sortedBy { it.frequencyHz }
            .mapIndexed { idx, f -> f.copy(index = idx + 1) }

        var maxPositiveBoost = 0.0
        for (i in 0 until 480) {
            val f = 20.0 * exp(i.toDouble() / 479.0 * ln(20000.0 / 20.0))
            val resp = combinedResponseDb(f, activeFilters)
            if (resp > maxPositiveBoost) maxPositiveBoost = resp
        }

        val rmsBefore = sqrt(targetError.map { it * it }.average())
        val rmsAfter = sqrt((0 until gridSize).map { i ->
            val residual = targetError[i] - combinedResponseDb(evalGrid[i], activeFilters)
            residual * residual
        }.average())

        return PeqResult(
            preampDb = if (maxPositiveBoost > 0.0) -maxPositiveBoost else 0.0,
            filters = activeFilters,
            rmsErrorBeforeDb = rmsBefore,
            rmsErrorAfterDb = rmsAfter
        )
    }

    fun parametricText(result: PeqResult): String = buildString {
        appendLine("# Squig Native - Free-frequency biquad PEQ")
        appendLine("# Preamp calculated from exact combined biquad peak gain (48 kHz)")
        appendLine("Preamp: " + format(result.preampDb) + " dB")
        result.filters.forEach { filter ->
            appendLine(
                "Filter " + filter.index + ": ON " + filter.type.code + " Fc " +
                    format(filter.frequencyHz) + " Hz Gain " +
                    format(filter.gainDb) + " dB Q " + format(filter.q)
            )
        }
    }

    fun graphicEqText(measurement: ResponseCurve, target: ResponseCurve): String {
        val measured = CurveMath.normalizeAt(measurement.activePoints)
        val wanted = CurveMath.normalizeAt(target.activePoints)
        val values = (0 until 127).map { index ->
            val frequency = 20.0 * exp(index.toDouble() / 126.0 * ln(20000.0 / 20.0))
            val gain = (CurveMath.interpolate(wanted, frequency) -
                CurveMath.interpolate(measured, frequency)).coerceIn(-12.0, 12.0)
            format(gain)
        }
        return "# Squig Native - Wavelet / AutoEQ 127-band GraphicEQ\nGraphicEQ: " +
            values.joinToString("; ")
    }

    private fun format(value: Double): String = String.format(Locale.US, "%.2f", value)
}

object DemoData {
    fun samples(): List<ResponseCurve> {
        val target = TargetDesigner.generate(TargetConfig(), "Editable baseline (synthetic)")
        val measurement = ResponseCurve(
            name = "Sample IEM (synthetic)",
            kind = CurveKind.MEASUREMENT,
            points = target.points.map { point ->
                val f = point.frequencyHz
                val bassDip = -2.2 * exp(-0.5 * (ln(f / 110.0) / 0.48).pow(2))
                val presenceDip = -3.0 * exp(-0.5 * (ln(f / 3200.0) / 0.25).pow(2))
                val treblePeak = 2.0 * exp(-0.5 * (ln(f / 8500.0) / 0.20).pow(2))
                point.copy(db = point.db + bassDip + presenceDip + treblePeak)
            },
            source = "Synthetic demonstration only",
            synthetic = true
        )
        return listOf(target, measurement)
    }
}

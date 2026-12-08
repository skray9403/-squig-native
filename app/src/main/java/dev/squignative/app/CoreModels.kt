package dev.squignative.app

import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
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
                "headphones" in s || "over-ear" in s || "gras" in s || "kuulokenurkka" in s || "data_hp" in s -> GRAS_OE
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
    val maxFreqHz: Double = 8000.0,
    val maxGainDb: Double = 12.0,
    val qScale: Double = 1.0,
    val allowLowShelf: Boolean = true,
    val allowHighShelf: Boolean = true,
    val preSmoothing: Float = 0.08f
)

data class FrequencyOverlap(
    val minHz: Double,
    val maxHz: Double,
    val referenceHz: Double
)

data class PeqResult(
    val preampDb: Double,
    val filters: List<PeqFilter>,
    val rmsErrorBeforeDb: Double,
    val rmsErrorAfterDb: Double,
    val overlapMinHz: Double = 20.0,
    val overlapMaxHz: Double = 20000.0,
    val fullBandRmsAfterDb: Double = rmsErrorAfterDb,
    val referenceHz: Double = 500.0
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

    /**
     * Computes the exact common frequency overlap between two curves without silent extrapolation.
     * Validates that the reference normalization frequency (500 Hz preferred) lies inside the overlap.
     */
    fun commonFrequencyRange(
        a: List<ResponsePoint>,
        b: List<ResponsePoint>,
        preferredRefHz: Double = 500.0
    ): FrequencyOverlap {
        require(a.size >= 2 && b.size >= 2) { "Both curves require at least 2 points." }
        val sa = a.sortedBy { it.frequencyHz }
        val sb = b.sortedBy { it.frequencyHz }
        val minHz = max(20.0, max(sa.first().frequencyHz, sb.first().frequencyHz))
        val maxHz = min(20000.0, min(sa.last().frequencyHz, sb.last().frequencyHz))
        require(maxHz > minHz * 1.5) {
            "Insufficient frequency overlap between curves (${minHz.toInt()}–${maxHz.toInt()} Hz)."
        }
        val refHz = if (preferredRefHz in minHz..maxHz) preferredRefHz else sqrt(minHz * maxHz)
        return FrequencyOverlap(minHz, maxHz, refHz)
    }

    /**
     * Strictly returns null if frequencyHz lies outside [points.first(), points.last()].
     */
    fun interpolateStrict(points: List<ResponsePoint>, frequencyHz: Double): Double? {
        if (points.size < 2) return null
        if (frequencyHz < points.first().frequencyHz - 1e-6 || frequencyHz > points.last().frequencyHz + 1e-6) {
            return null
        }
        return interpolate(points, frequencyHz)
    }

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
        val ref = frequencyHz.coerceIn(points.first().frequencyHz, points.last().frequencyHz)
        val offset = interpolate(points, ref)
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
        val usable = curves.filter { it.size >= 2 }.map { it.sortedBy { pt -> pt.frequencyHz } }
        if (usable.isEmpty()) return emptyList()
        // Restrict averaging strictly to the shared frequency interval across all channels
        val sharedMin = usable.maxOf { it.first().frequencyHz }
        val sharedMax = usable.minOf { it.last().frequencyHz }
        if (sharedMax <= sharedMin) return emptyList()
        val unionFreqs = usable.flatten()
            .map { it.frequencyHz }
            .filter { it in sharedMin..sharedMax }
            .distinct()
            .sorted()
        val frequencies = if (unionFreqs.size >= 2) {
            unionFreqs
        } else {
            (0 until 64).map { i -> sharedMin * exp(i.toDouble() / 63.0 * ln(sharedMax / sharedMin)) }
        }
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
     * Dense 1200-point log sweep + golden-section local peak refinement around every filter
     * center and coarse maximum, finding the true peak positive gain across 20 Hz - 20 kHz.
     */
    fun computePeakPositiveBoostDb(filters: List<PeqFilter>): Double {
        if (filters.isEmpty()) return 0.0
        val n = 1200
        var bestFreq = 20.0
        var bestDb = 0.0
        val peaksToRefine = mutableListOf<Double>()

        var prev = Double.NEGATIVE_INFINITY
        var curr = combinedResponseDb(20.0, filters)
        if (curr > bestDb) { bestDb = curr; bestFreq = 20.0 }
        for (i in 1 until n) {
            val f = 20.0 * exp(i.toDouble() / (n - 1) * ln(20000.0 / 20.0))
            val next = combinedResponseDb(f, filters)
            if (next > bestDb) {
                bestDb = next
                bestFreq = f
            }
            if (curr > prev && curr > next && curr > 0.0) {
                val fPrev = 20.0 * exp((i - 1).toDouble() / (n - 1) * ln(20000.0 / 20.0))
                peaksToRefine += fPrev
            }
            prev = curr
            curr = next
        }
        peaksToRefine += bestFreq
        filters.forEach { if (it.gainDb > 0.0) peaksToRefine += it.frequencyHz.coerceIn(20.0, 20000.0) }

        // Golden-section local maximum refinement in log-frequency space
        val invPhi = (sqrt(5.0) - 1.0) / 2.0
        for (center in peaksToRefine) {
            var lo = ln((center * 0.92).coerceAtLeast(20.0))
            var hi = ln((center * 1.08).coerceAtMost(20000.0))
            var x1 = hi - invPhi * (hi - lo)
            var x2 = lo + invPhi * (hi - lo)
            var f1 = combinedResponseDb(exp(x1), filters)
            var f2 = combinedResponseDb(exp(x2), filters)
            repeat(14) {
                if (f1 < f2) {
                    lo = x1; x1 = x2; f1 = f2
                    x2 = lo + invPhi * (hi - lo)
                    f2 = combinedResponseDb(exp(x2), filters)
                } else {
                    hi = x2; x2 = x1; f2 = f1
                    x1 = hi - invPhi * (hi - lo)
                    f1 = combinedResponseDb(exp(x1), filters)
                }
            }
            val refined = max(f1, f2)
            if (refined > bestDb) bestDb = refined
        }
        return bestDb.coerceAtLeast(0.0)
    }

    /**
     * Regularized, smoothed, overlap-validated AutoEQ optimizer:
     * 1. Validates common frequency overlap [max(f_min), min(f_max)] and normalizes at a validated reference.
     * 2. Pre-smooths raw measurements to avoid chasing narrow coupler resonances or treble noise.
     * 3. Fits optional LSC / HSC shelves + greedy PK placement using true lobe half-width Q estimation.
     * 4. Jointly optimizes all (fc, gain, Q) continuously with adaptive step shrinking, convergence
     *    detection, complexity/overlap regularization, and redundant-filter pruning.
     */
    fun generate(
        measurement: ResponseCurve,
        target: ResponseCurve,
        constraints: EqConstraints = EqConstraints()
    ): PeqResult {
        val rawMeas = measurement.activePoints
        val rawTarget = target.activePoints
        val overlap = CurveMath.commonFrequencyRange(rawMeas, rawTarget, preferredRefHz = 500.0)

        // Pre-smooth measurement before optimization so narrow coupler resonances aren't chased
        val smoothedMeas = if (constraints.preSmoothing > 0.001f) {
            CurveMath.smooth(rawMeas, constraints.preSmoothing)
        } else rawMeas

        val measured = CurveMath.normalizeAt(smoothedMeas, overlap.referenceHz)
        val wanted = CurveMath.normalizeAt(rawTarget, overlap.referenceHz)

        val maxF = constraints.maxFilters.coerceIn(1, 10)
        val maxGain = constraints.maxGainDb.coerceIn(1.0, 15.0)
        val minFreq = max(constraints.minFreqHz.coerceIn(20.0, 10000.0), overlap.minHz)
        val maxFreq = min(constraints.maxFreqHz.coerceIn(minFreq + 50.0, 20000.0), overlap.maxHz)
            .coerceAtLeast(minFreq * 1.2)

        val gridSize = 200
        val evalGrid = DoubleArray(gridSize) { i ->
            overlap.minHz * exp(i.toDouble() / (gridSize - 1) * ln(overlap.maxHz / overlap.minHz))
        }
        val inBand = BooleanArray(gridSize) { i -> evalGrid[i] in minFreq..maxFreq }
        // Psychoacoustic confidence weighting: de-weight narrow high-frequency coupler artifacts > 8 kHz
        val weights = DoubleArray(gridSize) { i ->
            val f = evalGrid[i]
            when {
                f > 12000.0 -> 0.25
                f > 8000.0 -> 0.50
                else -> 1.0
            }
        }
        val targetError = DoubleArray(gridSize) { i ->
            val rawErr = CurveMath.interpolate(wanted, evalGrid[i]) - CurveMath.interpolate(measured, evalGrid[i])
            val f = evalGrid[i]
            // Prevent uncorrectable Bluetooth AAC/SBC brick-wall cutoffs (>10 kHz) from hijacking EQ filters
            when {
                f > 12000.0 -> rawErr.coerceAtMost(min(maxGain, 6.0))
                f > 10000.0 -> rawErr.coerceAtMost(maxGain)
                else -> rawErr
            }
        }

        val placed = mutableListOf<PeqFilter>()

        fun residualAt(index: Int, ignoreIdx: Int = -1): Double {
            var eq = 0.0
            for (k in placed.indices) {
                if (k != ignoreIdx) eq += filterMagnitudeDb(evalGrid[index], placed[k])
            }
            return targetError[index] - eq
        }

        fun complexityPenalty(list: List<PeqFilter>): Double {
            var pen = 0.015 * list.size
            for (i in list.indices) {
                val f = list[i]
                // Penalize excessively narrow high-Q filters
                if (f.q > 4.0) pen += 0.02 * (f.q - 4.0) * (f.q - 4.0)
                // Penalize large cumulative boosts above 8 dB
                if (abs(f.gainDb) > 8.0) pen += 0.01 * (abs(f.gainDb) - 8.0)
                // Penalize nearly-overlapping PK filters within 0.20 octaves
                for (j in i + 1 until list.size) {
                    val g = list[j]
                    if (f.type == FilterType.PK && g.type == FilterType.PK) {
                        val octDist = abs(ln(f.frequencyHz / g.frequencyHz)) / ln(2.0)
                        if (octDist < 0.22) {
                            pen += 0.08 * (0.22 - octDist) / 0.22
                        }
                    }
                }
            }
            return pen
        }

        fun objective(candidate: PeqFilter? = null, replaceIdx: Int = -1, excludeIdx: Int = -1): Double {
            var sumSq = 0.0
            var wSum = 0.0
            var maxCombinedBoost = 0.0
            for (i in 0 until gridSize) {
                var eq = 0.0
                for (k in placed.indices) {
                    if (k == excludeIdx) continue
                    val f = if (k == replaceIdx && candidate != null) candidate else placed[k]
                    eq += filterMagnitudeDb(evalGrid[i], f)
                }
                if (replaceIdx < 0 && candidate != null) {
                    eq += filterMagnitudeDb(evalGrid[i], candidate)
                }
                if (eq > maxCombinedBoost) maxCombinedBoost = eq
                if (!inBand[i]) continue
                val r = targetError[i] - eq
                val w = weights[i]
                sumSq += w * r * r
                wSum += w
            }
            val rms = if (wSum > 0.0) sqrt(sumSq / wSum) else 0.0
            val activeList = buildList {
                for (k in placed.indices) {
                    if (k == excludeIdx) continue
                    add(if (k == replaceIdx && candidate != null) candidate else placed[k])
                }
                if (replaceIdx < 0 && candidate != null) add(candidate)
            }
            // Enforce combined positive boost ceiling so overlapping filters cannot stack past maxGainDb
            val boostExcess = (maxCombinedBoost - maxGain).coerceAtLeast(0.0)
            val boostPenalty = boostExcess * boostExcess * 2.5 + boostExcess * 1.5
            return rms + complexityPenalty(activeList) + boostPenalty
        }

        // True lobe half-width Q estimation around grid index peakIdx
        fun estimateLobeQ(peakIdx: Int): Double {
            val peakVal = residualAt(peakIdx)
            val sign = if (peakVal >= 0.0) 1.0 else -1.0
            val halfMag = abs(peakVal) * 0.5
            var loIdx = peakIdx
            while (loIdx > 0 && inBand[loIdx - 1] && residualAt(loIdx - 1) * sign >= halfMag) loIdx--
            var hiIdx = peakIdx
            while (hiIdx < gridSize - 1 && inBand[hiIdx + 1] && residualAt(hiIdx + 1) * sign >= halfMag) hiIdx++
            val fc = evalGrid[peakIdx]
            val bw = (evalGrid[hiIdx] - evalGrid[loIdx]).coerceAtLeast(fc * 0.14)
            return ((fc / bw) * constraints.qScale).coerceIn(0.5, 6.0)
        }

        // Stage 1: Optional Low Shelf (105 Hz) & High Shelf (8000 Hz)
        if (constraints.allowLowShelf && placed.size < maxF && 105.0 in minFreq..maxFreq) {
            val bassErr = (0 until gridSize)
                .filter { inBand[it] && evalGrid[it] in max(25.0, minFreq)..min(140.0, maxFreq) }
                .map { residualAt(it) }
                .average()
                .takeIf { it.isFinite() } ?: 0.0
            if (abs(bassErr) >= 1.0) {
                val cand = PeqFilter(placed.size + 1, 105.0, bassErr.coerceIn(-maxGain, maxGain), 0.71, FilterType.LSC)
                if (objective(cand) < objective() - 0.06) placed += cand
            }
        }
        if (constraints.allowHighShelf && placed.size < maxF && 8000.0 in minFreq..maxFreq) {
            val airErr = (0 until gridSize)
                .filter { inBand[it] && evalGrid[it] in max(6500.0, minFreq)..min(15000.0, maxFreq) }
                .map { residualAt(it) }
                .average()
                .takeIf { it.isFinite() } ?: 0.0
            if (abs(airErr) >= 1.2) {
                val cand = PeqFilter(placed.size + 1, 8000.0, airErr.coerceIn(-maxGain, maxGain), 0.71, FilterType.HSC)
                if (objective(cand) < objective() - 0.06) placed += cand
            }
        }

        // Stage 2: Greedy free-frequency PK placement with true lobe half-width Q estimation
        while (placed.size < maxF) {
            var bestIdx = -1
            var bestWeightedAbs = 0.0
            for (i in 0 until gridSize) {
                if (!inBand[i]) continue
                val score = abs(residualAt(i)) * sqrt(weights[i])
                if (score > bestWeightedAbs) {
                    bestWeightedAbs = score
                    bestIdx = i
                }
            }
            if (bestIdx < 0 || bestWeightedAbs < 0.60) break

            val fc = evalGrid[bestIdx]
            val rawGain = residualAt(bestIdx).coerceIn(-maxGain, maxGain)
            val qEst = estimateLobeQ(bestIdx)
            val qSeeds = listOf(qEst * 0.65, qEst, qEst * 1.45, 1.41 * constraints.qScale)
                .map { it.coerceIn(0.45, 6.5) }
            val baseObj = objective()
            var bestFilter: PeqFilter? = null
            var bestObj = baseObj

            for (q in qSeeds) {
                for (gScale in listOf(0.7, 1.0)) {
                    val cand = PeqFilter(placed.size + 1, fc, (rawGain * gScale).coerceIn(-maxGain, maxGain), q, FilterType.PK)
                    val obj = objective(cand)
                    if (obj < bestObj) {
                        bestObj = obj
                        bestFilter = cand
                    }
                }
            }
            if (bestFilter != null && bestObj < baseObj - 0.05) {
                placed += bestFilter
            } else {
                break
            }
        }

        // Stage 3: Continuous adaptive-step joint refinement with numerical convergence criterion
        var gainStep = 1.6
        var freqLogStep = 0.14
        var qLogStep = 0.28
        var prevObj = objective()
        for (iter in 0 until 12) {
            var anyImproved = false
            for (k in placed.indices) {
                var cur = placed[k]
                var curObj = objective()

                // Continuous gain step
                for (dir in listOf(-1.0, 1.0)) {
                    val ng = (cur.gainDb + dir * gainStep).coerceIn(-maxGain, maxGain)
                    val cand = cur.copy(gainDb = ng)
                    val o = objective(cand, replaceIdx = k)
                    if (o < curObj - 1e-4) { cur = cand; curObj = o; anyImproved = true }
                }

                // Continuous log-frequency step (PK and shelves within safe bounds)
                val fLo = when (cur.type) {
                    FilterType.LSC -> max(40.0, minFreq)
                    FilterType.HSC -> max(3500.0, minFreq)
                    FilterType.PK -> minFreq
                }
                val fHi = when (cur.type) {
                    FilterType.LSC -> min(250.0, maxFreq)
                    FilterType.HSC -> min(14000.0, maxFreq)
                    FilterType.PK -> maxFreq
                }
                for (dir in listOf(-1.0, 1.0)) {
                    val nf = (cur.frequencyHz * exp(dir * freqLogStep)).coerceIn(fLo, fHi)
                    val cand = cur.copy(frequencyHz = nf)
                    val o = objective(cand, replaceIdx = k)
                    if (o < curObj - 1e-4) { cur = cand; curObj = o; anyImproved = true }
                }

                // Continuous log-Q step
                val qLo = if (cur.type == FilterType.PK) 0.45 else 0.50
                val qHi = if (cur.type == FilterType.PK) 6.50 else 1.20
                for (dir in listOf(-1.0, 1.0)) {
                    val nq = (cur.q * exp(dir * qLogStep)).coerceIn(qLo, qHi)
                    val cand = cur.copy(q = nq)
                    val o = objective(cand, replaceIdx = k)
                    if (o < curObj - 1e-4) { cur = cand; curObj = o; anyImproved = true }
                }
                placed[k] = cur
            }
            val nextObj = objective()
            val delta = prevObj - nextObj
            prevObj = nextObj
            if (!anyImproved || delta < 0.002) {
                gainStep *= 0.5
                freqLogStep *= 0.5
                qLogStep *= 0.5
                if (gainStep < 0.05) break
            }
        }

        // Stage 4: Redundant filter pruning pass
        var idxPrune = placed.lastIndex
        while (idxPrune >= 0 && placed.size > 1) {
            val withAll = objective()
            val without = objective(excludeIdx = idxPrune)
            if (without <= withAll + 0.02 || abs(placed[idxPrune].gainDb) < 0.35) {
                placed.removeAt(idxPrune)
            }
            idxPrune--
        }

        val activeFilters = placed
            .filter { abs(it.gainDb) >= 0.35 }
            .sortedBy { it.frequencyHz }
            .mapIndexed { idx, f -> f.copy(index = idx + 1) }

        val peakBoost = computePeakPositiveBoostDb(activeFilters)
        val preampDb = if (peakBoost > 0.0) -(peakBoost + 0.10) else 0.0

        // Independently validate final RMS metrics on a dense 1000-point log grid
        fun computeDenseRms(loHz: Double, hiHz: Double, withEq: Boolean): Double {
            val nDense = 1000
            var sumSq = 0.0
            for (i in 0 until nDense) {
                val f = loHz * exp(i.toDouble() / (nDense - 1) * ln(hiHz / loHz))
                val err = CurveMath.interpolate(wanted, f) - CurveMath.interpolate(measured, f)
                val eq = if (withEq) combinedResponseDb(f, activeFilters) else 0.0
                val r = err - eq
                sumSq += r * r
            }
            return sqrt(sumSq / nDense)
        }

        return PeqResult(
            preampDb = preampDb,
            filters = activeFilters,
            rmsErrorBeforeDb = computeDenseRms(minFreq, maxFreq, withEq = false),
            rmsErrorAfterDb = computeDenseRms(minFreq, maxFreq, withEq = true),
            overlapMinHz = overlap.minHz,
            overlapMaxHz = overlap.maxHz,
            fullBandRmsAfterDb = computeDenseRms(overlap.minHz, overlap.maxHz, withEq = true),
            referenceHz = overlap.referenceHz
        )
    }

    fun parametricText(result: PeqResult): String = buildString {
        appendLine("# Squig Native - Regularized biquad PEQ")
        appendLine("# Validated overlap: ${format(result.overlapMinHz)} - ${format(result.overlapMaxHz)} Hz")
        appendLine("# Preamp includes 0.10 dB headroom margin from dense + golden-section peak search (48 kHz)")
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
        val rawMeas = measurement.activePoints
        val rawTarget = target.activePoints
        val overlap = CurveMath.commonFrequencyRange(rawMeas, rawTarget, preferredRefHz = 500.0)
        val measured = CurveMath.normalizeAt(CurveMath.smooth(rawMeas, 0.06f), overlap.referenceHz)
        val wanted = CurveMath.normalizeAt(rawTarget, overlap.referenceHz)

        var maxPositive = 0.0
        val gains = (0 until 127).map { index ->
            val frequency = 20.0 * exp(index.toDouble() / 126.0 * ln(20000.0 / 20.0))
            val gain = if (frequency in overlap.minHz..overlap.maxHz) {
                (CurveMath.interpolate(wanted, frequency) - CurveMath.interpolate(measured, frequency))
                    .coerceIn(-12.0, 12.0)
            } else 0.0
            if (gain > maxPositive) maxPositive = gain
            gain
        }
        val recommendedPreamp = if (maxPositive > 0.0) -(maxPositive + 0.10) else 0.0
        val values = gains.map { format(it) }
        return buildString {
            appendLine("# Squig Native - Wavelet / AutoEQ 127-band GraphicEQ")
            appendLine("# Validated overlap: ${format(overlap.minHz)} - ${format(overlap.maxHz)} Hz")
            appendLine("# Recommended Preamp / Attenuation: ${format(recommendedPreamp)} dB")
            append("GraphicEQ: ")
            append(values.joinToString("; "))
        }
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

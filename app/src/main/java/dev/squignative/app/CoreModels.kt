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

data class ResponsePoint(
    val frequencyHz: Double,
    val db: Double
)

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
    val channelMode: ChannelMode = ChannelMode.AVG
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
    val q: Double = 1.41
)

data class EqConstraints(
    val maxFilters: Int = 10,
    val minFreqHz: Double = 20.0,
    val maxFreqHz: Double = 20000.0,
    val maxGainDb: Double = 12.0,
    val qScale: Double = 1.0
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
    private val centers = listOf(31.5, 63.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 12000.0)
    private val defaultQs = listOf(1.1, 1.2, 1.3, 1.4, 1.4, 1.4, 1.6, 1.8, 2.0, 1.6)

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

        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cosW0
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cosW0
        val a2 = 1.0 - alpha / a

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

    fun combinedResponseDb(freqHz: Double, filters: List<PeqFilter>): Double {
        var total = 0.0
        for (filter in filters) {
            total += peakingMagnitudeDb(freqHz, filter.frequencyHz, filter.gainDb, filter.q)
        }
        return total
    }

    fun applyFilters(points: List<ResponsePoint>, filters: List<PeqFilter>): List<ResponsePoint> {
        return points.map { pt ->
            pt.copy(db = pt.db + combinedResponseDb(pt.frequencyHz, filters))
        }
    }

    fun generate(measurement: ResponseCurve, target: ResponseCurve, constraints: EqConstraints = EqConstraints()): PeqResult {
        val measured = CurveMath.normalizeAt(measurement.activePoints)
        val wanted = CurveMath.normalizeAt(target.activePoints)

        val evalGrid = (0 until 160).map { i ->
            20.0 * exp(i.toDouble() / 159.0 * ln(20000.0 / 20.0))
        }
        val targetError = DoubleArray(evalGrid.size) { i ->
            CurveMath.interpolate(wanted, evalGrid[i]) - CurveMath.interpolate(measured, evalGrid[i])
        }

        val gains = DoubleArray(centers.size) { 0.0 }
        val qs = DoubleArray(defaultQs.size) { (defaultQs[it] * constraints.qScale).coerceIn(0.4, 8.0) }

        repeat(4) {
            for (b in centers.indices) {
                val fc = centers[b]
                var residualAtCenter = 0.0
                var weightSum = 0.0
                for (i in evalGrid.indices) {
                    val octDist = abs(ln(evalGrid[i] / fc) / ln(2.0))
                    if (octDist <= 0.55) {
                        var currentEq = 0.0
                        for (other in centers.indices) {
                            if (other != b && abs(gains[other]) > 0.01) {
                                currentEq += peakingMagnitudeDb(evalGrid[i], centers[other], gains[other], qs[other])
                            }
                        }
                        val w = exp(-0.5 * (octDist / 0.25).pow(2))
                        residualAtCenter += (targetError[i] - currentEq) * w
                        weightSum += w
                    }
                }
                val proposed = if (weightSum > 0.0) residualAtCenter / weightSum else 0.0
                gains[b] = if (fc in constraints.minFreqHz..constraints.maxFreqHz) proposed.coerceIn(-constraints.maxGainDb, constraints.maxGainDb) else 0.0
            }
        }

        val activeFilters = centers.indices.mapNotNull { b ->
            val g = gains[b]
            if (abs(g) < 0.45) null
            else PeqFilter(index = b + 1, frequencyHz = centers[b], gainDb = g, q = qs[b])
        }.sortedByDescending { abs(it.gainDb) }.take(constraints.maxFilters.coerceIn(1, 10)).sortedBy { it.frequencyHz }.mapIndexed { idx, filter -> filter.copy(index = idx + 1) }

        var maxPositiveBoost = 0.0
        for (i in 0 until 480) {
            val f = 20.0 * exp(i.toDouble() / 479.0 * ln(20000.0 / 20.0))
            val resp = combinedResponseDb(f, activeFilters)
            if (resp > maxPositiveBoost) maxPositiveBoost = resp
        }

        val rmsBefore = sqrt(targetError.map { it * it }.average())
        val rmsAfter = sqrt(evalGrid.indices.map { i ->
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
        appendLine("# Squig Native - 10-band biquad PEQ")
        appendLine("# Preamp calculated from exact combined biquad peak gain (48 kHz)")
        appendLine("Preamp: " + format(result.preampDb) + " dB")
        result.filters.forEach { filter ->
            appendLine(
                "Filter " + filter.index + ": ON PK Fc " +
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

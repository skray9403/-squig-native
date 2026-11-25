package dev.squignative.app

import java.util.UUID
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

enum class CurveKind {
    MEASUREMENT,
    TARGET
}

data class ResponsePoint(
    val frequencyHz: Double,
    val db: Double
)

data class ResponseCurve(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: CurveKind,
    val points: List<ResponsePoint>,
    val visible: Boolean = true,
    val source: String = "Imported file",
    val synthetic: Boolean = false
)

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
    val q: Double = 1.0
)

data class PeqResult(
    val preampDb: Double,
    val filters: List<PeqFilter>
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
                    if (frequency in 5.0..50000.0 && db in -100.0..100.0) {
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

    fun smooth(points: List<ResponsePoint>, amount: Float): List<ResponsePoint> {
        if (amount <= 0f || points.size < 3) return points
        val sigmaOctaves = 0.06 + amount.coerceIn(0f, 1f) * 0.48
        val sigma = sigmaOctaves * ln(2.0)
        return points.map { point ->
            var weighted = 0.0
            var weightSum = 0.0
            points.forEach { other ->
                val distance = ln(other.frequencyHz / point.frequencyHz)
                val weight = exp(-0.5 * (distance / sigma).pow(2))
                weighted += other.db * weight
                weightSum += weight
            }
            point.copy(db = weighted / weightSum)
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
            ResponsePoint(frequency, 20.0 * kotlin.math.log10(meanPressure))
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
    private val centers = listOf(31.5, 63.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 12000.0)

    fun generate(measurement: ResponseCurve, target: ResponseCurve): PeqResult {
        val measured = CurveMath.normalizeAt(measurement.points)
        val wanted = CurveMath.normalizeAt(target.points)
        val filters = centers.mapIndexedNotNull { index, frequency ->
            val delta = (CurveMath.interpolate(wanted, frequency) -
                CurveMath.interpolate(measured, frequency)).coerceIn(-12.0, 12.0)
            if (kotlin.math.abs(delta) < 0.65) null
            else PeqFilter(index + 1, frequency, delta, q = 1.0)
        }
        val largestBoost = filters.maxOfOrNull { it.gainDb }?.coerceAtLeast(0.0) ?: 0.0
        return PeqResult(preampDb = -largestBoost, filters = filters)
    }

    fun parametricText(result: PeqResult): String = buildString {
        appendLine("# Squig Native - draft PEQ starting point")
        appendLine("# Verify by listening; this is not a coupler-specific optimisation.")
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
        val measured = CurveMath.normalizeAt(measurement.points)
        val wanted = CurveMath.normalizeAt(target.points)
        val values = (0 until 127).map { index ->
            val frequency = 20.0 * exp(index.toDouble() / 126.0 * ln(20000.0 / 20.0))
            val gain = (CurveMath.interpolate(wanted, frequency) -
                CurveMath.interpolate(measured, frequency)).coerceIn(-12.0, 12.0)
            format(gain)
        }
        return "# Squig Native - Wavelet / AutoEQ GraphicEQ starting point\nGraphicEQ: " +
            values.joinToString("; ")
    }

    private fun format(value: Double): String = String.format(java.util.Locale.US, "%.2f", value)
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

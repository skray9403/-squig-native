package dev.squignative.app

import java.util.Locale

enum class EqExportTarget(
    val title: String,
    val fileName: String,
    val compatibilityNote: String
) {
    MOONDROP_LINK(
        title = "Moondrop Link PEQ",
        fileName = "SquigNative_Moondrop_Link_PEQ.txt",
        compatibilityNote = "Text layout uses Moondrop-style Filter slots with filter type, Fc, Gain and Q. PEQ import can be inconsistent on some Link versions, so the file is also readable for manual entry."
    ),
    ROSELINK_OTHER(
        title = "RoseLink · Other RoseSelsa model",
        fileName = "SquigNative_RoseLink_10Band_Reference.txt",
        compatibilityNote = "Reference values only. A public, model-specific RoseLink import format and exact custom-EQ band layout could not be verified. Do not treat this as a native import file."
    ),
    JBL_TUNE_520BT(
        title = "JBL Tune 520BT",
        fileName = "SquigNative_JBL_Tune_520BT_EQ.txt",
        compatibilityNote = "Manual-entry values for the JBL Headphones custom EQ. The app exposes ten fixed frequency bands, but no public profile-file import format was found."
    )
}

data class EqExportDocument(
    val target: EqExportTarget,
    val text: String,
    val warnings: List<String>
)

data class FixedEqBand(
    val frequencyHz: Int,
    val gainDb: Double
)

object EqExportEngine {
    private val jblFrequencies = listOf(32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    // RoseLink's currently public information does not confirm a custom EQ layout.
    // This generic ten-band reference is deliberately labelled as unverified.
    private val roseLinkReferenceFrequencies = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    fun create(
        destination: EqExportTarget,
        measurement: ResponseCurve,
        target: ResponseCurve,
        result: PeqResult
    ): EqExportDocument {
        require(measurement.kind == CurveKind.MEASUREMENT) { "Select a measurement curve." }
        require(target.kind == CurveKind.TARGET) { "Select a target curve." }
        require(measurement.points.size >= 2 && target.points.size >= 2) { "Both curves need at least two valid points." }

        return when (destination) {
            EqExportTarget.MOONDROP_LINK -> moondrop(result)
            EqExportTarget.ROSELINK_OTHER -> fixedBand(
                destination,
                measurement,
                target,
                result,
                roseLinkReferenceFrequencies,
                "RoseLink generic 10-band reference"
            )
            EqExportTarget.JBL_TUNE_520BT -> fixedBand(
                destination,
                measurement,
                target,
                result,
                jblFrequencies,
                "JBL Headphones app · Tune 520BT"
            )
        }
    }

    fun toFixedBands(result: PeqResult, frequencies: List<Int>): List<FixedEqBand> =
        frequencies.map { frequency ->
            FixedEqBand(
                frequencyHz = frequency,
                gainDb = EqGenerator.combinedResponseDb(frequency.toDouble(), result.filters)
            )
        }

    private fun moondrop(result: PeqResult): EqExportDocument {
        val active = result.filters.take(10)
        val text = buildString {
            appendLine("# Squig Native · Moondrop Link PEQ")
            appendLine("# Filter slots include type, centre frequency, gain and Q.")
            appendLine("# Enter/import these values in the device's PEQ editor.")
            appendLine("Preamp: ${format(result.preampDb)} dB")
            for (slot in 1..10) {
                val filter = active.getOrNull(slot - 1)
                if (filter == null) {
                    appendLine("Filter $slot: OFF PK Fc 0 Hz Gain 0.0 dB Q 0.000")
                } else {
                    appendLine(
                        "Filter $slot: ON PK Fc ${format(filter.frequencyHz)} Hz " +
                            "Gain ${format(filter.gainDb)} dB Q ${formatQ(filter.q)}"
                    )
                }
            }
        }
        val warnings = buildList {
            if (active.size < result.filters.size) add("Only the first ten filters are exported.")
            add("The preamp is included for headroom; confirm whether your device/app version applies it.")
            add("Moondrop Link import has been reported as unreliable on some FreeDSP workflows. Verify the values in the app before applying.")
        }
        return EqExportDocument(EqExportTarget.MOONDROP_LINK, text, warnings)
    }

    private fun fixedBand(
        destination: EqExportTarget,
        measurement: ResponseCurve,
        target: ResponseCurve,
        result: PeqResult,
        frequencies: List<Int>,
        heading: String
    ): EqExportDocument {
        val bands = toFixedBands(result, frequencies)
        val maxPositive = bands.maxOfOrNull { it.gainDb }?.coerceAtLeast(0.0) ?: 0.0
        val preamp = -maxPositive
        val text = buildString {
            appendLine("# Squig Native · $heading")
            appendLine("# Source measurement: ${measurement.name}")
            appendLine("# Target: ${target.name}")
            appendLine("# Approximation: ten fixed-band values sampled from the generated PEQ response.")
            if (destination == EqExportTarget.JBL_TUNE_520BT) {
                appendLine("# Frequency centres: 32, 64, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz")
            } else {
                appendLine("# Generic centres only. Verify the actual RoseLink model's bands before entering values.")
            }
            appendLine("Preamp reference: ${format(preamp)} dB")
            bands.forEach { band ->
                appendLine("${band.frequencyHz} Hz: ${format(band.gainDb)} dB")
            }
        }
        val warnings = buildList {
            add("Fixed-band conversion is approximate. It cannot preserve the original PEQ bandwidth or Q values.")
            add("Preamp is a reference value; the companion app may not expose a preamp control.")
            if (destination == EqExportTarget.ROSELINK_OTHER) {
                add("RoseLink custom EQ support, band centres and import format are not verified for the selected Other RoseSelsa model.")
            } else {
                add("JBL's companion app supports custom EQ for Tune 520BT, but this text is a manual-entry sheet, not a confirmed app-import file.")
            }
        }
        return EqExportDocument(destination, text, warnings)
    }

    private fun format(value: Double): String = String.format(Locale.US, "%.2f", value)
    private fun formatQ(value: Double): String = String.format(Locale.US, "%.3f", value)
}

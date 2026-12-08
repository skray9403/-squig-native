package dev.squignative.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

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

object SpaceTravelLinkBridge {
    const val PACKAGE_NAME = "com.skray9403.spacetravellink"
    const val SCHEME = "spacetravellink"
    const val HOST = "import-eq"

    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
        true
    }.getOrDefault(false)

    fun launchPushEq(
        context: Context,
        apoText: String,
        autoApply: Boolean = true
    ): Boolean {
        val uri = Uri.Builder()
            .scheme(SCHEME)
            .authority(HOST)
            .appendQueryParameter("apo", apoText)
            .appendQueryParameter("apply", autoApply.toString())
            .build()
        val deepLinkIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(PACKAGE_NAME)
            putExtra(Intent.EXTRA_TEXT, apoText)
            putExtra("auto_apply", autoApply)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            context.startActivity(deepLinkIntent)
            true
        }.getOrDefault(false)
        if (launched) return true

        val genericIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            putExtra(Intent.EXTRA_TEXT, apoText)
            putExtra("auto_apply", autoApply)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(genericIntent)
            true
        }.getOrDefault(false)
    }

    fun launchShareFallback(context: Context, apoText: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, apoText)
            putExtra(Intent.EXTRA_SUBJECT, "Squig Native Hardware PEQ")
        }
        val chooser = Intent.createChooser(sendIntent, "Send EQ to companion app").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }
}

object EqExportEngine {
    private val jblFrequencies = listOf(32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    private val roseLinkReferenceFrequencies = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    fun create(
        destination: EqExportTarget,
        measurement: ResponseCurve,
        target: ResponseCurve,
        result: PeqResult
    ): EqExportDocument {
        require(measurement.id != target.id) { "Select two different curves to match." }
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

    /**
     * Formats an EqualizerAPO payload tailored for Space Travel Link (`spacetravellink://import-eq`),
     * which parses up to 5 hardware PEQ bands and writes directly to MOONDROP Space Travel 2 (GAIA v3 SPP)
     * or JBL Tune 520BT (Harman Protocol 3 BLE GATT).
     *
     * When the current EQ has >5 bands and measurement/target curves are available, automatically refits
     * a dedicated 5-band PEQ instead of truncating filters 6..N.
     */
    fun toSpaceTravelLinkApo(
        result: PeqResult,
        measurement: ResponseCurve? = null,
        target: ResponseCurve? = null
    ): String {
        val fiveBandResult = if (result.filters.size <= 5) {
            result
        } else if (measurement != null && target != null &&
            measurement.id != target.id &&
            measurement.points.size >= 2 &&
            target.points.size >= 2
        ) {
            runCatching {
                EqGenerator.generate(
                    measurement = measurement,
                    target = target,
                    settings = PeqSettings(
                        bandCount = 5,
                        maxGainDb = 12.0,
                        minGainDb = -12.0
                    )
                )
            }.getOrElse {
                val top5 = result.filters
                    .sortedByDescending { abs(it.gainDb) }
                    .take(5)
                    .sortedBy { it.frequencyHz }
                val peak = EqGenerator.computePeakPositiveBoostDb(top5)
                result.copy(
                    filters = top5,
                    preampDb = if (peak > 0.0) -(peak + 0.2) else 0.0
                )
            }
        } else {
            val top5 = result.filters
                .sortedByDescending { abs(it.gainDb) }
                .take(5)
                .sortedBy { it.frequencyHz }
            val peak = EqGenerator.computePeakPositiveBoostDb(top5)
            result.copy(
                filters = top5,
                preampDb = if (peak > 0.0) -(peak + 0.2) else 0.0
            )
        }

        val bands = fiveBandResult.filters
            .take(5)
            .sortedBy { it.frequencyHz }
        val peakBoost = EqGenerator.computePeakPositiveBoostDb(bands)
        val safePreamp = if (peakBoost > 0.0) -(peakBoost + 0.2) else 0.0
        val preamp = minOf(fiveBandResult.preampDb, safePreamp).coerceIn(-24.0, 0.0)

        return buildString {
            appendLine(String.format(Locale.US, "Preamp: %.1f dB", preamp))
            if (bands.isEmpty()) {
                appendLine("Filter 1: ON PK Fc 1000 Hz Gain 0.0 dB Q 0.707")
            } else {
                bands.forEachIndexed { idx, filter ->
                    val typeCode = when (filter.type) {
                        FilterType.PK -> "PK"
                        FilterType.LS -> "LSC"
                        FilterType.HS -> "HSC"
                    }
                    val freq = filter.frequencyHz.roundToInt().coerceIn(20, 20_000)
                    val gain = filter.gainDb.coerceIn(-12.0, 12.0)
                    val q = filter.q.coerceIn(0.1, 12.0)
                    appendLine(
                        String.format(
                            Locale.US,
                            "Filter %d: ON %s Fc %d Hz Gain %.1f dB Q %.3f",
                            idx + 1,
                            typeCode,
                            freq,
                            gain,
                            q
                        )
                    )
                }
            }
        }.trimEnd()
    }

    /**
     * Solves the damped least-squares inverse problem for overlapping fixed-band graphic EQ
     * (modeling each band as an octave-spaced Q=1.41 peaking filter) so the summed fixed-band
     * response matches the target PEQ curve across 20 Hz - 20 kHz rather than naive point sampling.
     */
    fun toFixedBands(result: PeqResult, frequencies: List<Int>, bandQ: Double = 1.41): List<FixedEqBand> {
        if (frequencies.isEmpty()) return emptyList()
        val m = frequencies.size
        val nGrid = 160
        val gridFreqs = DoubleArray(nGrid) { i ->
            20.0 * exp(i.toDouble() / (nGrid - 1) * ln(20000.0 / 20.0))
        }
        val desired = DoubleArray(nGrid) { i ->
            EqGenerator.combinedResponseDb(gridFreqs[i], result.filters)
        }

        // Design matrix A[i][j] = response of band j at grid frequency i for +1 dB gain
        val aMat = Array(nGrid) { i ->
            DoubleArray(m) { j ->
                EqGenerator.peakingMagnitudeDb(gridFreqs[i], frequencies[j].toDouble(), 1.0, bandQ)
            }
        }

        // Solve (A^T A + lambda * I) g = A^T y via Gaussian elimination with partial pivoting
        val lambda = 0.08
        val ata = Array(m) { r ->
            DoubleArray(m) { c ->
                var s = if (r == c) lambda else 0.0
                for (i in 0 until nGrid) s += aMat[i][r] * aMat[i][c]
                s
            }
        }
        val aty = DoubleArray(m) { r ->
            var s = 0.0
            for (i in 0 until nGrid) s += aMat[i][r] * desired[i]
            s
        }

        val gains = solveLinearSystem(ata, aty).map { it.coerceIn(-12.0, 12.0) }.toDoubleArray()

        // 2 Gauss-Newton refinement steps on exact nonlinear biquad sum
        repeat(2) {
            val residual = DoubleArray(nGrid) { i ->
                var sum = 0.0
                for (j in 0 until m) {
                    sum += EqGenerator.peakingMagnitudeDb(gridFreqs[i], frequencies[j].toDouble(), gains[j], bandQ)
                }
                desired[i] - sum
            }
            val atRes = DoubleArray(m) { r ->
                var s = 0.0
                for (i in 0 until nGrid) s += aMat[i][r] * residual[i]
                s
            }
            val delta = solveLinearSystem(ata.map { it.copyOf() }.toTypedArray(), atRes)
            for (j in 0 until m) {
                gains[j] = (gains[j] + delta[j] * 0.7).coerceIn(-12.0, 12.0)
            }
        }

        return frequencies.mapIndexed { idx, freq ->
            FixedEqBand(frequencyHz = freq, gainDb = gains[idx])
        }
    }

    private fun solveLinearSystem(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val n = b.size
        val mat = Array(n) { r -> DoubleArray(n + 1) { c -> if (c < n) a[r][c] else b[r] } }
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) {
                if (abs(mat[r][col]) > abs(mat[pivot][col])) pivot = r
            }
            if (pivot != col) {
                val tmp = mat[col]; mat[col] = mat[pivot]; mat[pivot] = tmp
            }
            val diag = mat[col][col]
            if (abs(diag) < 1e-12) continue
            for (c in col..n) mat[col][c] /= diag
            for (r in 0 until n) {
                if (r == col) continue
                val factor = mat[r][col]
                for (c in col..n) mat[r][c] -= factor * mat[col][c]
            }
        }
        return DoubleArray(n) { i -> mat[i][n] }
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
                        "Filter $slot: ON ${filter.type.code} Fc ${format(filter.frequencyHz)} Hz " +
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
        val fixedFilters = bands.mapIndexed { i, b ->
            PeqFilter(i + 1, b.frequencyHz.toDouble(), b.gainDb, 1.41, FilterType.PK)
        }
        val peakBoost = EqGenerator.computePeakPositiveBoostDb(fixedFilters)
        val preamp = if (peakBoost > 0.0) -(peakBoost + 0.10) else 0.0
        val text = buildString {
            appendLine("# Squig Native · $heading")
            appendLine("# Source measurement: ${measurement.name}")
            appendLine("# Target: ${target.name}")
            appendLine("# Optimized via damped least-squares biquad fit (Q=1.41 fixed bands).")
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
            add("Fixed-band conversion uses least-squares fitting across overlapping bands; narrow Q peaks cannot be matched identically.")
            add("Preamp is a reference value; the companion app may not expose a preamp control.")
            if (destination == EqExportTarget.JBL_TUNE_520BT) {
                add("JBL Headphones app does not import EQ files; use these values as a manual-entry template.")
            }
            if (destination == EqExportTarget.ROSELINK_OTHER) {
                add("RoseLink custom EQ support, band centres and import format are not verified for the selected Other RoseSelsa model.")
            }
        }
        return EqExportDocument(destination, text, warnings)
    }

    private fun format(value: Double): String = String.format(Locale.US, "%.2f", value)
    private fun formatQ(value: Double): String = String.format(Locale.US, "%.3f", value)
}

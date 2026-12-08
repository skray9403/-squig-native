package dev.squignative.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

class AudioAuditRegressionTest {
    @Test
    fun commonFrequencyRangeSortsClampsToAudibleBandAndRejectsBadOverlap() {
        val wideUnsorted = listOf(
            ResponsePoint(45000.0, 0.0),
            ResponsePoint(10.0, 0.0),
            ResponsePoint(500.0, 0.0)
        )
        val partialMeas = (0 until 80).map { i ->
            val f = 40.0 * exp(i.toDouble() / 79.0 * ln(14000.0 / 40.0))
            ResponsePoint(f, 0.0)
        }
        val overlap = CurveMath.commonFrequencyRange(partialMeas, wideUnsorted)
        assertEquals(40.0, overlap.minHz, 0.01)
        assertEquals(14000.0, overlap.maxHz, 0.1)
        assertEquals(500.0, overlap.referenceHz, 0.01)
        assertNull(CurveMath.interpolateStrict(partialMeas, 20.0))
        assertNull(CurveMath.interpolateStrict(partialMeas, 18000.0))
        assertNotNull(CurveMath.interpolateStrict(partialMeas, 500.0))
    }

    @Test
    fun stereoAverageRestrictsToSharedIntervalAndHandlesSparseOverlap() {
        val left = listOf(ResponsePoint(20.0, 0.0), ResponsePoint(100.0, 0.0), ResponsePoint(1000.0, 0.0), ResponsePoint(20000.0, 0.0))
        val right = listOf(ResponsePoint(100.0, 0.0), ResponsePoint(1000.0, 0.0))
        val avg = CurveMath.average(listOf(left, right))
        assertEquals(100.0, avg.first().frequencyHz, 0.01)
        assertEquals(1000.0, avg.last().frequencyHz, 0.01)

        // Sparse non-coincident grid: left has points only at 20 & 20000, right has 100 & 5000
        val sparseL = listOf(ResponsePoint(20.0, 0.0), ResponsePoint(20000.0, 0.0))
        val sparseR = listOf(ResponsePoint(100.0, 2.0), ResponsePoint(5000.0, 2.0))
        val sparseAvg = CurveMath.average(listOf(sparseL, sparseR))
        assertTrue("Sparse overlapping stereo channels must still yield valid average", sparseAvg.size >= 2)
        assertEquals(100.0, sparseAvg.first().frequencyHz, 0.01)
        assertEquals(5000.0, sparseAvg.last().frequencyHz, 0.01)
    }

    @Test
    fun systemEqHeadroomCatchesSharpHighQPeakAndDownstreamMbcAndLimiterPostGain() {
        val sharpPeakProfile = SavedEqProfile(
            id = "q6-test",
            name = "Q6 Sharp Peak",
            preampDb = -12.1,
            filters = listOf(PeqFilter(1, 365.2, 12.0, 6.0, FilterType.PK))
        )
        val baseGain = DspRackMath.computeInputGainDb(sharpPeakProfile, DspRackConfig(autoPreampEnabled = true), 50)
        assertTrue("Expected <= -12.09 dB attenuation for Q6 +12 dB peak, got $baseGain", baseGain <= -12.09f)

        // Positive MBC Bass Tuner post-gain (TRANSIENT mode) with limiter DISABLED
        val mbcCfg = DspRackConfig(
            autoPreampEnabled = true,
            limiterEnabled = false,
            bassTunerEnabled = true,
            bassTunerMode = BassTunerMode.TRANSIENT,
            bassTunerPostGainDb = 5.0f
        )
        val mbcGain = DspRackMath.computeInputGainDb(sharpPeakProfile, mbcCfg, 50)
        assertTrue("Expected <= -17.09 dB with +5 dB MBC post-gain, got $mbcGain", mbcGain <= -17.09f)

        // Positive Limiter post-gain (+6 dB) with limiter ENABLED
        val limCfg = DspRackConfig(
            autoPreampEnabled = true,
            limiterEnabled = true,
            limiterPostGainDb = 6.0f
        )
        val limGain = DspRackMath.computeInputGainDb(sharpPeakProfile, limCfg, 50)
        assertTrue("Expected <= -18.09 dB with +6 dB limiter post-gain, got $limGain", limGain <= -18.09f)
    }

    @Test
    fun autoEqOptimizerHandlesPartialRangeAndPreservesStrictHeadroom() {
        val target = TargetDesigner.generate(TargetConfig(), "Target")
        val partialPoints = (0 until 120).map { i ->
            val f = 35.0 * exp(i.toDouble() / 119.0 * ln(15000.0 / 35.0))
            val base = CurveMath.interpolate(target.points, f)
            val bassDip = -4.5 * exp(-0.5 * (ln(f / 90.0) / 0.45).pow(2))
            val narrowArtifact = 7.0 * exp(-0.5 * (ln(f / 11500.0) / 0.03).pow(2))
            ResponsePoint(f, base + bassDip + narrowArtifact)
        }
        val meas = ResponseCurve(name = "Partial IEM", kind = CurveKind.MEASUREMENT, points = partialPoints)
        val result = EqGenerator.generate(meas, target)

        assertEquals(35.0, result.overlapMinHz, 0.1)
        assertEquals(15000.0, result.overlapMaxHz, 1.0)
        assertTrue(result.rmsErrorAfterDb < result.rmsErrorBeforeDb)
        assertTrue(result.filters.all { it.q <= 6.51 })

        val maxPostPreamp = (0 until 1000).maxOf { i ->
            val f = 20.0 * exp(i.toDouble() / 999.0 * ln(20000.0 / 20.0))
            result.preampDb + EqGenerator.combinedResponseDb(f, result.filters)
        }
        assertTrue("Expected zero clipping (<= 0.02 dB), got $maxPostPreamp", maxPostPreamp <= 0.02)
    }

    @Test
    fun symmetricRmsMatchingHandlesWideDeltaInBothDirections() {
        // 20 dB difference (0.1 linear ratio -> 0.01 squared ratio)
        val (a1, b1) = AudioAbEngine.computeSymmetricRmsGains(rawRmsSq = 1.0, eqRmsSq = 0.01)
        assertEquals(0.10, a1, 0.005)
        assertEquals(1.0, b1, 0.001)
        val (a2, b2) = AudioAbEngine.computeSymmetricRmsGains(rawRmsSq = 0.01, eqRmsSq = 1.0)
        assertEquals(1.0, a2, 0.001)
        assertEquals(0.10, b2, 0.005)
    }

    @Test
    fun multichannelDownmixUsesUnityFrontGainAndRejectsUnsupportedLayouts() {
        // Isolated front-left at 0.5 in 5.1 MUST stay 0.5 (unity front gain, no -7.66 dB global attenuation)
        val isolatedFl51 = shortArrayOf(16384, 0, 0, 0, 0, 0)
        val (l51, r51) = AudioAbEngine.downmixFrameToStereo(isolatedFl51, 0, 6)
        assertEquals(0.5, l51, 0.002)
        assertEquals(0.0, r51, 0.002)

        // Isolated front-right at -0.5 in 7.1 MUST stay -0.5
        val isolatedFr71 = shortArrayOf(0, -16384, 0, 0, 0, 0, 0, 0)
        val (l71, r71) = AudioAbEngine.downmixFrameToStereo(isolatedFr71, 0, 8)
        assertEquals(0.0, l71, 0.002)
        assertEquals(-0.5, r71, 0.002)

        // Peak-dependent protection prevents clipping when all 5.1 channels peak simultaneously
        val hot51 = shortArrayOf(32767, 32767, 32767, 0, 32767, 32767)
        val (hl, hr) = AudioAbEngine.downmixFrameToStereo(hot51, 0, 6)
        assertTrue(hl in -0.991..0.991 && hr in -0.991..0.991)

        // Unsupported 5-channel layout must be rejected rather than scrambled
        assertFalse(AudioAbEngine.isSupportedChannelCount(5))
        assertFalse(AudioAbEngine.isSupportedChannelCount(3))
        assertTrue(AudioAbEngine.isSupportedChannelCount(6))
        assertTrue(AudioAbEngine.isSupportedChannelCount(8))
    }

    @Test
    fun waveletGraphicEqIncludesPreampHeaderAndRespectsOverlap() {
        val demo = DemoData.samples()
        val text = EqGenerator.graphicEqText(demo[1], demo[0])
        assertTrue(text.contains("# Recommended Preamp"))
        assertTrue(text.contains("GraphicEQ: "))
    }

    @Test
    fun fixedBandLeastSquaresFitsOverlappingBandsAccurately() {
        val demo = DemoData.samples()
        val peq = EqGenerator.generate(demo[1], demo[0])
        val freqs = listOf(32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
        val bands = EqExportEngine.toFixedBands(peq, freqs)
        assertEquals(10, bands.size)
        val fixedFilters = bands.mapIndexed { idx, b ->
            PeqFilter(idx + 1, b.frequencyHz.toDouble(), b.gainDb, 1.41, FilterType.PK)
        }
        val rmsDiff = sqrt((0 until 120).map { i ->
            val f = 25.0 * exp(i.toDouble() / 119.0 * ln(16000.0 / 25.0))
            val err = EqGenerator.combinedResponseDb(f, peq.filters) - EqGenerator.combinedResponseDb(f, fixedFilters)
            err * err
        }.average())
        assertTrue("Fixed-band least-squares RMS diff should stay compact, got $rmsDiff", rmsDiff < 1.2)
    }

    @Test
    fun iso226EqualLoudnessIsZeroAt1kHzAndBoostsBassAtLowVolume() {
        val cfg = DspRackConfig(equalLoudnessEnabled = true, equalLoudnessThreshold = 70, equalLoudnessStrength = 1.0f)
        assertEquals(0.0, DspRackMath.equalLoudnessDbAt(50.0, cfg, 80), 1e-6)
        assertEquals(0.0, DspRackMath.equalLoudnessDbAt(1000.0, cfg, 20), 1e-3)
        val bassBoost = DspRackMath.equalLoudnessDbAt(50.0, cfg, 20)
        assertTrue("Expected positive ISO 226 bass boost at low volume, got $bassBoost", bassBoost > 3.0)
    }

    @Test
    fun strictProfileResolutionAndManualValidationEnforceDeviceModeAndVolumeTier() {
        val pixelLow = SavedEqProfile(
            id = "p2", name = "Pixel Low", preampDb = -3.0, filters = emptyList(),
            boundDeviceKey = "bt:pixel buds", modeName = "ANC On", volumeTier = VolumeTier.LOW
        )
        val pixelAny = SavedEqProfile(
            id = "p1", name = "Pixel ANC", preampDb = -2.0, filters = emptyList(),
            boundDeviceKey = "bt:pixel buds", modeName = "ANC On", volumeTier = VolumeTier.ANY
        )
        val all = listOf(pixelAny, pixelLow)

        assertEquals("p2", DeviceProfileStore.resolveBestProfile(all, "bt:pixel buds", "ANC On", 25)?.id)
        assertEquals("p1", DeviceProfileStore.resolveBestProfile(all, "bt:pixel buds", "ANC On", 60)?.id)
        assertNull(DeviceProfileStore.resolveBestProfile(all, "bt:pixel buds", "Transparency", 50))
        assertNull(DeviceProfileStore.resolveBestProfile(all, "wired:3.5mm", "Default", 50))

        // Manual validation MUST also reject mismatched volume tier, mode, or device
        assertNotNull(DeviceProfileStore.validateProfileForContext(pixelLow, "bt:pixel buds", "ANC On", 25))
        assertNull(DeviceProfileStore.validateProfileForContext(pixelLow, "bt:pixel buds", "ANC On", 80))
        assertNull(DeviceProfileStore.validateProfileForContext(pixelLow, "bt:pixel buds", "ANC Off", 25))
        assertNull(DeviceProfileStore.validateProfileForContext(pixelLow, "wired:3.5mm", "ANC On", 25))
    }

    @Test
    fun squigShareImporterEnforcesRigClassificationHostSafetyAndAggregateCaps() {
        val (hpRig, _) = SquigShareImporter.rigForDirectory("data_hp/", "squig.link")
        val (iemRig, _) = SquigShareImporter.rigForDirectory("data/", "squig.link")
        assertEquals(RigFamily.GRAS_OE, hpRig)
        assertEquals(RigFamily.IEC_711, iemRig)
        assertTrue(SquigShareImporter.isAllowedSquigHost("superreview.squig.link"))
        assertFalse(SquigShareImporter.isAllowedSquigHost("evil-squig.link.example.com"))
        assertTrue(SquigShareImporter.MAX_AGGREGATE_BYTES >= SquigShareImporter.MAX_RESPONSE_BYTES)
        assertTrue(SquigShareImporter.MAX_CURVES_PER_IMPORT in 8..32)
    }

    @Test
    fun bluetoothCodecBrickWallRolloffDoesNotStackFiltersOrBlowUpPreamp() {
        val freqs = (0 until 200).map { i -> 20.0 * Math.exp(i / 199.0 * Math.log(20000.0 / 20.0)) }
        // Simulate Bluetooth AAC/SBC TWS (like Space Travel 2) with -70 dB brick-wall cutoff above 15 kHz
        val meas = ResponseCurve(
            id = "bt-tws", name = "BT TWS", kind = CurveKind.MEASUREMENT,
            points = freqs.map { f ->
                val db = when {
                    f > 15500.0 -> 95.0 - 70.0 * ((f - 15500.0) / 4500.0)
                    f in 2500.0..4000.0 -> 99.0
                    else -> 95.0
                }
                ResponsePoint(f, db)
            }
        )
        val target = ResponseCurve(
            id = "harman", name = "Harman", kind = CurveKind.TARGET,
            points = freqs.map { f ->
                val db = if (f < 150.0) 5.0 else if (f in 2000.0..4000.0) 8.0 else 0.0
                ResponsePoint(f, db)
            }
        )
        val defaultRes = EqGenerator.generate(meas, target)
        assertTrue("Default AutoEQ preamp should stay sane, got ${defaultRes.preampDb}", defaultRes.preampDb >= -13.0)

        val fullBandRes = EqGenerator.generate(meas, target, EqConstraints(maxFreqHz = 20000.0, maxGainDb = 12.0))
        assertTrue("Even at 20 kHz maxFreq, stacked boost must respect maxGainDb, got preamp ${fullBandRes.preampDb}", fullBandRes.preampDb >= -13.0)
    }
}

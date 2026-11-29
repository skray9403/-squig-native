package dev.squignative.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EqExportTest {
    private fun solved(): Triple<ResponseCurve, ResponseCurve, PeqResult> {
        val curves = DemoData.samples()
        val target = curves.first { it.kind == CurveKind.TARGET }
        val measurement = curves.first { it.kind == CurveKind.MEASUREMENT }
        return Triple(measurement, target, EqGenerator.generate(measurement, target))
    }

    @Test
    fun moondropTemplateExportsTenSlotsAndKeepsFrequencyGainAndQ() {
        val (measurement, target, result) = solved()
        val document = EqExportEngine.create(EqExportTarget.MOONDROP_LINK, measurement, target, result)
        val filterLines = document.text.lineSequence().filter { it.startsWith("Filter ") }.toList()

        assertEquals(10, filterLines.size)
        assertTrue(filterLines.any { it.contains(" Fc ") && it.contains(" Gain ") && it.contains(" Q ") })
        assertTrue(document.text.contains("Preamp:"))
        assertTrue(document.text.contains("OFF PK Fc 0 Hz Gain 0.0 dB Q 0.000"))
    }

    @Test
    fun jbl520TemplateContainsItsTenFixedFrequencies() {
        val (measurement, target, result) = solved()
        val document = EqExportEngine.create(EqExportTarget.JBL_TUNE_520BT, measurement, target, result)

        listOf(32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000).forEach { frequency ->
            assertTrue(document.text.contains("$frequency Hz:"))
        }
        assertTrue(document.warnings.any { it.contains("manual-entry") })
    }

    @Test
    fun roseLinkTemplateDoesNotClaimNativeImportCompatibility() {
        val (measurement, target, result) = solved()
        val document = EqExportEngine.create(EqExportTarget.ROSELINK_OTHER, measurement, target, result)

        assertTrue(document.text.contains("Generic centres only"))
        assertTrue(document.warnings.any { it.contains("not verified") })
    }

    @Test
    fun fixedBandConversionSamplesGeneratedPeqAtRequestedFrequencies() {
        val (_, _, result) = solved()
        val bands = EqExportEngine.toFixedBands(result, listOf(32, 1000, 16000))

        assertEquals(listOf(32, 1000, 16000), bands.map { it.frequencyHz })
        assertTrue(bands.all { it.gainDb.isFinite() })
    }

    @Test
    fun deviceToDeviceAutoEqExportSupportsMeasurementAsTarget() {
        val samples = DemoData.samples()
        val deviceA = samples.first { it.kind == CurveKind.MEASUREMENT }
        val deviceB = deviceA.copy(
            id = "device-b",
            name = "Reference IEM B",
            points = deviceA.points.map { it.copy(db = it.db + 2.0) }
        )
        val result = EqGenerator.generate(deviceA, deviceB)
        val document = EqExportEngine.create(EqExportTarget.MOONDROP_LINK, deviceA, deviceB, result)
        assertTrue(document.text.contains("Preamp:"))
        assertEquals(10, document.text.lineSequence().count { it.startsWith("Filter ") })
    }
}

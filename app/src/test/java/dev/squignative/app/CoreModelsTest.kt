package dev.squignative.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.ln

class CoreModelsTest {
    @Test
    fun parserReadsWhitespaceAndCommaSeparatedCurves() {
        val parsed = ResponseParser.parse(
            "# response\n20 1.0\n100, 2.5\n1000; -1.0\n"
        )
        assertEquals(3, parsed.size)
        assertEquals(2.5, CurveMath.interpolate(parsed, 100.0), 0.0001)
    }

    @Test
    fun normalizeAt500HzZeroesReferencePoint() {
        val curve = listOf(
            ResponsePoint(100.0, 62.0),
            ResponsePoint(500.0, 65.5),
            ResponsePoint(2000.0, 71.0)
        )
        val norm = CurveMath.normalizeAt(curve, 500.0)
        assertEquals(0.0, CurveMath.interpolate(norm, 500.0), 1e-6)
        assertEquals(-3.5, CurveMath.interpolate(norm, 100.0), 1e-6)
    }

    @Test
    fun generatedTargetIsSortedAndCoversAudibleBand() {
        val target = TargetDesigner.generate(TargetConfig())
        assertEquals(240, target.points.size)
        assertEquals(20.0, target.points.first().frequencyHz, 0.0001)
        assertEquals(20000.0, target.points.last().frequencyHz, 0.01)
        assertTrue(target.points.zipWithNext().all { it.first.frequencyHz < it.second.frequencyHz })
    }

    @Test
    fun biquadEqReducesRmsErrorAndPreventsClipping() {
        val demo = DemoData.samples()
        val target = demo[0]
        val measurement = demo[1]
        val peq = EqGenerator.generate(measurement, target)
        assertTrue(peq.filters.isNotEmpty())
        assertTrue(peq.rmsErrorAfterDb < peq.rmsErrorBeforeDb)
        assertTrue(peq.preampDb <= 0.0)
        val maxPostPreampDb = (0 until 240).maxOf { i ->
            val f = 20.0 * exp(i.toDouble() / 239.0 * ln(20000.0 / 20.0))
            peq.preampDb + EqGenerator.combinedResponseDb(f, peq.filters)
        }
        assertTrue("Expected combined EQ + preamp <= 0.05 dB, got $maxPostPreampDb", maxPostPreampDb <= 0.05)
    }

    @Test
    fun graphicEqContains127Bands() {
        val demo = DemoData.samples()
        val text = EqGenerator.graphicEqText(demo.last(), demo.first())
        assertTrue(text.lineSequence().any { it.startsWith("GraphicEQ: ") })
        assertEquals(127, text.substringAfter("GraphicEQ: ").split(";").size)
    }
}

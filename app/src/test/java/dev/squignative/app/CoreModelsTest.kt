package dev.squignative.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun generatedTargetIsSortedAndCoversAudibleBand() {
        val target = TargetDesigner.generate(TargetConfig())
        assertEquals(240, target.points.size)
        assertEquals(20.0, target.points.first().frequencyHz, 0.0001)
        assertEquals(20000.0, target.points.last().frequencyHz, 0.01)
        assertTrue(target.points.zipWithNext().all { it.first.frequencyHz < it.second.frequencyHz })
    }

    @Test
    fun graphicEqContains127Bands() {
        val demo = DemoData.samples()
        val text = EqGenerator.graphicEqText(demo.last(), demo.first())
        assertTrue(text.lineSequence().any { it.startsWith("GraphicEQ: ") })
        assertEquals(127, text.substringAfter("GraphicEQ: ").split(";").size)
    }
}

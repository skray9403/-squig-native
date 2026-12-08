package dev.squignative.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogSearchAndExportTest {

    @Test
    fun flexibleSearchMatchesTransposedAlphanumericAndTypos() {
        assertNotNull(CatalogSearchMatcher.scoreMatch("bt520", "JBL Tune 520BT"))
        assertNotNull(CatalogSearchMatcher.scoreMatch("520BT", "JBL Tune 520BT"))
        assertNotNull(CatalogSearchMatcher.scoreMatch("jbl 520", "JBL Tune 520BT"))
        assertNotNull(CatalogSearchMatcher.scoreMatch("hd650", "Sennheiser HD 650"))
        assertNotNull(CatalogSearchMatcher.scoreMatch("wh1000xm5", "Sony WH-1000XM5"))
        assertNotNull(CatalogSearchMatcher.scoreMatch("mondrop space2", "Moondrop Space Travel 2"))
        assertNull(CatalogSearchMatcher.scoreMatch("airpods", "JBL Tune 520BT"))

        val exactScore = CatalogSearchMatcher.scoreMatch("520bt", "JBL Tune 520BT")!!
        val splitScore = CatalogSearchMatcher.scoreMatch("bt520", "JBL Tune 520BT")!!
        assertTrue("Exact substring should rank <= transposed tokens", exactScore <= splitScore)
    }

    @Test
    fun spaceTravelLinkApoMatchesHardwareParserAndFiveBandLimit() {
        val filters = (1..8).map { i ->
            PeqFilter(
                index = i,
                frequencyHz = 60.0 * i * i,
                gainDb = if (i % 2 == 0) 3.5 else -2.5,
                q = 1.41,
                type = if (i == 1) FilterType.LSC else FilterType.PK
            )
        }
        val result = PeqResult(
            filters = filters,
            preampDb = -4.0,
            rmsErrorBeforeDb = 3.2,
            rmsErrorAfterDb = 0.6
        )

        val apo = EqExportEngine.toSpaceTravelLinkApo(result)
        val filterRegex = Regex(
            """Filter\s+\d+:\s+ON\s+(PK|LSC|LSQ|LS|HSC|HSQ|HS)\s+Fc\s+(\d+(?:\.\d+)?)\s*Hz\s+Gain\s+([+-]?\d+(?:\.\d+)?)\s*dB\s+Q\s+(\d+(?:\.\d+)?)""",
            RegexOption.IGNORE_CASE
        )
        val preampRegex = Regex("""Preamp:\s*([+-]?\d+(?:\.\d+)?)\s*dB""", RegexOption.IGNORE_CASE)

        assertTrue("Preamp line must match Space Travel Link regex", preampRegex.containsMatchIn(apo))
        val matches = filterRegex.findAll(apo).toList()
        assertEquals("Hardware PEQ must cap at 5 bands", 5, matches.size)
        for (m in matches) {
            val freq = m.groupValues[2].toDouble()
            val gain = m.groupValues[3].toDouble()
            val q = m.groupValues[4].toDouble()
            assertTrue(freq in 20.0..20_000.0)
            assertTrue(gain in -12.0..12.0)
            assertTrue(q in 0.1..12.0)
        }
    }

    @Test
    fun catalogIncludesExpandedAutoEqSources() {
        val ids = SquigCatalogSources.defaultBrowsableIds.toSet()
        assertTrue(ids.size >= 35)
        assertTrue("rtings-5128-hp" in ids)
        assertTrue("rtings-5128-iem" in ids)
        assertTrue("rtings-hms-iem" in ids)
        assertTrue("filk-hp" in ids)
        assertTrue("headphone-com-hp" in ids)
    }

    @Test
    fun sameRigPairMatcherFindsSharedRigPairsAndPrioritizesSameDatabase() {
        val db5128 = SquigCatalogSources.byId("rtings-5128-hp")!!
        val dbHms = SquigCatalogSources.byId("rtings-hms-hp")!!
        val db711 = SquigCatalogSources.byId("super-review")!!

        val catalog = listOf(
            db5128 to listOf(
                SquigCatalogEntry("", "JBL Tune 520BT", "JBL Tune 520BT.csv", db5128.id),
                SquigCatalogEntry("", "Sennheiser HD 600", "Sennheiser HD 600.csv", db5128.id)
            ),
            dbHms to listOf(
                SquigCatalogEntry("", "Sennheiser HD 600", "Sennheiser HD 600.csv", dbHms.id)
            ),
            db711 to listOf(
                SquigCatalogEntry("Moondrop", "Space Travel 2", "Space Travel 2", db711.id)
            )
        )

        val matched = SquigCatalogRepository.pairSameRigCandidates(
            sourceQueryRaw = "JBL Tune 520BT",
            targetQueryRaw = "Sennheiser HD 600",
            sourceRig = RigFamily.BK_5128,
            targetRig = RigFamily.HMS_II_3,
            catalogBySource = catalog
        )
        assertEquals(1, matched.pairs.size)
        assertEquals(RigFamily.BK_5128, matched.pairs.first().rigFamily)
        assertTrue(matched.pairs.first().sameDatabase)

        val unmatched = SquigCatalogRepository.pairSameRigCandidates(
            sourceQueryRaw = "JBL Tune 520BT",
            targetQueryRaw = "Moondrop Space Travel 2",
            sourceRig = RigFamily.BK_5128,
            targetRig = RigFamily.IEC_711,
            catalogBySource = catalog
        )
        assertTrue(unmatched.pairs.isEmpty())
    }
}

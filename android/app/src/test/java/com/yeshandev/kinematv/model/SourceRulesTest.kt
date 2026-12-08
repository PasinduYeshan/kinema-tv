package com.yeshandev.kinematv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceRulesTest {
    @Test
    fun cinemaCopiesAreRecognised() {
        listOf(
            "Torrentio\nCAM Mutiny.2026.CAM.x264",
            "Torrentio\nSCR Mutiny 2026 1080p",
            "Mutiny.2026.HDTS.x264-NoGroup",
            "Mutiny 2026 TeleSync 720p",
            "Mutiny (2026) [HDCAM] [Dual]",
            "Mutiny.2026.TC.1080p",
            "Mutiny 2026 DVDSCR",
        ).forEach { assertTrue(it, SourceRules.isCinemaCopy(it)) }
    }

    @Test
    fun wordsThatOnlyContainTheMarksAreNot() {
        listOf(
            "Torrentio\n1080p Mutiny.2026.1080p.WEBRip.x265",
            "Scream.2022.2160p.WEB-DL",
            "Mutiny.2026.DTS-HD.MA.5.1.BluRay",
            "The Camera Man 2026 720p",
        ).forEach { assertFalse(it, SourceRules.isCinemaCopy(it)) }
    }

    @Test
    fun theSameReleaseUnderAnotherHashHasTheSameKey() {
        val a = SourceRules.releaseKey("Mutiny.2026.1080p.WEB-DL\n👤 40 💾 1.6 GB", 1_610_000_000)
        val b = SourceRules.releaseKey("Mutiny 2026 1080p WEB DL", 1_630_000_000)
        assertEquals(a, b)
        assertNotEquals(a, SourceRules.releaseKey("Mutiny 2026 1080p WEB DL", 2_400_000_000))
        assertNotEquals(a, SourceRules.releaseKey("Mutiny 2026 720p WEB DL", 1_610_000_000))
    }

    @Test
    fun theFilmsOwnAudioComesBeforeYours() {
        assertEquals(0, SourceRules.audioGroup(listOf("FR"), "fr", "en"))
        assertEquals(0, SourceRules.audioGroup(listOf("EN", "FR"), "fr", "en"))
        assertEquals(1, SourceRules.audioGroup(emptyList(), "fr", "en"))
        assertEquals(2, SourceRules.audioGroup(listOf("ES"), "fr", "en"))
        // An English film: a release naming no language is English.
        assertEquals(0, SourceRules.audioGroup(emptyList(), "en", "en"))
        assertEquals(2, SourceRules.audioGroup(listOf("ES"), "en", null))
        assertEquals(2, SourceRules.audioGroup(listOf("ES"), null, null))
    }

    @Test
    fun shortListKeepsTheTopFewOfEachQualityInOrder() {
        data class S(val q: String, val seeders: Int?)
        val ordered = listOf(
            S("4K", 10), S("4K", 9), S("4K", 1), S("4K", 8), S("4K", 7), S("4K", 6),
            S("1080p", null), S("1080p", 3),
        )
        val short = SourceRules.shortList(ordered, { it.q }, { it.seeders }, perQuality = 3)
        assertEquals(
            listOf(S("4K", 10), S("4K", 9), S("4K", 8), S("1080p", null), S("1080p", 3)),
            short,
        )
    }

    @Test
    fun countryGivesTheMainLanguage() {
        assertEquals("fr", SourceRules.countryLanguage("France, Belgium"))
        assertEquals("en", SourceRules.countryLanguage("United States"))
        assertNull(SourceRules.countryLanguage("India"))
        assertNull(SourceRules.countryLanguage(null))
    }

    @Test
    fun aReleaseThatNamesNoLanguageIsEnglish() {
        assertEquals(setOf("EN"), SourceRules.audioLanguages(emptyList()))
        assertEquals(setOf("HI", "EN"), SourceRules.audioLanguages(listOf("hi", "EN")))
    }

    @Test
    fun audioChoicesPutTheOwnLanguageThenYoursThenTheMostCommon() {
        val releases = listOf(setOf("EN"), setOf("EN", "IT"), setOf("HI"), setOf("ES"), setOf("ES"), setOf("JA"))
        assertEquals(listOf("JA", "HI", "EN", "ES", "IT"), SourceRules.audioChoices(releases, "ja", "hi"))
        // A language no release has is not offered.
        assertEquals(listOf("EN", "ES", "IT", "HI", "JA"), SourceRules.audioChoices(releases, "ko", "en"))
    }

    @Test
    fun dtsAndTrueHdAreNotForTheBuiltInPlayer() {
        assertTrue(SourceRules.builtInAudio("DDP 5.1 Movie.2015.1080p.WEB-DL.DDP5.1.x264"))
        assertFalse(SourceRules.builtInAudio("TrueHD 7.1"))
        assertFalse(SourceRules.builtInAudio("Atmos Movie.2015.2160p.Remux.TrueHD.7.1.Atmos"))
        assertFalse(SourceRules.builtInAudio("Movie 2015 1080p BluRay DTS-HD MA 5.1"))
        // Only the codec as a word of its own.
        assertTrue(SourceRules.builtInAudio("Movie.2015.1080p.WEB.MIDTSEASON"))
    }

    @Test
    fun aQualityLimitKeepsThatQualityAndBelow() {
        assertTrue(SourceRules.withinQuality("1080p", "1080p"))
        assertTrue(SourceRules.withinQuality("720p", "1080p"))
        assertFalse(SourceRules.withinQuality("2160p", "1080p"))
        assertTrue(SourceRules.withinQuality("2160p", "2160p"))
        // No limit, or a release that doesn't say its resolution.
        assertTrue(SourceRules.withinQuality("2160p", null))
        assertTrue(SourceRules.withinQuality(null, "1080p"))
    }

    // A source as the fallback rule sees it: name (release), resolution rank, whether the built-in player plays it.
    private data class Src(val name: String, val rank: Int, val plays: Boolean = true)

    private fun next(list: List<Src>, failed: Src, skip: (Src) -> Boolean = { false }) =
        SourceRules.fallbacks(list, failed, { it.rank }, { it.plays }, { it.name }, skip).map { it.name }

    @Test
    fun fallbacksTrySameQualityThenLowerThenHigher() {
        val list = listOf(Src("4k", 4), Src("a", 3), Src("b", 3), Src("c", 3), Src("hd", 2), Src("sd", 1))
        assertEquals(listOf("b", "c"), next(list, list[1]))
        val alone = listOf(Src("4k", 4), Src("a", 3), Src("hd", 2), Src("sd", 1))
        assertEquals(listOf("hd", "sd"), next(alone, alone[1]))
        val top = listOf(Src("4k", 4), Src("a", 3))
        assertEquals(listOf("4k"), next(top, top[1]))
    }

    @Test
    fun fallbacksPreferPlayableAndSkipTriedAndSameRelease() {
        val list = listOf(Src("a", 3), Src("dts", 3, plays = false), Src("b", 3), Src("a", 3), Src("c", 3))
        // The same release under another hash isn't tried again; DTS waits behind playable ones.
        assertEquals(listOf("b", "c"), next(list, list[0]))
        assertEquals(listOf("c", "dts"), next(list, list[0], skip = { it.name == "b" }))
        assertEquals(emptyList<String>(), next(listOf(Src("a", 3)), Src("a", 3)))
    }
}

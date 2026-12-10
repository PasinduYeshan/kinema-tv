package com.yeshandev.kinematv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** kinema-core's own tests for tracks, carry-over, subtitle languages, search and admission, plus the bridge's. */
class MediaRulesTest {
    private fun track(
        id: Long,
        role: Role = Role.SUBTITLE,
        lang: String? = null,
        selected: Boolean = false,
        title: String? = null,
        codec: String? = null,
        channels: UInt? = null,
        external: Boolean = false,
        forced: Boolean = false,
        hearingImpaired: Boolean = false,
        source: String? = null,
    ) = Track(id, role, title, lang, codec, channels, selected, external, forced, hearingImpaired, source)

    private fun sub(id: Long, title: String?, lang: String?) = track(id, title = title, lang = lang)

    private fun label(primary: String, detail: String?) = TrackLabel(primary, detail)

    // ---- tracks.rs ----

    @Test
    fun languageNamesCoverAlpha2Alpha3RegionsScriptsAndUnknowns() {
        assertEquals("English", languageName("en"))
        assertEquals("English", languageName("ENG"))
        assertEquals("English (India)", languageName("en-IN"))
        assertEquals("English (US)", languageName("en_us"))
        assertEquals("Spanish (Latin America)", languageName("es-419"))
        assertEquals("Portuguese (Brazil)", languageName("pt-BR"))
        assertEquals("Chinese (Traditional)", languageName("zh-Hant"))
        assertEquals("French", languageName("fre"))
        assertEquals("French", languageName("fra"))
        assertEquals("Tamil", languageName("tam"))
        assertEquals("English (ZZ)", languageName("en-ZZ"))
        assertEquals("QAA", languageName("qaa"))
        for (none in listOf("", " ", "und", "mul", "zxx")) assertNull(none, languageName(none))
    }

    @Test
    fun watermarksAndRepeatedLanguagesAreNotTitles() {
        for (junk in listOf(
            "www.1TamilMV.style", "[www.example.org]", "YTS.MX", "site.com",
            "https://example.test/subs", "English", "ENG",
        )) {
            assertFalse(junk, meaningfulTitle(junk, "eng", "English"))
        }
        for (kept in listOf("Commentary", "Signs & Songs", "S.H.I.E.L.D", "Dr. Who notes", "Director's cut")) {
            assertTrue(kept, meaningfulTitle(kept, "eng", "English"))
        }
    }

    @Test
    fun subtitleRowsLeadWithLanguageAndShowSource() {
        val watermark = sub(1, "www.1TamilMV.style", "en-IN")
        val file = sub(2, "Immortal 2026 720p 10bit DS4K AMZN WEBRip TAM-HIN AAC5.1 x26.srt", null)
            .copy(external = true, codec = "subrip")
        val taggedFile = sub(3, "Movie.en.ass", "en").copy(external = true, codec = "ass")
        val commentary = sub(4, "Commentary", "eng")
            .copy(forced = true, hearingImpaired = true, codec = "hdmv_pgs_subtitle")
        assertEquals(
            listOf(
                label("English (India)", "Built-in"),
                label("Immortal 2026 720p 10bit DS4K AMZN…", "File · SRT"),
                label("English", "File · ASS"),
                label("English · Commentary · Forced · SDH", "Built-in"),
                label("Track 9", "Built-in"),
            ),
            labelTracks(Role.SUBTITLE, listOf(watermark, file, taggedFile, commentary, sub(9, null, null)), null),
        )
    }

    @Test
    fun downloadedSubtitlesNameTheirSourceNotTheFile() {
        fun online(source: String?) =
            sub(5, "The.Outsider.S01E04.1080p.WEB-DL.x264-GRP", "en").copy(external = true, codec = "subrip", source = source)
        val names = MediaNames("The Outsider", null)
        fun detail(source: String?) = trackLabel(Role.SUBTITLE, online(source), names)
        assertEquals(label("English · 1080p WEB-DL x264-GRP", "OpenSubtitles · SRT"), detail("OpenSubtitles"))
        assertEquals(label("English · 1080p WEB-DL x264-GRP", "File · SRT"), detail(null))
        // The source only describes external tracks; a blank one reads "File".
        val embedded = sub(1, null, "en").copy(source = "OpenSubtitles")
        assertEquals("Built-in", trackLabel(Role.SUBTITLE, embedded, null).detail)
        val blank = sub(2, null, "en").copy(source = "  ", external = true)
        assertEquals("File", trackLabel(Role.SUBTITLE, blank, null).detail)
    }

    @Test
    fun identicalRowsAreNumberedInOrder() {
        val sdh = sub(3, null, "en").copy(hearingImpaired = true)
        val labels = labelTracks(
            Role.SUBTITLE,
            listOf(sub(1, null, "en"), sub(2, "www.x.site", "eng"), sdh, sdh, sub(5, null, "fr")),
            null,
        )
        assertEquals(
            listOf("English 1", "English 2", "English 1 · SDH", "English 2 · SDH", "French"),
            labels.map { it.primary },
        )
    }

    @Test
    fun releaseDetailsDropThePlayingTitleYearAndEpisode() {
        val movie = MediaNames("Immortal", null)
        assertEquals(
            "720p 10bit DS4K AMZN WEBRip TAM-HIN AAC5.1 x26",
            releaseDetails("Immortal 2026 720p 10bit DS4K AMZN WEBRip TAM-HIN AAC5.1 x26", movie, null),
        )
        assertEquals(
            "1080p WEB-DL DDP5.1 H.264",
            releaseDetails("immortal.(2026).1080p.WEB-DL.DDP5.1.H.264.en", movie, "en"),
        )
        assertEquals("720p 10bit", releaseDetails("Immortal_2026_720p.10bit", movie, null))
        val episode = MediaNames("The Outsider", "Que Viene el Coco")
        for (stem in listOf(
            "The.Outsider.S01E04.Que.Viene.el.Coco.1080p.AMZN",
            "the outsider - s01.e04 - 1080p AMZN",
            "The Outsider 1x04 1080p.AMZN",
            "The.Outsider.2020.S01E04E05.1080p.AMZN",
        )) {
            assertEquals(stem, "1080p AMZN", releaseDetails(stem, episode, null))
        }
        // Names with punctuation match their dotted file-name form.
        val marvel = MediaNames("Spider-Man: No Way Home", null)
        assertEquals("2160p", releaseDetails("Spider.Man.No.Way.Home.2021.2160p", marvel, null))
        // No match, a partial word, or nothing left: keep the original name.
        for (stem in listOf("Outsider.S01E04.1080p", "Immortals.2011.720p", "Immortal.2026", "Immortal.2026.en")) {
            assertNull(stem, releaseDetails(stem, movie, "en"))
        }
        assertNull(releaseDetails("The.Outsider.S01E04", episode, null))
    }

    @Test
    fun addedFilesShowReleaseDetailsAfterTheLanguage() {
        val names = MediaNames("Immortal", null)
        fun file(id: Long, name: String, lang: String?) = sub(id, name, lang).copy(external = true, codec = "subrip")
        val labels = labelTracks(
            Role.SUBTITLE,
            listOf(
                file(1, "Immortal 2026 720p 10bit DS4K AMZN WEBRip TAM-HIN AAC5.1 x26.srt", null),
                file(2, "Immortal.2026.1080p.WEB-DL.en.srt", "en"),
                file(3, "Immortal.2026.en.srt", "en"),
                file(4, "Unrelated.Release.srt", null),
                sub(5, "www.x.site", "en"),
            ),
            names,
        )
        assertEquals(
            listOf(
                "720p 10bit DS4K AMZN WEBRip TAM-HIN…",
                "English · 1080p WEB-DL",
                "English 1",
                "Unrelated Release",
                "English 2",
            ),
            labels.map { it.primary },
        )
    }

    @Test
    fun audioRowsShowLayoutAndCodec() {
        val surround = sub(1, "Tamil", "tam").copy(channels = 6u, codec = "eac3")
        val stereo = sub(2, "Stereo", "en").copy(channels = 2u, codec = "aac")
        val odd = sub(3, null, null).copy(channels = 3u, codec = "weird")
        assertEquals(
            listOf(
                label("Tamil · 5.1", "E-AC-3"),
                label("English · Stereo", "AAC"),
                label("Track 3", null),
            ),
            labelTracks(Role.AUDIO, listOf(surround, stereo, odd), null),
        )
    }

    // ---- tracks/carryover.rs ----

    private fun carried(id: Long, role: Role, lang: String?, selected: Boolean) =
        track(id, role = role, lang = lang, selected = selected)

    @Test
    fun languageIsMatchedAcrossCodesNotIds() {
        val carry = TrackCarry.capture(
            listOf(carried(1, Role.AUDIO, "jpn", true), carried(2, Role.SUBTITLE, "en", true)),
        )
        // New IDs, a 3-letter code and a regional variant for the same languages.
        val after = listOf(
            carried(7, Role.AUDIO, "eng", false),
            carried(8, Role.AUDIO, "ja", false),
            carried(9, Role.SUBTITLE, "fr", false),
            carried(10, Role.SUBTITLE, "eng", false),
        )
        assertEquals(TrackPlan(audio = 8, subtitle = 10), carry.plan(after))
        assertEquals(3L, carry.plan(listOf(carried(3, Role.SUBTITLE, "en-US", false))).subtitle)
    }

    @Test
    fun flagsMustAgree() {
        val carry = TrackCarry.capture(listOf(carried(2, Role.SUBTITLE, "en", true).copy(forced = true)))
        var full = carried(5, Role.SUBTITLE, "en", false)
        val signs = carried(6, Role.SUBTITLE, "en", false).copy(forced = true)
        // A full English track is not a forced one.
        assertNull(carry.plan(listOf(full)).subtitle)
        assertEquals(6L, carry.plan(listOf(full, signs)).subtitle)
        // SDH is its own flag.
        full = full.copy(hearingImpaired = true)
        assertNull(carry.plan(listOf(full)).subtitle)

        val sdhCarry = TrackCarry.capture(listOf(carried(2, Role.SUBTITLE, "en", true).copy(hearingImpaired = true)))
        val plain = carried(5, Role.SUBTITLE, "en", false)
        val hearing = carried(6, Role.SUBTITLE, "en", false).copy(hearingImpaired = true)
        assertEquals(6L, sdhCarry.plan(listOf(plain, hearing)).subtitle)
    }

    @Test
    fun noMatchLeavesTheDefault() {
        val carry = TrackCarry.capture(
            listOf(carried(1, Role.AUDIO, "ja", true), carried(2, Role.SUBTITLE, "de", true)),
        )
        val after = listOf(carried(1, Role.AUDIO, "en", true), carried(2, Role.SUBTITLE, "en", true))
        assertEquals(TrackPlan(null, null), carry.plan(after))
        assertEquals(TrackPlan(null, null), carry.plan(emptyList()))
    }

    @Test
    fun alreadySelectedMatchNeedsNoCommand() {
        val carry = TrackCarry.capture(listOf(carried(1, Role.AUDIO, "en", true)))
        assertEquals(TrackPlan(null, null), carry.plan(listOf(carried(4, Role.AUDIO, "en", true))))
    }

    @Test
    fun languagelessExternalAndUnselectedTracksAreNotCarried() {
        val sidecar = carried(3, Role.SUBTITLE, "en", true).copy(external = true)
        assertTrue(
            TrackCarry.capture(
                listOf(
                    carried(1, Role.AUDIO, null, true),
                    carried(2, Role.SUBTITLE, "und", true),
                    sidecar,
                    carried(4, Role.SUBTITLE, "en", false),
                ),
            ).isEmpty,
        )
    }

    @Test
    fun titleAndPositionNeverDecide() {
        // Only the language and flags are inputs: a track carries no title here.
        val carry = TrackCarry.capture(listOf(carried(1, Role.SUBTITLE, "en", true)))
        assertEquals(9L, carry.plan(listOf(carried(9, Role.SUBTITLE, "en", false))).subtitle)
    }

    // ---- subtitle_languages.rs ----

    @Test
    fun defaultIsEnglish() {
        assertEquals(listOf("en"), SubtitleLanguages.DEFAULT.codes)
    }

    @Test
    fun normalizesCaseAliasesAndRegionTags() {
        for ((input, code) in listOf(
            "EN" to "en", " eng " to "en", "fre" to "fr", "FRA" to "fr",
            "ger" to "de", "pt-BR" to "pt", "zh_TW" to "zh", "fil" to "tl",
        )) {
            assertEquals(input, code, normalizeLanguageCode(input))
        }
    }

    @Test
    fun rejectsUnknownAndEmpty() {
        for (input in listOf("", "xx", "und", "english", "e", "-en")) assertNull(input, normalizeLanguageCode(input))
        assertEquals(SubtitleLanguages.Rejected.UNKNOWN, SubtitleLanguages.of(listOf("en", "zz")))
        assertEquals(SubtitleLanguages.Rejected.EMPTY, SubtitleLanguages.of(emptyList()))
    }

    @Test
    fun dedupesPreservingFirstOccurrenceOrder() {
        assertEquals(
            SubtitleLanguages.Valid(listOf("fr", "en", "de")),
            SubtitleLanguages.of(listOf("fr", "EN", "eng", "fre", "de")),
        )
    }

    @Test
    fun tableIsConsistentAndNamed() {
        val seen = mutableSetOf<String>()
        for ((code, aliases) in SUBTITLE_LANGUAGES) {
            assertEquals(2, code.length)
            assertTrue("$code listed twice", seen.add(code))
            for (alias in aliases) {
                assertEquals(3, alias.length)
                assertTrue("$alias reused", seen.add(alias))
            }
            // Every offered language has a real name, not the capitalized code.
            assertNotEquals(code, code.uppercase(), languageDisplayName(code))
        }
        assertEquals("English", languageDisplayName("en"))
        assertEquals("Portuguese", languageDisplayName("pt"))
        assertTrue(commonLanguages().size >= 50)
    }

    // ---- subtitle_search.rs ----

    private fun result(id: ULong, language: String) = Subtitle(
        fileId = id, language = language, release = "", fileName = null, downloadCount = 0u,
        hearingImpaired = false, foreignPartsOnly = false, aiTranslated = false, machineTranslated = false,
        fromTrusted = false, moviehashMatch = false, format = null,
    )

    private fun ids(results: List<Subtitle>) = results.map { it.fileId.toLong() }

    @Test
    fun imdbConversionStripsPrefixAndZeros() {
        assertEquals(
            SubtitleSearchTarget(133093u, null, null),
            subtitleSearchTarget(PlaybackTarget.Movie("tt0133093")),
        )
        assertEquals(
            SubtitleSearchTarget(903747u, 2u, 5u),
            subtitleSearchTarget(PlaybackTarget.EpisodeOf("tt0903747", 2u, 5u)),
        )
    }

    @Test
    fun imdbConversionRejectsZeroAndOverflow() {
        for (id in listOf("tt0000000", "tt99999999999")) {
            assertNull(id, subtitleSearchTarget(PlaybackTarget.Movie(id)))
        }
    }

    @Test
    fun rankingOrdersLanguageThenQuality() {
        val hash = result(1u, "en").copy(moviehashMatch = true)
        val popular = result(2u, "en").copy(downloadCount = 900u)
        val trusted = result(3u, "en").copy(fromTrusted = true)
        val ai = result(4u, "en").copy(aiTranslated = true, moviehashMatch = false, downloadCount = 10_000u)
        val fr = result(5u, "fr")
        val de = result(6u, "de")
        val ranked = rankSubtitles(listOf(de, ai, popular, fr, trusted, hash), listOf("fr", "en"))
        assertEquals(listOf(5L, 1L, 3L, 2L, 4L, 6L), ids(ranked))
    }

    @Test
    fun rankingIsStableAndDropsMachineTranslations() {
        val machine = result(9u, "en").copy(machineTranslated = true)
        val ranked = rankSubtitles(listOf(result(1u, "en"), machine, result(2u, "en")), listOf("en"))
        assertEquals(listOf(1L, 2L), ids(ranked))
        assertTrue(rankSubtitles(emptyList(), listOf("en")).isEmpty())
    }

    @Test
    fun rankingKeepsUnlistedLanguagesGroupedInFirstSeenOrder() {
        val ranked = rankSubtitles(listOf(result(1u, "de"), result(2u, "es"), result(3u, "de")), listOf("en"))
        assertEquals(listOf(1L, 3L, 2L), ids(ranked))
    }

    private fun synthetic(seed: Int) = ByteArray(MOVIE_HASH_CHUNK) { i -> (i * 31 + seed).toByte() }

    @Test
    fun movieHashMatchesReferenceLoop() {
        val head = synthetic(3)
        val tail = synthetic(200)
        val size = 5_000_000_123UL
        var expected = size
        for (bytes in listOf(head, tail)) {
            for (i in 0 until MOVIE_HASH_CHUNK / 8) {
                var word = 0UL
                for (b in 0 until 8) word = word or ((bytes[i * 8 + b].toULong() and 0xFFUL) shl (8 * b))
                expected += word
            }
        }
        assertEquals(expected, movieHash(size, head, tail))
    }

    @Test
    fun movieHashOfZeroDataIsTheSizeAndWraps() {
        val zeros = ByteArray(MOVIE_HASH_CHUNK)
        val size = MOVIE_HASH_CHUNK.toULong()
        assertEquals(size, movieHash(size, zeros, zeros))
        val ones = ByteArray(MOVIE_HASH_CHUNK) { 0xFF.toByte() }
        // 2 * 8192 words of ULong.MAX_VALUE wrap to -16384; plus size 65536.
        assertEquals(size - 2UL * (MOVIE_HASH_CHUNK / 8).toULong(), movieHash(size, ones, ones))
    }

    @Test
    fun movieHashRejectsShortFilesAndWrongSlices() {
        val chunk = ByteArray(MOVIE_HASH_CHUNK) { 1 }
        assertNull(movieHash(65_535UL, chunk, chunk))
        assertNull(movieHash(1UL shl 20, chunk.copyOf(100), chunk))
        assertNull(movieHash(1UL shl 20, chunk, ByteArray(0)))
    }

    // ---- subtitles.rs ----

    @Test
    fun extensionsRoundTripCaseInsensitively() {
        for (format in SubtitleFormat.entries) {
            assertEquals(format, SubtitleFormat.fromExtension(format.extension))
            assertEquals(format, SubtitleFormat.fromExtension(format.extension.uppercase()))
        }
        for (other in listOf("", "mkv", "txt", "idx", "srt.bak", "zip")) {
            assertNull(other, SubtitleFormat.fromExtension(other))
        }
    }

    @Test
    fun admissionRejectsEachFailureExplicitly() {
        assertNull(admitSubtitle("srt", isFile = true, size = 1u))
        assertNull(admitSubtitle("Sup", isFile = true, size = MAX_SUBTITLE_BYTES))
        assertEquals(SubtitleRejection.NOT_SUBTITLE, admitSubtitle(null, isFile = true, size = 10u))
        assertEquals(SubtitleRejection.NOT_SUBTITLE, admitSubtitle("mkv", isFile = true, size = 10u))
        assertEquals(SubtitleRejection.NOT_FILE, admitSubtitle("srt", isFile = false, size = 10u))
        assertEquals(SubtitleRejection.EMPTY, admitSubtitle("ass", isFile = true, size = 0u))
        assertEquals(SubtitleRejection.TOO_LARGE, admitSubtitle("vtt", isFile = true, size = MAX_SUBTITLE_BYTES + 1u))
    }

    // ---- the bridge (core/src/media.rs) ----

    @Test
    fun labelsLeadWithTheLanguageAndNumberDuplicates() {
        val labels = trackLabels(
            Role.SUBTITLE,
            listOf(track(1, lang = "eng"), track(2, lang = "en")),
            null,
            null,
        )
        assertEquals("English 1", labels[0].primary)
        assertEquals("English 2", labels[1].primary)
        assertEquals("Built-in", labels[0].detail)
    }

    @Test
    fun carryMatchesLanguageNotId() {
        val previous = listOf(carried(1, Role.AUDIO, "jpn", true), carried(2, Role.SUBTITLE, "eng", true))
        val next = listOf(
            carried(10, Role.AUDIO, "eng", true),
            carried(11, Role.AUDIO, "ja", false),
            carried(12, Role.SUBTITLE, "en", false),
        )
        val plan = carryTracks(previous, next)
        assertEquals(11L, plan.audio)
        assertEquals(12L, plan.subtitle)
    }

    @Test
    fun languagesNormalizeAndTargetParses() {
        assertEquals(listOf("fr", "en"), normalizeLanguages(listOf("FRE", "en", "fr")))
        assertEquals(listOf("en"), normalizeLanguages(emptyList()))
        val t = subtitleTarget(Target("tt0903747", 1u, 2u))
        assertNotNull(t)
        assertEquals(SubtitleSearchTarget(903747u, 1u, 2u), t)
        assertNull(subtitleRejection("srt", 10u))
        assertNotNull(subtitleRejection("exe", 10u))
    }
}

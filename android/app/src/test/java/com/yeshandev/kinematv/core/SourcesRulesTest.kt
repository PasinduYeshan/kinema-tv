package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.FileSelection.Ambiguous
import com.yeshandev.kinematv.core.FileSelection.NotFound
import com.yeshandev.kinematv.core.FileSelection.Unique
import com.yeshandev.kinematv.core.ReleaseTraits.AudioFormat
import com.yeshandev.kinematv.core.ReleaseTraits.Codec
import com.yeshandev.kinematv.core.ReleaseTraits.Resolution
import com.yeshandev.kinematv.core.ReleaseTraits.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Upstream kinema-core's tests for file selection, release tags, traits and ranking. */
class SourcesRulesTest {
    // ---- sources.rs ----

    private fun movie(): PlaybackTarget = PlaybackTarget.Movie("tt1234567")
    private fun episode(season: Int, episode: Int): PlaybackTarget =
        PlaybackTarget.EpisodeOf("tt1234567", season.toUInt(), episode.toUInt())

    private fun files(vararg paths: String) =
        paths.mapIndexed { i, path -> DebridFile(i.toString(), path, (i + 1).toULong() * 100u) }

    private fun rdPack(vararg paths: String) = files(*paths).mapIndexed { i, f -> f.copy(id = (i + 1).toString()) }

    private fun hinted(target: PlaybackTarget, files: List<DebridFile>, provider: Debrid, index: Int?, name: String?) =
        selectFileWithHint(target, files, provider, IndexerHint(index?.toUInt(), name))

    private fun hintedAt(target: PlaybackTarget, files: List<DebridFile>, provider: Debrid, index: UInt?, name: String?) =
        selectFileWithHint(target, files, provider, IndexerHint(index, name))

    private fun strict(season: Int, ep: Int, path: String) = selectFile(episode(season, ep), files(path))

    @Test
    fun filenameHintWinsOverPackAmbiguityAndIndex() {
        val pack = files("a/First.mkv", "b/Second.MKV")
        assertEquals(
            Unique(1) to FileSelectionMethod.FILENAME,
            hinted(movie(), pack, Debrid.REAL_DEBRID, 0, "C:\\release\\SECOND.mkv"),
        )
        assertEquals(Unique(1), hinted(episode(1, 2), files("01.mkv", "02.mkv"), Debrid.ALL_DEBRID, null, "02.mkv").first)
    }

    @Test
    fun duplicateBasenamesRequireAgreeingReliableIndex() {
        val pack = files("a/Movie.mkv", "b/Movie.mkv")
        // ID 1, not position 0.
        assertEquals(Unique(1), hinted(movie(), pack, Debrid.REAL_DEBRID, 0, "movie.mkv").first)
        for (provider in Debrid.entries) {
            assertEquals(Ambiguous(listOf(0, 1)), hinted(movie(), pack, provider, null, "movie.mkv").first)
        }
        assertEquals(Ambiguous(listOf(0, 1)), hinted(movie(), pack, Debrid.ALL_DEBRID, 0, "movie.mkv").first)
    }

    @Test
    fun resolutionsAreNotMarkers() {
        for (name in listOf(
            "[Grp] Show 01 [BDRip 1448x1080 x264 FLAC].mkv",
            "Show 01 966x720.mkv",
            "Show 01 1920x1080.mkv",
        )) {
            assertEquals(name, Unique(0), hinted(episode(1, 1), rdPack(name), Debrid.REAL_DEBRID, 0, name).first)
        }
        // A real marker next to a resolution still reads.
        assertEquals(Unique(0), strict(1, 5, "Show 1x05 1920x1080.mkv"))
        assertEquals(Unique(0), strict(1, 5, "Show.S01E05.1448x1080.mkv"))
        // Resolution-only names are no marker for the strict rule.
        assertEquals(NotFound, strict(1, 1, "Show 1448x1080.mkv"))
    }

    @Test
    fun sDigitInsideAWordIsNotAMalformedMarker() {
        val name = "Show 01 Title (1080p x265 q22 FS88 Joy).mkv"
        assertEquals(Unique(0), hinted(episode(1, 1), rdPack(name), Debrid.REAL_DEBRID, 0, name).first)
        // The marker reader ignores it beside a real marker too.
        assertEquals(Unique(0), strict(1, 1, "Show.S01E01.FS88.mkv"))
        // A glued full marker is still seen, and still contradicts.
        assertEquals(
            NotFound,
            hinted(episode(1, 2), rdPack("ShowS01E03.mkv"), Debrid.REAL_DEBRID, 0, "ShowS01E03.mkv").first,
        )
        // A leading malformed `s<digit>` token still refuses.
        assertEquals(
            NotFound,
            hinted(episode(1, 1), rdPack("Show.S01Special.mkv"), Debrid.REAL_DEBRID, 0, "Show.S01Special.mkv").first,
        )
    }

    @Test
    fun revisionSuffixIsAllowed() {
        assertEquals(Unique(0), strict(1, 5, "[Grp] Show - S01E05v2.mkv"))
        assertEquals(Unique(0), strict(1, 5, "Show 1x05v2.mkv"))
        assertEquals(NotFound, strict(1, 6, "Show 1x05v2.mkv"))
        val name = "[Grp] Show - S01E01v2.mkv"
        assertEquals(Unique(0), hinted(episode(1, 1), rdPack(name), Debrid.REAL_DEBRID, 0, name).first)
    }

    @Test
    fun combinedAndContradictingMarkersStayRefused() {
        for (name in listOf(
            "Show.S01E01E02.mkv",
            "Show.S01E01-02.mkv",
            "Show - [1x16 - 1x17] - Two Parts.mkv",
            "Show.S01E01.S01E02.mkv",
            "Show.S01E05v2E06.mkv",
            "Show.S01E05.06.mkv",
            "Show.2nd.season.ep.-04x13~'Name'.(BDRip).avi",
        )) {
            for ((s, e) in listOf(1 to 1, 1 to 2, 1 to 5, 1 to 16, 1 to 17, 2 to 13)) {
                assertEquals("$name ${s}x$e", NotFound, strict(s, e, name))
                assertEquals(
                    "$name hint ${s}x$e",
                    NotFound,
                    hinted(episode(s, e), rdPack(name), Debrid.REAL_DEBRID, 0, name).first,
                )
            }
        }
    }

    @Test
    fun indexOnlyHintNeedsTheFilesOwnMatchingMarker() {
        val pack = rdPack("Show/01.mkv", "Show/02.mkv", "Show/03.mkv")
        // Unnumbered files cannot verify an index: no selection.
        assertEquals(NotFound to FileSelectionMethod.NONE, hinted(episode(1, 2), pack, Debrid.REAL_DEBRID, 1, null))
        val marked = rdPack("Show.S01E01.mkv", "Show.S01E02.mkv", "Show.S01E03.mkv")
        assertEquals(
            Unique(1) to FileSelectionMethod.FILE_INDEX,
            hinted(episode(1, 2), marked, Debrid.REAL_DEBRID, 1, null),
        )
        // Wrong index: the marker rejects it; the strict rule finds the file.
        assertEquals(Unique(2), hinted(episode(1, 3), marked, Debrid.REAL_DEBRID, 1, null).first)
        // A blank filename counts as index-only.
        assertEquals(NotFound, hinted(episode(1, 2), pack, Debrid.REAL_DEBRID, 1, "  ").first)
        // AllDebrid IDs are never indices.
        assertEquals(FileSelectionMethod.HEURISTIC, hinted(episode(1, 2), marked, Debrid.ALL_DEBRID, 0, null).second)
    }

    @Test
    fun namedHintWithIndexStillAllowsUnnumberedFiles() {
        val pack = rdPack("Show/01.mkv", "Show/02.mkv")
        assertEquals(
            Unique(1) to FileSelectionMethod.FILENAME,
            hinted(episode(1, 2), pack, Debrid.REAL_DEBRID, 1, "02.mkv"),
        )
    }

    @Test
    fun hintsNeverAdmitExtrasNonvideoOrConflictingEpisodeMarkers() {
        for (name in listOf(
            "sample.mkv",
            "trailers/Movie.mp4",
            "movie.txt",
            "Show.S01E03.mkv",
            "Show.S01E02E03.mkv",
            "Show.S01E02-03.mkv",
            "ShowS01E03.mkv",
        )) {
            val pack = files(name).map { it.copy(id = "1") }
            assertEquals(name, NotFound, hinted(episode(1, 2), pack, Debrid.REAL_DEBRID, 0, name).first)
        }
        // Invalid hints may still fall back to a different, strictly matched file.
        assertEquals(
            Unique(1) to FileSelectionMethod.HEURISTIC,
            hinted(episode(1, 2), files("sample.mkv", "Show.S01E02.mkv"), Debrid.REAL_DEBRID, null, "sample.mkv"),
        )
    }

    @Test
    fun realDebridIndexUsesOneBasedIdNotArrayPosition() {
        val pack = files("third.mkv", "first.mkv", "second.mkv").zip(listOf("3", "1", "2")) { f, id -> f.copy(id = id) }
        for ((hint, expected) in listOf(0 to 1, 1 to 2, 2 to 0)) {
            assertEquals(
                Unique(expected) to FileSelectionMethod.FILE_INDEX,
                hinted(movie(), pack, Debrid.REAL_DEBRID, hint, null),
            )
        }
        for (index in listOf(3u, UInt.MAX_VALUE)) {
            assertEquals(Ambiguous(listOf(0, 1, 2)), hintedAt(movie(), pack, Debrid.REAL_DEBRID, index, null).first)
        }
    }

    @Test
    fun alldebridTreePositionsAreNotTorrentIndices() {
        val pack = files("folder/a.mkv", "b.mkv")
        assertEquals(
            Ambiguous(listOf(0, 1)) to FileSelectionMethod.NONE,
            hinted(movie(), pack, Debrid.ALL_DEBRID, 0, null),
        )
        assertEquals(Unique(1), hinted(movie(), pack, Debrid.ALL_DEBRID, 0, "b.mkv").first)
    }

    @Test
    fun missingHintsPreserveStrictSelectionAndErrors() {
        for (target in listOf(movie(), episode(1, 2))) {
            val pack = files("Show.S01E02.mkv", "Show.S01E03.mkv")
            assertEquals(selectFile(target, pack), selectFileWithHint(target, pack, Debrid.REAL_DEBRID, null).first)
        }
        assertNull(Unique(0).errorMessage)
        for (selection in listOf(NotFound, Ambiguous(listOf(0, 1)))) {
            assertEquals("Couldn't identify the file in this torrent — try another stream.", selection.errorMessage)
        }
    }

    @Test
    fun hashesValidateExactlyAndCanonicalize() {
        val lower = "0123456789abcdef0123456789abcdef01234567"
        assertEquals(lower, canonicalInfoHash(lower.uppercase()))
        assertEquals(canonicalInfoHash(lower), canonicalInfoHash(lower.uppercase()))
        for (bad in listOf("", "a".repeat(39), "a".repeat(41), "g".repeat(40), "é".repeat(20), " $lower", "$lower\n")) {
            assertThrows(CoreException.InvalidInfoHash::class.java) { canonicalInfoHash(bad) }
        }
    }

    @Test
    fun identitiesDistinguishSeasonEpisodeAndSpecials() {
        // Upstream also checks MediaKind, which the Kotlin target does not carry.
        assertEquals(movie().imdbId, episode(1, 1).imdbId)
        assertEquals(4, setOf(movie(), episode(0, 1), episode(1, 1), episode(1, 2)).size)
    }

    @Test
    fun moviesExcludeNonvideoExtrasAndNeverGuessLargest() {
        val pack = files("readme.txt", "Samples/movie.MKV", "movie-trailer.mp4", "Movie.MKV")
        assertEquals(Unique(3), selectFile(movie(), pack))
        assertEquals(Ambiguous(listOf(0, 1)), selectFile(movie(), files("a.mkv", "b.mp4")))
        assertEquals(
            NotFound,
            selectFile(movie(), files("a.mp4.exe", "sample.mkv", "folder.mkv/noextension", "trailer\\a.mkv")),
        )
        assertEquals(NotFound, selectFile(movie(), emptyList()))
    }

    @Test
    fun episodeMatchingIsExactAndSupportsSpecialsAndBothNotations() {
        val pack = files("Show.S01E02.mkv", "Show.S01E020.mkv", "Show.1x02.mp4", "Show.S02E02.mkv", "Show.S00E02.mkv")
        assertEquals(Ambiguous(listOf(0, 2)), selectFile(episode(1, 2), pack))
        assertEquals(Unique(4), selectFile(episode(0, 2), pack))
        assertEquals(Unique(1), selectFile(episode(1, 20), pack))
        assertEquals(NotFound, selectFile(episode(1, 3), pack))
        assertEquals(Unique(0), selectFile(episode(1, 2), files("Show.s1e2.1080p.MKV")))
    }

    @Test
    fun episodeMatchingRejectsGuessesRangesAndPartialTokens() {
        for (name in listOf(
            "02.mkv",
            "Season 1/02.mkv",
            "ShowS01E02.mkv",
            "Show.S01E02E03.mkv",
            "Show.S01E02-03.mkv",
            "Show.1x02-03.mkv",
            "Show.S01E02-E03.mkv",
            "Show.S01E02.S01E03.mkv",
            "Show.S01E02sample.mkv",
            "Show.S4294967296E02.mkv",
            "Show.S01E4294967296.mkv",
            "Show.S01E02.trailer.mkv",
        )) {
            assertEquals(name, NotFound, selectFile(episode(1, 2), files(name)))
        }
        assertEquals(Unique(0), selectFile(episode(1, 2), files("Show/Show.1x02.720p.x264.mkv")))
    }

    @Test
    fun releaseTagsFlagsNamesAudioAndTracker() {
        val tags = parseReleaseTags("Film.1080p.H.265.DDP5.1.Atmos 🇬🇧 🇮🇹 English\n🌐 TorrentGalaxy")
        assertEquals("HEVC", tags.codec)
        assertEquals("Atmos 5.1", tags.audio)
        assertEquals(listOf("EN", "IT"), tags.languages)
        assertEquals("TorrentGalaxy", tags.tracker)
    }

    @Test
    fun releaseTagsDoNotGuessFromSubstrings() {
        // Upstream also checks `release_matches_filter`, which the app does not use and is not ported.
        val tags = parseReleaseTags("Frenchman.Englishman.2026")
        assertNull(tags.codec)
        assertTrue(tags.languages.isEmpty())
        assertEquals("Frenchman.Englishman.2026", tags.releaseName)
        assertEquals(listOf("JA"), parseReleaseTags("Movie.AV1.Japanese 🇯🇵").languages)
    }

    // ---- episode_continuity/traits.rs ----

    private fun p(name: String) = ReleaseTraits.parse(name, null)

    @Test
    fun sceneReleaseHasEveryTrait() {
        val t = p("Show.Name.S01E05.2160p.WEB-DL.DDP5.1.Atmos.DV.HDR10+.H.265-FLUX")
        assertEquals("flux", t.group)
        assertEquals(Resolution.P2160, t.resolution)
        assertEquals(Source.WEB_DL, t.source)
        assertEquals(Codec.H265, t.codec)
        assertEquals(AudioFormat.DDP, t.audio)
        assertTrue(t.hdr.dolbyVision && t.hdr.hdr10Plus && !t.hdr.hdr10 && !t.hdr.hlg)
    }

    @Test
    fun bracketPrefixAndSuffixGroups() {
        val t = p("[SubsPlease] Show - 05 (1080p) [ABCD1234].mkv")
        assertEquals("subsplease", t.group)
        assertEquals(Resolution.P1080, t.resolution)
        assertEquals("rartv", p("Show S01E05 1080p WEB-DL x264 [Rartv]").group)
        assertEquals("erai-raws", p("[Erai-raws] Show - 05 [1080p]").group)
    }

    @Test
    fun nonGroupsAreNotGroups() {
        for (name in listOf(
            "Show.S01E05.1080p.WEB-DL",
            "Show.S01E05.1080p.BluRay.x264",
            "Show - S01E05",
            "Show - Title.mkv",
            "Spider-Man",
            "Show.S01E05.1080p-720p",
            "[1080p] Show - 05",
            "[ABCD1234] Show",
            "[WEB-DL] Show",
            "Show.1080p.x265-10bit",
            "Show.1080p.x265-2019",
            "Show.1080p.x265-S01E05",
            "Show.S01-S03.1080p.WEB-DL.x265-E05",
        )) {
            assertNull(name, p(name).group)
        }
    }

    @Test
    fun missingTraitsStayMissing() {
        assertEquals(ReleaseTraits(), p("Show.S01E05"))
        assertEquals(ReleaseTraits(), p(""))
        assertTrue(p("Show 1080p").hdr.isEmpty)
    }

    @Test
    fun fileNameFillsOnlyMissingTraits() {
        val t = ReleaseTraits.parse(
            "Show.S01.1080p.BluRay.x265-GRP",
            "Show/Season 1/Show.S01E05.720p.WEB-DL.AAC2.0.H.264-OTHER.mkv",
        )
        assertEquals("grp", t.group)
        assertEquals(Resolution.P1080, t.resolution)
        assertEquals(Source.BLU_RAY, t.source)
        assertEquals(Codec.H265, t.codec)
        assertEquals(AudioFormat.AAC, t.audio)
        val u = ReleaseTraits.parse("Show Season 1", "Show.S01E05.720p-GRP.mkv")
        assertEquals("grp", u.group)
        assertEquals(Resolution.P720, u.resolution)
    }

    @Test
    fun indexerAnnotationsAndExtraLinesAreDropped() {
        val t = p("Show.S01E05.1080p.WEB-DL.x264-GRP\n👤 12 💾 1.2 GB ⚙️ 4K Tracker")
        assertEquals("grp", t.group)
        assertEquals(Resolution.P1080, t.resolution)
        assertEquals(Resolution.P720, p("Show 720p 👤 5 4K").resolution)
    }

    @Test
    fun variantsOfEachTrait() {
        assertEquals(Resolution.P2160, p("a 4K").resolution)
        assertEquals(Resolution.P1080, p("a 1448x1080 b").resolution)
        assertEquals(Resolution.P720, p("a 966x720 b").resolution)
        assertEquals(Source.BLU_RAY, p("a Blu-Ray").source)
        assertEquals(Source.WEB_RIP, p("a WEB Rip").source)
        assertEquals(Source.REMUX, p("a BDRemux").source)
        assertEquals(Codec.H265, p("a x265").codec)
        assertEquals(Codec.H264, p("a H.264").codec)
        assertEquals(Codec.AV1, p("a AV1").codec)
        assertEquals(AudioFormat.DDP, p("a DD+5.1").audio)
        assertEquals(AudioFormat.DD, p("a DD5.1").audio)
        assertEquals(AudioFormat.DTS_HD, p("a DTS-HD MA").audio)
        assertEquals(AudioFormat.TRUE_HD, p("a TrueHD").audio)
        assertTrue(p("a Dolby Vision").hdr.dolbyVision)
        assertTrue(p("a HLG").hdr.hlg)
        assertTrue(p("a HDR").hdr.hdr10)
        // No substring guesses.
        assertNull(p("Moonwalk Webster Hdtvx").source)
        assertNull(p("Frenchman 2019").resolution)
    }

    @Test
    fun parsingIsDeterministicOnCaseAndExtension() {
        assertEquals(p("show.s01e05.1080p.web-dl.x265-grp"), p("SHOW.S01E05.1080P.WEB-DL.X265-GRP.MKV"))
    }

    // ---- episode_continuity/resolve.rs (ranking; the neighbour-stream flow is not ported) ----

    private fun hash(n: Int) = n.toString(16).padStart(40, '0')

    private fun cand(n: Int, name: String, size: Long? = null, seeders: Int? = null) =
        Candidate(hash(n), name, null, null, size?.toULong(), seeders?.toUInt())

    private fun reference(name: String) = Reference(name, null, 1_000uL)

    private val current = "Show.S01.1080p.WEB-DL.x265-GRP"

    private fun rankCandidates(reference: Reference, rows: List<Candidate>) = rankOrder(reference, rows).map { rows[it.first] }

    @Test
    fun similarityPriorityAndMissingTraits() {
        val r = reference(current)
        val groupOnly = similarity(r, cand(2, "Show.720p.BluRay.x264-GRP"))
        val allButGroup = similarity(r, cand(3, "Show.1080p.WEB-DL.x265.AAC-ZZZ"))
        assertTrue("group outranks every other trait", groupOnly > allButGroup)
        val resOnly = similarity(r, cand(4, "Show.1080p.BluRay.x264"))
        val sourceOnly = similarity(r, cand(5, "Show.720p.WEB-DL.x264"))
        assertTrue(resOnly > sourceOnly)
        // Missing never matches, even two missing.
        val none = similarity(reference("Show"), cand(6, "Show"))
        assertFalse(none.group || none.resolution || none.source || none.codec || none.hdr || none.audio)
        assertFalse(none.strong)
        // HDR: only equal non-empty flags match.
        val hdr = reference("Show.2160p.HDR.x265-GRP")
        assertTrue(similarity(hdr, cand(7, "Show.2160p.HDR.x265-GRP")).hdr)
        assertFalse(similarity(hdr, cand(7, "Show.2160p.DV.x265-GRP")).hdr)
        assertFalse(similarity(r, cand(7, "Show.1080p.HDR")).hdr)
    }

    @Test
    fun sizeRatioThenSeedersBreakTies() {
        val r = reference(current) // size 1000
        val near = cand(2, "Show.1080p.WEB-DL.x265-GRP", 900, 1)
        val far = cand(3, "Show.1080p.WEB-DL.x265-GRP", 100, 9_999)
        val unknown = cand(4, "Show.1080p.WEB-DL.x265-GRP", null, 9_999)
        fun order(rows: List<Candidate>) = rankCandidates(r, rows).map { it.infoHash }
        assertEquals(listOf(hash(2), hash(3), hash(4)), order(listOf(unknown, far, near)))
        assertEquals(900, similarity(r, near).sizePermille)
        assertEquals(0, similarity(r, unknown).sizePermille)
        // Same size: seeders decide; null ranks last.
        val a = cand(5, "Show.1080p.WEB-DL.x265-GRP", 1000, 3)
        val b = cand(6, "Show.1080p.WEB-DL.x265-GRP", 1000, 30)
        val c = cand(7, "Show.1080p.WEB-DL.x265-GRP", 1000, null)
        assertEquals(listOf(hash(6), hash(5), hash(7)), order(listOf(c, a, b)))
    }

    @Test
    fun rankingIsTotalAndInputOrderIndependent() {
        val r = reference(current)
        val rows = listOf(cand(2, "B.1080p"), cand(3, "A.1080p"), cand(4, "A.1080p"), cand(5, "A.1080p"))
        val a = rankCandidates(r, rows)
        val b = rankCandidates(r, rows.reversed())
        assertEquals(a, b)
        assertEquals(hash(3), a[0].infoHash)
        assertEquals("B.1080p", a[3].name)
    }

    @Test
    fun referenceTraitsComeFromRawStrings() {
        val t = ReleaseTraits.parse("Show.S01.BluRay", "Show/Show.S01E02.1080p-GRP.mkv")
        assertEquals("grp", t.group)
        assertEquals(Resolution.P1080, t.resolution)
        assertEquals(Source.BLU_RAY, t.source)
    }

    @Test
    fun rankOrderPreselectsStrongLeaders() {
        val r = reference(current)
        val list = listOf(
            cand(1, "Show.S01E03.720p.WEB-DL.x265-OTHER"),
            cand(2, "Show.S01E03.1080p.WEB-DL.x265-GRP"),
            cand(3, "Show.S01E03.1080p.BluRay.x265-GRP"),
            cand(4, "Show.S01E03.1080p.WEB-DL.x264-OTHER"),
        )
        val order = rankOrder(r, list)
        for ((index, score) in order) assertEquals(similarity(r, list[index]), score)
        // Two leading strong matches are marked; the weaker rows are not.
        assertEquals(2, preselectedCount(order))
        // A list with no strong match still preselects its first entry.
        assertEquals(1, preselectedCount(rankOrder(r, list.take(1))))
        assertEquals(0, preselectedCount(emptyList()))
    }

    // ---- Rust string behaviour the rules rely on ----

    @Test
    fun lowercaseFollowsRustsFinalSigmaRule() {
        // Rust looks only at the nearest letters that are not case-ignorable; Java looks across the word.
        assertEquals("aς1b", ReleaseText.lowercase("AΣ1B"))
        assertEquals("a5σ", ReleaseText.lowercase("A5Σ"))
        assertEquals("aσ.b", ReleaseText.lowercase("AΣ.B"))
    }

    // ---- core/src/lib.rs (the wrapper this replaces) ----

    @Test
    fun releaseInfoNamesSourceAndHdrFormats() {
        val info = releaseInfo("From.S02.2160p.MGMP.REGRADE.WEBRip.DDP5.1.DV.HDR10Plus.x265-Xan", null)
        assertEquals("WEBRip", info.source)
        assertEquals(listOf("Dolby Vision", "HDR10+"), info.hdr)
        val sdr = releaseInfo("From.S02E01.2160p.WEB-DL.H265-GGEZ", null)
        assertEquals("WEB-DL", sdr.source)
        assertTrue(sdr.hdr.isEmpty())
        val spaced = releaseInfo("FROM 2022 S02E01 Strangers in a Strange Land 2160p MGMP WEB-DL AAC2 0 H 265", null)
        assertEquals("HEVC", spaced.codec)
        assertEquals("AAC", spaced.audio)
    }

    private fun file(id: String, path: String) = DebridFile(id, path, 1_000uL)

    @Test
    fun picksTheMarkedEpisodeAndRefusesAGuess() {
        val target = Target("tt0903747", 1u, 2u)
        val files = listOf(file("1", "Show/Show.S01E01.mkv"), file("2", "Show/Show.S01E02.mkv"))
        assertEquals(1u, chooseFile(target, files, Debrid.ALL_DEBRID, null).chosen)
        val none = chooseFile(target, listOf(file("1", "a.mkv")), Debrid.ALL_DEBRID, null)
        assertNull(none.chosen)
        assertNotNull(none.error)
    }

    @Test
    fun rejectsBadIds() {
        assertThrows(CoreException.InvalidImdbId::class.java) {
            chooseFile(Target("nope", null, null), emptyList(), Debrid.REAL_DEBRID, null)
        }
    }

    @Test
    fun rejectsBadHashes() {
        assertThrows(CoreException.InvalidInfoHash::class.java) {
            rankLike(reference(current), listOf(cand(1, "a").copy(infoHash = "nope")))
        }
        assertNotEquals(0, rankLike(reference(current), listOf(cand(1, "a"))).order.size)
    }
}

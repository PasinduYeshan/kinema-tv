package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.Fixtures.check
import com.yeshandev.kinematv.core.Fixtures.get
import com.yeshandev.kinematv.core.Fixtures.isNull
import com.yeshandev.kinematv.core.Fixtures.j
import com.yeshandev.kinematv.core.Fixtures.list
import com.yeshandev.kinematv.core.Fixtures.obj
import com.yeshandev.kinematv.core.Fixtures.str
import com.yeshandev.kinematv.core.Fixtures.strOrNull
import com.yeshandev.kinematv.core.Fixtures.target
import com.yeshandev.kinematv.core.Fixtures.uint
import com.yeshandev.kinematv.core.Fixtures.uintOrNull
import com.yeshandev.kinematv.core.Fixtures.ulong
import com.yeshandev.kinematv.core.Fixtures.ulongOrNull
import org.junit.Test

/** Source picking and release parsing give the Rust core's answers. */
class SourcesFixtureTest {
    @Test
    fun releaseInfo() = check("release_info") {
        val r = releaseInfo(it["name"].str(), it["fileName"].strOrNull())
        obj(
            "resolution" to j(r.resolution), "codec" to j(r.codec), "audio" to j(r.audio), "source" to j(r.source),
            "hdr" to j(r.hdr), "languages" to j(r.languages), "tracker" to j(r.tracker),
        )
    }

    @Test
    fun chooseFile() = check("choose_file") {
        val hint = it["hint"].let { h -> if (h.isNull()) null else IndexerHint(h["fileIndex"].uintOrNull(), h["filename"].strOrNull()) }
        val debrid = if (it["debrid"].str() == "RealDebrid") Debrid.REAL_DEBRID else Debrid.ALL_DEBRID
        val files = it["files"].list().map { f -> DebridFile(f["id"].str(), f["path"].str(), f["size"].ulong()) }
        val c = chooseFile(it["target"].target(), files, debrid, hint)
        obj("chosen" to j(c.chosen), "method" to j(c.method), "error" to j(c.error))
    }

    @Test
    fun rankLike() = check("rank_like") {
        val ref = it["reference"].let { r -> Reference(r["name"].str(), r["fileName"].strOrNull(), r["size"].ulongOrNull()) }
        val candidates = it["candidates"].list().map { c ->
            Candidate(c["infoHash"].str(), c["name"].str(), c["fileIndex"].uintOrNull(), c["filename"].strOrNull(), c["size"].ulongOrNull(), c["seeders"].uintOrNull())
        }
        val r = rankLike(ref, candidates)
        obj("order" to j(r.order.map { o -> obj("index" to j(o.index), "strong" to j(o.strong)) }), "preselected" to j(r.preselected))
    }
}

package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.Fixtures.bool
import com.yeshandev.kinematv.core.Fixtures.check
import com.yeshandev.kinematv.core.Fixtures.episode
import com.yeshandev.kinematv.core.Fixtures.episodeOrNull
import com.yeshandev.kinematv.core.Fixtures.get
import com.yeshandev.kinematv.core.Fixtures.j
import com.yeshandev.kinematv.core.Fixtures.list
import com.yeshandev.kinematv.core.Fixtures.long
import com.yeshandev.kinematv.core.Fixtures.longOrNull
import com.yeshandev.kinematv.core.Fixtures.obj
import com.yeshandev.kinematv.core.Fixtures.seasons
import com.yeshandev.kinematv.core.Fixtures.uint
import com.yeshandev.kinematv.core.Fixtures.uintOrNull
import org.junit.Test

/** Episode order, continue watching and progress thresholds give the Rust core's answers. */
class EpisodesFixtureTest {
    @Test
    fun neighbours() = check("neighbours") {
        val n = neighbours(it["seasons"].seasons(), it["current"].episode())
        obj("previous" to j(n.previous), "next" to j(n.next))
    }

    @Test
    fun continueEpisode() = check("continue_episode") {
        val marks = it["marks"].list().map { m -> Mark(m["season"].uint(), m["episode"].uint(), m["watched"].bool()) }
        val checkpoints = it["checkpoints"].list().map { c -> Checkpoint(c["season"].uint(), c["episode"].uint(), c["updatedAt"].long()) }
        j(continueEpisode(marks, checkpoints, it["seasons"].seasons()))
    }

    @Test
    fun defaultSeason() = check("default_season") {
        j(defaultSeason(it["chosen"].uintOrNull(), it["continueAt"].episodeOrNull(), it["seasons"].seasons()))
    }

    @Test
    fun progressThresholds() = check("progress_thresholds") {
        val p = it["positionMs"].long()
        val d = it["durationMs"].longOrNull()
        obj("watched" to j(qualifiesWatched(p, d)), "prefetch" to j(prefetchDue(p, d)))
    }
}

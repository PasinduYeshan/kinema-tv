package com.yeshandev.kinematv.ui

import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.StreamCandidate
import com.yeshandev.kinematv.model.TitleRef
import java.util.concurrent.ConcurrentHashMap

/**
 * Objects handed between screens by key, so routes carry only short IDs and
 * the resolved media URL never enters a route, the back stack or saved state.
 */
object Handoff {
    private val titles = ConcurrentHashMap<String, TitleRef>()
    private val targets = ConcurrentHashMap<String, PlayTarget>()
    private val plays = ConcurrentHashMap<String, PlayRequest>()
    private var next = 0L

    fun title(ref: TitleRef): String = ref.id.also { titles[it] = ref }
    fun title(key: String): TitleRef? = titles[key]

    @Synchronized fun target(target: PlayTarget): String = "t${next++}".also { targets[it] = target }
    fun target(key: String): PlayTarget? = targets[key]

    @Synchronized fun play(request: PlayRequest): String = "p${next++}".also { plays[it] = request }
    fun play(key: String): PlayRequest? = plays[key]
    fun dropPlay(key: String) { plays.remove(key) }

    /** The sources page to start on its own: the next-episode countdown went to it. Read once. */
    @Volatile var autoPlay: String? = null

    /** The sources page whose playback starts at the beginning, not where it stopped: Play from beginning went to it. Read once. */
    @Volatile var fromStart: String? = null

    /** The sources page to show as a list even with Play without the list on: the Sources button went to it. Read once. */
    @Volatile var listOnly: String? = null

    /**
     * The source the player left for the list (Other sources, or after it failed), so the
     * list can put it first and mark it. Read once by the sources page of [Switched.key].
     */
    @Volatile var switched: Switched? = null

    /** The audio and subtitle tracks of the episode just left for the next one, by title ID. */
    @Volatile var carriedTracks: Pair<String, List<uniffi.kinema_tv_core.Track>>? = null
}

/** A source the player left: `stream` is its info hash and file index; `failed` when it couldn't play. */
class Switched(val key: String, val stream: String, val failed: Boolean)

/** What the player needs. `url` is the debrid link: memory only. */
class PlayRequest(val target: PlayTarget, val url: String, val stream: StreamCandidate, val fileName: String, val fromStart: Boolean = false)

object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val DETAIL = "detail/{key}"
    const val RESUME = "resume/{key}"
    const val SOURCES = "sources/{key}"
    const val PLAYER = "player/{key}"
    fun detail(key: String) = "detail/${android.net.Uri.encode(key)}"
    fun resume(key: String) = "resume/${android.net.Uri.encode(key)}"
    fun sources(key: String) = "sources/$key"
    fun player(key: String) = "player/$key"
}

package com.yeshandev.kinematv.data

import android.util.AtomicFile
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.io.File

@Serializable
data class SavedTitle(val title: TitleRef, val addedAt: Long)

/** A confirmed player position. Only real observations are stored. */
@Serializable
data class Progress(
    val positionMs: Long,
    val durationMs: Long? = null,
    val watched: Boolean = false,
    val updatedAt: Long,
)

/** The release last played for a series, kept raw, to pick a like one for the next episode. */
@Serializable
data class SavedRelease(val name: String, val fileName: String? = null, val size: Long? = null)

/** One movie or episode in the watch history, with when it was last played. */
@Serializable
data class HistoryEntry(val title: TitleRef, val season: Int? = null, val episode: Int? = null, val at: Long)

@Serializable
data class LibraryData(
    val titles: List<SavedTitle> = emptyList(),
    /** Key: [progressKey]. */
    val progress: Map<String, Progress> = emptyMap(),
    /** Last title touched, for "Continue watching" when it is not in the library. */
    val recent: List<TitleRef> = emptyList(),
    val lastRelease: Map<String, SavedRelease> = emptyMap(),
    /** Titles taken off Continue watching by ID. Playing one again puts it back. */
    val hiddenFromContinue: Set<String> = emptySet(),
    /** What was played and when, newest first: one entry per movie or episode. */
    val history: List<HistoryEntry> = emptyList(),
    /** False until the history was first filled from the progress saved before it existed. */
    val historyStarted: Boolean = false,
    /**
     * Movies and episodes Trakt has as watched (key: [progressKey]) with when, kept
     * in their own file so the saves made while playing stay small.
     */
    @Transient val traktWatched: Map<String, Long> = emptyMap(),
) {
    /**
     * The progress to show: what was played here, with Trakt's watched marks laid
     * over it. A mark newer than the playback here wins; one played or unmarked
     * here since stays as it is. Built once per state, and only when read.
     */
    val effective: Map<String, Progress> by lazy { mergeWatched(progress, traktWatched) }

    /** [effective] by title ID, so a poster's lookup doesn't scan every saved episode. */
    internal val byTitle: Map<String, List<Map.Entry<String, Progress>>> by lazy {
        effective.entries.groupBy { it.key.substringBefore(':') }
    }

    /** The progress to show for one movie or episode; see [effective]. */
    fun entry(id: String, season: Int? = null, episode: Int? = null): Progress? =
        effective[progressKey(id, season, episode)]
}

internal fun mergeWatched(local: Map<String, Progress>, trakt: Map<String, Long>): Map<String, Progress> {
    if (trakt.isEmpty()) return local
    val out = HashMap<String, Progress>(local.size + trakt.size)
    out.putAll(local)
    for ((key, at) in trakt) {
        val here = local[key]
        when {
            here == null -> out[key] = Progress(positionMs = 0, watched = true, updatedAt = at)
            !here.watched && at > here.updatedAt -> out[key] = here.copy(watched = true)
        }
    }
    return out
}

fun progressKey(id: String, season: Int? = null, episode: Int? = null): String =
    if (season != null && episode != null) "$id:$season:$episode" else id

/**
 * The personal library: membership, watched state and resume points, in one
 * JSON file in app storage. Writes are serialized and atomic.
 */
class Library(dir: File) {
    private val file = AtomicFile(File(dir, "library.json"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private val _state = MutableStateFlow(load().let { if (it.historyStarted) it else it.copy(history = it.seededHistory(), historyStarted = true) })
    val state: StateFlow<LibraryData> = _state.asStateFlow()

    private fun load(): LibraryData = try {
        json.decodeFromString(LibraryData.serializer(), file.readFully().decodeToString())
    } catch (e: java.io.FileNotFoundException) {
        LibraryData()
    } catch (e: Exception) {
        // Unreadable: keep a copy before the next save replaces it, so nothing is lost for good.
        runCatching { file.baseFile.copyTo(File(file.baseFile.path + ".unreadable"), overwrite = true) }
        LibraryData()
    }

    private fun change(transform: (LibraryData) -> LibraryData) {
        _state.update(transform)
        scope.launch {
            writeLock.withLock {
                val snapshot = _state.value
                val out = file.startWrite()
                try {
                    out.write(json.encodeToString(LibraryData.serializer(), snapshot).encodeToByteArray())
                    file.finishWrite(out)
                } catch (e: Exception) {
                    file.failWrite(out)
                }
            }
        }
    }

    fun contains(id: String) = _state.value.titles.any { it.title.id == id }

    fun toggle(title: TitleRef) = change { data ->
        if (data.titles.any { it.title.id == title.id }) {
            data.copy(titles = data.titles.filterNot { it.title.id == title.id })
        } else {
            data.copy(titles = listOf(SavedTitle(title, System.currentTimeMillis())) + data.titles)
        }
    }

    fun touch(title: TitleRef) = change { data ->
        data.copy(recent = (listOf(title) + data.recent.filterNot { it.id == title.id }).take(30))
    }

    fun record(title: TitleRef, season: Int?, episode: Int?, positionMs: Long, durationMs: Long?, watched: Boolean) =
        change { data ->
            val key = progressKey(title.id, season, episode)
            val wasWatched = data.progress[key]?.watched == true
            val now = System.currentTimeMillis()
            val entry = Progress(positionMs, durationMs, watched || wasWatched, now)
            data.copy(
                progress = data.progress + (key to entry),
                hiddenFromContinue = data.hiddenFromContinue - title.id,
                history = data.historyAfterPlaying(title, season, episode, positionMs, watched, now),
            )
        }

    /** Takes a title off Continue watching. Its progress and watched episodes stay. */
    fun hideFromContinue(id: String) = change { it.copy(hiddenFromContinue = it.hiddenFromContinue + id) }

    fun clearHistory() = change { it.copy(history = emptyList()) }

    /** Replaces Trakt's watched marks. They aren't written to the library file. */
    fun setTraktWatched(keys: Map<String, Long>) = _state.update { it.copy(traktWatched = keys) }

    fun setWatched(id: String, season: Int?, episode: Int?, watched: Boolean) = change { data ->
        val key = progressKey(id, season, episode)
        val entry = Progress(positionMs = 0, durationMs = null, watched = watched, updatedAt = System.currentTimeMillis())
        data.copy(progress = data.progress + (key to entry))
    }

    fun rememberRelease(seriesId: String, release: SavedRelease) = change { data ->
        data.copy(lastRelease = data.lastRelease + (seriesId to release))
    }

    fun progress(id: String, season: Int? = null, episode: Int? = null): Progress? =
        _state.value.entry(id, season, episode)

    /** Titles with an unfinished position, newest first. */
    fun continueWatching(data: LibraryData = _state.value): List<TitleRef> = data.continueWatching()

    fun titles(kind: Kind? = null): List<TitleRef> =
        _state.value.titles.map { it.title }.filter { kind == null || it.kind == kind }
}

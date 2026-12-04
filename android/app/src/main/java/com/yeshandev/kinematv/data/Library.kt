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

@Serializable
data class LibraryData(
    val titles: List<SavedTitle> = emptyList(),
    /** Key: [progressKey]. */
    val progress: Map<String, Progress> = emptyMap(),
    /** Last title touched, for "Continue watching" when it is not in the library. */
    val recent: List<TitleRef> = emptyList(),
    val lastRelease: Map<String, SavedRelease> = emptyMap(),
)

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
    private val _state = MutableStateFlow(load())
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

    fun record(id: String, season: Int?, episode: Int?, positionMs: Long, durationMs: Long?, watched: Boolean) =
        change { data ->
            val key = progressKey(id, season, episode)
            val wasWatched = data.progress[key]?.watched == true
            val entry = Progress(positionMs, durationMs, watched || wasWatched, System.currentTimeMillis())
            data.copy(progress = data.progress + (key to entry))
        }

    fun setWatched(id: String, season: Int?, episode: Int?, watched: Boolean) = change { data ->
        val key = progressKey(id, season, episode)
        val entry = Progress(positionMs = 0, durationMs = null, watched = watched, updatedAt = System.currentTimeMillis())
        data.copy(progress = data.progress + (key to entry))
    }

    fun rememberRelease(seriesId: String, release: SavedRelease) = change { data ->
        data.copy(lastRelease = data.lastRelease + (seriesId to release))
    }

    fun progress(id: String, season: Int? = null, episode: Int? = null): Progress? =
        _state.value.progress[progressKey(id, season, episode)]

    /** Titles with an unfinished position, newest first. */
    fun continueWatching(data: LibraryData = _state.value): List<TitleRef> {
        val latest = HashMap<String, Long>()
        for ((key, p) in data.progress) {
            if (p.watched || p.positionMs <= 0) continue
            val id = key.substringBefore(':')
            latest[id] = maxOf(latest[id] ?: 0, p.updatedAt)
        }
        val known = (data.recent + data.titles.map { it.title }).associateBy { it.id }
        return latest.entries.sortedByDescending { it.value }.mapNotNull { known[it.key] }
    }

    fun titles(kind: Kind? = null): List<TitleRef> =
        _state.value.titles.map { it.title }.filter { kind == null || it.kind == kind }
}

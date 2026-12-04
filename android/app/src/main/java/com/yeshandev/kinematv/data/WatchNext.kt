package com.yeshandev.kinematv.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.TvContractCompat.WatchNextPrograms
import androidx.tvprovider.media.tv.WatchNextProgram
import com.yeshandev.kinematv.MainActivity
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.TitleRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One unfinished movie or episode, as the home screen's "Continue watching" row shows it. */
data class ResumeEntry(
    val title: TitleRef,
    val season: Int?,
    val episode: Int?,
    val positionMs: Long,
    val durationMs: Long?,
    val updatedAt: Long,
) {
    val target: PlayTarget get() = PlayTarget(title, season, episode)
}

/** The newest unfinished movie or episode of each title in Continue watching, newest title first. */
fun resumeEntries(library: Library, data: LibraryData, limit: Int = 10): List<ResumeEntry> =
    library.continueWatching(data).take(limit).mapNotNull { title ->
        data.progress.entries
            .filter { (key, p) -> (key == title.id || key.startsWith("${title.id}:")) && !p.watched && p.positionMs > 0 }
            .maxByOrNull { it.value.updatedAt }
            ?.let { (key, p) ->
                val parts = key.split(':')
                ResumeEntry(title, parts.getOrNull(1)?.toIntOrNull(), parts.getOrNull(2)?.toIntOrNull(), p.positionMs, p.durationMs, p.updatedAt)
            }
    }

/**
 * Keeps the Android TV home screen's Watch Next row ("Continue watching" on
 * Google TV) in step with the library: one card per unfinished title, which
 * opens that movie or episode's sources. Cards for finished titles are removed.
 */
class WatchNext(private val context: Context, private val library: Library) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** What each card last showed, so playback's frequent saves don't rewrite it every time. */
    private val shown = HashMap<String, ResumeEntry>()

    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch {
            library.state
                .map { resumeEntries(library, it) }
                .distinctUntilChanged()
                .debounce(2_000)
                .collect { entries ->
                    try {
                        sync(entries)
                    } catch (e: Exception) {
                        // A TV without the TV provider, or one that refuses: the row just stays empty.
                        Log.w(TAG, "Watch Next sync failed", e)
                    }
                }
        }
    }

    private fun sync(entries: List<ResumeEntry>) {
        val resolver = context.contentResolver
        val existing = HashMap<String, WatchNextProgram>()
        resolver.query(WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val program = WatchNextProgram.fromCursor(cursor)
                val id = program.internalProviderId
                if (id == null) continue
                // Keep one card per title; drop any duplicate.
                if (existing.containsKey(id)) resolver.delete(TvContractCompat.buildWatchNextProgramUri(program.id), null, null)
                else existing[id] = program
            }
        }

        val wanted = entries.associateBy { it.title.id }
        for ((id, program) in existing) {
            if (id !in wanted) {
                resolver.delete(TvContractCompat.buildWatchNextProgramUri(program.id), null, null)
                shown.remove(id)
            }
        }

        for (entry in entries) {
            val id = entry.title.id
            val program = existing[id]
            val values = build(entry).toContentValues()
            when {
                program == null -> resolver.insert(WatchNextPrograms.CONTENT_URI, values)?.let { shown[id] = entry }
                // Removed from the row by the viewer: back only once they watch it again.
                !program.isBrowsable -> if (entry.updatedAt > program.lastEngagementTimeUtcMillis) {
                    resolver.delete(TvContractCompat.buildWatchNextProgramUri(program.id), null, null)
                    resolver.insert(WatchNextPrograms.CONTENT_URI, values)?.let { shown[id] = entry }
                }
                changed(shown[id], entry) -> {
                    resolver.update(TvContractCompat.buildWatchNextProgramUri(program.id), values, null, null)
                    shown[id] = entry
                }
            }
        }
    }

    /** A new episode, or a position that moved by a minute or more. */
    private fun changed(before: ResumeEntry?, now: ResumeEntry): Boolean =
        before == null || before.season != now.season || before.episode != now.episode ||
            before.durationMs != now.durationMs || abs(before.positionMs - now.positionMs) >= 60_000

    private fun build(entry: ResumeEntry): WatchNextProgram {
        val title = entry.title
        val builder = WatchNextProgram.Builder()
            .setWatchNextType(WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
            .setInternalProviderId(title.id)
            .setLastEngagementTimeUtcMillis(entry.updatedAt)
            .setLastPlaybackPositionMillis(entry.positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            .setIntent(intent(entry.target))
        builder.setTitle(title.name)
        entry.durationMs?.let { builder.setDurationMillis(it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) }
        title.poster?.let {
            builder.setPosterArtUri(Uri.parse(it))
            builder.setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
        }
        if (title.kind == Kind.Series && entry.season != null && entry.episode != null) {
            builder.setType(TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE)
            builder.setSeasonNumber(entry.season)
            builder.setEpisodeNumber(entry.episode)
            builder.setEpisodeTitle("S%02dE%02d".format(entry.season, entry.episode))
        } else {
            builder.setType(TvContractCompat.PreviewPrograms.TYPE_MOVIE)
        }
        return builder.build()
    }

    private fun intent(target: PlayTarget): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(ResumeLink.uri(target))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private companion object {
        const val TAG = "WatchNext"
    }
}

/** The link a home-screen card opens: what to play, without any media URL. */
object ResumeLink {
    private const val SCHEME = "kinema"
    private const val HOST = "resume"

    fun uri(target: PlayTarget): Uri {
        val t = target.title
        return Uri.Builder().scheme(SCHEME).authority(HOST)
            .appendQueryParameter("id", t.id)
            .appendQueryParameter("kind", t.kind.name)
            .appendQueryParameter("name", t.name)
            .apply {
                t.poster?.let { appendQueryParameter("poster", it) }
                t.year?.let { appendQueryParameter("year", it) }
                target.season?.let { appendQueryParameter("season", it.toString()) }
                target.episode?.let { appendQueryParameter("episode", it.toString()) }
            }
            .build()
    }

    fun parse(uri: Uri?): PlayTarget? {
        if (uri == null || uri.scheme != SCHEME || uri.host != HOST) return null
        val id = uri.getQueryParameter("id")?.takeIf { TitleRef.IMDB.matches(it) } ?: return null
        val kind = Kind.entries.find { it.name == uri.getQueryParameter("kind") } ?: return null
        val name = uri.getQueryParameter("name") ?: return null
        val title = TitleRef(id, kind, name, uri.getQueryParameter("poster"), uri.getQueryParameter("year"))
        val season = uri.getQueryParameter("season")?.toIntOrNull()
        val episode = uri.getQueryParameter("episode")?.toIntOrNull()
        return if (kind == Kind.Series && (season == null || episode == null)) null else PlayTarget(title, season, episode)
    }
}

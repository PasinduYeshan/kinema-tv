package com.yeshandev.kinematv.data

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import com.yeshandev.kinematv.core.Role
import com.yeshandev.kinematv.core.Track
import com.yeshandev.kinematv.core.movieHash
import com.yeshandev.kinematv.core.movieHashChunk
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Format IDs of subtitle files Kinema adds start with this. */
const val ADDED_SUBTITLE = "kinema-added:"

/** One selectable audio or subtitle track: kinema-core's view plus where it is in the player. */
class PlayerTrack(val track: Track, val group: Tracks.Group, val index: Int)

/** The audio and subtitle tracks the player can play, in the file's order. */
@OptIn(UnstableApi::class)
fun playerTracks(tracks: Tracks): List<PlayerTrack> {
    var id = 0L
    val out = mutableListOf<PlayerTrack>()
    for (group in tracks.groups) {
        val role = when (group.type) {
            C.TRACK_TYPE_AUDIO -> Role.AUDIO
            C.TRACK_TYPE_TEXT -> Role.SUBTITLE
            else -> continue
        }
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val f = group.getTrackFormat(i)
            val added = f.id?.contains(ADDED_SUBTITLE) == true
            out += PlayerTrack(
                Track(
                    id = ++id,
                    role = role,
                    title = f.label,
                    lang = f.language,
                    codec = codecName(f),
                    channels = f.channelCount.takeIf { it != Format.NO_VALUE && it > 0 }?.toUInt(),
                    selected = group.isTrackSelected(i),
                    external = added,
                    forced = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
                    hearingImpaired = f.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0,
                    source = if (added) "OpenSubtitles" else null,
                ),
                group,
                i,
            )
        }
    }
    return out
}

/** The player's MIME type as the codec name kinema-core (and mpv) uses. */
@OptIn(UnstableApi::class)
private fun codecName(f: Format): String? {
    // Subtitles parsed while extracting keep their original type in `codecs`.
    val mime = if (f.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES) f.codecs else f.sampleMimeType
    return when (mime) {
        MimeTypes.APPLICATION_SUBRIP -> "subrip"
        MimeTypes.TEXT_SSA -> "ass"
        MimeTypes.TEXT_VTT -> "webvtt"
        MimeTypes.APPLICATION_PGS -> "hdmv_pgs_subtitle"
        MimeTypes.APPLICATION_VOBSUB -> "dvd_subtitle"
        MimeTypes.APPLICATION_TX3G -> "mov_text"
        MimeTypes.AUDIO_AAC -> "aac"
        MimeTypes.AUDIO_AC3 -> "ac3"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "eac3"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS, MimeTypes.AUDIO_DTS_X -> "dts"
        MimeTypes.AUDIO_TRUEHD -> "truehd"
        MimeTypes.AUDIO_FLAC -> "flac"
        MimeTypes.AUDIO_OPUS -> "opus"
        MimeTypes.AUDIO_VORBIS -> "vorbis"
        MimeTypes.AUDIO_MPEG -> "mp3"
        MimeTypes.AUDIO_RAW -> "pcm"
        else -> null
    }
}

/** The player's MIME type for a subtitle file extension it can show, or null. */
fun subtitleMime(extension: String?): String? = when (extension?.lowercase()) {
    "srt" -> MimeTypes.APPLICATION_SUBRIP
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    "vtt" -> MimeTypes.TEXT_VTT
    else -> null
}

/**
 * The OpenSubtitles hash of the playing file, from its first and last 64 KiB
 * (two range requests to the same link the player uses). Null when the host
 * doesn't serve ranges or anything fails: the search works without it.
 */
suspend fun streamHash(url: String): ULong? = withTimeoutOrNull(10_000) {
    // The blocking calls ignore coroutine cancellation, so each has its own limit too.
    val client = Http.media.newBuilder().callTimeout(5, TimeUnit.SECONDS).build()
    withContext(Dispatchers.IO) {
        val chunk = movieHashChunk().toLong()
        fun range(from: Long): Pair<ByteArray, Long?>? = try {
            client.newCall(Request.Builder().url(url).header("Range", "bytes=$from-${from + chunk - 1}").build()).execute().use { r ->
                if (r.code != 206) return null
                val total = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                val source = r.body.source()
                source.request(chunk)
                source.buffer.readByteArray(minOf(chunk, source.buffer.size)) to total
            }
        } catch (e: IOException) {
            null
        }
        val (head, total) = range(0) ?: return@withContext null
        if (total == null || total < chunk || head.size.toLong() != chunk) return@withContext null
        val (tail, _) = range(total - chunk) ?: return@withContext null
        movieHash(total.toULong(), head, tail)
    }
}

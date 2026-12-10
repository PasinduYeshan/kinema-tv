package com.yeshandev.kinematv.ui

import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.yeshandev.kinematv.data.episodeLabel
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.EpisodeInfo
import android.graphics.Typeface
import android.net.Uri
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.tv.material3.Border
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.data.ADDED_SUBTITLE
import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.data.PlayerTrack
import com.yeshandev.kinematv.data.Secret
import com.yeshandev.kinematv.data.SubtitleSize
import com.yeshandev.kinematv.data.SubtitleStyle
import com.yeshandev.kinematv.data.playerTracks
import com.yeshandev.kinematv.data.streamHash
import com.yeshandev.kinematv.data.subtitleMime
import com.yeshandev.kinematv.providers.SubtitleQuery
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.StreamCandidate
import com.yeshandev.kinematv.data.SavedRelease
import kotlinx.coroutines.Job
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.data.SkipMode
import com.yeshandev.kinematv.model.Segment
import com.yeshandev.kinematv.model.SegmentKind
import com.yeshandev.kinematv.model.SkipRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.yeshandev.kinematv.core.Role
import com.yeshandev.kinematv.core.Subtitle
import com.yeshandev.kinematv.core.Target
import com.yeshandev.kinematv.core.carryTracks
import com.yeshandev.kinematv.core.languageName
import com.yeshandev.kinematv.core.rankSubtitles
import com.yeshandev.kinematv.core.subtitleRejection
import com.yeshandev.kinematv.core.subtitleTarget
import com.yeshandev.kinematv.core.trackLabels
import com.yeshandev.kinematv.core.qualifiesWatched

/** What is drawn over the video. */
/** Skip: a skip button over the video. Skipped: the note after a part was skipped automatically. */
private enum class Overlay { None, Controls, Info, Tracks, Search, UpNext, Skip, Skipped }

private const val SEEK_STEP_MS = 10_000L
private const val CONTROLS_TIMEOUT_MS = 5_000L
/**
 * Without known credit times, the next-episode card shows this long before the end.
 * Either way it counts down from [UP_NEXT_SECONDS].
 */
private const val UP_NEXT_BEFORE_END_MS = 30_000L
/** How long the "Intro skipped" note stays. */
private const val SKIPPED_NOTE_MS = 6_000L
private const val UP_NEXT_SECONDS = 10
/** How long "Playing another source" stays after a source tried in place of another starts. */
private const val FELL_BACK_NOTE_MS = 5_000L
/** Downloaded subtitle files, under the app cache; cleared when the player closes. */
private const val SUBTITLE_DIR = "subtitles"

/**
 * Player: watch, with resume and next episode.
 *
 * Remote keys: OK pauses and shows the controls; Left/Right seek 10 s; Back
 * while playing pauses and shows the title panel, and Back there leaves.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    app: KinemaApp,
    request: PlayRequest,
    onExit: () -> Unit,
    onNext: (PlayTarget, Boolean) -> Unit,
    /** The list in place of the player: [stream] is the source left, [failed] when it couldn't play. */
    onSources: (stream: StreamCandidate, failed: Boolean, failedKeys: Set<String>) -> Unit,
    /** Leaves the player for the title's page. */
    onTitle: () -> Unit,
) {
    val context = LocalContext.current
    val target = request.target
    var error by remember { mutableStateOf<String?>(null) }
    var ended by remember { mutableStateOf(false) }
    var next by remember { mutableStateOf<PlayTarget?>(null) }
    var detail by remember { mutableStateOf<TitleDetail?>(null) }
    // Width / height of the picture, so the surface keeps the video's shape from the first frame.
    var aspect by remember { mutableStateOf<Float?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var overlay by remember { mutableStateOf(Overlay.None) }
    // The top edge of what the current overlay shows along the bottom, so subtitles
    // rise just above it and no further. Tagged with its overlay, so a stale edge is ignored.
    var overlayTop by remember { mutableStateOf<Pair<Overlay, Float>?>(null) }
    // The next-episode card: seconds left before it plays, and whether it was turned away.
    var upNextLeft by remember { mutableIntStateOf(UP_NEXT_SECONDS) }
    var upNextDismissed by remember { mutableStateOf(false) }
    // Bumped on every key press, so the controls stay up while you use them.
    var interaction by remember { mutableIntStateOf(0) }
    var subtitles by remember { mutableStateOf<SubtitleView?>(null) }
    val prefs by app.settings.state.collectAsState()
    val scope = rememberCoroutineScope()
    // Audio and subtitle tracks the player can play, refreshed whenever they change.
    var tracks by remember { mutableStateOf<List<PlayerTrack>>(emptyList()) }
    var search by remember { mutableStateOf<SubtitleSearch>(SubtitleSearch.Searching) }
    var hash by remember { mutableStateOf<ULong?>(null) }
    var hashTried by remember { mutableStateOf(false) }
    // Choices to restore once the tracks are known: carried from the previous
    // episode, or kept across adding a subtitle file (which reloads the tracks).
    var restore by remember { mutableStateOf(Handoff.carriedTracks?.takeIf { it.first == target.title.id }?.second) }
    var pendingAdded by remember { mutableStateOf<String?>(null) }
    var firstFrameShown by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    // Skip times from IntroDB, the one playing now, and what was done with them.
    var segments by remember { mutableStateOf<List<Segment>>(emptyList()) }
    var active by remember { mutableStateOf<Segment?>(null) }
    var skipShownFor by remember { mutableStateOf<Segment?>(null) }
    // Skipped automatically once: if played again (Watch intro, or seeking back), it gets a button instead.
    var autoSkipped by remember { mutableStateOf<Set<Segment>>(emptySet()) }
    var creditsDismissed by remember { mutableStateOf(false) }
    // Bumped when the position jumps (a seek), so the active segment is worked out again.
    var positionJumps by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { Handoff.carriedTracks = null }
    // The source playing now: the one picked, or one tried after it wouldn't start.
    var stream by remember { mutableStateOf(request.stream) }
    var url by remember { mutableStateOf(request.url) }
    // Sources still to try if this one won't start, and those that wouldn't.
    var fallbacks by remember { mutableStateOf(request.fallbacks) }
    var failedKeys by remember { mutableStateOf(request.failed) }
    val fallbackTotal = remember { request.triedBefore + request.fallbacks.size }
    var tried by remember { mutableIntStateOf(request.triedBefore) }
    // The source being prepared after one wouldn't start, and the job preparing it.
    var trying by remember { mutableStateOf<StreamCandidate?>(null) }
    var tryJob by remember { mutableStateOf<Job?>(null) }
    // A source tried in place of another is playing: said in a corner for a few seconds.
    var fellBack by remember { mutableStateOf(false) }
    // The minute the video would end if played on from here, while anything shows the time.
    var endMinute by remember { mutableStateOf<Long?>(null) }

    val rootFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    val infoFocus = remember { FocusRequester() }
    val actionFocus = remember { FocusRequester() }
    val tracksFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val upNextFocus = remember { FocusRequester() }
    val skipFocus = remember { FocusRequester() }

    // Where playback starts: where it stopped last time, unless Play from beginning.
    val startAt = remember {
        val saved = app.library.progress(target.title.id, target.season, target.episode)
        if (!request.fromStart && saved != null && !saved.watched && saved.positionMs > 5_000) saved.positionMs else 0L
    }
    fun mediaItem(link: String) = MediaItem.Builder()
        .setUri(link)
        .setMediaMetadata(MediaMetadata.Builder().setTitle("${target.title.name} ${target.label}").build())
        .build()

    val player = remember {
        // Network through OkHttp; added subtitle files are read from app storage.
        val dataSource = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(Http.media))
        // Prefer the TV's hardware decoders, then other decoders on the TV. Video starts on
        // the player's own surface (see KinemaRenderersFactory).
        val renderers = KinemaRenderersFactory(context).setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setSeekBackIncrementMs(SEEK_STEP_MS)
            .setSeekForwardIncrementMs(SEEK_STEP_MS)
            .build()
            .apply {
                val prefs = app.settings.state.value
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setPreferredAudioLanguage(prefs.audioLanguage)
                    .apply {
                        // Off: a track the file marks as default (most MKV subtitles) stays
                        // off too; forced subtitles for foreign dialogue still show.
                        if (prefs.autoSubtitles) setPreferredTextLanguages(*prefs.subtitleLanguages.toTypedArray())
                        else setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    }
                    .build()
                setMediaItem(mediaItem(request.url), startAt)
                playWhenReady = true
                prepare()
            }
    }

    fun save() {
        val p = player.currentPosition
        val d = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        if (p <= 0 && d == null) return
        app.library.record(target.title, target.season, target.episode, p, d, watched = qualifiesWatched(p, d))
    }

    fun refreshTime() {
        position = player.currentPosition.coerceAtLeast(0)
        duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        // Moves on while paused too, since this runs whenever the time is on screen.
        endMinute = if (duration > 0) (System.currentTimeMillis() + duration - position) / 60_000 else null
    }

    /** Leaves for the list, marking [stream] as failed when it is one that wouldn't start. */
    fun toSources(failedNow: Boolean = false) {
        if (leaving) return
        leaving = true
        tryJob?.cancel()
        val failed = if (failedNow) failedKeys + streamKey(stream) else failedKeys
        onSources(stream, streamKey(stream) in failed, failed)
    }

    /**
     * The source that was playing wouldn't start: prepare the next fallback and play it
     * from the same place. When none is left, the list opens with them all marked.
     */
    fun tryNext() {
        failedKeys = failedKeys + streamKey(stream)
        tryJob = scope.launch {
            while (true) {
                val next = fallbacks.firstOrNull()
                if (next == null) {
                    trying = null
                    toSources()
                    return@launch
                }
                fallbacks = fallbacks.drop(1)
                tried++
                trying = next
                try {
                    val resolved = app.playback.resolve(target, next)
                    app.library.rememberRelease(target.title.id, SavedRelease(next.name, next.filename ?: resolved.fileName, resolved.file.size))
                    stream = next
                    url = resolved.url
                    hash = null
                    hashTried = false
                    player.setMediaItem(mediaItem(resolved.url), startAt)
                    player.prepare()
                    player.play()
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failedKeys = failedKeys + streamKey(next)
                }
            }
        }
    }

    fun showControls() {
        refreshTime()
        overlay = Overlay.Controls
        interaction++
    }

    fun togglePause() {
        if (player.isPlaying) player.pause() else player.play()
        interaction++
    }

    fun seekBy(ms: Long) {
        val end = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + ms).coerceIn(0, end))
        refreshTime()
        interaction++
    }

    fun selectSubtitle(key: Long?) {
        val t = tracks.firstOrNull { it.track.id == key && it.track.role == Role.SUBTITLE }
        val b = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (t == null) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index))
        }
        player.trackSelectionParameters = b.build()
    }

    fun selectAudio(key: Long) {
        val t = tracks.firstOrNull { it.track.id == key && it.track.role == Role.AUDIO } ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index))
            .build()
    }

    /** [auto]: from the countdown card, which starts a release like this one without asking. */
    fun goNext(n: PlayTarget, auto: Boolean = false) {
        // Once only: the countdown keeps running while this screen animates away.
        if (leaving) return
        leaving = true
        player.pause()
        save()
        Handoff.carriedTracks = target.title.id to tracks.map { it.track }
        onNext(n, auto)
    }

    fun runSearch() {
        search = SubtitleSearch.Searching
        scope.launch {
            search = try {
                if (!app.secrets.has(Secret.OpenSubtitlesKey)) {
                    SubtitleSearch.Failed("Add your OpenSubtitles API key in Settings › Subtitles and audio to search for subtitles.", settings = true)
                } else {
                    val languages = app.settings.state.value.subtitleLanguages
                    val at = target.title.imdbId?.let {
                        runCatching { subtitleTarget(Target(it, target.season?.toUInt(), target.episode?.toUInt())) }.getOrNull()
                    }
                    if (!hashTried) {
                        hash = streamHash(url)
                        hashTried = true
                    }
                    val query = SubtitleQuery(
                        imdb = at?.imdb,
                        season = at?.season,
                        episode = at?.episode,
                        text = if (at == null) target.title.name else null,
                        languages = languages,
                        movieHash = hash,
                    )
                    // One row per file: the list is keyed by file ID.
                    SubtitleSearch.Found(rankSubtitles(app.openSubtitles.search(query).distinctBy { it.fileId }, languages).take(60))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SubtitleSearch.Failed(e.message ?: "The search failed. Try again.")
            }
        }
    }

    fun addSubtitle(sub: Subtitle) {
        val found = search as? SubtitleSearch.Found ?: return
        search = found.copy(downloading = sub.fileId, error = null)
        scope.launch {
            try {
                val file = app.openSubtitles.download(sub.fileId)
                val ext = file.fileName?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotEmpty() && it.all(Char::isLetterOrDigit) } ?: sub.format
                subtitleRejection(ext, file.bytes.size.toULong())?.let { throw IllegalStateException(it) }
                val mime = subtitleMime(ext)
                    ?: throw IllegalStateException("The player can't show ${ext?.uppercase() ?: "these"} subtitles. Pick another.")
                val saved = withContext(Dispatchers.IO) {
                    File(context.cacheDir, SUBTITLE_DIR).apply { mkdirs() }.resolve("${sub.fileId}.$ext").apply { writeBytes(file.bytes) }
                }
                val id = ADDED_SUBTITLE + sub.fileId
                val config = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(saved))
                    .setMimeType(mime)
                    .setLanguage(sub.language)
                    .setLabel(file.fileName ?: sub.release.ifBlank { null })
                    .setId(id)
                    .build()
                val item = player.currentMediaItem ?: return@launch
                val configs = item.localConfiguration?.subtitleConfigurations.orEmpty().filter { it.id != id } + config
                restore = tracks.map { it.track }
                pendingAdded = id
                // Reloading the item with the file keeps the position; the tracks come back with it.
                player.setMediaItem(item.buildUpon().setSubtitleConfigurations(configs).build(), false)
                player.prepare()
                overlay = Overlay.None
                player.play()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                search = found.copy(downloading = null, error = e.message ?: "The download failed. Try another.")
            }
        }
    }

    fun openInfo() {
        player.pause()
        save()
        refreshTime()
        overlay = Overlay.Info
    }

    // The picture's shape is known from the video format before the first frame is shown.
    // The surface is only created then, at its final size: some TVs keep the first size
    // of a video layer until something else on screen changes. The format arrives with
    // no dedicated event, so it is checked until it appears.
    LaunchedEffect(player) {
        while (aspect == null) {
            player.videoFormat?.let { f ->
                val turned = f.rotationDegrees == 90 || f.rotationDegrees == 270
                val w = if (turned) f.height else f.width
                val h = if (turned) f.width else f.height
                if (w > 0 && h > 0) aspect = w * f.pixelWidthHeightRatio / h
            }
            delay(100)
        }
    }

    // Title details for the info panel and the next regular episode: the whole title when it
    // is loaded, else only this episode's season (and the next one at a season's end).
    LaunchedEffect(target) {
        val d = runCatching { app.catalog.around(target.title, target.season, target.episode) }.getOrNull() ?: return@LaunchedEffect
        detail = d
        if (target.season == null || target.episode == null) return@LaunchedEffect
        next = d.episodeAfter(target.season, target.episode)?.let { PlayTarget(target.title, it.season, it.episode) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
            }

            // Some TVs leave a new video layer black until the app's own picture
            // changes (pausing fixed it, because the controls appear). Showing the
            // controls with the first frame redraws the screen and shows what is playing.
            override fun onRenderedFirstFrame() {
                // Once: reloading to add a subtitle renders a first frame again.
                if (firstFrameShown) return
                firstFrameShown = true
                if (tried > 0) fellBack = true
                trying = null
                if (overlay == Overlay.None) showControls()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                positionJumps++
            }

            override fun onTracksChanged(t: Tracks) {
                val list = playerTracks(t)
                tracks = list
                if (list.isEmpty()) return
                restore?.let { previous ->
                    restore = null
                    val plan = carryTracks(previous, list.map { it.track })
                    plan.audio?.let(::selectAudio)
                    if (pendingAdded == null) plan.subtitle?.let { selectSubtitle(it) }
                }
                pendingAdded?.let { id ->
                    val added = list.firstOrNull { p -> p.track.external && p.group.getTrackFormat(p.index).id?.endsWith(id) == true }
                    if (added != null) {
                        pendingAdded = null
                        selectSubtitle(added.track.id)
                    }
                }
            }

            override fun onCues(cueGroup: CueGroup) {
                subtitles?.setCues(cueGroup.cues)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    save()
                    app.library.record(target.title, target.season, target.episode, player.duration.coerceAtLeast(0), player.duration.takeIf { it > 0 }, watched = true)
                    // The card is counting down: play the next episode now instead of the end screen.
                    if (overlay == Overlay.UpNext) {
                        upNextLeft = 0
                        return
                    }
                    overlay = Overlay.None
                    ended = true
                }
            }

            override fun onPlayerError(e: PlaybackException) {
                // Wouldn't start: the next source is tried in place, or after earlier tries,
                // the list opens with them marked.
                if (!firstFrameShown && (fallbacks.isNotEmpty() || tried > 0)) {
                    overlay = Overlay.None
                    tryNext()
                    return
                }
                save()
                overlay = Overlay.None
                error = when (e.errorCode) {
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    -> "This TV can't decode this file's video or audio. Try a different source, or turn on External player in Settings."
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    -> "The stream stopped responding. The link may have expired: go back and choose the source again."
                    else -> "Playback failed (${e.errorCodeName}). Try a different source."
                }
            }
        }
        player.addListener(listener)
        onDispose {
            save()
            player.removeListener(listener)
            player.release()
            File(context.cacheDir, SUBTITLE_DIR).listFiles()?.forEach { it.delete() }
        }
    }

    // Save the position every 10 seconds while playing.
    LaunchedEffect(player) {
        while (true) {
            delay(10_000)
            if (player.isPlaying) save()
        }
    }

    // Keep the time and progress bar current while anything is drawn over the video.
    LaunchedEffect(overlay) {
        while (overlay != Overlay.None) {
            refreshTime()
            delay(500)
        }
    }

    // Near the end of an episode, offer the next one with a countdown, unless turned off or away.
    LaunchedEffect(next, prefs.autoplayNext, upNextDismissed) {
        if (next == null || !prefs.autoplayNext || upNextDismissed) return@LaunchedEffect
        while (true) {
            val d = player.duration
            val nearEnd = d != C.TIME_UNSET && d > UP_NEXT_BEFORE_END_MS * 4 && d - player.currentPosition <= UP_NEXT_BEFORE_END_MS
            val credits = active?.kind == SegmentKind.Credits
            if ((credits || nearEnd) && player.isPlaying && (overlay == Overlay.None || overlay == Overlay.Skip)) {
                upNextLeft = UP_NEXT_SECONDS
                overlay = Overlay.UpNext
                return@LaunchedEffect
            }
            delay(500)
        }
    }

    // The countdown runs while the video plays (it stops if paused), then plays the next episode.
    LaunchedEffect(overlay) {
        if (overlay != Overlay.UpNext) return@LaunchedEffect
        // The next episode's skip times, ready before it starts.
        next?.let { n -> if (prefs.skipMode != SkipMode.Off) launch { fetchSegments(app, n) } }
        while (upNextLeft > 0) {
            delay(1_000)
            if (player.isPlaying && upNextLeft > 0) upNextLeft--
        }
        next?.let { goNext(it, auto = true) }
    }

    // Skip times for this film or episode. They arrive in the background while it plays;
    // without them (none known, no IMDb ID, IntroDB slow or down) nothing changes.
    LaunchedEffect(target, prefs.skipMode == SkipMode.Off) {
        segments = if (prefs.skipMode == SkipMode.Off) emptyList() else fetchSegments(app, target)
    }

    // Which segment is playing. Rather than checking on a timer, this wakes at the
    // next start or end (at most 30 s apart), and again after a seek, pause or play.
    LaunchedEffect(segments, playing, positionJumps) {
        if (segments.isEmpty()) {
            active = null
            return@LaunchedEffect
        }
        while (true) {
            val d = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
            if (d == null) {
                delay(500)
                continue
            }
            val usable = SkipRule.usable(segments, d)
            val p = player.currentPosition
            active = SkipRule.activeAt(usable, p)
            if (!player.isPlaying) return@LaunchedEffect
            val at = SkipRule.nextChange(usable, p) ?: return@LaunchedEffect
            delay((at - p).coerceIn(100, 30_000))
        }
    }

    // What a segment shows: a skip button, or for credits the next-episode card
    // (started by its own effect above). In Skip automatically, an intro or recap
    // is skipped the first time it plays, with a note offering to watch it.
    LaunchedEffect(active, overlay, ended, error) {
        val s = active
        if (overlay == Overlay.Skip && skipShownFor != s) {
            overlay = Overlay.None
            return@LaunchedEffect
        }
        if (s == null || ended || error != null) return@LaunchedEffect
        if (s.kind == SegmentKind.Credits) {
            if (overlay != Overlay.None || creditsDismissed) return@LaunchedEffect
            if (next != null && prefs.autoplayNext && !upNextDismissed) return@LaunchedEffect
            skipShownFor = s
            overlay = Overlay.Skip
            return@LaunchedEffect
        }
        val auto = prefs.skipMode == SkipMode.Auto && s !in autoSkipped
        if (auto && (overlay == Overlay.None || overlay == Overlay.Controls)) {
            autoSkipped = autoSkipped + s
            skipShownFor = s
            player.seekTo(s.endMs)
            overlay = Overlay.Skipped
        } else if (overlay == Overlay.None) {
            skipShownFor = s
            overlay = Overlay.Skip
        }
    }

    LaunchedEffect(overlay) {
        if (overlay != Overlay.Skipped) return@LaunchedEffect
        delay(SKIPPED_NOTE_MS)
        overlay = Overlay.None
    }

    fun skip(s: Segment) {
        if (s.kind == SegmentKind.Credits) {
            // To the end: the finished screen, as if the credits had played.
            player.seekTo(player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: s.endMs)
        } else {
            player.seekTo(s.endMs)
        }
        overlay = Overlay.None
        player.play()
    }

    // Controls hide themselves after a few seconds of playback with no key presses.
    LaunchedEffect(overlay, playing, interaction) {
        if (overlay == Overlay.Controls && playing) {
            delay(CONTROLS_TIMEOUT_MS)
            overlay = Overlay.None
        }
    }

    val finished = error != null || ended
    LaunchedEffect(overlay, finished) {
        runCatching {
            when {
                finished -> actionFocus.requestFocus()
                overlay == Overlay.Controls -> seekFocus.requestFocus()
                overlay == Overlay.Info -> infoFocus.requestFocus()
                overlay == Overlay.Tracks -> tracksFocus.requestWhenComposed()
                overlay == Overlay.UpNext -> upNextFocus.requestWhenComposed()
                overlay == Overlay.Skip || overlay == Overlay.Skipped -> skipFocus.requestWhenComposed()
                overlay == Overlay.Search -> Unit
                else -> rootFocus.requestFocus()
            }
        }
    }

    // Keep the TV awake while a video plays. Without this the TV's idle timer keeps
    // running during a film: its "no activity" notice or screensaver covers the
    // player, and the TV may switch itself off.
    val view = LocalView.current
    DisposableEffect(view, playing) {
        view.keepScreenOn = playing
        onDispose { view.keepScreenOn = false }
    }

    // Leaving the app (Home, or the TV going to sleep) pauses, so the film doesn't
    // play on unseen and the position is saved.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        player.pause()
        save()
    }

    // When something covered the player (a system notice, the screensaver, another
    // app), some TVs leave the video layer black on return while the sound goes on,
    // as with the first frame. Showing the controls redraws the screen.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var covered by remember { mutableStateOf(false) }
    LaunchedEffect(windowFocused) {
        if (!windowFocused) {
            if (firstFrameShown) covered = true
        } else if (covered) {
            covered = false
            if (overlay == Overlay.None && !finished) showControls()
        }
    }

    // Focus moves to the results when they arrive, not while one downloads.
    val searchKey: Any = (search as? SubtitleSearch.Found)?.results ?: search
    LaunchedEffect(overlay, searchKey) {
        if (overlay == Overlay.Search && search != SubtitleSearch.Searching) searchFocus.requestWhenComposed()
    }

    val noteFocus = remember { FocusRequester() }
    LaunchedEffect(trying) {
        if (trying != null) runCatching { noteFocus.requestWhenComposed() }
    }
    LaunchedEffect(fellBack) {
        if (!fellBack) return@LaunchedEffect
        delay(FELL_BACK_NOTE_MS)
        fellBack = false
    }
    // The TV's own 12- or 24-hour clock; formatted again only when the minute changes.
    val timeFormat = remember { android.text.format.DateFormat.getTimeFormat(context) }
    val endsAt = remember(endMinute) { endMinute?.let { "Ends at " + timeFormat.format(java.util.Date(it * 60_000)) } }

    fun back() {
        when {
            trying != null -> toSources()
            finished -> onExit()
            // One Back opens the title panel, controls showing or not; its Resume returns.
            overlay == Overlay.Controls -> openInfo()
            overlay == Overlay.Tracks -> overlay = Overlay.None
            overlay == Overlay.Search -> overlay = Overlay.Tracks
            overlay == Overlay.UpNext -> {
                upNextDismissed = true
                overlay = Overlay.None
            }
            overlay == Overlay.None || overlay == Overlay.Skip -> openInfo()
            overlay == Overlay.Skipped -> overlay = Overlay.None
            else -> onExit()
        }
    }

    BackHandler { back() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                // Back is handled here, both key down and up, so a focused control can't
                // swallow the first press by clearing its own focus.
                if (event.key == Key.Back) {
                    if (event.type == KeyEventType.KeyDown) back()
                    return@onPreviewKeyEvent true
                }
                // While another source prepares, the note's button takes the keys.
                if (event.type != KeyEventType.KeyDown || finished || trying != null) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.MediaPlayPause -> { togglePause(); if (overlay == Overlay.None) showControls(); return@onPreviewKeyEvent true }
                    Key.MediaPlay -> { player.play(); return@onPreviewKeyEvent true }
                    Key.MediaPause -> { player.pause(); showControls(); return@onPreviewKeyEvent true }
                    Key.MediaFastForward -> { seekBy(SEEK_STEP_MS); return@onPreviewKeyEvent true }
                    Key.MediaRewind -> { seekBy(-SEEK_STEP_MS); return@onPreviewKeyEvent true }
                }
                when (overlay) {
                    Overlay.Controls -> {
                        interaction++
                        false
                    }
                    Overlay.Info, Overlay.Tracks, Overlay.Search, Overlay.UpNext -> false
                    // One button (OK presses it): Left/Right still seek and Up/Down show the
                    // controls. The credits' two buttons take Left/Right to move between them.
                    Overlay.Skip, Overlay.Skipped -> {
                        if (overlay == Overlay.Skip && active?.kind == SegmentKind.Credits) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft -> { seekBy(-SEEK_STEP_MS); showControls() }
                            Key.DirectionRight -> { seekBy(SEEK_STEP_MS); showControls() }
                            Key.DirectionUp, Key.DirectionDown -> showControls()
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    }
                    Overlay.None -> {
                        when (event.key) {
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                // Playing: pause and show the controls. Paused with the controls
                                // hidden: play again.
                                if (player.isPlaying) {
                                    player.pause()
                                    showControls()
                                } else {
                                    player.play()
                                }
                            }
                            Key.DirectionLeft -> { seekBy(-SEEK_STEP_MS); showControls() }
                            Key.DirectionRight -> { seekBy(SEEK_STEP_MS); showControls() }
                            Key.DirectionUp, Key.DirectionDown -> showControls()
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    }
                }
            }
            .focusRequester(rootFocus)
            .focusable(),
    ) {
        // The video surface, sized to the picture's own shape and centred.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val a = aspect
            if (a != null) {
                AndroidView(
                    factory = { ctx ->
                        SurfaceView(ctx).also { view ->
                            player.setVideoSurfaceView(view)
                            // Leaving the app takes the surface away. A paused video draws nothing on
                            // the new one until it plays, so seeking to where it is shows the frame again.
                            view.holder.addCallback(object : android.view.SurfaceHolder.Callback {
                                override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                                    if (firstFrameShown && !player.playWhenReady) player.seekTo(player.currentPosition)
                                }
                                override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                                override fun surfaceDestroyed(holder: android.view.SurfaceHolder) = Unit
                            })
                        }
                    },
                    modifier = Modifier.aspectRatio(a),
                )
            }
        }
        AndroidView(
            factory = { ctx -> SubtitleView(ctx).also { subtitles = it } },
            update = { view ->
                val top = overlayTop?.takeIf { it.first == overlay }?.second
                val lift = if (top != null && view.height > 0) {
                    ((view.height - top + SUBTITLE_GAP_DP * view.resources.displayMetrics.density) / view.height).coerceIn(0f, 0.5f)
                } else {
                    null
                }
                styleSubtitles(view, prefs.subtitleStyle, prefs.subtitleSize, lift)
                // The title panel has its own text where subtitles would sit.
                view.visibility = if (overlay == Overlay.Info) android.view.View.INVISIBLE else android.view.View.VISIBLE
            },
            modifier = Modifier.fillMaxSize(),
        )

        val current = overlay
        CompositionLocalProvider(LocalReportTop provides { top -> if (overlayTop != (current to top)) overlayTop = current to top }) {
        when (overlay) {
            Overlay.Controls -> Controls(
                title = target.title.name,
                subtitle = episodeLine(target, detail),
                playing = playing,
                position = position,
                duration = duration,
                endsAt = endsAt,
                next = next,
                seekFocus = seekFocus,
                onSeek = ::seekBy,
                onToggle = ::togglePause,
                onHide = { overlay = Overlay.None },
                onTracks = { overlay = Overlay.Tracks },
                onNext = ::goNext,
                skip = active?.takeIf { it.kind != SegmentKind.Credits },
                onSkip = ::skip,
            )
            Overlay.Tracks -> {
                val episodeName = detail?.episodes?.firstOrNull { it.season == target.season && it.episode == target.episode }?.title
                fun rows(role: Role): List<TrackRow> {
                    val of = tracks.filter { it.track.role == role }
                    val labels = trackLabels(role, of.map { it.track }, target.title.name, episodeName)
                    return of.mapIndexed { i, p -> TrackRow(p.track.id, labels[i].primary, labels[i].detail, p.track.selected) }
                }
                val subs = rows(Role.SUBTITLE)
                TracksPanel(
                    header = listOfNotNull(target.title.name, episodeLine(target, detail)).joinToString("  ·  "),
                    subtitles = listOf(TrackRow(null, "Off", null, subs.none { it.selected })) + subs,
                    audio = rows(Role.AUDIO),
                    styleLabel = "${prefs.subtitleStyle.label}, ${prefs.subtitleSize.label.lowercase()}  ·  OK to switch",
                    firstFocus = tracksFocus,
                    onSubtitle = ::selectSubtitle,
                    onAudio = ::selectAudio,
                    onSearch = {
                        overlay = Overlay.Search
                        if (search !is SubtitleSearch.Found) runSearch()
                    },
                    onStyle = {
                        app.settings.update { p ->
                            p.copy(subtitleStyle = if (p.subtitleStyle == SubtitleStyle.Shadow) SubtitleStyle.Box else SubtitleStyle.Shadow)
                        }
                    },
                )
            }
            Overlay.Search -> SubtitleSearchPanel(
                what = episodeLine(target, detail)?.let { "${target.title.name}  ·  ${it.substringBefore("  ·  ")}" } ?: target.title.name,
                languages = prefs.subtitleLanguages.joinToString(", ") { languageName(it) ?: it },
                state = search,
                firstFocus = searchFocus,
                onPick = ::addSubtitle,
                onRetry = ::runSearch,
                onBack = { overlay = Overlay.Tracks },
            )
            Overlay.Info -> InfoPanel(
                target = target,
                detail = detail,
                position = position,
                duration = duration,
                endsAt = endsAt,
                next = next,
                firstFocus = infoFocus,
                onResume = {
                    overlay = Overlay.None
                    player.play()
                },
                onRestart = {
                    player.seekTo(0)
                    overlay = Overlay.None
                    player.play()
                },
                onNext = ::goNext,
                onSources = { toSources() },
                onTitle = onTitle,
            )
            Overlay.UpNext -> next?.let { n ->
                UpNextCard(
                    next = n,
                    episode = detail?.episodes?.firstOrNull { it.season == n.season && it.episode == n.episode },
                    secondsLeft = upNextLeft,
                    firstFocus = upNextFocus,
                    onPlay = { goNext(n, auto = true) },
                    onCredits = {
                        upNextDismissed = true
                        creditsDismissed = true
                        overlay = Overlay.None
                    },
                )
            }
            Overlay.Skip -> skipShownFor?.let { s ->
                if (s.kind == SegmentKind.Credits) {
                    val n = next
                    CreditsChoice(
                        nextLabel = if (n != null) "Next episode" else s.kind.skipLabel,
                        firstFocus = skipFocus,
                        onNext = { if (n != null) goNext(n) else skip(s) },
                        onCredits = {
                            creditsDismissed = true
                            overlay = Overlay.None
                        },
                    )
                } else {
                    SkipButton(s.kind.skipLabel, skipFocus) { skip(s) }
                }
            }
            Overlay.Skipped -> skipShownFor?.let { s ->
                SkippedNote(s.kind, skipFocus) {
                    player.seekTo(s.startMs)
                    overlay = Overlay.None
                    player.play()
                }
            }
            Overlay.None -> Unit
        }
        }

        trying?.let { next ->
            SourceNote(
                title = "Trying another source  ·  $tried of $fallbackTotal",
                body = "The last one wouldn't start. Next: ${sourceLabel(app, next)}",
                action = "Choose a source",
                focus = noteFocus,
                onAction = { toSources() },
            )
        }
        if (fellBack && trying == null) {
            SourceNote(
                title = "Playing another source",
                body = "The first one wouldn't start. This is ${sourceLabel(app, stream)}.",
            )
        }

        val message = error
        if (message != null) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .width(440.dp)
                    .background(Palette.surface, RoundedCornerShape(20.dp))
                    .border(1.dp, Palette.hairline, RoundedCornerShape(20.dp))
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(message, style = MaterialTheme.typography.titleMedium, color = Palette.error)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                    Button(onClick = { toSources(failedNow = true) }, modifier = Modifier.focusRequester(actionFocus)) { Text("Pick another source") }
                    OutlinedButton(onClick = onExit) { Text("Back") }
                }
            }
        } else if (ended) {
            val n = next
            if (n != null) {
                UpNextScreen(
                    finished = episodeLabel(target.season, target.episode) ?: target.title.name,
                    show = target.title.name,
                    next = n,
                    episode = detail?.episodes?.firstOrNull { it.season == n.season && it.episode == n.episode },
                    firstFocus = actionFocus,
                    onPlay = { goNext(n, auto = true) },
                    onBack = onExit,
                )
            } else {
                FinishedScreen(
                    target = target,
                    detail = detail,
                    firstFocus = actionFocus,
                    onBack = onExit,
                    onAgain = {
                        ended = false
                        player.seekTo(0)
                        player.play()
                    },
                )
            }
        }
    }
}

/** After an episode played to its end (credits watched, or autoplay off): the next one, to play or not. */
@Composable
private fun UpNextScreen(
    finished: String,
    show: String,
    next: PlayTarget,
    episode: EpisodeInfo?,
    firstFocus: FocusRequester,
    onPlay: () -> Unit,
    onBack: () -> Unit,
) {
    val label = episodeLabel(next.season, next.episode).orEmpty()
    Row(
        Modifier.fillMaxSize().background(Palette.background).padding(horizontal = 64.dp, vertical = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Box(Modifier.size(width = 420.dp, height = 236.dp).background(Palette.surfaceHigh, RoundedCornerShape(12.dp))) {
            episode?.thumbnail?.let {
                AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().clip(RoundedCornerShape(12.dp)))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = Palette.text,
                modifier = Modifier.padding(12.dp).background(Palette.background.copy(alpha = 0.85f), RoundedCornerShape(5.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Finished $finished", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            Text("Up next", style = MaterialTheme.typography.titleSmall, color = Palette.accent)
            Text(show, style = MaterialTheme.typography.headlineSmall, color = Palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(label, episode?.title).joinToString(" · "), style = MaterialTheme.typography.titleMedium, color = Palette.text)
            episode?.overview?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                Button(onClick = onPlay, modifier = Modifier.focusRequester(firstFocus)) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Play $label")
                }
                OutlinedButton(onClick = onBack) { Text("Back to the show") }
            }
        }
    }
}

/** After a movie, or the last episode there is, played to its end. */
@Composable
private fun FinishedScreen(target: PlayTarget, detail: TitleDetail?, firstFocus: FocusRequester, onBack: () -> Unit, onAgain: () -> Unit) {
    val episode = episodeLabel(target.season, target.episode)
    Box(Modifier.fillMaxSize().background(Palette.background)) {
        detail?.background?.let {
            AsyncImage(
                model = it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.6f).alpha(0.3f),
            )
            // Fades the backdrop in from the left, so it has no hard edge.
            Box(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.6f)
                    .background(Brush.horizontalGradient(listOf(Palette.background, Color.Transparent))),
            )
        }
        Row(
            Modifier.fillMaxSize().padding(horizontal = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(36.dp),
        ) {
            Box(Modifier.size(width = 150.dp, height = 225.dp).background(Palette.surfaceHigh, RoundedCornerShape(10.dp))) {
                target.title.poster?.let {
                    AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().clip(RoundedCornerShape(10.dp)))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (episode != null) "Finished $episode" else "Finished", style = MaterialTheme.typography.titleSmall, color = Palette.ok)
                Text(target.title.name, style = MaterialTheme.typography.headlineMedium, color = Palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    if (episode != null) "That's every episode so far." else listOfNotNull(target.title.year, "Marked as watched").joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.muted,
                )
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                    Button(onClick = onBack, modifier = Modifier.focusRequester(firstFocus)) { Text(if (episode != null) "Back to the show" else "Back") }
                    OutlinedButton(onClick = onAgain) {
                        Icon(painterResource(R.drawable.ic_restart), contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Watch again")
                    }
                }
            }
        }
    }
}

/**
 * Draws subtitles in the chosen style, ignoring the file's own fonts and colours
 * so every video looks the same. While the controls show, the lines move above them.
 */
@OptIn(UnstableApi::class)
/** [lift]: the bottom padding, as a fraction of the height, that clears an overlay; null for none. */
private fun styleSubtitles(view: SubtitleView, style: SubtitleStyle, size: SubtitleSize, lift: Float?) {
    view.setApplyEmbeddedStyles(false)
    view.setApplyEmbeddedFontSizes(false)
    view.setStyle(
        when (style) {
            SubtitleStyle.Shadow -> CaptionStyleCompat(
                android.graphics.Color.WHITE,
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                0xCC000000.toInt(),
                Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
            )
            SubtitleStyle.Box -> CaptionStyleCompat(
                android.graphics.Color.WHITE,
                android.graphics.Color.BLACK,
                android.graphics.Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_NONE,
                android.graphics.Color.TRANSPARENT,
                Typeface.create("sans-serif-medium", Typeface.NORMAL),
            )
        },
    )
    view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * size.scale)
    view.setBottomPaddingFraction(maxOf(lift ?: 0f, SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION))
}

/** Space between the subtitles and an overlay under them. */
private const val SUBTITLE_GAP_DP = 12

/** Set by the player: a bottom overlay reports its top edge so subtitles can sit just above it. */
private val LocalReportTop = staticCompositionLocalOf<(Float) -> Unit> { {} }

private fun Modifier.reportsTop(): Modifier = composed {
    val report = LocalReportTop.current
    onGloballyPositioned { report(it.boundsInRoot().top) }
}

/** "S1:E3 · Episode title" for an episode, null for a movie. */
/**
 * Focus for a row in a lazy list, which is composed only once the list is
 * measured: try again on the next few frames instead of giving up.
 */
private suspend fun FocusRequester.requestWhenComposed() {
    repeat(10) {
        if (runCatching { requestFocus() }.isSuccess) return
        withFrameNanos { }
    }
}

internal fun episodeLine(target: PlayTarget, detail: TitleDetail?): String? {
    val s = target.season ?: return null
    val e = target.episode ?: return null
    val name = detail?.episodes?.firstOrNull { it.season == s && it.episode == e }?.title
    return listOfNotNull(episodeLabel(s, e), name).joinToString("  ·  ")
}

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Bottom right, over the credits: the next episode, Watch credits, and Next episode filling up as the seconds run out. */
@Composable
private fun BoxScope.UpNextCard(
    next: PlayTarget,
    episode: EpisodeInfo?,
    secondsLeft: Int,
    firstFocus: FocusRequester,
    onPlay: () -> Unit,
    onCredits: () -> Unit,
) {
    // Smooth between the once-a-second steps; it holds still while paused.
    val filled by animateFloatAsState(
        targetValue = 1f - secondsLeft.toFloat() / UP_NEXT_SECONDS,
        animationSpec = tween(durationMillis = 1_000, easing = LinearEasing),
        label = "up next",
    )
    Column(
        Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 48.dp).reportsTop(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Up next  ·  ${episodeLabel(next.season, next.episode).orEmpty()}", style = MaterialTheme.typography.labelLarge, color = Palette.muted)
            episode?.title?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
            PillButton("Watch credits", null, primary = false, onClick = onCredits)
            PillButton("Next episode", R.drawable.ic_play, fill = filled, modifier = Modifier.focusRequester(firstFocus), onClick = onPlay)
        }
    }
}

/** Bottom right during an intro or recap; already focused, so OK skips. */
@Composable
private fun BoxScope.SkipButton(label: String, focus: FocusRequester, onClick: () -> Unit) {
    PillButton(
        label,
        R.drawable.ic_forward,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 48.dp).reportsTop().focusRequester(focus),
        onClick = onClick,
    )
}

/** Over the credits of a film or last episode, or when the next episode doesn't play by itself. */
@Composable
private fun BoxScope.CreditsChoice(nextLabel: String, firstFocus: FocusRequester, onNext: () -> Unit, onCredits: () -> Unit) {
    Row(Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 48.dp).reportsTop(), horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
        PillButton("Watch credits", null, primary = false, onClick = onCredits)
        PillButton(nextLabel, R.drawable.ic_forward, modifier = Modifier.focusRequester(firstFocus), onClick = onNext)
    }
}

/** After an intro or recap was skipped automatically: say so, and offer to go back to it. */
@Composable
private fun BoxScope.SkippedNote(kind: SegmentKind, focus: FocusRequester, onWatch: () -> Unit) {
    Row(
        Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 48.dp, bottom = 48.dp)
            .reportsTop()
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.buttons),
    ) {
        Text(kind.doneLabel, style = MaterialTheme.typography.labelLarge, color = Palette.text)
        PillButton(kind.watchLabel, R.drawable.ic_restart, modifier = Modifier.focusRequester(focus), onClick = onWatch)
    }
}

/**
 * A compact button for the player, small enough to sit over the video without
 * covering it: a slightly rounded rectangle, dark and see-through with a thin
 * light border at rest, solid white with dark text when focused. [fill], from 0
 * to 1, draws white across it left to right (the next-episode countdown).
 */
@Composable
private fun PillButton(
    label: String,
    icon: Int?,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    fill: Float? = null,
    onClick: () -> Unit,
) {
    val light = Palette.text
    val shape = RoundedCornerShape(6.dp)
    // Not focused, the text stays white, so the countdown fill is faint behind it.
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = onClick,
        modifier = modifier.height(38.dp).onFocusChanged { focused = it.isFocused },
        shape = ButtonDefaults.shape(shape),
        scale = ButtonDefaults.scale(focusedScale = 1.06f),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.colors(
            containerColor = Color.Black.copy(alpha = 0.55f),
            contentColor = light,
            focusedContainerColor = if (fill != null) Color(0xFF8A8C92) else light,
            focusedContentColor = Palette.background,
        ),
        border = ButtonDefaults.border(
            border = Border(BorderStroke(1.dp, light.copy(alpha = if (primary) 0.8f else 0.45f)), shape = shape),
            focusedBorder = Border(BorderStroke(1.dp, light), shape = shape),
        ),
    ) {
        Row(
            Modifier
                .fillMaxHeight()
                .drawBehind { if (fill != null) drawRect(if (focused) light else light.copy(alpha = 0.28f), size = size.copy(width = size.width * fill.coerceIn(0f, 1f))) }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The skip times, or none when IntroDB can't be reached: playback never waits on it. */
private suspend fun fetchSegments(app: KinemaApp, t: PlayTarget): List<Segment> =
    try {
        app.introDb.segments(t.title, t.season, t.episode)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

/** Bottom controls: title, a seek bar (Left/Right seek, OK pauses), play/pause and next episode. */
@Composable
private fun Controls(
    title: String,
    subtitle: String?,
    playing: Boolean,
    position: Long,
    duration: Long,
    endsAt: String?,
    next: PlayTarget?,
    seekFocus: FocusRequester,
    onSeek: (Long) -> Unit,
    onToggle: () -> Unit,
    onHide: () -> Unit,
    onTracks: () -> Unit,
    onNext: (PlayTarget) -> Unit,
    skip: Segment?,
    onSkip: (Segment) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(260.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)))),
        )
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 28.dp).reportsTop(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // The clock time it ends sits across from the title, so the seek bar stays as it was.
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Palette.muted, maxLines = 1)
                }
                if (endsAt != null) Text(endsAt, style = MaterialTheme.typography.titleSmall, color = Palette.text)
            }
            SeekBar(position, duration, seekFocus, onSeek, onToggle, onHide)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                ControlButton(if (playing) R.drawable.ic_pause else R.drawable.ic_play, if (playing) "Pause" else "Play", onToggle)
                ControlButton(R.drawable.ic_rewind, "Back 10 seconds") { onSeek(-SEEK_STEP_MS) }
                ControlButton(R.drawable.ic_forward, "Forward 10 seconds") { onSeek(SEEK_STEP_MS) }
                ControlButton(R.drawable.ic_captions, "Subtitles and audio", onTracks)
                if (skip != null) {
                    OutlinedButton(onClick = { onSkip(skip) }) {
                        Icon(painterResource(R.drawable.ic_forward), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(skip.kind.skipLabel)
                    }
                }
                if (next != null) {
                    OutlinedButton(onClick = { onNext(next) }) {
                        Icon(painterResource(R.drawable.ic_skip_next), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Next episode")
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlButton(icon: Int, label: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.12f),
            contentColor = Palette.text,
            focusedContainerColor = Palette.text,
            focusedContentColor = Palette.background,
        ),
    ) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(20.dp))
    }
}

/** The progress bar. Focused, it grows and takes Left/Right to seek, OK to pause or play, and Up to hide the controls. */
@Composable
private fun SeekBar(position: Long, duration: Long, focus: FocusRequester, onSeek: (Long) -> Unit, onToggle: () -> Unit, onHide: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(formatTime(position), style = MaterialTheme.typography.labelLarge, color = Palette.text)
        Box(
            Modifier
                .weight(1f)
                .height(24.dp)
                .focusRequester(focus)
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft -> { onSeek(-SEEK_STEP_MS); true }
                        Key.DirectionRight -> { onSeek(SEEK_STEP_MS); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { onToggle(); true }
                        Key.DirectionUp -> { onHide(); true }
                        else -> false
                    }
                }
                .focusable(),
            contentAlignment = Alignment.CenterStart,
        ) {
            val track = if (focused) 6.dp else 4.dp
            Box(Modifier.fillMaxWidth().height(track).background(Color.White.copy(alpha = 0.25f), CircleShape))
            Box(Modifier.fillMaxWidth(fraction).height(track).background(Palette.accent, CircleShape))
            if (focused) {
                // The thumb sits at the end of the played part.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.fillMaxWidth(fraction).height(1.dp))
                    Box(Modifier.size(16.dp).background(Palette.text, CircleShape))
                }
            }
        }
        Text(if (duration > 0) "-" + formatTime(duration - position) else "--:--", style = MaterialTheme.typography.labelLarge, color = Palette.muted)
    }
}

/**
 * The title panel shown when Back is pressed during playback: details on a dark
 * gradient from the left, the paused picture still visible on the right.
 */
@Composable
private fun InfoPanel(
    target: PlayTarget,
    detail: TitleDetail?,
    position: Long,
    duration: Long,
    endsAt: String?,
    next: PlayTarget?,
    firstFocus: FocusRequester,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onNext: (PlayTarget) -> Unit,
    onSources: () -> Unit,
    onTitle: () -> Unit,
) {
    val episode = detail?.episodes?.firstOrNull { it.season == target.season && it.episode == target.episode }
    val facts = listOfNotNull(target.title.year, detail?.runtime?.takeIf { episode == null }, detail?.rating, detail?.genres?.take(2)?.joinToString(", ")?.ifEmpty { null })
    val about = episode?.overview ?: detail?.description
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.94f),
                    0.42f to Color.Black.copy(alpha = 0.82f),
                    0.7f to Color.Transparent,
                ),
            ),
    ) {
        Column(
            Modifier.fillMaxHeight().fillMaxWidth(0.46f).padding(start = 48.dp, top = 36.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(target.title.name, style = MaterialTheme.typography.displaySmall, color = Palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            episodeLine(target, detail)?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = Palette.text) }
            if (about != null) {
                Text(about, style = MaterialTheme.typography.bodyMedium, color = Palette.text.copy(alpha = 0.9f), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            // The actions follow the text, as on Netflix; spare space stays at the bottom.
            Spacer(Modifier.height(16.dp))
            val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
            val left = if (duration > 0) ((duration - position).coerceAtLeast(0) / 60_000).let { if (it < 1) "Under a minute left" else "$it min left" } else null
            // How far in, on its own line: the actions carry one label each.
            if (fraction > 0f && left != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp)) {
                    ProgressLine(fraction, Modifier.width(160.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(left, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                    if (endsAt != null) Text("  ·  $endsAt", style = MaterialTheme.typography.bodySmall, color = Palette.text)
                }
            }
            PanelAction(R.drawable.ic_play, "Resume playing", onResume, Modifier.focusRequester(firstFocus))
            PanelAction(R.drawable.ic_restart, "Play from beginning", onRestart)
            if (next != null) PanelAction(R.drawable.ic_skip_next, "Next episode  ·  ${episodeLabel(next.season, next.episode) ?: next.title.name}", { onNext(next) })
            PanelAction(R.drawable.ic_sources, "Other sources", onSources)
            // Back already leaves the player; this leaves it for the title's page, the way
            // the Resume screen does.
            PanelAction(R.drawable.ic_info, if (target.title.kind == Kind.Series) "Episodes and more" else "More about this film", onTitle)
        }
    }
}

@Composable
internal fun PanelAction(
    icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DenseListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier.width(380.dp),
        leadingContent = { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp)) },
        headlineContent = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        shape = ListItemDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Palette.text,
            focusedContainerColor = Palette.text,
            focusedContentColor = Palette.background,
        ),
        scale = ListItemDefaults.scale(focusedScale = 1f),
    )
}

/** A source in a few words for a note: quality, where it came from, audio. */
private fun sourceLabel(app: KinemaApp, s: StreamCandidate): String {
    val info = app.playback.info(s)
    val quality = (s.quality ?: info.resolution)?.let { if (it == "2160p") "4K" else it }
    return listOfNotNull(quality, info.source, info.audio).joinToString(" · ").ifEmpty { s.name.lines().first() }
}

/**
 * Top right, small, so the screen reads as loading rather than as an error: a
 * source is being tried in place of one that wouldn't start, or now plays.
 */
@Composable
private fun BoxScope.SourceNote(
    title: String,
    body: String,
    action: String? = null,
    focus: FocusRequester? = null,
    onAction: () -> Unit = {},
) {
    Column(
        Modifier
            .align(Alignment.TopEnd)
            .padding(end = 48.dp, top = 36.dp)
            .width(360.dp)
            .background(Palette.panel.copy(alpha = 0.94f), RoundedCornerShape(14.dp))
            .border(1.dp, Palette.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Palette.text)
            Text(body, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
        }
        if (action != null) {
            PillButton(action, null, modifier = if (focus != null) Modifier.focusRequester(focus) else Modifier, onClick = onAction)
        }
    }
}

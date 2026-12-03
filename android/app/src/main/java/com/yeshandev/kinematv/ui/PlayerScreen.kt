package com.yeshandev.kinematv.ui

import android.view.SurfaceView
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.SubtitleView
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.TitleDetail
import kotlinx.coroutines.delay
import uniffi.kinema_tv_core.Episode
import uniffi.kinema_tv_core.SeasonCount
import uniffi.kinema_tv_core.neighbours
import uniffi.kinema_tv_core.qualifiesWatched

/** What is drawn over the video. */
private enum class Overlay { None, Controls, Info }

private const val SEEK_STEP_MS = 10_000L
private const val CONTROLS_TIMEOUT_MS = 5_000L

/**
 * Player: watch, with resume and next episode.
 *
 * Remote keys: OK pauses and shows the controls; Left/Right seek 10 s; Back
 * while playing pauses and shows the title panel, and Back there leaves.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(app: KinemaApp, request: PlayRequest, onExit: () -> Unit, onNext: (PlayTarget) -> Unit) {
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
    // Bumped on every key press, so the controls stay up while you use them.
    var interaction by remember { mutableIntStateOf(0) }
    var subtitles by remember { mutableStateOf<SubtitleView?>(null) }

    val rootFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    val infoFocus = remember { FocusRequester() }
    val actionFocus = remember { FocusRequester() }

    val player = remember {
        val dataSource = OkHttpDataSource.Factory(Http.media)
        // Prefer the TV's hardware decoders; fall back to software ones Media3 bundles.
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setSeekBackIncrementMs(SEEK_STEP_MS)
            .setSeekForwardIncrementMs(SEEK_STEP_MS)
            .build()
            .apply {
                setMediaItem(
                    MediaItem.Builder()
                        .setUri(request.url)
                        .setMediaMetadata(MediaMetadata.Builder().setTitle("${target.title.name} ${target.label}").build())
                        .build(),
                )
                val saved = app.library.progress(target.title.id, target.season, target.episode)
                if (saved != null && !saved.watched && saved.positionMs > 5_000) seekTo(saved.positionMs)
                playWhenReady = true
                prepare()
            }
    }

    fun save() {
        val p = player.currentPosition
        val d = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        if (p <= 0 && d == null) return
        app.library.record(target.title.id, target.season, target.episode, p, d, watched = qualifiesWatched(p, d))
    }

    fun refreshTime() {
        position = player.currentPosition.coerceAtLeast(0)
        duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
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

    // Title details for the info panel and the next regular episode; usually already cached.
    LaunchedEffect(target) {
        val d = runCatching { app.catalog.detail(target.title) }.getOrNull() ?: return@LaunchedEffect
        detail = d
        if (target.season == null || target.episode == null) return@LaunchedEffect
        val counts = d.seasons.map { SeasonCount(it.toUInt(), d.episodesIn(it).size.toUInt()) }
        next = neighbours(counts, Episode(target.season.toUInt(), target.episode.toUInt())).next
            ?.let { PlayTarget(target.title, it.season.toInt(), it.episode.toInt()) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onCues(cueGroup: CueGroup) {
                subtitles?.setCues(cueGroup.cues)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    save()
                    app.library.record(target.title.id, target.season, target.episode, player.duration.coerceAtLeast(0), player.duration.takeIf { it > 0 }, watched = true)
                    overlay = Overlay.None
                    ended = true
                }
            }

            override fun onPlayerError(e: PlaybackException) {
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
                else -> rootFocus.requestFocus()
            }
        }
    }

    fun back() {
        when {
            finished -> onExit()
            overlay == Overlay.Controls -> overlay = Overlay.None
            overlay == Overlay.None -> openInfo()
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
                if (event.type != KeyEventType.KeyDown || finished) return@onPreviewKeyEvent false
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
                    Overlay.Info -> false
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
                    factory = { ctx -> SurfaceView(ctx).also { player.setVideoSurfaceView(it) } },
                    modifier = Modifier.aspectRatio(a),
                )
            }
        }
        AndroidView(
            factory = { ctx -> SubtitleView(ctx).also { subtitles = it } },
            modifier = Modifier.fillMaxSize(),
        )

        when (overlay) {
            Overlay.Controls -> Controls(
                title = target.title.name,
                subtitle = episodeLine(target, detail),
                playing = playing,
                position = position,
                duration = duration,
                next = next,
                seekFocus = seekFocus,
                onSeek = ::seekBy,
                onToggle = ::togglePause,
                onHide = { overlay = Overlay.None },
                onNext = { n -> save(); onNext(n) },
            )
            Overlay.Info -> InfoPanel(
                target = target,
                detail = detail,
                position = position,
                duration = duration,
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
                onNext = { n -> onNext(n) },
                onExit = onExit,
            )
            Overlay.None -> Unit
        }

        if (finished) {
            val message = error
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
                Text(
                    message ?: "Finished ${target.label.ifBlank { target.title.name }}",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (message != null) Palette.error else Palette.text,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val n = next
                    if (message == null && n != null) {
                        Button(onClick = { onNext(n) }, modifier = Modifier.focusRequester(actionFocus)) { Text("Next: ${n.label}") }
                        OutlinedButton(onClick = onExit) { Text("Back") }
                    } else {
                        Button(onClick = onExit, modifier = Modifier.focusRequester(actionFocus)) { Text("Back") }
                    }
                }
            }
        }
    }
}

/** "S1:E3 · Episode title" for an episode, null for a movie. */
private fun episodeLine(target: PlayTarget, detail: TitleDetail?): String? {
    val s = target.season ?: return null
    val e = target.episode ?: return null
    val name = detail?.episodes?.firstOrNull { it.season == s && it.episode == e }?.title
    return listOfNotNull("S$s:E$e", name).joinToString("  ·  ")
}

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Bottom controls: title, a seek bar (Left/Right seek, OK pauses), play/pause and next episode. */
@Composable
private fun Controls(
    title: String,
    subtitle: String?,
    playing: Boolean,
    position: Long,
    duration: Long,
    next: PlayTarget?,
    seekFocus: FocusRequester,
    onSeek: (Long) -> Unit,
    onToggle: () -> Unit,
    onHide: () -> Unit,
    onNext: (PlayTarget) -> Unit,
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
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Palette.muted, maxLines = 1)
            }
            SeekBar(position, duration, seekFocus, onSeek, onToggle, onHide)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ControlButton(if (playing) R.drawable.ic_pause else R.drawable.ic_play, if (playing) "Pause" else "Play", onToggle)
                ControlButton(R.drawable.ic_rewind, "Back 10 seconds") { onSeek(-SEEK_STEP_MS) }
                ControlButton(R.drawable.ic_forward, "Forward 10 seconds") { onSeek(SEEK_STEP_MS) }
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
    next: PlayTarget?,
    firstFocus: FocusRequester,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onNext: (PlayTarget) -> Unit,
    onExit: () -> Unit,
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
            PanelAction(R.drawable.ic_play, "Resume playing", onResume, Modifier.focusRequester(firstFocus), progress = fraction, trailing = left)
            PanelAction(R.drawable.ic_restart, "Play from beginning", onRestart)
            if (next != null) PanelAction(R.drawable.ic_skip_next, "Next episode  ·  ${next.label}", { onNext(next) })
            PanelAction(R.drawable.ic_close, "Exit player", onExit)
        }
    }
}

@Composable
private fun PanelAction(
    icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    trailing: String? = null,
) {
    DenseListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier.width(380.dp),
        leadingContent = { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp)) },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (progress != null && progress > 0f) {
                    Box(Modifier.width(64.dp).height(3.dp).background(Color.Gray.copy(alpha = 0.5f), CircleShape)) {
                        Box(Modifier.fillMaxWidth(progress).height(3.dp).background(Palette.accent, CircleShape))
                    }
                }
                if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelSmall)
            }
        },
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

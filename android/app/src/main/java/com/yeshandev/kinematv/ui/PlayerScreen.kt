package com.yeshandev.kinematv.ui

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.model.PlayTarget
import kotlinx.coroutines.delay
import uniffi.kinema_tv_core.Episode
import uniffi.kinema_tv_core.SeasonCount
import uniffi.kinema_tv_core.neighbours
import uniffi.kinema_tv_core.qualifiesWatched

/** Player: watch, with resume and next episode. */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(app: KinemaApp, request: PlayRequest, onExit: () -> Unit, onNext: (PlayTarget) -> Unit) {
    val context = LocalContext.current
    val target = request.target
    var error by remember { mutableStateOf<String?>(null) }
    var ended by remember { mutableStateOf(false) }
    var next by remember { mutableStateOf<PlayTarget?>(null) }
    val actionFocus = remember { FocusRequester() }

    val player = remember {
        val dataSource = OkHttpDataSource.Factory(Http.media)
        // Prefer the TV's hardware decoders; fall back to software ones Media3 bundles.
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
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
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        if (position <= 0 && duration == null) return
        app.library.record(
            target.title.id, target.season, target.episode,
            position, duration,
            watched = qualifiesWatched(position, duration),
        )
    }

    // The next regular episode, from the detail already loaded for this title.
    LaunchedEffect(target) {
        if (target.season == null || target.episode == null) return@LaunchedEffect
        val detail = runCatching { app.catalog.detail(target.title) }.getOrNull() ?: return@LaunchedEffect
        val counts = detail.seasons.map { SeasonCount(it.toUInt(), detail.episodesIn(it).size.toUInt()) }
        next = neighbours(counts, Episode(target.season.toUInt(), target.episode.toUInt())).next
            ?.let { PlayTarget(target.title, it.season.toInt(), it.episode.toInt()) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    save()
                    app.library.record(target.title.id, target.season, target.episode, player.duration.coerceAtLeast(0), player.duration.takeIf { it > 0 }, watched = true)
                    ended = true
                }
            }

            override fun onPlayerError(e: PlaybackException) {
                save()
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

    BackHandler { onExit() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                    useController = true
                    controllerShowTimeoutMs = 4_000
                    keepScreenOn = true
                    isFocusable = true
                    isFocusableInTouchMode = true
                    requestFocus()
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        val message = error
        if (message != null || ended) {
            LaunchedEffect(message, ended) { runCatching { actionFocus.requestFocus() } }
            Column(
                Modifier.align(Alignment.Center).background(Palette.surface.copy(alpha = 0.95f)).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(message ?: "Finished ${target.label}", style = MaterialTheme.typography.titleMedium, color = if (message != null) Palette.error else Palette.text)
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

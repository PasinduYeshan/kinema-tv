package com.yeshandev.kinematv.ui

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/** How long the video decoder waits for the player's surface before it starts without one. */
private const val SURFACE_WAIT_MS = 3_000L

/**
 * The player's renderers, with a video renderer that starts its decoder on the
 * screen's own surface (see [RealSurfaceVideoRenderer]). No extension video
 * renderers are used, as before.
 */
@UnstableApi
internal class KinemaRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        out.add(
            RealSurfaceVideoRenderer(
                MediaCodecVideoRenderer.Builder(context)
                    .setCodecAdapterFactory(codecAdapterFactory)
                    .setMediaCodecSelector(mediaCodecSelector)
                    .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                    .setEnableDecoderFallback(enableDecoderFallback)
                    .setEventHandler(eventHandler)
                    .setEventListener(eventListener)
                    .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
            ),
        )
    }
}

/**
 * A video renderer that starts its decoder only on the screen's own surface.
 *
 * The player creates its surface once the picture's shape is known, which is
 * after the decoder could start. Media3 would start it on a stand-in surface
 * and move it across later. Some TVs (Realtek and MediaTek chips among them)
 * set up their video layer from that first surface, and the screen then stays
 * green while the sound plays. Here the decoder waits for the real surface,
 * and the player stays buffering meanwhile, so the sound doesn't run ahead.
 * If the surface is overdue, it starts on a stand-in so playback never hangs,
 * and when the real surface comes it is released and started again on it,
 * not moved across. When the surface goes away (leaving the app), the decoder is released and
 * started again on the new surface.
 */
@UnstableApi
internal class RealSurfaceVideoRenderer(builder: MediaCodecVideoRenderer.Builder) : MediaCodecVideoRenderer(builder) {
    private val wait = SurfaceWait(SURFACE_WAIT_MS)

    override fun shouldUsePlaceholderSurface(codecInfo: MediaCodecInfo): Boolean =
        super.shouldUsePlaceholderSurface(codecInfo) && wait.allowStandIn(SystemClock.elapsedRealtime())

    override fun shouldUseDetachedSurface(codecInfo: MediaCodecInfo): Boolean =
        super.shouldUseDetachedSurface(codecInfo) && wait.allowStandIn(SystemClock.elapsedRealtime())

    override fun isReady(): Boolean {
        val ready = super.isReady()
        if (!ready || codec != null) return ready
        return !wait.holdReady(SystemClock.elapsedRealtime())
    }

    // Media3 asks this as each decoder starts: true makes a new surface restart the
    // decoder instead of moving it. It is asked earlier too, from
    // shouldUsePlaceholderSurface, where it stays false so the stand-in can be used.
    override fun codecNeedsSetOutputSurfaceWorkaround(name: String): Boolean =
        wait.restartOnSurface() || super.codecNeedsSetOutputSurfaceWorkaround(name)

    override fun onCodecInitialized(
        name: String,
        configuration: MediaCodecAdapter.Configuration,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        wait.onStarting()
        super.onCodecInitialized(name, configuration, initializedTimestampMs, initializationDurationMs)
        when (wait.onStarted()) {
            SurfaceWait.Start.STAND_IN -> Log.i(TAG, "Video decoder $name started on a stand-in surface; it restarts on the player's surface")
            SurfaceWait.Start.RESTARTED -> Log.i(TAG, "Video decoder $name restarted on the player's surface")
            SurfaceWait.Start.SURFACE -> Unit
        }
    }

    private companion object {
        const val TAG = "KinemaVideo"
    }
}

/**
 * When the video decoder may start without the screen's surface, and when the
 * player should wait for it. The clock starts at the first question.
 */
internal class SurfaceWait(private val limitMs: Long) {
    /** Where a decoder started: on the player's surface, on a stand-in, or again on the surface after a stand-in. */
    enum class Start { SURFACE, STAND_IN, RESTARTED }

    private var since = -1L
    private var started = false
    private var standIn = false
    private var starting = false
    private var restartPending = false

    /** A stand-in surface only when the real one is overdue, and never once the decoder has started. */
    fun allowStandIn(nowMs: Long): Boolean {
        val allow = !started && waited(nowMs) >= limitMs
        if (allow) standIn = true
        return allow
    }

    /** Before the first start, the player waits for the decoder, up to the limit. */
    fun holdReady(nowMs: Long): Boolean = !started && waited(nowMs) < limitMs

    /** A decoder is starting; called before Media3 asks [restartOnSurface] for it. */
    fun onStarting() {
        starting = true
    }

    /** Only the first decoder, if it started on a stand-in, restarts when the real surface comes. */
    fun restartOnSurface(): Boolean = starting && standIn && !started

    fun onStarted(): Start {
        val start = when {
            !started && standIn -> Start.STAND_IN
            restartPending -> Start.RESTARTED
            else -> Start.SURFACE
        }
        restartPending = start == Start.STAND_IN
        started = true
        starting = false
        return start
    }

    private fun waited(nowMs: Long): Long {
        if (since < 0) since = nowMs
        return nowMs - since
    }
}

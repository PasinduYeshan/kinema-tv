package com.yeshandev.kinematv.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import com.yeshandev.kinematv.R
import java.util.Locale

/** What the search microphone is doing. */
enum class Mic {
    Idle,
    Listening,

    /** It heard nothing it could make words of. */
    NotHeard,

    /** The microphone permission was refused. */
    NoPermission,

    /** The TV's speech service failed. */
    Failed,
}

@Stable
class VoiceSearch(
    /** False when the TV has no speech service; the screen then shows no microphone. */
    val available: Boolean,
    val state: Mic,
    /** Starts listening, asking for the microphone the first time. */
    val start: () -> Unit,
    /** Stops listening and keeps what was heard so far. */
    val stop: () -> Unit,
)

/**
 * Voice search through the TV's speech service, inside Kinema's own screen: the
 * words fill the search box as they are said. The service does the listening;
 * Kinema holds the microphone permission because the service records for it,
 * and keeps no audio.
 *
 * Google TV's own voice screen is not used: on Google TVs it hears the words but
 * does not hand them back to another app.
 */
@Composable
fun rememberVoiceSearch(onPartial: (String) -> Unit, onResult: (String) -> Unit): VoiceSearch {
    val context = LocalContext.current
    val available = remember(context) { SpeechRecognizer.isRecognitionAvailable(context) }
    val recognizer = remember(context) { if (available) SpeechRecognizer.createSpeechRecognizer(context) else null }
    var state by remember { mutableStateOf(Mic.Idle) }
    val partial by rememberUpdatedState(onPartial)
    val result by rememberUpdatedState(onResult)

    DisposableEffect(recognizer) {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                state = Mic.Listening
            }

            override fun onPartialResults(partialResults: Bundle?) {
                partialResults.firstWords()?.let(partial)
            }

            override fun onResults(results: Bundle?) {
                val words = results.firstWords()
                state = if (words == null) Mic.NotHeard else Mic.Idle
                words?.let(result)
            }

            override fun onError(error: Int) {
                state = when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Mic.NoPermission
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Mic.NotHeard
                    // Sent after a cancel.
                    SpeechRecognizer.ERROR_CLIENT -> Mic.Idle
                    else -> Mic.Failed
                }
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        onDispose { recognizer?.destroy() }
    }

    fun listen() {
        val r = recognizer ?: return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        r.cancel()
        state = Mic.Listening
        runCatching { r.startListening(intent) }.onFailure { state = Mic.Failed }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listen() else state = Mic.NoPermission
    }

    // Back while listening stops listening and stays on the screen.
    BackHandler(enabled = state == Mic.Listening) {
        recognizer?.cancel()
        state = Mic.Idle
    }

    return VoiceSearch(
        available = available,
        state = state,
        start = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (granted) listen() else ask.launch(Manifest.permission.RECORD_AUDIO)
        },
        stop = { if (state == Mic.Listening) recognizer?.stopListening() },
    )
}

private fun Bundle?.firstWords(): String? =
    this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.take(200)

/** The search microphone: accent-coloured with a pulsing ring while it listens. */
@Composable
fun MicButton(listening: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (listening) {
            val pulse by rememberInfiniteTransition(label = "mic").animateFloat(
                initialValue = 1f,
                targetValue = 1.4f,
                animationSpec = infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Reverse),
                label = "mic",
            )
            Box(Modifier.matchParentSize().scale(pulse).background(Palette.accent.copy(alpha = 0.25f), CircleShape))
        }
        IconButton(
            onClick = onClick,
            colors = if (listening) {
                IconButtonDefaults.colors(
                    containerColor = Palette.accent,
                    contentColor = Palette.onAccent,
                    focusedContainerColor = Palette.accent,
                    focusedContentColor = Palette.onAccent,
                )
            } else {
                IconButtonDefaults.colors()
            },
        ) {
            Icon(painterResource(R.drawable.ic_mic), contentDescription = if (listening) "Stop listening" else "Voice search")
        }
    }
}

/** The line under the search box for what the microphone is doing, or null when there is nothing to say. */
fun micMessage(state: Mic): Pair<String, Color>? = when (state) {
    Mic.Idle -> null
    Mic.Listening -> "Listening. Say a movie or show, or press the microphone to stop." to Palette.muted
    Mic.NotHeard -> "Didn't catch that. Press the microphone and say it again." to Palette.muted
    Mic.NoPermission -> "Kinema needs the microphone to hear you. Allow it in the TV's Settings, Apps, Kinema, Permissions." to Palette.error
    Mic.Failed -> "Voice search isn't working right now. Type the name instead." to Palette.error
}

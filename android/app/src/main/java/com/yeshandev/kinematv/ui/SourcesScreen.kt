package com.yeshandev.kinematv.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.data.SavedRelease
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.StreamCandidate
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val QUALITY_RANK = mapOf("2160p" to 4, "1080p" to 3, "720p" to 2, "480p" to 1)

/** Sources: pick one stream to play. */
@Composable
fun SourcesScreen(app: KinemaApp, target: PlayTarget, onPlay: (PlayRequest) -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val prefs by app.settings.state.collectAsState()
    val scope = rememberCoroutineScope()
    var streams by remember { mutableStateOf<List<StreamCandidate>?>(null) }
    var liked by remember { mutableStateOf<StreamCandidate?>(null) }
    var omitted by remember { mutableStateOf(0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var playError by remember { mutableStateOf<String?>(null) }
    var preparing by remember { mutableStateOf<StreamCandidate?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val firstFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }

    BackHandler(enabled = preparing != null) {
        job?.cancel()
        preparing = null
    }

    if (!app.playback.debridReady()) {
        LaunchedEffect(Unit) { runCatching { settingsFocus.requestFocus() } }
        Message(
            "Add your ${prefs.debrid.label} token to play",
            "Kinema plays sources through your own debrid account. Add the token in Settings, then come back.",
            action = "Open Settings",
            onAction = onSettings,
            focus = settingsFocus,
        )
        return
    }

    LaunchedEffect(target, attempt) {
        loadError = null
        try {
            val result = app.playback.sources(target)
            omitted = result.omitted
            val sorted = result.streams.sortedWith(
                compareByDescending<StreamCandidate> { QUALITY_RANK[it.quality] ?: 0 }.thenByDescending { it.seeders ?: -1 },
            )
            // For a series, a release like the last one played may go first.
            val reference = if (target.season != null) app.library.state.value.lastRelease[target.title.id] else null
            liked = app.playback.likeRelease(reference, sorted)?.let { sorted[it] }
            streams = liked?.let { listOf(it) + (sorted - it) } ?: sorted
        } catch (e: Exception) {
            loadError = e.message ?: "Couldn't load sources."
        }
    }

    fun play(stream: StreamCandidate) {
        playError = null
        preparing = stream
        job = scope.launch {
            try {
                val resolved = app.playback.resolve(target, stream)
                if (target.season != null) {
                    app.library.rememberRelease(target.title.id, SavedRelease(stream.name, stream.filename ?: resolved.fileName, resolved.file.size))
                }
                app.library.touch(target.title)
                if (app.settings.state.value.externalPlayer) {
                    // The user chose an external player: it receives the debrid link.
                    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(resolved.url), "video/*")
                        .putExtra("title", "${target.title.name} ${target.label}")
                    try {
                        context.startActivity(intent)
                    } catch (e: ActivityNotFoundException) {
                        playError = "No video player app is installed. Install one (for example VLC) or turn off External player in Settings."
                    }
                } else {
                    onPlay(PlayRequest(target, resolved.url, stream, resolved.fileName))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                playError = e.message ?: "Couldn't prepare this stream."
            } finally {
                preparing = null
            }
        }
    }

    // Focus the best source once the list arrives (not from a lazy item, which may never compose).
    LaunchedEffect(streams) {
        if (!streams.isNullOrEmpty()) {
            kotlinx.coroutines.delay(100)
            runCatching { firstFocus.requestFocus() }
        }
    }

    val heading = if (target.season != null) "${target.title.name} · ${target.label}" else target.title.name
    val list = streams
    LazyColumn(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(heading, style = MaterialTheme.typography.headlineSmall, color = Palette.text)
                Text(
                    "Sources from ${prefs.indexer.label}, played through ${prefs.debrid.label}. Sizes and seeders are hints from the indexer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.muted,
                )
                preparing?.let { Text("Preparing on ${prefs.debrid.label}… This can take up to a minute. Press Back to cancel.", color = Palette.accent) }
                playError?.let { Text(it, color = Palette.error) }
            }
        }
        when {
            loadError != null -> item { Message("Couldn't load sources", loadError, action = "Try again", onAction = { attempt++ }) }
            list == null -> item { Loading("Finding sources…") }
            list.isEmpty() -> item {
                Message(
                    "No sources found",
                    "${prefs.indexer.label} has nothing for this ${if (target.season != null) "episode" else "title"}" +
                        (if (omitted > 0) " ($omitted direct links skipped)" else "") + ". Try the other indexer in Settings.",
                )
            }
            else -> {
                itemsIndexed(list, key = { _, s -> "${s.infoHash}:${s.fileIndex}" }) { index, s ->
                    SourceRow(app, s, like = s == liked, enabled = preparing == null, onClick = { play(s) }, modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
                }
            }
        }
    }
}

@Composable
private fun SourceRow(app: KinemaApp, s: StreamCandidate, like: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val info = remember(s) { app.playback.info(s) }
    val lines = s.name.lines().filter { it.isNotBlank() }
    val facts = listOfNotNull(
        formatSize(s.size),
        s.seeders?.let { "$it seeders" },
        info.codec,
        info.audio,
        "HDR".takeIf { info.hdr },
        info.languages.take(3).joinToString(" ").ifEmpty { null },
        info.tracker,
    )
    ListItem(
        selected = false,
        enabled = enabled,
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        overlineContent = if (like) ({ Text("Like the last episode you played", color = Palette.accent) }) else null,
        headlineContent = {
            Text(
                listOfNotNull(s.quality ?: info.resolution, lines.firstOrNull()).joinToString("  ·  "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = { Text(facts.joinToString("  ·  "), maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

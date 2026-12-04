package com.yeshandev.kinematv.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.data.SavedRelease
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.StreamCandidate
import uniffi.kinema_tv_core.ReleaseInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val QUALITY_RANK = mapOf("2160p" to 4, "1080p" to 3, "720p" to 2, "480p" to 1)

// Widths of the quality, size and seeders columns, shared by the header and the rows.
private val QUALITY_W = 64.dp
private val SIZE_W = 72.dp
private val SEEDERS_W = 72.dp

/** The label shown in the quality column and on the filters: 2160p reads as 4K. */
private fun qualityLabel(s: StreamCandidate, info: ReleaseInfo): String =
    when (val q = s.quality ?: info.resolution) {
        "2160p" -> "4K"
        null -> "Other"
        else -> q
    }

/** Filters offered on a TV: 4K, 1080p and 720p, with anything lower or unknown under Other. */
private val FILTERS = setOf("4K", "1080p", "720p")
private fun filterOf(label: String?): String = label?.takeIf { it in FILTERS } ?: "Other"

/** Sources: pick one stream to play. */
@Composable
fun SourcesScreen(app: KinemaApp, target: PlayTarget, onPlay: (PlayRequest) -> Unit, onSettings: () -> Unit, autoPlay: Boolean = false) {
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
    // Quality filter: null shows every source.
    var filter by remember { mutableStateOf<String?>(null) }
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
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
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

    // From the next-episode countdown: start the release like the last one played, when
    // there is one. Without one the list stays up to pick from.
    var autoStarted by remember { mutableStateOf(false) }
    LaunchedEffect(liked) {
        val like = liked
        if (autoPlay && like != null && !autoStarted) {
            autoStarted = true
            play(like)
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
    val labels = remember(list) { list.orEmpty().associateWith { qualityLabel(it, app.playback.info(it)) } }
    // Filters in the list's own order (best quality first), only when there is a choice.
    val qualities = labels.values.map(::filterOf).distinct().takeIf { it.size > 1 }.orEmpty()
    val shown = list?.filter { filter == null || filterOf(labels[it]) == filter }
    LazyColumn(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(heading, style = MaterialTheme.typography.headlineSmall, color = Palette.text)
                        Text(
                            "Sources from ${prefs.indexer.label} · played through ${prefs.debrid.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Palette.muted,
                        )
                    }
                    if (qualities.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.chips)) {
                            (listOf<String?>(null) + qualities).forEach { q ->
                                FilterChip(
                                    selected = filter == q,
                                    onClick = { filter = q },
                                    colors = chipColors(),
                                ) { Text(q ?: "All") }
                            }
                        }
                    }
                }
                preparing?.let { Text("Preparing on ${prefs.debrid.label}… This can take up to a minute. Press Back to cancel.", color = Palette.accent) }
                playError?.let { Text(it, color = Palette.error) }
                if (!shown.isNullOrEmpty()) ColumnHeader()
            }
        }
        when {
            loadError != null -> item { Message("Couldn't load sources", loadError, action = "Try again", onAction = { attempt++ }) }
            shown == null -> item { Loading("Finding sources…") }
            shown.isEmpty() -> item {
                Message(
                    "No sources found",
                    "${prefs.indexer.label} has nothing for this ${if (target.season != null) "episode" else "title"}" +
                        (if (omitted > 0) " ($omitted direct links skipped)" else "") + ". Try the other indexer in Settings.",
                )
            }
            else -> {
                itemsIndexed(shown, key = { _, s -> "${s.infoHash}:${s.fileIndex}" }) { index, s ->
                    SourceRow(
                        app, s, labels[s].orEmpty(),
                        like = s == liked,
                        enabled = preparing == null,
                        onClick = { play(s) },
                        modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }
        }
    }
}

private val HeaderStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)

@Composable
private fun ColumnHeader() {
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("QUALITY", Modifier.width(QUALITY_W), style = HeaderStyle, color = Palette.muted)
        Text("RELEASE", Modifier.weight(1f), style = HeaderStyle, color = Palette.muted)
        Text("SIZE", Modifier.width(SIZE_W), style = HeaderStyle, color = Palette.muted, textAlign = TextAlign.End)
        Text("SEEDERS", Modifier.width(SEEDERS_W), style = HeaderStyle, color = Palette.muted, textAlign = TextAlign.End)
    }
}

/** A small label. HDR formats are filled with the accent so they stand out. */
@Composable
private fun Badge(text: String, background: Color, color: Color) {
    Box(
        Modifier.height(20.dp).background(background, RoundedCornerShape(5.dp)).padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

@Composable
private fun SourceRow(app: KinemaApp, s: StreamCandidate, quality: String, like: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val info = remember(s) { app.playback.info(s) }
    val title = s.name.lines().firstOrNull { it.isNotBlank() }.orEmpty()
    val tags = listOfNotNull(
        info.audio,
        info.codec,
        info.source,
        info.languages.take(3).joinToString(" ").ifEmpty { null },
        info.tracker,
    )
    var focused by remember { mutableStateOf(false) }
    // On the light focus fill, badges and the accent need darker shades to stay readable.
    val tagBg = if (focused) Color(0xFFDCDDE2) else Palette.surfaceHigh
    val tagFg = if (focused) Color(0xFF2A2C33) else Color(0xFFC9CCD4)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Palette.text,
            focusedContainerColor = Palette.text,
            focusedContentColor = Palette.background,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Palette.muted,
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Palette.accent))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.width(QUALITY_W)) {
                Badge(quality, if (focused) Palette.background else Palette.surfaceHigh, Palette.accent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (like) {
                    Text(
                        "LIKE THE LAST EPISODE YOU PLAYED",
                        style = HeaderStyle,
                        color = if (focused) Color(0xFF8A5A00) else Palette.accent,
                    )
                }
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (info.hdr.isNotEmpty() || tags.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        info.hdr.forEach { Badge(it, Palette.accent, Palette.onAccent) }
                        tags.forEach { Badge(it, tagBg, tagFg) }
                    }
                }
            }
            Text(formatSize(s.size) ?: "–", Modifier.width(SIZE_W), fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End, maxLines = 1)
            Text(
                s.seeders?.toString() ?: "–",
                Modifier.width(SEEDERS_W),
                fontSize = 14.sp,
                textAlign = TextAlign.End,
                maxLines = 1,
                color = if (focused) Palette.background else Palette.muted,
            )
        }
    }
}

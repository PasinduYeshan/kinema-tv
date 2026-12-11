package com.yeshandev.kinematv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.core.Subtitle
import com.yeshandev.kinematv.core.languageName

/** A row in the track panel. `key` is the player track's ID, or null for "Off". */
class TrackRow(val key: Long?, val primary: String, val detail: String?, val selected: Boolean)

/** The list key of the Off row, whose track key is null. */
private const val OFF_KEY = -1L

/** Shade from the right so the panel reads over any picture. */
@Composable
private fun RightShade(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    0.3f to Color.Transparent,
                    0.55f to Color.Black.copy(alpha = 0.85f),
                    1f to Color.Black.copy(alpha = 0.94f),
                ),
            ),
        contentAlignment = Alignment.CenterEnd,
    ) { content() }
}

/**
 * Audio and subtitles in two centred columns over the dimmed picture. OK picks
 * a track and the panel stays open, so both can be set; Back closes it.
 */
@Composable
fun TracksPanel(
    header: String,
    subtitles: List<TrackRow>,
    audio: List<TrackRow>,
    styleLabel: String,
    firstFocus: FocusRequester,
    onSubtitle: (Long?) -> Unit,
    onAudio: (Long) -> Unit,
    onSearch: () -> Unit,
    onStyle: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color(0xDB08090C))) {
        Column(
            Modifier.fillMaxSize().padding(top = 40.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(header, style = MaterialTheme.typography.bodyMedium, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(56.dp)) {
                Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Audio", style = MaterialTheme.typography.titleLarge, color = Palette.text, modifier = Modifier.padding(start = 16.dp))
                    if (audio.isEmpty()) {
                        Text("No audio tracks this TV can play.", style = MaterialTheme.typography.bodyMedium, color = Palette.muted, modifier = Modifier.padding(start = 16.dp))
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                        itemsIndexed(audio, key = { _, row -> row.key ?: OFF_KEY }) { _, row -> Choice(row, Modifier) { row.key?.let(onAudio) } }
                    }
                }
                Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Subtitles", style = MaterialTheme.typography.titleLarge, color = Palette.text, modifier = Modifier.padding(start = 16.dp))
                    val focusAt = subtitles.indexOfFirst { it.selected }.coerceAtLeast(0)
                    // Start scrolled to the chosen row, so it is composed and can take focus.
                    val list = rememberLazyListState(initialFirstVisibleItemIndex = focusAt)
                    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                        itemsIndexed(subtitles, key = { _, row -> row.key ?: OFF_KEY }) { i, row ->
                            Choice(row, if (i == focusAt) Modifier.focusRequester(firstFocus) else Modifier) { onSubtitle(row.key) }
                        }
                        item {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(Color(0xFF2A2D35)))
                        }
                        item { PanelRow(R.drawable.ic_search, "Find more online", "OpenSubtitles", Modifier, onSearch) }
                        item { PanelRow(R.drawable.ic_captions, "Style", styleLabel, Modifier, onStyle) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Choice(row: TrackRow, modifier: Modifier, onClick: () -> Unit) {
    PanelRow(if (row.selected) R.drawable.ic_check else null, row.primary, row.detail, modifier, onClick)
}

@Composable
internal fun PanelRow(icon: Int?, primary: String, detail: String?, modifier: Modifier, onClick: () -> Unit) {
    DenseListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        leadingContent = {
            Box(Modifier.size(20.dp)) {
                if (icon != null) Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
            }
        },
        headlineContent = { Text(primary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = detail?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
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

sealed interface SubtitleSearch {
    data object Searching : SubtitleSearch
    data class Failed(val message: String, val settings: Boolean = false) : SubtitleSearch
    data class Found(val results: List<Subtitle>, val downloading: ULong? = null, val error: String? = null) : SubtitleSearch
}

/** OpenSubtitles results for what is playing, best first. OK downloads and shows one. */
@Composable
fun SubtitleSearchPanel(
    what: String,
    languages: String,
    state: SubtitleSearch,
    firstFocus: FocusRequester,
    onPick: (Subtitle) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    RightShade {
        Column(
            Modifier.fillMaxHeight().fillMaxWidth(0.5f).padding(top = 40.dp, bottom = 32.dp, end = 48.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Subtitles for $what", style = MaterialTheme.typography.titleMedium, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("From OpenSubtitles in $languages", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
            when (state) {
                SubtitleSearch.Searching -> Text("Searching…", style = MaterialTheme.typography.bodyMedium, color = Palette.text)
                is SubtitleSearch.Failed -> {
                    Text(state.message, style = MaterialTheme.typography.bodyMedium, color = Palette.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                        if (!state.settings) {
                            OutlinedButton(onClick = onRetry, modifier = Modifier.focusRequester(firstFocus)) { Text("Try again") }
                            OutlinedButton(onClick = onBack) { Text("Back") }
                        } else {
                            OutlinedButton(onClick = onBack, modifier = Modifier.focusRequester(firstFocus)) { Text("Back") }
                        }
                    }
                }
                is SubtitleSearch.Found -> {
                    state.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.error) }
                    if (state.results.isEmpty()) {
                        Text("No subtitles found in these languages. Add languages in Settings › Subtitles and audio.", style = MaterialTheme.typography.bodyMedium, color = Palette.text)
                        OutlinedButton(onClick = onBack, modifier = Modifier.focusRequester(firstFocus)) { Text("Back") }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                        itemsIndexed(state.results, key = { _, s -> s.fileId.toLong() }) { i, s ->
                            val busy = state.downloading == s.fileId
                            PanelRow(
                                icon = null,
                                primary = resultTitle(s),
                                detail = if (busy) "Downloading…" else resultDetail(s),
                                modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                            ) { if (state.downloading == null) onPick(s) }
                        }
                    }
                }
            }
        }
    }
}

private fun resultTitle(s: Subtitle): String {
    val parts = mutableListOf(languageName(s.language) ?: s.language.uppercase())
    if (s.hearingImpaired) parts += "SDH"
    if (s.foreignPartsOnly) parts += "Foreign parts only"
    if (s.moviehashMatch) parts += "Matches this file"
    return parts.joinToString(" · ")
}

private fun resultDetail(s: Subtitle): String {
    val parts = mutableListOf<String>()
    s.release.trim().ifEmpty { s.fileName }?.let { parts += it }
    if (s.aiTranslated) parts += "AI translated"
    parts += when {
        s.downloadCount >= 1_000_000u -> "${s.downloadCount / 1_000_000u}M downloads"
        s.downloadCount >= 1_000u -> "${s.downloadCount / 1_000u}k downloads"
        else -> "${s.downloadCount} downloads"
    }
    return parts.joinToString(" · ")
}

package com.yeshandev.kinematv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.res.painterResource
import androidx.tv.material3.Icon
import com.yeshandev.kinematv.R
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.data.LibraryData
import com.yeshandev.kinematv.data.progressKey
import com.yeshandev.kinematv.model.EpisodeInfo
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.TitleRef
import uniffi.kinema_tv_core.Checkpoint
import uniffi.kinema_tv_core.Episode
import uniffi.kinema_tv_core.Mark
import uniffi.kinema_tv_core.SeasonCount
import uniffi.kinema_tv_core.continueEpisode
import uniffi.kinema_tv_core.defaultSeason

/** Detail: decide to watch this title (or episode). */
@Composable
fun DetailScreen(app: KinemaApp, ref: TitleRef, onPlay: (PlayTarget) -> Unit, onOpenTitle: (TitleRef) -> Unit) {
    var detail by remember { mutableStateOf<TitleDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val library by app.library.state.collectAsState()

    LaunchedEffect(ref.id, attempt) {
        error = null
        try {
            detail = app.catalog.detail(ref)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Couldn't load this title."
        }
    }

    val d = detail
    when {
        error != null && d == null -> Message("Couldn't load ${ref.name}", error, action = "Try again", onAction = { attempt++ })
        d == null -> Loading("Loading ${ref.name}…")
        else -> DetailBody(app, d, library, onPlay)
    }
}

@Composable
private fun DetailBody(app: KinemaApp, d: TitleDetail, library: LibraryData, onPlay: (PlayTarget) -> Unit) {
    val title = d.ref
    val playFocus = remember { FocusRequester() }
    val inLibrary = library.titles.any { it.title.id == title.id }
    val seasons = d.seasons
    val counts = remember(d) { seasons.map { s -> SeasonCount(s.toUInt(), d.episodesIn(s).size.toUInt()) } }

    val continueAt = remember(d, library) { continuePoint(d, library) }
    var season by remember(d) {
        mutableStateOf(defaultSeason(null, continueAt, counts)?.toInt() ?: seasons.firstOrNull())
    }

    val primaryTarget: PlayTarget? = when {
        title.imdbId == null -> null
        title.kind == Kind.Movie -> PlayTarget(title)
        continueAt != null -> PlayTarget(title, continueAt.season.toInt(), continueAt.episode.toInt())
        else -> d.episodes.filter { it.season > 0 }.minWithOrNull(compareBy({ it.season }, { it.episode }))
            ?.let { PlayTarget(title, it.season, it.episode) }
    }
    val primaryLabel = when {
        primaryTarget == null -> null
        title.kind == Kind.Movie -> if ((library.progress[title.id]?.positionMs ?: 0) > 0 && library.progress[title.id]?.watched != true) "Resume" else "Play"
        continueAt != null -> "Continue ${primaryTarget.label}"
        else -> "Play ${primaryTarget.label}"
    }

    LaunchedEffect(d.ref.id) {
        app.library.touch(title)
        runCatching { playFocus.requestFocus() }
    }

    Box(Modifier.fillMaxSize()) {
        if (d.background != null) {
            AsyncImage(
                model = d.background,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(0.35f),
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(listOf(Palette.background, Palette.background.copy(alpha = 0.85f), Palette.background.copy(alpha = 0.2f))),
            ),
        )
        LazyColumn(contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 36.dp, bottom = 36.dp)) {
            item {
                Column(Modifier.fillMaxWidth(0.62f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(title.name, style = MaterialTheme.typography.displaySmall, color = Palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val facts = listOfNotNull(title.year, d.runtime, d.rating, d.genres.take(3).joinToString(", ").ifEmpty { null })
                    Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                    d.description?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.text, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                        if (primaryTarget != null && primaryLabel != null) {
                            Button(onClick = { onPlay(primaryTarget) }, modifier = Modifier.focusRequester(playFocus)) { Text(primaryLabel) }
                        }
                        OutlinedButton(
                            onClick = { app.library.toggle(title) },
                            modifier = if (primaryTarget == null) Modifier.focusRequester(playFocus) else Modifier,
                        ) {
                            Icon(painterResource(if (inLibrary) R.drawable.ic_check else R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (inLibrary) "In watchlist" else "Watchlist")
                        }
                        if (title.kind == Kind.Movie && primaryTarget != null) {
                            val watched = library.progress[title.id]?.watched == true
                            OutlinedButton(onClick = { app.library.setWatched(title.id, null, null, !watched) }) {
                                Text(if (watched) "Mark unwatched" else "Mark watched")
                            }
                        }
                    }
                    if (title.imdbId == null) {
                        Text("No IMDb ID is known for this title, so sources can't be looked up.", color = Palette.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (title.kind == Kind.Series && seasons.isNotEmpty() && title.imdbId != null) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 28.dp, bottom = 8.dp)) {
                        items(seasons) { s ->
                            FilterChip(selected = s == season, onClick = { season = s }, colors = chipColors()) {
                                Text(if (s == 0) "Specials" else "Season $s")
                            }
                        }
                    }
                }
                val episodes = season?.let { d.episodesIn(it) }.orEmpty()
                items(episodes, key = { "${it.season}:${it.episode}" }) { e ->
                    EpisodeRow(app, title, e, library, onPlay)
                }
                item {
                    Text("Hold OK on an episode to mark it watched or unwatched.", color = Palette.muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 12.dp))
                }
            }
            item {
                Text(
                    "Data from " + d.sources.joinToString(" and "),
                    color = Palette.muted,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        }
    }
}

/** Where a series continues, from kinema-core: the latest unfinished episode, else the next unwatched. Null for a movie. */
fun continuePoint(d: TitleDetail, library: LibraryData): Episode? {
    val title = d.ref
    val counts = d.seasons.map { s -> SeasonCount(s.toUInt(), d.episodesIn(s).size.toUInt()) }
    if (title.kind != Kind.Series || counts.isEmpty()) return null
    // Every known episode, so the one after the latest watched counts as unwatched, not unknown.
    val marks = d.episodes.map { e ->
        Mark(e.season.toUInt(), e.episode.toUInt(), library.progress[progressKey(title.id, e.season, e.episode)]?.watched == true)
    }
    val checkpoints = d.episodes.mapNotNull { e ->
        library.progress[progressKey(title.id, e.season, e.episode)]
            ?.takeIf { !it.watched && it.positionMs > 0 }
            ?.let { Checkpoint(e.season.toUInt(), e.episode.toUInt(), it.updatedAt) }
    }
    val point = continueEpisode(marks, checkpoints, counts) ?: return null
    // kinema-core counts episodes as 1..N per season. When a season is numbered otherwise
    // (absolute numbering, gaps), it can name one that doesn't exist: continue from the
    // real list instead, after the latest watched episode.
    if (d.episodes.any { it.season == point.season.toInt() && it.episode == point.episode.toInt() }) return point
    fun watched(e: EpisodeInfo) = library.progress[progressKey(title.id, e.season, e.episode)]?.watched == true
    val regular = d.episodes.filter { it.season > 0 }.sortedWith(compareBy({ it.season }, { it.episode }))
    val last = regular.lastOrNull(::watched)
    val next = (if (last == null) regular.firstOrNull() else d.episodeAfter(last.season, last.episode)) ?: return null
    return Episode(next.season.toUInt(), next.episode.toUInt())
}

@Composable
private fun EpisodeRow(app: KinemaApp, title: TitleRef, e: EpisodeInfo, library: LibraryData, onPlay: (PlayTarget) -> Unit) {
    val p = library.progress[progressKey(title.id, e.season, e.episode)]
    val status = when {
        p?.watched == true -> "Watched"
        p != null && p.positionMs > 0 && p.durationMs != null -> "${(p.positionMs * 100 / p.durationMs)}% watched"
        else -> null
    }
    ListItem(
        selected = false,
        onClick = { onPlay(PlayTarget(title, e.season, e.episode)) },
        onLongClick = { app.library.setWatched(title.id, e.season, e.episode, p?.watched != true) },
        modifier = Modifier.fillMaxWidth(0.7f),
        headlineContent = { Text("${e.episode}. ${e.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = e.overview?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                status?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Palette.accent) }
                e.released?.let { Text(it.take(10), style = MaterialTheme.typography.labelSmall) }
            }
        },
        leadingContent = if (e.thumbnail != null) {
            {
                AsyncImage(
                    model = e.thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.width(112.dp).height(63.dp),
                )
            }
        } else null,
    )
}

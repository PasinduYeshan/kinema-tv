@file:OptIn(ExperimentalFoundationApi::class)

package com.yeshandev.kinematv.ui

import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import com.yeshandev.kinematv.data.episodeLabel
import com.yeshandev.kinematv.data.timeLeft
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.data.LibraryData
import com.yeshandev.kinematv.model.EpisodeInfo
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.Release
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
fun DetailScreen(app: KinemaApp, ref: TitleRef, onPlay: (PlayTarget) -> Unit, onSources: (PlayTarget) -> Unit, onOpenTitle: (TitleRef) -> Unit) {
    // What is already known draws on the first frame: a title opened before, or one
    // prefetched while its card had focus.
    var detail by remember { mutableStateOf(app.catalog.knownDetail(ref)) }
    var complete by remember { mutableStateOf(app.catalog.hasDetail(ref)) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val library by app.library.state.collectAsState()

    LaunchedEffect(ref.id, attempt) {
        if (complete) return@LaunchedEffect
        error = null
        try {
            app.catalog.detailUpdates(ref).collect { detail = it }
            complete = true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Couldn't load this title."
        }
    }

    val d = detail
    when {
        error != null && d == null -> Message("Couldn't load ${ref.name}", error, action = "Try again", onAction = { attempt++ })
        d == null -> DetailPlaceholder(ref)
        else -> DetailBody(app, d, complete, library, onPlay, onSources)
    }
}

/** The card's own title and year where the page will be, while the first provider answers. */
@Composable
private fun DetailPlaceholder(ref: TitleRef) {
    Column(
        Modifier.fillMaxSize().background(Palette.background).padding(start = 48.dp, end = 48.dp, top = 48.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(ref.name, style = MaterialTheme.typography.displaySmall, color = Palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.55f))
        Text(listOfNotNull(ref.year, "Loading…").joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
    }
}

@Composable
private fun DetailBody(app: KinemaApp, d: TitleDetail, complete: Boolean, library: LibraryData, onPlay: (PlayTarget) -> Unit, onSources: (PlayTarget) -> Unit) {
    val title = d.ref
    val playFocus = remember { FocusRequester() }
    var playFocusedOnce by remember { mutableStateOf(false) }
    val moreFocus = remember { FocusRequester() }
    val inLibrary = library.titles.any { it.title.id == title.id }
    val seasons = d.seasons
    val counts = remember(d) { seasons.map { s -> SeasonCount(s.toUInt(), d.episodesIn(s).size.toUInt()) } }
    val scope = rememberCoroutineScope()
    val page = rememberLazyListState()
    var showMore by remember { mutableStateOf(false) }

    val continueAt = remember(d, library) { continuePoint(d, library) }
    // Kept while the rest of the title loads: only a new season list resets it.
    var season by remember(title.id, seasons) {
        mutableStateOf(defaultSeason(null, continueAt, counts)?.toInt() ?: seasons.firstOrNull())
    }

    // Not out yet: no sources exist, so the page offers the date instead of Play.
    val notOut = remember(title.released, title.year) { Release.notOutYet(title, Release.today()) }
    val primaryTarget: PlayTarget? = when {
        notOut -> null
        title.imdbId == null -> null
        title.kind == Kind.Movie -> PlayTarget(title)
        continueAt != null -> PlayTarget(title, continueAt.season.toInt(), continueAt.episode.toInt())
        else -> d.episodes.filter { it.season > 0 }.minWithOrNull(compareBy({ it.season }, { it.episode }))
            ?.let { PlayTarget(title, it.season, it.episode) }
    }
    val primaryProgress = primaryTarget?.let { library.entry(title.id, it.season, it.episode) }
    val resuming = primaryProgress != null && !primaryProgress.watched && primaryProgress.positionMs > 0
    val primaryLabel = when {
        primaryTarget == null -> null
        title.kind == Kind.Movie -> if (resuming) "Resume" else "Play"
        continueAt != null -> "Continue ${episodeLabel(primaryTarget.season, primaryTarget.episode)}"
        else -> "Play ${episodeLabel(primaryTarget.season, primaryTarget.episode)}"
    }
    val primaryFraction = primaryProgress?.takeIf { resuming }?.durationMs?.takeIf { it > 0 }?.let { (primaryProgress.positionMs.toFloat() / it).coerceIn(0f, 1f) }
    val primaryLeft = primaryProgress?.takeIf { resuming }?.durationMs?.let { timeLeft((it - primaryProgress.positionMs).coerceAtLeast(0)) }

    val playBest = app.settings.state.collectAsState().value.playMode != com.yeshandev.kinematv.data.PlayMode.List
    LaunchedEffect(d.ref.id) { app.library.touch(title) }
    // Focus starts on the first button, and moves to Play when the episodes arrive and
    // name one, if it is still on the button row.
    var buttonsFocused by remember { mutableStateOf(false) }
    val hasPlay = primaryTarget != null
    LaunchedEffect(d.ref.id, hasPlay) {
        if (!playFocusedOnce || buttonsFocused) runCatching { playFocus.requestFocus() }
        playFocusedOnce = true
    }
    BackHandler(enabled = showMore) { showMore = false }
    // Back from More info: focus returns to its button (not on first show, where Play has it).
    var moreOpened by remember { mutableStateOf(false) }
    LaunchedEffect(showMore) {
        if (showMore) moreOpened = true else if (moreOpened) runCatching { moreFocus.requestFocus() }
    }

    val episodes = remember(d, season) { season?.let { d.episodesIn(it) }.orEmpty() }
    // The episode the details under the row describe: the focused card, else where you'd continue.
    var focusedEpisode by remember(episodes) {
        mutableStateOf(episodes.firstOrNull { it.season == primaryTarget?.season && it.episode == primaryTarget?.episode } ?: episodes.firstOrNull())
    }
    val showEpisodes = title.kind == Kind.Series && seasons.isNotEmpty() && title.imdbId != null
    // Up from the episodes and Down from the buttons land on the season shown, not on
    // whichever tab is nearest: tabs switch season on focus, so passing one would switch it.
    val tabFocus = remember(seasons) { seasons.associateWith { FocusRequester() } }
    val seasonTab = season?.let { tabFocus[it] }

    Box(Modifier.fillMaxSize().background(Palette.background)) {
        // The backdrop stays still while you move around the page: changing a full-screen
        // image on every key press is what makes TV pages stutter.
        if (d.background != null) {
            // Drawn once into its own layer: the image and both fades are then a single
            // texture each frame, instead of three large fills the TV's GPU redoes while
            // the episode row scrolls.
            Box(
                Modifier.align(Alignment.TopEnd).fillMaxWidth(0.72f).fillMaxHeight(0.72f)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
            ) {
                AsyncImage(
                    model = d.background,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(0f to Palette.background, 0.35f to Palette.background.copy(alpha = 0.55f), 0.7f to Color.Transparent),
                    ),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0.55f to Color.Transparent, 1f to Palette.background),
                    ),
                )
            }
        }
        // The page scrolls itself (to the hero or to the episodes), so a focus move only
        // scrolls when the focused item is off screen. The episode row keeps the TV default.
        val rowSpec = LocalBringIntoViewSpec.current
        CompositionLocalProvider(LocalBringIntoViewSpec provides OnlyWhenHidden) {
        LazyColumn(state = page, contentPadding = PaddingValues(bottom = 36.dp)) {
            item {
                Column(
                    Modifier.padding(start = 48.dp, end = 48.dp, top = 48.dp).onFocusChanged { if (it.hasFocus) scope.launch { page.animateScrollToItem(0) } },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(title.name, style = MaterialTheme.typography.displaySmall, color = Palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.55f))
                    val facts = listOfNotNull(
                        title.year,
                        if (title.kind == Kind.Series && seasons.any { it > 0 }) seasons.count { it > 0 }.let { if (it == 1) "1 season" else "$it seasons" } else d.runtime,
                        d.rating,
                        d.genres.take(3).joinToString(", ").ifEmpty { null },
                    )
                    Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                    d.description?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.55f))
                    }
                    if (notOut) ComingLine(title)
                    // How far in, on its own line above the buttons: the buttons carry one label each.
                    if (primaryFraction != null && primaryLeft != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                            ProgressLine(primaryFraction, Modifier.width(160.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(
                                listOfNotNull(episodeLabel(primaryTarget?.season, primaryTarget?.episode), primaryLeft).joinToString("  ·  "),
                                style = MaterialTheme.typography.bodySmall,
                                color = Palette.muted,
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.buttons),
                        verticalAlignment = Alignment.CenterVertically,
                        // The buttons may run past the text column (a film has four).
                        modifier = Modifier.padding(top = 8.dp).onFocusChanged { buttonsFocused = it.hasFocus }
                            .moveTo(Key.DirectionDown, seasonTab.takeIf { showEpisodes }),
                    ) {
                        if (primaryTarget != null && primaryLabel != null) {
                            Button(onClick = { onPlay(primaryTarget) }, modifier = Modifier.focusRequester(playFocus)) {
                                Icon(painterResource(R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(primaryLabel)
                            }
                            // Play goes straight to a source; this keeps the list one press away.
                            if (playBest) OutlinedButton(onClick = { onSources(primaryTarget) }) { Text("Sources") }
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
                            val watched = library.entry(title.id)?.watched == true
                            OutlinedButton(onClick = { app.library.setWatched(title.id, null, null, !watched) }) {
                                Text(if (watched) "Mark unwatched" else "Mark watched")
                            }
                        }
                        if (!d.description.isNullOrBlank()) {
                            OutlinedButton(onClick = { showMore = true }, modifier = Modifier.focusRequester(moreFocus)) { Text("More info") }
                        }
                    }
                    if (title.imdbId == null && !notOut) {
                        Text("No IMDb ID is known for this title, so sources can't be looked up.", color = Palette.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (!showEpisodes && !complete && title.kind == Kind.Series) {
                item {
                    Text("Loading episodes…", color = Palette.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 48.dp, top = 28.dp))
                }
            }
            if (showEpisodes) {
                item {
                    // Moving down to the seasons or episodes brings them to the top of the screen.
                    Column(
                        Modifier.padding(top = 28.dp).onFocusChanged { if (it.hasFocus) scope.launch { page.animateScrollToItem(1) } },
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.chips), contentPadding = PaddingValues(horizontal = 40.dp)) {
                            items(seasons) { s ->
                                SeasonTab(if (s == 0) "Specials" else "Season $s", selected = s == season, focus = tabFocus.getValue(s)) { season = s }
                            }
                        }
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                        EpisodeRow(
                            app = app,
                            title = title,
                            episodes = episodes,
                            library = library,
                            start = episodes.indexOfFirst { it.season == primaryTarget?.season && it.episode == primaryTarget?.episode }.coerceAtLeast(0),
                            onFocus = { focusedEpisode = it },
                            onPlay = onPlay,
                            up = seasonTab,
                        )
                        }
                        focusedEpisode?.let { EpisodeDetails(title, it, library) }
                    }
                }
            }
            item {
                Text(
                    "Data from " + d.sources.joinToString(" and "),
                    color = Palette.muted,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 48.dp, top = 24.dp),
                )
            }
        }
        }
        if (showMore) MoreInfo(d) { showMore = false }
    }
}

/** A season name; moving onto it shows its episodes, as TV tab rows do. */
@Composable
private fun SeasonTab(label: String, selected: Boolean, focus: FocusRequester, onSelect: () -> Unit) {
    Surface(
        onClick = onSelect,
        modifier = Modifier.focusRequester(focus).onFocusChanged { if (it.isFocused && !selected) onSelect() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = if (selected) Palette.text else Palette.muted,
            focusedContainerColor = Color.White.copy(alpha = 0.12f),
            focusedContentColor = Palette.text,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Box(Modifier.width(28.dp).height(3.dp).background(if (selected) Palette.accent else Color.Transparent, RoundedCornerShape(2.dp)))
        }
    }
}

/**
 * The season's episodes in a row, opened at [start] (the episode you'd continue)
 * so moving down lands on it rather than on episode 1.
 */
@Composable
private fun EpisodeRow(
    app: KinemaApp,
    title: TitleRef,
    episodes: List<EpisodeInfo>,
    library: LibraryData,
    start: Int,
    onFocus: (EpisodeInfo) -> Unit,
    onPlay: (PlayTarget) -> Unit,
    up: FocusRequester?,
) {
    val row = rememberLazyListState()
    LaunchedEffect(episodes) { row.scrollToItem(start.coerceIn(0, (episodes.size - 1).coerceAtLeast(0))) }
    LazyRow(modifier = Modifier.moveTo(Key.DirectionUp, up), state = row, horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp)) {
        items(episodes, key = { "${it.season}:${it.episode}" }) { e ->
            EpisodeCard(app, title, e, library, onFocus, onPlay)
        }
    }
}

@Composable
private fun EpisodeCard(
    app: KinemaApp,
    title: TitleRef,
    e: EpisodeInfo,
    library: LibraryData,
    onFocus: (EpisodeInfo) -> Unit,
    onPlay: (PlayTarget) -> Unit,
) {
    val p = library.entry(title.id, e.season, e.episode)
    val fraction = p?.takeIf { !it.watched && it.positionMs > 0 }?.durationMs?.takeIf { it > 0 }?.let { (p.positionMs.toFloat() / it).coerceIn(0f, 1f) }
    Column(Modifier.width(224.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Card(
            onClick = { onPlay(PlayTarget(title, e.season, e.episode)) },
            onLongClick = { app.library.setWatched(title.id, e.season, e.episode, p?.watched != true) },
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).onFocusChanged { if (it.isFocused) onFocus(e) },
            shape = CardDefaults.shape(RoundedCornerShape(8.dp)),
            scale = CardDefaults.scale(focusedScale = 1.06f),
        ) {
            Box(Modifier.fillMaxSize().background(Palette.surfaceHigh)) {
                if (e.thumbnail != null) {
                    AsyncImage(model = e.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Text(
                    "E${e.episode}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.text,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(Palette.background.copy(alpha = 0.75f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                )
                if (p?.watched == true) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).background(Palette.ok, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_check), contentDescription = "Watched", tint = Palette.background, modifier = Modifier.size(14.dp))
                    }
                }
                if (fraction != null) ProgressLine(fraction, Modifier.align(Alignment.BottomStart).fillMaxWidth(), square = true)
            }
        }
        Text(e.title, style = MaterialTheme.typography.bodyMedium, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Under the row: the focused episode's name, date, progress and story. */
@Composable
private fun EpisodeDetails(title: TitleRef, e: EpisodeInfo, library: LibraryData) {
    val p = library.entry(title.id, e.season, e.episode)
    val state = when {
        p?.watched == true -> "Watched"
        p != null && p.positionMs > 0 && p.durationMs != null -> timeLeft((p.durationMs - p.positionMs).coerceAtLeast(0))
        else -> null
    }
    Column(Modifier.padding(horizontal = 48.dp).fillMaxWidth(0.7f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("E${e.episode}  ·  ${e.title}", style = MaterialTheme.typography.titleMedium, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val meta = listOfNotNull(e.released?.take(10)?.let { "Aired $it" }, state)
        if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = Palette.muted)
        e.overview?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.text, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        Text("Hold OK on an episode to mark it watched or unwatched.", color = Palette.muted, style = MaterialTheme.typography.labelSmall)
    }
}

/** A thin bar showing how far in: accent over a faint track. */
@Composable
internal fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, square: Boolean = false) {
    val shape = if (square) RoundedCornerShape(0.dp) else RoundedCornerShape(2.dp)
    Box(modifier.height(4.dp).background(Color.White.copy(alpha = 0.3f), shape)) {
        Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(Palette.accent, shape))
    }
}

/** The whole story and facts, over the page; Back or Close returns. */
@Composable
private fun MoreInfo(d: TitleDetail, onClose: () -> Unit) {
    val close = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { close.requestFocus() } }
    // Arrows stay here, so focus can't wander to the page underneath.
    Box(
        Modifier.fillMaxSize().background(Palette.background.copy(alpha = 0.94f)).onPreviewKeyEvent {
            it.key == Key.DirectionUp || it.key == Key.DirectionDown || it.key == Key.DirectionLeft || it.key == Key.DirectionRight
        },
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(Modifier.padding(horizontal = 96.dp).fillMaxWidth(0.75f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(d.ref.name, style = MaterialTheme.typography.headlineMedium, color = Palette.text)
            val facts = listOfNotNull(d.ref.year, d.runtime, d.rating)
            if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            if (d.genres.isNotEmpty()) Text(d.genres.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            d.description?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Palette.text) }
            Button(onClick = onClose, modifier = Modifier.padding(top = 8.dp).focusRequester(close)) { Text("Close") }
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
        Mark(e.season.toUInt(), e.episode.toUInt(), library.entry(title.id, e.season, e.episode)?.watched == true)
    }
    val checkpoints = d.episodes.mapNotNull { e ->
        library.entry(title.id, e.season, e.episode)
            ?.takeIf { !it.watched && it.positionMs > 0 }
            ?.let { Checkpoint(e.season.toUInt(), e.episode.toUInt(), it.updatedAt) }
    }
    val point = continueEpisode(marks, checkpoints, counts) ?: return null
    // kinema-core counts episodes as 1..N per season. When a season is numbered otherwise
    // (absolute numbering, gaps), it can name one that doesn't exist: continue from the
    // real list instead, after the latest watched episode.
    if (d.episodes.any { it.season == point.season.toInt() && it.episode == point.episode.toInt() }) return point
    fun watched(e: EpisodeInfo) = library.entry(title.id, e.season, e.episode)?.watched == true
    val regular = d.episodes.filter { it.season > 0 }.sortedWith(compareBy({ it.season }, { it.episode }))
    val last = regular.lastOrNull(::watched)
    val next = (if (last == null) regular.firstOrNull() else d.episodeAfter(last.season, last.episode)) ?: return null
    return Episode(next.season.toUInt(), next.episode.toUInt())
}

/** Sends one D-pad direction from anywhere inside to [target], when there is one. */
private fun Modifier.moveTo(direction: Key, target: FocusRequester?): Modifier =
    if (target == null) this else onPreviewKeyEvent { event ->
        if (event.key != direction) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown) runCatching { target.requestFocus() }
        true
    }

/** Scrolls only as far as needed to show the focused item, and not at all when it is already on screen. */
private val OnlyWhenHidden = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val end = offset + size
        return when {
            offset >= 0f && end <= containerSize -> 0f
            offset < 0f || size > containerSize -> offset
            else -> end - containerSize
        }
    }
}

/** When a title that isn't out yet comes out, above the buttons where Play would be. */
@Composable
private fun ComingLine(title: TitleRef) {
    val day = Release.fullDay(title.released)
    val headline = when {
        day == null -> title.year?.take(4)?.let { "Coming $it" } ?: "Coming soon"
        title.kind == Kind.Movie -> "In cinemas $day"
        else -> "Starts $day"
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Box(Modifier.size(36.dp).background(Palette.surfaceHigh, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_calendar), contentDescription = null, tint = Palette.accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(headline, style = MaterialTheme.typography.titleMedium, color = Palette.text)
            Text("Not out to stream yet. Play appears here once it is.", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
        }
    }
}

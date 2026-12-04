package com.yeshandev.kinematv.ui

import androidx.compose.foundation.border
import androidx.tv.material3.OutlinedButton
import androidx.compose.ui.Alignment
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.mutableStateMapOf
import androidx.tv.material3.FilterChip
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.data.LibraryData
import com.yeshandev.kinematv.data.episodeLabel
import com.yeshandev.kinematv.data.lastPlayed
import com.yeshandev.kinematv.data.releasedRecently
import com.yeshandev.kinematv.data.resumePoint
import com.yeshandev.kinematv.data.timeLeft
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Home: pick something to watch. */
@Composable
fun HomeScreen(app: KinemaApp, open: (TitleRef) -> Unit, listState: LazyListState) {
    val library by app.library.state.collectAsState()
    val continuing = remember(library) { app.library.continueWatching(library) }
    val saved = remember(library) { library.titles.map { it.title } }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (continuing.isNotEmpty()) {
            item(key = "continue") { Shelf("Continue watching", continuing, open, info = { resumeInfo(library, it) }) }
        }
        if (saved.isNotEmpty()) item(key = "library") { Shelf("Watchlist", saved, open, info = { resumeInfo(library, it) }) }
        item(key = "series") { CatalogShelf(app, "Popular shows", Kind.Series, null, open) }
        item(key = "movies") { CatalogShelf(app, "Popular movies", Kind.Movie, null, open) }
        item(key = "credit") { CatalogCredit(app) }
    }
}

/** Shows or Movies: popular titles, then one row per genre. Rows load as they scroll into view. */
@Composable
fun BrowseScreen(app: KinemaApp, kind: Kind, open: (TitleRef) -> Unit, listState: LazyListState) {
    val noun = if (kind == Kind.Movie) "movies" else "shows"
    val genres = remember(kind) { Genre.rows(kind) }
    // Genre rows leave out what the Popular row already shows, so rows don't repeat.
    var popularIds by remember(kind) { mutableStateOf(app.catalog.cachedRow(kind)?.map { it.id }?.toSet().orEmpty()) }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "popular") {
            CatalogShelf(app, "Popular $noun", kind, null, open, onLoaded = { list -> popularIds = list.map { it.id }.toSet() })
        }
        items(genres, key = { it.name }) { genre -> CatalogShelf(app, genre.label, kind, genre, open, exclude = popularIds) }
        item(key = "credit") { CatalogCredit(app) }
    }
}

/**
 * A browse row from the catalog. It draws from the in-memory cache on the first
 * frame when it can, so returning to a tab doesn't flash "Loading".
 */
@Composable
private fun CatalogShelf(
    app: KinemaApp,
    title: String,
    kind: Kind,
    genre: Genre?,
    open: (TitleRef) -> Unit,
    exclude: Set<String> = emptySet(),
    onLoaded: (List<TitleRef>) -> Unit = {},
) {
    val prefs by app.settings.state.collectAsState()
    val library by app.library.state.collectAsState()
    var items by remember(prefs.providers) { mutableStateOf(app.catalog.cachedRow(kind, genre)) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(prefs.providers, attempt) {
        if (items != null) return@LaunchedEffect
        error = null
        try {
            items = app.catalog.row(kind, genre).also(onLoaded)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Couldn't load this row."
        }
    }
    val list = remember(items, exclude) { items?.filter { it.id !in exclude } }
    when {
        list != null -> if (list.isNotEmpty()) Shelf(title, list, open, info = { resumeInfo(library, it) })
        error != null -> Column(Modifier.padding(horizontal = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.text)
            Text("Couldn't load: $error", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
            OutlinedButton(onClick = { attempt++ }) { Text("Try again") }
        }
        else -> Column(Modifier.padding(horizontal = 48.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.text)
            // Same height as a shelf, so rows don't jump when posters arrive.
            Box(Modifier.height(POSTER_ROW_HEIGHT), contentAlignment = Alignment.CenterStart) {
                Text("Loading…", color = Palette.muted)
            }
        }
    }
}

@Composable
private fun CatalogCredit(app: KinemaApp) {
    Text(
        "Catalog from ${app.catalog.primaryName}",
        style = MaterialTheme.typography.labelSmall,
        color = Palette.muted,
        modifier = Modifier.padding(horizontal = 48.dp),
    )
}

/** A bar for how far, the episode, and the time left, for a title with an unfinished playback. */
fun resumeInfo(library: LibraryData, title: TitleRef): PosterInfo {
    val r = library.resumePoint(title.id) ?: return PosterInfo()
    return PosterInfo(progress = r.fraction, badge = r.episodeLabel, caption = r.leftMs?.let(::timeLeft))
}

/**
 * Where a saved title stands, for the Watchlist tab: the unfinished episode and
 * time left, else the next episode (marked when it came out in the last two
 * weeks), else Watched or Not started. [detail] is null until it loads.
 */
fun watchlistInfo(library: LibraryData, title: TitleRef, detail: TitleDetail?, nowMs: Long): PosterInfo {
    val resume = library.resumePoint(title.id)
    val last = library.lastPlayed(title.id)
    if (title.kind == Kind.Movie) {
        return when {
            resume != null -> PosterInfo(progress = resume.fraction, caption = resume.leftMs?.let(::timeLeft))
            last?.watched == true -> PosterInfo(caption = "Watched")
            else -> PosterInfo(caption = "Not started")
        }
    }
    if (last == null) return PosterInfo(caption = "Not started")
    val at = detail?.let { continuePoint(it, library) }
    if (resume != null && (at == null || (at.season.toInt() == resume.season && at.episode.toInt() == resume.episode))) {
        val left = resume.leftMs?.let(::timeLeft)
        return PosterInfo(progress = resume.fraction, caption = listOfNotNull(resume.episodeLabel, left).joinToString(" · "))
    }
    if (at != null) {
        val released = detail?.episodes?.firstOrNull { it.season == at.season.toInt() && it.episode == at.episode.toInt() }?.released
        val fresh = releasedRecently(released, nowMs)
        return PosterInfo(
            badge = if (fresh) "New episode" else null,
            highlight = fresh,
            caption = "Next: ${episodeLabel(at.season.toInt(), at.episode.toInt())}",
        )
    }
    return PosterInfo(caption = if (detail != null) "Watched" else last.episodeLabel?.let { "Last: $it" })
}

/** Search: type a title, see movies and series. */
@Composable
fun SearchScreen(app: KinemaApp, open: (TitleRef) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<Pair<List<TitleRef>, List<TitleRef>>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fieldFocus = remember { FocusRequester() }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
        // Opened from the search icon with nothing typed: go straight to the box.
        if (query.isEmpty()) runCatching { fieldFocus.requestFocus() }
    }

    suspend fun run(text: String) {
        if (text.trim().length < 2) {
            results = null
            error = null
            return
        }
        busy = true
        error = null
        try {
            results = app.catalog.search(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        } finally {
            busy = false
        }
    }

    LaunchedEffect(query) {
        // Coming back to earlier results shows them at once; new text waits for typing to pause.
        searchJob?.cancel()
        app.catalog.cachedSearch(query)?.let { results = it; error = null; return@LaunchedEffect }
        delay(700)
        run(query)
    }

    LazyColumn(contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item {
            Column(Modifier.padding(horizontal = 48.dp)) {
                Text("Search", style = MaterialTheme.typography.headlineSmall, color = Palette.text, modifier = Modifier.padding(bottom = 16.dp))
                Text("Title", style = MaterialTheme.typography.labelMedium, color = Palette.muted)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it.take(200) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(color = Palette.text),
                    cursorBrush = SolidColor(Palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    // Tracked, so typing on cancels it and older results can't land after newer ones.
                    keyboardActions = KeyboardActions(onSearch = { searchJob?.cancel(); searchJob = scope.launch { run(query) } }),
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth(0.6f)
                        .focusRequester(fieldFocus)
                        .dpadExit()
                        .onFocusChanged { focused = it.isFocused }
                        .border(2.dp, if (focused) Palette.accent else Palette.surfaceHigh, RoundedCornerShape(8.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    decorationBox = { inner ->
                        if (query.isEmpty()) Text("Movie or show name", color = Palette.muted, style = MaterialTheme.typography.titleMedium)
                        inner()
                    },
                )
            }
        }
        val r = results
        when {
            error != null -> item { Message("Search failed", error) }
            busy && r == null -> item { Loading("Searching…") }
            r == null -> item {
                Text(
                    "Type at least two letters.",
                    color = Palette.muted,
                    modifier = Modifier.padding(horizontal = 48.dp),
                )
            }
            r.first.isEmpty() && r.second.isEmpty() -> item { Message("No titles match \"${query.trim()}\"", "Check the spelling or try a shorter name.") }
            else -> {
                if (r.first.isNotEmpty()) item { Shelf("Movies", r.first, open) }
                if (r.second.isNotEmpty()) item { Shelf("Shows", r.second, open) }
            }
        }
    }
}

/** Watchlist: titles the user saved, with where each one stands. */
@Composable
fun LibraryScreen(app: KinemaApp, open: (TitleRef) -> Unit, onBrowse: () -> Unit, listState: LazyListState) {
    val library by app.library.state.collectAsState()
    val saved = library.titles.map { it.title }
    if (saved.isEmpty()) {
        Message(
            "Your watchlist is empty",
            "Open a title and press Watchlist to keep it here.",
            action = "Browse titles",
            onAction = onBrowse,
        )
        return
    }
    var filter by rememberSaveable { mutableStateOf<Kind?>(null) }
    // Show details give the next episode and its release date; usually cached.
    val details = remember { mutableStateMapOf<String, TitleDetail>() }
    val seriesIds = saved.filter { it.kind == Kind.Series }.map { it.id }
    LaunchedEffect(seriesIds) {
        for (t in saved) {
            if (t.kind != Kind.Series || t.id in details) continue
            runCatching { app.catalog.detail(t) }.getOrNull()?.let { details[t.id] = it }
        }
    }
    val now = remember { System.currentTimeMillis() }
    val shown = saved.filter { filter == null || it.kind == filter }
    LazyColumn(state = listState, contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item(key = "filters") {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.chips), modifier = Modifier.padding(horizontal = 48.dp)) {
                listOf(null to "All", Kind.Series to "Shows", Kind.Movie to "Movies").forEach { (kind, label) ->
                    val count = saved.count { kind == null || it.kind == kind }
                    FilterChip(selected = filter == kind, onClick = { filter = kind }, colors = chipColors()) { Text("$label · $count") }
                }
            }
        }
        if (shown.isEmpty()) {
            item(key = "none") {
                Text(
                    if (filter == Kind.Movie) "No movies in your watchlist yet." else "No shows in your watchlist yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.muted,
                    modifier = Modifier.padding(horizontal = 48.dp),
                )
            }
        }
        items(shown.chunked(WATCHLIST_COLUMNS), key = { row -> row.first().id }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(horizontal = 48.dp)) {
                row.forEach { t -> PosterCard(t, onClick = { open(t) }, info = watchlistInfo(library, t, details[t.id], now)) }
            }
        }
    }
}

private const val WATCHLIST_COLUMNS = 6

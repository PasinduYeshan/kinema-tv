package com.yeshandev.kinematv.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.runtime.withFrameNanos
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
import com.yeshandev.kinematv.data.HistoryEntry
import com.yeshandev.kinematv.data.historyDay
import com.yeshandev.kinematv.data.historyStatus
import com.yeshandev.kinematv.data.historyTime
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import com.yeshandev.kinematv.data.episodeLabel
import com.yeshandev.kinematv.data.lastPlayed
import com.yeshandev.kinematv.data.releasedRecently
import com.yeshandev.kinematv.data.resumePoint
import com.yeshandev.kinematv.data.timeLeft
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Listing
import com.yeshandev.kinematv.model.TitleRef
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.res.painterResource
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import com.yeshandev.kinematv.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Home: pick something to watch. */
@Composable
fun HomeScreen(
    app: KinemaApp,
    open: (TitleRef) -> Unit,
    openResume: (TitleRef) -> Unit,
    prefetchResume: (TitleRef) -> Unit,
    listState: LazyListState,
) {
    val library by app.library.state.collectAsState()
    val continuing = remember(library) { app.library.continueWatching(library) }
    val saved = remember(library) { library.titles.map { it.title } }
    val prefs by app.settings.state.collectAsState()
    // Trending and Top rated need a provider that has them (TMDB). Without one they are left
    // out of the list, not drawn empty: an empty row would stop Down from reaching the rows below.
    val trending = remember(prefs.providers) { app.catalog.listingSource(Listing.Trending) != null }
    val topRated = remember(prefs.providers) { app.catalog.listingSource(Listing.TopRated) != null }
    // Long press on Continue watching asks to take a title off the row. Focus then goes to
    // the poster that took its place, or to the next row when the row is gone.
    var removing by remember { mutableStateOf<TitleRef?>(null) }
    var refocus by remember { mutableStateOf<Int?>(null) }
    var focusNextRow by remember { mutableStateOf(false) }
    val nextRow = remember { FocusRequester() }
    LaunchedEffect(focusNextRow) {
        if (!focusNextRow) return@LaunchedEffect
        withFrameNanos { }
        runCatching { nextRow.requestFocus() }
        focusNextRow = false
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (continuing.isNotEmpty()) {
            item(key = "continue") {
                // OK opens the Resume screen, not the title page; resting on a card loads only what it needs.
                CompositionLocalProvider(LocalPrefetch provides prefetchResume) {
                    Shelf(
                        "Continue watching",
                        continuing,
                        openResume,
                        info = { resumeInfo(library, it) },
                        onLongPress = { removing = it },
                        focusAt = refocus,
                        onFocused = { refocus = null },
                    )
                }
            }
        }
        if (saved.isNotEmpty()) item(key = "library") { Shelf("Watchlist", saved, open, info = { resumeInfo(library, it) }, firstFocus = nextRow) }
        val catalogFocus = if (saved.isEmpty()) nextRow else null
        if (trending) {
            item(key = "trending-series") { CatalogShelf(app, "Trending shows", Kind.Series, null, open, listing = Listing.Trending, firstFocus = catalogFocus) }
            item(key = "trending-movies") { CatalogShelf(app, "Trending movies", Kind.Movie, null, open, listing = Listing.Trending) }
        }
        item(key = "series") { CatalogShelf(app, "Popular shows", Kind.Series, null, open, firstFocus = catalogFocus.takeIf { !trending }) }
        item(key = "movies") { CatalogShelf(app, "Popular movies", Kind.Movie, null, open) }
        if (topRated) {
            item(key = "top-series") { CatalogShelf(app, "Top rated shows", Kind.Series, null, open, listing = Listing.TopRated) }
            item(key = "top-movies") { CatalogShelf(app, "Top rated movies", Kind.Movie, null, open, listing = Listing.TopRated) }
        }
        item(key = "credit") { CatalogCredit(app) }
    }
    removing?.let { title ->
        val index = continuing.indexOfFirst { it.id == title.id }.coerceAtLeast(0)
        val keep = { removing = null; refocus = index }
        ConfirmDialog(
            icon = R.drawable.ic_close,
            title = "Remove from Continue watching?",
            body = "${title.name} keeps its place and watched episodes, and comes back here when you play it again.",
            first = "Remove",
            onFirst = {
                removing = null
                if (continuing.size > 1) refocus = index else focusNextRow = true
                app.library.hideFromContinue(title.id)
            },
            second = "Cancel",
            onSecond = keep,
            onDismiss = keep,
        )
    }
}

/** Shows or Movies: popular, trending and top rated titles, then one row per genre. Rows load as they scroll into view. */
@Composable
fun BrowseScreen(app: KinemaApp, kind: Kind, open: (TitleRef) -> Unit, listState: LazyListState) {
    val noun = if (kind == Kind.Movie) "movies" else "shows"
    val genres = remember(kind) { Genre.rows(kind) }
    // Genre rows leave out what the Popular row already shows, so rows don't repeat.
    val prefs by app.settings.state.collectAsState()
    val trending = remember(prefs.providers) { app.catalog.listingSource(Listing.Trending) != null }
    val topRated = remember(prefs.providers) { app.catalog.listingSource(Listing.TopRated) != null }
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
        if (trending) item(key = "trending") { CatalogShelf(app, "Trending $noun", kind, null, open, listing = Listing.Trending) }
        if (topRated) item(key = "top") { CatalogShelf(app, "Top rated $noun", kind, null, open, listing = Listing.TopRated) }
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
    listing: Listing? = null,
    firstFocus: FocusRequester? = null,
) {
    val prefs by app.settings.state.collectAsState()
    val library by app.library.state.collectAsState()
    // A list no active provider offers is left out, not filled with something else.
    val source = listing?.let { app.catalog.listingSource(it) }
    if (listing != null && source == null) return
    var items by remember(prefs.providers, source) {
        mutableStateOf(if (listing != null) app.catalog.cachedListing(kind, listing) else app.catalog.cachedRow(kind, genre))
    }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(prefs.providers, source, attempt) {
        if (items != null) return@LaunchedEffect
        error = null
        try {
            items = (if (listing != null) app.catalog.listing(kind, listing) else app.catalog.row(kind, genre)).also(onLoaded)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Couldn't load this row."
        }
    }
    val list = remember(items, exclude) { items?.filter { it.id !in exclude } }
    when {
        list != null -> if (list.isNotEmpty()) Shelf(title, list, open, info = { resumeInfo(library, it) }, firstFocus = firstFocus)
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
    val primary = app.catalog.primaryName
    val lists = app.catalog.listingSource(Listing.Trending)?.takeIf { it != primary }
    Text(
        "Catalog from $primary" + (lists?.let { "  ·  Trending and Top rated from $it" } ?: ""),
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
    val recent by app.recentSearches.state.collectAsState()
    val firstRecent = remember { FocusRequester() }
    val micFocus = remember { FocusRequester() }
    val showRecent = results == null && query.isBlank() && recent.isNotEmpty()
    // A search that led to a title is kept, so it is one press next time.
    val openResult: (TitleRef) -> Unit = { app.recentSearches.add(query); open(it) }

    // Voice search: the words fill the box as they are said, and the search runs on them.
    val voice = rememberVoiceSearch(onPartial = { query = it }, onResult = { query = it })
    val canSpeak = voice.available
    val listening = voice.state == Mic.Listening
    // "Didn't catch that" goes once there is text in the box.
    val micLine = micMessage(voice.state)?.takeIf { voice.state != Mic.NotHeard || query.isBlank() }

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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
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
                        // Down goes to the newest search, not to whichever chip is nearest (Clear, often).
                        .focusProperties { if (showRecent) down = firstRecent }
                        // Right goes to the microphone; the on-screen keyboard has its own arrows for the text.
                        .onPreviewKeyEvent {
                            if (canSpeak && it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown) {
                                runCatching { micFocus.requestFocus() }
                                true
                            } else {
                                false
                            }
                        }
                        .focusRequester(fieldFocus)
                        .dpadExit()
                        .onFocusChanged { focused = it.isFocused }
                        .border(2.dp, if (focused) Palette.accent else Palette.surfaceHigh, RoundedCornerShape(8.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    decorationBox = { inner ->
                        if (query.isEmpty()) Text(if (listening) "Listening…" else "Movie or show name", color = Palette.muted, style = MaterialTheme.typography.titleMedium)
                        inner()
                    },
                )
                if (canSpeak) {
                    MicButton(
                        listening = listening,
                        onClick = { if (listening) voice.stop() else voice.start() },
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .focusRequester(micFocus)
                            // Moving off the microphone stops listening, keeping what was heard.
                            .onFocusChanged { if (!it.isFocused) voice.stop() },
                    )
                }
                }
                micLine?.let { (text, color) ->
                    Text(text, color = color, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }
        val r = results
        when {
            error != null -> item { Message("Search failed", error) }
            busy && r == null -> item { Loading("Searching…") }
            showRecent -> item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Recent searches", style = MaterialTheme.typography.titleMedium, color = Palette.text, modifier = Modifier.padding(horizontal = 48.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons), contentPadding = PaddingValues(horizontal = 48.dp)) {
                        itemsIndexed(recent) { i, q ->
                            FilterChip(
                                selected = false,
                                // Focus waits on the microphone, not the box, so the keyboard stays shut
                                // and Down goes to the results.
                                onClick = { query = q; runCatching { (if (canSpeak) micFocus else fieldFocus).requestFocus() } },
                                colors = chipColors(), scale = chipScale(),
                                modifier = if (i == 0) Modifier.focusRequester(firstRecent) else Modifier,
                            ) { Text(q, maxLines = 1) }
                        }
                        item {
                            FilterChip(selected = false, onClick = { app.recentSearches.clear(); runCatching { fieldFocus.requestFocus() } }, colors = chipColors(), scale = chipScale()) {
                                Text("Clear")
                            }
                        }
                    }
                }
            }
            r == null -> if (micLine == null) item {
                Text(
                    if (canSpeak) "Type at least two letters, or press the microphone." else "Type at least two letters.",
                    color = Palette.muted,
                    modifier = Modifier.padding(horizontal = 48.dp),
                )
            }
            r.first.isEmpty() && r.second.isEmpty() -> item { Message("No titles match \"${query.trim()}\"", "Check the spelling or try a shorter name.") }
            else -> {
                if (r.first.isNotEmpty()) item { Shelf("Movies", r.first, openResult) }
                if (r.second.isNotEmpty()) item { Shelf("Shows", r.second, openResult) }
            }
        }
    }
}

private enum class LibraryView(val label: String, val kind: Kind?) { All("All", null), Shows("Shows", Kind.Series), Movies("Movies", Kind.Movie), History("History", null) }

/** Watchlist: titles the user saved, with where each one stands, and the watch history. */
@Composable
fun LibraryScreen(app: KinemaApp, open: (TitleRef) -> Unit, onBrowse: () -> Unit, listState: LazyListState) {
    val library by app.library.state.collectAsState()
    val saved = library.titles.map { it.title }
    if (saved.isEmpty() && library.history.isEmpty()) {
        Message(
            "Your watchlist is empty",
            "Open a title and press Watchlist to keep it here. What you watch is listed here too.",
            action = "Browse titles",
            onAction = onBrowse,
        )
        return
    }
    var view by rememberSaveable { mutableStateOf(if (saved.isEmpty()) LibraryView.History else LibraryView.All) }
    var confirmClear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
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
    val shown = saved.filter { view.kind == null || it.kind == view.kind }
    // History lines sit close together under their day; poster rows need the room.
    val gap = if (view == LibraryView.History) 2.dp else 20.dp
    // Down from the tab bar lands on the selected chip, not on a poster below the tab.
    val chipFocus = remember { LibraryView.entries.map { FocusRequester() } }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(gap),
        modifier = Modifier
            .focusProperties {
                onEnter = {
                    if (requestedFocusDirection == FocusDirection.Down) runCatching { chipFocus[view.ordinal].requestFocus() }
                }
            }
            .focusGroup(),
    ) {
        item(key = "filters") {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 48.dp)) {
                LibraryView.entries.forEach { v ->
                    if (v == LibraryView.History) Box(Modifier.padding(horizontal = 6.dp).size(width = 1.dp, height = 24.dp).background(Palette.hairline))
                    val label = if (v == LibraryView.History) v.label else "${v.label} · ${saved.count { v.kind == null || it.kind == v.kind }}"
                    FilterChip(selected = view == v, onClick = { view = v }, colors = chipColors(), scale = chipScale(), modifier = Modifier.focusRequester(chipFocus[v.ordinal])) { Text(label) }
                }
            }
        }
        if (view == LibraryView.History) {
            historyItems(library, now, open, onClear = { confirmClear = true })
            return@LazyColumn
        }
        if (shown.isEmpty()) {
            item(key = "none") {
                Text(
                    when (view) {
                        LibraryView.Movies -> "No movies in your watchlist yet."
                        LibraryView.Shows -> "No shows in your watchlist yet."
                        else -> "Your watchlist is empty. Open a title and press Watchlist to keep it here."
                    },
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
    if (confirmClear) {
        ConfirmDialog(
            icon = R.drawable.ic_close,
            title = "Clear watch history?",
            body = "The list is emptied. Where you are in each title, and what is marked watched, stay.",
            first = "Cancel",
            onFirst = { confirmClear = false },
            second = "Clear history",
            onSecond = {
                confirmClear = false
                app.library.clearHistory()
                // The button is gone with the list: keep focus on the History chip.
                scope.launch {
                    withFrameNanos { }
                    runCatching { chipFocus[LibraryView.History.ordinal].requestFocus() }
                }
            },
            onDismiss = { confirmClear = false },
        )
    }
}

/** The watch history under its day headings, newest first, with Clear at the top. */
private fun androidx.compose.foundation.lazy.LazyListScope.historyItems(
    library: LibraryData,
    now: Long,
    open: (TitleRef) -> Unit,
    onClear: () -> Unit,
) {
    if (library.history.isEmpty()) {
        item(key = "history-none") {
            Text(
                "Nothing watched yet. Titles you play are listed here with the day and time.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.muted,
                modifier = Modifier.padding(start = 48.dp, top = 18.dp),
            )
        }
        return
    }
    item(key = "history-clear") {
        OutlinedButton(onClick = onClear, modifier = Modifier.padding(start = 48.dp, top = 18.dp)) { Text("Clear history") }
    }
    library.history.groupBy { historyDay(it.at, now) }.forEach { (day, entries) ->
        item(key = "day-$day") {
            Text(day, style = MaterialTheme.typography.titleMedium, color = Palette.text, modifier = Modifier.padding(start = 48.dp, top = 24.dp, bottom = 6.dp))
        }
        items(entries, key = { "h-${it.title.id}:${it.season}:${it.episode}" }) { e -> HistoryRow(e, library, open) }
    }
}

/** One history line: a small poster, the name and episode, where it stands, and the time. */
@Composable
private fun HistoryRow(e: HistoryEntry, library: LibraryData, open: (TitleRef) -> Unit) {
    androidx.tv.material3.ListItem(
        selected = false,
        onClick = { open(e.title) },
        modifier = Modifier.padding(horizontal = 40.dp).widthIn(max = 760.dp),
        leadingContent = {
            Box(Modifier.size(width = 40.dp, height = 60.dp).background(Palette.surfaceHigh, RoundedCornerShape(4.dp))) {
                if (e.title.poster != null) {
                    coil3.compose.AsyncImage(
                        model = e.title.poster,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp)),
                    )
                }
            }
        },
        headlineContent = { Text(e.title.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
        supportingContent = {
            val line = listOfNotNull(episodeLabel(e.season, e.episode), library.historyStatus(e)).joinToString(" · ")
            if (line.isNotEmpty()) Text(line)
        },
        trailingContent = { Text(historyTime(e.at), style = MaterialTheme.typography.labelMedium) },
    )
}

private const val WATCHLIST_COLUMNS = 6

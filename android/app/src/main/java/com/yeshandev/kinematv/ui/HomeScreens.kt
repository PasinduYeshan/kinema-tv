package com.yeshandev.kinematv.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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
import com.yeshandev.kinematv.model.Category
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.data.genreRows
import com.yeshandev.kinematv.data.historyTitles
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Sort
import com.yeshandev.kinematv.model.Filters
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
    openCategory: (Category, Kind?) -> Unit,
    listState: LazyListState,
    /** Focus the first Continue watching card once it is there. */
    focusContinue: Boolean = false,
    onContinueFocused: () -> Unit = {},
) {
    val library by app.library.state.collectAsState()
    val continuing = remember(library) { app.library.continueWatching(library) }
    val saved = remember(library) { library.titles.map { it.title } }
    val prefs by app.settings.state.collectAsState()
    // Trending and Top rated need a provider that has them (TMDB). Without one they are left
    // out of the list, not drawn empty: an empty row would stop Down from reaching the rows below.
    val trending = remember(prefs.providers) { app.catalog.listingSource(Listing.Trending) != null }
    val topRated = remember(prefs.providers) { app.catalog.listingSource(Listing.TopRated) != null }
    val categories = remember(prefs.providers) { app.catalog.categories() }
    // Rows from what was watched: titles like the last one, and the genres watched most.
    val watched = remember(library.history) { library.historyTitles() }
    val lastWatched = watched.firstOrNull()
    val genreRows = remember(library.history, library.genres) { library.genreRows() }
    // Genre rows leave out what the Popular rows already show, as on the Shows and Movies tabs.
    var popularShows by remember { mutableStateOf(app.catalog.cachedRow(Kind.Series)?.map { it.id }?.toSet().orEmpty()) }
    var popularMovies by remember { mutableStateOf(app.catalog.cachedRow(Kind.Movie)?.map { it.id }?.toSet().orEmpty()) }
    val popularIds: (Kind) -> Set<String> = { if (it == Kind.Movie) popularMovies else popularShows }
    LaunchedEffect(watched.map { it.id }) {
        // Genres of titles played before they were kept: one light request each, once.
        watched.filter { it.id !in app.library.state.value.genres }.forEach { ref ->
            val genres = try { app.catalog.genresOf(ref) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return@forEach }
            app.library.noteGenres(ref.id, genres)
        }
    }
    // Long press on Continue watching asks to take a title off the row. Focus then goes to
    // the poster that took its place, or to the next row when the row is gone.
    var removing by remember { mutableStateOf<TitleRef?>(null) }
    var refocus by remember { mutableStateOf<Int?>(null) }
    var focusNextRow by remember { mutableStateOf(false) }
    LaunchedEffect(focusContinue, continuing.isNotEmpty()) {
        if (focusContinue && continuing.isNotEmpty()) {
            refocus = 0
            onContinueFocused()
        }
    }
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
            item(key = "continue", contentType = SHELF) {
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
        if (saved.isNotEmpty()) item(key = "library", contentType = SHELF) { Shelf("Watchlist", saved, open, info = { resumeInfo(library, it) }, firstFocus = nextRow) }
        // The row after Continue watching takes focus when that row goes.
        val tilesFocus = if (saved.isEmpty()) nextRow else null
        val catalogFocus = tilesFocus.takeIf { categories.isEmpty() }
        if (categories.isNotEmpty()) {
            item(key = "categories") { CategoryRow(categories, openCategory, tilesFocus) }
        }
        if (trending) {
            item(key = "trending-series", contentType = SHELF) { CatalogShelf(app, "Trending shows", Kind.Series, null, open, listing = Listing.Trending, firstFocus = catalogFocus) }
            item(key = "trending-movies", contentType = SHELF) { CatalogShelf(app, "Trending movies", Kind.Movie, null, open, listing = Listing.Trending) }
        }
        if (lastWatched != null && app.catalog.extrasActive) {
            item(key = "because-${lastWatched.id}", contentType = SHELF) { SimilarShelf(app, lastWatched, open) }
        }
        item(key = "series", contentType = SHELF) {
            CatalogShelf(app, "Popular shows", Kind.Series, null, open, firstFocus = catalogFocus.takeIf { !trending }, onLoaded = { l -> popularShows = l.map { it.id }.toSet() })
        }
        genreRows.getOrNull(0)?.let { row -> item(key = "taste-${row.genre}-${row.kind}", contentType = SHELF) { CatalogShelf(app, row.title, row.kind, row.genre, open, exclude = popularIds(row.kind)) } }
        item(key = "movies", contentType = SHELF) { CatalogShelf(app, "Popular movies", Kind.Movie, null, open, onLoaded = { l -> popularMovies = l.map { it.id }.toSet() }) }
        genreRows.getOrNull(1)?.let { row -> item(key = "taste-${row.genre}-${row.kind}", contentType = SHELF) { CatalogShelf(app, row.title, row.kind, row.genre, open, exclude = popularIds(row.kind)) } }
        if (topRated) {
            item(key = "top-series", contentType = SHELF) { CatalogShelf(app, "Top rated shows", Kind.Series, null, open, listing = Listing.TopRated) }
            item(key = "top-movies", contentType = SHELF) { CatalogShelf(app, "Top rated movies", Kind.Movie, null, open, listing = Listing.TopRated) }
        }
        item(key = "credit") { CatalogCredit(app) }
    }
    removing?.let { title ->
        val index = continuing.indexOfFirst { it.id == title.id }.coerceAtLeast(0)
        val keep = { removing = null; refocus = index }
        ConfirmDialog(
            icon = R.drawable.ic_close,
            title = "Remove ${title.name}?",
            body = "It leaves Continue watching but keeps its place and watched episodes. Playing it brings it back.",
            // Keeping it is first, so a stray OK keeps it.
            first = "Keep it",
            onFirst = keep,
            second = "Remove",
            onSecond = {
                removing = null
                if (continuing.size > 1) refocus = index else focusNextRow = true
                app.library.hideFromContinue(title.id)
            },
            onDismiss = keep,
        )
    }
}

/** Every category as a row of tiles; each opens its page. */
@Composable
private fun CategoryRow(categories: List<Category>, openCategory: (Category, Kind?) -> Unit, firstFocus: FocusRequester?) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            "Browse by category",
            style = MaterialTheme.typography.titleMedium,
            color = Palette.text,
            modifier = Modifier.padding(start = 48.dp, bottom = 10.dp),
        )
        // Back from a category's page lands on its tile.
        val target = LocalBackTarget.current
        val back = rememberBackFocus(CATEGORY_ROW)
        if (back != null) LaunchedEffect(back) { focusBack(back) }
        // Sixteen tiles at most: a plain scrolling row. Coming back to it lands on the tile left last.
        Row(
            Modifier.focusRestorer().horizontalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            categories.forEachIndexed { i, c ->
                CategoryTile(
                    c,
                    onClick = { target?.note(CATEGORY_ROW, c.key); openCategory(c, null) },
                    modifier = Modifier.width(148.dp).then(if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier).backFocus(back, c.key),
                )
            }
        }
    }
}

/** Titles like the last one watched, from TMDB. Left out until it has some. */
@Composable
private fun SimilarShelf(app: KinemaApp, title: TitleRef, open: (TitleRef) -> Unit) {
    val library by app.library.state.collectAsState()
    var items by remember(title.id) { mutableStateOf<List<TitleRef>?>(null) }
    LaunchedEffect(title.id) {
        items = try { app.catalog.similar(title) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }
    val list = items?.filter { it.id != title.id && library.titles.none { s -> s.title.id == it.id } }
    if (!list.isNullOrEmpty()) Shelf("Because you watched ${title.name}", list, open, info = { resumeInfo(library, it) })
}

/** Shows or Movies: popular, trending and top rated titles, then one row per genre. Rows load as they scroll into view. */
@Composable
fun BrowseScreen(app: KinemaApp, kind: Kind, open: (TitleRef) -> Unit, find: (Filters, Kind, Sort?) -> Unit, listState: LazyListState) {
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
        // The filters, as on the Find page: a pick opens it with that set.
        item(key = "filters") {
            val sorts = remember(kind, prefs.providers) { app.catalog.findSorts(kind, Filters()) }
            FilterBar(
                app, kind, Filters(), sorts, sorts.firstOrNull(),
                onFilters = { find(it, kind, null) },
                onSort = { find(Filters(), kind, it) },
                modifier = Modifier.padding(horizontal = 48.dp),
            )
        }
        item(key = "popular", contentType = SHELF) {
            CatalogShelf(app, "Popular $noun", kind, null, open, onLoaded = { list -> popularIds = list.map { it.id }.toSet() })
        }
        if (trending) item(key = "trending", contentType = SHELF) { CatalogShelf(app, "Trending $noun", kind, null, open, listing = Listing.Trending) }
        if (topRated) item(key = "top", contentType = SHELF) { CatalogShelf(app, "Top rated $noun", kind, null, open, listing = Listing.TopRated) }
        items(genres, key = { it.name }, contentType = { SHELF }) { genre -> CatalogShelf(app, genre.label, kind, genre, open, exclude = popularIds) }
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

private enum class LibraryView(val label: String, val kind: Kind?) { All("All", null), Movies("Movies", Kind.Movie), Shows("Shows", Kind.Series), History("History", null) }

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
    // Up to 300 entries, each a date sum: worked out once, not each time focus moves.
    val days = remember(library.history, now) { library.history.groupBy { historyDay(it.at, now) }.toList() }
    val shown = saved.filter { view.kind == null || it.kind == view.kind }
    // History lines sit close together under their day; poster rows need the room.
    val gap = if (view == LibraryView.History) 2.dp else 20.dp
    // Down from the tab bar lands on the selected chip, not on a poster below the tab.
    val chipFocus = remember { LibraryView.entries.map { FocusRequester() } }
    // Back from a poster or a history line goes up to the chips first; Back there goes on to the tab bar.
    var inList by remember { mutableStateOf(false) }
    var onChips by remember { mutableStateOf(false) }
    // Back from a title lands on the poster or history line it was opened from.
    val target = LocalBackTarget.current
    val back = rememberBackFocus(if (view == LibraryView.History) HISTORY_LIST else WATCHLIST_GRID)
    if (back != null) LaunchedEffect(back) { focusBack(back) }
    BackHandler(enabled = inList && !onChips) {
        scope.launch {
            listState.scrollToItem(0)
            withFrameNanos { }
            runCatching { chipFocus[view.ordinal].requestFocus() }
        }
    }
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
            .focusGroup()
            .onFocusChanged { inList = it.hasFocus },
    ) {
        item(key = "filters") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.buttons),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 48.dp).onFocusChanged { onChips = it.hasFocus },
            ) {
                LibraryView.entries.forEach { v ->
                    if (v == LibraryView.History) Box(Modifier.padding(horizontal = 6.dp).size(width = 1.dp, height = 24.dp).background(Palette.hairline))
                    val label = if (v == LibraryView.History) v.label else "${v.label} · ${saved.count { v.kind == null || it.kind == v.kind }}"
                    FilterChip(selected = view == v, onClick = { view = v }, colors = chipColors(), scale = chipScale(), modifier = Modifier.focusRequester(chipFocus[v.ordinal])) { Text(label) }
                }
            }
        }
        if (view == LibraryView.History) {
            historyItems(library, days, open, back, target, onClear = { confirmClear = true })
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
        items(shown.chunked(WATCHLIST_COLUMNS), key = { row -> row.first().id }, contentType = { "posters" }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(horizontal = 48.dp)) {
                row.forEach { t ->
                    PosterCard(
                        t,
                        onClick = { target?.note(WATCHLIST_GRID, t.id); open(t) },
                        modifier = Modifier.backFocus(back, t.id),
                        info = watchlistInfo(library, t, details[t.id], now),
                    )
                }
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
    days: List<Pair<String, List<HistoryEntry>>>,
    open: (TitleRef) -> Unit,
    back: BackFocus?,
    target: BackTarget?,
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
    days.forEach { (day, entries) ->
        item(key = "day-$day", contentType = "day") {
            Text(day, style = MaterialTheme.typography.titleMedium, color = Palette.text, modifier = Modifier.padding(start = 48.dp, top = 24.dp, bottom = 6.dp))
        }
        items(entries, key = { historyKey(it) }, contentType = { "history" }) { e ->
            val key = historyKey(e)
            HistoryRow(e, library, onOpen = { target?.note(HISTORY_LIST, key); open(e.title) }, modifier = Modifier.backFocus(back, key))
        }
    }
}

/** One history line: a small poster, the name and episode, where it stands, and the time. */
@Composable
private fun HistoryRow(e: HistoryEntry, library: LibraryData, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    androidx.tv.material3.ListItem(
        selected = false,
        onClick = onOpen,
        modifier = modifier.padding(horizontal = 40.dp).widthIn(max = 760.dp),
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

private fun historyKey(e: HistoryEntry) = "h-${e.title.id}:${e.season}:${e.episode}"

/** Names for [BackTarget] of the rows that aren't a [Shelf]. */
private const val CATEGORY_ROW = "categories"
private const val WATCHLIST_GRID = "watchlist"
private const val HISTORY_LIST = "history"

/** The lazy content type of a row of posters on Home, Shows and Movies. */
private const val SHELF = "shelf"

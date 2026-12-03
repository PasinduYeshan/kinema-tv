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
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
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
            item(key = "continue") { Shelf("Continue watching", continuing, open, progress = { resumeFraction(app, it) }) }
        }
        if (saved.isNotEmpty()) item(key = "library") { Shelf("Your library", saved, open) }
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
    var items by remember(prefs.providers) { mutableStateOf(app.catalog.cachedRow(kind, genre)) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(prefs.providers, attempt) {
        if (items != null) return@LaunchedEffect
        error = null
        try {
            items = app.catalog.row(kind, genre).also(onLoaded)
        } catch (e: Exception) {
            error = e.message ?: "Couldn't load this row."
        }
    }
    val list = remember(items, exclude) { items?.filter { it.id !in exclude } }
    when {
        list != null -> if (list.isNotEmpty()) Shelf(title, list, open)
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

/** Position of the most recent unfinished playback of a title, 0..1. */
fun resumeFraction(app: KinemaApp, title: TitleRef): Float? {
    val p = app.library.state.value.progress
        .filterKeys { it == title.id || it.startsWith("${title.id}:") }
        .values.filter { !it.watched && it.positionMs > 0 }
        .maxByOrNull { it.updatedAt } ?: return null
    val duration = p.durationMs ?: return null
    return p.positionMs.toFloat() / duration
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

    LaunchedEffect(Unit) {
        // Opened from the search icon with nothing typed: go straight to the box.
        if (query.isEmpty()) runCatching { fieldFocus.requestFocus() }
    }

    suspend fun run(text: String) {
        if (text.trim().length < 2) {
            results = null
            return
        }
        busy = true
        error = null
        try {
            results = app.catalog.search(text)
        } catch (e: Exception) {
            error = e.message
        } finally {
            busy = false
        }
    }

    LaunchedEffect(query) {
        // Coming back to earlier results shows them at once; new text waits for typing to pause.
        app.catalog.cachedSearch(query)?.let { results = it; return@LaunchedEffect }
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
                    keyboardActions = KeyboardActions(onSearch = { scope.launch { run(query) } }),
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

/** Library: titles the user saved. */
@Composable
fun LibraryScreen(app: KinemaApp, open: (TitleRef) -> Unit, onBrowse: () -> Unit, listState: LazyListState) {
    val library by app.library.state.collectAsState()
    val movies = library.titles.map { it.title }.filter { it.kind == Kind.Movie }
    val series = library.titles.map { it.title }.filter { it.kind == Kind.Series }
    if (movies.isEmpty() && series.isEmpty()) {
        Message(
            "Your library is empty",
            "Open a title and choose Add to library to keep it here.",
            action = "Browse titles",
            onAction = onBrowse,
        )
        return
    }
    LazyColumn(state = listState, contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        if (series.isNotEmpty()) item { Shelf("Shows", series, open, progress = { resumeFraction(app, it) }) }
        if (movies.isNotEmpty()) item { Shelf("Movies", movies, open, progress = { resumeFraction(app, it) }) }
    }
}

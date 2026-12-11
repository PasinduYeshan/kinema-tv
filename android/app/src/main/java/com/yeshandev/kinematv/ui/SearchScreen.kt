package com.yeshandev.kinematv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.data.Suggestion
import com.yeshandev.kinematv.data.mergeResults
import com.yeshandev.kinematv.data.suggestions
import com.yeshandev.kinematv.model.Category
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The keys, six to a row: letters, then digits. */
private val KEYS = ('a'..'z').map { it.toString() } + ('1'..'9').map { it.toString() } + "0"

/**
 * Search: a keyboard of its own on the left, so the results beside it stay in
 * view, with suggestions under it. Before typing, the categories to browse.
 */
@Composable
fun SearchScreen(app: KinemaApp, open: (TitleRef) -> Unit, openCategory: (Category, Kind?) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val text = query.trim()
    val searching = text.length >= 2
    var results by remember { mutableStateOf(app.catalog.cachedSearch(text)) }
    var people by remember { mutableStateOf<List<Category.Person>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf<Kind?>(null) }
    val recent by app.recentSearches.state.collectAsState()
    val prefs by app.settings.state.collectAsState()
    // "All genres" is a tile, not something to search for.
    val categories = remember(prefs.providers) { app.catalog.categories().filter { it != Category.All } }
    val kinds = remember(categories) { categories.associateWith { app.catalog.kinds(it) } }

    // The TV's own keyboard, for letters this one doesn't have; only while it is open can the box take focus.
    var typing by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val firstKey = remember { FocusRequester() }
    val keyboardKey = remember { FocusRequester() }
    // Where focus goes back to after a title or category: saved, since this screen is rebuilt on return.
    var returnTo by rememberSaveable { mutableStateOf<String?>(null) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requester(id: String) = requesters.getOrPut(id) { FocusRequester() }
    // Back from the results goes up to the chosen All/Movies/Shows chip, not out of Search.
    val filterFocus = remember { FocusRequester() }
    var inResults by remember { mutableStateOf(false) }
    BackHandler(enabled = inResults && searching) { runCatching { filterFocus.requestFocus() } }

    val voice = rememberVoiceSearch(onPartial = { query = it }, onResult = { query = it })
    val listening = voice.state == Mic.Listening
    val micLine = micMessage(voice.state)?.takeIf { voice.state != Mic.NotHeard || query.isBlank() }

    LaunchedEffect(text, prefs.providers) {
        if (!searching) {
            results = null
            people = emptyList()
            error = null
            return@LaunchedEffect
        }
        app.catalog.cachedSearch(text)?.let { results = it; error = null } ?: delay(TYPING_PAUSE_MS)
        coroutineScope {
            // People only add suggestions; a failure there is quiet.
            launch {
                people = try { app.catalog.people(text) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
            }
            if (app.catalog.cachedSearch(text) == null) {
                busy = true
                try {
                    results = app.catalog.search(text)
                    error = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: "Search failed."
                } finally {
                    busy = false
                }
            }
        }
    }

    val merged = remember(results, text) { results?.let { mergeResults(it.first, it.second, text) } }
    val shown = remember(merged, filter) { merged?.filter { filter == null || it.kind == filter } }
    val list = remember(text, recent, kinds, merged, people) {
        suggestions(text, recent, kinds, merged.orEmpty(), people)
    }

    // A search that led somewhere is kept, so it is one press next time.
    val keep = { if (searching) app.recentSearches.add(text) }
    val pick: (Suggestion, String) -> Unit = { s, id ->
        when (s) {
            is Suggestion.Recent -> query = s.text
            is Suggestion.OfCategory -> { returnTo = id; keep(); openCategory(s.category, s.kind) }
            is Suggestion.Person -> { returnTo = id; keep(); openCategory(s.person, null) }
            is Suggestion.Title -> { returnTo = id; keep(); open(s.ref) }
        }
    }

    // Focus on opening: back where it was, else the first key.
    LaunchedEffect(Unit) {
        val back = returnTo
        if (back != null) {
            repeat(30) {
                withFrameNanos { }
                if (runCatching { requester(back).requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
        withFrameNanos { }
        runCatching { firstKey.requestFocus() }
    }
    LaunchedEffect(typing) {
        if (typing) {
            withFrameNanos { }
            runCatching { fieldFocus.requestFocus() }
            keyboard?.show()
        }
    }

    Row(
        Modifier
            .fillMaxSize()
            .padding(start = 48.dp, top = 24.dp, end = 12.dp)
            // A remote's number keys, or a real keyboard, type here too.
            .onKeyEvent { e ->
                if (typing || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val native = e.nativeKeyEvent
                when {
                    native.keyCode == AndroidKeyEvent.KEYCODE_DEL -> { query = query.dropLast(1); true }
                    native.unicodeChar.toChar().let { it.isLetterOrDigit() || it == ' ' } && native.unicodeChar != 0 -> {
                        query = (query + native.unicodeChar.toChar().lowercaseChar()).take(MAX_QUERY)
                        true
                    }
                    else -> false
                }
            },
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Column(Modifier.width(292.dp), verticalArrangement = Arrangement.spacedBy(KEY_GAP)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it.take(MAX_QUERY) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(color = Palette.text),
                    cursorBrush = SolidColor(Palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { typing = false; runCatching { keyboardKey.requestFocus() } }),
                    modifier = Modifier
                        .weight(1f)
                        .focusProperties { canFocus = typing }
                        .focusRequester(fieldFocus)
                        .onFocusChanged { if (!it.isFocused && typing) typing = false }
                        // Back stops typing here instead of leaving Search (the TV keyboard takes the first Back itself).
                        .onPreviewKeyEvent { e ->
                            if (e.key == Key.Back && e.type == KeyEventType.KeyUp) {
                                runCatching { keyboardKey.requestFocus() }
                                true
                            } else {
                                false
                            }
                        }
                        .dpadExit()
                        .border(2.dp, if (typing) Palette.accent else Palette.surfaceHigh, RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    decorationBox = { inner ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_search), null, tint = Palette.muted, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Box {
                                if (query.isEmpty()) {
                                    Text(
                                        if (listening) "Listening…" else "Title, category or person",
                                        color = Palette.muted,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                    )
                                }
                                inner()
                            }
                        }
                    },
                )
                if (voice.available) {
                    MicButton(
                        listening = listening,
                        onClick = { if (listening) voice.stop() else voice.start() },
                        // Moving off the microphone stops listening, keeping what was heard.
                        modifier = Modifier.onFocusChanged { if (!it.isFocused) voice.stop() },
                    )
                }
            }
            micLine?.let { (line, color) -> Text(line, color = color, style = MaterialTheme.typography.bodySmall) }
            KEYS.chunked(6).forEachIndexed { row, keys ->
                Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                    keys.forEach { k ->
                        Key(
                            onClick = { query = (query + k).take(MAX_QUERY) },
                            modifier = Modifier.weight(1f).then(if (row == 0 && k == "a") Modifier.focusRequester(firstKey) else Modifier),
                        ) { Text(k, style = MaterialTheme.typography.titleSmall) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                Key(onClick = { if (query.isNotEmpty() && !query.endsWith(" ")) query = (query + " ").take(MAX_QUERY) }, modifier = Modifier.weight(2f)) {
                    Text("Space", style = MaterialTheme.typography.labelMedium)
                }
                // Hold to clear it all.
                Key(onClick = { query = query.dropLast(1) }, onLongClick = { query = "" }, modifier = Modifier.weight(1f)) {
                    Icon(painterResource(R.drawable.ic_backspace), "Delete", modifier = Modifier.size(18.dp))
                }
                Key(onClick = { query = "" }, modifier = Modifier.weight(1.3f)) {
                    Text("Clear", style = MaterialTheme.typography.labelMedium)
                }
                Key(onClick = { typing = true }, modifier = Modifier.weight(1f).focusRequester(keyboardKey)) {
                    Icon(painterResource(R.drawable.ic_keyboard), "TV keyboard", modifier = Modifier.size(18.dp))
                }
            }
            // A short list (ten at most), so a plain scrolling column rather than a lazy one.
            Column(
                Modifier.weight(1f).padding(top = 6.dp).focusRestorer().verticalScroll(rememberScrollState()),
            ) {
                if (!searching && list.isNotEmpty()) {
                    Text("Recent searches", style = MaterialTheme.typography.labelMedium, color = Palette.muted, modifier = Modifier.padding(start = 10.dp, bottom = 4.dp))
                }
                list.forEach { s ->
                    val id = "s:${suggestionId(s)}"
                    key(id) { SuggestionRow(s, onClick = { pick(s, id) }, modifier = Modifier.focusRequester(requester(id))) }
                }
                if (!searching && list.isNotEmpty()) {
                    SuggestionRow(null, onClick = { app.recentSearches.clear(); runCatching { firstKey.requestFocus() } })
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        Column(Modifier.weight(1f).fillMaxSize()) {
            if (!searching) {
                Text("Browse by category", style = MaterialTheme.typography.titleMedium, color = Palette.text, modifier = Modifier.height(36.dp).padding(top = 6.dp))
                // Sixteen tiles at most: plain rows, no lazy grid.
                Column(
                    Modifier.padding(top = 8.dp, end = 8.dp).focusRestorer().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    categories.chunked(4).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { c ->
                                val id = "c:${c.key}"
                                key(id) {
                                    CategoryTile(c, onClick = { returnTo = id; openCategory(c, null) }, modifier = Modifier.weight(1f).focusRequester(requester(id)))
                                }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            } else {
                Row(Modifier.height(36.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.buttons), verticalAlignment = Alignment.CenterVertically) {
                    listOf(null to "All", Kind.Movie to "Movies", Kind.Series to "Shows").forEach { (k, label) ->
                        FilterChip(
                            selected = filter == k,
                            onClick = { filter = k },
                            colors = chipColors(),
                            scale = chipScale(),
                            modifier = if (filter == k) Modifier.focusRequester(filterFocus) else Modifier,
                        ) { Text(label) }
                    }
                }
                val r = shown
                when {
                    r == null && error != null -> Message("Search failed", error)
                    r == null -> Loading(if (busy) "Searching…" else "")
                    r.isEmpty() && merged.isNullOrEmpty() -> Message("No titles match \"$text\"", "Check the spelling, or try a category or a person.")
                    r.isEmpty() -> Message("No ${if (filter == Kind.Movie) "movies" else "shows"} match \"$text\"", "Try All.")
                    // Each search and filter has its own grid, so new results start at the top.
                    else -> key(text, filter) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp, end = 8.dp),
                            modifier = Modifier.focusRestorer().onFocusChanged { inResults = it.hasFocus },
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            items(r, key = { it.id }) { t ->
                                val id = "t:${t.id}"
                                PosterCard(
                                    t,
                                    onClick = { returnTo = id; keep(); open(t) },
                                    modifier = Modifier.focusRequester(requester(id)),
                                    info = PosterInfo(caption = resultCaption(t)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun suggestionId(s: Suggestion): String = when (s) {
    is Suggestion.Recent -> "r:${s.text}"
    is Suggestion.OfCategory -> "c:${s.category.key}:${s.kind}"
    is Suggestion.Person -> "p:${s.person.id}"
    is Suggestion.Title -> "t:${s.ref.id}"
}

/** One key of the search keyboard: turns white on focus, like every chip and row. */
@Composable
private fun Key(onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.height(KEY_HEIGHT),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Palette.surface,
            contentColor = Palette.text,
            focusedContainerColor = Palette.text,
            focusedContentColor = Palette.background,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = FOCUS_GROWTH),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
    }
}

/** A suggestion: its kind's icon, the words, and what it is. Null is "Clear recent searches". */
@Composable
private fun SuggestionRow(s: Suggestion?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (icon, label, kind) = when (s) {
        null -> Triple(R.drawable.ic_close, "Clear recent searches", null)
        is Suggestion.Recent -> Triple(R.drawable.ic_history, s.text, null)
        is Suggestion.OfCategory -> Triple(R.drawable.ic_tag, categoryTitle(s.category, s.kind), "Category")
        is Suggestion.Person -> Triple(R.drawable.ic_person, s.person.name, "Person")
        // The year tells apart titles of the same name (three Dunes).
        is Suggestion.Title -> Triple(
            if (s.ref.kind == Kind.Movie) R.drawable.ic_movie else R.drawable.ic_tv,
            s.ref.name,
            listOfNotNull(s.ref.year?.take(4), if (s.ref.kind == Kind.Movie) "Movie" else "Show").joinToString(" · "),
        )
    }
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(36.dp).onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = if (s == null) Palette.muted else Palette.text,
            focusedContainerColor = Palette.text,
            focusedContentColor = Palette.background,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(icon), null, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (kind != null) {
                Text(kind, style = MaterialTheme.typography.labelSmall, color = if (focused) Palette.outline else Palette.muted)
            }
        }
    }
}

private val KEY_HEIGHT = 30.dp
private val KEY_GAP = 6.dp
private const val MAX_QUERY = 200

/** How long typing must pause before a search goes out; picked keys are slower than typing. */
private const val TYPING_PAUSE_MS = 350L

/**
 * The line under a result: "2018 · Show · TMDB 7.2". With a score there is room
 * for only one kind, so a movie is "2006 · IMDb 7.5" and a show says so.
 */
private fun resultCaption(t: TitleRef): String {
    val kind = when {
        t.kind == Kind.Series -> "Show"
        t.score == null -> "Movie"
        else -> null
    }
    return listOfNotNull(t.year?.take(4), kind, t.score?.label).joinToString(" · ")
}

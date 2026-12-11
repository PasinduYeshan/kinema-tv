package com.yeshandev.kinematv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.model.Category
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Page
import com.yeshandev.kinematv.model.Sort
import com.yeshandev.kinematv.model.TitleRef
import kotlinx.coroutines.CancellationException

/** Quiet tints, so a row of tiles reads as separate things without shouting. */
private val TILE_TINTS = listOf(
    Color(0xFF3B2A2A), Color(0xFF2A3340), Color(0xFF3A3526), Color(0xFF263A33),
    Color(0xFF33293D), Color(0xFF2D3436), Color(0xFF3D2B33), Color(0xFF2A3A3D),
)

private fun tint(category: Category): Color =
    TILE_TINTS[Category.tiles.indexOf(category).coerceAtLeast(0) % TILE_TINTS.size]

/** A category to open: its name on a tinted tile. */
@Composable
fun CategoryTile(category: Category, onClick: () -> Unit, modifier: Modifier = Modifier, height: Dp = 72.dp) {
    Card(
        onClick = onClick,
        modifier = modifier.height(height),
        shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
        scale = CardDefaults.scale(focusedScale = FOCUS_GROWTH),
        colors = CardDefaults.colors(containerColor = tint(category), focusedContainerColor = tint(category)),
        border = CardDefaults.border(
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, Palette.text), shape = RoundedCornerShape(10.dp)),
        ),
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.BottomStart) {
            Text(category.label, style = MaterialTheme.typography.titleSmall, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "Crime shows", "Keanu Reeves movies": what a page or suggestion of a category lists. */
fun categoryTitle(category: Category, kind: Kind): String = "${category.label} ${if (kind == Kind.Movie) "movies" else "shows"}"

/**
 * One category as a grid: Shows or Movies, an order when the provider has more
 * than one, and more titles as you go down.
 */
@Composable
fun CategoryScreen(app: KinemaApp, category: Category, firstKind: Kind?, open: (TitleRef) -> Unit) {
    val prefs by app.settings.state.collectAsState()
    val library by app.library.state.collectAsState()
    val kinds = remember(category, prefs.providers) { app.catalog.kinds(category) }
    var kind by rememberSaveable { mutableStateOf(firstKind?.takeIf { it in kinds } ?: kinds.firstOrNull()) }
    val k = kind?.takeIf { it in kinds } ?: kinds.firstOrNull()
    if (k == null) {
        Message("Nothing to show", "${category.label} needs TMDB. Add a TMDB key in Settings.")
        return
    }
    val sorts = remember(category, k, prefs.providers) { app.catalog.sorts(category, k) }
    var chosenSort by rememberSaveable { mutableStateOf(Sort.Popular) }
    val sort = chosenSort.takeIf { it in sorts } ?: sorts.first()
    // The title to put focus back on when coming back from it.
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    // Back from anywhere in the grid goes to the filters: the chosen Movies/Shows chip, else the chosen order.
    val filterFocus = remember { FocusRequester() }
    val hasFilters = kinds.size > 1 || sorts.size > 1
    var inGrid by remember { mutableStateOf(false) }
    BackHandler(enabled = inGrid && hasFilters) { runCatching { filterFocus.requestFocus() } }

    Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
        Text(
            category.label,
            style = MaterialTheme.typography.headlineSmall,
            color = Palette.text,
            modifier = Modifier.padding(horizontal = 48.dp),
        )
        if (hasFilters) {
            Row(
                Modifier.padding(start = 48.dp, end = 48.dp, top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.buttons),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (kinds.size > 1) kinds.forEach { option ->
                    FilterChip(
                        selected = option == k,
                        onClick = { kind = option; openedId = null },
                        colors = chipColors(),
                        scale = chipScale(),
                        modifier = if (option == k) Modifier.focusRequester(filterFocus) else Modifier,
                    ) {
                        Text(if (option == Kind.Movie) "Movies" else "Shows")
                    }
                }
                if (kinds.size > 1 && sorts.size > 1) {
                    Box(Modifier.width(1.dp).height(24.dp).background(Palette.outline))
                }
                if (sorts.size > 1) sorts.forEach { option ->
                    FilterChip(
                        selected = option == sort,
                        onClick = { chosenSort = option; openedId = null },
                        colors = chipColors(),
                        scale = chipScale(),
                        modifier = if (option == sort && kinds.size <= 1) Modifier.focusRequester(filterFocus) else Modifier,
                    ) {
                        Text(option.label)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // Each kind and order keeps its own scroll position and pages.
        Box(Modifier.onFocusChanged { inGrid = it.hasFocus }) {
            key(k, sort) {
                TitleGrid(
                    cached = { app.catalog.cachedPage(category, k, sort, it) },
                    load = { app.catalog.browse(category, k, sort, it) },
                    failed = "Couldn't load ${categoryTitle(category, k).lowercase()}",
                    empty = "Try ${if (k == Kind.Movie) "Shows" else "Movies"} or another order.",
                    openedId = openedId,
                    onOpen = { openedId = it.id; open(it) },
                    info = { resumeInfo(library, it) },
                )
            }
        }
    }
}

/**
 * Titles as a grid that loads the next page as you near the end. Focus goes to
 * the title just come back from, else to the first one, unless [takeFocus] is
 * false (a filter just changed: focus stays on it).
 */
@Composable
internal fun TitleGrid(
    cached: (Int) -> Page?,
    load: suspend (Int) -> Page,
    failed: String,
    empty: String,
    openedId: String?,
    onOpen: (TitleRef) -> Unit,
    info: (TitleRef) -> PosterInfo,
    takeFocus: Boolean = true,
    onFocused: () -> Unit = {},
    onTotal: (Int?) -> Unit = {},
    /** A button for the empty page, such as Clear filters. */
    emptyAction: Pair<String, () -> Unit>? = null,
) {
    // Pages wanted so far; saved, so coming back loads them again (from the cache) and keeps the place.
    var wanted by rememberSaveable { mutableIntStateOf(1) }
    var items by remember { mutableStateOf(cached(1)?.items) }
    var loaded by remember { mutableIntStateOf(if (items != null) 1 else 0) }
    var more by remember { mutableStateOf(cached(1)?.more ?: true) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { cached(1)?.let { onTotal(it.total) } }
    LaunchedEffect(wanted, attempt) {
        error = null
        while (loaded < wanted && more) {
            val page = try {
                load(loaded + 1)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Couldn't load this page."
                return@LaunchedEffect
            }
            if (loaded == 0) onTotal(page.total)
            items = (items.orEmpty() + page.items).distinctBy { it.id }
            more = page.more && page.items.isNotEmpty()
            loaded++
        }
    }

    val list = items
    val grid = rememberLazyGridState()
    val requesters = remember { HashMap<String, FocusRequester>() }
    val current by rememberUpdatedState(list)
    val canLoad by rememberUpdatedState(more && error == null)
    // Near the end, the next page.
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            val size = current?.size ?: return@collect
            if (canLoad && last >= size - COLUMNS * 2) wanted = maxOf(wanted, loaded + 1)
        }
    }
    // Focus: the title just come back from, else the first one when the page opens.
    var focused by rememberSaveable { mutableStateOf(!takeFocus) }
    LaunchedEffect(list != null) {
        if (list.isNullOrEmpty()) return@LaunchedEffect
        val id = openedId?.takeIf { o -> list.any { it.id == o } } ?: if (!focused) list.first().id else return@LaunchedEffect
        withFrameNanos { }
        val index = list.indexOfFirst { it.id == id }
        if (grid.layoutInfo.visibleItemsInfo.none { it.index == index }) grid.scrollToItem(index)
        withFrameNanos { }
        runCatching { requesters.getOrPut(id) { FocusRequester() }.requestFocus() }
        focused = true
        onFocused()
    }

    when {
        list == null && error != null -> Message(failed, error, "Try again", { attempt++ }, takeFocus = takeFocus)
        list == null -> Loading("Loading…")
        list.isEmpty() -> Message("Nothing here yet", empty, emptyAction?.first, emptyAction?.second, takeFocus = takeFocus)
        else -> LazyVerticalGrid(
            columns = GridCells.Fixed(COLUMNS),
            state = grid,
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 8.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            // Back from the keyboard row or the chips lands on the poster left last.
            modifier = Modifier.fillMaxSize().focusRestorer(),
        ) {
            items(list, key = { it.id }) { title ->
                PosterCard(
                    title,
                    onClick = { onOpen(title) },
                    modifier = Modifier.focusRequester(requesters.getOrPut(title.id) { FocusRequester() }),
                    info = info(title),
                )
            }
            if (error != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Message("Couldn't load more", error, "Try again", { attempt++ })
                }
            } else if (more) {
                item(span = { GridItemSpan(maxLineSpan) }) { Loading("Loading more…", Modifier.fillMaxWidth()) }
            }
        }
    }
}

private const val COLUMNS = 6

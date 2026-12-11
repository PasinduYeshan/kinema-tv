package com.yeshandev.kinematv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.FilterChip
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.model.Filters
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.MinRating
import com.yeshandev.kinematv.model.Origin
import com.yeshandev.kinematv.model.Sort
import com.yeshandev.kinematv.model.TitleRef
import com.yeshandev.kinematv.model.Years
import java.text.NumberFormat

/** The filter whose choices are open in the side panel. */
private enum class Facet(val title: String) { Genre("Genre"), Year("Year"), Rating("Rating"), Language("Language"), Sort("Sort") }

/**
 * Movies or shows narrowed by genre, years, rating and language, in an order.
 * A category tile, or a choice in the filters on the Movies and Shows tabs,
 * opens it with that already set. Year, Rating and Language need TMDB; without
 * it only Genre shows.
 */
@Composable
fun FindScreen(app: KinemaApp, start: Filters, firstKind: Kind?, open: (TitleRef) -> Unit, startSort: Sort? = null) {
    val prefs by app.settings.state.collectAsState()
    val library by app.library.state.collectAsState()
    var filtersKey by rememberSaveable { mutableStateOf(start.key) }
    val filters = Filters.parse(filtersKey) ?: start
    var kind by rememberSaveable { mutableStateOf(firstKind ?: Kind.Movie) }
    val genres = remember(kind, prefs.providers) { app.catalog.genres(kind) }
    val sorts = remember(kind, filters, prefs.providers) { app.catalog.findSorts(kind, filters) }
    var chosenSort by rememberSaveable { mutableStateOf(startSort ?: Sort.Popular) }
    val sort = chosenSort.takeIf { it in sorts } ?: sorts.firstOrNull()
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    // Focus goes to the first poster only when the page opens; after a filter changes it stays put.
    var settled by rememberSaveable { mutableStateOf(false) }
    var total by remember { mutableStateOf<Int?>(null) }

    fun change(f: Filters) { filtersKey = f.key; openedId = null; total = null }

    // Back from anywhere in the grid goes to the chosen Movies/Shows chip.
    val kindFocus = remember { FocusRequester() }
    // Movies/Shows sit at the top right; Down from them goes to the filters, not past them to the grid.
    val genreFocus = remember { FocusRequester() }
    var inGrid by remember { mutableStateOf(false) }
    BackHandler(enabled = inGrid) { runCatching { kindFocus.requestFocus() } }

    val noun = if (kind == Kind.Movie) "movies" else "shows"
    Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (kind == Kind.Movie) "Find a movie" else "Find a show", style = MaterialTheme.typography.headlineSmall, color = Palette.text)
                // TMDB's totals for wide searches are rough (20,001 for every movie), so big ones are only "10,000+".
                val count = total?.let { "${NumberFormat.getIntegerInstance().format(minOf(it, 10_000))}${if (it > 10_000) "+" else ""} $noun" }
                Text(listOfNotNull(filters.summary, count).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                listOf(Kind.Movie, Kind.Series).forEach { option ->
                    FilterChip(
                        selected = option == kind,
                        onClick = { if (option != kind) { kind = option; openedId = null; total = null } },
                        colors = chipColors(),
                        scale = chipScale(),
                        modifier = (if (option == kind) Modifier.focusRequester(kindFocus) else Modifier)
                            .focusProperties { down = genreFocus },
                    ) {
                        Text(if (option == Kind.Movie) "Movies" else "Shows")
                    }
                }
            }
        }
        FilterBar(
            app, kind, filters, sorts, sort,
            onFilters = ::change,
            onSort = { chosenSort = it; openedId = null },
            modifier = Modifier.padding(start = 48.dp, end = 48.dp, top = 16.dp).focusProperties { up = kindFocus },
            firstChip = Modifier.focusRequester(genreFocus),
        )
        Spacer(Modifier.height(8.dp))
        Box(Modifier.onFocusChanged { inGrid = it.hasFocus }) {
            if (sort == null) {
                val why = filters.genre?.takeIf { it !in genres }?.let { "There is no ${it.label} genre for $noun here." }
                    ?: "These filters need TMDB. Add a TMDB key in Settings."
                Message("Nothing to show", why, "Clear filters", { change(Filters()) }, takeFocus = !settled)
            } else {
                key(kind, filtersKey, sort) {
                    TitleGrid(
                        cached = { app.catalog.cachedFind(kind, filters, sort, it) },
                        load = { app.catalog.find(kind, filters, sort, it) },
                        failed = "Couldn't load $noun",
                        empty = "No $noun match these filters.",
                        openedId = openedId,
                        onOpen = { openedId = it.id; open(it) },
                        info = { t -> resumeInfo(library, t) },
                        takeFocus = !settled,
                        onFocused = { settled = true },
                        onTotal = { total = it },
                        emptyAction = ("Clear filters" to { change(Filters()) }).takeIf { !filters.isEmpty },
                    )
                }
            }
        }
    }
}

/**
 * The filters in a row: Genre, and with TMDB Year, Rating and Language, then
 * Clear when something is set, and Sort on the right when there is a choice.
 * A chip opens its choices in a side panel; [onFilters] or [onSort] gets the pick.
 */
@Composable
internal fun FilterBar(
    app: KinemaApp,
    kind: Kind,
    filters: Filters,
    sorts: List<Sort>,
    sort: Sort?,
    onFilters: (Filters) -> Unit,
    onSort: (Sort) -> Unit,
    modifier: Modifier = Modifier,
    firstChip: Modifier = Modifier,
) {
    val prefs by app.settings.state.collectAsState()
    val full = remember(prefs.providers) { app.catalog.filtersActive }
    val genres = remember(kind, prefs.providers) { app.catalog.genres(kind) }
    var panel by remember { mutableStateOf<Facet?>(null) }
    // Coming down into the row lands on the chip used last, else Genre, not whichever sits below.
    val genreChip = remember { FocusRequester() }
    Row(
        modifier.fillMaxWidth().focusRestorer(genreChip).focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.buttons),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FacetChip("Genre", filters.genre?.label ?: "Any", filters.genre != null, firstChip.focusRequester(genreChip)) { panel = Facet.Genre }
        if (full) {
            FacetChip("Year", if (filters.years == Years.All) "Any" else filters.years.label, filters.years != Years.All) { panel = Facet.Year }
            FacetChip("Rating", if (filters.rating == MinRating.All) "Any" else filters.rating.label, filters.rating != MinRating.All) { panel = Facet.Rating }
            FacetChip("Language", filters.origin.label, filters.origin != Origin.All) { panel = Facet.Language }
        }
        if (!filters.isEmpty) {
            FilterChip(selected = false, onClick = { onFilters(Filters()) }, colors = chipColors(), scale = chipScale()) { Text("Clear") }
        }
        Spacer(Modifier.weight(1f))
        if (sort != null && sorts.size > 1) FacetChip("Sort", sort.label, false) { panel = Facet.Sort }
    }

    when (panel) {
        Facet.Genre -> ChoicePanel("Genre", onDismiss = { panel = null }, groups = listOf(
            null to (listOf(Choice("Any", filters.genre == null) { onFilters(filters.copy(genre = null)) }) +
                genres.map { g -> Choice(g.label, filters.genre == g) { onFilters(filters.copy(genre = g)) } }),
        ))
        Facet.Year -> ChoicePanel("Year", onDismiss = { panel = null }, groups = listOf(
            null to Years.entries.map { y -> Choice(y.label, filters.years == y) { onFilters(filters.copy(years = y)) } },
        ))
        Facet.Rating -> ChoicePanel("Rating", onDismiss = { panel = null }, groups = listOf(
            null to MinRating.entries.map { r -> Choice(r.label, filters.rating == r) { onFilters(filters.copy(rating = r)) } },
        ))
        Facet.Language -> ChoicePanel("Language", onDismiss = { panel = null }, groups = listOf(
            null to listOf(Choice("Any", filters.origin == Origin.All) { onFilters(filters.copy(origin = Origin.All)) }),
            "Language" to Origin.languages.map { o -> Choice(o.label, filters.origin == o) { onFilters(filters.copy(origin = o)) } },
            "Made in" to Origin.countries.map { o -> Choice(o.label, filters.origin == o) { onFilters(filters.copy(origin = o)) } },
        ))
        Facet.Sort -> ChoicePanel("Sort", onDismiss = { panel = null }, groups = listOf(
            null to sorts.map { o -> Choice(o.label, o == sort) { onSort(o) } },
        ))
        null -> {}
    }
}

/** A filter and its value: "Year 2010s". Filled when set. */
@Composable
private fun FacetChip(label: String, value: String, set: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilterChip(selected = set, onClick = onClick, colors = chipColors(), scale = chipScale(), modifier = modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, color = LocalContentColor.current.copy(alpha = 0.7f))
            Text(value)
        }
    }
}

private class Choice(val label: String, val selected: Boolean, val pick: () -> Unit)

/**
 * A filter's choices in a panel on the right, focus on the one chosen now.
 * OK picks and closes it; Back closes it.
 */
@Composable
private fun ChoicePanel(title: String, groups: List<Pair<String?, List<Choice>>>, onDismiss: () -> Unit) {
    val chosen = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Column(
                Modifier.fillMaxHeight().width(340.dp).background(Palette.surface)
                    .padding(horizontal = 24.dp, vertical = 32.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.text, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
                groups.forEach { (heading, choices) ->
                    if (heading != null) {
                        Text(heading, style = MaterialTheme.typography.labelMedium, color = Palette.muted, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
                    }
                    choices.forEach { c ->
                        PanelRow(
                            if (c.selected) R.drawable.ic_check else null,
                            c.label,
                            null,
                            if (c.selected) Modifier.focusRequester(chosen) else Modifier,
                        ) { c.pick(); onDismiss() }
                    }
                }
            }
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { chosen.requestFocus() }
        }
    }
}

package com.yeshandev.kinematv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.yeshandev.kinematv.model.TitleRef
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Release

/** A shelf's poster row: 2:3 card at 132 dp wide, title and year, and the focus padding. */
val POSTER_ROW_HEIGHT = 262.dp

val ScreenPadding = PaddingValues(horizontal = 48.dp, vertical = 24.dp)

/**
 * Called when a poster has had focus for a moment, to start loading its title
 * so opening it is quick. Provided by the root; does nothing in previews.
 */
val LocalPrefetch = staticCompositionLocalOf<(TitleRef) -> Unit> { {} }

/**
 * The poster a tab opened last, so Back from its page lands on it again: the row it
 * is in and its id. One per tab, saved with the tab. Plain fields, not state, so
 * noting a poster on OK redraws nothing.
 */
class BackTarget(var row: String? = null, var id: String? = null) {
    fun note(row: String, id: String) { this.row = row; this.id = id }
    fun clear() { row = null; id = null }
    fun idIn(row: String): String? = id?.takeIf { this.row == row }

    companion object {
        val Saver = listSaver<BackTarget, String>(
            save = { t -> if (t.row != null && t.id != null) listOf(t.row!!, t.id!!) else emptyList() },
            restore = { if (it.size == 2) BackTarget(it[0], it[1]) else BackTarget() },
        )
    }
}

/** The current tab's [BackTarget]; null where Back has no poster to come back to. */
val LocalBackTarget = staticCompositionLocalOf<BackTarget?> { null }

/**
 * The poster to focus on coming back, with a requester for that one poster only.
 * [page] is the lifecycle of the page it is on, to wait for its transition.
 */
class BackFocus(val id: String, internal val page: Lifecycle) {
    val requester = FocusRequester()
}

/** For the row named [row]: what to focus on coming back, read once when the row is first drawn. */
@Composable
fun rememberBackFocus(row: String): BackFocus? {
    val target = LocalBackTarget.current
    val page = LocalLifecycleOwner.current.lifecycle
    return remember { target?.idIn(row)?.let { BackFocus(it, page) } }
}

/** Puts [back]'s requester on the item with [id], and on no other. */
fun Modifier.backFocus(back: BackFocus?, id: String): Modifier =
    if (back != null && back.id == id) focusRequester(back.requester) else this

/**
 * Moves focus to [back]'s poster once the page has finished coming in. Focusing it
 * earlier runs the poster's focus animation under the page fade, which on a slow TV
 * makes every frame of the fade late.
 */
suspend fun focusBack(back: BackFocus) {
    awaitShown(back)
    runCatching { back.requester.requestFocus() }
}

/** Waits for the page's transition to end (its entry is resumed then) and one frame more. */
suspend fun awaitShown(back: BackFocus) {
    back.page.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
    withFrameNanos { }
}

/** What a poster shows about watching it: a bar for how far, a corner badge, and the line under the name. */
data class PosterInfo(val progress: Float? = null, val badge: String? = null, val caption: String? = null, val highlight: Boolean = false)

/**
 * A 2:3 poster card; the title shows when there is no poster. The line under
 * the name is [PosterInfo.caption] when there is one, else the year and the
 * score the list gave ("2019 · IMDb 8.5").
 */
@Composable
fun PosterCard(
    title: TitleRef,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    info: PosterInfo = PosterInfo(),
    onLongClick: (() -> Unit)? = null,
) {
    val progress = info.progress
    // A title that isn't out yet carries its date, unless the caller has a badge of its own.
    val outOn = remember(title.released, title.year) {
        if (Release.notOutYet(title, Release.today())) Release.shortDay(title.released) ?: title.year?.take(4) else null
    }
    val badgeText = info.badge ?: outOn
    val dateBadge = info.badge == null && outOn != null
    val prefetch = LocalPrefetch.current
    var focused by remember { mutableStateOf(false) }
    // Resting on a poster, not passing over it on the way along the row.
    LaunchedEffect(focused) {
        if (focused) {
            delay(PREFETCH_AFTER_MS)
            prefetch(title)
        }
    }
    Column(modifier.width(132.dp)) {
        Card(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).onFocusChanged { focused = it.isFocused },
            shape = CardDefaults.shape(RoundedCornerShape(8.dp)),
            scale = CardDefaults.scale(focusedScale = 1.06f),
        ) {
            Box(Modifier.fillMaxSize().background(Palette.surfaceHigh)) {
                Text(
                    title.name,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = Palette.muted,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                if (title.poster != null) {
                    AsyncImage(
                        model = title.poster,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                badgeText?.let { badge ->
                    Text(
                        badge,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            info.highlight -> Palette.onAccent
                            dateBadge -> Palette.accent
                            else -> Palette.text
                        },
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .background(if (info.highlight) Palette.accent else Palette.background.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (progress != null && progress > 0f) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Palette.background.copy(alpha = 0.75f))) {
                        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(5.dp).background(Palette.accent))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            title.name,
            style = MaterialTheme.typography.bodySmall,
            color = Palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            info.caption ?: outOn?.let { comingCaption(title, it) } ?: listOfNotNull(title.year, title.score?.label).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = Palette.muted,
            maxLines = 1,
        )
    }
}

private const val PREFETCH_AFTER_MS = 400L

/** "In cinemas 18 Dec" for a film, "Starts 18 Dec" for a show, "Coming 2027" with only a year. */
private fun comingCaption(title: TitleRef, on: String): String = when {
    on.length == 4 -> "Coming $on"
    title.kind == Kind.Movie -> "In cinemas $on"
    else -> "Starts $on"
}

/**
 * A titled row of posters. With [onLongPress], a long press on a poster calls
 * it. [focusAt] moves focus to that poster (the last one when the row is
 * shorter), for after one is taken away; [onFocused] then clears it.
 * Opening a poster notes it in the tab's [BackTarget] under [key], so Back
 * from its page lands on it.
 */
@Composable
fun Shelf(
    title: String,
    items: List<TitleRef>,
    onOpen: (TitleRef) -> Unit,
    info: (TitleRef) -> PosterInfo = { PosterInfo() },
    firstFocus: FocusRequester? = null,
    onLongPress: ((TitleRef) -> Unit)? = null,
    focusAt: Int? = null,
    onFocused: () -> Unit = {},
    key: String = title,
) {
    val rowState = rememberLazyListState()
    val requesters = remember { HashMap<String, FocusRequester>() }
    val target = LocalBackTarget.current
    val back = rememberBackFocus(key)
    // Only the row Back returns to starts an effect; the others draw as before.
    if (back != null) LaunchedEffect(back) {
        val index = items.indexOfFirst { it.id == back.id }
        if (index < 0) return@LaunchedEffect
        // The row keeps its place, but the poster may have moved in it (Continue watching after playing).
        awaitShown(back)
        if (rowState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            rowState.scrollToItem(index)
            withFrameNanos { }
        }
        runCatching { back.requester.requestFocus() }
    }
    LaunchedEffect(focusAt, items) {
        val at = focusAt ?: return@LaunchedEffect
        val index = at.coerceAtMost(items.lastIndex)
        if (index >= 0) {
            rowState.scrollToItem(index)
            withFrameNanos { }
            runCatching { requesters.getOrPut(items[index].id) { FocusRequester() }.requestFocus() }
        }
        onFocused()
    }
    Column(Modifier.fillMaxWidth()) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = Palette.text,
            modifier = Modifier.padding(start = 48.dp, bottom = 10.dp),
        )
        // Coming back to the row (Up or Down from the next one) lands on the poster left last,
        // not on whichever one sits under the poster you came from.
        LazyRow(
            state = rowState,
            modifier = Modifier.focusRestorer(),
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(items, key = { it.id }) { item ->
                var modifier = if (firstFocus != null && item == items.first()) Modifier.focusRequester(firstFocus) else Modifier
                if (onLongPress != null) modifier = modifier.focusRequester(requesters.getOrPut(item.id) { FocusRequester() })
                PosterCard(
                    item,
                    onClick = { target?.note(key, item.id); onOpen(item) },
                    modifier = modifier.backFocus(back, item.id),
                    info = info(item),
                    onLongClick = onLongPress?.let { { it(item) } },
                )
            }
        }
    }
}

@Composable
fun Message(
    title: String,
    body: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    focus: FocusRequester? = null,
    /** The page is only this message: its button takes focus, so OK presses it. */
    takeFocus: Boolean = false,
) {
    val own = remember { FocusRequester() }
    val button = focus ?: own
    if (takeFocus && action != null && onAction != null) {
        LaunchedEffect(Unit) { runCatching { button.requestFocus() } }
    }
    Column(
        modifier.fillMaxWidth().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.text)
        if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
        if (action != null && onAction != null) {
            Button(onClick = onAction, modifier = Modifier.focusRequester(button)) {
                Text(action)
            }
        }
    }
}

@Composable
fun Loading(label: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Palette.muted)
    }
}

fun formatSize(bytes: Long?): String? {
    if (bytes == null || bytes <= 0) return null
    val gb = bytes / 1e9
    return if (gb >= 1) "%.1f GB".format(gb) else "%.0f MB".format(bytes / 1e6)
}

/** Selected chips are filled with the accent so the current choice is obvious at a glance. */
@Composable
fun chipColors() = androidx.tv.material3.FilterChipDefaults.colors(
    selectedContainerColor = Palette.accent,
    selectedContentColor = Palette.onAccent,
    // Focus looks the same everywhere: a white fill, selected or not.
    focusedContainerColor = Palette.text,
    focusedContentColor = Palette.background,
    focusedSelectedContainerColor = Palette.text,
    focusedSelectedContentColor = Palette.background,
)

/**
 * Text fields keep D-pad up/down by default, which traps focus on a TV.
 * This moves focus out of the field instead.
 */
@Composable
fun Modifier.dpadExit(): Modifier {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        if (event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            androidx.compose.ui.input.key.Key.DirectionDown -> focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
            androidx.compose.ui.input.key.Key.DirectionUp -> focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
            else -> false
        }
    }
}

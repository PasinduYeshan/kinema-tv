package com.yeshandev.kinematv.ui

import androidx.activity.compose.BackHandler
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Border
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.res.painterResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Tab
import androidx.tv.material3.TabRow
import androidx.tv.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.TitleRef

private enum class TopTab(val label: String) { Home("Home"), Shows("Shows"), Movies("Movies"), Library("Watchlist"), Settings("Settings") }

private val tabs = TopTab.entries

@Composable
fun KinemaRoot(app: KinemaApp) {
    val nav = rememberNavController()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // A tab chosen from elsewhere (e.g. "Open Settings"); focus moves to it, since a
    // focused tab selects itself and the tab row would otherwise restore Home.
    var pendingTab by rememberSaveable { mutableStateOf<Int?>(null) }
    val tabFocus = remember { tabs.map { FocusRequester() } }
    // Each tab keeps its own scroll position and state while you move between tabs.
    val tabState = rememberSaveableStateHolder()
    val openTitle: (TitleRef) -> Unit = { nav.navigate(Routes.detail(Handoff.title(it))) }
    val openSources: (PlayTarget) -> Unit = { nav.navigate(Routes.sources(Handoff.target(it))) }

    // A poster that keeps focus starts loading its title and backdrop, so opening it is quick.
    val context = LocalContext.current
    val prefetch: (TitleRef) -> Unit = remember(app) {
        { ref ->
            app.catalog.prefetch(ref) { d ->
                d.background?.let { SingletonImageLoader.get(context).enqueue(ImageRequest.Builder(context).data(it).build()) }
            }
        }
    }

    CompositionLocalProvider(LocalPrefetch provides prefetch) {
    NavHost(nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            var barFocused by remember { mutableStateOf(false) }
            var confirmExit by remember { mutableStateOf(false) }
            // The current tab's list, so Back can scroll it to the top.
            var tabList by remember { mutableStateOf<LazyListState?>(null) }
            val scope = rememberCoroutineScope()
            val activity = LocalActivity.current

            // Back in a tab goes to the top bar; Back in the top bar asks before leaving.
            BackHandler {
                if (barFocused) {
                    confirmExit = true
                } else {
                    tabList?.let { scope.launch { it.scrollToItem(0) } }
                    runCatching { tabFocus[tab].requestFocus() }
                }
            }
            if (confirmExit) {
                ExitDialog(onExit = { activity?.finish() }, onStay = { confirmExit = false })
            }

            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .padding(start = 48.dp, top = 20.dp, end = 48.dp, bottom = 8.dp)
                        .onFocusChanged { barFocused = it.hasFocus }
                        // Coming up from the content lands on the tab you were on, not the nearest item.
                        .focusProperties { onEnter = { tabFocus[tab].requestFocus() } }
                        .focusGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Kinema",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = Palette.accent,
                        modifier = Modifier.padding(end = 32.dp),
                    )
                    IconButton(onClick = { nav.navigate(Routes.SEARCH) }, modifier = Modifier.padding(end = 12.dp)) {
                        Icon(painterResource(R.drawable.ic_search), contentDescription = "Search")
                    }
                    TabRow(selectedTabIndex = tab) {
                        tabs.forEachIndexed { index, t ->
                            Tab(
                                selected = tab == index,
                                onFocus = { if (pendingTab == null) tab = index },
                                modifier = Modifier.focusRequester(tabFocus[index]),
                            ) {
                                Text(t.label, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                            }
                        }
                    }
                }
                LaunchedEffect(pendingTab) {
                    val want = pendingTab ?: return@LaunchedEffect
                    tab = want
                    runCatching { tabFocus[want].requestFocus() }
                    pendingTab = null
                }
                tabState.SaveableStateProvider(tab) {
                    val list = rememberLazyListState()
                    SideEffect { tabList = list }
                    when (tabs[tab]) {
                        TopTab.Home -> HomeScreen(app, openTitle, list)
                        TopTab.Shows -> BrowseScreen(app, Kind.Series, openTitle, list)
                        TopTab.Movies -> BrowseScreen(app, Kind.Movie, openTitle, list)
                        TopTab.Library -> LibraryScreen(app, openTitle, onBrowse = { pendingTab = TopTab.Home.ordinal }, list)
                        TopTab.Settings -> SettingsScreen(app, list)
                    }
                }
            }
        }
        composable(Routes.SEARCH) { SearchScreen(app, openTitle) }
        composable(Routes.DETAIL) { entry ->
            val ref = entry.arguments?.getString("key")?.let(Handoff::title)
            if (ref == null) Message("This page has expired.", action = "Back", onAction = { nav.popBackStack() })
            else DetailScreen(app, ref, onPlay = openSources, onOpenTitle = openTitle)
        }
        composable(Routes.SOURCES) { entry ->
            val key = entry.arguments?.getString("key")
            val target = key?.let(Handoff::target)
            val auto = remember(key) { key != null && Handoff.autoPlay == key }
            if (auto) Handoff.autoPlay = null
            if (target == null) Message("This page has expired.", action = "Back", onAction = { nav.popBackStack() })
            else SourcesScreen(
                app,
                target,
                autoPlay = auto,
                onPlay = { request ->
                    nav.navigate(Routes.player(Handoff.play(request))) {
                        popUpTo(Routes.SOURCES) { inclusive = true }
                    }
                },
                onSettings = {
                    pendingTab = TopTab.Settings.ordinal
                    nav.popBackStack(Routes.HOME, inclusive = false)
                },
            )
        }
        composable(Routes.PLAYER) { entry ->
            val key = entry.arguments?.getString("key")
            // Held for this screen's life: the link is dropped on exit, and the screen must
            // not redraw as "expired" while it closes.
            val request = remember(key) { key?.let(Handoff::play) }
            if (request == null) Message("This video link has expired.", action = "Back", onAction = { nav.popBackStack() })
            else PlayerScreen(
                app,
                request,
                onExit = {
                    key?.let(Handoff::dropPlay)
                    nav.popBackStack()
                },
                onNext = { next, auto ->
                    key?.let(Handoff::dropPlay)
                    nav.popBackStack()
                    val target = Handoff.target(next)
                    if (auto) Handoff.autoPlay = target
                    nav.navigate(Routes.sources(target))
                },
            )
        }
    }
    }
}

/** Asks before leaving the app. "Keep watching" has focus, so a stray OK doesn't exit. */
@Composable
private fun ExitDialog(onExit: () -> Unit, onStay: () -> Unit) {
    val stayFocus = remember { FocusRequester() }
    Dialog(onDismissRequest = onStay, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .width(400.dp)
                .background(Palette.surface, RoundedCornerShape(20.dp))
                .border(1.dp, Palette.hairline, RoundedCornerShape(20.dp))
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(56.dp).background(Palette.accent.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_logout), contentDescription = null, tint = Palette.accent, modifier = Modifier.size(26.dp))
            }
            Text("Leave Kinema?", style = MaterialTheme.typography.headlineSmall, color = Palette.text, modifier = Modifier.padding(top = 4.dp))
            Text(
                "Your place in anything you were watching is saved.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.muted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            DialogButton("Keep watching", onStay, Modifier.focusRequester(stayFocus))
            DialogButton("Exit", onExit)
        }
    }
    LaunchedEffect(Unit) { runCatching { stayFocus.requestFocus() } }
}

/** A full-width pill: outlined at rest, filled with the accent when focused. */
@Composable
private fun DialogButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(48.dp),
        shape = ButtonDefaults.shape(CircleShape),
        scale = ButtonDefaults.scale(focusedScale = 1f),
        colors = ButtonDefaults.colors(
            containerColor = Palette.raised,
            contentColor = Palette.text,
            focusedContainerColor = Palette.accent,
            focusedContentColor = Palette.onAccent,
        ),
        border = ButtonDefaults.border(
            border = Border(BorderStroke(1.dp, Palette.outline), shape = CircleShape),
            focusedBorder = Border(BorderStroke(2.dp, Palette.accent), inset = (-3).dp, shape = CircleShape),
        ),
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}

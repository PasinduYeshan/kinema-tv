package com.yeshandev.kinematv.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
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
import com.yeshandev.kinematv.data.resumePoint
import com.yeshandev.kinematv.model.TitleDetail
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.model.Category
import com.yeshandev.kinematv.model.Filters
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Sort
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.TitleRef
import com.yeshandev.kinematv.data.ResumeLink
import com.yeshandev.kinematv.data.knownTitle
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow

private enum class TopTab(val label: String) { Home("Home"), Movies("Movies"), Shows("Shows"), Library("Watchlist"), Settings("Settings") }

private val tabs = TopTab.entries

private const val PAGE_FADE_MS = 150

@Composable
fun KinemaRoot(
    app: KinemaApp,
    link: MutableStateFlow<ResumeLink?>,
    /** Kinema came back after Android ended it: Home starts on Continue watching, on what was being watched. */
    focusContinue: Boolean = false,
) {
    val nav = rememberNavController()
    var continueFocus by remember { mutableStateOf(focusContinue) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // A tab chosen from elsewhere (e.g. "Open Settings"); focus moves to it, since a
    // focused tab selects itself and the tab row would otherwise restore Home.
    var pendingTab by rememberSaveable { mutableStateOf<Int?>(null) }
    val tabFocus = remember { tabs.map { FocusRequester() } }
    // Each tab keeps its own scroll position and state while you move between tabs.
    val tabState = rememberSaveableStateHolder()
    val openTitle: (TitleRef) -> Unit = { nav.navigate(Routes.detail(Handoff.title(it))) }
    val openResume: (TitleRef) -> Unit = { nav.navigate(Routes.resume(Handoff.title(it))) }
    val openSources: (PlayTarget) -> Unit = { nav.navigate(Routes.sources(Handoff.target(it))) }
    val openCategory: (Category, Kind?) -> Unit = { c, kind -> nav.navigate(Routes.category(Handoff.category(c), kind)) }
    val openFind: (Filters, Kind, Sort?) -> Unit = { f, kind, sort -> nav.navigate(Routes.find(f, kind, sort)) }

    // A poster that keeps focus starts loading its title and backdrop, so opening it is quick.
    val context = LocalContext.current
    val warm: (TitleDetail) -> Unit = remember(context) {
        { d -> d.background?.let { SingletonImageLoader.get(context).enqueue(ImageRequest.Builder(context).data(it).build()) } }
    }
    val prefetch: (TitleRef) -> Unit = remember(app) { { ref -> app.catalog.prefetch(ref, warm) } }
    // A Continue watching card opens the Resume screen, which needs only the season you are in.
    val prefetchResume: (TitleRef) -> Unit = remember(app) {
        { ref ->
            val at = app.library.state.value.resumePoint(ref.id)
            app.catalog.prefetchAround(ref, at?.season, at?.episode, warm)
        }
    }

    CompositionLocalProvider(LocalPrefetch provides prefetch) {
    // The default is a 700 ms cross-fade, which draws both whole screens each frame and runs at
    // about 18 fps on a TV. A short fade-in of the new screen alone keeps moving between them quick.
    NavHost(
        nav,
        startDestination = Routes.HOME,
        enterTransition = { fadeIn(tween(PAGE_FADE_MS)) },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { fadeIn(tween(PAGE_FADE_MS)) },
        popExitTransition = { ExitTransition.None },
    ) {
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
                    // The poster this tab opened last. Only the rows drawn on coming back look
                    // for it, so a row scrolled to later never pulls focus.
                    val back = rememberSaveable(saver = BackTarget.Saver) { BackTarget() }
                    LaunchedEffect(back) {
                        withFrameNanos { }
                        back.clear()
                    }
                    CompositionLocalProvider(LocalBackTarget provides back) {
                        when (tabs[tab]) {
                            TopTab.Home -> HomeScreen(app, openTitle, openResume, prefetchResume, openCategory, list, focusContinue = continueFocus, onContinueFocused = { continueFocus = false })
                            TopTab.Shows -> BrowseScreen(app, Kind.Series, openTitle, openFind, list)
                            TopTab.Movies -> BrowseScreen(app, Kind.Movie, openTitle, openFind, list)
                            TopTab.Library -> LibraryScreen(app, openTitle, onBrowse = { pendingTab = TopTab.Home.ordinal }, list)
                            TopTab.Settings -> SettingsScreen(app, list)
                        }
                    }
                }
            }
        }
        composable(Routes.SEARCH) { SearchScreen(app, openTitle, openCategory) }
        composable(Routes.CATEGORY) { entry ->
            val category = entry.arguments?.getString("key")?.let(Handoff::category)
            val kind = entry.arguments?.getString("kind")?.let { k -> Kind.entries.firstOrNull { it.name == k } }
            if (category == null) Message("This page has expired.", action = "Back", onAction = { nav.popBackStack() }, takeFocus = true)
            else Filters.of(category)?.let { FindScreen(app, it, kind, openTitle) } ?: CategoryScreen(app, category, kind, openTitle)
        }
        composable(Routes.FIND) { entry ->
            val filters = entry.arguments?.getString("filters")?.let(Filters::parse) ?: Filters()
            val kind = entry.arguments?.getString("kind")?.let { k -> Kind.entries.firstOrNull { it.name == k } }
            val sort = entry.arguments?.getString("sort")?.let { s -> Sort.entries.firstOrNull { it.name == s } }
            FindScreen(app, filters, kind, openTitle, startSort = sort)
        }
        composable(Routes.DETAIL) { entry ->
            val ref = entry.arguments?.getString("key")?.let(Handoff::title)
            if (ref == null) Message("This page has expired.", action = "Back", onAction = { nav.popBackStack() }, takeFocus = true)
            else DetailScreen(app, ref, onPlay = openSources, onOpenTitle = openTitle)
        }
        composable(Routes.RESUME) { entry ->
            val ref = entry.arguments?.getString("key")?.let(Handoff::title)
            if (ref == null) Message("This page has expired.", action = "Back", onAction = { nav.popBackStack() }, takeFocus = true)
            else ResumeScreen(
                app,
                ref,
                onPlay = { target, fromStart ->
                    val key = Handoff.target(target)
                    if (fromStart) Handoff.fromStart = key
                    nav.navigate(Routes.sources(key))
                },
                // In place of the Resume screen, so Back never comes round to it again.
                onTitle = {
                    nav.navigate(Routes.detail(Handoff.title(ref))) {
                        popUpTo(Routes.RESUME) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.SOURCES) { entry ->
            val key = entry.arguments?.getString("key")
            val target = key?.let(Handoff::target)
            val auto = remember(key) { key != null && Handoff.autoPlay == key }
            if (auto) Handoff.autoPlay = null
            val fromStart = remember(key) { key != null && Handoff.fromStart == key }
            if (fromStart) Handoff.fromStart = null
            val switched = remember(key) { Handoff.switched?.takeIf { it.key == key } }
            if (switched != null) Handoff.switched = null
            if (target == null) Message("This page has expired.", action = "Back", onAction = { nav.popBackStack() }, takeFocus = true)
            else SourcesScreen(
                app,
                target,
                autoPlay = auto,
                listOnly = switched != null,
                switched = switched,
                onPlay = { picked ->
                    val request = if (fromStart) {
                        PlayRequest(
                            picked.target, picked.url, picked.stream, picked.fileName, fromStart = true,
                            fallbacks = picked.fallbacks, triedBefore = picked.triedBefore, failed = picked.failed,
                        )
                    } else {
                        picked
                    }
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
            // Leaving the player for the title's page: the one under it when Play was pressed
            // there, else in place of the Resume screen (or on top of whatever was under it).
            val toTitle: (TitleRef) -> Unit = { title ->
                key?.let(Handoff::dropPlay)
                nav.popBackStack()
                val below = nav.currentBackStackEntry?.destination?.route
                if (below != Routes.DETAIL) {
                    if (below == Routes.RESUME) nav.popBackStack()
                    nav.navigate(Routes.detail(Handoff.title(title)))
                }
            }
            // The player is left for another screen: the Resume screen under it gives way
            // to the title page first, so Back from there never comes round to it again.
            val leaveFor: (title: TitleRef, route: String) -> Unit = { title, route ->
                key?.let(Handoff::dropPlay)
                nav.popBackStack()
                if (nav.currentBackStackEntry?.destination?.route == Routes.RESUME) {
                    nav.popBackStack()
                    nav.navigate(Routes.detail(Handoff.title(title)))
                }
                nav.navigate(route)
            }
            if (request == null) Message("This video link has expired.", action = "Back", onAction = { nav.popBackStack() }, takeFocus = true)
            else PlayerScreen(
                app,
                request,
                // Back lands on the title's page: the Resume screen under the player would
                // only repeat the player's own panel.
                onExit = {
                    if (nav.previousBackStackEntry?.destination?.route == Routes.RESUME) {
                        toTitle(request.target.title)
                    } else {
                        key?.let(Handoff::dropPlay)
                        nav.popBackStack()
                    }
                },
                // The list in place of the player; the source picked there resumes where this one was.
                onSources = { stream, failed, failedKeys ->
                    val target = Handoff.target(request.target)
                    Handoff.switched = Switched(target, streamKey(stream), failed, failedKeys)
                    leaveFor(request.target.title, Routes.sources(target))
                },
                onNext = { next, auto ->
                    val target = Handoff.target(next)
                    if (auto) Handoff.autoPlay = target
                    leaveFor(next.title, Routes.sources(target))
                },
                onTitle = { toTitle(request.target.title) },
            )
        }
    }

    // A resume link from a home screen: the Resume screen, then its sources, which start
    // the release played last on their own (or stay up to pick one) and resume where it was.
    // Back from the player lands on the title's page in place of the Resume screen.
    val pending by link.collectAsState()
    LaunchedEffect(pending) {
        val open = pending ?: return@LaunchedEffect
        link.value = null
        val title = app.library.state.value.knownTitle(open.id) ?: return@LaunchedEffect
        nav.popBackStack(Routes.HOME, inclusive = false)
        nav.navigate(Routes.resume(Handoff.title(title)))
        val target = Handoff.target(PlayTarget(title, open.season, open.episode))
        Handoff.autoPlay = target
        nav.navigate(Routes.sources(target))
    }
    }
}

/** Asks before leaving the app. "Keep watching" has focus, so a stray OK doesn't exit. */
@Composable
private fun ExitDialog(onExit: () -> Unit, onStay: () -> Unit) = ConfirmDialog(
    icon = R.drawable.ic_logout,
    title = "Leave Kinema?",
    body = "Your place in anything you were watching is saved.",
    first = "Keep watching",
    onFirst = onStay,
    second = "Exit",
    onSecond = onExit,
    onDismiss = onStay,
)

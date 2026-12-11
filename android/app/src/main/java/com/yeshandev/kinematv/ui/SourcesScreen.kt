package com.yeshandev.kinematv.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.data.episodeLabel
import com.yeshandev.kinematv.data.PlayMode
import com.yeshandev.kinematv.data.SavedRelease
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.StreamCandidate
import com.yeshandev.kinematv.core.ReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.yeshandev.kinematv.model.SourceRules
import com.yeshandev.kinematv.core.languageName
import androidx.tv.material3.LocalContentColor
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Widths of the quality, size and seeders columns, shared by the header and the rows.
private val QUALITY_W = 64.dp
private val SIZE_W = 72.dp
private val SEEDERS_W = 72.dp

/** The label shown in the quality column and on the filters: 2160p reads as 4K. */
private fun qualityLabel(s: StreamCandidate, info: ReleaseInfo): String =
    when (val q = s.quality ?: info.resolution) {
        "2160p" -> "4K"
        null -> "Other"
        else -> q
    }

/** Filters offered on a TV: 4K, 1080p and 720p, with anything lower or unknown under Other. */
private val FILTERS = setOf("4K", "1080p", "720p")
private fun filterOf(label: String?): String = label?.takeIf { it in FILTERS } ?: "Other"

/** At most this many audio languages are offered as filters, the most useful first. */
private const val MAX_AUDIO = 6

/** Sources: pick one stream to play. */
@Composable
fun SourcesScreen(
    app: KinemaApp,
    target: PlayTarget,
    onPlay: (PlayRequest) -> Unit,
    onSettings: () -> Unit,
    autoPlay: Boolean = false,
    listOnly: Boolean = false,
    switched: Switched? = null,
) {
    val context = LocalContext.current
    val prefs by app.settings.state.collectAsState()
    // Read live: the player saves its position as it closes, which may land after this opens.
    val library by app.library.state.collectAsState()
    val scope = rememberCoroutineScope()
    var streams by remember { mutableStateOf<List<StreamCandidate>?>(null) }
    var liked by remember { mutableStateOf<StreamCandidate?>(null) }
    var omitted by remember { mutableStateOf(0) }
    var cinemaHidden by remember { mutableStateOf(0) }
    var ownLanguage by remember { mutableStateOf<String?>(null) }
    // The short list until the viewer asks for the rest.
    var showAll by remember { mutableStateOf(false) }
    val revealFocus = remember { FocusRequester() }
    var loadError by remember { mutableStateOf<String?>(null) }
    var playError by remember { mutableStateOf<String?>(null) }
    // Sources that wouldn't start, here or in the player: marked on the list and not tried again.
    var failedKeys by remember { mutableStateOf(switched?.failedKeys.orEmpty()) }
    // Said while the next source prepares after one couldn't be.
    var retryNote by remember { mutableStateOf<String?>(null) }
    var preparing by remember { mutableStateOf<StreamCandidate?>(null) }
    // The player has the picked source: this page is on its way out.
    var handedOff by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var attempt by remember { mutableStateOf(0) }
    // Quality filter: null shows every source.
    var filter by remember { mutableStateOf<String?>(null) }
    // Audio language filter, a two-letter code in upper case: null shows every language.
    var audio by remember { mutableStateOf<String?>(null) }
    // Torrents already in the debrid account and ready: these start at once. Null until read.
    var ready by remember { mutableStateOf<Set<String>?>(null) }
    // Play from your account found nothing there, so the list stays up.
    var accountMiss by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    // The filter panel over the right of the list; Back closes it.
    var filtersOpen by remember { mutableStateOf(false) }
    var filtersUsed by remember { mutableStateOf(false) }
    val filterButton = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }

    // The source this page started by itself; Back while it prepares lets it go.
    var autoPick by remember { mutableStateOf<StreamCandidate?>(null) }
    BackHandler(enabled = preparing != null) {
        job?.cancel()
        preparing = null
        autoPick = null
    }
    BackHandler(enabled = filtersOpen && preparing == null) { filtersOpen = false }
    LaunchedEffect(filtersOpen) {
        kotlinx.coroutines.delay(50)
        if (filtersOpen) runCatching { panelFocus.requestFocus() }
        else if (filtersUsed) runCatching { filterButton.requestFocus() }
    }

    if (!app.playback.debridReady()) {
        LaunchedEffect(Unit) { runCatching { settingsFocus.requestFocus() } }
        Message(
            "Add your ${prefs.debrid.label} token to play",
            "Kinema plays sources through your own debrid account. Add the token in Settings, then come back.",
            action = "Open Settings",
            onAction = onSettings,
            focus = settingsFocus,
        )
        return
    }

    LaunchedEffect(Unit) { ready = app.playback.ready() }

    LaunchedEffect(target, attempt) {
        loadError = null
        try {
            // The title's details say the original language: usually loaded already, and for a
            // show only this episode's season is needed.
            val (result, detail) = coroutineScope {
                val detail = async { quietly { app.catalog.around(target.title, target.season, target.episode) } }
                app.playback.sources(target) to detail.await()
            }
            omitted = result.omitted
            cinemaHidden = result.streams.count { it.cinema }
            val own = detail?.ownLanguage
            val mine = app.settings.state.value.audioLanguage
            ownLanguage = own
            val reference = app.library.state.value.lastRelease[target.title.id]
            // Hundreds of release names to read and rank: off the main thread, so the screen keeps moving.
            val (best, list) = withContext(Dispatchers.Default) {
                val kept = result.streams.filterNot { it.cinema }
                val infos = kept.associateWith { app.playback.info(it) }
                // Best quality first; within a quality the film's own audio, then yours, then seeders.
                val sorted = kept.sortedWith(
                    compareByDescending<StreamCandidate> { SourceRules.qualityRank(it.quality ?: infos.getValue(it).resolution) }
                        .thenBy { SourceRules.audioGroup(infos.getValue(it).languages, own, mine) }
                        .thenByDescending { it.seeders ?: -1 },
                )
                // The source the player just left goes first, so OK on it carries on; one that
                // failed keeps its place, so focus starts on another. Else a release like the last
                // one played of this title: the next episode's match, or the same file when resuming.
                val first = sorted.firstOrNull { switched?.failed == false && streamKey(it) == switched.stream }
                    ?: app.playback.likeRelease(reference, sorted)?.let { sorted[it] }
                // The same release under several hashes is listed once: the liked one, else the best seeded.
                first to (listOfNotNull(first) + sorted).distinctBy { SourceRules.releaseKey(it.name, it.size) }
            }
            liked = best
            streams = list
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: "Couldn't load sources."
        }
    }

    /** True when the built-in player can play its audio, or an external player is on. */
    fun plays(s: StreamCandidate): Boolean =
        prefs.externalPlayer || SourceRules.builtInAudio(listOfNotNull(app.playback.info(s).audio, s.name, s.filename).joinToString(" "))

    /** The sources to try in turn if [stream] won't start. */
    fun fallbacksFor(stream: StreamCandidate): List<StreamCandidate> = SourceRules.fallbacks(
        streams.orEmpty(),
        stream,
        rank = { SourceRules.qualityRank(it.quality ?: app.playback.info(it).resolution) },
        playable = ::plays,
        release = { SourceRules.releaseKey(it.name, it.size) },
        skip = { streamKey(it) in failedKeys },
    )

    /**
     * Prepares [first] and hands it to the player. When it can't be prepared, the next
     * of its fallbacks is tried, and so on; the player gets the ones still left.
     */
    fun play(first: StreamCandidate) {
        playError = null
        retryNote = null
        val chain = fallbacksFor(first)
        job = scope.launch {
            var stream = first
            val left = chain.toMutableList()
            var tried = 0
            try {
                while (true) {
                    preparing = stream
                    val resolved = try {
                        app.playback.resolve(target, stream)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failedKeys = failedKeys + streamKey(stream)
                        val next = left.removeFirstOrNull()
                        if (next == null) {
                            retryNote = null
                            playError = if (tried > 0) {
                                "None of these sources could be prepared. Pick another."
                            } else {
                                e.message ?: "Couldn't prepare this stream."
                            }
                            return@launch
                        }
                        tried++
                        retryNote = "That source couldn't be prepared. Trying another  ·  $tried of ${chain.size}"
                        stream = next
                        continue
                    }
                    app.library.rememberRelease(target.title.id, SavedRelease(stream.name, stream.filename ?: resolved.fileName, resolved.file.size))
                    app.library.touch(target.title)
                    if (app.settings.state.value.externalPlayer) {
                        // The user chose an external player: it receives the debrid link.
                        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(resolved.url), "video/*")
                            .putExtra("title", "${target.title.name} ${target.label}")
                        try {
                            context.startActivity(intent)
                        } catch (e: ActivityNotFoundException) {
                            playError = "No video player app is installed. Install one (for example VLC) or turn off External player in Settings."
                        }
                    } else {
                        handedOff = true
                        onPlay(PlayRequest(target, resolved.url, stream, resolved.fileName, fallbacks = left, triedBefore = tried, failed = failedKeys))
                    }
                    return@launch
                }
            } finally {
                preparing = null
            }
        }
    }

    // From the next-episode countdown: start the release like the last one played, when
    // there is one. With Play set to Best 4K or Best 1080p, start that release when it is
    // within the quality, else the top of the short list within it; set to your account,
    // start that release or the best one already in the debrid account. Otherwise, or
    // with no pick, the list stays up.
    var autoStarted by remember { mutableStateOf(false) }
    // When this page may start a source by itself, it keeps saying it is loading until it has
    // decided, and while that source prepares and the player takes over, so the list doesn't
    // flash up on the way to the player. Back while it prepares shows the list.
    val startsAlone = autoPlay || (!listOnly && (prefs.playMode.maxResolution != null || prefs.playMode == PlayMode.Account))
    var decided by remember { mutableStateOf(false) }
    val starting = startsAlone && (!decided || (autoPick != null && (preparing != null || handedOff)))
    LaunchedEffect(streams, ready) {
        val all = streams ?: return@LaunchedEffect
        if (autoStarted || accountMiss) return@LaunchedEffect
        // DTS and TrueHD are passed over: the built-in player may not play them; an external player can.
        // Best 1080p never starts a 4K release; a lower quality is fine when there is no 1080p.
        val cap = prefs.playMode.maxResolution
        val fits = { s: StreamCandidate -> SourceRules.withinQuality(s.quality ?: app.playback.info(s).resolution, cap) }
        val best = {
            liked?.takeIf(fits) ?: SourceRules.shortList(
                all.filter { plays(it) && fits(it) && streamKey(it) !in failedKeys },
                { filterOf(qualityLabel(it, app.playback.info(it))) },
                { it.seeders },
            ).firstOrNull()
        }
        val pick = when {
            autoPlay -> if (cap != null) best() else liked
            listOnly -> null
            cap != null -> best()
            prefs.playMode == PlayMode.Account -> {
                val inAccount = ready ?: return@LaunchedEffect
                // The list is already best first; seeders don't matter for a ready torrent.
                (liked?.takeIf { it.infoHash in inAccount } ?: all.firstOrNull { it.infoHash in inAccount && plays(it) })
                    .also { if (it == null) accountMiss = true }
            }
            else -> null
        }
        if (pick != null) {
            autoStarted = true
            autoPick = pick
            play(pick)
        }
        decided = true
    }

    // Focus the best source once the list shows (not from a lazy item, which may never compose).
    LaunchedEffect(streams, starting) {
        if (!starting && !streams.isNullOrEmpty()) {
            kotlinx.coroutines.delay(100)
            runCatching { firstFocus.requestFocus() }
        }
    }

    val heading = listOfNotNull(target.title.name, episodeLabel(target.season, target.episode)).joinToString(" · ")
    val list = streams
    val labels = remember(list) { list.orEmpty().associateWith { qualityLabel(it, app.playback.info(it)) } }
    val audios = remember(list) { list.orEmpty().associateWith { SourceRules.audioLanguages(app.playback.info(it).languages) } }
    // Audio filters, only when there is a choice: the film's own language, then yours, then the most common.
    val audioChoices = remember(audios, ownLanguage, prefs.audioLanguage) {
        SourceRules.audioChoices(audios.values, ownLanguage, prefs.audioLanguage ?: "en")
            // A code Kinema can't name (a country flag such as IN) is left under Any audio.
            .mapNotNull { code -> languageName(code.lowercase())?.takeIf { !it.equals(code, ignoreCase = true) }?.let { code to it } }
            .take(MAX_AUDIO)
            .takeIf { it.size > 1 }
            .orEmpty()
    }
    val hasAudio = { s: StreamCandidate, a: String? -> a == null || a in audios[s].orEmpty() }
    val hasQuality = { s: StreamCandidate, q: String? -> q == null || filterOf(labels[s]) == q }
    // Quality filters in the list's own order (best first), only when there is a choice.
    val qualities = remember(list) { list.orEmpty().map { filterOf(labels[it]) }.distinct().takeIf { it.size > 1 }.orEmpty() }
    val inFilter = remember(list, audio, filter) { list?.filter { hasAudio(it, audio) && hasQuality(it, filter) } }
    // Each count is for the other column's choice, so it says what picking the option leaves.
    val qualityOptions = (listOf<String?>(null) + qualities).map { q ->
        FilterOption(q, q ?: "All", list.orEmpty().count { hasAudio(it, audio) && hasQuality(it, q) })
    }
    val audioOptions = (listOf<Pair<String, String>?>(null) + audioChoices).map { c ->
        FilterOption(c?.first, c?.second ?: "Any audio", list.orEmpty().count { hasAudio(it, c?.first) && hasQuality(it, filter) })
    }
    val canFilter = qualities.isNotEmpty() || audioChoices.isNotEmpty()
    // The short list: the liked release, then the best few of each quality. The rest follow it
    // under Show all, so the rows already seen stay where they were.
    val short = remember(inFilter, liked) {
        inFilter?.let { l ->
            val like = liked?.takeIf { it in l }
            listOfNotNull(like) + SourceRules.shortList(l - setOfNotNull(like), { filterOf(labels[it]) }, { it.seeders })
        }
    }
    val rest = remember(inFilter, short) { if (inFilter == null || short == null) emptyList() else inFilter - short.toSet() }
    // Nothing healthy enough for the short list: everything is shown at once.
    val expanded = showAll || short.isNullOrEmpty()
    val shown = if (starting) null else if (expanded) short.orEmpty() + rest else short
    LaunchedEffect(showAll) {
        if (showAll) {
            kotlinx.coroutines.delay(50)
            runCatching { revealFocus.requestFocus() }
        }
    }
    val kindWord = if (target.season != null) "episode" else "film"
    val summary = listOfNotNull(
        // Worth saying only when it puts another language ahead of yours (English when unset).
        ownLanguage?.takeIf { own -> !own.equals(prefs.audioLanguage ?: "en", ignoreCase = true) }
            ?.let { languageName(it.lowercase()) }?.let { "$it audio first, its own language" },
        if (!expanded && rest.isNotEmpty()) "Best ${short.orEmpty().size} of ${inFilter.orEmpty().size}" else null,
        inFilter.orEmpty().count { it.infoHash in ready.orEmpty() }.takeIf { it > 0 }?.let { "$it in your ${prefs.debrid.label} account" },
        cinemaHidden.takeIf { it > 0 }?.let { if (it == 1) "1 cinema copy hidden" else "$it cinema copies hidden" },
    ).joinToString(" · ")
    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(heading, style = MaterialTheme.typography.headlineSmall, color = Palette.text)
                            Text(
                                "Sources from ${prefs.indexer.label} · played through ${prefs.debrid.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Palette.muted,
                            )
                        }
                        if (canFilter && !starting) {
                            OutlinedButton(
                                onClick = { filtersUsed = true; filtersOpen = true },
                                modifier = Modifier.focusRequester(filterButton),
                            ) {
                                Icon(painterResource(R.drawable.ic_filter), contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Filter")
                            }
                        }
                    }
                    // What the filters keep, then the summary: the button itself says nothing more.
                    val active = listOfNotNull(filter, audio?.let { a -> audioChoices.firstOrNull { it.first == a }?.second?.let { "$it audio" } })
                    if (!shown.isNullOrEmpty() && (active.isNotEmpty() || summary.isNotEmpty())) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            active.forEach { ActiveFilter(it) }
                            if (summary.isNotEmpty()) Text(summary, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                        }
                    }
                    preparing?.let {
                        val back = if (autoStarted) "Press Back to pick another source." else "Press Back to cancel."
                        Text("Preparing on ${prefs.debrid.label}… This can take up to a minute. $back", color = Palette.accent)
                    }
                    if (preparing != null) retryNote?.let { Text(it, color = Palette.accent) }
                    playError?.let { Text(it, color = Palette.error) }
                    // From the player, after more than one source wouldn't start there.
                    if (switched != null && switched.failedKeys.size > 1 && preparing == null && playError == null) {
                        Text("${switched.failedKeys.size} sources wouldn't start on this TV. They're marked below.", color = Palette.error)
                    }
                // From the player: whichever source is picked starts where it left off.
                if (switched != null && preparing == null) {
                    val at = library.entry(target.title.id, target.season, target.episode)
                        ?.takeIf { !it.watched && it.positionMs > 5_000 }?.positionMs
                    if (at != null) Text("The source you pick starts at ${clock(at)}, where you were.", color = Palette.accent)
                }
                    if (accountMiss && preparing == null) {
                        Text("Nothing for this $kindWord is in your ${prefs.debrid.label} account yet, so pick a source.", color = Palette.muted)
                    }
                    if (!shown.isNullOrEmpty()) ColumnHeader()
                }
            }
            when {
                loadError != null -> item { Message("Couldn't load sources", loadError, action = "Try again", onAction = { attempt++ }, takeFocus = true) }
                shown == null -> item { if (preparing == null) Loading(if (list == null) "Finding sources…" else "Starting…") }
                shown.isEmpty() && cinemaHidden > 0 && filter == null -> item {
                    val inLibrary = app.library.state.collectAsState().value.titles.any { it.title.id == target.title.id }
                    LaunchedEffect(Unit) { runCatching { settingsFocus.requestFocus() } }
                    Message(
                        "Only cinema copies so far",
                        "Every source ${prefs.indexer.label} has for this $kindWord was recorded in a cinema, so Kinema hides them. " +
                            "A proper copy usually turns up once it is out to stream or on disc.",
                        action = if (inLibrary) "In watchlist" else "Watchlist",
                        onAction = { app.library.toggle(target.title) },
                        focus = settingsFocus,
                    )
                }
                shown.isEmpty() -> item {
                    Message(
                        "No sources found",
                        "${prefs.indexer.label} has nothing for this ${if (target.season != null) "episode" else "title"}" +
                            (if (omitted > 0) " ($omitted direct links skipped)" else "") + ". Try the other indexer in Settings.",
                    )
                }
                else -> {
                    // Focus starts on the first source that hasn't failed.
                    val focusIndex = shown.indexOfFirst { streamKey(it) !in failedKeys }.coerceAtLeast(0)
                    itemsIndexed(shown, key = { _, s -> "${s.infoHash}:${s.fileIndex}" }) { index, s ->
                        SourceRow(
                            app, s, labels[s].orEmpty(),
                            inAccount = s.infoHash in ready.orEmpty(),
                            like = when {
                                streamKey(s) in failedKeys -> "COULDN'T PLAY ON THIS TV"
                                switched != null && streamKey(s) == switched.stream ->
                                    if (switched.failed) "COULDN'T PLAY ON THIS TV" else "PLAYING NOW · OK CARRIES ON"
                                s != liked -> null
                                target.season != null -> "LIKE THE LAST EPISODE YOU PLAYED"
                                else -> "LAST PLAYED"
                            },
                            enabled = preparing == null,
                            onClick = { play(s) },
                            modifier = when {
                                index == focusIndex -> Modifier.focusRequester(firstFocus)
                                showAll && index == short.orEmpty().size -> Modifier.focusRequester(revealFocus)
                                else -> Modifier
                            },
                        )
                    }
                    if (!expanded && rest.isNotEmpty()) {
                        item(key = "show-all") {
                            ShowAllRow(inFilter.orEmpty().size, filtered = filter != null || audio != null, enabled = preparing == null) { showAll = true }
                        }
                    }
                }
            }
        }
        if (filtersOpen) {
            FilterPanel(
                qualities = qualityOptions.takeIf { qualities.isNotEmpty() }.orEmpty(),
                quality = filter,
                audios = audioOptions.takeIf { audioChoices.isNotEmpty() }.orEmpty(),
                audio = audio,
                matching = inFilter.orEmpty().size,
                firstFocus = panelFocus,
                onQuality = { q ->
                    filter = q
                    // A language with no source in this quality is let go.
                    if (list.orEmpty().none { hasAudio(it, audio) && hasQuality(it, q) }) audio = null
                    showAll = false
                },
                onAudio = { a ->
                    audio = a
                    if (list.orEmpty().none { hasAudio(it, a) && hasQuality(it, filter) }) filter = null
                    showAll = false
                },
                onClear = {
                    filter = null
                    audio = null
                    showAll = false
                    // Clear goes away with the filters, so focus moves to All rather than behind the panel.
                    scope.launch {
                        kotlinx.coroutines.delay(50)
                        runCatching { panelFocus.requestFocus() }
                    }
                },
            )
        }
    }
}

/** One option in the filter panel, and how many sources picking it leaves. */
private class FilterOption(val key: String?, val label: String, val count: Int)

/** A filter that is on, shown before the summary line. */
@Composable
private fun ActiveFilter(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        color = Palette.accent,
        modifier = Modifier.background(Color(0xFF2A2416), RoundedCornerShape(11.dp)).padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

/**
 * Quality and audio side by side in a panel over the right of the list. OK
 * picks and the panel stays open, so both can be set and the list behind
 * changes at once; Back closes it. Focus stays in the panel while it is open.
 */
@Composable
private fun FilterPanel(
    qualities: List<FilterOption>,
    quality: String?,
    audios: List<FilterOption>,
    audio: String?,
    matching: Int,
    firstFocus: FocusRequester,
    onQuality: (String?) -> Unit,
    onAudio: (String?) -> Unit,
    onClear: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color(0x6608090C)), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier
                .width(460.dp)
                .fillMaxHeight()
                .background(Palette.surface)
                .padding(horizontal = 24.dp, vertical = 28.dp)
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Filter sources", style = MaterialTheme.typography.titleLarge, color = Palette.text)
                if (qualities.isNotEmpty() && audios.isNotEmpty()) {
                    Text("Each count is for your choice in the other column.", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                // The chosen quality takes focus first, else the chosen language.
                val focusQuality = qualities.isNotEmpty()
                if (qualities.isNotEmpty()) {
                    FilterColumn("QUALITY", qualities, quality, firstFocus.takeIf { focusQuality }, Modifier.weight(1f), onQuality)
                }
                if (audios.isNotEmpty()) {
                    FilterColumn("AUDIO", audios, audio, firstFocus.takeIf { !focusQuality }, Modifier.weight(1f), onAudio)
                }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.surfaceHigh))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                Text(
                    (if (matching == 1) "1 source" else "$matching sources") + " · Back to see them",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.muted,
                    modifier = Modifier.weight(1f),
                )
                if (quality != null || audio != null) OutlinedButton(onClick = onClear) { Text("Clear filters") }
            }
        }
    }
}

@Composable
private fun FilterColumn(
    heading: String,
    options: List<FilterOption>,
    chosen: String?,
    focus: FocusRequester?,
    modifier: Modifier,
    onPick: (String?) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            heading,
            style = MaterialTheme.typography.labelSmall,
            color = Palette.muted,
            modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
        )
        options.forEach { o ->
            val on = o.key == chosen
            DenseListItem(
                selected = false,
                onClick = { onPick(o.key) },
                modifier = Modifier.fillMaxWidth().then(if (on && focus != null) Modifier.focusRequester(focus) else Modifier),
                leadingContent = {
                    Box(Modifier.size(18.dp)) {
                        if (on) Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                },
                headlineContent = { Text(o.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (on) FontWeight.SemiBold else null) },
                trailingContent = { Text(o.count.toString(), style = MaterialTheme.typography.bodySmall) },
                shape = ListItemDefaults.shape(RoundedCornerShape(8.dp)),
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = if (on) Palette.accent else Palette.text,
                    focusedContainerColor = Palette.text,
                    focusedContentColor = Palette.background,
                ),
                scale = ListItemDefaults.scale(focusedScale = 1f),
            )
        }
    }
}

/** Calls [block], or gives null when it fails for any reason but cancellation. */
private suspend fun <T> quietly(block: suspend () -> T): T? =
    try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

/** The last row of the short list: the rest of the sources, in the same order. */
@Composable
private fun ShowAllRow(count: Int, filtered: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Palette.text,
            focusedContainerColor = Palette.text,
            focusedContentColor = Palette.background,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Palette.outline)),
            focusedBorder = Border(BorderStroke(2.dp, Palette.accent)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).padding(start = QUALITY_W + 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Show all $count sources", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(if (filtered) "Every one your filters keep, in the same order" else "Every quality, size and language, in the same order", fontSize = 13.sp, color = LocalContentColor.current.copy(alpha = 0.7f))
        }
    }
}

private val HeaderStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)

@Composable
private fun ColumnHeader() {
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("QUALITY", Modifier.width(QUALITY_W), style = HeaderStyle, color = Palette.muted)
        Text("RELEASE", Modifier.weight(1f), style = HeaderStyle, color = Palette.muted)
        Text("SIZE", Modifier.width(SIZE_W), style = HeaderStyle, color = Palette.muted, textAlign = TextAlign.End)
        Text("SEEDERS", Modifier.width(SEEDERS_W), style = HeaderStyle, color = Palette.muted, textAlign = TextAlign.End)
    }
}

/** A small label. HDR formats are filled with the accent so they stand out. */
@Composable
private fun Badge(text: String, background: Color, color: Color) {
    Box(
        Modifier.height(20.dp).background(background, RoundedCornerShape(5.dp)).padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

@Composable
private fun SourceRow(app: KinemaApp, s: StreamCandidate, quality: String, inAccount: Boolean, like: String?, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val info = remember(s) { app.playback.info(s) }
    val title = s.name.lines().firstOrNull { it.isNotBlank() }.orEmpty()
    val tags = listOfNotNull(
        info.audio,
        info.codec,
        info.source,
        info.languages.take(3).joinToString(" ").ifEmpty { null },
        info.tracker,
    )
    var focused by remember { mutableStateOf(false) }
    // On the light focus fill, badges and the accent need darker shades to stay readable.
    val tagBg = if (focused) Color(0xFFDCDDE2) else Palette.surfaceHigh
    val tagFg = if (focused) Color(0xFF2A2C33) else Color(0xFFC9CCD4)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Palette.text,
            focusedContainerColor = Palette.text,
            focusedContentColor = Palette.background,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Palette.muted,
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Palette.accent))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.width(QUALITY_W)) {
                Badge(quality, if (focused) Palette.background else Palette.surfaceHigh, Palette.accent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (like != null) {
                    Text(
                        like,
                        style = HeaderStyle,
                        color = if (focused) Color(0xFF8A5A00) else Palette.accent,
                    )
                }
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (inAccount || info.hdr.isNotEmpty() || tags.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        // Already in the debrid account: it starts at once.
                        if (inAccount) Badge("In your account", Palette.ok, Color(0xFF0B2A14))
                        info.hdr.forEach { Badge(it, Palette.accent, Palette.onAccent) }
                        tags.forEach { Badge(it, tagBg, tagFg) }
                    }
                }
            }
            Text(formatSize(s.size) ?: "–", Modifier.width(SIZE_W), fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End, maxLines = 1)
            Text(
                s.seeders?.toString() ?: "–",
                Modifier.width(SEEDERS_W),
                fontSize = 14.sp,
                textAlign = TextAlign.End,
                maxLines = 1,
                color = if (focused) Palette.background else Palette.muted,
            )
        }
    }
}

/** A source as the player names it to the list: info hash and file index. */
/** A position as 23:41, or 1:02:11 past an hour. */
private fun clock(ms: Long): String {
    val t = ms / 1000
    val h = t / 3600
    val m = t % 3600 / 60
    val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

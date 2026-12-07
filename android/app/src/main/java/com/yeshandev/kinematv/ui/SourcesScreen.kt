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
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.focus.focusRequester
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
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.data.PlayMode
import com.yeshandev.kinematv.data.SavedRelease
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.StreamCandidate
import uniffi.kinema_tv_core.ReleaseInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.yeshandev.kinematv.model.SourceRules
import uniffi.kinema_tv_core.languageName
import androidx.tv.material3.LocalContentColor
import kotlinx.coroutines.launch

private val QUALITY_RANK = mapOf("2160p" to 4, "1080p" to 3, "720p" to 2, "480p" to 1)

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
) {
    val context = LocalContext.current
    val prefs by app.settings.state.collectAsState()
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
    var preparing by remember { mutableStateOf<StreamCandidate?>(null) }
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

    BackHandler(enabled = preparing != null) {
        job?.cancel()
        preparing = null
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
            // The title's page has usually loaded its detail already; it says the original language.
            val (result, detail) = coroutineScope {
                val detail = async { quietly { app.catalog.detail(target.title) } }
                app.playback.sources(target) to detail.await()
            }
            omitted = result.omitted
            cinemaHidden = result.streams.count { it.cinema }
            val own = detail?.ownLanguage
            val mine = app.settings.state.value.audioLanguage
            ownLanguage = own
            val kept = result.streams.filterNot { it.cinema }
            val infos = kept.associateWith { app.playback.info(it) }
            // Best quality first; within a quality the film's own audio, then yours, then seeders.
            val sorted = kept.sortedWith(
                compareByDescending<StreamCandidate> { QUALITY_RANK[it.quality ?: infos.getValue(it).resolution] ?: 0 }
                    .thenBy { SourceRules.audioGroup(infos.getValue(it).languages, own, mine) }
                    .thenByDescending { it.seeders ?: -1 },
            )
            // A release like the last one played of this title may go first: the next episode's
            // match, or the same file when resuming.
            val reference = app.library.state.value.lastRelease[target.title.id]
            liked = app.playback.likeRelease(reference, sorted)?.let { sorted[it] }
            // The same release under several hashes is listed once: the liked one, else the best seeded.
            streams = (listOfNotNull(liked) + sorted).distinctBy { SourceRules.releaseKey(it.name, it.size) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: "Couldn't load sources."
        }
    }

    fun play(stream: StreamCandidate) {
        playError = null
        preparing = stream
        job = scope.launch {
            try {
                val resolved = app.playback.resolve(target, stream)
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
                    onPlay(PlayRequest(target, resolved.url, stream, resolved.fileName))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                playError = e.message ?: "Couldn't prepare this stream."
            } finally {
                preparing = null
            }
        }
    }

    // From the next-episode countdown: start the release like the last one played, when
    // there is one. With Play set to the best source, start that release, else the top of
    // the short list; set to your account, start that release or the best one already in
    // the debrid account. Otherwise, or with no pick, the list stays up.
    var autoStarted by remember { mutableStateOf(false) }
    LaunchedEffect(streams, ready) {
        val all = streams ?: return@LaunchedEffect
        if (autoStarted || accountMiss) return@LaunchedEffect
        // DTS and TrueHD are passed over: the built-in player may not play them; an external player can.
        val plays = { s: StreamCandidate ->
            prefs.externalPlayer || SourceRules.builtInAudio(listOfNotNull(app.playback.info(s).audio, s.name, s.filename).joinToString(" "))
        }
        val pick = when {
            autoPlay -> liked
            listOnly -> null
            prefs.playMode == PlayMode.Best -> liked ?: SourceRules.shortList(
                all.filter(plays),
                { filterOf(qualityLabel(it, app.playback.info(it))) },
                { it.seeders },
            ).firstOrNull()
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
            play(pick)
        }
    }

    // Focus the best source once the list arrives (not from a lazy item, which may never compose).
    LaunchedEffect(streams) {
        if (!streams.isNullOrEmpty()) {
            kotlinx.coroutines.delay(100)
            runCatching { firstFocus.requestFocus() }
        }
    }

    val heading = if (target.season != null) "${target.title.name} · ${target.label}" else target.title.name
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
    val inAudio = remember(list, audio) { list?.filter { audio == null || audio in audios[it].orEmpty() } }
    // Quality filters for the sources in the chosen audio, in the list's own order (best first),
    // only when there is a choice.
    val qualities = inAudio.orEmpty().map { filterOf(labels[it]) }.distinct().takeIf { it.size > 1 }.orEmpty()
    val inFilter = remember(inAudio, filter) { inAudio?.filter { filter == null || filterOf(labels[it]) == filter } }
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
    val shown = if (expanded) short.orEmpty() + rest else short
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
                    if (qualities.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                            (listOf<String?>(null) + qualities).forEach { q ->
                                FilterChip(
                                    selected = filter == q,
                                    onClick = {
                                        filter = q
                                        showAll = false
                                    },
                                    colors = chipColors(), scale = chipScale(),
                                ) { Text(q ?: "All") }
                            }
                        }
                    }
                }
                // Audio languages on their own row under the qualities, so the heading keeps its width.
                if (audioChoices.isNotEmpty()) {
                    Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                        (listOf<Pair<String, String>?>(null) + audioChoices).forEach { choice ->
                            FilterChip(
                                selected = audio == choice?.first,
                                onClick = {
                                    audio = choice?.first
                                    // A quality may have no source in this language.
                                    filter = null
                                    showAll = false
                                },
                                colors = chipColors(), scale = chipScale(),
                            ) { Text(choice?.second ?: "Any audio") }
                        }
                    }
                }
                if (summary.isNotEmpty() && !shown.isNullOrEmpty()) {
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                }
                preparing?.let {
                    val back = if (autoStarted) "Press Back to pick another source." else "Press Back to cancel."
                    Text("Preparing on ${prefs.debrid.label}… This can take up to a minute. $back", color = Palette.accent)
                }
                playError?.let { Text(it, color = Palette.error) }
                if (accountMiss && preparing == null) {
                    Text("Nothing for this $kindWord is in your ${prefs.debrid.label} account yet, so pick a source.", color = Palette.muted)
                }
                if (!shown.isNullOrEmpty()) ColumnHeader()
            }
        }
        when {
            loadError != null -> item { Message("Couldn't load sources", loadError, action = "Try again", onAction = { attempt++ }) }
            shown == null -> item { Loading("Finding sources…") }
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
                itemsIndexed(shown, key = { _, s -> "${s.infoHash}:${s.fileIndex}" }) { index, s ->
                    SourceRow(
                        app, s, labels[s].orEmpty(),
                        inAccount = s.infoHash in ready.orEmpty(),
                        like = if (s == liked) (if (target.season != null) "LIKE THE LAST EPISODE YOU PLAYED" else "LAST PLAYED") else null,
                        enabled = preparing == null,
                        onClick = { play(s) },
                        modifier = when {
                            index == 0 -> Modifier.focusRequester(firstFocus)
                            showAll && index == short.orEmpty().size -> Modifier.focusRequester(revealFocus)
                            else -> Modifier
                        },
                    )
                }
                if (!expanded && rest.isNotEmpty()) {
                    item(key = "show-all") {
                        ShowAllRow(inFilter.orEmpty().size, enabled = preparing == null) { showAll = true }
                    }
                }
            }
        }
    }
}

/** Calls [block], or gives null when it fails for any reason but cancellation. */
private suspend fun <T> quietly(block: suspend () -> T): T? =
    try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

/** The last row of the short list: the rest of the sources, in the same order. */
@Composable
private fun ShowAllRow(count: Int, enabled: Boolean, onClick: () -> Unit) {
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
            Text("Every quality, size and language, in the same order", fontSize = 13.sp, color = LocalContentColor.current.copy(alpha = 0.7f))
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

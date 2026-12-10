package com.yeshandev.kinematv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.tv.material3.ListItem
import com.yeshandev.kinematv.data.SubtitleStyle
import com.yeshandev.kinematv.data.PlayMode
import com.yeshandev.kinematv.data.SkipMode
import com.yeshandev.kinematv.data.SubtitleSize
import androidx.tv.material3.Surface
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Border
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.data.DebridService
import com.yeshandev.kinematv.data.Indexer
import com.yeshandev.kinematv.data.MetadataProvider
import com.yeshandev.kinematv.data.Secret
import com.yeshandev.kinematv.core.commonLanguages
import com.yeshandev.kinematv.core.languageName

private enum class Group(val label: String, val icon: Int) {
    Phone("From your phone", R.drawable.ic_phone),
    Debrid("Debrid account", R.drawable.ic_key),
    Sources("Sources", R.drawable.ic_sources),
    Catalog("Catalog", R.drawable.ic_catalog),
    Playback("Playback", R.drawable.ic_play),
    Subtitles("Subtitles and audio", R.drawable.ic_captions),
    About("About", R.drawable.ic_info),
}

/** Settings: a category rail on the left, the chosen category on the right. */
@Composable
fun SettingsScreen(app: KinemaApp, listState: LazyListState) {
    var group by rememberSaveable { mutableStateOf(Group.Debrid) }
    val focus = LocalFocusManager.current
    val railFocus = remember { Group.entries.associateWith { FocusRequester() } }
    // A setting's choices open in a panel over the right; OK picks and Back closes, and
    // focus goes back to the setting's row.
    var picker by remember { mutableStateOf<Picker?>(null) }
    var lastPicker by remember { mutableStateOf<Picker?>(null) }
    val pickerRows = remember { Picker.entries.associateWith { FocusRequester() } }
    val open = { p: Picker -> lastPicker = p; picker = p }
    BackHandler(enabled = picker != null) { picker = null }
    LaunchedEffect(picker) {
        if (picker == null) lastPicker?.let { p ->
            kotlinx.coroutines.delay(50)
            runCatching { pickerRows.getValue(p).requestFocus() }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 48.dp, end = 48.dp, top = 20.dp, bottom = 24.dp)
                // Coming down from the tabs lands on the current category, not the nearest control.
                .focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Down) railFocus.getValue(group).requestFocus() } }
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            // Compact rows; the rail scrolls when the screen is short or the text is large,
            // and focus brings the chosen row into view.
            Column(
                Modifier.width(230.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Group.entries.forEach { g ->
                    DenseListItem(
                        selected = g == group,
                        // Moving through the rail shows each category; OK steps into it.
                        onClick = { focus.moveFocus(FocusDirection.Right) },
                        modifier = Modifier.focusRequester(railFocus.getValue(g)).onFocusChanged { if (it.isFocused) group = g },
                        leadingContent = { Icon(painterResource(g.icon), contentDescription = null, modifier = Modifier.size(20.dp)) },
                        headlineContent = { Text(g.label) },
                        shape = ListItemDefaults.shape(RoundedCornerShape(12.dp)),
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent,
                            contentColor = Palette.text,
                            selectedContainerColor = Palette.surfaceHigh,
                            selectedContentColor = Palette.text,
                            focusedContainerColor = Palette.text,
                            focusedContentColor = Palette.background,
                            focusedSelectedContainerColor = Palette.text,
                            focusedSelectedContentColor = Palette.background,
                        ),
                        scale = ListItemDefaults.scale(focusedScale = 1f),
                    )
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Palette.panel, RoundedCornerShape(16.dp))
                    // Right from the rail starts at Playback's first row, not the nearest one;
                    // Left goes back to this category in the rail, not the nearest one.
                    .focusProperties {
                        onEnter = {
                            if (group == Group.Playback && requestedFocusDirection == FocusDirection.Right) {
                                pickerRows.getValue(Picker.Play).requestFocus()
                            }
                        }
                        onExit = {
                            if (requestedFocusDirection == FocusDirection.Left) railFocus.getValue(group).requestFocus()
                        }
                    }
                    .focusGroup(),
            ) {
                when (group) {
                    Group.Phone -> item { PhoneSetupGroup(app) }
                    Group.Debrid -> item { DebridGroup(app) }
                    Group.Sources -> item { SourcesGroup(app) }
                    Group.Catalog -> item { CatalogGroup(app) }
                    Group.Playback -> item { PlaybackGroup(app, pickerRows, open) }
                    Group.Subtitles -> item { SubtitlesGroup(app) }
                    Group.About -> item { AboutGroup() }
                }
            }
        }
        val prefs by app.settings.state.collectAsState()
        when (picker) {
            Picker.Play -> ChoicePanel("When you press Play", null, PlayMode.entries, prefs.playMode, { it.label }, { it.help }) { mode ->
                app.settings.update { it.copy(playMode = mode) }
                picker = null
            }
            Picker.Skip -> ChoicePanel("Skip intros and recaps", INTRODB_NOTE, SkipMode.entries, prefs.skipMode, { it.label }, { it.help }) { mode ->
                app.settings.update { it.copy(skipMode = mode) }
                picker = null
            }
            null -> Unit
        }
    }
}

/** Settings whose choices open in a panel. */
private enum class Picker { Play, Skip }

private const val INTRODB_NOTE =
    "Times come from IntroDB, a shared list kept by viewers, and also say when the credits start. It gets the IMDb ID, season and episode you play."

@Composable
internal fun Header(title: String, body: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.text)
        if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
    }
}

@Composable
internal fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = Palette.muted)
}

@Composable
private fun DebridGroup(app: KinemaApp) {
    val prefs by app.settings.state.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Header("Debrid account", "Sources play through your own debrid account.")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Service")
            Choice(DebridService.entries, prefs.debrid, { it.label }) { choice -> app.settings.update { it.copy(debrid = choice) } }
        }
        val secret = if (prefs.debrid == DebridService.RealDebrid) Secret.RealDebrid else Secret.AllDebrid
        AccountCard(
            app,
            secret,
            check = { app.playback.check(prefs.debrid) },
            onChanged = { app.playback.onCredentialChanged() },
            help = if (secret == Secret.RealDebrid) {
                "Get your token at real-debrid.com/apitoken, then choose Add token and paste it."
            } else {
                "Create an API key at alldebrid.com/apikeys, then choose Add token and paste it."
            },
        )
    }
}

@Composable
private fun SourcesGroup(app: KinemaApp) {
    val prefs by app.settings.state.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Header("Sources", "One public indexer is asked for streams. No account details are sent to it.")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Indexer")
            Choice(Indexer.entries, prefs.indexer, { it.label }) { choice -> app.settings.update { it.copy(indexer = choice) } }
        }
    }
}

@Composable
private fun CatalogGroup(app: KinemaApp) {
    val prefs by app.settings.state.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Header("Catalog", "The first provider runs browse and search; the other only fills in missing details.")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Browse and search with")
            Choice(MetadataProvider.entries, prefs.providers.first(), { "${it.label} first" }) { first ->
                app.settings.update { p -> p.copy(providers = listOf(first) + p.providers.filter { it != first }) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("TMDB account (optional)")
            AccountCard(
                app,
                Secret.Tmdb,
                check = { app.catalog.checkTmdb() },
                help = "Copy the API Read Access Token from themoviedb.org/settings/api. " +
                    "This product uses the TMDB API but is not endorsed or certified by TMDB.",
            )
        }
    }
}

@Composable
private fun PlaybackGroup(app: KinemaApp, rows: Map<Picker, FocusRequester>, onOpen: (Picker) -> Unit) {
    val prefs by app.settings.state.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Header("Playback", null)
        ValueRow("When you press Play", prefs.playMode.label, prefs.playMode.help, Modifier.focusRequester(rows.getValue(Picker.Play))) {
            onOpen(Picker.Play)
        }
        SwitchRow("Play the next episode", "Counts down from 10 when the credits start.", prefs.autoplayNext) { on ->
            app.settings.update { it.copy(autoplayNext = on) }
        }
        ValueRow(
            "Skip intros and recaps",
            prefs.skipMode.label,
            if (prefs.skipMode == SkipMode.Off) prefs.skipMode.help else "Times come from IntroDB, which gets the episode you play.",
            Modifier.focusRequester(rows.getValue(Picker.Skip)),
        ) { onOpen(Picker.Skip) }
        SwitchRow(
            "External player",
            "For formats this TV can't play, such as DTS audio. That app gets the debrid link, and progress isn't tracked.",
            prefs.externalPlayer,
        ) { on -> app.settings.update { it.copy(externalPlayer = on) } }
    }
}

/**
 * A setting with a few choices: its name, and its value on the right. OK opens
 * the choices. Like [SwitchRow], the row turns white on focus and only then
 * shows its line of help.
 */
@Composable
private fun ValueRow(title: String, value: String, help: String, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Palette.raised,
            contentColor = Palette.text,
            focusedContainerColor = Palette.text,
            focusedContentColor = Palette.background,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(
            // As tall as a switch row, so the rows line up.
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp).heightIn(min = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (focused) Palette.background else Palette.text)
                if (focused) Text(help, style = MaterialTheme.typography.bodySmall, color = Palette.outline)
            }
            Text(
                value,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (focused) Palette.background else Palette.muted,
            )
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = if (focused) Palette.background else Palette.muted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * The choices of one setting, in a panel over the right of the screen. A tick
 * marks the chosen one, which takes focus first; only the focused choice shows
 * its line of help. OK picks it; Back closes the panel (the caller's BackHandler).
 */
@Composable
private fun <T> ChoicePanel(
    title: String,
    note: String?,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    help: (T) -> String,
    onPick: (T) -> Unit,
) {
    val chosen = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(50)
        runCatching { chosen.requestFocus() }
    }
    Box(Modifier.fillMaxSize().background(Color(0x9908090C)), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier
                .width(460.dp)
                .fillMaxHeight()
                .background(Palette.surface)
                .padding(horizontal = 24.dp, vertical = 28.dp)
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.text)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
            Spacer(Modifier.height(14.dp))
            options.forEach { o ->
                val on = o == selected
                var focused by remember { mutableStateOf(false) }
                ListItem(
                    selected = false,
                    onClick = { onPick(o) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (on) Modifier.focusRequester(chosen) else Modifier)
                        .onFocusChanged { focused = it.isFocused },
                    leadingContent = {
                        Box(Modifier.size(20.dp)) {
                            if (on) {
                                Icon(
                                    painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    tint = if (focused) Palette.background else Palette.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    },
                    headlineContent = { Text(label(o), fontWeight = FontWeight.SemiBold) },
                    supportingContent = if (focused) ({ Text(help(o)) }) else null,
                    shape = ListItemDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ListItemDefaults.colors(
                        containerColor = Color.Transparent,
                        contentColor = Palette.text,
                        focusedContainerColor = Palette.text,
                        focusedContentColor = Palette.background,
                    ),
                    scale = ListItemDefaults.scale(focusedScale = 1f),
                )
            }
        }
    }
}

/**
 * An on/off setting. The whole row takes focus and turns white, like a focused
 * chip, and only then shows its line of help; OK flips it. The word beside the switch says the state, so it reads
 * the same with or without focus.
 */
@Composable
internal fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = { onChange(!checked) },
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Palette.raised,
            contentColor = Palette.text,
            focusedContainerColor = Palette.text,
            focusedContentColor = Palette.background,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (focused) Palette.background else Palette.text)
                if (focused) Text(body, style = MaterialTheme.typography.bodySmall, color = Palette.outline)
            }
            Text(
                if (checked) "On" else "Off",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = when {
                    focused -> Palette.background
                    checked -> Palette.text
                    else -> Palette.muted
                },
            )
            SwitchMark(checked, focused)
        }
    }
}

/** A drawn switch: amber with the knob right when on, grey with a white knob left when off. */
@Composable
private fun SwitchMark(checked: Boolean, focused: Boolean) {
    val track = when {
        checked -> Palette.accent
        focused -> Color(0xFF8D919C)
        else -> Palette.outline
    }
    Box(
        Modifier.width(44.dp).height(26.dp).background(track, CircleShape).padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(20.dp).background(if (checked) Palette.onAccent else Palette.text, CircleShape))
    }
}

private enum class Picking { Subtitle, Audio }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitlesGroup(app: KinemaApp) {
    val prefs by app.settings.state.collectAsState()
    val all = remember { commonLanguages() }
    fun name(code: String) = all.firstOrNull { it.code == code }?.name ?: languageName(code) ?: code.uppercase()
    val codes = prefs.subtitleLanguages
    // The language whose Move earlier / Remove buttons are showing.
    var editing by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<Picking?>(null) }
    val addFocus = remember { FocusRequester() }
    val otherFocus = remember { FocusRequester() }
    val chipFocus = remember { mutableMapOf<String, FocusRequester>() }
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Header("Subtitles and audio", "While watching, change tracks with the captions button in the player controls.")

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Subtitles")
            Choice(listOf(false, true), prefs.autoSubtitles, { if (it) "On when available" else "Off" }) { on ->
                app.settings.update { it.copy(autoSubtitles = on) }
            }
            Hint("Forced subtitles for foreign dialogue always show.")
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Subtitle languages, most wanted first")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons), verticalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                codes.forEachIndexed { i, code ->
                    FilterChip(
                        selected = editing == code,
                        onClick = { editing = if (editing == code) null else code; picking = null },
                        colors = chipColors(), scale = chipScale(),
                        modifier = Modifier.focusRequester(chipFocus.getOrPut(code) { FocusRequester() }),
                    ) { Text("${i + 1} · ${name(code)}") }
                }
                FilterChip(
                    selected = false,
                    onClick = { picking = if (picking == Picking.Subtitle) null else Picking.Subtitle; editing = null },
                    colors = chipColors(), scale = chipScale(),
                    modifier = Modifier.focusRequester(addFocus),
                ) { Text("Add language") }
            }
            val e = editing?.takeIf { it in codes }
            if (e != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                    val i = codes.indexOf(e)
                    if (i > 0) {
                        OutlinedButton(onClick = {
                            app.settings.update { p -> p.copy(subtitleLanguages = p.subtitleLanguages.toMutableList().apply { add(i - 1, removeAt(i)) }) }
                        }) { Text("Move earlier") }
                    }
                    // At least one language stays: search needs one.
                    if (codes.size > 1) {
                        OutlinedButton(
                            onClick = {
                                runCatching { addFocus.requestFocus() }
                                editing = null
                                app.settings.update { p -> p.copy(subtitleLanguages = p.subtitleLanguages - e) }
                            },
                            colors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Palette.error),
                        ) { Text("Remove") }
                    }
                    OutlinedButton(onClick = {
                        runCatching { chipFocus[e]?.requestFocus() }
                        editing = null
                    }) { Text("Done") }
                }
            } else {
                Hint("OK on a language to move it earlier or remove it.")
            }
            if (picking == Picking.Subtitle) {
                LanguageGrid(all.filter { it.code !in codes }.map { it.code to it.name }, onPick = { code ->
                    app.settings.update { p -> p.copy(subtitleLanguages = (p.subtitleLanguages + code).distinct()) }
                    runCatching { addFocus.requestFocus() }
                    picking = null
                }) {
                    runCatching { addFocus.requestFocus() }
                    picking = null
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Audio language")
            val shown = listOf<String?>(null) + (codes + listOfNotNull(prefs.audioLanguage)).distinct()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons), verticalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                shown.forEach { code ->
                    FilterChip(
                        selected = prefs.audioLanguage == code,
                        onClick = { app.settings.update { it.copy(audioLanguage = code) } },
                        colors = chipColors(), scale = chipScale(),
                    ) { Text(code?.let(::name) ?: "Video's default") }
                }
                FilterChip(
                    selected = false,
                    onClick = { picking = if (picking == Picking.Audio) null else Picking.Audio; editing = null },
                    colors = chipColors(), scale = chipScale(),
                    modifier = Modifier.focusRequester(otherFocus),
                ) { Text("Other") }
            }
            if (picking == Picking.Audio) {
                LanguageGrid(all.filter { it.code !in shown }.map { it.code to it.name }, onPick = { code ->
                    app.settings.update { it.copy(audioLanguage = code) }
                    runCatching { otherFocus.requestFocus() }
                    picking = null
                }) {
                    runCatching { otherFocus.requestFocus() }
                    picking = null
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Subtitle style")
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
                SubtitleStyle.entries.forEach { style ->
                    StyleTile(style, selected = prefs.subtitleStyle == style) { app.settings.update { it.copy(subtitleStyle = style) } }
                }
            }
            Choice(SubtitleSize.entries, prefs.subtitleSize, { it.label }) { size -> app.settings.update { it.copy(subtitleSize = size) } }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // State, so the sign-in card appears and goes with the key.
            var hasKey by remember { mutableStateOf(app.secrets.has(Secret.OpenSubtitlesKey)) }
            Label("OpenSubtitles (optional)")
            AccountCard(
                app,
                Secret.OpenSubtitlesKey,
                check = { app.openSubtitles.checkKey() },
                onChanged = {
                    app.openSubtitles.reset()
                    hasKey = app.secrets.has(Secret.OpenSubtitlesKey)
                },
                help = "Finds subtitles from the player when a video has none in your language. Uses your own free API key, from API consumers in your opensubtitles.com profile.",
            )
            if (hasKey) LoginCard(app)
        }
    }
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
}

/** A picture-like tile that shows the subtitle style it selects. */
@Composable
private fun StyleTile(style: SubtitleStyle, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.width(190.dp).height(72.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Palette.accent else Palette.outline)),
            focusedBorder = Border(BorderStroke(3.dp, Palette.text)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
    ) {
        Box(
            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF5E6B4A), Color(0xFF9DA98A)))).padding(bottom = 10.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            when (style) {
                SubtitleStyle.Shadow -> Text(
                    style.label,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 2f), 8f),
                    ),
                    color = Color.White,
                )
                SubtitleStyle.Box -> Text(
                    style.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    modifier = Modifier.background(Color.Black).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/** Language chips to pick one from; the first takes focus when it opens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguageGrid(options: List<Pair<String, String>>, onPick: (String) -> Unit, onCancel: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(
        Modifier.fillMaxWidth().background(Palette.raised, RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons), verticalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
            options.forEachIndexed { index, (code, label) ->
                FilterChip(
                    selected = false,
                    onClick = { onPick(code) },
                    colors = chipColors(), scale = chipScale(),
                    modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                ) { Text(label) }
            }
        }
        OutlinedButton(onClick = onCancel) { Text("Cancel") }
    }
}

/** OpenSubtitles sign-in: optional, but downloads need it once the anonymous allowance runs out. */
@Composable
private fun LoginCard(app: KinemaApp) {
    var saved by remember { mutableStateOf(app.secrets.has(Secret.OpenSubtitlesUser) && app.secrets.has(Secret.OpenSubtitlesPassword)) }
    var result by remember { mutableStateOf<Check?>(null) }
    var allowance by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(saved, attempt) {
        if (!saved) {
            result = null
            return@LaunchedEffect
        }
        result = Check.Checking
        result = try {
            val a = app.openSubtitles.checkLogin(fresh = attempt > 0)
            allowance = when {
                a.remaining != null && a.allowed != null -> "${a.remaining} of ${a.allowed} downloads left today."
                a.remaining != null -> "${a.remaining} downloads left today."
                else -> null
            }
            Check.Ok
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Check.Failed(e.message ?: "OpenSubtitles didn't accept it.")
        }
    }
    val r = result
    val (dot, title, detail) = when {
        !saved -> Triple(Palette.muted, "Not signed in", "Optional. Signing in raises the daily download allowance.")
        r == Check.Checking -> Triple(Palette.accent, "Signing in…", "Login saved on this TV.")
        r == Check.Ok -> Triple(Palette.ok, "Signed in", allowance ?: "Login saved on this TV.")
        r is Check.Failed -> Triple(Palette.error, "Sign-in failed", r.message)
        else -> Triple(Palette.accent, "Login saved", "Saved on this TV.")
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().background(Palette.raised, RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(10.dp).background(dot, CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Palette.text)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = Palette.muted, maxLines = 2)
            }
            if (!editing) {
                OutlinedButton(onClick = { editing = true }) { Text(if (saved) "Change login" else "Sign in") }
                if (r is Check.Failed) OutlinedButton(onClick = { attempt++ }) { Text("Try again") }
                if (saved) {
                    OutlinedButton(
                        onClick = {
                            app.secrets.set(Secret.OpenSubtitlesUser, null)
                            app.secrets.set(Secret.OpenSubtitlesPassword, null)
                            app.openSubtitles.reset()
                            saved = false
                        },
                        colors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Palette.error),
                    ) { Text("Sign out") }
                }
            }
        }
        if (editing) {
            LoginEntry(
                onSave = { user, password ->
                    app.secrets.set(Secret.OpenSubtitlesUser, user)
                    app.secrets.set(Secret.OpenSubtitlesPassword, password)
                    app.openSubtitles.reset()
                    editing = false
                    if (saved) attempt++ else saved = true
                },
                onCancel = { editing = false },
            )
        }
    }
}

@Composable
private fun LoginEntry(onSave: (String, String) -> Unit, onCancel: () -> Unit) {
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label("OpenSubtitles username")
        EntryField(user, { user = it.trim().take(256); error = null }, "Username", masked = false, modifier = Modifier.focusRequester(first))
        Label("OpenSubtitles password")
        EntryField(password, { password = it.take(256); error = null }, "Password", masked = true)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
            OutlinedButton(onClick = {
                if (user.isBlank() || password.isBlank()) error = "Type both the username and the password." else onSave(user, password)
            }) { Text("Sign in") }
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.error) }
    }
}

@Composable
private fun EntryField(value: String, onChange: (String) -> Unit, placeholder: String, masked: Boolean, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Palette.text),
        cursorBrush = SolidColor(Palette.accent),
        visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (masked) KeyboardType.Password else KeyboardType.Text),
        modifier = modifier
            .fillMaxWidth()
            .dpadExit()
            .onFocusChanged { focused = it.isFocused }
            .border(2.dp, if (focused) Palette.accent else Palette.outline, RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(placeholder, color = Palette.muted)
            inner()
        },
    )
}

@Composable
private fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
        options.forEach { option ->
            FilterChip(selected = option == selected, onClick = { onSelect(option) }, colors = chipColors(), scale = chipScale()) { Text(label(option)) }
        }
    }
}

private sealed interface Check {
    data object Checking : Check
    data object Ok : Check
    data class Failed(val message: String) : Check
}

/**
 * The state of one account token: connected, saved, failed or missing, with
 * Add/Replace and Remove. The token box appears only while adding one, and a
 * saved token is never shown again.
 */
@Composable
internal fun AccountCard(
    app: KinemaApp,
    secret: Secret,
    check: suspend () -> Unit,
    help: String,
    onChanged: () -> Unit = {},
    noun: String = "token",
) {
    var saved by remember(secret) { mutableStateOf(app.secrets.has(secret)) }
    var result by remember(secret) { mutableStateOf<Check?>(null) }
    var editing by remember(secret) { mutableStateOf(false) }
    var attempt by remember(secret) { mutableIntStateOf(0) }
    val tokenButton = remember { FocusRequester() }
    var returnFocus by remember { mutableStateOf(false) }
    // After saving or cancelling, focus goes back to the button that opened the box.
    LaunchedEffect(editing, returnFocus) {
        if (!editing && returnFocus) {
            runCatching { tokenButton.requestFocus() }
            returnFocus = false
        }
    }

    // A saved token is checked when the card opens, so the card can say "Connected".
    LaunchedEffect(secret, saved, attempt) {
        if (!saved) {
            result = null
            return@LaunchedEffect
        }
        result = Check.Checking
        result = try {
            check()
            Check.Ok
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Check.Failed(e.message ?: "The service didn't accept it.")
        }
    }

    val r = result
    val (dot, title, detail) = when {
        !saved -> Triple(Palette.muted, "Not connected", "No $noun on this TV yet.")
        r == Check.Checking -> Triple(Palette.accent, "Checking…", "${noun.cap()} saved on this TV.")
        r == Check.Ok -> Triple(Palette.ok, "Connected", "${noun.cap()} saved on this TV · checked just now")
        r is Check.Failed -> Triple(Palette.error, "Check failed", r.message)
        else -> Triple(Palette.accent, "${noun.cap()} saved", "Saved on this TV.")
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().background(Palette.raised, RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(10.dp).background(dot, CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Palette.text)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = Palette.muted, maxLines = 2)
            }
            if (!editing) {
                OutlinedButton(onClick = { editing = true }, modifier = Modifier.focusRequester(tokenButton)) {
                    Text(if (saved) "Replace $noun" else "Add $noun")
                }
                if (r is Check.Failed) OutlinedButton(onClick = { attempt++ }) { Text("Check again") }
                if (saved) {
                    OutlinedButton(
                        onClick = {
                            app.secrets.set(secret, null)
                            onChanged()
                            saved = false
                        },
                        colors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Palette.error),
                    ) { Text("Remove") }
                }
            }
        }
        if (editing) {
            TokenEntry(
                label = secret.label,
                noun = noun,
                onSave = { token ->
                    app.secrets.set(secret, token)
                    onChanged()
                    editing = false
                    returnFocus = true
                    if (saved) attempt++ else saved = true
                },
                onCancel = {
                    editing = false
                    returnFocus = true
                },
            )
        }
        Text(help, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
    }
}

/** A masked token box with Save and check, Show and Cancel. It takes focus when it opens. */
@Composable
internal fun TokenEntry(label: String, noun: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    var draft by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(label)
        BasicTextField(
            value = draft,
            onValueChange = {
                draft = it.trim().take(4096)
                error = null
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Palette.text),
            cursorBrush = SolidColor(Palette.accent),
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(fieldFocus)
                .dpadExit()
                .onFocusChanged { focused = it.isFocused }
                .border(2.dp, if (focused) Palette.accent else Palette.outline, RoundedCornerShape(8.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            decorationBox = { inner ->
                if (draft.isEmpty()) Text("Paste or type the $noun", color = Palette.muted)
                inner()
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
            OutlinedButton(onClick = { if (draft.isBlank()) error = "Type the $noun first." else onSave(draft) }) { Text("Save and check") }
            OutlinedButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Show") }
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.error) }
    }
}

private fun String.cap(): String = replaceFirstChar { it.uppercase() }

package com.yeshandev.kinematv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import com.yeshandev.kinematv.BuildConfig
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.data.DebridService
import com.yeshandev.kinematv.data.Indexer
import com.yeshandev.kinematv.data.MetadataProvider
import com.yeshandev.kinematv.data.Secret

private enum class Group(val label: String, val icon: Int) {
    Debrid("Debrid account", R.drawable.ic_key),
    Sources("Sources", R.drawable.ic_sources),
    Catalog("Catalog", R.drawable.ic_catalog),
    Playback("Playback", R.drawable.ic_play),
    About("About", R.drawable.ic_info),
}

/** Settings: a category rail on the left, the chosen category on the right. */
@Composable
fun SettingsScreen(app: KinemaApp, listState: LazyListState) {
    var group by rememberSaveable { mutableStateOf(Group.Debrid) }
    val focus = LocalFocusManager.current
    val railFocus = remember { Group.entries.associateWith { FocusRequester() } }
    Row(
        Modifier
            .fillMaxSize()
            .padding(start = 48.dp, end = 48.dp, top = 20.dp, bottom = 24.dp)
            // Coming down from the tabs lands on the current category, not the nearest control.
            .focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Down) railFocus.getValue(group).requestFocus() } }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        Column(Modifier.width(230.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Group.entries.forEach { g ->
                ListItem(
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
            modifier = Modifier.weight(1f).fillMaxHeight().background(Palette.panel, RoundedCornerShape(16.dp)),
        ) {
            when (group) {
                Group.Debrid -> item { DebridGroup(app) }
                Group.Sources -> item { SourcesGroup(app) }
                Group.Catalog -> item { CatalogGroup(app) }
                Group.Playback -> item { PlaybackGroup(app) }
                Group.About -> item { AboutGroup() }
            }
        }
    }
}

@Composable
private fun Header(title: String, body: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.text)
        if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
    }
}

@Composable
private fun Label(text: String) {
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
private fun PlaybackGroup(app: KinemaApp) {
    val prefs by app.settings.state.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Header("Playback", null)
        Row(
            Modifier.fillMaxWidth().background(Palette.raised, RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("External player", style = MaterialTheme.typography.titleSmall, color = Palette.text)
                Text(
                    "Open sources in another app, such as VLC, for formats this TV can't play. That app receives the debrid link, and progress isn't tracked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.muted,
                )
            }
            Switch(checked = prefs.externalPlayer, onCheckedChange = { on -> app.settings.update { it.copy(externalPlayer = on) } })
        }
    }
}

@Composable
private fun AboutGroup() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Header("About", null)
        Text("Kinema for Android TV ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall, color = Palette.text)
        Text("Based on Kinema by ThilinaTLM (Apache-2.0).", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
        Text("This product uses the TMDB API but is not endorsed or certified by TMDB.", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
    }
}

@Composable
private fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(selected = option == selected, onClick = { onSelect(option) }, colors = chipColors()) { Text(label(option)) }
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
private fun AccountCard(
    app: KinemaApp,
    secret: Secret,
    check: suspend () -> Unit,
    help: String,
    onChanged: () -> Unit = {},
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
        } catch (e: Exception) {
            Check.Failed(e.message ?: "The service didn't accept it.")
        }
    }

    val r = result
    val (dot, title, detail) = when {
        !saved -> Triple(Palette.muted, "Not connected", "No token on this TV yet.")
        r == Check.Checking -> Triple(Palette.accent, "Checking…", "Token saved on this TV.")
        r == Check.Ok -> Triple(Palette.ok, "Connected", "Token saved on this TV · checked just now")
        r is Check.Failed -> Triple(Palette.error, "Check failed", r.message)
        else -> Triple(Palette.accent, "Token saved", "Saved on this TV.")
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
                    Text(if (saved) "Replace token" else "Add token")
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
private fun TokenEntry(label: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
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
                if (draft.isEmpty()) Text("Paste or type the token", color = Palette.muted)
                inner()
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { if (draft.isBlank()) error = "Type the token first." else onSave(draft) }) { Text("Save and check") }
            OutlinedButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Show") }
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.error) }
    }
}

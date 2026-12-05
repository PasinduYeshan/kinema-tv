package com.yeshandev.kinematv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.data.Secret
import com.yeshandev.kinematv.data.TraktStatus
import com.yeshandev.kinematv.data.historyDay
import com.yeshandev.kinematv.data.historyTime
import com.yeshandev.kinematv.providers.TraktDeviceCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val SENT =
    "Kinema sends Trakt the IMDb ID, season and episode of what you play, how far you got, and what you mark watched. " +
        "Movies and episodes watched elsewhere come back marked as watched."

/**
 * Settings › Trakt. Signed out: two steps, the Trakt app's Client ID and
 * Sign in (one step when the build carries a Client ID). Signed in: the
 * account and the sync switch.
 */
@Composable
internal fun TraktGroup(app: KinemaApp) {
    val prefs by app.settings.state.collectAsState()
    val status by app.trakt.status.collectAsState()
    var hasClient by remember { mutableStateOf(app.trakt.clientId() != null) }
    val builtIn = app.trakt.hasBuiltInClientId
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Header("Trakt", "Keep what you watch in step with your Trakt account. Optional.")
        if (status.signedIn) {
            AccountRow(app, status)
            SwitchRow("Sync with Trakt", "$SENT Off stops both.", prefs.traktSync) { on ->
                app.settings.update { it.copy(traktSync = on) }
                if (on) scope.launch { app.trakt.sync() }
            }
        } else {
            if (!builtIn) ClientIdStep(app, hasClient) { hasClient = it }
            SignInStep(app, status, number = if (builtIn) null else 2, enabled = hasClient)
            if (!hasClient) {
                Hint("No Trakt app yet? Create one at app.trakt.tv/settings/apps (any redirect URI works), then add its Client ID here or from your phone.")
            }
            Text("Once you sign in, $SENT", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
        }
    }
}

/** A numbered step: its number, a title and one line, and its buttons. */
@Composable
private fun Step(number: Int?, done: Boolean, active: Boolean, title: String, detail: String, detailColor: Color = Palette.muted, buttons: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Palette.raised, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (number != null) {
            val (fill, ink) = when {
                done -> Palette.ok to Palette.background
                active -> Palette.accent to Palette.onAccent
                else -> Palette.surfaceHigh to Palette.muted
            }
            Box(Modifier.size(26.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
                Text("$number", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ink)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Palette.text)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = detailColor, maxLines = 2)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) { buttons() }
    }
}

@Composable
private fun ClientIdStep(app: KinemaApp, saved: Boolean, onSaved: (Boolean) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val button = remember { FocusRequester() }

    LaunchedEffect(saved, attempt) {
        problem = null
        if (!saved) return@LaunchedEffect
        checking = true
        problem = try {
            app.trakt.checkClientId()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "Trakt didn't accept it."
        }
        checking = false
    }

    val failure = problem
    val detail = when {
        !saved -> "Paste the Client ID of your Trakt app, here or from your phone."
        checking -> "Checking the Client ID…"
        failure != null -> failure
        else -> "Client ID saved · checked just now"
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Step(1, done = saved && failure == null && !checking, active = !saved, title = "Your Trakt app", detail = detail, detailColor = if (failure != null) Palette.error else Palette.muted) {
            if (!editing) {
                OutlinedButton(onClick = { editing = true }, modifier = Modifier.focusRequester(button)) { Text(if (saved) "Replace" else "Add Client ID") }
                if (saved) {
                    OutlinedButton(
                        onClick = {
                            app.secrets.set(Secret.TraktClientId, null)
                            onSaved(app.trakt.clientId() != null)
                        },
                        colors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Palette.error),
                    ) { Text("Remove") }
                }
            }
        }
        if (editing) {
            TokenEntry(
                label = Secret.TraktClientId.label,
                noun = "Client ID",
                onSave = { id ->
                    app.secrets.set(Secret.TraktClientId, id)
                    editing = false
                    if (saved) attempt++ else onSaved(true)
                    runCatching { button.requestFocus() }
                },
                onCancel = {
                    editing = false
                    runCatching { button.requestFocus() }
                },
            )
        }
    }
}

private sealed interface SignIn {
    data object Starting : SignIn
    data class Code(val code: TraktDeviceCode) : SignIn
    data class Failed(val message: String) : SignIn
}

@Composable
private fun SignInStep(app: KinemaApp, status: TraktStatus, number: Int?, enabled: Boolean) {
    var attempt by remember { mutableIntStateOf(0) }
    var signIn by remember { mutableStateOf<SignIn?>(null) }
    val button = remember { FocusRequester() }

    // A sign-in runs while its attempt is current; Cancel (or leaving) stops the polling.
    LaunchedEffect(attempt) {
        if (attempt == 0) return@LaunchedEffect
        signIn = SignIn.Starting
        val code = try {
            app.trakt.startSignIn()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            signIn = SignIn.Failed(e.message ?: "Couldn't reach Trakt.")
            return@LaunchedEffect
        }
        signIn = SignIn.Code(code)
        signIn = app.trakt.finishSignIn(code)?.let { SignIn.Failed(it) }
    }

    val failed = (signIn as? SignIn.Failed)?.message ?: status.problem
    Step(
        number,
        done = false,
        active = enabled,
        title = "Sign in",
        detail = failed ?: "A code appears here. Enter it on your phone at trakt.tv.",
        detailColor = if (failed != null) Palette.error else Palette.muted,
    ) {
        OutlinedButton(onClick = { attempt++ }, enabled = enabled, modifier = Modifier.focusRequester(button)) { Text("Sign in") }
    }

    val pending = signIn
    if (pending is SignIn.Starting || pending is SignIn.Code) {
        SignInDialog(
            code = (pending as? SignIn.Code)?.code,
            onCancel = {
                attempt = 0
                signIn = null
                runCatching { button.requestFocus() }
            },
        )
    }
}

/** Signed in: who, when marks last came back, Sync now and Sign out. */
@Composable
private fun AccountRow(app: KinemaApp, status: TraktStatus) {
    var confirmSignOut by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val syncButton = remember { FocusRequester() }
    // Arriving here from the sign-in dialog, focus lands on the account, not the tabs.
    LaunchedEffect(Unit) { runCatching { syncButton.requestFocus() } }

    val problem = status.problem
    val last = status.lastSync
    val detail = when {
        status.syncing -> "Syncing…"
        problem != null -> problem
        last != null -> {
            val day = historyDay(last, System.currentTimeMillis())
            val on = if (day == "Today" || day == "Yesterday") day.lowercase() else "on $day"
            "Watched marks synced $on at ${historyTime(last)}"
        }
        else -> "Watched marks sync in a moment."
    }
    val name = status.username
    Row(
        Modifier.fillMaxWidth().background(Palette.raised, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(36.dp).background(Palette.surfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
            Text(name?.firstOrNull()?.uppercase() ?: "T", fontWeight = FontWeight.Bold, color = Palette.text)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(name?.let { "Signed in as $it" } ?: "Signed in", style = MaterialTheme.typography.titleSmall, color = Palette.text)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).background(if (problem != null) Palette.error else Palette.ok, CircleShape))
                Text(detail, style = MaterialTheme.typography.bodySmall, color = Palette.muted, maxLines = 2)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.buttons)) {
            OutlinedButton(onClick = { scope.launch { app.trakt.sync(force = true) } }, enabled = !status.syncing, modifier = Modifier.focusRequester(syncButton)) {
                Text("Sync now")
            }
            OutlinedButton(
                onClick = { confirmSignOut = true },
                colors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Palette.error),
            ) { Text("Sign out") }
        }
    }

    if (confirmSignOut) {
        ConfirmDialog(
            icon = R.drawable.ic_logout,
            title = "Sign out of Trakt?",
            body = "Kinema stops syncing, and the watched marks that came from Trakt leave this TV. What you played here stays.",
            first = "Cancel",
            onFirst = { confirmSignOut = false },
            second = "Sign out",
            onSecond = {
                confirmSignOut = false
                app.trakt.signOut()
            },
            onDismiss = { confirmSignOut = false },
        )
    }
}

/** The code to enter on trakt.tv, with a QR code for the page, until it's approved or cancelled. */
@Composable
private fun SignInDialog(code: TraktDeviceCode?, onCancel: () -> Unit) {
    val cancel = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
    Dialog(onDismissRequest = onCancel) {
        Column(
            Modifier.background(Palette.panel, RoundedCornerShape(18.dp)).padding(horizontal = 32.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Sign in to Trakt", style = MaterialTheme.typography.headlineSmall, color = Palette.text)
            if (code == null) {
                Text("Getting a code…", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            } else {
                val site = code.verificationUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
                Row(horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
                    val qr = remember(code.verificationUrl) { qrBitmap(code.verificationUrl) }
                    Box(Modifier.background(Color.White, RoundedCornerShape(10.dp)).padding(10.dp)) {
                        Image(qr, contentDescription = "QR code for $site", filterQuality = FilterQuality.None, modifier = Modifier.size(130.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("On your phone, open", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                        Text(site, style = MaterialTheme.typography.titleMedium, color = Palette.text)
                        Text("and enter", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                        Text(code.userCode, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, color = Palette.text)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(8.dp).background(Palette.accent, CircleShape))
                    val minutes = (code.expiresIn + 59) / 60
                    Text("Waiting for Trakt · the code works for $minutes minutes", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                }
            }
            OutlinedButton(onClick = onCancel, modifier = Modifier.focusRequester(cancel)) { Text("Cancel") }
        }
    }
}

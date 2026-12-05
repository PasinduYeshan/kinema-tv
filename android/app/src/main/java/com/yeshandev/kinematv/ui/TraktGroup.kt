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

/** Settings › Trakt: the app's Client ID, the account, and the sync switch with what it sends. */
@Composable
internal fun TraktGroup(app: KinemaApp) {
    val prefs by app.settings.state.collectAsState()
    val status by app.trakt.status.collectAsState()
    var hasClient by remember { mutableStateOf(app.trakt.clientId() != null) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Header("Trakt", "Keep what you watch in step with your Trakt account. Optional.")
        if (!app.trakt.hasBuiltInClientId) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("Trakt app")
                AccountCard(
                    app,
                    Secret.TraktClientId,
                    check = { app.trakt.checkClientId() },
                    onChanged = {
                        hasClient = app.trakt.clientId() != null
                        if (!hasClient && app.trakt.status.value.signedIn) app.trakt.signOut()
                    },
                    help = "Create an app at app.trakt.tv/settings/apps (any redirect URI works), " +
                        "then add its Client ID here or from your phone.",
                    noun = "Client ID",
                )
            }
        }
        if (hasClient) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("Account")
                TraktAccount(app, status)
            }
        }
        SwitchRow(
            "Sync with Trakt",
            "Kinema sends Trakt the IMDb ID, season and episode of what you play, how far you got, and what you mark watched. " +
                "Movies and episodes watched elsewhere come back marked as watched. Off stops both.",
            prefs.traktSync,
        ) { on ->
            app.settings.update { it.copy(traktSync = on) }
            if (on) scope.launch { app.trakt.sync() }
        }
    }
}

private sealed interface SignIn {
    data object Starting : SignIn
    data class Code(val code: TraktDeviceCode) : SignIn
    data class Failed(val message: String) : SignIn
}

@Composable
private fun TraktAccount(app: KinemaApp, status: TraktStatus) {
    var attempt by remember { mutableIntStateOf(0) }
    var signIn by remember { mutableStateOf<SignIn?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val mainButton = remember { FocusRequester() }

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
        val problem = app.trakt.finishSignIn(code)
        signIn = problem?.let { SignIn.Failed(it) }
        if (problem == null) runCatching { mainButton.requestFocus() }
    }

    val (dot, title, detail) = when {
        status.signedIn -> Triple(
            if (status.problem != null) Palette.error else Palette.ok,
            status.username?.let { "Signed in as $it" } ?: "Signed in",
            when {
                status.syncing -> "Syncing…"
                status.problem != null -> status.problem
                status.lastSync != null -> "Watched marks synced ${historyDay(status.lastSync, System.currentTimeMillis()).lowercaseDay()} at ${historyTime(status.lastSync)}"
                else -> "Watched marks sync soon."
            },
        )
        else -> Triple(Palette.muted, "Not signed in", status.problem ?: "Sign in with a code on your phone.")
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
            if (status.signedIn) {
                OutlinedButton(onClick = { scope.launch { app.trakt.sync(force = true) } }, enabled = !status.syncing, modifier = Modifier.focusRequester(mainButton)) {
                    Text("Sync now")
                }
                OutlinedButton(
                    onClick = { confirmSignOut = true },
                    colors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Palette.error),
                ) { Text("Sign out") }
            } else {
                OutlinedButton(onClick = { attempt++ }, modifier = Modifier.focusRequester(mainButton)) { Text("Sign in") }
            }
        }
        (signIn as? SignIn.Failed)?.let { Text(it.message, style = MaterialTheme.typography.bodySmall, color = Palette.error) }
    }

    val pending = signIn
    if (pending is SignIn.Starting || pending is SignIn.Code) {
        SignInDialog(
            code = (pending as? SignIn.Code)?.code,
            onCancel = {
                attempt = 0
                signIn = null
                runCatching { mainButton.requestFocus() }
            },
        )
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
                runCatching { mainButton.requestFocus() }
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
            Modifier.background(Palette.panel, RoundedCornerShape(20.dp)).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Sign in to Trakt", style = MaterialTheme.typography.headlineSmall, color = Palette.text)
            if (code == null) {
                Text("Getting a code…", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            } else {
                val site = code.verificationUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    val qr = remember(code.verificationUrl) { qrBitmap(code.verificationUrl) }
                    Box(Modifier.background(Color.White, RoundedCornerShape(10.dp)).padding(10.dp)) {
                        Image(qr, contentDescription = "QR code for $site", filterQuality = FilterQuality.None, modifier = Modifier.size(150.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("On your phone, open", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                        Text(site, style = MaterialTheme.typography.titleMedium, color = Palette.text)
                        Text("and enter", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                        Text(code.userCode, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, color = Palette.text)
                    }
                }
                Text("Waiting for Trakt…", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
            }
            OutlinedButton(onClick = onCancel, modifier = Modifier.focusRequester(cancel)) { Text("Cancel") }
        }
    }
}

private fun String.lowercaseDay(): String = if (this == "Today" || this == "Yesterday") lowercase() else "on $this"

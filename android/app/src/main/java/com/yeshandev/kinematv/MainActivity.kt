package com.yeshandev.kinematv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.yeshandev.kinematv.data.ResumeLink
import com.yeshandev.kinematv.ui.KinemaRoot
import com.yeshandev.kinematv.ui.KinemaTheme
import com.yeshandev.kinematv.ui.Palette
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** A resume link from a home screen (`kinema://play/...`), until the app has opened it. */
    private val link = MutableStateFlow<ResumeLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Saved screens with no app behind them: Android ended Kinema in the background (the
        // TV in standby, say) and is bringing it back. What those screens showed lived only in
        // memory, so start on Home as a fresh launch does; Continue watching has the title.
        val endedInBackground = savedInstanceState != null && !started
        started = true
        super.onCreate(if (endedInBackground) null else savedInstanceState)
        // A link is opened once: not again when the activity is recreated.
        if (savedInstanceState == null) link.value = ResumeLink.parse(intent?.dataString)
        val app = application as KinemaApp
        setContent {
            KinemaTheme {
                Box(Modifier.fillMaxSize().background(Palette.background)) {
                    KinemaRoot(app, link, focusContinue = endedInBackground)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        ResumeLink.parse(intent.dataString)?.let { link.value = it }
    }

    private companion object {
        /** Set once this process has shown the activity; a new process starts without it. */
        var started = false
    }
}

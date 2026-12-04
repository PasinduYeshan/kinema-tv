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
import com.yeshandev.kinematv.ui.Handoff
import com.yeshandev.kinematv.ui.KinemaRoot
import com.yeshandev.kinematv.ui.KinemaTheme
import com.yeshandev.kinematv.ui.Palette

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as KinemaApp
        if (savedInstanceState == null) open(intent)
        setContent {
            KinemaTheme {
                Box(Modifier.fillMaxSize().background(Palette.background)) {
                    KinemaRoot(app)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    /** A card on the home screen's Continue watching row opens that movie or episode. */
    private fun open(intent: Intent?) {
        ResumeLink.parse(intent?.data)?.let { Handoff.launch.value = it }
    }
}

package com.yeshandev.kinematv

import android.app.Application
import android.util.AtomicFile
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.yeshandev.kinematv.data.Catalog
import com.yeshandev.kinematv.data.ContinueProvider
import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.data.Library
import com.yeshandev.kinematv.data.Playback
import com.yeshandev.kinematv.data.RecentSearches
import com.yeshandev.kinematv.data.SecretStore
import com.yeshandev.kinematv.data.Secret
import com.yeshandev.kinematv.data.Settings
import com.yeshandev.kinematv.providers.IntroDb
import com.yeshandev.kinematv.providers.OpenSubtitles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.util.concurrent.CountDownLatch
import java.io.File

/** Holds the app's single instances; there is no DI framework. */
class KinemaApp : Application(), SingletonImageLoader.Factory {
    lateinit var secrets: SecretStore
    lateinit var settings: Settings
    lateinit var library: Library
    lateinit var catalog: Catalog
    lateinit var recentSearches: RecentSearches
    lateinit var playback: Playback
    lateinit var openSubtitles: OpenSubtitles
    val introDb = IntroDb()

    /** Open once onCreate has set everything up; [ContinueProvider] waits on it. */
    val ready = CountDownLatch(1)
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        secrets = SecretStore(this)
        // The Keystore and the HTTP clients are slow to start on a TV; get them ready off the
        // main thread while the first screen draws, so it doesn't wait on them.
        appScope.launch {
            secrets.warm()
            Http.client
        }
        settings = Settings(this)
        library = Library(filesDir)
        catalog = Catalog(settings, secrets)
        recentSearches = RecentSearches(this)
        playback = Playback(settings, secrets)
        openSubtitles = OpenSubtitles(
            apiKey = { secrets.get(Secret.OpenSubtitlesKey) },
            login = {
                val user = secrets.get(Secret.OpenSubtitlesUser)?.takeIf { it.isNotBlank() }
                val password = secrets.get(Secret.OpenSubtitlesPassword)?.takeIf { it.isNotBlank() }
                if (user != null && password != null) user to password else null
            },
        )
        forgetTrakt()
        ready.countDown()
        // Tells a home screen reading Continue watching that it changed, at most every two
        // seconds: the player saves its position often.
        appScope.launch {
            library.state.drop(1).conflate().collect {
                contentResolver.notifyChange(ContinueProvider.URI, null)
                delay(2_000)
            }
        }
    }

    /**
     * Earlier versions could sync with Trakt. Removes what they saved (the Trakt
     * app's Client ID, the sign-in and the marks brought back), off the main thread.
     * Nothing is sent anywhere.
     */
    private fun forgetTrakt() = Thread {
        val keys = getSharedPreferences("secrets", MODE_PRIVATE)
        if (keys.contains("trakt_client_id") || keys.contains("trakt_session")) {
            keys.edit().remove("trakt_client_id").remove("trakt_session").apply()
        }
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (prefs.contains("trakt_sync")) prefs.edit().remove("trakt_sync").apply()
        AtomicFile(File(filesDir, "trakt-watched.json")).delete()
    }.start()

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.media })) }
            .crossfade(true)
            .build()
}

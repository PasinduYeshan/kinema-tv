package com.yeshandev.kinematv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.yeshandev.kinematv.data.Catalog
import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.data.Library
import com.yeshandev.kinematv.data.Playback
import com.yeshandev.kinematv.data.RecentSearches
import com.yeshandev.kinematv.data.SecretStore
import com.yeshandev.kinematv.data.Secret
import com.yeshandev.kinematv.data.Settings
import com.yeshandev.kinematv.data.TraktSync
import com.yeshandev.kinematv.providers.IntroDb
import com.yeshandev.kinematv.providers.OpenSubtitles

/** Holds the app's single instances; there is no DI framework. */
class KinemaApp : Application(), SingletonImageLoader.Factory {
    lateinit var secrets: SecretStore
    lateinit var settings: Settings
    lateinit var library: Library
    lateinit var catalog: Catalog
    lateinit var recentSearches: RecentSearches
    lateinit var playback: Playback
    lateinit var openSubtitles: OpenSubtitles
    lateinit var trakt: TraktSync
    val introDb = IntroDb()

    override fun onCreate() {
        super.onCreate()
        secrets = SecretStore(this)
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
        trakt = TraktSync(secrets, settings, library, filesDir, BuildConfig.TRAKT_CLIENT_ID)
        trakt.start()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.media })) }
            .crossfade(true)
            .build()
}

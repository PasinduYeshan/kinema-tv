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
import com.yeshandev.kinematv.data.SecretStore
import com.yeshandev.kinematv.data.Settings

/** Holds the app's single instances; there is no DI framework. */
class KinemaApp : Application(), SingletonImageLoader.Factory {
    lateinit var secrets: SecretStore
    lateinit var settings: Settings
    lateinit var library: Library
    lateinit var catalog: Catalog
    lateinit var playback: Playback

    override fun onCreate() {
        super.onCreate()
        secrets = SecretStore(this)
        settings = Settings(this)
        library = Library(filesDir)
        catalog = Catalog(settings, secrets)
        playback = Playback(settings, secrets)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.media })) }
            .crossfade(true)
            .build()
}

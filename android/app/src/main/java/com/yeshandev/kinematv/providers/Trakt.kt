package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.BuildConfig
import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.data.ProviderException
import com.yeshandev.kinematv.data.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** A sign-in started on the TV: the code to enter at [verificationUrl]. */
@Serializable
data class TraktDeviceCode(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_url") val verificationUrl: String,
    @SerialName("expires_in") val expiresIn: Int,
    val interval: Int,
)

/** Tokens for one Trakt account. [expiresAt] is in epoch milliseconds. */
@Serializable
data class TraktTokens(val access: String, val refresh: String, val expiresAt: Long)

/** What one poll of a device sign-in found. */
sealed interface TraktPoll {
    data class Approved(val tokens: TraktTokens) : TraktPoll
    data object Pending : TraktPoll
    data object SlowDown : TraktPoll
    /** The code ran out or was refused; the sign-in has to start again. */
    data class Ended(val message: String) : TraktPoll
}

/** A movie or episode Kinema can name to Trakt, always by IMDb ID. */
sealed interface TraktItem {
    data class Movie(val imdb: String, val title: String, val year: Int?) : TraktItem
    data class Episode(val showImdb: String, val season: Int, val episode: Int) : TraktItem
}

enum class ScrobbleAction(val path: String) { Start("start"), Pause("pause"), Stop("stop") }

/** Trakt's watched lists, as keys Kinema stores progress under, with when each was last watched. */
data class TraktWatched(val keys: Map<String, Long>)

/** When Trakt last saw a movie or an episode watched; unchanged times mean nothing to fetch. */
@Serializable
data class TraktActivity(val movies: String? = null, val episodes: String? = null)

/**
 * The Trakt API (api.trakt.tv, sign-in on auth.trakt.tv). Every call names
 * the app with its Client ID; calls for an account also carry its token.
 * Only IMDb IDs, seasons, episode numbers and progress are sent.
 */
class Trakt(
    private val api: String = "https://api.trakt.tv",
    private val auth: String = "https://auth.trakt.tv",
) {
    private val service = "Trakt"
    private val jsonType = "application/json".toMediaType()

    private fun request(url: String, clientId: String, token: String? = null) = Request.Builder()
        .url(url)
        .header("trakt-api-version", "2")
        .header("trakt-api-key", clientId)
        .header("User-Agent", "KinemaTV/${BuildConfig.VERSION_NAME}")
        .apply { if (token != null) header("Authorization", "Bearer $token") }

    private fun Request.Builder.postJson(body: JsonObject) = post(body.toString().toRequestBody(jsonType))

    private fun failure(code: Int): ProviderException = when (code) {
        401, 403 -> ProviderException.CredentialRejected(service)
        429 -> ProviderException.RateLimited(service)
        in 500..599 -> ProviderException.Service(service, "the service is down. Try again later.")
        else -> ProviderException.Service(service, "error $code")
    }

    private fun unknownClient() = ProviderException.Service(service, "it doesn't know this Client ID.")

    private suspend fun <B, T> decode(body: B, read: (B) -> T): T = withContext(Dispatchers.Default) {
        try {
            read(body)
        } catch (e: Exception) {
            throw ProviderException.Malformed(service)
        }
    }

    /** Checks that Trakt knows this Client ID. */
    suspend fun checkClientId(clientId: String) {
        val reply = Http.execute(request("$api/movies/trending?limit=1", clientId).get().build(), service)
        if (reply.code == 401 || reply.code == 403) throw unknownClient()
        if (reply.code !in 200..299) throw failure(reply.code)
    }

    suspend fun deviceCode(clientId: String): TraktDeviceCode {
        val body = buildJsonObject { put("client_id", clientId) }
        val reply = Http.execute(request("$auth/oauth/device/code", clientId).postJson(body).build(), service)
        if (reply.code == 401 || reply.code == 403) throw unknownClient()
        if (reply.code !in 200..299) throw failure(reply.code)
        return decode(reply.body) { json.decodeFromString(TraktDeviceCode.serializer(), it) }
    }

    suspend fun poll(clientId: String, deviceCode: String, now: Long = System.currentTimeMillis()): TraktPoll {
        val body = buildJsonObject {
            put("code", deviceCode)
            put("client_id", clientId)
        }
        val reply = Http.execute(request("$auth/oauth/device/token", clientId).postJson(body).build(), service)
        return when (reply.code) {
            in 200..299 -> TraktPoll.Approved(decode(reply.body) { tokens(it, now) })
            400 -> TraktPoll.Pending
            429 -> TraktPoll.SlowDown
            404, 409, 410 -> TraktPoll.Ended("The code ran out. Start again for a new one.")
            418 -> TraktPoll.Ended("The sign-in was declined on Trakt.")
            else -> throw failure(reply.code)
        }
    }

    /** New tokens for the refresh token; Trakt accepts each refresh token once. Null when Trakt no longer accepts it. */
    suspend fun refresh(clientId: String, refreshToken: String, now: Long = System.currentTimeMillis()): TraktTokens? {
        val body = buildJsonObject {
            put("refresh_token", refreshToken)
            put("client_id", clientId)
            put("redirect_uri", "urn:ietf:wg:oauth:2.0:oob")
            put("grant_type", "refresh_token")
        }
        val reply = Http.execute(request("$auth/oauth/token", clientId).postJson(body).build(), service)
        return when (reply.code) {
            in 200..299 -> decode(reply.body) { tokens(it, now) }
            400, 401, 403 -> null
            else -> throw failure(reply.code)
        }
    }

    suspend fun revoke(clientId: String, accessToken: String) {
        val body = buildJsonObject {
            put("token", accessToken)
            put("client_id", clientId)
        }
        Http.execute(request("$auth/oauth/revoke", clientId).postJson(body).build(), service)
    }

    /** The account's user name, to show who is signed in. */
    suspend fun username(clientId: String, token: String): String? {
        val reply = Http.execute(request("$api/users/settings", clientId, token).get().build(), service)
        if (reply.code !in 200..299) throw failure(reply.code)
        return decode(reply.body) { json.decodeFromString(UserSettings.serializer(), it).user?.username }
    }

    /** Trakt's own ID for an episode, which scrobbling needs. Null when Trakt doesn't have it. */
    suspend fun episodeId(clientId: String, item: TraktItem.Episode): Long? {
        val url = "$api/shows/${item.showImdb}/seasons/${item.season}/episodes/${item.episode}"
        val reply = Http.execute(request(url, clientId).get().build(), service)
        if (reply.code == 404) return null
        if (reply.code !in 200..299) throw failure(reply.code)
        return decode(reply.body) { json.decodeFromString(Item.serializer(), it).ids?.trakt }
    }

    /**
     * Tells Trakt what is playing. An episode needs its Trakt ID ([episodeId]).
     * A stop over 80% counts as watched on Trakt; a repeat of one just sent is fine.
     */
    suspend fun scrobble(clientId: String, token: String, action: ScrobbleAction, body: JsonObject) {
        val reply = Http.execute(request("$api/scrobble/${action.path}", clientId, token).postJson(body).build(), service)
        // 409: the same item was just scrobbled. 422: progress under 1%, which Trakt ignores.
        if (reply.code !in 200..299 && reply.code != 409 && reply.code != 422) throw failure(reply.code)
    }

    /** Adds a watched movie or episode to the account's history, or takes it off. */
    suspend fun history(clientId: String, token: String, item: TraktItem, watched: Boolean) {
        val path = if (watched) "sync/history" else "sync/history/remove"
        val reply = Http.execute(request("$api/$path", clientId, token).postJson(historyBody(item, watched)).build(), service)
        if (reply.code !in 200..299) throw failure(reply.code)
    }

    suspend fun lastActivity(clientId: String, token: String): TraktActivity {
        val reply = Http.execute(request("$api/sync/last_activities", clientId, token).get().build(), service)
        if (reply.code !in 200..299) throw failure(reply.code)
        return decode(reply.body) {
            val a = json.decodeFromString(LastActivities.serializer(), it)
            TraktActivity(a.movies?.watchedAt, a.episodes?.watchedAt)
        }
    }

    /** Every watched movie and episode with an IMDb ID. A long history can be several megabytes. */
    suspend fun watched(clientId: String, token: String): TraktWatched {
        val movies = Http.execute(request("$api/sync/watched/movies", clientId, token).get().build(), service, maxBytes = WATCHED_MAX)
        if (movies.code !in 200..299) throw failure(movies.code)
        val shows = Http.execute(request("$api/sync/watched/shows", clientId, token).get().build(), service, maxBytes = WATCHED_MAX)
        if (shows.code !in 200..299) throw failure(shows.code)
        return decode(movies.body to shows.body) { (m, s) -> watchedKeys(m, s) }
    }

    @Serializable private class Ids(val trakt: Long? = null, val imdb: String? = null)
    @Serializable private class Item(val ids: Ids? = null)
    @Serializable private class User(val username: String? = null)
    @Serializable private class UserSettings(val user: User? = null)
    @Serializable private class Activity(@SerialName("watched_at") val watchedAt: String? = null)
    @Serializable private class LastActivities(val movies: Activity? = null, val episodes: Activity? = null)
    @Serializable private class TokenReply(
        @SerialName("access_token") val access: String,
        @SerialName("refresh_token") val refresh: String,
        @SerialName("expires_in") val expiresIn: Long,
        @SerialName("created_at") val createdAt: Long? = null,
    )
    @Serializable private class WatchedMovie(@SerialName("last_watched_at") val at: String? = null, val movie: Item? = null)
    @Serializable private class WatchedEpisode(val number: Int, @SerialName("last_watched_at") val at: String? = null)
    @Serializable private class WatchedSeason(val number: Int, val episodes: List<WatchedEpisode> = emptyList())
    @Serializable private class WatchedShow(
        @SerialName("last_watched_at") val at: String? = null,
        val show: Item? = null,
        val seasons: List<WatchedSeason> = emptyList(),
    )

    companion object {
        private const val WATCHED_MAX = 24L * 1024 * 1024

        private fun tokens(body: String, now: Long): TraktTokens {
            val t = json.decodeFromString(TokenReply.serializer(), body)
            val from = t.createdAt?.let { it * 1000 } ?: now
            return TraktTokens(t.access, t.refresh, from + t.expiresIn * 1000)
        }

        /** Trakt's UTC times ("2026-01-02T03:04:05.000Z"), to the second. java.time needs API 26. */
        private fun utc() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

        internal fun formatTime(ms: Long): String = utc().format(ms) + ".000Z"

        /** Trakt's watched lists as Kinema's progress keys (`tt…` and `tt…:season:episode`). */
        internal fun watchedKeys(moviesBody: String, showsBody: String): TraktWatched {
            val keys = HashMap<String, Long>()
            val format = utc()
            fun time(iso: String?): Long? = iso?.takeIf { it.length >= 19 }?.let { runCatching { format.parse(it.take(19))?.time }.getOrNull() }
            for (m in json.decodeFromString(ListSerializer(WatchedMovie.serializer()), moviesBody)) {
                val imdb = m.movie?.ids?.imdb ?: continue
                keys[imdb] = time(m.at) ?: 0
            }
            for (s in json.decodeFromString(ListSerializer(WatchedShow.serializer()), showsBody)) {
                val imdb = s.show?.ids?.imdb ?: continue
                val showAt = time(s.at) ?: 0
                for (season in s.seasons) for (e in season.episodes) {
                    keys["$imdb:${season.number}:${e.number}"] = time(e.at) ?: showAt
                }
            }
            return TraktWatched(keys)
        }

        /** The scrobble body: a movie by IMDb ID (with its title and year), an episode by its Trakt ID. */
        fun scrobbleBody(item: TraktItem, episodeTraktId: Long?, progress: Float): JsonObject = buildJsonObject {
            put("progress", progress)
            when (item) {
                is TraktItem.Movie -> putJsonObject("movie") {
                    put("title", item.title)
                    item.year?.let { put("year", it) }
                    putJsonObject("ids") { put("imdb", item.imdb) }
                }
                is TraktItem.Episode -> putJsonObject("episode") {
                    putJsonObject("ids") { put("trakt", episodeTraktId) }
                }
            }
        }

        fun historyBody(item: TraktItem, watched: Boolean, now: Long = System.currentTimeMillis()): JsonObject = buildJsonObject {
            when (item) {
                is TraktItem.Movie -> putJsonArray("movies") {
                    add(buildJsonObject {
                        if (watched) put("watched_at", formatTime(now))
                        putJsonObject("ids") { put("imdb", item.imdb) }
                    })
                }
                is TraktItem.Episode -> putJsonArray("shows") {
                    add(buildJsonObject {
                        putJsonObject("ids") { put("imdb", item.showImdb) }
                        put("seasons", buildJsonArray {
                            add(buildJsonObject {
                                put("number", item.season)
                                put("episodes", buildJsonArray {
                                    add(buildJsonObject {
                                        put("number", item.episode)
                                        if (watched) put("watched_at", formatTime(now))
                                    })
                                })
                            })
                        })
                    })
                }
            }
        }
    }
}

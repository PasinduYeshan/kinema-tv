package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.BuildConfig
import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.data.ProviderException
import com.yeshandev.kinematv.data.arr
import com.yeshandev.kinematv.data.bool
import com.yeshandev.kinematv.data.get
import com.yeshandev.kinematv.data.json
import com.yeshandev.kinematv.data.long
import com.yeshandev.kinematv.data.str
import com.yeshandev.kinematv.data.text
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.yeshandev.kinematv.core.Subtitle

/** What to search for; `imdb` is numeric, the series' ID for an episode. */
data class SubtitleQuery(
    val imdb: UInt?,
    val season: UInt? = null,
    val episode: UInt? = null,
    val text: String? = null,
    val languages: List<String> = emptyList(),
    val movieHash: ULong? = null,
)

/** A downloaded subtitle file; `remaining` is today's download allowance left. */
class SubtitleFile(val bytes: ByteArray, val fileName: String?, val remaining: Int?)

/** Download allowance of a signed-in account. */
data class Allowance(val remaining: Int?, val allowed: Int?)

/**
 * OpenSubtitles.com REST client, ported from Kinema's adapter.
 *
 * The user's own API key authorises every request. An optional login gives a
 * bearer token and may move requests to the VIP host. The key, token, login,
 * query and download link are never logged. Requests are spaced 200 ms apart
 * (the documented 5 per second) and logins 1 s apart; credentials the service
 * rejected are not sent again until they change.
 */
class OpenSubtitles(
    private val apiKey: () -> String?,
    private val login: () -> Pair<String, String>?,
    private val apiBase: HttpUrl = "https://$API_HOST/api/v1/".toHttpUrl(),
    private val vipBase: HttpUrl = "https://$VIP_HOST/api/v1/".toHttpUrl(),
    private val linkHost: String = LINK_HOST,
    private val linkHttps: Boolean = true,
    private val spacingMs: Long = 200,
) {
    private class Session(val token: String, val vip: Boolean, val forLogin: Int, val allowance: Allowance)

    private val gate = Mutex()
    private var lastRequest = 0L
    private var lastLogin = 0L
    private var session: Session? = null
    private var rejectedLogin: Int? = null

    /** Forgets the signed-in session, after the key or login changes. */
    @Synchronized fun reset() {
        session = null
        rejectedLogin = null
    }

    /** Checks the API key with an empty-handed search the service answers quickly. */
    suspend fun checkKey() {
        search(SubtitleQuery(imdb = 133093u, languages = listOf("en")), useLogin = false)
    }

    /**
     * Signs in and returns the download allowance. A session from the same
     * login is reused (the service asks clients not to log in again while a
     * token is valid); `fresh` signs in again, for an explicit retry.
     */
    suspend fun checkLogin(fresh: Boolean = false): Allowance {
        if (fresh) synchronized(this) { session = null }
        return session(required = true)!!.allowance
    }

    /** Unranked results; the caller ranks them with kinema-core. Empty is a valid answer. */
    suspend fun search(query: SubtitleQuery, useLogin: Boolean = true): List<Subtitle> {
        val s = if (useLogin) session(required = false) else null
        val url = base(s).newBuilder()
            .addPathSegment("subtitles")
            .encodedQuery(canonicalQuery(query))
            .build()
        val body = send(Request.Builder().url(url), Endpoint.Search, s)
        return parseResults(parse(body))
    }

    /** Spends one download from the allowance and fetches the file. */
    suspend fun download(fileId: ULong): SubtitleFile {
        val s = session(required = false)
        val request = Request.Builder()
            .url(base(s).newBuilder().addPathSegment("download").build())
            .post(buildJsonObject { put("file_id", fileId.toLong()) }.toString().toRequestBody(JSON))
        val reply = parse(send(request, Endpoint.Download, s))
        val link = validLink(reply["link"].str())
        val fileName = reply["file_name"].text()?.takeIf { it.length <= 512 }
        val remaining = reply["remaining"].long()?.toInt()
        // The link host receives no key or token.
        val bytes = Http.executeBytes(
            Request.Builder().url(link).header("User-Agent", USER_AGENT).build(),
            NAME,
            maxBytes = MAX_SUBTITLE_BYTES,
        )
        if (bytes.code !in 200..299 || bytes.body.isEmpty()) throw ProviderException.Malformed(NAME)
        return SubtitleFile(bytes.body, fileName, remaining)
    }

    private fun base(s: Session?): HttpUrl = if (s?.vip == true) vipBase else apiBase

    private suspend fun session(required: Boolean): Session? {
        val credentials = login()
        if (credentials == null) {
            if (required) throw ProviderException.Service(NAME, "add a username and password first.")
            return null
        }
        val fingerprint = credentials.hashCode()
        session?.takeIf { it.forLogin == fingerprint }?.let { return it }
        if (rejectedLogin == fingerprint) throw ProviderException.Service(NAME, "the username or password was not accepted.")
        gate.withLock {
            val wait = lastLogin + 1_000 - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            lastLogin = System.currentTimeMillis()
        }
        val body = buildJsonObject {
            put("username", credentials.first)
            put("password", credentials.second)
        }.toString().toRequestBody(JSON)
        val reply = try {
            parse(send(Request.Builder().url(apiBase.newBuilder().addPathSegment("login").build()).post(body), Endpoint.Login, null))
        } catch (e: LoginRejected) {
            rejectedLogin = fingerprint
            throw ProviderException.Service(NAME, "the username or password was not accepted.")
        }
        val token = reply["token"].text()?.takeIf { t -> t.all { it in '!'..'~' } } ?: throw ProviderException.Malformed(NAME)
        val host = reply["base_url"].text()?.let { allowedApiHost(it) ?: throw ProviderException.Malformed(NAME) } ?: API_HOST
        val user = reply["user"]
        val allowance = Allowance(user["remaining_downloads"].long()?.toInt(), user["allowed_downloads"].long()?.toInt())
        return Session(token, host == VIP_HOST, fingerprint, allowance).also { session = it }
    }

    private class LoginRejected : Exception()

    private enum class Endpoint { Login, Search, Download }

    private suspend fun send(builder: Request.Builder, endpoint: Endpoint, s: Session?): String {
        val key = apiKey()?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw ProviderException.Service(NAME, "add your API key in Settings first.")
        // Printable ASCII only: OkHttp refuses other header characters with a message that quotes the value.
        if (!key.all { it in '!'..'~' }) throw ProviderException.CredentialRejected(NAME)
        gate.withLock {
            val wait = lastRequest + spacingMs - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            lastRequest = System.currentTimeMillis()
        }
        builder
            .header("Api-Key", key)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
        if (s != null) builder.header("Authorization", "Bearer ${s.token}")
        val reply = Http.execute(builder.build(), NAME)
        if (reply.code in 200..299) return reply.body
        throw when {
            reply.code == 401 && endpoint == Endpoint.Login -> LoginRejected()
            reply.code == 401 && endpoint == Endpoint.Download && s == null ->
                ProviderException.Service(NAME, "sign in (Settings › Subtitles) to download subtitles.")
            reply.code == 401 && s != null -> {
                session = null
                ProviderException.Service(NAME, "the session expired. Try again.")
            }
            reply.code == 401 || reply.code == 403 -> ProviderException.CredentialRejected(NAME)
            reply.code == 406 && endpoint == Endpoint.Download -> {
                val reset = runCatching { json.parseToJsonElement(reply.body)["reset_time_utc"].text() }.getOrNull()
                ProviderException.Service(NAME, "today's download allowance is used up" + (reset?.let { ". It resets at $it UTC." } ?: "."))
            }
            reply.code == 429 -> ProviderException.RateLimited(NAME)
            else -> ProviderException.Service(NAME, "error ${reply.code}")
        }
    }

    private fun parse(body: String): JsonElement =
        try { json.parseToJsonElement(body) } catch (e: Exception) { throw ProviderException.Malformed(NAME) }

    private fun validLink(value: String?): HttpUrl {
        val url = value?.toHttpUrlOrNull() ?: throw ProviderException.Malformed(NAME)
        val plain = url.username.isEmpty() && url.password.isEmpty()
        if (!plain || url.isHttps != linkHttps || url.host != linkHost) throw ProviderException.Malformed(NAME)
        return url
    }

    companion object {
        const val NAME = "OpenSubtitles"
        const val API_HOST = "api.opensubtitles.com"
        const val VIP_HOST = "vip-api.opensubtitles.com"
        const val LINK_HOST = "www.opensubtitles.com"
        const val MAX_SUBTITLE_BYTES = 64L * 1024 * 1024
        private const val MAX_ITEMS = 500
        private const val MAX_FILES_PER_ITEM = 32
        private val JSON = "application/json".toMediaType()
        val USER_AGENT = "KinemaTV v${BuildConfig.VERSION_NAME}"

        /** Accepts `host`, `https://host` or `https://host/`, only for the two API hosts. */
        fun allowedApiHost(raw: String): String? {
            val host = raw.trim().removePrefix("https://").trimEnd('/')
            return host.takeIf { it == API_HOST || it == VIP_HOST }
        }

        /**
         * Parameters sorted by name, lowercase, defaults left out and languages
         * sorted, so the service does not redirect the request.
         */
        fun canonicalQuery(query: SubtitleQuery): String {
            val params = mutableListOf<Pair<String, String>>()
            if (query.imdb != null) {
                if (query.season != null && query.episode != null) {
                    params += "episode_number" to query.episode.toString()
                    params += "parent_imdb_id" to query.imdb.toString()
                    params += "season_number" to query.season.toString()
                } else {
                    params += "imdb_id" to query.imdb.toString()
                }
            }
            val text = query.text?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }?.joinToString(" ")?.lowercase()?.ifEmpty { null }
            if (query.imdb == null && text == null && query.movieHash == null) {
                throw ProviderException.Service(NAME, "nothing to search for.")
            }
            if (text != null) params += "query" to text
            val languages = query.languages
                .map { it.trim().lowercase() }
                .filter { it.length in 2..8 && it.all { c -> c in 'a'..'z' || c == '-' } }
                .distinct()
                .sorted()
            if (languages.isNotEmpty()) params += "languages" to languages.joinToString(",")
            query.movieHash?.let { params += "moviehash" to it.toString(16).padStart(16, '0') }
            return params.sortedBy { it.first }.joinToString("&") { (name, value) ->
                "$name=" + if (name == "languages") value else encode(value)
            }
        }

        private fun encode(value: String): String = buildString {
            for (b in value.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xff
                when (c.toChar()) {
                    in 'a'..'z', in '0'..'9', '-', '_', '.', '~' -> append(c.toChar())
                    ' ' -> append('+')
                    else -> append("%%%02X".format(c))
                }
            }
        }

        private fun extension(name: String?): String? {
            val ext = name?.substringAfterLast('.', "") ?: return null
            return ext.lowercase().takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isLetterOrDigit) }
        }

        fun parseResults(value: JsonElement): List<Subtitle> {
            val items = value["data"].arr() ?: throw ProviderException.Malformed(NAME)
            val results = mutableListOf<Subtitle>()
            for (item in items.take(MAX_ITEMS)) {
                val a = item["attributes"] ?: continue
                val language = a["language"].text()?.lowercase()?.takeIf { it.length <= 16 } ?: continue
                fun flag(key: String) = a[key].bool() ?: false
                val release = a["release"].str().orEmpty().take(512)
                val downloads = a["download_count"].long()?.coerceAtLeast(0) ?: 0
                val format = a["format"].text()?.lowercase()?.takeIf { it.length <= 5 && it.all(Char::isLetterOrDigit) }
                val files = a["files"].arr() ?: continue
                for (file in files.take(MAX_FILES_PER_ITEM)) {
                    val id = file["file_id"].long()?.takeIf { it > 0 } ?: continue
                    val name = file["file_name"].text()?.takeIf { it.length <= 512 }
                    results += Subtitle(
                        fileId = id.toULong(),
                        language = language,
                        release = release,
                        fileName = name,
                        downloadCount = downloads.toULong(),
                        hearingImpaired = flag("hearing_impaired"),
                        foreignPartsOnly = flag("foreign_parts_only"),
                        aiTranslated = flag("ai_translated"),
                        machineTranslated = flag("machine_translated"),
                        fromTrusted = flag("from_trusted"),
                        moviehashMatch = flag("moviehash_match"),
                        format = extension(name) ?: format,
                    )
                }
            }
            if (results.isEmpty() && items.isNotEmpty()) throw ProviderException.Malformed(NAME)
            return results
        }
    }
}

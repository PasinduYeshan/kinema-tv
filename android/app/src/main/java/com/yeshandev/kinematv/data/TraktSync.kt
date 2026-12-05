package com.yeshandev.kinematv.data

import android.util.AtomicFile
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
import com.yeshandev.kinematv.providers.ScrobbleAction
import com.yeshandev.kinematv.providers.Trakt
import com.yeshandev.kinematv.providers.TraktActivity
import com.yeshandev.kinematv.providers.TraktDeviceCode
import com.yeshandev.kinematv.providers.TraktItem
import com.yeshandev.kinematv.providers.TraktPoll
import com.yeshandev.kinematv.providers.TraktTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File

/** Where the Trakt account stands, for Settings. */
data class TraktStatus(
    val signedIn: Boolean = false,
    val username: String? = null,
    val syncing: Boolean = false,
    /** When watched marks last came from Trakt, in epoch milliseconds. */
    val lastSync: Long? = null,
    /** The last thing that went wrong, safe to show; cleared by the next success. */
    val problem: String? = null,
)

/** One player event for Trakt: a movie or episode started, paused or stopped at [progress] percent. */
data class ScrobbleEvent(val item: TraktItem, val action: ScrobbleAction, val progress: Float)

/**
 * Keeps Kinema and a Trakt account in step, all off the main thread:
 * what plays here is sent as it happens, hand marks go to the history, and
 * watched marks come back when Trakt has something new. Nothing waits on it:
 * a failed call is dropped and the next sync catches up.
 */
class TraktSync(
    private val secrets: SecretStore,
    private val settings: Settings,
    private val library: Library,
    dir: File,
    private val builtInClientId: String,
    private val trakt: Trakt = Trakt(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val file = AtomicFile(File(dir, "trakt-watched.json"))
    private val tokenLock = Mutex()
    private val syncLock = Mutex()
    private val events = Channel<ScrobbleEvent>(Channel.UNLIMITED)
    private val episodeIds = object : LinkedHashMap<TraktItem.Episode, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TraktItem.Episode, Long>?) = size > 200
    }
    private var activity: TraktActivity? = null

    private val _status = MutableStateFlow(TraktStatus())
    val status: StateFlow<TraktStatus> = _status.asStateFlow()

    @Serializable
    private data class Session(val tokens: TraktTokens, val username: String? = null)

    @Serializable
    private data class WatchedFile(val activity: TraktActivity, val keys: Map<String, Long>, val syncedAt: Long)

    /** The Client ID typed in, else the one this build carries, if any. */
    fun clientId(): String? = secrets.get(Secret.TraktClientId)?.takeIf { it.isNotBlank() } ?: builtInClientId.takeIf { it.isNotBlank() }

    val hasBuiltInClientId: Boolean get() = builtInClientId.isNotBlank()

    private fun session(): Session? =
        secrets.get(Secret.TraktSession)?.let { runCatching { json.decodeFromString(Session.serializer(), it) }.getOrNull() }

    private fun store(session: Session?) =
        secrets.set(Secret.TraktSession, session?.let { json.encodeToString(Session.serializer(), it) })

    /** Read on the player's thread, so it touches no stored secrets. */
    private val active: Boolean get() = settings.state.value.traktSync && _status.value.signedIn

    /** Loads the saved marks, then checks Trakt for new ones a little after start, once the first screen has loaded. */
    fun start() {
        scope.launch {
            val s = session()
            _status.value = TraktStatus(signedIn = s != null, username = s?.username)
            if (s == null) return@launch
            readFile()?.let {
                activity = it.activity
                library.setTraktWatched(it.keys)
                _status.update { st -> st.copy(lastSync = it.syncedAt) }
            }
            scope.launch { sendEvents() }
            delay(START_DELAY_MS)
            sync()
        }
    }

    /** Checks Trakt again when the app comes back after a while. */
    fun resumed() {
        val last = _status.value.lastSync ?: return
        if (System.currentTimeMillis() - last > STALE_MS) scope.launch { sync() }
    }

    // --- Sign-in -------------------------------------------------------------------------

    suspend fun checkClientId() {
        val id = clientId() ?: throw ProviderException.Service("Trakt", "add a Client ID first.")
        trakt.checkClientId(id)
    }

    suspend fun startSignIn(): TraktDeviceCode {
        val id = clientId() ?: throw ProviderException.Service("Trakt", "add a Client ID first.")
        return trakt.deviceCode(id)
    }

    /**
     * Polls until the code is approved, refused or runs out. Returns null when
     * signed in, else a message. Cancel the caller to stop waiting.
     */
    suspend fun finishSignIn(code: TraktDeviceCode): String? {
        val id = clientId() ?: return "Add a Client ID first."
        val until = System.currentTimeMillis() + code.expiresIn * 1000L
        var wait = code.interval.coerceAtLeast(1) * 1000L
        while (System.currentTimeMillis() < until) {
            delay(wait)
            val result = try {
                trakt.poll(id, code.deviceCode)
            } catch (e: ProviderException) {
                if (e is ProviderException.Network) continue
                return e.message
            }
            when (result) {
                TraktPoll.Pending -> {}
                TraktPoll.SlowDown -> wait += 1000
                is TraktPoll.Ended -> return result.message
                is TraktPoll.Approved -> {
                    val name = runCatching { trakt.username(id, result.tokens.access) }.getOrNull()
                    store(Session(result.tokens, name))
                    _status.value = TraktStatus(signedIn = true, username = name)
                    scope.launch { sendEvents() }
                    scope.launch { sync() }
                    return null
                }
            }
        }
        return "The code ran out. Start again for a new one."
    }

    /** Forgets the account and the watched marks that came from it. What was played here stays. */
    fun signOut() {
        val id = clientId()
        val token = session()?.tokens?.access
        store(null)
        activity = null
        file.delete()
        library.setTraktWatched(emptyMap())
        _status.value = TraktStatus()
        if (id != null && token != null) scope.launch { runCatching { trakt.revoke(id, token) } }
    }

    // --- Tokens --------------------------------------------------------------------------

    /** A token that is good for a while yet, refreshed first when it runs out within a day. */
    private suspend fun token(force: Boolean = false): String? = tokenLock.withLock {
        val id = clientId() ?: return null
        val s = session() ?: return null
        if (!force && s.tokens.expiresAt - System.currentTimeMillis() > REFRESH_BEFORE_MS) return s.tokens.access
        val fresh = trakt.refresh(id, s.tokens.refresh)
        if (fresh == null) {
            signedOutByTrakt()
            return null
        }
        store(s.copy(tokens = fresh))
        fresh.access
    }

    private fun signedOutByTrakt() {
        signOut()
        _status.value = TraktStatus(problem = "Trakt ended the sign-in. Sign in again to keep syncing.")
    }

    /** Runs [call] with the Client ID and a token, refreshing once if Trakt turns the token down. */
    private suspend fun <T> authed(call: suspend (String, String) -> T): T? {
        val id = clientId() ?: return null
        val token = token() ?: return null
        return try {
            call(id, token)
        } catch (e: ProviderException.CredentialRejected) {
            val again = token(force = true) ?: return null
            call(id, again)
        }
    }

    // --- Sending -------------------------------------------------------------------------

    /** The player calls this as playback starts, pauses and stops. Returns at once. */
    fun playback(title: TitleRef, season: Int?, episode: Int?, action: ScrobbleAction, positionMs: Long, durationMs: Long?, watched: Boolean) {
        if (!active) return
        val item = traktItem(title, season, episode) ?: return
        val progress = scrobbleProgress(action, positionMs, durationMs, watched) ?: return
        events.trySend(ScrobbleEvent(item, action, progress))
    }

    /** A movie or episode marked watched or unwatched by hand. */
    fun marked(title: TitleRef, season: Int?, episode: Int?, watched: Boolean) {
        if (!active) return
        val item = traktItem(title, season, episode) ?: return
        scope.launch {
            runCatching { authed { id, token -> trakt.history(id, token, item, watched) } }
        }
    }

    /** One worker sends the player's events in order: Trakt takes one write a second. */
    private val sending = Mutex()

    private suspend fun sendEvents() {
        if (!sending.tryLock()) return
        try {
            val last = HashMap<TraktItem, ScrobbleAction>()
            for (first in events) {
                // Wait for things to settle: a seek or a quick pause and play sends nothing.
                delay(SETTLE_MS)
                val batch = mutableListOf(first)
                while (true) batch += events.tryReceive().getOrNull() ?: break
                if (!active) continue
                for (e in settle(batch, last)) {
                    val sent = try {
                        send(e)
                        true
                    } catch (x: CancellationException) {
                        throw x
                    } catch (x: Exception) {
                        false
                    }
                    if (sent) last[e.item] = e.action
                    delay(WRITE_GAP_MS)
                }
            }
        } finally {
            sending.unlock()
        }
    }

    private suspend fun send(e: ScrobbleEvent) {
        val episodeId = (e.item as? TraktItem.Episode)?.let { ep ->
            synchronized(episodeIds) { episodeIds[ep] } ?: run {
                val id = clientId() ?: return
                val found = trakt.episodeId(id, ep) ?: return
                synchronized(episodeIds) { episodeIds[ep] = found }
                found
            }
        }
        authed { id, token -> trakt.scrobble(id, token, e.action, Trakt.scrobbleBody(e.item, episodeId, e.progress)) }
    }

    // --- Bringing marks back -------------------------------------------------------------

    /** Brings watched marks from Trakt when its last activity changed. Settings' Sync now forces it. */
    suspend fun sync(force: Boolean = false) {
        if (!active) return
        if (!syncLock.tryLock()) return
        _status.update { it.copy(syncing = true) }
        try {
            val now = authed { id, token -> trakt.lastActivity(id, token) } ?: return
            if (!force && now == activity && activity != null) {
                _status.update { it.copy(lastSync = System.currentTimeMillis(), problem = null) }
                return
            }
            val watched = authed { id, token -> trakt.watched(id, token) } ?: return
            val at = System.currentTimeMillis()
            activity = now
            library.setTraktWatched(watched.keys)
            writeFile(WatchedFile(now, watched.keys, at))
            _status.update { it.copy(lastSync = at, problem = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _status.update { it.copy(problem = e.message ?: "Couldn't sync with Trakt.") }
        } finally {
            _status.update { it.copy(syncing = false) }
            syncLock.unlock()
        }
    }

    private fun readFile(): WatchedFile? = try {
        json.decodeFromString(WatchedFile.serializer(), file.readFully().decodeToString())
    } catch (e: Exception) {
        null
    }

    private fun writeFile(data: WatchedFile) {
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(WatchedFile.serializer(), data).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
        }
    }

    companion object {
        private const val START_DELAY_MS = 6_000L
        private const val STALE_MS = 6 * 60 * 60 * 1000L
        private const val REFRESH_BEFORE_MS = 24 * 60 * 60 * 1000L
        private const val SETTLE_MS = 2_000L
        private const val WRITE_GAP_MS = 1_100L
    }
}

/** A title as Trakt knows it: by IMDb ID only, so TMDB-only titles aren't sent. */
fun traktItem(title: TitleRef, season: Int?, episode: Int?): TraktItem? {
    val imdb = title.imdbId ?: return null
    return when {
        title.kind == Kind.Movie -> TraktItem.Movie(imdb, title.name, title.year?.take(4)?.toIntOrNull())
        season != null && episode != null -> TraktItem.Episode(imdb, season, episode)
        else -> null
    }
}

/**
 * The percentage to send Trakt. A stop over 80% counts as watched there, so a
 * stop says watched exactly when Kinema says so: Trakt and this TV agree.
 * Null when the length isn't known yet.
 */
fun scrobbleProgress(action: ScrobbleAction, positionMs: Long, durationMs: Long?, watched: Boolean): Float? {
    val d = durationMs?.takeIf { it > 0 } ?: return null
    val percent = (positionMs.coerceAtLeast(0) * 100.0 / d).toFloat().coerceIn(0f, 100f)
    if (action != ScrobbleAction.Stop) return percent
    return if (watched) percent.coerceAtLeast(90f) else percent.coerceAtMost(79f)
}

/**
 * What to send from events that arrived together: for each run of events about
 * one item only the last counts, and nothing that repeats what was last sent
 * for it (a second start, say). A stop always goes, since it saves where you are.
 */
fun settle(batch: List<ScrobbleEvent>, lastSent: Map<TraktItem, ScrobbleAction>): List<ScrobbleEvent> {
    val runs = mutableListOf<ScrobbleEvent>()
    for (e in batch) {
        if (runs.lastOrNull()?.item == e.item) runs[runs.size - 1] = e else runs += e
    }
    val sent = HashMap(lastSent)
    return runs.filter { e ->
        val keep = e.action == ScrobbleAction.Stop || sent[e.item] != e.action
        if (keep) sent[e.item] = e.action
        keep
    }
}

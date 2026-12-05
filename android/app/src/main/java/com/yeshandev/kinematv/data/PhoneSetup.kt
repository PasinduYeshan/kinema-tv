package com.yeshandev.kinematv.data

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** The kinds of key Kinema uses, as the TV checklist and the phone page show them. */
enum class KeyGroup(val title: String, val required: Boolean, val purpose: String, val brief: String) {
    Debrid("Debrid account", true, "Plays sources through your own account", "Needed to play"),
    Tmdb("TMDB", false, "Richer details, posters and episode names", "Optional · richer details"),
    OpenSubtitles("OpenSubtitles", false, "Finds subtitles when a video has none in your language", "Optional · finds missing subtitles"),
    Trakt("Trakt", false, "Syncs what you watch with your Trakt account", "Optional · syncs what you watch"),
}

enum class KeyState { NotSet, Saved, Checking, Connected, Failed }

/** One key group's state on the TV. `label` names the service where it matters ("Debrid account · AllDebrid"). */
data class KeyStatus(val group: KeyGroup, val state: KeyState, val label: String = group.title, val detail: String? = null) {
    val isSet: Boolean get() = state != KeyState.NotSet
}

/** What the phone sent: the debrid service picked, and the fields that were filled in. */
data class PhoneSubmission(val service: DebridService, val keys: Map<Secret, String>)

/**
 * A small web page on the home network where a phone enters API keys for this
 * TV. It runs only while the TV shows its address, and answers only at a
 * random one-time path that is in the QR code, so another device on the
 * network can't find it by guessing.
 *
 * [statuses] and [service] describe the TV now, for the page. [onSave] runs on
 * the server's thread, may block while it checks the keys, and returns the
 * statuses to show on the phone afterwards. Empty fields leave a key as it is.
 */
class PhoneSetupServer(
    private val statuses: () -> List<KeyStatus>,
    private val service: () -> DebridService,
    private val onSave: (PhoneSubmission) -> List<KeyStatus>,
) {
    private var socket: ServerSocket? = null
    // Two workers and a short queue: a busy page turns extra connections away
    // instead of holding them open without limit.
    private val pool = ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(8))
    val code: String = randomCode()

    val port: Int get() = socket?.localPort ?: -1

    fun start(port: Int = 0): PhoneSetupServer {
        val server = ServerSocket()
        server.reuseAddress = true
        server.bind(InetSocketAddress(port))
        socket = server
        Thread({
            while (!server.isClosed) {
                val client = try { server.accept() } catch (e: Exception) { break }
                try {
                    pool.execute {
                        // An idle or broken connection (browsers open spare ones) must
                        // never escape this thread: an uncaught exception ends the app.
                        try { client.use { handle(it) } } catch (e: Exception) { }
                    }
                } catch (e: RejectedExecutionException) {
                    runCatching { client.close() }
                }
            }
        }, "phone-setup").apply { isDaemon = true }.start()
        return this
    }

    fun stop() {
        runCatching { socket?.close() }
        pool.shutdownNow()
    }

    /** The address to open on the phone, or null when the TV has no network address. */
    fun url(host: String? = lanAddress()): String? = host?.let { "http://$it:$port/$code" }

    private fun handle(client: Socket) {
        client.soTimeout = 10_000
        // The whole request must arrive within this, however slowly it trickles in.
        val deadline = System.nanoTime() + REQUEST_DEADLINE_NS
        val input = BufferedInputStream(client.getInputStream())
        val out = client.getOutputStream()
        val requestLine = readLine(input, deadline) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) return respond(out, 400, "text/plain", "Bad request")
        val (method, path) = parts[0] to parts[1].substringBefore('?')
        var length = 0
        var headers = 0
        while (true) {
            val header = readLine(input, deadline) ?: return
            if (header.isEmpty()) break
            if (++headers > MAX_HEADERS) return respond(out, 400, "text/plain", "Bad request")
            val name = header.substringBefore(':').trim().lowercase()
            if (name == "content-length") length = header.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        if (!sameCode(path)) return respond(out, 404, "text/plain", "Not found")
        when (method) {
            "GET" -> respond(out, 200, HTML, PhonePage.form(statuses(), service()))
            "POST" -> {
                if (length !in 0..MAX_BODY) return respond(out, 413, "text/plain", "Too large")
                val form = try {
                    parseForm(readBytes(input, length, deadline).decodeToString())
                } catch (e: IllegalArgumentException) {
                    return respond(out, 400, "text/plain", "Bad request")
                }
                val submission = submission(form)
                if (submission.keys.isEmpty() && submission.service == service()) {
                    respond(out, 200, HTML, PhonePage.form(statuses(), service(), notice = "Paste a key first, then tap Save to TV."))
                } else {
                    respond(out, 200, HTML, PhonePage.done(onSave(submission)))
                }
            }
            else -> respond(out, 405, "text/plain", "Method not allowed")
        }
    }

    /** Compares the path with the one-time path in constant time. */
    private fun sameCode(path: String): Boolean =
        MessageDigest.isEqual(path.encodeToByteArray(), "/$code".encodeToByteArray())

    companion object {
        private const val MAX_BODY = 64 * 1024
        private const val MAX_HEADERS = 100
        private const val REQUEST_DEADLINE_NS = 15_000_000_000L
        /** Only this page's own inline style and script; forms post only back to it. */
        private const val CSP = "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; " +
            "img-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'"
        private const val HTML = "text/html; charset=utf-8"

        /** Form fields to keys. The one debrid field belongs to the service picked with it. */
        fun submission(form: Map<String, String>): PhoneSubmission {
            val service = DebridService.entries.find { it.name == form["service"] } ?: DebridService.RealDebrid
            val fields = mapOf(
                "debrid_key" to if (service == DebridService.RealDebrid) Secret.RealDebrid else Secret.AllDebrid,
                "tmdb" to Secret.Tmdb,
                "opensubtitles_key" to Secret.OpenSubtitlesKey,
                "opensubtitles_user" to Secret.OpenSubtitlesUser,
                "opensubtitles_password" to Secret.OpenSubtitlesPassword,
                "trakt_client_id" to Secret.TraktClientId,
            )
            val keys = fields.mapNotNull { (field, secret) -> form[field]?.trim()?.takeIf { it.isNotEmpty() }?.let { secret to it } }.toMap()
            return PhoneSubmission(service, keys)
        }

        private fun randomCode(): String {
            val bytes = ByteArray(12).also { SecureRandom().nextBytes(it) }
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun parseForm(body: String): Map<String, String> =
            body.split('&').filter { it.isNotEmpty() }.associate { pair ->
                val name = URLDecoder.decode(pair.substringBefore('='), "UTF-8")
                val value = URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
                name to value
            }

        /** The TV's IPv4 address on the home network, preferring Wi-Fi and Ethernet. */
        fun lanAddress(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
                ?.hostAddress
        } catch (e: Exception) {
            null
        }

        private fun readLine(input: InputStream, deadline: Long): String? {
            val line = ByteArrayOutputStream()
            while (true) {
                if (System.nanoTime() > deadline) return null
                val b = input.read()
                if (b == -1) return if (line.size() == 0) null else line.toString(Charsets.UTF_8.name())
                if (b == '\n'.code) return line.toString(Charsets.UTF_8.name()).trimEnd('\r')
                if (line.size() > 8192) return null
                line.write(b)
            }
        }

        private fun readBytes(input: InputStream, length: Int, deadline: Long): ByteArray {
            val bytes = ByteArray(length)
            var read = 0
            while (read < length && System.nanoTime() <= deadline) {
                val n = input.read(bytes, read, length - read)
                if (n == -1) break
                read += n
            }
            return bytes.copyOf(read)
        }

        private fun respond(out: OutputStream, status: Int, type: String, body: String) {
            val bytes = body.encodeToByteArray()
            val reason = mapOf(200 to "OK", 400 to "Bad Request", 404 to "Not Found", 405 to "Method Not Allowed", 413 to "Payload Too Large")[status]
            out.write(
                ("HTTP/1.1 $status $reason\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n" +
                    "Cache-Control: no-store\r\nX-Frame-Options: DENY\r\nX-Content-Type-Options: nosniff\r\n" +
                    "Referrer-Policy: no-referrer\r\nContent-Security-Policy: $CSP\r\nConnection: close\r\n\r\n").encodeToByteArray(),
            )
            out.write(bytes)
            out.flush()
        }
    }
}

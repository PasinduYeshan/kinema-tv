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
import java.security.SecureRandom
import java.util.concurrent.Executors

/** A key field on the phone page. `name` is the form field and [Secret.key]. */
data class PhoneField(val secret: Secret, val title: String, val help: String, val masked: Boolean = true)

/** The keys the phone page asks for, in order. */
val phoneFields = listOf(
    PhoneField(Secret.RealDebrid, "Real-Debrid API token", "From real-debrid.com/apitoken"),
    PhoneField(Secret.AllDebrid, "AllDebrid API key", "Create one at alldebrid.com/apikeys"),
    PhoneField(Secret.Tmdb, "TMDB API Read Access Token (optional)", "From themoviedb.org/settings/api"),
    PhoneField(Secret.OpenSubtitlesKey, "OpenSubtitles API key (optional)", "From API consumers in your opensubtitles.com profile"),
    PhoneField(Secret.OpenSubtitlesUser, "OpenSubtitles username (optional)", "Only needed to download more subtitles a day", masked = false),
    PhoneField(Secret.OpenSubtitlesPassword, "OpenSubtitles password (optional)", ""),
)

/**
 * A small web page on the home network where a phone enters API keys for this
 * TV. It runs only while the TV shows its address, and answers only at a
 * random one-time path that is in the QR code, so another device on the
 * network can't find it by guessing.
 *
 * [onSave] gets the non-empty fields that were sent; empty fields leave a key as it is.
 * [isSet] says which keys the TV already has, so the page can show it.
 */
class PhoneSetupServer(
    private val isSet: (Secret) -> Boolean,
    private val onSave: (Map<Secret, String>) -> Unit,
) {
    private var socket: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(2)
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
                pool.execute { client.use { handle(it) } }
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
        val input = BufferedInputStream(client.getInputStream())
        val out = client.getOutputStream()
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) return respond(out, 400, "text/plain", "Bad request")
        val (method, path) = parts[0] to parts[1].substringBefore('?')
        var length = 0
        while (true) {
            val header = readLine(input) ?: return
            if (header.isEmpty()) break
            val name = header.substringBefore(':').trim().lowercase()
            if (name == "content-length") length = header.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        if (path != "/$code") return respond(out, 404, "text/plain", "Not found")
        when (method) {
            "GET" -> respond(out, 200, "text/html; charset=utf-8", page(saved = null))
            "POST" -> {
                if (length !in 0..MAX_BODY) return respond(out, 413, "text/plain", "Too large")
                val body = readBytes(input, length).decodeToString()
                val values = parseForm(body)
                val keys = phoneFields.mapNotNull { field ->
                    values[field.secret.key]?.trim()?.takeIf { it.isNotEmpty() }?.let { field.secret to it }
                }.toMap()
                if (keys.isNotEmpty()) onSave(keys)
                respond(out, 200, "text/html; charset=utf-8", page(saved = keys.size))
            }
            else -> respond(out, 405, "text/plain", "Method not allowed")
        }
    }

    private fun page(saved: Int?): String = buildString {
        append(
            """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="no-referrer"><title>Kinema keys</title><style>
:root{color-scheme:light dark;--bg:#f6f6f8;--card:#fff;--text:#16171b;--muted:#5e616b;--line:#d5d7dd;--accent:#8a5a00;--ok:#1d7a3e}
@media (prefers-color-scheme:dark){:root{--bg:#0e0f13;--card:#1a1c22;--text:#edeef2;--muted:#a9adb8;--line:#3a3e49;--accent:#e8b04a;--ok:#5fd08a}}
body{margin:0;background:var(--bg);color:var(--text);font:16px/1.5 system-ui,-apple-system,sans-serif}
main{max-width:520px;margin:0 auto;padding:24px 16px 48px}
h1{font-size:24px;margin:0 0 4px}p{margin:0 0 16px;color:var(--muted)}
form{display:flex;flex-direction:column;gap:18px}
label{display:flex;flex-direction:column;gap:6px;font-weight:600}
.row{display:flex;justify-content:space-between;gap:8px;align-items:baseline}
.set{font-size:13px;font-weight:600;color:var(--ok)}
small{font-weight:400;color:var(--muted);font-size:14px}
input{font:inherit;padding:12px;border-radius:10px;border:1px solid var(--line);background:var(--card);color:var(--text);min-width:0}
input:focus{outline:3px solid var(--accent);outline-offset:1px}
.show{flex-direction:row;align-items:center;gap:8px;font-weight:400}
button{font:600 17px system-ui,sans-serif;padding:14px;border:0;border-radius:12px;background:var(--accent);color:var(--bg);cursor:pointer}
.done{padding:14px;border-radius:12px;background:var(--card);border:1px solid var(--line);margin-bottom:20px}
</style></head><body><main>
<h1>Kinema keys</h1>
<p>Paste the keys you use. Empty fields keep what the TV already has. Keys go straight to the TV on your home network.</p>
""",
        )
        if (saved != null) {
            append("<div class=\"done\" role=\"status\">")
            append(if (saved == 0) "Nothing to save: all fields were empty." else "Saved $saved ${if (saved == 1) "key" else "keys"} on the TV. You can close this page.")
            append("</div>")
        }
        append("<form method=\"post\" autocomplete=\"off\">")
        for (field in phoneFields) {
            append("<label><span class=\"row\"><span>").append(escape(field.title)).append("</span>")
            if (isSet(field.secret)) append("<span class=\"set\">Saved on TV</span>")
            append("</span>")
            if (field.help.isNotEmpty()) append("<small>").append(escape(field.help)).append("</small>")
            append("<input name=\"").append(field.secret.key).append("\" type=\"")
                .append(if (field.masked) "password" else "text")
                .append("\" autocapitalize=\"off\" autocorrect=\"off\" spellcheck=\"false\"")
            if (field.masked) append(" class=\"secret\"")
            append("></label>")
        }
        append(
            """<label class="show"><input type="checkbox" onchange="document.querySelectorAll('.secret').forEach(function(e){e.type=this.checked?'text':'password'},this)">Show keys</label>
<button type="submit">Save to TV</button></form></main></body></html>""",
        )
    }

    companion object {
        private const val MAX_BODY = 64 * 1024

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

        private fun escape(text: String) =
            text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        private fun readLine(input: InputStream): String? {
            val line = ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                if (b == -1) return if (line.size() == 0) null else line.toString(Charsets.UTF_8.name())
                if (b == '\n'.code) return line.toString(Charsets.UTF_8.name()).trimEnd('\r')
                if (line.size() > 8192) return null
                line.write(b)
            }
        }

        private fun readBytes(input: InputStream, length: Int): ByteArray {
            val bytes = ByteArray(length)
            var read = 0
            while (read < length) {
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
                    "Cache-Control: no-store\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n").encodeToByteArray(),
            )
            out.write(bytes)
            out.flush()
        }
    }
}

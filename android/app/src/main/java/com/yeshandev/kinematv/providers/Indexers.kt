package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.data.HASH
import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.data.Indexer
import com.yeshandev.kinematv.data.ProviderException
import com.yeshandev.kinematv.data.arr
import com.yeshandev.kinematv.data.get
import com.yeshandev.kinematv.data.long
import com.yeshandev.kinematv.data.obj
import com.yeshandev.kinematv.data.str
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.SourceRules
import com.yeshandev.kinematv.model.StreamCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

class SourceResults(val streams: List<StreamCandidate>, val omitted: Int)

/**
 * Public Stremio indexers, keyed by IMDb ID. No credentials or addon options
 * are sent. Size, seeders and quality are unverified hints for sorting only.
 */
class Indexers(private val bases: Map<Indexer, String> = DEFAULT_BASES) {

    suspend fun fetch(indexer: Indexer, target: PlayTarget): SourceResults {
        val imdb = target.title.imdbId ?: throw ProviderException.Service(indexer.label, "this title has no IMDb ID")
        val path = if (target.season != null && target.episode != null) {
            "stream/series/$imdb:${target.season}:${target.episode}.json"
        } else {
            "stream/movie/$imdb.json"
        }
        val url = (bases.getValue(indexer) + path).toHttpUrl()
        val body = Http.getJson(Request.Builder().url(url).header("Accept", "application/json").build(), indexer.label)
        // Up to a thousand rows: read them off the main thread, like the JSON itself.
        return withContext(Dispatchers.Default) { parse(body, indexer.label) }
    }

    companion object {
        val DEFAULT_BASES = mapOf(
            Indexer.Torrentio to "https://torrentio.strem.fun/",
            Indexer.Peerflix to "https://peerflix.mov/",
        )
        private const val MAX_ROWS = 1000

        fun parse(body: JsonElement, service: String): SourceResults {
            val rows = body["streams"].arr() ?: throw ProviderException.Malformed(service)
            if (rows.size > MAX_ROWS) throw ProviderException.TooLarge(service)
            var omitted = 0
            val seen = HashSet<Pair<String, Int?>>()
            val out = ArrayList<StreamCandidate>()
            for (row in rows) {
                // Typed as JsonElement so the null-safe `get` extension applies (JSON null = absent),
                // not JsonObject's own Map.get.
                val r: JsonElement = row.obj() ?: throw ProviderException.Malformed(service)
                val hints = r["behaviorHints"]
                val hash = when {
                    r["infoHash"] != null -> r["infoHash"].str()?.takeIf { HASH.matches(it) }?.lowercase()
                        ?: throw ProviderException.Malformed(service)
                    else -> {
                        val link = r["url"].str() ?: r["externalUrl"].str() ?: throw ProviderException.Malformed(service)
                        if (!link.startsWith("magnet:")) {
                            omitted++
                            continue
                        }
                        magnetHash(link) ?: throw ProviderException.Malformed(service)
                    }
                }
                val fileIdxRaw = r["fileIdx"] ?: hints["fileIdx"]
                val fileIdx = fileIdxRaw?.let { it.long()?.takeIf { v -> v in 0..UInt.MAX_VALUE.toLong() }?.toInt() ?: throw ProviderException.Malformed(service) }
                if (!seen.add(hash to fileIdx)) {
                    omitted++
                    continue
                }
                val rawLabel = listOf("description", "title", "name").firstNotNullOfOrNull { r[it].str()?.takeIf { s -> s.isNotBlank() } } ?: "Torrent"
                val label = redact(rawLabel)
                val addon = r["name"].str().orEmpty()
                val quality = quality(listOfNotNull(r["quality"].str(), addon, label).joinToString(" ").lowercase())
                val size = numberHint(r, hints, listOf("sizebytes", "size", "videoSize", "torrentSize"), service) ?: markerSize(rawLabel)
                val seeders = numberHint(r, hints, listOf("seeders", "seed"), service)?.let {
                    if (it > UInt.MAX_VALUE.toLong()) throw ProviderException.Malformed(service) else it.toInt()
                } ?: markerSeeders(rawLabel)
                out += StreamCandidate(
                    infoHash = hash,
                    fileIndex = fileIdx,
                    filename = (hints["filename"].str() ?: r["filename"].str())?.let(::redact),
                    name = label,
                    quality = quality,
                    size = size,
                    seeders = seeders,
                    cinema = SourceRules.isCinemaCopy(addon + " " + rawLabel.lineSequence().first()),
                )
            }
            return SourceResults(out, omitted)
        }

        private fun numberHint(row: JsonElement, hints: JsonElement?, keys: List<String>, service: String): Long? {
            for (key in keys) {
                val value = row[key] ?: hints[key] ?: continue
                return (value as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toLongOrNull()?.takeIf { it >= 0 }
                    ?: throw ProviderException.Malformed(service)
            }
            return null
        }

        fun magnetHash(magnet: String): String? {
            val hashes = magnet.substringAfter('?', "").split('&')
                .filter { it.startsWith("xt=") }
                .map { java.net.URLDecoder.decode(it.removePrefix("xt="), "UTF-8") }
                .filter { it.startsWith("urn:btih:", ignoreCase = true) }
                .map { it.substring(9) }
            if (hashes.isEmpty() || hashes.any { !HASH.matches(it) }) return null
            return hashes.map { it.lowercase() }.distinct().singleOrNull()
        }

        /** Keeps the label readable while dropping any link it may carry. */
        fun redact(text: String): String =
            text.lines().take(8).joinToString("\n") { line ->
                line.split(' ').take(80).joinToString(" ") { word ->
                    if ("://" in word || word.startsWith("magnet:")) "[redacted]" else word
                }.filter { !it.isISOControl() }.take(512)
            }.take(512)

        fun quality(text: String): String? {
            val tokens = text.split(Regex("[^\\p{L}\\p{N}]+"))
            if ("4k" in tokens) return "2160p"
            return listOf("2160p", "1080p", "720p", "480p").firstOrNull { it in text }
        }

        private fun markerWord(label: String, marker: String): String? {
            val head = label.take(2048)
            val first = head.indexOf(marker)
            if (first < 0 || head.indexOf(marker, first + marker.length) >= 0) return null
            return head.substring(first + marker.length).trimStart()
        }

        fun markerSeeders(label: String): Int? =
            markerWord(label, "👤")?.split(Regex("\\s+"))?.firstOrNull()
                ?.takeIf { it.length in 1..10 && it.all(Char::isDigit) }?.toLongOrNull()
                ?.takeIf { it <= UInt.MAX_VALUE.toLong() }?.toInt()

        fun markerSize(label: String): Long? {
            val words = markerWord(label, "💾")?.split(Regex("\\s+")) ?: return null
            val number = words.getOrNull(0)?.takeIf { it.length <= 20 && Regex("\\d+(\\.\\d{1,3})?").matches(it) } ?: return null
            val unit = when (words.getOrNull(1)) {
                "B" -> 1.0; "KB" -> 1e3; "MB" -> 1e6; "GB" -> 1e9; "TB" -> 1e12
                "KiB" -> 1024.0; "MiB" -> 1024.0 * 1024; "GiB" -> 1024.0 * 1024 * 1024; "TiB" -> 1024.0 * 1024 * 1024 * 1024
                else -> return null
            }
            val bytes = java.math.BigDecimal(number).multiply(java.math.BigDecimal(unit))
            return bytes.toLong().takeIf { it > 0 && bytes < java.math.BigDecimal(Long.MAX_VALUE) }
        }
    }
}

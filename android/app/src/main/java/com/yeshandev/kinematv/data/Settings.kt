package com.yeshandev.kinematv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MetadataProvider(val label: String) { Cinemeta("Cinemeta"), Tmdb("TMDB") }
enum class Indexer(val label: String) { Torrentio("Torrentio"), Peerflix("Peerflix") }
enum class DebridService(val label: String) { RealDebrid("Real-Debrid"), AllDebrid("AllDebrid") }

data class Prefs(
    /** Ordered; the first active one is primary, the rest enrich. */
    val providers: List<MetadataProvider> = listOf(MetadataProvider.Cinemeta, MetadataProvider.Tmdb),
    val indexer: Indexer = Indexer.Torrentio,
    val debrid: DebridService = DebridService.RealDebrid,
    /** Open sources in an external player app instead of the built-in one. */
    val externalPlayer: Boolean = false,
    /** ISO 639-1 codes, most wanted first; never empty. Used for subtitles and their search. */
    val subtitleLanguages: List<String> = listOf("en"),
    /** Turn on subtitles in the first available listed language when playback starts. */
    val autoSubtitles: Boolean = false,
    /** ISO 639-1 code of the preferred audio, or null for the file's own default. */
    val audioLanguage: String? = null,
)

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Prefs> = _state.asStateFlow()

    private fun read(): Prefs {
        val defaults = Prefs()
        val order = prefs.getString("providers", null)
            ?.split(',')
            ?.mapNotNull { name -> MetadataProvider.entries.find { it.name == name } }
            ?.let { (it + MetadataProvider.entries).distinct() }
            ?: defaults.providers
        return Prefs(
            providers = order,
            indexer = Indexer.entries.find { it.name == prefs.getString("indexer", null) } ?: defaults.indexer,
            debrid = DebridService.entries.find { it.name == prefs.getString("debrid", null) } ?: defaults.debrid,
            externalPlayer = prefs.getBoolean("external_player", defaults.externalPlayer),
            subtitleLanguages = prefs.getString("subtitle_languages", null)
                ?.split(',')?.filter { it.isNotBlank() }?.ifEmpty { null } ?: defaults.subtitleLanguages,
            autoSubtitles = prefs.getBoolean("auto_subtitles", defaults.autoSubtitles),
            audioLanguage = prefs.getString("audio_language", null),
        )
    }

    fun update(transform: (Prefs) -> Prefs) {
        val next = transform(_state.value)
        prefs.edit()
            .putString("providers", next.providers.joinToString(",") { it.name })
            .putString("indexer", next.indexer.name)
            .putString("debrid", next.debrid.name)
            .putBoolean("external_player", next.externalPlayer)
            .putString("subtitle_languages", next.subtitleLanguages.joinToString(","))
            .putBoolean("auto_subtitles", next.autoSubtitles)
            .putString("audio_language", next.audioLanguage)
            .apply()
        _state.value = next
    }
}

package com.yeshandev.kinematv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MetadataProvider(val label: String) { Cinemeta("Cinemeta"), Tmdb("TMDB") }
enum class Indexer(val label: String) { Torrentio("Torrentio"), Peerflix("Peerflix") }
/** How subtitles are drawn: white text with a soft shadow, or on a black box. */
enum class SubtitleStyle(val label: String) { Shadow("Soft shadow"), Box("Black box") }
enum class SubtitleSize(val label: String, val scale: Float) { Small("Small", 0.85f), Medium("Medium", 1f), Large("Large", 1.2f) }
/** What happens when an intro or recap starts. */
enum class SkipMode(val label: String, val help: String) {
    Button("Show a button", "A Skip button appears in intros and recaps."),
    Auto("Skip automatically", "Intros and recaps are skipped without asking."),
    Off("Off", "Kinema doesn't ask IntroDB."),
}
/**
 * What Play on a title's page does: open the sources list, or start a source at
 * once. The best-source modes start the best one up to [maxResolution]; Best
 * keeps its stored name from when it had no limit, so it stays 4K.
 */
enum class PlayMode(val label: String, val help: String, val maxResolution: String? = null) {
    List("Show the list", "You pick the source."),
    Best("Best 4K", "The best source, up to 4K.", "2160p"),
    Best1080("Best 1080p", "The best source, up to 1080p. Starts sooner.", "1080p"),
    Account("From your account", "Only what's in your debrid account, else the list."),
}
enum class DebridService(val label: String) { RealDebrid("Real-Debrid"), AllDebrid("AllDebrid") }

data class Prefs(
    /** Ordered; the first active one is primary, the rest enrich. */
    val providers: List<MetadataProvider> = listOf(MetadataProvider.Cinemeta, MetadataProvider.Tmdb),
    val indexer: Indexer = Indexer.Torrentio,
    val debrid: DebridService = DebridService.RealDebrid,
    /** Open sources in an external player app instead of the built-in one. */
    val externalPlayer: Boolean = false,
    /** What Play does; the title page keeps a Sources button for the list when it starts one at once. */
    val playMode: PlayMode = PlayMode.List,
    /** Count down to the next episode when the credits start, then play it. */
    val autoplayNext: Boolean = true,
    /** Skip intros and recaps, using times from IntroDB; Off also stops asking it. */
    val skipMode: SkipMode = SkipMode.Button,
    /** ISO 639-1 codes, most wanted first; never empty. Used for subtitles and their search. */
    val subtitleLanguages: List<String> = listOf("en"),
    /** Turn on subtitles in the first available listed language when playback starts. */
    val autoSubtitles: Boolean = true,
    /** ISO 639-1 code of the preferred audio, or null for the file's own default. */
    val audioLanguage: String? = null,
    val subtitleStyle: SubtitleStyle = SubtitleStyle.Shadow,
    val subtitleSize: SubtitleSize = SubtitleSize.Medium,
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
            playMode = PlayMode.entries.find { it.name == prefs.getString("play_mode", null) } ?: defaults.playMode,
            autoplayNext = prefs.getBoolean("autoplay_next", defaults.autoplayNext),
            skipMode = SkipMode.entries.find { it.name == prefs.getString("skip_mode", null) } ?: defaults.skipMode,
            subtitleLanguages = prefs.getString("subtitle_languages", null)
                ?.split(',')?.filter { it.isNotBlank() }?.ifEmpty { null } ?: defaults.subtitleLanguages,
            autoSubtitles = prefs.getBoolean("subtitles_on", defaults.autoSubtitles),
            audioLanguage = prefs.getString("audio_language", null),
            subtitleStyle = SubtitleStyle.entries.find { it.name == prefs.getString("subtitle_style", null) } ?: defaults.subtitleStyle,
            subtitleSize = SubtitleSize.entries.find { it.name == prefs.getString("subtitle_size", null) } ?: defaults.subtitleSize,
        )
    }

    fun update(transform: (Prefs) -> Prefs) {
        val next = transform(_state.value)
        prefs.edit()
            .putString("providers", next.providers.joinToString(",") { it.name })
            .putString("indexer", next.indexer.name)
            .putString("debrid", next.debrid.name)
            .putBoolean("external_player", next.externalPlayer)
            .putString("play_mode", next.playMode.name)
            .putBoolean("autoplay_next", next.autoplayNext)
            .putString("skip_mode", next.skipMode.name)
            .putString("subtitle_languages", next.subtitleLanguages.joinToString(","))
            .putBoolean("subtitles_on", next.autoSubtitles)
            .putString("audio_language", next.audioLanguage)
            .putString("subtitle_style", next.subtitleStyle.name)
            .putString("subtitle_size", next.subtitleSize.name)
            .apply()
        _state.value = next
    }
}

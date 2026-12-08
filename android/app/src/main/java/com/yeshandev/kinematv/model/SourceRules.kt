package com.yeshandev.kinematv.model

/**
 * Which sources the Sources screen lists first. Plain rules, no network; the
 * screen supplies quality and languages from the release name.
 */
object SourceRules {
    /** How many sources of each quality the short list shows. */
    const val PER_QUALITY = 4

    /** Fewer seeders than this and a source waits under Show all. */
    const val MIN_SEEDERS = 2

    // Words a cinema recording carries: camera copies, telesyncs, telecines and screeners.
    private val CINEMA = Regex(
        "(?<![\\p{L}\\p{N}])(cam|camrip|hdcam|hqcam|ts|hdts|tsrip|telesync|tc|hdtc|telecine|scr|screener|dvdscr|bdscr)(?![\\p{L}\\p{N}])",
        RegexOption.IGNORE_CASE,
    )

    /**
     * True for a copy recorded in a cinema. [text] is the indexer's own quality
     * line (Torrentio writes "CAM", "TeleSync", "SCR") and the release name.
     */
    fun isCinemaCopy(text: String): Boolean = CINEMA.containsMatchIn(text)

    /**
     * The same release seeded under several hashes reads the same: the name
     * ignoring case and punctuation, and the size to the nearest 100 MB.
     */
    fun releaseKey(name: String, size: Long?): String =
        name.lineSequence().firstOrNull().orEmpty().lowercase().filter(Char::isLetterOrDigit) +
            "|" + (size?.let { (it + 50_000_000) / 100_000_000 } ?: "")

    /**
     * 0 when the release has the film's [original] audio, 1 when it has the
     * viewer's own audio language [mine], else 2. Languages are two-letter
     * codes in any case. A release that names no language is taken as English:
     * the indexers mark only other languages.
     */
    fun audioGroup(languages: List<String>, original: String?, mine: String?): Int {
        val has = languages.map { it.uppercase() }.ifEmpty { listOf("EN") }
        return when {
            original != null && original.uppercase() in has -> 0
            mine != null && mine.uppercase() in has -> 1
            else -> 2
        }
    }

    private val RESOLUTION_RANK = mapOf("2160p" to 4, "1080p" to 3, "720p" to 2, "480p" to 1)

    /** 4 for 2160p down to 1 for 480p; 0 for any other or unknown resolution. */
    fun qualityRank(resolution: String?): Int = RESOLUTION_RANK[resolution] ?: 0

    /**
     * True when a release of [resolution] is within [max] (a resolution such as
     * "1080p"), or there is no limit. An unknown resolution is taken as within.
     */
    fun withinQuality(resolution: String?, max: String?): Boolean =
        max == null || qualityRank(resolution) <= qualityRank(max)

    // Audio the built-in player can't decode on many TVs: DTS (DTS-HD, DTS-X) and TrueHD.
    private val HEAVY_AUDIO = Regex("(?<![\\p{L}\\p{N}])(dts|truehd)", RegexOption.IGNORE_CASE)

    /**
     * False when a release carries DTS or TrueHD audio, which many TVs can't
     * play in the built-in player. [text] is the audio label, the release name
     * and the file name: an "Atmos" label alone doesn't say which codec.
     */
    fun builtInAudio(text: String): Boolean = !HEAVY_AUDIO.containsMatchIn(text)

    /**
     * The audio languages of a release, as two-letter codes in upper case. A
     * release that names none is taken as English, as in [audioGroup].
     */
    fun audioLanguages(languages: List<String>): Set<String> =
        languages.map { it.uppercase() }.ifEmpty { listOf("EN") }.toSet()

    /**
     * Audio languages to offer as filters: the film's [original] language and
     * the viewer's own [mine] first when any release has them, then the rest
     * by how many releases have them. Codes in upper case.
     */
    fun audioChoices(releases: Collection<Set<String>>, original: String?, mine: String?): List<String> {
        val counts = releases.flatten().groupingBy { it }.eachCount()
        val first = listOfNotNull(original?.uppercase(), mine?.uppercase()).filter { it in counts }
        return (first + counts.entries.sortedByDescending { it.value }.map { it.key }).distinct()
    }

    /**
     * The short list from a list already in order (best quality, then audio
     * group, then seeders): the first [perQuality] of each quality with enough
     * seeders. An unknown seeder count passes. Keeps the list's order.
     */
    fun <T> shortList(ordered: List<T>, quality: (T) -> String, seeders: (T) -> Int?, perQuality: Int = PER_QUALITY): List<T> {
        val taken = HashMap<String, Int>()
        return ordered.filter { item ->
            val s = seeders(item)
            if (s != null && s < MIN_SEEDERS) return@filter false
            val q = quality(item)
            val n = taken[q] ?: 0
            if (n >= perQuality) return@filter false
            taken[q] = n + 1
            true
        }
    }

    /** How many other sources are tried, one after another, when a source won't start. */
    const val FALLBACK_TRIES = 2

    /**
     * The sources to try, in order, when [failed] won't start. From a list already
     * in order (best first): the same quality first, then lower ones, then higher;
     * within each, the ones the built-in player can play ([playable]) first. Never
     * [failed], one [skip] says was tried, or the same release ([release]) again.
     * At most [max].
     */
    fun <T> fallbacks(
        ordered: List<T>,
        failed: T,
        rank: (T) -> Int,
        playable: (T) -> Boolean,
        release: (T) -> String,
        skip: (T) -> Boolean = { false },
        max: Int = FALLBACK_TRIES,
    ): List<T> {
        val r = rank(failed)
        val gone = release(failed)
        return ordered
            .filter { it != failed && !skip(it) && release(it) != gone }
            .distinctBy(release)
            .sortedWith(
                compareBy<T> { val q = rank(it); if (q == r) 0 else if (q < r) 1 else 2 }
                    .thenBy { if (playable(it)) 0 else 1 },
            )
            .take(max)
    }

    /**
     * The main language of a production country, as Cinemeta names countries,
     * for when no provider gives the original language. Null where a country
     * has several (India, Canada, Belgium, Switzerland).
     */
    fun countryLanguage(country: String?): String? {
        val first = country?.split(',')?.firstOrNull()?.trim()?.lowercase() ?: return null
        return COUNTRIES[first]
    }

    private val COUNTRIES = mapOf(
        "united states" to "en", "usa" to "en", "united kingdom" to "en", "uk" to "en", "australia" to "en",
        "ireland" to "en", "new zealand" to "en",
        "france" to "fr", "spain" to "es", "mexico" to "es", "argentina" to "es", "colombia" to "es", "chile" to "es",
        "italy" to "it", "germany" to "de", "austria" to "de", "japan" to "ja", "south korea" to "ko", "korea" to "ko",
        "china" to "zh", "hong kong" to "zh", "taiwan" to "zh", "russia" to "ru", "brazil" to "pt", "portugal" to "pt",
        "denmark" to "da", "sweden" to "sv", "norway" to "no", "finland" to "fi", "poland" to "pl", "turkey" to "tr",
        "thailand" to "th", "netherlands" to "nl", "iran" to "fa", "indonesia" to "id",
    )
}

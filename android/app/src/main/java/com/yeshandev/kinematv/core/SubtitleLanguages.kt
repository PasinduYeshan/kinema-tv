// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.MediaText.asciiLower
import com.yeshandev.kinematv.core.MediaText.asciiUpper
import com.yeshandev.kinematv.core.MediaText.trim

// The user's ordered subtitle language preference.
//
// Codes are ISO 639-1, lowercase. Input may use three-letter aliases (`eng`,
// `fre`/`fra`), any case, or a region tag (`pt-BR`, which keeps the base
// language). Unknown codes are rejected rather than guessed.

/**
 * Languages offered for selection, in display order: ISO 639-1 code and its
 * three-letter aliases (bibliographic and terminology forms).
 */
internal val SUBTITLE_LANGUAGES: List<Pair<String, List<String>>> = listOf(
    "en" to listOf("eng"),
    "es" to listOf("spa"),
    "fr" to listOf("fre", "fra"),
    "de" to listOf("ger", "deu"),
    "it" to listOf("ita"),
    "pt" to listOf("por"),
    "nl" to listOf("dut", "nld"),
    "sv" to listOf("swe"),
    "no" to listOf("nor"),
    "da" to listOf("dan"),
    "fi" to listOf("fin"),
    "is" to listOf("ice", "isl"),
    "pl" to listOf("pol"),
    "cs" to listOf("cze", "ces"),
    "sk" to listOf("slo", "slk"),
    "sl" to listOf("slv"),
    "hr" to listOf("hrv"),
    "sr" to listOf("srp"),
    "bs" to listOf("bos"),
    "bg" to listOf("bul"),
    "ro" to listOf("rum", "ron"),
    "hu" to listOf("hun"),
    "el" to listOf("gre", "ell"),
    "tr" to listOf("tur"),
    "ru" to listOf("rus"),
    "uk" to listOf("ukr"),
    "lt" to listOf("lit"),
    "lv" to listOf("lav"),
    "et" to listOf("est"),
    "sq" to listOf("alb", "sqi"),
    "ca" to listOf("cat"),
    "eu" to listOf("baq", "eus"),
    "gl" to listOf("glg"),
    "ar" to listOf("ara"),
    "he" to listOf("heb"),
    "fa" to listOf("per", "fas"),
    "hi" to listOf("hin"),
    "bn" to listOf("ben"),
    "ta" to listOf("tam"),
    "te" to listOf("tel"),
    "ml" to listOf("mal"),
    "kn" to listOf("kan"),
    "mr" to listOf("mar"),
    "gu" to listOf("guj"),
    "pa" to listOf("pan"),
    "ur" to listOf("urd"),
    "ne" to listOf("nep"),
    "si" to listOf("sin"),
    "zh" to listOf("chi", "zho"),
    "ja" to listOf("jpn"),
    "ko" to listOf("kor"),
    "th" to listOf("tha"),
    "vi" to listOf("vie"),
    "id" to listOf("ind"),
    "ms" to listOf("may", "msa"),
    "tl" to listOf("fil", "tgl"),
    "sw" to listOf("swa"),
    "af" to listOf("afr"),
)

/** Canonical ISO 639-1 code for [input], or null when it is not a known language. */
internal fun normalizeLanguageCode(input: String): String? {
    val base = asciiLower(trim(input).split('-', '_')[0])
    return SUBTITLE_LANGUAGES.firstOrNull { (code, aliases) -> code == base || base in aliases }?.first
}

/** Readable English name for a code ("English"); the capitalized code if unnamed. */
internal fun languageDisplayName(code: String): String = languageNameOf(code) ?: asciiUpper(code)

/** A checked subtitle language list, or why it was rejected. */
internal sealed interface SubtitleLanguages {
    /** Validated, deduplicated, ordered, nonempty; first is most wanted. */
    data class Valid(val codes: List<String>) : SubtitleLanguages

    enum class Rejected : SubtitleLanguages { EMPTY, UNKNOWN }

    companion object {
        val DEFAULT = Valid(listOf("en"))

        /** Normalizes each entry, drops later duplicates and keeps the order. */
        fun of(codes: Iterable<String>): SubtitleLanguages {
            val list = mutableListOf<String>()
            for (input in codes) {
                val code = normalizeLanguageCode(input) ?: return Rejected.UNKNOWN
                if (code !in list) list += code
            }
            return if (list.isEmpty()) Rejected.EMPTY else Valid(list)
        }
    }
}

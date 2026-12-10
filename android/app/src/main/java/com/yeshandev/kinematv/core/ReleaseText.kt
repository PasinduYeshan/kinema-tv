// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import java.math.BigInteger

/**
 * Rust `str` and `char` behaviour that the release and file rules depend on,
 * where Kotlin's own differs: Unicode-aware alphanumerics and whitespace by
 * code point, `lines()` that splits only on `\n`, unsigned parsing of ASCII
 * digits only, and byte (code point) string order.
 */
internal object ReleaseText {
    /** `char::is_alphanumeric`: the Unicode Alphabetic property or a number category (Nd, Nl, No). */
    fun isAlphanumeric(cp: Int): Boolean {
        if (cp < 0x80) return cp in '0'.code..'9'.code || cp in 'a'.code..'z'.code || cp in 'A'.code..'Z'.code
        if (Character.isAlphabetic(cp)) return true
        val type = Character.getType(cp)
        return type == Character.DECIMAL_DIGIT_NUMBER.toInt() ||
            type == Character.LETTER_NUMBER.toInt() ||
            type == Character.OTHER_NUMBER.toInt()
    }

    /** `char::is_whitespace`: the Unicode White_Space property (all in the BMP). */
    fun isWhitespace(cp: Int): Boolean = when (cp) {
        in 0x09..0x0D, 0x20, 0x85, 0xA0, 0x1680, in 0x2000..0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
        else -> false
    }

    fun trim(s: String): String = s.trim { isWhitespace(it.code) }

    fun trimEnd(s: String): String = s.trimEnd { isWhitespace(it.code) }

    fun endsWithWhitespace(s: String): Boolean = s.isNotEmpty() && isWhitespace(s.last().code)

    /**
     * `str::to_lowercase`. Java's locale-free mapping agrees except for `Σ`, whose
     * final form Java picks by word boundaries; Rust's rule is used instead.
     */
    fun lowercase(s: String): String {
        if (s.indexOf(CAPITAL_SIGMA) < 0) return s.lowercase()
        val out = StringBuilder(s.length)
        var start = 0
        while (true) {
            val sigma = s.indexOf(CAPITAL_SIGMA, start)
            if (sigma < 0) break
            out.append(s.substring(start, sigma).lowercase())
            out.append(if (isWordFinalSigma(s, sigma)) 'ς' else 'σ')
            start = sigma + 1
        }
        return out.append(s.substring(start).lowercase()).toString()
    }

    private const val CAPITAL_SIGMA = 'Σ'

    // Rust's `map_uppercase_sigma`: a cased letter before (skipping case-ignorable
    // ones) and none after.
    private fun isWordFinalSigma(s: String, at: Int): Boolean {
        var i = at
        var before = false
        while (i > 0) {
            val cp = s.codePointBefore(i)
            i -= Character.charCount(cp)
            if (!isCaseIgnorable(cp)) {
                before = isCased(cp)
                break
            }
        }
        if (!before) return false
        i = at + 1
        while (i < s.length) {
            val cp = s.codePointAt(i)
            i += Character.charCount(cp)
            if (!isCaseIgnorable(cp)) return !isCased(cp)
        }
        return true
    }

    private fun isCased(cp: Int) = Character.isLowerCase(cp) || Character.isUpperCase(cp) || Character.isTitleCase(cp)

    /** Unicode Case_Ignorable: Mn, Me, Cf, Lm, Sk, and Word_Break MidLetter, MidNumLet or Single_Quote. */
    private fun isCaseIgnorable(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
        Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT,
        Character.MODIFIER_LETTER, Character.MODIFIER_SYMBOL,
        -> true
        else -> cp in CASE_IGNORABLE_PUNCTUATION
    }

    private val CASE_IGNORABLE_PUNCTUATION = setOf(
        0x27, 0x2E, 0x3A, 0xB7, 0x387, 0x55F, 0x5F4, 0x2018, 0x2019, 0x2024, 0x2027, 0xFE13, 0xFE52, 0xFE55, 0xFF07,
        0xFF0E, 0xFF1A,
    )

    /** `str::to_ascii_lowercase`: only `A`–`Z` change. */
    fun asciiLowercase(s: String): String = buildString(s.length) {
        for (c in s) append(if (c in 'A'..'Z') c + ('a' - 'A') else c)
    }

    /** `s.split(|c: char| !c.is_alphanumeric())`, empty pieces included. */
    fun splitWords(s: String): List<String> {
        val pieces = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val next = i + Character.charCount(cp)
            if (!isAlphanumeric(cp)) {
                pieces += s.substring(start, i)
                start = next
            }
            i = next
        }
        pieces += s.substring(start)
        return pieces
    }

    /** [splitWords] without the empty pieces. */
    fun words(s: String): List<String> = splitWords(s).filter { it.isNotEmpty() }

    /** `str::lines`: splits on `\n`, dropping one `\r` before it; no piece after a final `\n`. */
    fun lines(s: String): List<String> {
        val lines = ArrayList<String>()
        var start = 0
        while (start < s.length) {
            val newline = s.indexOf('\n', start)
            if (newline < 0) {
                lines += s.substring(start)
                break
            }
            val end = if (newline > start && s[newline - 1] == '\r') newline - 1 else newline
            lines += s.substring(start, end)
            start = newline + 1
        }
        return lines
    }

    private val ANNOTATIONS = listOf("👤", "💾", "🌐", "⚙")

    /** `s.split(['👤', '💾', '🌐', '⚙']).next()`: the text before any indexer annotation. */
    fun beforeAnnotations(s: String): String {
        val cut = ANNOTATIONS.map { s.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return s
        return s.substring(0, cut)
    }

    /** `s.rsplit(['/', '\\']).next()`: the last path segment. */
    fun basename(s: String): String = s.substring(maxOf(s.lastIndexOf('/'), s.lastIndexOf('\\')) + 1)

    /** `split_once(c)`. */
    fun splitOnce(s: String, c: Char): Pair<String, String>? {
        val i = s.indexOf(c)
        return if (i < 0) null else s.substring(0, i) to s.substring(i + 1)
    }

    /** Non-empty and only ASCII digits. */
    fun isNumber(s: String): Boolean = s.isNotEmpty() && s.all { it in '0'..'9' }

    /** `u64::from_str`: an optional `+`, then ASCII digits only; `null` on overflow. */
    fun parseU64(s: String): ULong? {
        val digits = if (s.startsWith('+')) s.substring(1) else s
        if (!isNumber(digits)) return null
        var value = 0uL
        for (c in digits) {
            val d = (c - '0').toULong()
            if (value > (ULong.MAX_VALUE - d) / 10u) return null
            value = value * 10u + d
        }
        return value
    }

    /** `u32::from_str`, as [parseU64]. */
    fun parseU32(s: String): UInt? = parseU64(s)?.takeIf { it <= UInt.MAX_VALUE.toULong() }?.toUInt()

    /** Rust `str` order: by code point (UTF-8 bytes), not by UTF-16 unit. */
    fun compareCodePoints(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val x = a.codePointAt(i)
            val y = b.codePointAt(j)
            if (x != y) return x.compareTo(y)
            i += Character.charCount(x)
            j += Character.charCount(y)
        }
        return when {
            i < a.length -> 1
            j < b.length -> -1
            else -> 0
        }
    }

    /** `lo * 1000 / hi` without overflow, as Rust does it in `u128`. */
    fun permille(lo: ULong, hi: ULong): Int =
        if (lo <= ULong.MAX_VALUE / 1000u) {
            (lo * 1000u / hi).toInt()
        } else {
            BigInteger(lo.toString()).multiply(BigInteger.valueOf(1000)).divide(BigInteger(hi.toString())).toInt()
        }
}

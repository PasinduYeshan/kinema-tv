// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import java.util.Locale

/**
 * Rust's `char` and `str` rules where Kotlin's differ. Rust counts Unicode
 * scalars and tests Unicode properties per scalar; Kotlin's `trim()`,
 * `isWhitespace()` and `lowercase()` either use other sets or work per UTF-16
 * unit, and `ignoreCase` folds beyond ASCII.
 */
internal object MediaText {
    /** `char::is_whitespace`: the Unicode White_Space property (no U+001C..U+001F, unlike Kotlin). */
    fun isWhitespace(cp: Int): Boolean = when (cp) {
        in 0x09..0x0D, 0x20, 0x85, 0xA0, 0x1680, in 0x2000..0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
        else -> false
    }

    /** `char::is_alphanumeric`: Alphabetic, or a number category (Nd, Nl, No). */
    fun isAlphanumeric(cp: Int): Boolean {
        if (cp < 0x80) return cp in '0'.code..'9'.code || cp in 'a'.code..'z'.code || cp in 'A'.code..'Z'.code
        if (Character.isAlphabetic(cp)) return true
        return when (Character.getType(cp).toByte()) {
            Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
            else -> false
        }
    }

    fun isAsciiDigit(cp: Int) = cp in '0'.code..'9'.code

    fun isAsciiAlphanumeric(cp: Int) = cp < 0x80 && isAlphanumeric(cp)

    /** `char::to_lowercase`: the full mapping, so 'İ' gives two scalars. */
    fun lowercase(cp: Int): IntArray =
        if (cp < 0x80) intArrayOf(if (cp in 'A'.code..'Z'.code) cp + 32 else cp)
        else String(Character.toChars(cp)).lowercase(Locale.ROOT).codePoints().toArray()

    /** `str::trim`. */
    fun trim(text: String): String = trimEnd(trimStart(text, ::isWhitespace), ::isWhitespace)

    /** `str::trim_end` (no predicate) or `trim_end_matches(predicate)`. */
    fun trimEnd(text: String, predicate: (Int) -> Boolean = ::isWhitespace): String {
        var end = text.length
        while (end > 0) {
            val cp = text.codePointBefore(end)
            if (!predicate(cp)) break
            end -= Character.charCount(cp)
        }
        return text.substring(0, end)
    }

    private fun trimStart(text: String, predicate: (Int) -> Boolean): String {
        var start = 0
        while (start < text.length) {
            val cp = text.codePointAt(start)
            if (!predicate(cp)) break
            start += Character.charCount(cp)
        }
        return text.substring(start)
    }

    fun containsWhitespace(text: String) = text.codePoints().anyMatch(::isWhitespace)

    /** `str::to_ascii_lowercase`: only A-Z change. */
    fun asciiLower(text: String) = buildString(text.length) {
        for (c in text) append(if (c in 'A'..'Z') c + 32 else c)
    }

    /** `str::to_ascii_uppercase`: only a-z change. */
    fun asciiUpper(text: String) = buildString(text.length) {
        for (c in text) append(if (c in 'a'..'z') c - 32 else c)
    }

    /** `str::eq_ignore_ascii_case`. */
    fun eqIgnoreAsciiCase(a: String, b: String) = a.length == b.length && asciiLower(a) == asciiLower(b)

    /** `str::len`: the UTF-8 byte length. */
    fun utf8Length(text: String): Int = text.codePoints().map { cp ->
        when {
            cp < 0x80 -> 1
            cp < 0x800 -> 2
            cp < 0x10000 -> 3
            else -> 4
        }
    }.sum()
}

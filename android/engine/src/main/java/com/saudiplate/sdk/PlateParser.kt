package com.saudiplate.sdk

import java.util.Locale

/**
 * Saudi plate parser and formatter.
 *
 * The parser is a direct port of `src/saudi_plate/classes.py`:
 *
 * - only the 27 legal symbols are kept;
 * - both `digits + letters` and `letters + digits` orders are considered;
 * - 1-4 digits and 1-3 letters are valid;
 * - the common 3 letters + 3/4 digits format is preferred.
 *
 * No Gulf, non-Saudi, 36-class, country, layout, or plate-type fallback exists.
 */
object PlateParser {
    /** Latin classes in the exact order used by the 27-class model. */
    val LATIN_CLASSES: List<String> get() = ArabicMapper.LATIN_CLASSES

    private const val DIGITS = "0123456789"
    private val letters: String get() = ArabicMapper.LETTERS

    /**
     * Parse raw OCR text into a [PlateResult].
     *
     * @param raw detector text, with letters and digits in any order.
     * @param confidence character confidence to attach to the result.
     */
    @JvmStatic
    @JvmOverloads
    fun parse(raw: String, confidence: Float = 1.0f): PlateResult {
        val rawClean = cleanLatin(raw)
        var best: PlateResult? = null
        var bestScore = -1.0

        for (candidate in orderCandidates(rawClean)) {
            val (digits, letters) = splitLatin(candidate)
            val formatScore = saudiLayoutScore(digits, letters)
            val arabic = buildArabic(digits, letters)
            val latin = digits + letters
            val result = if (formatScore > 0.0) {
                PlateResult(
                    latin = latin,
                    digits = digits,
                    letters = letters,
                    arabic = arabic,
                    valid = true,
                    confidence = confidence,
                    reason = if (formatScore >= 1.0) "ok" else "ok (non-standard format)",
                )
            } else {
                PlateResult(
                    latin = latin,
                    digits = digits,
                    letters = letters,
                    arabic = arabic,
                    valid = false,
                    confidence = confidence,
                    reason = "expected 1-4 digits + 1-3 letters, got " +
                        "${digits.length} digits + ${letters.length} letters",
                )
            }
            val score = formatScore * 2.0 + 0.01 * (digits.length + letters.length)
            if (score > bestScore) {
                bestScore = score
                best = result
            }
        }

        return best ?: PlateResult(
            latin = "",
            digits = "",
            letters = "",
            arabic = "",
            valid = false,
            confidence = confidence,
            reason = "empty",
        )
    }

    /** Keep only the 27 legal Latin symbols, uppercased. */
    @JvmStatic
    fun cleanLatin(text: String): String {
        val upper = text.uppercase(Locale.ROOT)
        val out = StringBuilder(upper.length)
        for (ch in upper) {
            if (ch in DIGITS || ch in letters) out.append(ch)
        }
        return out.toString()
    }

    /** Return `(digits, letters)` after cleaning, in their original order. */
    @JvmStatic
    fun splitLatin(text: String): Pair<String, String> {
        val cleaned = cleanLatin(text)
        val digits = StringBuilder()
        val lettersOut = StringBuilder()
        for (ch in cleaned) {
            if (ch in DIGITS) digits.append(ch) else lettersOut.append(ch)
        }
        return digits.toString() to lettersOut.toString()
    }

    /**
     * Score how typical a Saudi format is.
     *
     * `1.0` for the common 3 letters + 3/4 digits format, `0.5` for another
     * accepted 1-4 digits + 1-3 letters format, and `0.0` otherwise.
     */
    @JvmStatic
    fun saudiLayoutScore(digits: String, letters: String): Double {
        if (digits.length !in 1..4 || letters.length !in 1..3) return 0.0
        if (letters.length == 3 && digits.length in 3..4) return 1.0
        return 0.5
    }

    private fun orderCandidates(raw: String): List<String> {
        val (digits, letters) = splitLatin(raw)
        if (digits.isEmpty() || letters.isEmpty()) return listOf(raw)
        return listOf(digits + letters, letters + digits)
    }

    private fun buildArabic(digits: String, letters: String): String {
        // Latin letters are stored left-to-right (the physical order on the
        // plate), while the Arabic row is read right-to-left. Reverse the
        // letters so the Arabic display matches the real plate. Example:
        // 2748ENR -> ر ن ع ٢٧٤٨, not ع ن ر ٢٧٤٨.
        val arabicLetters = letters
            .reversed()
            .map { ArabicMapper.ARABIC_BY_LATIN[it] ?: it.toString() }
            .joinToString(" ")
        val arabicDigits = digits
            .map { ArabicMapper.ARABIC_DIGITS[it] ?: it.toString() }
            .joinToString("")
        return "$arabicLetters $arabicDigits".trim()
    }
}

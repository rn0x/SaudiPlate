package com.saudiplate.sdk

/**
 * The canonical Latin-to-Arabic plate mapping.
 *
 * Saudi plates use 17 letters and 10 digits. The mapping is intentionally the
 * same as the Python project; `Z` maps to `م` and `H` maps to `هـ`.
 */
object ArabicMapper {
    /** Latin classes in the exact order used by the 27-class character model. */
    val LATIN_CLASSES: List<String> = listOf(
        "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
        "A", "B", "D", "E", "G", "H", "J", "K", "L", "N",
        "R", "S", "T", "U", "V", "X", "Z",
    )

    /** Legal Saudi Latin letters. */
    const val LETTERS: String = "ABDEGHJKLNRSTUVXZ"

    /** Arabic letters by their Latin transliteration. */
    val ARABIC_BY_LATIN: Map<Char, String> = mapOf(
        'A' to "ا",
        'B' to "ب",
        'J' to "ح",
        'D' to "د",
        'R' to "ر",
        'S' to "س",
        'X' to "ص",
        'T' to "ط",
        'E' to "ع",
        'G' to "ق",
        'K' to "ك",
        'L' to "ل",
        'Z' to "م",
        'N' to "ن",
        'H' to "هـ",
        'U' to "و",
        'V' to "ى",
    )

    /** Arabic-Indic digits by Latin digit. */
    val ARABIC_DIGITS: Map<Char, String> = mapOf(
        '0' to "٠",
        '1' to "١",
        '2' to "٢",
        '3' to "٣",
        '4' to "٤",
        '5' to "٥",
        '6' to "٦",
        '7' to "٧",
        '8' to "٨",
        '9' to "٩",
    )

    /**
     * Convert a canonical Latin plate reading to its Arabic display form.
     *
     * Letters are separated by spaces and appear before the digits, matching
     * the desktop reader. Invalid input is still cleaned and mapped best-effort.
     */
    @JvmStatic
    fun toArabic(latin: String): String = PlateParser.parse(latin).arabic

    /** Convert only the letter portion, preserving input order. */
    @JvmStatic
    fun lettersToArabic(letters: String): String =
        letters.map { ARABIC_BY_LATIN[it] ?: it.toString() }.joinToString(" ")

    /** Convert only the digit portion, preserving input order. */
    @JvmStatic
    fun digitsToArabic(digits: String): String =
        digits.map { ARABIC_DIGITS[it] ?: it.toString() }.joinToString("")
}

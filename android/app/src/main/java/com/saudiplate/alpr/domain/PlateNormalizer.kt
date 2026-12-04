package com.saudiplate.alpr.domain

import com.saudiplate.sdk.PlateParser
import java.util.Locale

/**
 * Converts user input and OCR output to one canonical key: digits followed by
 * Latin letters. Supports Arabic letters, Arabic-Indic digits, Persian digits,
 * separators, and reversed ("letters then digits") input.
 */
object PlateNormalizer {

    private val arabicLetters: Map<Char, Char> = mapOf(
        'ا' to 'A', 'أ' to 'A', 'إ' to 'A', 'آ' to 'A', 'ٱ' to 'A',
        'ب' to 'B',
        'ح' to 'J',
        'د' to 'D',
        'ر' to 'R',
        'س' to 'S',
        'ص' to 'X',
        'ط' to 'T',
        'ع' to 'E',
        'ق' to 'G',
        'ك' to 'K',
        'ل' to 'L',
        'م' to 'Z',
        'ن' to 'N',
        'ه' to 'H', 'ة' to 'H',
        'و' to 'U', 'ؤ' to 'U',
        'ى' to 'V', 'ي' to 'V', 'ئ' to 'V',
    )

    private val arabicDigits: Map<Char, Char> = buildMap {
        "٠١٢٣٤٥٦٧٨٩".forEachIndexed { i, c -> put(c, ('0' + i)) }
        "۰۱۲۳۴۵۶۷۸۹".forEachIndexed { i, c -> put(c, ('0' + i)) }
    }

    private val legalLetters = "ABDEGHJKLNRSTUVXZ".toSet()

    data class NormalizedPlate(
        val key: String,
        val latin: String,
        val digits: String,
        val letters: String,
        val arabic: String,
        val valid: Boolean,
        val error: String? = null,
        val warnings: List<String> = emptyList(),
    ) {
        val isEmpty: Boolean get() = key.isEmpty()
    }

    /** Canonical key (digits + letters) without validating the length. */
    fun searchKey(raw: String): String = toLatin(raw).cleaned

    /** Full normalization with validation and Arabic display form. */
    fun normalize(raw: String): NormalizedPlate {
        val conversion = toLatin(raw)
        if (conversion.cleaned.isEmpty()) {
            return NormalizedPlate(
                key = "",
                latin = "",
                digits = "",
                letters = "",
                arabic = "",
                valid = false,
                error = "أدخل رقم اللوحة أولًا",
                warnings = conversion.warnings,
            )
        }
        val parsed = PlateParser.parse(conversion.cleaned, 1f)
        val error = when {
            !parsed.valid -> "الصيغة المتوقعة: من 1 إلى 4 أرقام ثم 1 إلى 3 حروف"
            else -> null
        }
        return NormalizedPlate(
            key = parsed.latin,
            latin = parsed.latin,
            digits = parsed.digits,
            letters = parsed.letters,
            arabic = parsed.arabic,
            valid = parsed.valid,
            error = error,
            warnings = conversion.warnings,
        )
    }

    /**
     * Converts Arabic letters and digits to the 27 legal Latin symbols.
     * Illegal symbols are removed and reported as warnings.
     */
    fun toLatin(raw: String): Conversion {
        val text = raw.trim()
        val out = StringBuilder(text.length)
        val warnings = LinkedHashSet<String>()
        var hasArabicLetters = false
        for (original in text) {
            val ch = original.uppercaseChar()
            when {
                ch in '0'..'9' -> out.append(ch)
                arabicDigits.containsKey(ch) -> out.append(arabicDigits.getValue(ch))
                arabicLetters.containsKey(ch) -> {
                    hasArabicLetters = true
                    out.append(arabicLetters.getValue(ch))
                }
                ch in legalLetters -> out.append(ch)
                ch == ' ' || ch == '-' || ch == '·' || ch == 'ـ' || ch == '.' || ch == '_' -> Unit
                ch == '\u200F' || ch == '\u200E' -> Unit
                ch == 'O' -> warnings.add("الحرف O غير مستخدم في اللوحات السعودية")
                ch == 'I' -> warnings.add("الحرف I غير مستخدم في اللوحات السعودية")
                ch == 'Q' -> warnings.add("الحرف Q غير مستخدم في اللوحات السعودية")
                ch == 'F' -> warnings.add("الحرف F غير مستخدم في اللوحات السعودية")
                ch == 'M' -> warnings.add("الحرف M غير مستخدم في اللوحات السعودية")
                ch == 'P' -> warnings.add("الحرف P غير مستخدم في اللوحات السعودية")
                ch == 'W' -> warnings.add("الحرف W غير مستخدم في اللوحات السعودية")
                ch == 'Y' -> warnings.add("الحرف Y غير مستخدم في اللوحات السعودية")
                ch.isLetterOrDigit() -> warnings.add("تم تجاهل الرمز: $original")
                else -> Unit
            }
        }
        val converted = out.toString()
        val digits = buildString { converted.forEach { if (it.isDigit()) append(it) } }
        val letters = buildString { converted.forEach { if (it.isLetter()) append(it) } }
        // Arabic is read right-to-left, but the canonical Latin key is stored
        // left-to-right (the physical order on the plate). Reverse the letters
        // for Arabic input so search and watchlist entries match OCR output.
        // Example: ٢٧٤٨ ر ن ع -> 2748ENR, while 2748 ENR stays unchanged.
        val canonicalLetters = if (hasArabicLetters) letters.reversed() else letters
        val cleaned = digits + canonicalLetters
        return Conversion(cleaned, digits, canonicalLetters, warnings.toList())
    }

    data class Conversion(
        val cleaned: String,
        val digits: String,
        val letters: String,
        val warnings: List<String>,
    )

    /** Human-readable Arabic form for arbitrary text, best effort. */
    fun toArabic(raw: String): String {
        val normalized = normalize(raw)
        if (normalized.arabic.isNotBlank()) return normalized.arabic
        return toLatin(raw).cleaned
    }

    fun formatLatin(raw: String): String {
        val c = toLatin(raw)
        return when {
            c.digits.isEmpty() -> c.letters
            c.letters.isEmpty() -> c.digits
            else -> "${c.digits} ${c.letters}"
        }
    }

    fun timeAgo(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        val diff = (now - timestamp).coerceAtLeast(0)
        val seconds = diff / 1000
        return when {
            seconds < 10 -> "الآن"
            seconds < 60 -> "قبل $seconds ثانية"
            seconds < 3600 -> "قبل ${seconds / 60} دقيقة"
            seconds < 86_400 -> "قبل ${seconds / 3600} ساعة"
            seconds < 2_592_000 -> "قبل ${seconds / 86_400} يوم"
            else -> java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
                .format(timestamp)
        }
    }
}

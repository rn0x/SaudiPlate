package com.saudiplate.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArabicMapperTest {
    @Test
    fun mappingIsExactlyTheSaudiSet() {
        assertEquals(17, ArabicMapper.ARABIC_BY_LATIN.size)
        assertEquals("هـ", ArabicMapper.ARABIC_BY_LATIN['H'])
        assertEquals("م", ArabicMapper.ARABIC_BY_LATIN['Z'])
        assertEquals("د ل ق ٧٦٨٥", ArabicMapper.toArabic("7685GLD"))
    }

    @Test
    fun digitsAreArabicIndic() {
        assertEquals("٠١٢٣٤٥٦٧٨٩", ArabicMapper.digitsToArabic("0123456789"))
        assertEquals(10, ArabicMapper.ARABIC_DIGITS.size)
    }

    @Test
    fun classOrderIsTheCanonicalTwentySeven() {
        val expected = listOf(
            "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
            "A", "B", "D", "E", "G", "H", "J", "K", "L", "N",
            "R", "S", "T", "U", "V", "X", "Z",
        )
        assertEquals(expected, ArabicMapper.LATIN_CLASSES)
        assertTrue(ArabicMapper.LETTERS == "ABDEGHJKLNRSTUVXZ")
    }
}

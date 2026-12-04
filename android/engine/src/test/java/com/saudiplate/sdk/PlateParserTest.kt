package com.saudiplate.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlateParserTest {
    @Test
    fun parsesCanonicalSaudiReading() {
        val result = PlateParser.parse("7685GLD", 0.91f)
        assertTrue(result.valid)
        assertEquals("7685GLD", result.latin)
        assertEquals("7685", result.digits)
        assertEquals("GLD", result.letters)
        assertEquals("د ل ق ٧٦٨٥", result.arabic)
        assertEquals("ok", result.reason)
        assertEquals(0.91f, result.confidence, 0.0001f)
    }

    @Test
    fun acceptsEitherInputOrder() {
        val result = PlateParser.parse("GLD7685")
        assertTrue(result.valid)
        assertEquals("7685GLD", result.latin)
        assertEquals("د ل ق ٧٦٨٥", result.arabic)
    }

    @Test
    fun acceptsNonStandardButLegalLayout() {
        val result = PlateParser.parse("12ABD")
        assertTrue(result.valid)
        assertEquals("12ABD", result.latin)
        assertEquals("د ب ا ١٢", result.arabic)
        assertEquals("ok (non-standard format)", result.reason)
    }

    @Test
    fun rejectsTooManyDigits() {
        val result = PlateParser.parse("12345ABD")
        assertFalse(result.valid)
        assertEquals("12345", result.digits)
        assertEquals("ABD", result.letters)
        assertEquals(
            "expected 1-4 digits + 1-3 letters, got 5 digits + 3 letters",
            result.reason,
        )
    }

    @Test
    fun rejectsMissingDigitOrLetter() {
        val noDigit = PlateParser.parse("ABD")
        assertFalse(noDigit.valid)
        assertEquals("expected 1-4 digits + 1-3 letters, got 0 digits + 3 letters", noDigit.reason)
        val noLetter = PlateParser.parse("123")
        assertFalse(noLetter.valid)
        assertEquals("expected 1-4 digits + 1-3 letters, got 3 digits + 0 letters", noLetter.reason)
    }

    @Test
    fun removesIllegalCharacters() {
        val result = PlateParser.parse(" 76-85 GLD! ")
        assertTrue(result.valid)
        assertEquals("7685GLD", result.latin)
    }

    @Test
    fun mapsHTwoCodePointForm() {
        val result = PlateParser.parse("1234H")
        assertTrue(result.valid)
        assertEquals("هـ", result.arabic.substringBefore(" "))
        assertEquals("١٢٣٤", result.arabic.substringAfterLast(" "))
    }

    @Test
    fun emptyInputIsAnExplicitRejection() {
        val result = PlateParser.parse("")
        assertFalse(result.valid)
        assertEquals("", result.latin)
        assertEquals("expected 1-4 digits + 1-3 letters, got 0 digits + 0 letters", result.reason)
    }
}

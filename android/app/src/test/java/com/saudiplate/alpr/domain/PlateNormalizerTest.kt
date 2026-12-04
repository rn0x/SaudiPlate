package com.saudiplate.alpr.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlateNormalizerTest {

    @Test
    fun `parses latin digits and letters`() {
        val result = PlateNormalizer.normalize("7685 JLD")
        assertThat(result.valid).isTrue()
        assertThat(result.key).isEqualTo("7685JLD")
        assertThat(result.digits).isEqualTo("7685")
        assertThat(result.letters).isEqualTo("JLD")
        assertThat(result.arabic).isEqualTo("د ل ح ٧٦٨٥")
    }

    @Test
    fun `accepts arabic letters and arabic-indic digits`() {
        val result = PlateNormalizer.normalize("٧٦٨٥ د ل ح")
        assertThat(result.valid).isTrue()
        assertThat(result.key).isEqualTo("7685JLD")
        assertThat(result.arabic).isEqualTo("د ل ح ٧٦٨٥")
    }

    @Test
    fun `accepts letters before digits`() {
        val result = PlateNormalizer.normalize("د ل ح ٧٦٨٥")
        assertThat(result.valid).isTrue()
        assertThat(result.key).isEqualTo("7685JLD")
    }

    @Test
    fun `accepts persian digits`() {
        val result = PlateNormalizer.normalize("۱۲۳ ABD")
        assertThat(result.valid).isTrue()
        assertThat(result.key).isEqualTo("123ABD")
        assertThat(result.digits).isEqualTo("123")
        assertThat(result.letters).isEqualTo("ABD")
    }

    @Test
    fun `rejects letters without digits`() {
        val result = PlateNormalizer.normalize("ABC")
        assertThat(result.valid).isFalse()
        assertThat(result.error).isNotNull()
    }

    @Test
    fun `rejects more than three letters`() {
        val result = PlateNormalizer.normalize("1234 ABDG")
        assertThat(result.valid).isFalse()
    }

    @Test
    fun `drops non-saudi latin letters with a warning`() {
        val result = PlateNormalizer.normalize("123 ABC")
        // C is not one of the 27 Saudi symbols, so it is removed.
        assertThat(result.key).isEqualTo("123AB")
        assertThat(result.warnings).isNotEmpty()
    }

    @Test
    fun `reports and removes illegal latin letters`() {
        val conversion = PlateNormalizer.toLatin("O123 I")
        assertThat(conversion.cleaned).isEqualTo("123")
        assertThat(conversion.warnings).isNotEmpty()
    }

    @Test
    fun `search key ignores separators`() {
        assertThat(PlateNormalizer.searchKey("٧٦٨٥ - د ل ح")).isEqualTo("7685JLD")
    }

    @Test
    fun `blank input is rejected`() {
        val result = PlateNormalizer.normalize("   ")
        assertThat(result.valid).isFalse()
        assertThat(result.isEmpty).isTrue()
    }
}

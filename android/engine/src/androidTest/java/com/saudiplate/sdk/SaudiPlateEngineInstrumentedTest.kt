package com.saudiplate.sdk

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.system.measureNanoTime

/**
 * On-device validation for the bundled production model. The eight images are
 * the same golden samples used by the upstream SDK.
 */
@RunWith(AndroidJUnit4::class)
class SaudiPlateEngineInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val targetContext = instrumentation.targetContext
    private val testContext = instrumentation.context

    private fun sampleBitmap(name: String): Bitmap =
        testContext.assets.open("samples/$name.jpg").use {
            BitmapFactory.decodeStream(it) ?: error("could not decode $name")
        }

    private fun expected(): Map<String, String> {
        val json = JSONObject(
            testContext.assets.open("expected.json").bufferedReader().use { it.readText() },
        )
        return json.keys().asSequence().associateWith { json.getJSONObject(it).getString("latin") }
    }

    @Test
    fun readsAllEightGoldenSamplesWithDetails() = runBlocking {
        val engine = SaudiPlateEngine(targetContext)
        val failures = ArrayList<String>()
        val timings = ArrayList<Long>()
        try {
            val expected = expected()
            for ((name, want) in expected) {
                val bitmap = sampleBitmap(name)
                try {
                    var details: List<PlateDetection> = emptyList()
                    val elapsed = measureNanoTime {
                        details = engine.readDetailed(bitmap)
                    } / 1_000_000L
                    timings += elapsed
                    try {
                        val actual = details.firstOrNull()?.result?.latin
                        assertNotNull("no crop for $name", details.firstOrNull()?.crop)
                        if (actual != want) failures += "$name expected=$want actual=$actual"
                    } finally {
                        details.forEach { it.crop?.recycle() }
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            engine.close()
        }
        assertTrue("golden sample mismatches: $failures", failures.isEmpty())
        assertTrue("readDetailed returned no timing", timings.isNotEmpty())
    }

    @Test
    fun grayImageReturnsNoValidPlateAndDoesNotCrash() = runBlocking {
        val engine = SaudiPlateEngine(targetContext)
        try {
            val gray = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
            gray.eraseColor(Color.rgb(128, 128, 128))
            try {
                val results = engine.read(gray)
                assertTrue(results.none { it.valid })
            } finally {
                gray.recycle()
            }
        } finally {
            engine.close()
        }
    }

    @Test
    fun closedEngineReturnsEmptyWithoutThrowing() = runBlocking {
        val engine = SaudiPlateEngine(targetContext)
        engine.close()
        val bitmap = sampleBitmap("sample_03")
        try {
            assertTrue(engine.read(bitmap).isEmpty())
            assertTrue(engine.readDetailed(bitmap).isEmpty())
        } finally {
            bitmap.recycle()
        }
        assertNotNull(engine.lastError)
    }
}

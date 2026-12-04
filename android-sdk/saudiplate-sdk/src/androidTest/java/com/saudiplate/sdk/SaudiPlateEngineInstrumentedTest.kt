package com.saudiplate.sdk

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.ceil
import kotlin.system.measureNanoTime

/**
 * Device/emulator tests. They are intentionally readable and print measured
 * timings instead of hard-coding performance claims.
 */
@RunWith(AndroidJUnit4::class)
class SaudiPlateEngineInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val targetContext = instrumentation.targetContext
    private val testContext = instrumentation.context

    private fun sampleBitmap(name: String): Bitmap {
        return testContext.assets.open("samples/$name.jpg").use {
            BitmapFactory.decodeStream(it) ?: error("could not decode $name")
        }
    }

    private fun expected(name: String): String {
        val json = JSONObject(
            testContext.assets.open("expected.json").bufferedReader().use { it.readText() },
        )
        return json.getJSONObject(name).getString("latin")
    }

    @Test
    fun readsAllEightPrimarySamples() = runBlocking {
        val engine = SaudiPlateEngine(targetContext)
        val failures = ArrayList<String>()
        try {
            for (index in 1..8) {
                val name = "sample_%02d".format(index)
                val bitmap = sampleBitmap(name)
                try {
                    val results = engine.read(bitmap)
                    val actual = results.firstOrNull()?.latin
                    val want = expected(name)
                    Log.i(TAG, "$name expected=$want actual=$actual results=$results")
                    if (actual != want) failures += "$name expected=$want actual=$actual"
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            engine.close()
        }
        assertTrue("Primary sample mismatches: $failures", failures.isEmpty())
    }

    @Test
    fun sample03IsAtLeastTheRequiredReading() = runBlocking {
        val engine = SaudiPlateEngine(targetContext)
        try {
            val bitmap = sampleBitmap("sample_03")
            try {
                val results = engine.read(bitmap)
                val latin = results.firstOrNull()?.latin
                Log.i(TAG, "sample_03 required 7685GLD actual=$latin results=$results")
                assertEquals("7685GLD", latin)
                assertNotNull("sample_03 must contain 7685GLD", results.firstOrNull())
            } finally {
                bitmap.recycle()
            }
        } finally {
            engine.close()
        }
    }

    @Test
    fun readFileDecodesAFileUriAndAppliesTheSamePipeline() = runBlocking {
        val file = File(targetContext.cacheDir, "sample_03_file_test.jpg")
        testContext.assets.open("samples/sample_03.jpg").use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        val engine = SaudiPlateEngine(targetContext)
        try {
            val results = engine.readFile(Uri.fromFile(file))
            assertEquals("7685GLD", results.firstOrNull()?.latin)
        } finally {
            file.delete()
            engine.close()
        }
    }

    @Test
    fun emptyCorruptAndNoPlateImagesDoNotCrash() = runBlocking {
        val engine = SaudiPlateEngine(targetContext)
        try {
            val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            try {
                assertTrue(engine.read(empty).isEmpty())
            } finally {
                empty.recycle()
            }

            val gray = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
            gray.eraseColor(Color.rgb(128, 128, 128))
            try {
                val results = engine.read(gray)
                Log.i(TAG, "gray no-plate results=$results")
                assertTrue("no valid plate should be returned for a gray image",
                    results.none { it.valid })
            } finally {
                gray.recycle()
            }

            val corrupt = File(targetContext.cacheDir, "corrupt_plate_test.bin")
            corrupt.writeText("this is not a JPEG image")
            try {
                assertTrue(engine.readFile(Uri.fromFile(corrupt)).isEmpty())
            } finally {
                corrupt.delete()
            }
        } finally {
            engine.close()
        }
    }

    @Test
    fun repeatedOpenReadCloseReleasesSessions() = runBlocking {
        repeat(3) { iteration ->
            val engine = SaudiPlateEngine(targetContext)
            try {
                val bitmap = sampleBitmap("sample_03")
                try {
                    val results = engine.read(bitmap)
                    assertEquals("7685GLD", results.firstOrNull()?.latin)
                } finally {
                    bitmap.recycle()
                }
                assertTrue(!engine.isClosed)
            } finally {
                engine.close()
                assertTrue(engine.isClosed)
            }
            Log.i(TAG, "open/read/close iteration ${iteration + 1} completed")
        }
    }

    @Test
    fun leakSmokeTestDoesNotGrowUnboundedAcrossRepeatedReads() = runBlocking {
        val before = Debug.getNativeHeapAllocatedSize()
        val engine = SaudiPlateEngine(targetContext)
        try {
            repeat(5) { index ->
                val bitmap = sampleBitmap("sample_03")
                try {
                    val results = engine.read(bitmap)
                    assertTrue(results.isNotEmpty())
                } finally {
                    bitmap.recycle()
                }
                Log.i(TAG, "leak smoke read ${index + 1}")
            }
        } finally {
            engine.close()
        }
        System.gc()
        Thread.sleep(500)
        val after = Debug.getNativeHeapAllocatedSize()
        val growthMb = (after - before) / (1024.0 * 1024.0)
        Log.i(TAG, "native heap before=$before after=$after growthMb=$growthMb")
        // Generous bound: ORT's allocator may keep a small pool. This catches
        // unbounded per-read growth, not a few MB of allocator retention.
        assertTrue("native heap grew by $growthMb MB", growthMb < 128.0)
    }

    @Test
    fun recordsColdAndWarmLatencyWithoutInventingNumbers() = runBlocking {
        val device = "${Build.MANUFACTURER} ${Build.MODEL}"
        Log.i(TAG, "performance device=$device hardware=${Build.HARDWARE} product=${Build.PRODUCT}")
        Log.i(TAG, "performance android=${Build.VERSION.RELEASE} sdk=${Build.VERSION.SDK_INT} " +
            "abis=${Build.SUPPORTED_ABIS.joinToString(",")}")

        var engine: SaudiPlateEngine? = null
        val coldNanos = measureNanoTime {
            engine = SaudiPlateEngine(targetContext)
            val bitmap = sampleBitmap("sample_03")
            try {
                val results = runBlocking { engine!!.read(bitmap) }
                assertTrue(results.isNotEmpty())
            } finally {
                bitmap.recycle()
            }
        }
        Log.i(TAG, "performance coldStartMs=${coldNanos / 1_000_000.0}")

        val warm = ArrayList<Double>()
        try {
            repeat(7) {
                val bitmap = sampleBitmap("sample_03")
                try {
                    val elapsed = measureNanoTime {
                        runBlocking { engine!!.read(bitmap) }
                    }
                    warm += elapsed / 1_000_000.0
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            engine?.close()
        }
        val sorted = warm.sorted()
        val p50 = percentile(sorted, 50)
        val p95 = percentile(sorted, 95)
        Log.i(TAG, "performance warmMs=$warm p50Ms=$p50 p95Ms=$p95")
        assertTrue("expected at least one warm measurement", sorted.isNotEmpty())
    }

    private fun percentile(sorted: List<Double>, percentile: Int): Double {
        if (sorted.isEmpty()) return 0.0
        val rank = ceil(percentile / 100.0 * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    private companion object {
        const val TAG = "SaudiPlateInstrumented"
    }
}

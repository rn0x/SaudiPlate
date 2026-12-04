package com.saudiplate.alpr.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

sealed interface StreamEvent {
    data class Frame(val bitmap: Bitmap) : StreamEvent
    data class Failure(val message: String) : StreamEvent
    data object Ended : StreamEvent
}

/**
 * MJPEG and HTTP-snapshot readers.
 *
 * MJPEG parsing intentionally ignores multipart headers: scanning for JPEG SOI
 * and EOI works with multipart/x-mixed-replace, raw MJPEG, and many dash-cam
 * HTTP endpoints. Every emitted bitmap is owned by the collector.
 */
object ExternalStream {
    private val defaultClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun mjpeg(
        url: String,
        username: String?,
        password: String?,
        client: OkHttpClient = defaultClient,
    ): Flow<StreamEvent> = flow {
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                val request = requestBuilder(url, username, password).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IllegalStateException("استجابة فارغة")
                    val input = body.byteStream().buffered()
                    val buffer = ByteArray(32 * 1024)
                    val frame = ByteArrayOutputStream(256 * 1024)
                    var inFrame = false
                    var previous = -1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        for (i in 0 until read) {
                            val b = buffer[i].toInt() and 0xFF
                            if (!inFrame) {
                                if (previous == 0xFF && b == 0xD8) {
                                    inFrame = true
                                    frame.reset()
                                    frame.write(0xFF)
                                    frame.write(0xD8)
                                }
                            } else {
                                frame.write(b)
                                if (previous == 0xFF && b == 0xD9) {
                                    inFrame = false
                                    val bytes = frame.toByteArray()
                                    frame.reset()
                                    if (bytes.size in 100..8_000_000) {
                                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                        if (bitmap != null) emit(StreamEvent.Frame(bitmap))
                                    }
                                }
                                if (frame.size() > 8_000_000) {
                                    inFrame = false
                                    frame.reset()
                                }
                            }
                            previous = b
                        }
                    }
                }
                emit(StreamEvent.Failure("انتهى بث الكاميرا"))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                emit(StreamEvent.Failure(error.message ?: "تعذر الاتصال بالكاميرا"))
            }
            attempt++
            delay((1000L * attempt.coerceAtMost(5)).coerceAtLeast(1000L))
        }
    }.flowOn(Dispatchers.IO)

    fun snapshots(
        url: String,
        username: String?,
        password: String?,
        intervalMs: Long = 700L,
        client: OkHttpClient = defaultClient,
    ): Flow<StreamEvent> = flow {
        var failures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                val request = requestBuilder(url, username, password).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
                    val bytes = response.body?.bytes() ?: throw IllegalStateException("استجابة فارغة")
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bitmap != null) {
                        failures = 0
                        emit(StreamEvent.Frame(bitmap))
                    } else {
                        failures++
                        emit(StreamEvent.Failure("الصورة ليست بصيغة مدعومة"))
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                failures++
                emit(StreamEvent.Failure(error.message ?: "تعذر جلب الصورة"))
            }
            val backoff = if (failures > 0) {
                (intervalMs * failures.coerceAtMost(5)).coerceAtLeast(intervalMs)
            } else {
                intervalMs
            }
            delay(backoff)
        }
    }.flowOn(Dispatchers.IO)

    private fun requestBuilder(
        url: String,
        username: String?,
        password: String?,
    ): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", "SaudiPlate/1.0")
            .header("Accept", "multipart/x-mixed-replace,image/jpeg,*/*")
        if (!username.isNullOrBlank()) {
            builder.header("Authorization", Credentials.basic(username, password ?: ""))
        }
        return builder
    }
}

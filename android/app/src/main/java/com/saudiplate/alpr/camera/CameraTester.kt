package com.saudiplate.alpr.camera

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CameraTester @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    data class Result(val success: Boolean, val message: String, val detectedKind: String?)

    suspend fun test(url: String, username: String?, password: String?): Result =
        withContext(Dispatchers.IO) {
            if (url.startsWith("rtsp://", true)) {
                return@withContext Result(
                    true,
                    "رابط RTSP صالح. سيتم فتح المعاينة، والتحليل متاح لبث MJPEG أو لقطات HTTP.",
                    "RTSP",
                )
            }
            try {
                val builder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "SaudiPlate/1.0")
                    .header("Accept", "multipart/x-mixed-replace,image/jpeg,*/*")
                if (!username.isNullOrBlank()) {
                    builder.header("Authorization", Credentials.basic(username, password ?: ""))
                }
                val client = CameraNetwork.client(context, url, baseClient)
                client.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result(false, "فشل الاتصال: HTTP ${response.code}", null)
                    }
                    val contentType = response.header("Content-Type") ?: ""
                    val kind = when {
                        contentType.contains("multipart", true) -> "MJPEG"
                        contentType.contains("image", true) -> "SNAPSHOT"
                        else -> null
                    }
                    // Read a small prefix so snapshot endpoints are actually verified.
                    response.body?.byteStream()?.let { stream ->
                        val buffer = ByteArray(2048)
                        stream.read(buffer)
                    }
                    Result(
                        true,
                        buildString {
                            append("الاتصال ناجح")
                            if (kind != null) {
                                append(" · النوع: $kind")
                            } else if (contentType.isNotBlank()) {
                                append(" · $contentType")
                            }
                        },
                        kind,
                    )
                }
            } catch (error: Throwable) {
                Result(false, error.message ?: "تعذر الاتصال بالكاميرا", null)
            }
        }
}

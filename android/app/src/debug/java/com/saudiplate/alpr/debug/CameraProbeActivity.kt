package com.saudiplate.alpr.debug

import android.app.Activity
import android.net.ConnectivityManager
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import com.saudiplate.alpr.camera.CameraNetwork
import com.saudiplate.alpr.camera.CameraTester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Debug-only diagnostic used from adb:
 *
 *   adb shell am start -n com.saudiplate.alpr.debug/com.saudiplate.alpr.debug.CameraProbeActivity \
 *       --es url "http://192.168.1.254/?custom=1&cmd=2019"
 *
 * It logs the selected network, the HTTP response, and the Novatek live-view
 * URL to logcat under the `CameraProbe` tag. It is not included in release.
 */
class CameraProbeActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url")
            ?: "http://192.168.1.254/?custom=1&cmd=2019"
        val host = CameraNetwork.hostOf(url)
        val network = CameraNetwork.networkFor(this, host)
        val manager = getSystemService(ConnectivityManager::class.java)
        Log.i(TAG, "url=$url host=$host selectedNetwork=$network")
        Log.i(TAG, "activeNetwork=${manager?.activeNetwork}")
        manager?.allNetworks?.forEach { item ->
            Log.i(
                TAG,
                "network=$item caps=${manager?.getNetworkCapabilities(item)} link=${manager?.getLinkProperties(item)}",
            )
        }

        scope.launch {
            val tester = CameraTester(applicationContext)
            val result = tester.test(url, null, null)
            Log.i(
                TAG,
                "tester success=${result.success} kind=${result.detectedKind} message=${result.message}",
            )

            val client = CameraNetwork.client(this@CameraProbeActivity, url)
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "SaudiPlate/1.0")
                    .build()
                client.newCall(request).execute().use { response ->
                    val type = response.header("Content-Type")?.lowercase().orEmpty()
                    Log.i(TAG, "http code=${response.code} type=$type")
                    if (type.contains("multipart") || type.contains("image")) {
                        val buffer = ByteArray(256)
                        val read = response.body?.byteStream()?.read(buffer) ?: -1
                        val hex = if (read > 0) {
                            buffer.copyOf(read).joinToString(" ") { "%02X".format(it) }
                        } else {
                            "<none>"
                        }
                        val jpeg = read >= 2 &&
                            (buffer[0].toInt() and 0xFF) == 0xFF &&
                            (buffer[1].toInt() and 0xFF) == 0xD8
                        Log.i(TAG, "binary read=$read jpeg=$jpeg firstBytes=$hex")
                        return@use
                    }
                    val body = response.body?.string()
                    Log.i(TAG, "body=${body?.take(8_000)}")
                    val link = body?.let {
                        Regex(
                            """<(MovieLiveViewLink|PhotoLiveViewLink)>(.*?)</\1>""",
                            RegexOption.DOT_MATCHES_ALL,
                        ).find(it)?.groupValues?.get(2)
                            ?.trim()
                            ?.removePrefix("<![CDATA[")
                            ?.removeSuffix("]]>")
                            ?.replace("&amp;", "&")
                    }
                    if (!link.isNullOrBlank()) {
                        Log.i(TAG, "liveLink=$link")
                        if (link.startsWith("http", ignoreCase = true)) {
                            val streamClient = CameraNetwork.client(this@CameraProbeActivity, link)
                            streamClient.newCall(Request.Builder().url(link).build()).execute().use { stream ->
                                Log.i(TAG, "stream code=${stream.code} type=${stream.header("Content-Type")}")
                                val buffer = ByteArray(64)
                                val read = stream.body?.byteStream()?.read(buffer) ?: -1
                                val hex = if (read > 0) {
                                    buffer.copyOf(read).joinToString(" ") { "%02X".format(it) }
                                } else {
                                    "<none>"
                                }
                                Log.i(TAG, "stream firstBytes=$hex")
                            }
                        } else {
                            Log.i(TAG, "liveLink is not HTTP; test it with RtspProbeActivity")
                        }
                    }
                }
            } catch (error: Throwable) {
                Log.e(TAG, "http error=${error.message}", error)
            }

            withContext(Dispatchers.Main) {
                Toast.makeText(
                    this@CameraProbeActivity,
                    "Camera probe finished — see logcat",
                    Toast.LENGTH_SHORT,
                ).show()
                finish()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "CameraProbe"
    }
}

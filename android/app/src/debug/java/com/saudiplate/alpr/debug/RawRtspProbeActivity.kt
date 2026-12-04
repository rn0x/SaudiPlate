package com.saudiplate.alpr.debug

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.saudiplate.alpr.camera.CameraNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * Debug-only raw RTSP handshake probe. Sends OPTIONS, DESCRIBE, SETUP and PLAY
 * manually and logs the raw server responses, so we can see the SDP control URL
 * and the exact reason a PLAY fails.
 *
 *   adb shell am start -n com.saudiplate.alpr.debug/com.saudiplate.alpr.debug.RawRtspProbeActivity \
 *       --es url "rtsp://192.168.1.254/"
 */
class RawRtspProbeActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url") ?: "rtsp://192.168.1.254/"
        scope.launch {
            try {
                probe(url)
            } catch (error: Throwable) {
                Log.e(TAG, "probe failed", error)
            }
            withContext(Dispatchers.Main) { finish() }
        }
    }

    private fun probe(url: String) {
        val uri = URI(url)
        val host = uri.host ?: return
        val port = if (uri.port > 0) uri.port else 554
        val socket = Socket()
        val bound = CameraNetwork.bindSocket(this, host, socket)
        Log.i(TAG, "host=$host port=$port bound=$bound")
        socket.connect(InetSocketAddress(host, port), 5_000)
        socket.soTimeout = 5_000
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        var cseq = 0

        fun send(label: String, request: String): String {
            cseq++
            val full = request.replace("CSeq: X", "CSeq: $cseq")
            Log.i(TAG, ">>> $label\n$full")
            output.write(full.toByteArray(Charsets.UTF_8))
            output.flush()
            val response = readResponse(input)
            Log.i(TAG, "<<< $label\n$response")
            return response
        }

        val options = send(
            "OPTIONS",
            "OPTIONS $url RTSP/1.0\r\nCSeq: X\r\nUser-Agent: SaudiPlate/1.0\r\n\r\n",
        )
        Log.i(TAG, "OPTIONS public=${header(options, "Public")}")

        val describe = send(
            "DESCRIBE",
            "DESCRIBE $url RTSP/1.0\r\nCSeq: X\r\nAccept: application/sdp\r\n" +
                "User-Agent: SaudiPlate/1.0\r\n\r\n",
        )
        val controls = Regex("(?m)^a=control:(.+)$")
            .findAll(describe)
            .map { it.groupValues[1].trim() }
            .toList()
        Log.i(TAG, "SDP controls=$controls")
        val base = header(describe, "Content-Base") ?: url
        val mediaControl = controls.lastOrNull { it != "*" }
        val track = when {
            mediaControl == null -> base
            mediaControl.startsWith("rtsp://", ignoreCase = true) -> mediaControl
            else -> base.trimEnd('/') + "/" + mediaControl.trimStart('/')
        }
        Log.i(TAG, "base=$base track=$track")

        val setup = send(
            "SETUP",
            "SETUP $track RTSP/1.0\r\nCSeq: X\r\n" +
                "Transport: RTP/AVP;unicast;client_port=5000-5001\r\n" +
                "User-Agent: SaudiPlate/1.0\r\n\r\n",
        )
        val session = Regex("(?i)Session:\\s*([^;\\r\\n]+)")
            .find(setup)?.groupValues?.get(1)?.trim()
        Log.i(TAG, "session=$session")

        val playUrl = base
        send(
            "PLAY",
            "PLAY $playUrl RTSP/1.0\r\nCSeq: X\r\nSession: ${session ?: "-"}\r\n" +
                "Range: npt=0.000-\r\nUser-Agent: SaudiPlate/1.0\r\n\r\n",
        )

        try {
            socket.close()
        } catch (_: Throwable) {
        }
    }

    private fun readResponse(input: BufferedInputStream): String {
        val header = StringBuilder()
        while (true) {
            val value = input.read()
            if (value < 0) break
            header.append(value.toChar())
            if (header.endsWith("\r\n\r\n")) break
        }
        val text = header.toString()
        val length = Regex("(?i)Content-Length:\\s*(\\d+)")
            .find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (length <= 0) return text
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = input.read(body, read, length - read)
            if (count <= 0) break
            read += count
        }
        return text + String(body, 0, read, Charsets.UTF_8)
    }

    private fun header(response: String, name: String): String? =
        Regex("(?im)^$name:\\s*(.+)$")
            .find(response)?.groupValues?.get(1)?.trim()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "RawRtspProbe"
    }
}

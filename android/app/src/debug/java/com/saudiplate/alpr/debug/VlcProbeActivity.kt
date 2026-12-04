package com.saudiplate.alpr.debug

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.saudiplate.alpr.camera.CameraNetwork
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.io.FileOutputStream

/**
 * Debug-only LibVLC RTSP playback probe. Renders the stream into a TextureView
 * and saves one frame to the app's external files dir so we can verify both
 * playback and frame capture for the ALPR pipeline.
 *
 *   adb shell am start -n com.saudiplate.alpr.debug/com.saudiplate.alpr.debug.VlcProbeActivity \
 *       --es url "rtsp://192.168.1.254/"
 */
class VlcProbeActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var libVlc: LibVLC? = null
    private var player: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url") ?: "rtsp://192.168.1.254/"
        val tcp = intent.getBooleanExtra("tcp", false)
        CameraNetwork.bindProcess(this, url)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val layout = VLCVideoLayout(this)
        root.addView(
            layout,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        setContentView(root)

        val options = mutableListOf("--network-caching=300", "--no-audio", "--verbose=2")
        if (tcp) options.add("--rtsp-tcp")
        val lib = LibVLC(this, options)
        libVlc = lib
        val mediaPlayer = MediaPlayer(lib)
        player = mediaPlayer
        mediaPlayer.attachViews(layout, null, false, true)
        mediaPlayer.setEventListener { event ->
            Log.i(TAG, "event=${event.type} buffering=${event.buffering}")
        }
        val media = Media(lib, android.net.Uri.parse(url))
        media.setHWDecoderEnabled(true, false)
        mediaPlayer.media = media
        media.release()
        mediaPlayer.play()

        handler.postDelayed({
            Log.i(
                TAG,
                "playing=${mediaPlayer.isPlaying} time=${mediaPlayer.time} " +
                    "length=${mediaPlayer.length} state=${mediaPlayer.playerState} " +
                    "videoTracks=${mediaPlayer.videoTracksCount}",
            )
            mediaPlayer.currentVideoTrack?.let { track ->
                Log.i(
                    TAG,
                    "videoTrack=${track.width}x${track.height} orientation=${track.orientation} " +
                        "frameRate=${track.frameRateNum}/${track.frameRateDen} " +
                        "sar=${track.sarNum}/${track.sarDen}",
                )
            }
        }, 6_000)

        listOf(8_000L, 10_000L, 12_000L).forEachIndexed { index, delay ->
            handler.postDelayed({
                capture(mediaPlayer, root, index + 1)
            }, delay)
        }

        handler.postDelayed({
            Log.i(TAG, "stopping")
            mediaPlayer.stop()
            mediaPlayer.release()
            player = null
            lib.release()
            libVlc = null
            CameraNetwork.unbindProcess(this)
            finish()
        }, 20_000)
    }

    private fun capture(mediaPlayer: MediaPlayer, root: FrameLayout, index: Int) {
        Log.i(TAG, "capture#$index playing=${mediaPlayer.isPlaying} time=${mediaPlayer.time}")
        val texture = findTexture(root)
        if (texture == null) {
            Log.e(TAG, "capture#$index no TextureView found")
            return
        }
        Log.i(
            TAG,
            "capture#$index texture=${texture.width}x${texture.height} available=${texture.isAvailable}",
        )
        try {
            val bitmap = texture.bitmap
            if (bitmap == null) {
                Log.e(TAG, "capture#$index bitmap=null")
                return
            }
            val file = File(getExternalFilesDir(null), "vlc_snapshot_$index.png")
            FileOutputStream(file).use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            Log.i(TAG, "capture#$index snapshot=${file.absolutePath} ${bitmap.width}x${bitmap.height}")
        } catch (error: Throwable) {
            Log.e(TAG, "capture#$index failed", error)
        }
    }

    private fun findTexture(view: View): TextureView? {
        if (view is TextureView) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findTexture(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player?.let {
            it.stop()
            it.release()
        }
        player = null
        libVlc?.release()
        libVlc = null
        CameraNetwork.unbindProcess(this)
        super.onDestroy()
    }

    private companion object {
        const val TAG = "VlcProbe"
    }
}

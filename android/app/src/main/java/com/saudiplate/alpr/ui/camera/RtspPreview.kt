package com.saudiplate.alpr.ui.camera

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.saudiplate.alpr.camera.CameraNetwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * LibVLC based RTSP preview. Media3's RTSP client sends PLAY to the request URL,
 * while Novatek dash-cams answer DESCRIBE with a changing `Content-Base` and
 * expect PLAY on that URL. LibVLC handles this correctly.
 *
 * The composable also captures one frame every [FRAME_INTERVAL_MS] from the
 * video TextureView and sends it to the on-device ALPR engine. A TextureView
 * (instead of SurfaceView) lets the screen stretch the full camera frame to the
 * phone display without cropping it.
 */
@Composable
fun RtspPreview(
    url: String,
    username: String?,
    password: String?,
    active: Boolean,
    modifier: Modifier = Modifier,
    onFrame: (Bitmap) -> Unit = {},
    onReady: () -> Unit = {},
    onError: (String?) -> Unit = {},
    onVideoSize: (Int, Int) -> Unit = { _, _ -> },
    rotate180: Boolean = false,
) {
    val context = LocalContext.current
    var videoLayout by remember { mutableStateOf<VLCVideoLayout?>(null) }
    var playerReady by remember { mutableStateOf(false) }
    val currentOnVideoSize by rememberUpdatedState(onVideoSize)
    val libRef = remember { arrayOfNulls<LibVLC>(1) }
    val playerRef = remember { arrayOfNulls<MediaPlayer>(1) }

    // Native LibVLC sockets must use the camera Wi-Fi even when the phone's
    // default network is the internet Wi-Fi/cellular.
    DisposableEffect(url) {
        CameraNetwork.bindProcess(context, url)
        onDispose { CameraNetwork.unbindProcess(context) }
    }

    DisposableEffect(Unit) {
        onDispose {
            playerReady = false
            playerRef[0]?.let { player ->
                runCatching {
                    player.setEventListener(null)
                    player.stop()
                    player.detachViews()
                    player.release()
                }
            }
            playerRef[0] = null
            libRef[0]?.let { lib ->
                runCatching { lib.release() }
            }
            libRef[0] = null
        }
    }

    AndroidView(
        factory = { ctx ->
            VLCVideoLayout(ctx).also { videoLayout = it }
        },
        modifier = modifier,
    )

    LaunchedEffect(url, username, password, videoLayout) {
        val layout = videoLayout ?: return@LaunchedEffect
        playerReady = false
        try {
            // attachViews needs a view attached to a window; AndroidView normally
            // does this before the effect runs, but wait one layout pass if not.
            if (!layout.isAttachedToWindow) {
                suspendCancellableCoroutine { continuation ->
                    val listener = object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(view: View) {
                            layout.removeOnAttachStateChangeListener(this)
                            if (continuation.isActive) continuation.resume(Unit)
                        }

                        override fun onViewDetachedFromWindow(view: View) = Unit
                    }
                    layout.addOnAttachStateChangeListener(listener)
                    continuation.invokeOnCancellation {
                        layout.removeOnAttachStateChangeListener(listener)
                    }
                }
            }
            // A dash-cam hotspot is a slow, lossy link. A short network cache
            // keeps the picture stable without adding much latency, and
            // disabling the clock jitter/sync corrections stops VLC from
            // repeatedly dropping late frames on this non-standard stream.
            val options = mutableListOf(
                "--network-caching=1000",
                "--live-caching=1000",
                "--clock-jitter=0",
                "--clock-synchro=0",
                "--no-audio",
                "--no-video-title-show",
                "--avcodec-hw=none",
                "--drop-late-frames",
                "--skip-frames",
                "--verbose=0",
            )
            val lib = LibVLC(context, options)
            val player = MediaPlayer(lib)
            libRef[0] = lib
            playerRef[0] = player
            // TextureView (last argument = true): the Compose screen can then
            // stretch the whole frame to the display instead of cropping it.
            player.attachViews(layout, null, false, true)
            val fillListener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                (view as? ViewGroup)?.let { forceVideoFill(it) }
            }
            layout.addOnLayoutChangeListener(fillListener)
            layout.viewTreeObserver.addOnPreDrawListener(
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        // LibVLC recalculates its child SurfaceView layout on
                        // every video-size update. Re-apply the fill right
                        // before the frame is drawn so the picture does not
                        // shrink back to 640x368 after the first second.
                        forceVideoFill(layout)
                        return true
                    }
                },
            )
            layout.post { forceVideoFill(layout) }
            player.setEventListener { event ->
                when (event.type) {
                    MediaPlayer.Event.Playing -> {
                        Log.i(TAG, "playing url=$url")
                        onReady()
                    }

                    MediaPlayer.Event.EncounteredError -> {
                        Log.e(TAG, "encountered error url=$url")
                        onError("تعذر تشغيل بث RTSP")
                    }

                    MediaPlayer.Event.Buffering -> {
                        if (event.buffering >= 100f) onReady()
                    }

                    else -> Unit
                }
            }
            playerReady = true
        } catch (error: Throwable) {
            Log.e(TAG, "failed to create LibVLC player", error)
            onError(error.message ?: "تعذر تشغيل بث RTSP")
            playerReady = false
        }
    }

    LaunchedEffect(playerReady, active, url, username, password) {
        val player = playerRef[0] ?: return@LaunchedEffect
        val lib = libRef[0] ?: return@LaunchedEffect
        if (!playerReady) return@LaunchedEffect
        if (active) {
            if (!player.isPlaying) {
                val authUrl = withCredentials(url, username, password)
                val media = Media(lib, Uri.parse(authUrl))
                if (rotate180) {
                    // Rotate the decoded video itself (not just the Android
                    // view) so captured frames and overlays stay aligned too.
                    media.addOption(":video-filter=transform")
                    media.addOption(":transform-type=180")
                }
                // The camera's H.264 timestamps are irregular (frames arrive in
                // bursts). Qualcomm's MediaCodec path drops roughly half of them
                // as "late"; software decoding at 640x368 is cheap and keeps the
                // picture continuous.
                media.setHWDecoderEnabled(false, false)
                player.media = media
                media.release()
                player.play()
                videoLayout?.let { layout -> layout.post { forceVideoFill(layout) } }
            }
        } else if (player.isPlaying) {
            runCatching { player.stop() }
        }
    }

    LaunchedEffect(playerReady, active, url) {
        if (!playerReady || !active) return@LaunchedEffect
        // Report the real video size once the decoder has a track. Keep polling
        // until it appears: some dash cams take longer than a few seconds to
        // expose the track, and a fixed short retry left the preview without a
        // size (which used to keep a loading overlay on screen forever).
        while (isActive) {
            val track = playerRef[0]?.currentVideoTrack
            val width = track?.width ?: 0
            val height = track?.height ?: 0
            if (width > 0 && height > 0) {
                Log.i(TAG, "video size=${width}x$height")
                currentOnVideoSize(width, height)
                videoLayout?.let { layout -> layout.post { forceVideoFill(layout) } }
                return@LaunchedEffect
            }
            delay(250)
        }
    }

    LaunchedEffect(playerReady, active, url) {
        if (!playerReady || !active) return@LaunchedEffect
        while (isActive) {
            delay(FRAME_INTERVAL_MS)
            val player = playerRef[0] ?: continue
            val layout = videoLayout ?: continue
            if (!player.isPlaying) continue
            // TextureView.getBitmap must run on the UI thread. The TextureView
            // is laid out with the video's own aspect ratio, so the captured
            // frame has no letterbox bars.
            val bitmap = withContext(Dispatchers.Main) {
                val textureView = findTextureView(layout) ?: return@withContext null
                captureTexture(textureView)
            } ?: continue
            onFrame(bitmap)
        }
    }
}

private fun captureTexture(textureView: TextureView): Bitmap? {
    if (!textureView.isAvailable) return null
    val viewWidth = textureView.width
    val viewHeight = textureView.height
    if (viewWidth <= 0 || viewHeight <= 0) return null
    val targetWidth = viewWidth.coerceAtMost(MAX_CAPTURE_WIDTH)
    val targetHeight = (viewHeight.toFloat() * targetWidth / viewWidth)
        .roundToInt()
        .coerceAtLeast(1)
    return try {
        textureView.getBitmap(targetWidth, targetHeight)
    } catch (_: Throwable) {
        null
    }
}

private fun findTextureView(view: View): TextureView? {
    if (view is TextureView) return view
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) {
            findTextureView(view.getChildAt(index))?.let { return it }
        }
    }
    return null
}

/**
 * LibVLC re-lays out its internal SurfaceView to the decoded video size (for
 * example 640x368) after playback starts, which makes a full-width preview
 * shrink to a small rectangle. The Compose container is already sized to the
 * chosen fit/fill aspect, so force every LibVLC child back to MATCH_PARENT.
 */
private fun forceVideoFill(parent: ViewGroup) {
    for (index in 0 until parent.childCount) {
        val child = parent.getChildAt(index)
        val params = child.layoutParams ?: continue
        if (params.width != ViewGroup.LayoutParams.MATCH_PARENT ||
            params.height != ViewGroup.LayoutParams.MATCH_PARENT
        ) {
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
            params.height = ViewGroup.LayoutParams.MATCH_PARENT
            child.layoutParams = params
        }
        if (child is ViewGroup) forceVideoFill(child)
    }
}

private fun withCredentials(url: String, username: String?, password: String?): String {
    if (username.isNullOrBlank() || !url.startsWith("rtsp://", true)) return url
    if (url.substringAfter("rtsp://").contains('@')) return url
    val user = Uri.encode(username)
    val pass = Uri.encode(password ?: "")
    return url.replaceFirst("rtsp://", "rtsp://$user:$pass@", ignoreCase = true)
}

private const val TAG = "RtspPreview"
private const val FRAME_INTERVAL_MS = 180L
private const val MAX_CAPTURE_WIDTH = 960

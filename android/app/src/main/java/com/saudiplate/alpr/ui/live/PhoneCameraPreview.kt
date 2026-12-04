package com.saudiplate.alpr.ui.live

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * CameraX preview + RGBA analysis. Exactly one frame is handed to [onFrame]
 * at a time; the analyzer waits for the callback's owner to release the gate.
 */
@Composable
fun PhoneCameraPreview(
    modifier: Modifier = Modifier,
    active: Boolean,
    useFrontCamera: Boolean,
    torchEnabled: Boolean,
    analysisWidth: Int,
    frameSkip: Int,
    displayRotation: Int,
    onFrame: (Bitmap, () -> Unit) -> Unit,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnFrame by rememberUpdatedState(onFrame)
    val currentOnError by rememberUpdatedState(onError)
    val currentActive by rememberUpdatedState(active)
    val currentSkip by rememberUpdatedState(frameSkip.coerceIn(1, 6))
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val gate = remember { AtomicBoolean(false) }
    val counter = remember { AtomicInteger(0) }

    DisposableEffect(useFrontCamera, analysisWidth, displayRotation) {
        var disposed = false
        val executor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed) return@addListener
            try {
                val provider = future.get()
                // Keep preview and analysis on the same 16:9 aspect ratio so
                // the center-crop overlay mapping is exact.
                val preview = Preview.Builder()
                    .setTargetAspectRatio(AspectRatio.RATIO_16_9)
                    .setTargetRotation(displayRotation)
                    .build()
                    .also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setTargetRotation(displayRotation)
                    .setTargetResolution(
                        Size(
                            analysisWidth.coerceIn(640, 1920),
                            (analysisWidth.coerceIn(640, 1920) * 9 / 16),
                        ),
                    )
                    .build()
                analysis.setAnalyzer(executor) { proxy ->
                    try {
                        if (!currentActive) return@setAnalyzer
                        val skip = currentSkip
                        if (skip > 1 && counter.incrementAndGet() % skip != 0) return@setAnalyzer
                        if (!gate.compareAndSet(false, true)) return@setAnalyzer
                        var bitmap: Bitmap? = null
                        var rotated: Bitmap? = null
                        try {
                            bitmap = proxy.toBitmap()
                            val degrees = proxy.imageInfo.rotationDegrees
                            rotated = if (degrees != 0) {
                                val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
                                Bitmap.createBitmap(
                                    bitmap,
                                    0,
                                    0,
                                    bitmap.width,
                                    bitmap.height,
                                    matrix,
                                    true,
                                )
                            } else {
                                bitmap
                            }
                            if (rotated !== bitmap) bitmap.recycle()
                            bitmap = null
                            val handed = rotated
                            rotated = null
                            currentOnFrame(handed) { gate.set(false) }
                        } catch (error: Throwable) {
                            currentOnError(error.message ?: "تعذر معالجة إطار الكاميرا")
                            rotated?.recycle()
                            bitmap?.recycle()
                            gate.set(false)
                        }
                    } finally {
                        proxy.close()
                    }
                }
                val selector = if (useFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                provider.unbindAll()
                camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            } catch (error: Throwable) {
                currentOnError(
                    when {
                        error.message?.contains("in use", true) == true -> "الكاميرا مستخدمة من تطبيق آخر"
                        else -> error.message ?: "تعذر تشغيل الكاميرا"
                    },
                )
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            disposed = true
            gate.set(false)
            try {
                camera?.cameraControl?.enableTorch(false)
            } catch (_: Throwable) {
            }
            try {
                if (future.isDone) future.get().unbindAll()
            } catch (_: Throwable) {
            }
            executor.shutdown()
            camera = null
        }
    }

    LaunchedEffect(torchEnabled, camera) {
        try {
            camera?.cameraControl?.enableTorch(torchEnabled)
        } catch (_: Throwable) {
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

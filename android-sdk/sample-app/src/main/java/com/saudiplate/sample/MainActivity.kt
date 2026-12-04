package com.saudiplate.sample

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.saudiplate.sdk.PlateResult
import com.saudiplate.sdk.ReadOptions
import com.saudiplate.sdk.SaudiPlateEngine
import com.saudiplate.sample.databinding.ActivityMainBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Functional demo: gallery image (with EXIF-aware SDK decoding), a system camera
 * capture, and a CameraX live analyzer. The live path uses one latest frame at
 * a time, processes every third frame, and never queues frames. It does not
 * report an FPS number because frame timing depends on the device and the
 * detector's actual workload.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var engine: SaudiPlateEngine
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val analysisScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val processing = AtomicBoolean(false)
    private var frameCounter = 0
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null

    @Volatile
    private var live = false
    private var pendingCapture = false
    private var previewBitmap: Bitmap? = null

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) analyzeUri(uri)
    }

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            startLive()
        } else {
            pendingCapture = false
            Toast.makeText(this, R.string.camera_permission_needed, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        engine = SaudiPlateEngine(applicationContext)

        binding.pickButton.setOnClickListener {
            stopLive()
            pickImage.launch("image/*")
        }
        binding.captureButton.setOnClickListener {
            takeCameraPhoto()
        }
        binding.liveButton.setOnClickListener {
            if (live) stopLive() else ensureCameraPermission()
        }
    }

    private fun ensureCameraPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startLive()
        } else {
            requestCamera.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startLive() {
        if (live) return
        live = true
        frameCounter = 0
        binding.imageView.visibility = android.view.View.GONE
        binding.previewView.visibility = android.view.View.VISIBLE
        binding.liveButton.setText(R.string.stop_live)
        binding.resultText.setText(R.string.processing)

        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (!live) return@addListener
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(binding.previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(analysisExecutor) { proxy -> analyzeFrame(proxy) }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                imageCapture = capture
                provider.unbindAll()
                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis,
                    capture,
                )
                if (pendingCapture) {
                    pendingCapture = false
                    takeCameraPhoto()
                }
            } catch (error: Throwable) {
                pendingCapture = false
                stopLive()
                binding.resultText.text = getString(
                    R.string.camera_error,
                    error.message ?: error.javaClass.simpleName,
                )
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takeCameraPhoto() {
        if (!live || imageCapture == null) {
            pendingCapture = true
            ensureCameraPermission()
            return
        }
        val file = File(cacheDir, "capture_${System.currentTimeMillis()}.jpg")
        val output = ImageCapture.OutputFileOptions.Builder(file).build()
        imageCapture?.takePicture(
            output,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    stopLive()
                    lifecycleScope.launch {
                        try {
                            decodePreview(Uri.fromFile(file))?.let { showPreview(it) }
                            val results = engine.readFile(Uri.fromFile(file))
                            showResults(results)
                        } finally {
                            file.delete()
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    file.delete()
                    binding.resultText.text = getString(
                        R.string.camera_error,
                        exception.message ?: exception.javaClass.simpleName,
                    )
                }
            },
        )
    }

    private fun stopLive() {
        live = false
        frameCounter = 0
        imageCapture = null
        pendingCapture = false
        // Do not clear `processing` here: a frame may still be in flight.
        // It clears itself in the analyzer's finally block, preventing overlap.
        cameraProvider?.unbindAll()
        cameraProvider = null
        binding.previewView.visibility = android.view.View.GONE
        binding.liveButton.setText(R.string.start_live)
    }

    private fun analyzeFrame(proxy: ImageProxy) {
        try {
            if (!live || processing.get()) return
            frameCounter++
            if (frameCounter % 3 != 0) return
            if (!processing.compareAndSet(false, true)) return

            val bitmap = try {
                proxyToBitmap(proxy)
            } catch (_: Throwable) {
                null
            }
            if (bitmap == null) {
                processing.set(false)
                return
            }
            analysisScope.launch {
                try {
                    val results = engine.read(bitmap, ReadOptions())
                    withContext(Dispatchers.Main) {
                        if (live) showResults(results)
                    }
                } finally {
                    bitmap.recycle()
                    processing.set(false)
                }
            }
        } finally {
            proxy.close()
        }
    }

    /**
     * Convert the RGBA_8888 CameraX plane to an ARGB bitmap and apply the
     * rotation reported by CameraX. Reading bytes with absolute indices avoids
     * mutating the proxy's ByteBuffer position.
     */
    private fun proxyToBitmap(proxy: ImageProxy): Bitmap? {
        val plane = proxy.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val width = proxy.width
        val height = proxy.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (width <= 0 || height <= 0 || pixelStride < 4) return null
        val pixels = IntArray(width * height)
        val base = buffer.position()
        for (y in 0 until height) {
            val row = base + y * rowStride
            for (x in 0 until width) {
                val index = row + x * pixelStride
                if (index + 3 >= buffer.limit()) continue
                val r = buffer.get(index).toInt() and 0xFF
                val g = buffer.get(index + 1).toInt() and 0xFF
                val b = buffer.get(index + 2).toInt() and 0xFF
                pixels[y * width + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        var bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        val rotation = proxy.imageInfo.rotationDegrees
        if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, width, height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            bitmap = rotated
        }
        return bitmap
    }

    private fun analyzeUri(uri: Uri) {
        binding.imageView.visibility = android.view.View.VISIBLE
        binding.previewView.visibility = android.view.View.GONE
        binding.resultText.setText(R.string.processing)
        lifecycleScope.launch {
            decodePreview(uri)?.let { showPreview(it) }
            val results = engine.readFile(uri)
            showResults(results)
        }
    }

    private fun analyzeBitmap(bitmap: Bitmap) {
        binding.resultText.setText(R.string.processing)
        lifecycleScope.launch {
            val results = engine.read(bitmap)
            showResults(results)
        }
    }

    private suspend fun decodePreview(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val orientation = contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return@withContext null
            applyExifOrientation(decoded, orientation)
        } catch (_: Throwable) {
            null
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return try {
            val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (transformed !== bitmap) bitmap.recycle()
            transformed
        } catch (_: Throwable) {
            bitmap
        }
    }

    private fun showPreview(bitmap: Bitmap) {
        val old = previewBitmap
        previewBitmap = bitmap
        binding.imageView.setImageBitmap(bitmap)
        binding.imageView.visibility = android.view.View.VISIBLE
        binding.previewView.visibility = android.view.View.GONE
        if (old != null && old !== bitmap && !old.isRecycled) old.recycle()
    }

    private fun showResults(results: List<PlateResult>) {
        if (results.isEmpty()) {
            val error = engine.lastError
            binding.resultText.text = if (error.isNullOrBlank()) {
                getString(R.string.no_plate)
            } else {
                getString(R.string.no_plate) + "\n\n" + error
            }
            return
        }
        binding.resultText.text = results.joinToString("\n\n") { result ->
            val state = if (result.valid) "valid / صحيحة" else "invalid / غير صحيحة: ${result.reason}"
            "${result.latin}\n${result.arabic}\n" +
                String.format(Locale.US, "confidence %.3f", result.confidence) +
                "  |  $state"
        }
    }

    override fun onPause() {
        if (live) stopLive()
        super.onPause()
    }

    override fun onDestroy() {
        live = false
        cameraProvider?.unbindAll()
        cameraProvider = null
        analysisScope.cancel()
        analysisExecutor.shutdown()
        engine.close()
        previewBitmap?.let { if (!it.isRecycled) it.recycle() }
        previewBitmap = null
        super.onDestroy()
    }

}

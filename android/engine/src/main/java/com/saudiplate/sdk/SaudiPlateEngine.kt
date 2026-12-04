package com.saudiplate.sdk

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-device Saudi license-plate reader.
 *
 * The engine uses ONNX Runtime Android and pure Kotlin image processing. It
 * does not use Python, Termux, an external executable, a server, or an HTTP
 * API. Models are read from assets or files as byte arrays, so the caller does
 * not need to know how Android exposes asset paths.
 *
 * ```kotlin
 * val engine = SaudiPlateEngine(context)
 * val results = engine.read(bitmap)
 * engine.close()
 * ```
 *
 * Calls are serialized internally because one ONNX session is not re-entrant.
 * [read] and [readFile] run on [Dispatchers.Default] and never block the UI
 * thread; [readFile] decodes on [Dispatchers.IO].
 *
 * @param context application context; the SDK stores only the application context.
 * @param model [Model.PRODUCTION] by default.
 * @param source model location. The default reads `models/production` from assets.
 */
class SaudiPlateEngine @JvmOverloads constructor(
    context: Context,
    private val model: Model = Model.PRODUCTION,
    private val source: ModelSource = ModelSource.Assets(),
    private val config: EngineConfig = EngineConfig(),
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()

    @Volatile
    private var closed = false

    @Volatile
    private var lastErrorValue: String? = null

    @Volatile
    private var lastTimingsValue: Timings? = null

    /** Timings for the most recent [readDetailed] call. */
    val lastTimings: Timings? get() = lastTimingsValue

    private var env: OrtEnvironment? = null
    private var plateSession: OrtSession? = null
    private var charSession: OrtSession? = null
    private var plateDetector: YoloDetector? = null
    private var charDetector: YoloDetector? = null
    private var charReader: CharReader? = null
    private var currentThreads: Int? = null
    private var currentProvider: ExecutionProvider? = null

    /**
     * The last initialization or inference error, or `null` after a clean
     * operation. Errors are reported instead of thrown so camera pipelines do
     * not crash when a frame is malformed or a model is missing.
     */
    val lastError: String? get() = lastErrorValue

    /** `true` after [close] has been called. */
    val isClosed: Boolean get() = closed

    /**
     * Read all detectable Saudi plates in [bitmap].
     *
     * The caller owns [bitmap]; the SDK never recycles it. A malformed image,
     * missing model, closed engine, or inference failure returns an empty list
     * and records [lastError] rather than throwing.
     *
     * @param bitmap source image, typically a camera frame or gallery image.
     * @param options per-call thresholds and limits.
     * @return results sorted by validity and confidence, possibly empty.
     */
    suspend fun read(
        bitmap: Bitmap,
        options: ReadOptions = ReadOptions(),
    ): List<PlateResult> {
        if (closed) {
            lastErrorValue = "engine is closed"
            return emptyList()
        }
        return withContext(Dispatchers.Default) {
            if (closed) return@withContext emptyList()
            mutex.withLock {
                try {
                    if (closed) return@withLock emptyList()
                    ensureSessions(options)
                    val image = ImageUtils.fromBitmap(bitmap) ?: run {
                        lastErrorValue = "bitmap is empty, recycled, or unreadable"
                        return@withLock emptyList()
                    }
                    val plate = plateDetector ?: return@withLock emptyList()
                    val chars = charReader ?: return@withLock emptyList()
                    plate.conf = options.plateConf.coerceIn(0f, 1f)
                    plate.iou = options.iou.coerceIn(0f, 1f)
                    plate.imgsz = options.imgsz.coerceAtLeast(32)
                    val charDetector = charsDetector()
                    charDetector.conf = options.charConf.coerceIn(0f, 1f)
                    charDetector.iou = options.iou.coerceIn(0f, 1f)
                    charDetector.imgsz = options.imgsz.coerceAtLeast(32)
                    lastErrorValue = null
                    chars.readImage(image, plate, options)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    lastErrorValue = error.message ?: error.javaClass.simpleName
                    emptyList()
                }
            }
        }
    }

    /**
     * Decode [uri], apply EXIF orientation, and read all detectable plates.
     *
     * The decoded bitmap is recycled after inference. Callers never receive a
     * Bitmap, so there is no ownership ambiguity.
     *
     * @param uri content URI, `file://` URI, or document URI.
     * @param options per-call thresholds and limits.
     * @return results sorted by validity and confidence, possibly empty.
     */
    suspend fun readFile(
        uri: Uri,
        options: ReadOptions = ReadOptions(),
    ): List<PlateResult> {
        if (closed) {
            lastErrorValue = "engine is closed"
            return emptyList()
        }
        val bitmap = withContext(Dispatchers.IO) {
            try {
                ImageUtils.decodeOrientedBitmap(appContext, uri)
            } catch (error: Throwable) {
                lastErrorValue = "could not decode image: ${error.message ?: "unknown error"}"
                null
            }
        } ?: return emptyList()
        return try {
            read(bitmap, options)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    /**
     * Detailed variant of [read] that also returns the plate box, a crop, and
     * character boxes. The caller owns and must recycle every non-null
     * [PlateDetection.crop].
     */
    suspend fun readDetailed(
        bitmap: Bitmap,
        options: ReadOptions = ReadOptions(),
    ): List<PlateDetection> {
        if (closed) {
            lastErrorValue = "engine is closed"
            return emptyList()
        }
        return withContext(Dispatchers.Default) {
            if (closed) return@withContext emptyList()
            mutex.withLock {
                try {
                    if (closed) return@withLock emptyList()
                    ensureSessions(options)
                    val image = ImageUtils.fromBitmap(bitmap) ?: run {
                        lastErrorValue = "bitmap is empty, recycled, or unreadable"
                        return@withLock emptyList()
                    }
                    val plate = plateDetector ?: return@withLock emptyList()
                    val chars = charReader ?: return@withLock emptyList()
                    plate.conf = options.plateConf.coerceIn(0f, 1f)
                    plate.iou = options.iou.coerceIn(0f, 1f)
                    plate.imgsz = options.imgsz.coerceAtLeast(32)
                    val charDetector = charsDetector()
                    charDetector.conf = options.charConf.coerceIn(0f, 1f)
                    charDetector.iou = options.iou.coerceIn(0f, 1f)
                    charDetector.imgsz = options.imgsz.coerceAtLeast(32)
                    lastErrorValue = null
                    val details = chars.readImageDetailed(image, plate, options)
                    lastTimingsValue = details.firstOrNull()?.timings
                    details
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    lastErrorValue = error.message ?: error.javaClass.simpleName
                    emptyList()
                }
            }
        }
    }

    /**
     * Create the ONNX sessions and run one blank inference so the first real
     * camera frame does not pay the initialization cost.
     */
    suspend fun warmUp(options: ReadOptions = ReadOptions()) {
        if (closed) return
        withContext(Dispatchers.Default) {
            mutex.withLock {
                try {
                    ensureSessions(options)
                    val blank = RgbImage(64, 64, IntArray(64 * 64) { 0x727272 })
                    plateDetector?.detect(blank)
                    lastErrorValue = null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    lastErrorValue = error.message ?: error.javaClass.simpleName
                }
            }
        }
    }

    /**
     * Release both ORT sessions and native session options.
     *
     * Calling this more than once is safe. A read after close returns an empty
     * list. The ONNX Runtime Java `OrtEnvironment` is a process-wide singleton
     * in 1.20; [OrtEnvironment.close] is called for API compatibility and is a
     * no-op in that version.
     */
    @Synchronized
    fun close() {
        if (closed) return
        // Wait for an in-flight read to leave the mutex before closing native
        // sessions. Without this, changing the model in Settings could tear
        // down a session that was still executing on the inference thread.
        runBlocking {
            mutex.withLock {
                if (closed) return@withLock
                closed = true
                closeSessions()
                try {
                    env?.close()
                } catch (_: Throwable) {
                    // The environment is shared and its close is a no-op in ORT 1.20.
                }
                env = null
            }
        }
    }

    private fun charsDetector(): YoloDetector {
        // The CharReader holds the same detector instance; this accessor keeps
        // the session ownership in one place.
        return charDetector ?: error("character detector is not initialized")
    }

    private fun ensureSessions(options: ReadOptions) {
        val requestedThreads = if (options.threads > 0) options.threads else config.threads
            .coerceAtLeast(0)
        if (plateSession != null && charSession != null &&
            currentThreads == requestedThreads && currentProvider == config.provider
        ) {
            return
        }
        closeSessions()
        val bundle = loadBundle()
        val environment = OrtEnvironment.getEnvironment()
        val sessionOptions = OrtSession.SessionOptions()
        try {
            if (requestedThreads > 0) sessionOptions.setIntraOpNumThreads(requestedThreads)
            sessionOptions.setInterOpNumThreads(1)
            sessionOptions.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            var provider = config.provider
            if (provider != ExecutionProvider.CPU) {
                try {
                    when (provider) {
                        ExecutionProvider.NNAPI -> sessionOptions.addNnapi()
                        ExecutionProvider.CPU -> Unit
                    }
                } catch (_: Throwable) {
                    // Quantized models and some devices cannot use NNAPI. Fall
                    // back to CPU rather than failing every frame.
                    provider = ExecutionProvider.CPU
                }
            }
            sessionOptions.addCPU(true)

            val plate = environment.createSession(bundle.plateModel, sessionOptions)
            var chars: OrtSession? = null
            try {
                val createdChars = environment.createSession(bundle.charModel, sessionOptions)
                chars = createdChars
                env = environment
                plateSession = plate
                charSession = createdChars
                plateDetector = YoloDetector(
                    env = environment,
                    session = plate,
                    classNames = bundle.plateClasses,
                    imgsz = options.imgsz.coerceAtLeast(32),
                    conf = options.plateConf,
                    iou = options.iou,
                    maxDet = 20,
                    agnosticNms = true,
                )
                charDetector = YoloDetector(
                    env = environment,
                    session = createdChars,
                    classNames = bundle.charClasses,
                    imgsz = options.imgsz.coerceAtLeast(32),
                    conf = options.charConf,
                    iou = options.iou,
                    maxDet = 30,
                    agnosticNms = false,
                )
                charReader = CharReader(charDetector!!)
                currentThreads = requestedThreads
                currentProvider = provider
            } catch (error: Throwable) {
                chars?.close()
                plate.close()
                throw error
            }
        } finally {
            sessionOptions.close()
        }
    }

    private fun closeSessions() {
        try {
            plateSession?.close()
        } catch (_: Throwable) {
        }
        try {
            charSession?.close()
        } catch (_: Throwable) {
        }
        plateSession = null
        charSession = null
        plateDetector = null
        charDetector = null
        charReader = null
        currentThreads = null
        currentProvider = null
    }

    private data class Bundle(
        val plateModel: ByteArray,
        val charModel: ByteArray,
        val plateClasses: List<String>,
        val charClasses: List<String>,
    )

    private fun loadBundle(): Bundle {
        val dir = when (model) {
            Model.PRODUCTION -> when (source) {
                is ModelSource.Assets -> source.productionDir
                is ModelSource.File -> source.productionDir.absolutePath
            }
            Model.ACCURACY -> when (source) {
                is ModelSource.Assets -> source.accuracyDir
                is ModelSource.File -> source.accuracyDir?.absolutePath
                    ?: throw IllegalStateException("accuracyDir is required for Model.ACCURACY")
            }
        }
        val plateClasses = readClassFile(dir, "plate_classes.txt")
        val charClasses = readClassFile(dir, "char_classes.txt")
        if (plateClasses != listOf("license_plate")) {
            throw IllegalStateException("plate_classes.txt must contain exactly license_plate")
        }
        if (charClasses != ArabicMapper.LATIN_CLASSES) {
            throw IllegalStateException(
                "char_classes.txt must contain the 27 Saudi classes in canonical order",
            )
        }
        return Bundle(
            plateModel = readBytes(dir, "plate_det.onnx"),
            charModel = readBytes(dir, "char_det.onnx"),
            plateClasses = plateClasses,
            charClasses = charClasses,
        )
    }

    private fun readBytes(dir: String, name: String): ByteArray {
        return when (source) {
            is ModelSource.Assets -> appContext.assets.open("$dir/$name").use { it.readBytes() }
            is ModelSource.File -> File(dir, name).readBytes()
        }
    }

    private fun readClassFile(dir: String, name: String): List<String> {
        val text = when (val current = source) {
            is ModelSource.Assets -> appContext.assets.open("$dir/$name")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            is ModelSource.File -> {
                val base = if (model == Model.PRODUCTION) current.productionDir
                else current.accuracyDir ?: error("accuracyDir is required")
                File(base, name).readText(Charsets.UTF_8)
            }
        }
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()
    }
}

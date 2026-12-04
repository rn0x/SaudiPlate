package com.saudiplate.alpr.ui.camera

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saudiplate.alpr.camera.CameraNetwork
import com.saudiplate.alpr.camera.ExternalStream
import com.saudiplate.alpr.camera.StreamEvent
import com.saudiplate.alpr.data.local.CameraSourceEntity
import com.saudiplate.alpr.data.local.SourceKind
import com.saudiplate.alpr.data.location.LocationProvider
import com.saudiplate.alpr.data.repo.CameraRepository
import com.saudiplate.alpr.data.repo.SightingRepository
import com.saudiplate.alpr.data.settings.AppSettings
import com.saudiplate.alpr.data.settings.SettingsRepository
import com.saudiplate.alpr.domain.PlateTracker
import com.saudiplate.alpr.engine.EngineManager
import com.saudiplate.alpr.ui.live.OverlayPlate
import com.saudiplate.alpr.ui.live.RecentSave
import com.saudiplate.sdk.ReadOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import kotlin.math.roundToInt

data class ExternalUiState(
    val source: CameraSourceEntity? = null,
    val running: Boolean = false,
    val rtsp: Boolean = false,
    val password: String? = null,
    val status: String = "جارٍ التحميل…",
    val error: String? = null,
    val frame: Bitmap? = null,
    val detections: List<OverlayPlate> = emptyList(),
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val fps: Float = 0f,
    val latencyMs: Long = 0,
    val savedCount: Int = 0,
    val recent: List<RecentSave> = emptyList(),
    val alertPlate: String? = null,
    val alertArabic: String? = null,
    val droppedFrames: Int = 0,
)

@HiltViewModel
class ExternalViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val cameraRepository: CameraRepository,
    private val engineManager: EngineManager,
    private val settingsRepository: SettingsRepository,
    private val sightingRepository: SightingRepository,
    private val locationProvider: LocationProvider,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val sourceId: Long = when (val raw = savedStateHandle.get<Any?>("cameraId")) {
        is Long -> raw
        is Int -> raw.toLong()
        is String -> raw.toLongOrNull() ?: 0L
        else -> 0L
    }
    private val _state = MutableStateFlow(ExternalUiState())
    val state: StateFlow<ExternalUiState> = _state.asStateFlow()

    private var settings = AppSettings()
    private var password: String? = null
    private var channel: Channel<Bitmap>? = null
    private var readerJob: Job? = null
    private var processorJob: Job? = null
    private var displayFrame: Bitmap? = null
    private var emaLatency = 0f
    private val tracker = PlateTracker()
    private val saveAttempts = mutableMapOf<Long, Long>()
    private var started = false
    private var frameIndex = 0
    // Invalidates any in-flight inference after stop/restart so it cannot
    // publish a frame or save a sighting into a dead session.
    private var generation = 0

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings = it }
        }
        viewModelScope.launch { loadSource() }
    }

    private suspend fun loadSource() {
        val source = cameraRepository.get(sourceId)
        if (source == null) {
            _state.update { it.copy(error = "الكاميرا غير موجودة", status = "خطأ") }
            return
        }
        password = cameraRepository.passwordFor(source)
        val kind = resolvedKind(source)
        val rtsp = kind == SourceKind.RTSP
        _state.update {
            it.copy(
                source = source,
                rtsp = rtsp,
                password = password,
                status = "جاهز",
            )
        }
        startStreaming()
    }

    fun restart() {
        stopStreaming()
        started = false
        _state.update { it.copy(error = null) }
        viewModelScope.launch { loadSource() }
    }

    fun toggleRunning() {
        if (_state.value.running) stopStreaming() else startStreaming()
    }

    /** Called when the camera screen becomes visible; safe to call repeatedly. */
    fun onScreenStart() {
        val current = _state.value
        if (!started && current.source != null) startStreaming()
    }

    private fun startStreaming() {
        if (started) return
        val source = _state.value.source ?: return
        val url = source.url ?: return
        started = true
        val kind = resolvedKind(source)
        // Capacity is small but overflow is SUSPEND, so trySend fails instead
        // of silently dropping (and leaking) an owned bitmap.
        val newChannel = Channel<Bitmap>(capacity = 2)
        channel = newChannel
        val session = ++generation
        frameIndex = 0
        _state.update { it.copy(running = true, status = "جارٍ الاتصال…", error = null) }

        if (kind != SourceKind.RTSP) {
            readerJob = viewModelScope.launch(Dispatchers.IO) {
                // Bind HTTP reads to the camera's Wi-Fi network as well; the
                // phone usually keeps the internet network as its default route.
                val client = CameraNetwork.client(context, url)
                val flow = if (kind == SourceKind.SNAPSHOT) {
                    ExternalStream.snapshots(
                        url = url,
                        username = source.username,
                        password = password,
                        client = client,
                    )
                } else {
                    ExternalStream.mjpeg(
                        url = url,
                        username = source.username,
                        password = password,
                        client = client,
                    )
                }
                try {
                    flow.collect { event ->
                        when (event) {
                            is StreamEvent.Frame -> {
                                val sent = newChannel.trySend(event.bitmap)
                                if (sent.isFailure) {
                                    event.bitmap.recycle()
                                    _state.update { it.copy(droppedFrames = it.droppedFrames + 1) }
                                } else {
                                    _state.update { it.copy(status = "متصل · ${kind.name}") }
                                }
                            }
                            is StreamEvent.Failure -> {
                                _state.update { it.copy(status = "إعادة الاتصال…", error = event.message) }
                            }
                            StreamEvent.Ended -> {
                                _state.update { it.copy(status = "انتهى البث") }
                            }
                        }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    _state.update { it.copy(error = error.message) }
                }
            }
        }

        processorJob = viewModelScope.launch(Dispatchers.Default) {
            val currentChannel = newChannel
            try {
                for (bitmap in currentChannel) {
                    if (!_state.value.running || session != generation) {
                        bitmap.recycle()
                        continue
                    }
                    frameIndex++
                    val skip = settings.frameSkip.coerceIn(1, 6)
                    if (skip > 1 && frameIndex % skip != 0) {
                        bitmap.recycle()
                        _state.update { it.copy(droppedFrames = it.droppedFrames + 1) }
                        continue
                    }
                    processFrame(bitmap, source, session)
                }
            } finally {
                while (true) {
                    val leftover = currentChannel.tryReceive().getOrNull() ?: break
                    leftover.recycle()
                }
            }
        }
    }

    /** Called by the LibVLC preview when it starts playing. */
    fun onRtspReady() {
        if (_state.value.running) {
            _state.update { it.copy(status = "متصل · RTSP", error = null) }
        }
    }

    fun onRtspError(message: String?) {
        _state.update {
            it.copy(status = "إعادة الاتصال…", error = message ?: "تعذر تشغيل بث RTSP")
        }
    }

    /**
     * Called by the LibVLC preview with a cropped video frame. Ownership of the
     * bitmap transfers to the processor, which recycles it after inference.
     */
    fun onRtspFrame(bitmap: Bitmap) {
        val current = _state.value
        val currentChannel = channel
        if (!current.running || currentChannel == null) {
            bitmap.recycle()
            return
        }
        val sent = currentChannel.trySend(bitmap)
        if (sent.isFailure) {
            bitmap.recycle()
            _state.update { it.copy(droppedFrames = it.droppedFrames + 1) }
        } else if (current.status != "متصل · RTSP") {
            _state.update { it.copy(status = "متصل · RTSP", error = null) }
        }
    }

    private suspend fun processFrame(bitmap: Bitmap, source: CameraSourceEntity, session: Int) {
        val start = android.os.SystemClock.elapsedRealtime()
        try {
            val engine = engineManager.get(settings)
            val details = engine.readDetailed(
                bitmap,
                ReadOptions(
                    maxPlates = 4,
                    plateConf = settings.plateConfidence,
                    charConf = settings.charConfidence,
                    retryRotations = false,
                    fastMode = true,
                    threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
                ),
            )
            if (session != generation || !_state.value.running) {
                bitmap.recycle()
                return
            }
            val tracked = tracker.update(details, bitmap.width, bitmap.height)
            val now = System.currentTimeMillis()
            val ids = tracked.map { it.trackId }.toSet()
            saveAttempts.keys.retainAll(ids)
            for (item in tracked) {
                val detection = item.detection
                val shouldSave = item.stable && item.currentMatchesStable &&
                    detection.result.valid &&
                    detection.result.confidence >= settings.saveMinConfidence &&
                    now - (saveAttempts[item.trackId] ?: 0L) >= 8_000L
                if (!shouldSave) {
                    detection.crop?.recycle()
                    continue
                }
                saveAttempts[item.trackId] = now
                try {
                    val outcome = sightingRepository.record(
                        result = detection.result,
                        fullFrame = bitmap,
                        crop = detection.crop,
                        cameraId = source.id,
                        cameraName = source.name,
                        location = if (settings.gpsEnabled) locationProvider.lastKnown() else null,
                        settings = settings,
                    )
                    if (outcome != null) {
                        _state.update {
                            it.copy(
                                savedCount = it.savedCount + if (outcome.duplicate) 0 else 1,
                                recent = (listOf(
                                    RecentSave(
                                        plateId = outcome.plate.id,
                                        arabic = outcome.plate.displayArabic,
                                        latin = outcome.plate.latin,
                                        timestamp = now,
                                        duplicate = outcome.duplicate,
                                    ),
                                ) + it.recent).take(12),
                                alertPlate = if (outcome.watchMatch != null) outcome.plate.latin else it.alertPlate,
                                alertArabic = if (outcome.watchMatch != null) outcome.plate.arabic else it.alertArabic,
                            )
                        }
                    }
                } catch (error: Throwable) {
                    Timber.e(error, "External sighting save failed")
                } finally {
                    detection.crop?.recycle()
                }
            }

            val overlay = tracked.map {
                OverlayPlate(
                    trackId = it.trackId,
                    box = it.box,
                    arabic = it.result.arabic,
                    latin = it.result.latin,
                    confidence = it.result.confidence,
                    valid = it.result.valid,
                    stable = it.stable,
                    framesSeen = it.framesSeen,
                )
            }
            val elapsed = android.os.SystemClock.elapsedRealtime() - start
            emaLatency = if (emaLatency == 0f) elapsed.toFloat()
            else emaLatency * 0.8f + elapsed * 0.2f

            if (session != generation || !_state.value.running) {
                bitmap.recycle()
                return
            }
            if (_state.value.rtsp) {
                // LibVLC renders the live preview; we only keep the detection
                // geometry and performance numbers from the analysis frame.
                _state.update {
                    it.copy(
                        detections = overlay,
                        frameWidth = bitmap.width,
                        frameHeight = bitmap.height,
                        latencyMs = elapsed,
                        fps = if (emaLatency > 1f) (1000f / emaLatency).roundToInt().toFloat() else 0f,
                        error = null,
                    )
                }
                bitmap.recycle()
            } else {
                // Keep one decoded frame as the display surface. Replacing it
                // recycles the previous frame after Compose has switched over.
                val previous = displayFrame
                displayFrame = bitmap
                _state.update {
                    it.copy(
                        frame = bitmap,
                        detections = overlay,
                        frameWidth = bitmap.width,
                        frameHeight = bitmap.height,
                        latencyMs = elapsed,
                        fps = if (emaLatency > 1f) (1000f / emaLatency).roundToInt().toFloat() else 0f,
                        error = null,
                    )
                }
                // Compose may still be drawing the previous frame during this
                // recomposition, so release it after the next UI frame lands.
                if (previous != null && previous !== bitmap && !previous.isRecycled) {
                    viewModelScope.launch {
                        delay(150)
                        if (!previous.isRecycled) previous.recycle()
                    }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            if (!bitmap.isRecycled) bitmap.recycle()
            throw cancelled
        } catch (error: Throwable) {
            Timber.e(error, "External frame inference failed")
            _state.update { it.copy(error = error.message ?: "فشل التحليل") }
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    fun stopStreaming() {
        started = false
        generation++
        readerJob?.cancel()
        readerJob = null
        processorJob?.cancel()
        processorJob = null
        channel?.close()
        channel = null
        tracker.reset()
        saveAttempts.clear()
        val previous = displayFrame
        displayFrame = null
        // Detach from Compose first, then release the bitmap once the UI has
        // had a chance to switch to the empty state.
        _state.update {
            it.copy(
                running = false,
                status = "متوقف",
                frame = null,
                detections = emptyList(),
                frameWidth = 0,
                frameHeight = 0,
                fps = 0f,
            )
        }
        if (previous != null && !previous.isRecycled) {
            viewModelScope.launch {
                delay(150)
                if (!previous.isRecycled) previous.recycle()
            }
        }
    }

    fun dismissAlert() {
        _state.update { it.copy(alertPlate = null, alertArabic = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun resolvedKind(source: CameraSourceEntity): SourceKind {
        val parsed = runCatching { SourceKind.valueOf(source.kind) }.getOrDefault(SourceKind.AUTO)
        if (parsed != SourceKind.AUTO) return parsed
        return if (source.url?.startsWith("rtsp://", true) == true) SourceKind.RTSP else SourceKind.MJPEG
    }

    override fun onCleared() {
        stopStreaming()
        super.onCleared()
    }
}

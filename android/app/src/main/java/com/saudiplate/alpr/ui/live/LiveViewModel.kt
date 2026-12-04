package com.saudiplate.alpr.ui.live

import android.graphics.Bitmap
import android.graphics.RectF
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saudiplate.alpr.data.location.LocationProvider
import com.saudiplate.alpr.data.repo.PlateRepository
import com.saudiplate.alpr.data.repo.SightingRepository
import com.saudiplate.alpr.data.settings.AppSettings
import com.saudiplate.alpr.data.settings.SettingsRepository
import com.saudiplate.alpr.domain.PlateTracker
import com.saudiplate.alpr.engine.EngineManager
import com.saudiplate.sdk.PlateDetection
import com.saudiplate.sdk.PlateResult
import com.saudiplate.sdk.ReadOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import kotlin.math.roundToInt

data class OverlayPlate(
    val trackId: Long,
    val box: RectF,
    val arabic: String,
    val latin: String,
    val confidence: Float,
    val valid: Boolean,
    val stable: Boolean,
    val framesSeen: Int,
)

data class RecentSave(
    val plateId: Long,
    val arabic: String,
    val latin: String,
    val timestamp: Long,
    val duplicate: Boolean,
)

data class LiveUiState(
    val settings: AppSettings = AppSettings(),
    val analyzing: Boolean = false,
    val engineReady: Boolean = false,
    val detections: List<OverlayPlate> = emptyList(),
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val latencyMs: Long = 0,
    val fps: Float = 0f,
    val savedCount: Int = 0,
    val recent: List<RecentSave> = emptyList(),
    val alertPlate: String? = null,
    val alertArabic: String? = null,
    val lastError: String? = null,
    val frameCount: Int = 0,
    val skippedFrames: Int = 0,
)

@HiltViewModel
class LiveViewModel @Inject constructor(
    private val engineManager: EngineManager,
    private val settingsRepository: SettingsRepository,
    private val sightingRepository: SightingRepository,
    private val plateRepository: PlateRepository,
    private val locationProvider: LocationProvider,
) : ViewModel() {

    private data class Frame(
        val bitmap: Bitmap,
        val onComplete: () -> Unit,
    )

    private val _state = MutableStateFlow(LiveUiState())
    val state: StateFlow<LiveUiState> = _state.asStateFlow()

    // SUSPEND overflow is intentional: trySend must fail when a frame is
    // already queued so the caller can recycle it. DROP_OLDEST would silently
    // discard an owned bitmap and leak it.
    private val channel = Channel<Frame>(capacity = 1)
    private val tracker = PlateTracker()
    private val saveAttempts = mutableMapOf<Long, Long>()
    private var loopStarted = false
    private var settings: AppSettings = AppSettings()
    private var emaLatency = 0f
    private var locationJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { value ->
                settings = value
                _state.update { it.copy(settings = value) }
            }
        }
        // Drop recent cards whose plate was deleted from the Records screen
        // while the Live screen was in the background.
        viewModelScope.launch {
            plateRepository.observePlateIds().collect { ids ->
                val existing = ids.toHashSet()
                _state.update { current ->
                    val filtered = current.recent.filter { it.plateId in existing }
                    if (filtered.size == current.recent.size) {
                        current
                    } else {
                        current.copy(recent = filtered)
                    }
                }
            }
        }
        startLoop()
    }

    fun start() {
        _state.update { it.copy(analyzing = true, lastError = null) }
        viewModelScope.launch {
            try {
                val engine = engineManager.get(settings)
                engine.warmUp(liveReadOptions())
                _state.update { it.copy(engineReady = true, lastError = engine.lastError) }
            } catch (error: Throwable) {
                _state.update { it.copy(lastError = error.message ?: "تعذر تحميل المحرك") }
            }
        }
        startLocationRefresh()
    }

    fun pause() {
        _state.update { it.copy(analyzing = false, detections = emptyList()) }
        tracker.reset()
        saveAttempts.clear()
        locationJob?.cancel()
        locationJob = null
    }

    /**
     * Keep a fresh high-accuracy fix in the location provider cache. Saves use
     * [LocationProvider.lastKnown], which is non-blocking, so this loop is what
     * prevents a stale network fix from being attached to every sighting.
     */
    private fun startLocationRefresh() {
        if (locationJob?.isActive == true) return
        locationJob = viewModelScope.launch {
            while (isActive) {
                if (settings.gpsEnabled && locationProvider.hasPermission()) {
                    locationProvider.current(timeoutMs = 3_500, forceFresh = true)
                }
                delay(15_000)
            }
        }
    }

    fun toggleAnalyzing() {
        if (_state.value.analyzing) pause() else start()
    }

    /**
     * Takes ownership of [bitmap]. The bitmap is always recycled, either
     * immediately when the queue is full or after inference completes.
     */
    fun submitFrame(bitmap: Bitmap, onComplete: () -> Unit = {}) {
        if (!_state.value.analyzing) {
            bitmap.recycle()
            onComplete()
            return
        }
        val frame = Frame(bitmap, onComplete)
        if (channel.trySend(frame).isFailure) {
            bitmap.recycle()
            onComplete()
            _state.update { it.copy(skippedFrames = it.skippedFrames + 1) }
        }
    }

    private fun startLoop() {
        if (loopStarted) return
        loopStarted = true
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            for (frame in channel) {
                var savedCrop: Bitmap? = null
                try {
                    if (!_state.value.analyzing) continue
                    // Frame skipping is performed inside PhoneCameraPreview
                    // before a bitmap is even allocated. Do not skip again here.
                    val start = SystemClock.elapsedRealtime()
                    val engine = engineManager.get(settings)
                    val details = engine.readDetailed(frame.bitmap, liveReadOptions())
                    if (engine.lastError != null) {
                        _state.update { it.copy(lastError = engine.lastError) }
                    }
                    val tracked = tracker.update(
                        detections = details,
                        frameWidth = frame.bitmap.width,
                        frameHeight = frame.bitmap.height,
                    )
                    val now = System.currentTimeMillis()
                    val activeIds = tracked.map { it.trackId }.toSet()
                    saveAttempts.keys.retainAll(activeIds)

                    for (item in tracked) {
                        val detection = item.detection
                        if (item.stable &&
                            item.currentMatchesStable &&
                            detection.result.valid &&
                            detection.result.confidence >= settings.saveMinConfidence
                        ) {
                            val last = saveAttempts[item.trackId] ?: 0L
                            if (now - last >= 8_000L) {
                                saveAttempts[item.trackId] = now
                                savedCrop = detection.crop
                                val location = if (settings.gpsEnabled) {
                                    locationProvider.lastKnown()
                                } else {
                                    null
                                }
                                try {
                                    val outcome = sightingRepository.record(
                                        result = detection.result,
                                        fullFrame = frame.bitmap,
                                        crop = detection.crop,
                                        cameraId = 0L,
                                        cameraName = "كاميرا الهاتف",
                                        location = location,
                                        settings = settings,
                                    )
                                    if (outcome != null && !outcome.duplicate) {
                                        _state.update {
                                            it.copy(
                                                savedCount = it.savedCount + 1,
                                                recent = (
                                                    listOf(
                                                        RecentSave(
                                                            plateId = outcome.plate.id,
                                                            arabic = outcome.plate.displayArabic,
                                                            latin = outcome.plate.latin,
                                                            timestamp = now,
                                                            duplicate = false,
                                                        ),
                                                    ) + it.recent
                                                    ).take(12),
                                                alertPlate = if (outcome.watchMatch != null) outcome.plate.latin else it.alertPlate,
                                                alertArabic = if (outcome.watchMatch != null) outcome.plate.arabic else it.alertArabic,
                                            )
                                        }
                                    } else if (outcome?.duplicate == true) {
                                        _state.update {
                                            it.copy(
                                                recent = (
                                                    listOf(
                                                        RecentSave(
                                                            plateId = outcome.plate.id,
                                                            arabic = outcome.plate.displayArabic,
                                                            latin = outcome.plate.latin,
                                                            timestamp = now,
                                                            duplicate = true,
                                                        ),
                                                    ) + it.recent
                                                    ).take(12),
                                            )
                                        }
                                    }
                                } catch (error: Throwable) {
                                    Timber.e(error, "Could not save sighting")
                                    _state.update { it.copy(lastError = "تعذر حفظ المشاهدة") }
                                } finally {
                                    detection.crop?.recycle()
                                    savedCrop = null
                                }
                            } else {
                                detection.crop?.recycle()
                            }
                        } else {
                            detection.crop?.recycle()
                        }
                    }

                    val elapsed = SystemClock.elapsedRealtime() - start
                    emaLatency = if (emaLatency == 0f) elapsed.toFloat()
                    else emaLatency * 0.8f + elapsed * 0.2f
                    val overlay = tracked.map { item ->
                        OverlayPlate(
                            trackId = item.trackId,
                            box = RectF(item.box),
                            arabic = item.result.arabic,
                            latin = item.result.latin,
                            confidence = item.result.confidence,
                            valid = item.result.valid,
                            stable = item.stable,
                            framesSeen = item.framesSeen,
                        )
                    }
                    _state.update {
                        it.copy(
                            detections = overlay,
                            frameWidth = frame.bitmap.width,
                            frameHeight = frame.bitmap.height,
                            latencyMs = elapsed,
                            fps = if (emaLatency > 1f) (1000f / emaLatency).roundToInt().toFloat() else 0f,
                            frameCount = it.frameCount + 1,
                            lastError = null,
                        )
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    Timber.e(error, "Live inference failed")
                    _state.update { it.copy(lastError = error.message ?: "فشل التحليل") }
                } finally {
                    try {
                        frame.bitmap.recycle()
                    } catch (_: Throwable) {
                    }
                    savedCrop?.let {
                        if (!it.isRecycled) it.recycle()
                    }
                    frame.onComplete()
                }
            }
        }
    }

    private fun liveReadOptions() = ReadOptions(
        // Read a few plates per frame so several cars in the same lane are not
        // reduced to the single best crop.
        maxPlates = 4,
        plateConf = settings.plateConfidence,
        charConf = settings.charConfidence,
        iou = 0.5f,
        imgsz = 640,
        retryRotations = false,
        fastMode = true,
        threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
    )

    fun dismissAlert() {
        _state.update { it.copy(alertPlate = null, alertArabic = null) }
    }

    fun clearError() {
        _state.update { it.copy(lastError = null) }
    }

    override fun onCleared() {
        pause()
        // Release any frame that was queued but never analysed, otherwise its
        // bitmap leaks and the camera analyzer gate stays closed.
        while (true) {
            val frame = channel.tryReceive().getOrNull() ?: break
            if (!frame.bitmap.isRecycled) frame.bitmap.recycle()
            frame.onComplete()
        }
        channel.close()
        super.onCleared()
    }
}

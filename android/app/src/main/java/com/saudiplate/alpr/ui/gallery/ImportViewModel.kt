package com.saudiplate.alpr.ui.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saudiplate.alpr.data.location.LocationProvider
import com.saudiplate.alpr.data.repo.SightingRepository
import com.saudiplate.alpr.data.settings.AppSettings
import com.saudiplate.alpr.data.settings.SettingsRepository
import com.saudiplate.alpr.engine.EngineManager
import com.saudiplate.sdk.PlateDetection
import com.saudiplate.sdk.ReadOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

data class ImportHit(
    val plateId: Long?,
    val arabic: String,
    val latin: String,
    val confidence: Float,
    val valid: Boolean,
    val duplicate: Boolean,
    val frameLabel: String,
)

data class ImportUiState(
    val analyzing: Boolean = false,
    val progress: Float = 0f,
    val status: String = "اختر صورة أو فيديو من المعرض",
    val results: List<ImportHit> = emptyList(),
    val error: String? = null,
)

@HiltViewModel
class ImportViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engineManager: EngineManager,
    private val settingsRepository: SettingsRepository,
    private val sightingRepository: SightingRepository,
    private val locationProvider: LocationProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(ImportUiState())
    val state: StateFlow<ImportUiState> = _state.asStateFlow()

    fun analyze(uri: Uri, isVideo: Boolean) {
        if (_state.value.analyzing) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    analyzing = true,
                    progress = 0f,
                    results = emptyList(),
                    error = null,
                    status = if (isVideo) "جارٍ استخراج إطارات الفيديو…" else "جارٍ تحليل الصورة…",
                )
            }
            try {
                val settings = settingsRepository.settings.first()
                val engine = engineManager.get(settings)
                val location = if (settings.gpsEnabled) locationProvider.lastKnown() else null
                if (isVideo) {
                    analyzeVideo(uri, engine, settings, location)
                } else {
                    analyzeImage(uri, engine, settings, location)
                }
            } catch (error: Throwable) {
                Timber.e(error, "Import analysis failed")
                _state.update {
                    it.copy(
                        analyzing = false,
                        error = error.message ?: "تعذر تحليل الملف",
                        status = "فشل التحليل",
                    )
                }
            }
        }
    }

    private suspend fun analyzeImage(
        uri: Uri,
        engine: com.saudiplate.sdk.SaudiPlateEngine,
        settings: AppSettings,
        location: com.saudiplate.alpr.data.location.LocationInfo?,
    ) {
        val bitmap = decodeImage(uri)
        if (bitmap == null) {
            _state.update {
                it.copy(analyzing = false, error = "تعذر فتح الصورة", status = "ملف غير مدعوم")
            }
            return
        }
        try {
            _state.update { it.copy(progress = 0.15f, status = "جارٍ تحليل الصورة…") }
            val details = engine.readDetailed(bitmap, importOptions(settings))
            saveDetections(details, bitmap, settings, location, "الصورة")
            _state.update {
                it.copy(
                    analyzing = false,
                    progress = 1f,
                    status = if (it.results.isEmpty()) "لم يتم العثور على لوحات" else "اكتمل التحليل",
                )
            }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private suspend fun analyzeVideo(
        uri: Uri,
        engine: com.saudiplate.sdk.SaudiPlateEngine,
        settings: AppSettings,
        location: com.saudiplate.alpr.data.location.LocationInfo?,
    ) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(1_000L)
                ?: 5_000L
            val frameCount = 10
            val interval = durationMs / frameCount
            for (i in 0 until frameCount) {
                val timeUs = (i * interval + interval / 2) * 1_000L
                val frame = retriever.getFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                ) ?: continue
                try {
                    _state.update {
                        it.copy(
                            progress = (i.toFloat() / frameCount).coerceIn(0f, 0.95f),
                            status = "تحليل الإطار ${i + 1} من $frameCount…",
                        )
                    }
                    val details = engine.readDetailed(frame, importOptions(settings))
                    saveDetections(details, frame, settings, location, "إطار ${i + 1}")
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            }
            _state.update {
                it.copy(
                    analyzing = false,
                    progress = 1f,
                    status = if (it.results.isEmpty()) "لم يتم العثور على لوحات" else "اكتمل تحليل الفيديو",
                )
            }
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

    private suspend fun saveDetections(
        details: List<PlateDetection>,
        frame: Bitmap,
        settings: AppSettings,
        location: com.saudiplate.alpr.data.location.LocationInfo?,
        frameLabel: String,
    ) {
        details.forEachIndexed { index, detection ->
            val result = detection.result
            var outcome: SightingRepository.Outcome? = null
            if (result.valid && result.latin.isNotBlank()) {
                try {
                    outcome = sightingRepository.record(
                        result = result,
                        fullFrame = if (index == 0) frame else null,
                        crop = detection.crop,
                        cameraId = null,
                        cameraName = "استيراد $frameLabel",
                        location = location,
                        settings = settings,
                    )
                } catch (error: Throwable) {
                    Timber.e(error, "Could not save imported plate")
                }
            }
            val hit = ImportHit(
                plateId = outcome?.plate?.id,
                arabic = result.arabic.ifBlank { result.latin },
                latin = result.latin,
                confidence = result.confidence,
                valid = result.valid,
                duplicate = outcome?.duplicate == true,
                frameLabel = frameLabel,
            )
            _state.update { it.copy(results = it.results + hit) }
            detection.crop?.let { crop ->
                if (!crop.isRecycled) crop.recycle()
            }
        }
    }

    private fun importOptions(settings: AppSettings) = ReadOptions(
        maxPlates = 12,
        threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
        plateConf = settings.plateConfidence,
        charConf = settings.charConfidence,
        iou = 0.5f,
        imgsz = 640,
        retryRotations = true,
        fastMode = false,
    )

    private suspend fun decodeImage(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            var sample = 1
            while (bounds.outWidth / (sample * 2) > 2_400 ||
                bounds.outHeight / (sample * 2) > 2_400
            ) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun clear() {
        _state.value = ImportUiState()
    }
}

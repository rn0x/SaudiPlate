package com.saudiplate.alpr.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saudiplate.alpr.data.local.PlateEntity
import com.saudiplate.alpr.data.local.SightingEntity
import com.saudiplate.alpr.data.local.WatchEntity
import com.saudiplate.alpr.data.repo.PlateRepository
import com.saudiplate.alpr.data.repo.SightingRepository
import com.saudiplate.alpr.data.repo.WatchlistRepository
import com.saudiplate.alpr.report.ShareCardGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DetailUiState(
    val plate: PlateEntity? = null,
    val sightings: List<SightingEntity> = emptyList(),
    val watch: WatchEntity? = null,
    val deleted: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class DetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val plateRepository: PlateRepository,
    private val sightingRepository: SightingRepository,
    private val watchlistRepository: WatchlistRepository,
    private val shareCardGenerator: ShareCardGenerator,
) : ViewModel() {
    private val plateId: Long = when (val raw = savedStateHandle.get<Any?>("plateId")) {
        is Long -> raw
        is Int -> raw.toLong()
        is String -> raw.toLongOrNull() ?: 0L
        else -> 0L
    }
    private val message = MutableStateFlow<String?>(null)
    private val deleted = MutableStateFlow(false)

    init {
        // Make sure older sightings get city/country labels before the share
        // card is generated.
        viewModelScope.launch {
            runCatching { sightingRepository.backfillLabels() }
        }
    }

    val state: StateFlow<DetailUiState> = combine(
        plateRepository.observePlate(plateId),
        plateRepository.observeSightings(plateId),
        watchlistRepository.observeAll(),
        message,
        deleted,
    ) { plate, sightings, watches, msg, isDeleted ->
        DetailUiState(
            plate = plate,
            sightings = sightings,
            watch = plate?.let { p -> watches.firstOrNull { it.plateKey == p.plateKey } },
            deleted = isDeleted,
            message = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DetailUiState(),
    )

    fun toggleWatch() {
        val plate = state.value.plate ?: return
        viewModelScope.launch {
            val existing = watchlistRepository.watchFor(plate.plateKey)
            if (existing == null) {
                val result = watchlistRepository.addFromDetection(plate.latin, plate.arabic)
                message.value = if (result.success) "تمت إضافة اللوحة للمراقبة" else result.error
            } else {
                watchlistRepository.remove(existing.id)
                message.value = "تمت إزالة اللوحة من المراقبة"
            }
        }
    }

    fun delete() {
        viewModelScope.launch {
            sightingRepository.deletePlate(plateId)
            deleted.value = true
        }
    }

    /**
     * Renders a polished, share-ready PNG card containing the real plate crop,
     * Latin/Arabic plate, confidence, city/country, coordinates, time, camera
     * source and watchlist state. The file is created locally in the cache.
     */
    fun generateShareCard(onReady: (java.io.File?) -> Unit) {
        val plate = state.value.plate
        if (plate == null) {
            onReady(null)
            return
        }
        viewModelScope.launch {
            val file = try {
                shareCardGenerator.generate(plate, state.value.sightings)
            } catch (_: Throwable) {
                null
            }
            onReady(file)
        }
    }

    fun clearMessage() {
        message.value = null
    }
}

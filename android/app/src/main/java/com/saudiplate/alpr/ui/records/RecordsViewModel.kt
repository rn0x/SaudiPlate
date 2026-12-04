package com.saudiplate.alpr.ui.records

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saudiplate.alpr.data.local.PlateSummary
import com.saudiplate.alpr.data.repo.PlateRepository
import com.saudiplate.alpr.data.repo.SightingRepository
import com.saudiplate.alpr.data.repo.WatchlistRepository
import com.saudiplate.alpr.domain.PlateNormalizer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RecordsUiState(
    val plates: List<PlateSummary> = emptyList(),
    val query: String = "",
    val digits: String = "",
    val letters: String = "",
    val totalPlates: Int = 0,
    val todayCount: Int = 0,
    val loading: Boolean = true,
)

private data class SearchInput(
    val digits: String,
    val letters: String,
    val query: String,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class RecordsViewModel @Inject constructor(
    private val plateRepository: PlateRepository,
    private val sightingRepository: SightingRepository,
    private val watchlistRepository: WatchlistRepository,
) : ViewModel() {

    private val digits = MutableStateFlow("")
    private val letters = MutableStateFlow("")
    private val loading = MutableStateFlow(true)

    private val input = combine(digits, letters) { d, l ->
        SearchInput(
            digits = d,
            letters = l,
            query = PlateNormalizer.searchKey(d + l),
        )
    }

    val state: StateFlow<RecordsUiState> = combine(
        input.debounce(220).flatMapLatest { plateRepository.observePlates(it.query) },
        input,
        plateRepository.observePlateCount(),
        plateRepository.observeTodayCount(),
    ) { plates, search, total, today ->
        RecordsUiState(
            plates = plates,
            query = search.query,
            digits = search.digits,
            letters = search.letters,
            totalPlates = total,
            todayCount = today,
            loading = false,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RecordsUiState(),
    )

    fun setDigits(value: String) {
        digits.value = value.filter { it.isDigit() || it in '٠'..'٩' || it in '۰'..'۹' }.take(4)
    }

    fun setLetters(value: String) {
        letters.value = value.take(12)
    }

    fun clearQuery() {
        digits.value = ""
        letters.value = ""
    }

    fun deletePlate(id: Long) {
        viewModelScope.launch { sightingRepository.deletePlate(id) }
    }

    fun addToWatchlist(plate: PlateSummary) {
        viewModelScope.launch {
            watchlistRepository.addFromDetection(plate.plate.latin, plate.plate.arabic)
        }
    }
}

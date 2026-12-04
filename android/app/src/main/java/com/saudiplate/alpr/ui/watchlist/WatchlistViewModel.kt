package com.saudiplate.alpr.ui.watchlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saudiplate.alpr.data.local.WatchEntity
import com.saudiplate.alpr.data.repo.WatchlistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WatchlistUiState(
    val items: List<WatchEntity> = emptyList(),
    val unreadAlerts: Int = 0,
    val message: String? = null,
)

@HiltViewModel
class WatchlistViewModel @Inject constructor(
    private val repository: WatchlistRepository,
) : ViewModel() {
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<WatchlistUiState> = combine(
        repository.observeAll(),
        repository.observeUnreadAlerts(),
        message,
    ) { items, unread, msg ->
        WatchlistUiState(items = items, unreadAlerts = unread, message = msg)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = WatchlistUiState(),
    )

    fun add(raw: String, label: String, notes: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            val result = repository.add(raw, label, notes)
            if (result.success) {
                message.value = "تمت إضافة اللوحة إلى المراقبة"
                onSuccess()
            } else {
                message.value = result.error
            }
        }
    }

    fun remove(id: Long) {
        viewModelScope.launch { repository.remove(id) }
    }

    fun setNotify(id: Long, enabled: Boolean) {
        viewModelScope.launch { repository.setNotifyEnabled(id, enabled) }
    }

    fun markAlertsRead() {
        viewModelScope.launch { repository.markAlertsRead() }
    }

    fun clearMessage() {
        message.value = null
    }
}

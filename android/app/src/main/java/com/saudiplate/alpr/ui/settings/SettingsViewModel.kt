package com.saudiplate.alpr.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jakewharton.processphoenix.ProcessPhoenix
import com.saudiplate.alpr.data.backup.BackupManager
import com.saudiplate.alpr.data.image.ImageStore
import com.saudiplate.alpr.data.repo.SightingRepository
import com.saudiplate.alpr.data.settings.AppSettings
import com.saudiplate.alpr.data.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val storageBytes: Long = 0L,
    val message: String? = null,
    val backupBusy: Boolean = false,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: SettingsRepository,
    private val imageStore: ImageStore,
    private val sightingRepository: SightingRepository,
    private val backupManager: BackupManager,
) : ViewModel() {
    private val storage = MutableStateFlow(0L)
    private val message = MutableStateFlow<String?>(null)
    private val backupBusy = MutableStateFlow(false)

    val state: StateFlow<SettingsUiState> = combine(
        repository.settings,
        storage,
        message,
        backupBusy,
    ) { settings, bytes, msg, busy ->
        SettingsUiState(
            settings = settings,
            storageBytes = bytes,
            message = msg,
            backupBusy = busy,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    init {
        refreshStorage()
    }

    fun refreshStorage() {
        viewModelScope.launch { storage.value = imageStore.totalBytes() }
    }

    fun setAccuracy(value: Boolean) = update { repository.setAccuracyModel(value) }
    fun setNnapi(value: Boolean) = update { repository.setNnapi(value) }
    fun setPlateConfidence(value: Float) = update { repository.setPlateConfidence(value) }
    fun setCharConfidence(value: Float) = update { repository.setCharConfidence(value) }
    fun setSaveMinConfidence(value: Float) = update { repository.setSaveMinConfidence(value) }
    fun setCooldown(value: Int) = update { repository.setCooldownSeconds(value) }
    fun setSaveFull(value: Boolean) = update { repository.setSaveFullImage(value) }
    fun setSavePlate(value: Boolean) = update { repository.setSavePlateImage(value) }
    fun setGps(value: Boolean) = update { repository.setGpsEnabled(value) }
    fun setSound(value: Boolean) = update { repository.setNotifySound(value) }
    fun setVibrate(value: Boolean) = update { repository.setNotifyVibrate(value) }
    fun setNotifyCooldown(value: Int) = update { repository.setNotificationCooldown(value) }
    fun setRetention(value: Int) = update { repository.setRetentionDays(value) }
    fun setAnalysisWidth(value: Int) = update { repository.setAnalysisWidth(value) }
    fun setFrameSkip(value: Int) = update { repository.setFrameSkip(value) }
    fun setShowPerformance(value: Boolean) = update { repository.setShowPerformance(value) }
    fun setWatchlistNotifications(value: Boolean) = update {
        repository.setWatchlistNotifications(value)
    }
    fun setTheme(value: com.saudiplate.alpr.data.settings.ThemeMode) = update {
        repository.setThemeMode(value)
    }

    fun applyRetentionNow(days: Int) {
        viewModelScope.launch {
            val count = sightingRepository.applyRetention(days)
            message.value = "تم حذف $count مشاهدة أقدم من $days يوم"
            refreshStorage()
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            backupBusy.value = true
            try {
                val file = backupManager.export()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    } ?: throw IllegalStateException("تعذر فتح وجهة الحفظ")
                }
                message.value = "تم تصدير جميع البيانات بنجاح"
            } catch (error: Throwable) {
                message.value = "تعذر التصدير: ${error.message ?: "خطأ غير معروف"}"
            } finally {
                backupBusy.value = false
            }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            backupBusy.value = true
            val result = backupManager.import(uri)
            if (result.success) {
                ProcessPhoenix.triggerRebirth(context)
            } else {
                message.value = result.message ?: "تعذر استيراد النسخة الاحتياطية"
                backupBusy.value = false
                if (result.needsRestart) {
                    delay(1_500)
                    ProcessPhoenix.triggerRebirth(context)
                }
            }
        }
    }

    fun clearRecords() {
        viewModelScope.launch {
            sightingRepository.clearAllRecords()
            message.value = "تم حذف جميع المشاهدات والصور"
            refreshStorage()
        }
    }

    fun clearMessage() {
        message.value = null
    }

    private fun update(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                refreshStorage()
            } catch (error: Throwable) {
                message.value = error.message ?: "تعذر حفظ الإعداد"
            }
        }
    }
}

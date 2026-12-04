package com.saudiplate.alpr.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "saudiplate_settings")

data class AppSettings(
    val useAccuracyModel: Boolean = false,
    val useNnapi: Boolean = false,
    val plateConfidence: Float = 0.35f,
    val charConfidence: Float = 0.30f,
    val saveMinConfidence: Float = 0.40f,
    val cooldownSeconds: Int = 60,
    val saveFullImage: Boolean = true,
    val savePlateImage: Boolean = true,
    val gpsEnabled: Boolean = true,
    val notifySound: Boolean = true,
    val notifyVibrate: Boolean = true,
    val notificationCooldownSeconds: Int = 300,
    val retentionDays: Int = 30,
    val analysisWidth: Int = 960,
    val frameSkip: Int = 1,
    val showPerformance: Boolean = true,
    val watchlistNotifications: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
)

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val accuracy = booleanPreferencesKey("accuracy_model")
        val nnapi = booleanPreferencesKey("nnapi")
        val plateConf = floatPreferencesKey("plate_conf")
        val charConf = floatPreferencesKey("char_conf")
        val saveMin = floatPreferencesKey("save_min_conf")
        val cooldown = intPreferencesKey("cooldown_seconds")
        val saveFull = booleanPreferencesKey("save_full_image")
        val savePlate = booleanPreferencesKey("save_plate_image")
        val gps = booleanPreferencesKey("gps_enabled")
        val sound = booleanPreferencesKey("notify_sound")
        val vibrate = booleanPreferencesKey("notify_vibrate")
        val notifyCooldown = intPreferencesKey("notification_cooldown")
        val retention = intPreferencesKey("retention_days")
        val analysisWidth = intPreferencesKey("analysis_width")
        val frameSkip = intPreferencesKey("frame_skip")
        val showPerf = booleanPreferencesKey("show_performance")
        val watchNotify = booleanPreferencesKey("watchlist_notifications")
        val theme = stringPreferencesKey("theme_mode")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { p ->
        AppSettings(
            useAccuracyModel = p[Keys.accuracy] ?: false,
            useNnapi = p[Keys.nnapi] ?: false,
            plateConfidence = p[Keys.plateConf] ?: 0.35f,
            charConfidence = p[Keys.charConf] ?: 0.30f,
            saveMinConfidence = p[Keys.saveMin] ?: 0.40f,
            cooldownSeconds = p[Keys.cooldown] ?: 60,
            saveFullImage = p[Keys.saveFull] ?: true,
            savePlateImage = p[Keys.savePlate] ?: true,
            gpsEnabled = p[Keys.gps] ?: true,
            notifySound = p[Keys.sound] ?: true,
            notifyVibrate = p[Keys.vibrate] ?: true,
            notificationCooldownSeconds = p[Keys.notifyCooldown] ?: 300,
            retentionDays = p[Keys.retention] ?: 30,
            analysisWidth = p[Keys.analysisWidth] ?: 960,
            frameSkip = p[Keys.frameSkip] ?: 1,
            showPerformance = p[Keys.showPerf] ?: true,
            watchlistNotifications = p[Keys.watchNotify] ?: true,
            themeMode = p[Keys.theme]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
        )
    }

    suspend fun setAccuracyModel(value: Boolean) = put { it[Keys.accuracy] = value }
    suspend fun setNnapi(value: Boolean) = put { it[Keys.nnapi] = value }
    suspend fun setPlateConfidence(value: Float) = put { it[Keys.plateConf] = value }
    suspend fun setCharConfidence(value: Float) = put { it[Keys.charConf] = value }
    suspend fun setSaveMinConfidence(value: Float) = put { it[Keys.saveMin] = value }
    suspend fun setCooldownSeconds(value: Int) = put { it[Keys.cooldown] = value }
    suspend fun setSaveFullImage(value: Boolean) = put { it[Keys.saveFull] = value }
    suspend fun setSavePlateImage(value: Boolean) = put { it[Keys.savePlate] = value }
    suspend fun setGpsEnabled(value: Boolean) = put { it[Keys.gps] = value }
    suspend fun setNotifySound(value: Boolean) = put { it[Keys.sound] = value }
    suspend fun setNotifyVibrate(value: Boolean) = put { it[Keys.vibrate] = value }
    suspend fun setNotificationCooldown(value: Int) = put { it[Keys.notifyCooldown] = value }
    suspend fun setRetentionDays(value: Int) = put { it[Keys.retention] = value }
    suspend fun setAnalysisWidth(value: Int) = put { it[Keys.analysisWidth] = value }
    suspend fun setFrameSkip(value: Int) = put { it[Keys.frameSkip] = value }
    suspend fun setShowPerformance(value: Boolean) = put { it[Keys.showPerf] = value }
    suspend fun setWatchlistNotifications(value: Boolean) = put { it[Keys.watchNotify] = value }
    suspend fun setThemeMode(value: ThemeMode) = put { it[Keys.theme] = value.name }

    private suspend fun put(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit { block(it) }
    }
}

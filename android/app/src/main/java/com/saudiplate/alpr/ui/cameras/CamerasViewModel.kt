package com.saudiplate.alpr.ui.cameras

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saudiplate.alpr.camera.CameraDiscovery
import com.saudiplate.alpr.camera.CameraTester
import com.saudiplate.alpr.data.local.CameraSourceEntity
import com.saudiplate.alpr.data.local.SourceKind
import com.saudiplate.alpr.data.repo.CameraRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CamerasUiState(
    val sources: List<CameraSourceEntity> = emptyList(),
    val testing: Boolean = false,
    val testMessage: String? = null,
    val testSuccess: Boolean? = null,
    val message: String? = null,
    val discovering: Boolean = false,
    val discoveryMessage: String? = null,
    val discoveredCount: Int = 0,
)

private data class DiscoveryState(
    val discovering: Boolean = false,
    val message: String? = null,
    val count: Int = 0,
)

@HiltViewModel
class CamerasViewModel @Inject constructor(
    private val repository: CameraRepository,
    private val tester: CameraTester,
    private val discovery: CameraDiscovery,
) : ViewModel() {
    private val testing = MutableStateFlow(false)
    private val testMessage = MutableStateFlow<String?>(null)
    private val testSuccess = MutableStateFlow<Boolean?>(null)
    private val message = MutableStateFlow<String?>(null)
    private val discoveryState = MutableStateFlow(DiscoveryState())

    private val baseState = combine(
        repository.observeAll(),
        testing,
        testMessage,
        testSuccess,
        message,
    ) { sources, isTesting, testMsg, testOk, msg ->
        CamerasUiState(sources, isTesting, testMsg, testOk, msg)
    }

    val state: StateFlow<CamerasUiState> = combine(
        baseState,
        discoveryState,
    ) { base, found ->
        base.copy(
            discovering = found.discovering,
            discoveryMessage = found.message,
            discoveredCount = found.count,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CamerasUiState(),
    )

    fun test(url: String, username: String, password: String) {
        if (url.isBlank()) {
            testMessage.value = "أدخل رابط الكاميرا أولًا"
            testSuccess.value = false
            return
        }
        viewModelScope.launch {
            testing.value = true
            testMessage.value = null
            val result = tester.test(url.trim(), username.trim().ifBlank { null }, password.ifBlank { null })
            testing.value = false
            testMessage.value = result.message
            testSuccess.value = result.success
        }
    }

    fun add(
        name: String,
        kind: SourceKind,
        url: String,
        username: String,
        password: String,
        onSuccess: () -> Unit,
    ) {
        viewModelScope.launch {
            if (name.isBlank()) {
                message.value = "أدخل اسمًا للكاميرا"
                return@launch
            }
            if (url.isBlank()) {
                message.value = "أدخل رابط الكاميرا"
                return@launch
            }
            var resolved = kind
            if (kind == SourceKind.AUTO && !url.startsWith("rtsp://", true)) {
                val probe = tester.test(url.trim(), username.trim().ifBlank { null }, password.ifBlank { null })
                resolved = when (probe.detectedKind) {
                    "MJPEG" -> SourceKind.MJPEG
                    "SNAPSHOT" -> SourceKind.SNAPSHOT
                    else -> SourceKind.AUTO
                }
            }
            try {
                repository.add(
                    name = name,
                    kind = resolved,
                    url = url,
                    username = username.ifBlank { null },
                    password = password.ifBlank { null },
                )
                message.value = "تمت إضافة الكاميرا"
                onSuccess()
            } catch (error: Throwable) {
                message.value = error.message ?: "تعذر إضافة الكاميرا"
            }
        }
    }

    fun discover() {
        if (discoveryState.value.discovering) return
        viewModelScope.launch {
            discoveryState.value = DiscoveryState(discovering = true, message = "جارٍ البحث…")
            val foundCount = java.util.concurrent.atomic.AtomicInteger(0)
            val addedCount = java.util.concurrent.atomic.AtomicInteger(0)
            try {
                val found = discovery.discover(
                    onProgress = { message ->
                        discoveryState.update {
                            it.copy(
                                discovering = true,
                                message = message,
                                count = foundCount.get(),
                            )
                        }
                    },
                    onFound = { camera ->
                        foundCount.incrementAndGet()
                        if (repository.addDiscovered(camera.name, camera.kind, camera.url)) {
                            addedCount.incrementAndGet()
                        }
                        discoveryState.update {
                            it.copy(
                                discovering = true,
                                message = "تم العثور على ${foundCount.get()} كاميرا…",
                                count = foundCount.get(),
                            )
                        }
                    },
                )
                discoveryState.value = DiscoveryState(
                    discovering = false,
                    message = when {
                        found.isEmpty() -> "لم يتم العثور على كاميرات على الشبكة"
                        addedCount.get() == 0 -> "تم العثور على ${found.size} كاميرا، وكلها مضافة مسبقًا"
                        else -> "تمت إضافة ${addedCount.get()} كاميرا تلقائيًا"
                    },
                    count = found.size,
                )
            } catch (error: Throwable) {
                discoveryState.value = DiscoveryState(
                    discovering = false,
                    message = error.message ?: "تعذر البحث في الشبكة",
                )
            }
        }
    }

    /** Called when the cameras screen opens; safe to call repeatedly. */
    fun autoDiscover() {
        if (!discoveryState.value.discovering) discover()
    }

    fun delete(source: CameraSourceEntity) {
        viewModelScope.launch { repository.delete(source) }
    }

    fun clearTest() {
        testMessage.value = null
        testSuccess.value = null
    }

    fun clearMessage() {
        message.value = null
    }
}

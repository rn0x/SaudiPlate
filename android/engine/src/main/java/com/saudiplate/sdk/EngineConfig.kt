package com.saudiplate.sdk

/**
 * Engine-wide configuration. Per-call [ReadOptions] still control thresholds
 * and the detector input size.
 *
 * NNAPI is best-effort: if the execution provider cannot be created, the
 * engine falls back to CPU and records the reason in [SaudiPlateEngine.lastError].
 */
data class EngineConfig(
    val provider: ExecutionProvider = ExecutionProvider.CPU,
    val threads: Int = 0,
)

enum class ExecutionProvider {
    CPU,
    NNAPI,
}

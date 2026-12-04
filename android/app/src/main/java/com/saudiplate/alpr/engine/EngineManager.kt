package com.saudiplate.alpr.engine

import android.content.Context
import com.saudiplate.alpr.data.settings.AppSettings
import com.saudiplate.sdk.EngineConfig
import com.saudiplate.sdk.ExecutionProvider
import com.saudiplate.sdk.Model
import com.saudiplate.sdk.SaudiPlateEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Application-scoped engine owner. ONNX sessions are expensive, so they are
 * reused across screens. Changing the model or provider closes the old engine.
 */
@Singleton
class EngineManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var engine: SaudiPlateEngine? = null
    private var currentKey: String? = null

    @Synchronized
    fun get(settings: AppSettings): SaudiPlateEngine {
        val model = if (settings.useAccuracyModel) Model.ACCURACY else Model.PRODUCTION
        // NNAPI cannot efficiently accelerate the quantized INT8 production
        // model. On several devices (including Snapdragon 8 Gen 3) it falls
        // back per-node and is 5-10x slower than the CPU provider. Only offer
        // NNAPI with the FP32 accuracy model; otherwise stay on CPU.
        val provider = if (settings.useNnapi && settings.useAccuracyModel) {
            ExecutionProvider.NNAPI
        } else {
            ExecutionProvider.CPU
        }
        val key = "${model.name}:${provider.name}"
        val existing = engine
        if (existing != null && currentKey == key && !existing.isClosed) return existing
        existing?.close()
        val created = SaudiPlateEngine(
            context = context,
            model = model,
            config = EngineConfig(provider = provider),
        )
        engine = created
        currentKey = key
        return created
    }

    @Synchronized
    fun close() {
        engine?.close()
        engine = null
        currentKey = null
    }
}

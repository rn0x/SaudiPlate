package com.saudiplate.sdk

/**
 * Options for one [SaudiPlateEngine.read] call.
 *
 * The defaults match the desktop/Python reader. All values are clamped to a
 * safe range by the engine, so invalid numbers cannot crash a session.
 *
 * @property maxPlates maximum number of plate crops to read from one image.
 * @property threads ONNX Runtime intra-op thread count. `0` uses the runtime
 *   default. Changing this after the first read recreates both sessions.
 * @property plateConf plate-detector confidence threshold, default `0.30`.
 * @property charConf character-detector confidence threshold, default `0.25`.
 * @property iou NMS intersection-over-union threshold, default `0.5`.
 * @property imgsz square detector input size, default `640`. The bundled
 *   models are fixed at 640; use 640 unless you supply a compatible model.
 * @property retryRotations retry whole-image and character-crop rotations when
 *   no valid Saudi plate is found. This is the same default as Python.
 * @property fastMode skips character-crop recovery and rotation retries. It
 *   performs one character inference per plate and is intended for live
 *   camera frames. Disable it for gallery/video imports where accuracy is
 *   more important than latency.
 */
data class ReadOptions @JvmOverloads constructor(
    val maxPlates: Int = 5,
    val threads: Int = 0,
    val plateConf: Float = 0.30f,
    val charConf: Float = 0.25f,
    val iou: Float = 0.5f,
    val imgsz: Int = 640,
    val retryRotations: Boolean = true,
    val fastMode: Boolean = false,
)

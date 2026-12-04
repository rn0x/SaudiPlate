package com.saudiplate.sdk

/**
 * Which bundled model pair to use.
 *
 * The AAR ships [PRODUCTION] (INT8, smaller and faster). [ACCURACY] is optional:
 * add `models/accuracy` to your app assets or use [ModelSource.File] if you
 * have the FP32 models. No accuracy weights are bundled by default so the AAR
 * stays small.
 */
enum class Model {
    /** Production INT8 models, bundled in the AAR. */
    PRODUCTION,

    /** Optional FP32 accuracy models; must be supplied by the application. */
    ACCURACY,
}

/**
 * Where the engine reads its ONNX models and class files.
 *
 * Both variants use the same four files: `plate_det.onnx`, `char_det.onnx`,
 * `plate_classes.txt`, and `char_classes.txt`.
 */
sealed class ModelSource {
    /**
     * Read the model files from Android assets.
     *
     * @property productionDir assets directory containing the production model.
     * @property accuracyDir assets directory containing the optional accuracy model.
     */
    data class Assets(
        val productionDir: String = "models/production",
        val accuracyDir: String = "models/accuracy",
    ) : ModelSource()

    /**
     * Read the model files from ordinary files.
     *
     * This is useful for an application that downloads or ships an optional
     * model pack. The engine reads the files as byte arrays; it never assumes
     * that Android can open a filesystem path directly through AssetManager.
     *
     * @property productionDir directory containing the production model.
     * @property accuracyDir optional directory containing the accuracy model.
     */
    data class File(
        val productionDir: java.io.File,
        val accuracyDir: java.io.File? = null,
    ) : ModelSource()
}

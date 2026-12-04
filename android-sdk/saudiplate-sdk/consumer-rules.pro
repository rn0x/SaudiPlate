# ONNX Runtime uses JNI and reflective factory methods.
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
-keepclassmembers class com.saudiplate.sdk.** { *; }

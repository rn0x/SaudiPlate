# ---------------------------------------------------------------------------
# SaudiPlate – release shrinking rules
# ---------------------------------------------------------------------------

# ONNX Runtime reaches its native layer through JNI and reflection.
-keep class ai.onnxruntime.** { *; }
-keep class com.saudiplate.sdk.** { *; }

# Room entities / DAOs are accessed through generated code.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keepclassmembers class * {
    @androidx.room.* <methods>;
}
-dontwarn androidx.room.paging.**

# LibVLC uses JNI and optional platform classes.
-keep class org.videolan.** { *; }
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.checkerframework.**

# Kotlin serialization generated serializers.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.saudiplate.alpr.**$$serializer { *; }
-keepclassmembers class com.saudiplate.alpr.** {
    *** Companion;
}
-keepclasseswithmembers class com.saudiplate.alpr.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Networking / image loading.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-keep class coil.** { *; }
-dontwarn coil.**

# Keep native method signatures for the inference engine.
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep line numbers for readable crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

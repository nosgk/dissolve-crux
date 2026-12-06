# Keep JNI bridge classes and native entrypoints
-keep class com.dissolvecrux.app.audio.NativeAudioBridge { *; }
-keepclassmembers class com.dissolvecrux.app.audio.NativeAudioBridge {
    native <methods>;
}

# Keep kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.dissolvecrux.app.data.**$$serializer { *; }
-keepclassmembers class com.dissolvecrux.app.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.dissolvecrux.app.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.dissolvecrux.app.audio.**$$serializer { *; }
-keepclassmembers class com.dissolvecrux.app.audio.** {
    *** Companion;
}
-keepclasseswithmembers class com.dissolvecrux.app.audio.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Google Filament JNI/native classes and reflection entrypoints
-keep class com.google.android.filament.** { *; }
-dontwarn com.google.android.filament.**

# Keep kotlinx.serialization models for gastric3d anatomy contract
-keep,includedescriptorclasses class com.dissolvecrux.app.ui.gastric3d.anatomy.**$$serializer { *; }
-keepclassmembers class com.dissolvecrux.app.ui.gastric3d.anatomy.** {
    *** Companion;
}
-keepclasseswithmembers class com.dissolvecrux.app.ui.gastric3d.anatomy.** {
    kotlinx.serialization.KSerializer serializer(...);
}

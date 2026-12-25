# Keep JNI entry points for native Bluetooth socket & L2CAP/FCR hook
-keep class com.podspaw.protocol.** { *; }
-keep class com.podspaw.xposed.** { *; }
-keep class io.github.libxposed.** { *; }

# Keep kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class com.podspaw.audio.eq.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.podspaw.audio.eq.**$$serializer { *; }

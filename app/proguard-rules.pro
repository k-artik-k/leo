# Keep Vosk & JNA classes intact
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { *; }

# Keep Sherpa-ONNX JNI classes intact
-keep class com.k2fsa.sherpa.onnx.** { *; }

# Keep Kotlin Serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class app.leo.assistant.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

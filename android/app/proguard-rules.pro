-keepattributes Signature
-keepattributes *Annotation*
-keep class com.agenticos.app.domain.model.** { *; }
-keep class com.agenticos.app.data.remote.** { *; }
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.apache.commons.compress.**

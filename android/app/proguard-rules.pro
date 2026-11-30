# Preserve stack trace line numbers for crash debugging
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve annotations, generics, and enclosing method metadata for reflection & serialization
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep classes/members explicitly annotated with @Keep
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# kotlinx.serialization (Navigation 3 routes, API DTOs, settings)
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keepclassmembers class com.example.looma.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.looma.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room database & entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class com.example.looma.** { *; }

# Native JNI callbacks (LiteRT-LM, MediaPipe, :embedding, RaTeX)
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.example.looma.embedding.** { *; }
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.mediapipe.** { *; }

# Optional MediaPipe internal/build-time classes referenced by mediapipe-retrieval AAR
-dontwarn com.google.auto.value.extension.memoized.Memoized
-dontwarn com.google.mediapipe.proto.CalculatorProfileProto$CalculatorProfile
-dontwarn com.google.mediapipe.proto.GraphTemplateProto$CalculatorGraphTemplate

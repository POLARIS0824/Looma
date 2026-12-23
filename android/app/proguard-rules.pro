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

# Native JNI classes and callbacks for LiteRT-LM (AAR does not ship consumer rules)
-keep class com.google.ai.edge.litertlm.** { *; }

-keepnames class org.yaml.snakeyaml.**

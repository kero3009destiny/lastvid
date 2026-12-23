# Keep kotlinx.serialization generated classes if minification is enabled later.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.lastvid.app.**$$serializer { *; }
-keepclassmembers class com.lastvid.app.** { *** Companion; }
-keepclasseswithmembers class com.lastvid.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

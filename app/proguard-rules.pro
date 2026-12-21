# Keep kotlinx.serialization models, enums, and generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class app.padlink.**$$serializer { *; }
-keepclassmembers class app.padlink.** {
    *** Companion;
}
-keepclasseswithmembers class app.padlink.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers enum app.padlink.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep,allowobfuscation @kotlinx.serialization.Serializable enum app.padlink.** {
    <fields>;
}

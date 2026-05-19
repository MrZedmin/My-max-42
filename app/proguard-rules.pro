# NEXA SDK — keep all SDK classes and JNI bridges
-keep class com.nexa.** { *; }
-keepclassmembers class com.nexa.** { *; }
-dontwarn com.nexa.**

# GSON — used by ActionLog for JSON serialization
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Keep ActionLog data classes for serialization
-keep class com.max.agent.safety.ActionLog$LogEntry { *; }

# Android standard rules
-keepclassmembers class * extends android.app.Activity {
    public void *(android.view.View);
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**

# Rhino JavaScript engine
-keep class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-keepattributes *Annotation*

# M BOX R8 / ProGuard Hardening Rules
-repackageclasses 'o'
-allowaccessmodification
-optimizationpasses 7
-overloadaggressively

# Strip verbose, debug, info, and warning logs in release APK
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}

# Remove Kotlin metadata annotations that leak class/property structure
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
    public static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    public static void checkExpressionValueIsNotNull(java.lang.Object, java.lang.String);
}

# Keep Firebase Realtime Database & model classes serialized via DataSnapshot.getValue
-keepattributes Signature
-keepattributes *Annotation*
-keepclassmembers class com.mbox.app.models.** {
    *;
}
-keepnames class com.mbox.app.models.**

# Keep Firebase classes
-keepclassmembers class * {
    @com.google.firebase.database.PropertyName <fields>;
    @com.google.firebase.database.PropertyName <methods>;
    @com.google.firebase.database.Exclude <fields>;
    @com.google.firebase.database.Exclude <methods>;
}

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Credential Manager & Google ID
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-dontwarn com.google.android.libraries.identity.googleid.**

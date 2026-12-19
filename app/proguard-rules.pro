# M BOX R8 / ProGuard Hardening Rules
-repackageclasses 'o'
-allowaccessmodification
-optimizationpasses 5

# Strip verbose debug logs in release APK
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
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

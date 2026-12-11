# =============================================================================
# WizardPlayerLibrary — ProGuard / R8 rules
# =============================================================================
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# =============================================================================
# Kotlin
# =============================================================================
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.**

# =============================================================================
# LibVLC — keep all JNI-accessible classes and native bindings
# =============================================================================
-keep class org.videolan.libvlc.** { *; }
-keep class org.videolan.** { *; }
-dontwarn org.videolan.**

# =============================================================================
# Public API of the library — keep everything the host app calls directly
# =============================================================================
-keep class com.wizardskull.library.** { *; }
-keepclassmembers class com.wizardskull.library.** { *; }

# =============================================================================
# Parcelable (PlayerConfig, VideoItem, etc.)
# =============================================================================
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator CREATOR;
}

# =============================================================================
# Jetpack Compose
# =============================================================================
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# =============================================================================
# Enum classes
# =============================================================================
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

-dontwarn javax.annotation.**

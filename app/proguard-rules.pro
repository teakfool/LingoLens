# Keep ML Kit, VisionKit native JNI callbacks, and Play Services reflection entrypoints
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.gms.common.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.libraries.vision.**
-dontwarn com.google.android.gms.**

# Keep Samsung One UI reflection checks intact
-keepclassmembers class android.os.Build$VERSION {
    public static int SEM_PLATFORM_INT;
}

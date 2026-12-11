# Keep ML Kit, VisionKit native JNI callbacks, Tesseract4Android JNI, and Play Services reflection entrypoints
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.gms.common.** { *; }
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.libraries.vision.**
-dontwarn com.google.android.gms.**
-dontwarn com.googlecode.tesseract.android.**
-dontwarn com.googlecode.leptonica.android.**

# Keep Samsung One UI reflection checks intact
-keepclassmembers class android.os.Build$VERSION {
    public static int SEM_PLATFORM_INT;
}

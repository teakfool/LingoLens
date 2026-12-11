# LingoLens — Live Screen Overlay Translator for Android & Samsung One UI

**LingoLens** is a native Android Kotlin live screen-translation overlay designed for reading foreign-language articles and playing foreign-language mobile games without ever leaving your browser or game.

## Direct Android APK Download

- **[Download `LingoLens-v1.1.0.apk` (37 MB, ARM64, signed & 16 KB aligned — Galaxy S25 Ultra / Android 17 / One UI 9.0 fix)](https://github.com/teakfool/LingoLens/raw/main/releases/LingoLens-v1.1.0.apk)**
- **SHA-256:** `f53a190ad2ab34851cf8bc9ad8f2fbb753e202f58b0299e97140fdaf39f5fec0`

### What's Fixed in v1.1.0 (Samsung S25 Ultra / Android 17 / One UI 9.0)
- **Bundled 5-Script Offline OCR & Language ID:** Replaced Play Store-dependent dynamic ML Kit OCR modules with bundled 16 KB-aligned offline OCR (Japanese, Chinese, Korean, Devanagari, Latin) + Language ID so sideloaded APKs translate immediately with zero module download errors.
- **Fixed Android 14–17 `MediaProjection` Crash Loop:** Resizes the existing `VirtualDisplay` in place (`resize()` + `setSurface()`) instead of releasing/recreating it, and uses `START_NOT_STICKY`.
- **Fixed Single-App Memory/Battery Furnace:** Repaired the `ocrInFlight` guard so at most 1 OCR pass runs at a time, replaced 270 MB/s per-frame Bitmap allocations with a single Adreno-safe reusable row-bounded Bitmap, added a 64-point raw buffer static-screen fingerprint (<1% CPU when static), and added automatic Screen-Off sleep.
- **Fixed Android 17 / One UI 9 Overlay & Widget Glitches:** Uses `WindowContext(TYPE_APPLICATION_OVERLAY)`, adds `FLAG_NOT_FOCUSABLE` to the expanded floating panel, prevents SeekBar mid-drag teardown, waits for foreground service confirmation before minimizing, and adds an in-app **Test Offline Translation Engine** button + copyable crash diagnostics.

## Key Capabilities

1. **Launchable App + Draggable Floating Customization Widget**
   - Unobtrusive edge-snapping floating orb (`AUTO`, `JA`, `ZH`, `KO`, etc.) that dims automatically when idle so it stays out of your way.
   - **Single tap** expands a live customization drawer over your browser/game (switch language, translucent grey theme, opacity, text size, granularity, Focus Box crop, or fluid tracking speed on the fly).
   - **Double tap** instantly pauses/resumes all translations.
2. **Non-Impeding Pass-Through Overlay**
   - Uses `TYPE_APPLICATION_OVERLAY` with `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_LAYOUT_IN_SCREEN` so every tap, scroll, pinch-zoom, and game joystick swipe passes directly through the translated text.
3. **In-Place Floating Translated Pills**
   - Recognizes on-screen text and renders each translated English pill centered right over the original foreign word, line, or dialogue box with auto-fit typography and vertical overlap avoidance.
4. **Adaptive Translucent Grey Viewing Experience**
   - **Adaptive Grey (Auto)** samples the screen brightness around each text box: translucent charcoal-grey (`#1E222A`) with crisp white text over dark scenes/games, and translucent silver-grey (`#DDE2EA`) with crisp black text over bright articles/manga.
   - Also includes **Translucent Charcoal + White**, **Translucent Silver + Black**, **Gaming High Contrast**, and **Minimal Glass** presets with live opacity, text-scale, and corner-radius sliders.
5. **Hybrid 60–120 FPS Fluid Text Tracking Engine**
   - **Masked 2D Optical Flow (`FrameMotionEstimator`)**: Runs coarse-to-fine block matching at 20–30 Hz on downscaled grayscale frames (ignoring our own overlay boxes) to track scrolling articles, camera pans, and moving game UI between OCR cycles.
   - **Persistent Multi-Object Tracker (`TextTrackManager`)**: Associates OCR updates via spatial IoU + center distance + Levenshtein similarity, protects against self-capture echo loops, and drives frame-rate-independent spring interpolation synced to `Choreographer` (60Hz / 120Hz displays).
6. **Asia-First, Global Language Support**
   - **Major Asian Languages (On-Device OCR + Offline ML Kit Translation)**: Japanese, Chinese (Simplified & Traditional), Korean, Hindi, Marathi, Vietnamese, Indonesian, Malay, Filipino (Tagalog).
   - **More Asian & Middle Eastern + Global Languages (50+ offline translation models)**: Spanish, French, German, Portuguese, Italian, Dutch, Polish, Swedish, Turkish, Swahili, and more — plus optional Cloud Vision OCR key support for non-CJK/Devanagari scripts (Thai, Arabic, Bengali, Tamil, Russian, Greek, Hebrew).
7. **Built for the 3 Newest Android Versions & 5 Latest Samsung One UI Versions**
   - Targets **Android 17 (`compileSdk = 37`, `targetSdk = 37`)** down to **Android 13 (`minSdk = 33`)**:
     - **Android**: Android 15 (API 35), Android 16 (API 36), Android 17 (API 37)
     - **Samsung One UI**: One UI 5 (Android 13), One UI 6 / 6.1 (Android 14), One UI 7 (Android 15), One UI 8 / 8.5 (Android 16), One UI 9 (Android 17)
   - Full **Android 14–17 `MediaProjection`** lifecycle compliance (including **Single-App zero-flicker capture** where SurfaceFlinger automatically isolates your browser/game from the overlay!), **16 KB page-size alignment**, display cutout support, foldable/orientation resize recovery, Samsung Edge Panel safe-zone placement, and 1-tap Unrestricted Battery shortcut.

## Building from Source

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build debug & release APKs
./gradlew assembleDebug assembleRelease
```

## Installing on Your Phone

1. Transfer `LingoLens-v1.0.0.apk` to your Android / Samsung Galaxy phone and tap it to install (enable *Install unknown apps* if prompted).
2. Open **LingoLens**, grant **Draw Over Other Apps** and **Notifications**, and optionally tap **Optimize** under Unrestricted Battery on Samsung One UI.
3. Under the **Languages** tab, tap **Download Core Asian Pack** (or let models download automatically on first use).
4. Tap **Start Live Overlay & Floating Widget** — on Android 14–17 / One UI 6–9, choosing **"A single app"** gives zero-flicker live tracking over your browser or game, while **"Entire screen"** translates across all apps.

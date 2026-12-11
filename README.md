# LingoLens — Live Screen Overlay Translator for Android & Samsung One UI

**LingoLens** is a native Android Kotlin live screen-translation overlay designed for reading foreign-language articles and playing foreign-language mobile games without ever leaving your browser or game.

## Direct Android APK Download

- **[Download `LingoLens-v1.2.0.apk` (48 MB, ARM64, signed & 16 KB aligned — All 54 Languages Offline, Precision Tracking & Font Customization)](https://github.com/teakfool/LingoLens/raw/main/releases/LingoLens-v1.2.0.apk)**
- **SHA-256:** `b92c3d6404e1e5078bfc0e51cf906387e3af855c3c05f07d39dac691fe77ce66`
- *Signed with the same keystore as `v1.1.0` — installs directly as an in-place upgrade on your phone without losing settings.*

### What's New in v1.2.0
- **All 54 Languages Working Offline (Including Persian / Farsi!):** Integrated 16 KB-aligned **Tesseract 5.5.1** offline OCR alongside bundled 5-script **ML Kit v2** so every single language in the app translates on-device with zero API keys:
  - Pre-bundled `tessdata_fast` OCR models for **Persian (Farsi)**, **Arabic**, **Thai**, and **Russian** (`assets/tessdata/`) — work out of the box!
  - Automatic on-demand offline `tessdata_fast` download for **Urdu, Bengali, Tamil, Telugu, Kannada, Gujarati, Hebrew, Georgian, Ukrainian, Greek, and Bulgarian** (synced automatically when downloading a language pack).
  - Enhanced Unicode script classification & shared-script disambiguation (`fa` vs `ar` vs `ur`, `ru` vs `uk` vs `bg`, `hi` vs `mr`) plus dark-mode auto-inversion for crisp OCR on dark articles and games.
  - Added quick-pick chips for **FA**, **AR**, **TH**, and **RU** directly to the floating widget strip.
- **Higher-Accuracy Fluid Motion Tracking:**
  - Upgraded `FrameMotionEstimator` to **240px** analysis resolution with **1D parabolic sub-pixel interpolation** (`±1.5px` accuracy), wider 3-stage vertical scroll search, and confidence-weighted median consensus.
  - Added **Active Motion Burst** cadence (~30–38 Hz optical flow strictly while pixels move, dropping back to low-power static sleep when idle) + **120 Hz velocity-extrapolated prediction** (capped at 42 ms).
  - Added **Async OCR Motion-Latency Compensation (`motionCompDx`, `motionCompDy`)** so OCR detections arriving after scrolling are shifted forward to match live motion — eliminating rubber-band snap-back!
- **Full Font Customization & Zero Bleed-Through Cover:**
  - Raised default cover opacity to **95%** and extended the range up to **100% Solid (Zero Bleed)** with a 1-tap **"100% Solid"** toggle in both the app and floating widget.
  - Added **Seamless Color-Match (No Bleed)** (samples median perimeter background RGB behind each word and draws an opaque color-matched cover) and **Solid Charcoal + Crisp Text** presets.
  - Added **Font Family** (Clean Sans, Condensed, Editorial Serif, Gaming Monospace, Soft Casual), **Variable Font Weight** (400 Regular → 800 Extra Bold), **7 Text Colors** (Auto Contrast, Pure White, Warm Cream, Subtitle Yellow, Cyan Ice, Mint Green, Jet Black), **2-Pass Rounded Text Stroke Outline** (`Off / Crisp / Heavy`), and configurable **Cover Padding** (`2–12 dp`) to completely hide foreign dots and accents — all adjustable live from both the app and the scrollable floating widget!

### Previous Fix Highlights in v1.1.0 (Samsung S25 Ultra / Android 17 / One UI 9.0)
- **Bundled 5-Script Offline OCR & Language ID** (16 KB aligned, no Play Store dynamic module failures).
- **Fixed Android 14–17 `MediaProjection` Crash Loop** (`VirtualDisplay.resize()` + `setSurface()` in place, `START_NOT_STICKY`).
- **Eliminated Battery Drain & Adreno Memory Crashes** (single reusable row-bounded Bitmap, 64-point static fingerprint sleep, automatic Screen-Off pause).
- **One UI 9 Overlay Hardening** (`WindowContext(TYPE_APPLICATION_OVERLAY)`, `FLAG_NOT_FOCUSABLE` panel, mid-drag SeekBar guard, in-app Self-Test & copyable diagnostics).

## Key Capabilities

1. **Launchable App + Draggable Floating Customization Widget**
   - Unobtrusive edge-snapping floating orb (`AUTO`, `JA`, `ZH`, `KO`, `FA`, `AR`, etc.) that dims automatically when idle so it stays out of your way.
   - **Single tap** expands a scrollable live customization drawer over your browser/game (switch language, cover theme, 100% Solid opacity toggle, text size, Font / Weight / Color / Outline, granularity, Focus Box crop, or fluid tracking speed on the fly).
   - **Double tap** instantly pauses/resumes all translations.
2. **Non-Impeding Pass-Through Overlay**
   - Uses `TYPE_APPLICATION_OVERLAY` with `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_LAYOUT_IN_SCREEN` so every tap, scroll, pinch-zoom, and game joystick swipe passes directly through the translated text.
3. **In-Place Zero-Bleed Translated Covers**
   - Recognizes on-screen text and renders each translated English pill centered right over the original foreign word, line, or dialogue box with opaque/seamless covers, crisp rounded text outlines, and auto-fit typography.
4. **Hybrid 60–120 FPS Sub-Pixel Fluid Text Tracking Engine**
   - **Masked Sub-Pixel Optical Flow (`FrameMotionEstimator`)**: Runs 3-stage coarse-to-fine block matching with parabolic sub-pixel interpolation during active motion (ignoring our own overlay boxes) to track scrolling articles, camera pans, and moving game UI between OCR cycles.
   - **Persistent Multi-Object Tracker (`TextTrackManager`)**: Compensates async OCR latency, extrapolates smoothly at 120 Hz, avoids self-capture echo loops, and drives critically-damped interpolation synced to `Choreographer`.
5. **All 54 Asian, Middle Eastern & World Languages Offline**
   - **Major Asian Languages (Bundled ML Kit v2 + Offline Translate)**: Japanese, Chinese (Simplified & Traditional), Korean, Hindi, Marathi, Vietnamese, Indonesian, Malay, Filipino (Tagalog).
   - **Middle Eastern, South Asian, Cyrillic, Greek & Hebrew (Tesseract 5.5.1 + Offline Translate)**: Persian (Farsi), Arabic, Thai, Russian (all 4 OCR models pre-bundled), plus Urdu, Bengali, Tamil, Telugu, Kannada, Gujarati, Hebrew, Georgian, Ukrainian, Greek, and Bulgarian.
   - **Europe, Americas & Global (Bundled ML Kit Latin + Offline Translate)**: Spanish, French, German, Portuguese, Italian, Dutch, Polish, Swedish, Norwegian, Danish, Finnish, Czech, Romanian, Hungarian, Croatian, Slovak, Catalan, Turkish, Swahili, Afrikaans, and more.
6. **Built for the 3 Newest Android Versions & 5 Latest Samsung One UI Versions**
   - Targets **Android 17 (`compileSdk = 37`, `targetSdk = 37`)** down to **Android 13 (`minSdk = 33`)**:
     - **Android**: Android 15 (API 35), Android 16 (API 36), Android 17 (API 37)
     - **Samsung One UI**: One UI 5 (Android 13), One UI 6 / 6.1 (Android 14), One UI 7 (Android 15), One UI 8 / 8.5 (Android 16), One UI 9 (Android 17)
   - Full **Android 14–17 `MediaProjection`** lifecycle compliance (including **Single-App zero-flicker capture**), **100% 16 KB page-size alignment** across all 9 native libraries, display cutout support, foldable/orientation resize recovery, Samsung Edge Panel safe-zone placement, and 1-tap Unrestricted Battery shortcut.

## Building from Source

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build debug & release APKs
./gradlew assembleDebug assembleRelease
```

## Installing on Your Phone

1. Download [`LingoLens-v1.2.0.apk`](https://github.com/teakfool/LingoLens/raw/main/releases/LingoLens-v1.2.0.apk) on your Android / Samsung Galaxy phone and tap it to install (installs directly over `v1.1.0`).
2. Open **LingoLens**, grant **Draw Over Other Apps** and **Notifications**, and optionally tap **Optimize** under Unrestricted Battery on Samsung One UI.
3. Under the **Languages** tab, select **Persian (Farsi)**, **Auto-Detect**, or any of the 54 supported languages and download its offline pack (or tap **Download Core Asian Pack**).
4. Under the **Style** tab (or live inside the floating bubble), pick **Seamless Color-Match** or **100% Solid** opacity plus your preferred font family, weight, color, and outline for crystal-clear reading.
5. Tap **Start Live Overlay & Floating Widget** — on Android 14–17 / One UI 6–9, choosing **"A single app"** gives zero-flicker live tracking over your browser or game, while **"Entire screen"** translates across all apps.

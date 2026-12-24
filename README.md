# LingoLens — Live Screen Overlay Translator for Android & Samsung One UI

**LingoLens** is a native Android Kotlin live screen-translation overlay designed for reading foreign-language articles and playing foreign-language mobile games without ever leaving your browser or game.

## Direct Android APK Download

- **[Download `LingoLens-v1.3.0.apk` (48 MB, ARM64, signed & 16 KB aligned — Zero-Overlap Tight Game UI, Adjustable Bubbles & 60Hz Smooth Scroll Tracking)](https://github.com/teakfool/LingoLens/raw/main/releases/LingoLens-v1.3.0.apk)**
- **SHA-256:** `69285b1f734f3e8d797ee3d67b87dc6aedad5f4b0a4a009e5728b09901390f9e`
- *Signed with the same keystore as `v1.1.0` and `v1.2.0` — installs directly as an in-place upgrade on your phone without losing settings.*

### What's New in v1.3.0
- **Zero-Overlap 2D Pill Layout Engine & Tight Game UI Mode:**
  - Built a neighbor-aware **2D Pill Layout & Collision Solver (`OverlayLayoutSolver`)** that calculates safe horizontal & vertical lanes between adjacent buttons *before* typography fitting and runs fast iterative 2D de-confliction so side-by-side game buttons and tightly stacked lines never smother or overlap each other.
  - Added **3 Bubble Fit Modes** (**Tight / Game UI** [new default], **Balanced**, **Large / Reading**), an **Adjustable Bubble Size** slider (`70%–135%`), **Auto-Condensed** narrow-button typography, and a 1-tap **Clutter / Fine-Print Filter** (`All / No Tiny / Major`) to instantly hide microscopic bottom-of-screen game legal/ICP footnotes — all adjustable live inside the floating widget!
  - Added **Tighter UI Translations (`UiTextCompactor`)** to clean stray OCR quotes, collapse duplicate phrase echoes, and shorten verbose labels on compact buttons.
- **Sharper Game OCR & `AUTO` Chinese-vs-Japanese Fix:**
  - Fixed `AUTO` mode running Japanese OCR on Simplified Chinese game screens (now automatically checks `CHINESE` OCR when Hanzi has zero Hiragana/Katakana and locks onto Chinese immediately).
  - Added background-aware same-line OCR fragment merging so continuous sentences don't split into colliding pills while separate game buttons stay cleanly isolated.
  - Raised OCR snapshot resolution to **720p** (copied only on OCR frames, never on scroll frames) for sharper recognition of stylized golden game buttons and HUD labels.
- **Silky-Smooth Zero-Chop Scroll Tracking (50–60 Hz Optical Flow + 120 Hz Glide):**
  - Replaced full-frame Bitmap copies during scroll with **zero-copy direct `RGBA_8888` `ByteBuffer` luma extraction** + **10× faster 1D-projection + local sub-pixel optical flow** (<2 ms/frame), enabling smooth **50–60 Hz** motion sampling with lower CPU & battery draw.
  - Fixed the **velocity prediction double-counting bug** in `TextTrackManager` (keeping `targetBox` as the pure measured anchor with non-mutating visual lead), eliminating overshoot and snap-back during scrolls.
  - Deferred disruptive Full-Screen stealth OCR hides while actively scrolling so pills never blink mid-scroll.

### Previous Highlights in v1.2.0 & v1.1.0
- **All 54 Languages Offline (v1.2.0):** Bundled 16 KB-aligned **Tesseract 5.5.1** (`fas`, `ara`, `tha`, `rus` pre-bundled + auto-download for 11 more scripts) alongside bundled 5-script **ML Kit v2** — Persian (Farsi), Arabic, Thai, Russian, Urdu, Indic, Cyrillic, Greek, Hebrew, and all major Asian/world languages work offline with zero API keys.
- **Full Font & Zero-Bleed Cover Customization (v1.2.0):** Up to **100% Solid** opacity, **Seamless Color-Match**, 5 font families, 5 variable weights (400–800), 7 text colors, and 2-pass rounded stroke outlines.
- **Samsung Galaxy S25 Ultra / Android 17 / One UI 9.0 Hardening (v1.1.0):** In-place `VirtualDisplay.resize()`, Adreno stride-safe pixel copy, 64-point static screen sleep, `WindowContext(TYPE_APPLICATION_OVERLAY)`, and 100% 16 KB ELF alignment.

## Key Capabilities

1. **Launchable App + Draggable Floating Customization Widget**
   - Unobtrusive edge-snapping floating orb (`AUTO`, `JA`, `ZH`, `KO`, `FA`, `AR`, etc.) that dims automatically when idle so it stays out of your way.
   - **Single tap** expands a scrollable live customization drawer over your browser/game (switch language, cover theme, 100% Solid opacity toggle, Text Size, **Bubble Size (`70–135%`)**, **Fit (`Tight/Balanced/Large`)**, **Hide (`All/No Tiny/Major`)**, **Short UI labels**, Font / Weight / Color / Outline, granularity, Focus Box crop, or fluid tracking speed on the fly).
   - **Double tap** instantly pauses/resumes all translations.
2. **Non-Impeding Pass-Through Overlay**
   - Uses `TYPE_APPLICATION_OVERLAY` with `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_LAYOUT_IN_SCREEN` so every tap, scroll, pinch-zoom, and game joystick swipe passes directly through the translated text.
3. **In-Place Zero-Bleed, Zero-Overlap Translated Covers**
   - Recognizes on-screen text and renders each translated English pill cleanly over the original foreign word, button, or line using neighbor-aware 2D collision separation, opaque/seamless covers, crisp rounded text outlines, and auto-fit typography.
4. **Hybrid 60–120 FPS Zero-Copy Fluid Text Tracking Engine**
   - **Zero-Copy 1D-Projection + Sub-Pixel Optical Flow (`FrameMotionEstimator`)**: Extracts luma straight from `Image.Plane` without copying Bitmaps, running 50–60 Hz masked optical flow during active scrolls and dropping to low-power sleep when static.
   - **Persistent Multi-Object Tracker (`TextTrackManager`)**: Compensates async OCR latency, extrapolates cleanly without double-counting velocity, avoids self-capture echo loops, and drives critically-damped interpolation synced to `Choreographer`.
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

1. Download [`LingoLens-v1.3.0.apk`](https://github.com/teakfool/LingoLens/raw/main/releases/LingoLens-v1.3.0.apk) on your Android / Samsung Galaxy phone and tap it to install (installs directly over `v1.1.0` / `v1.2.0`).
2. Open **LingoLens**, grant **Draw Over Other Apps** and **Notifications**, and optionally tap **Optimize** under Unrestricted Battery on Samsung One UI.
3. Under the **Languages** tab, select **Auto-Detect**, **Chinese**, **Japanese**, **Persian (Farsi)**, or any of the 54 supported languages and download its offline pack (or tap **Download Core Asian Pack**).
4. Under the **Style** tab (or live inside the floating bubble), adjust **Bubble Size**, **Fit (`Tight / Balanced / Large`)**, **Hide (`All / No Tiny / Major`)**, **Seamless Color-Match / 100% Solid** opacity, and font customization for crystal-clear reading on tight game screens.
5. Tap **Start Live Overlay & Floating Widget** — on Android 14–17 / One UI 6–9, choosing **"A single app"** gives zero-flicker live tracking over your browser or game, while **"Entire screen"** translates across all apps.

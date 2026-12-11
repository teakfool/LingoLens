package com.lingolens.overlay.model

import android.graphics.Color
import android.graphics.RectF

/**
 * Visual styling presets for translated text pills overlaid on live content.
 */
enum class OverlayThemePreset(
    val displayName: String,
    val shortName: String,
    val description: String
) {
    NATIVE_SEAMLESS_COVER(
        displayName = "Seamless Color-Match (No Bleed)",
        shortName = "Seamless",
        description = "Samples exact background color behind each word and draws an opaque matching cover with high-contrast text — zero text bleed-through."
    ),
    ADAPTIVE_FROSTED(
        displayName = "Adaptive Grey (Auto)",
        shortName = "Auto Grey",
        description = "Samples screen brightness behind each word: solid/tinted charcoal + crisp white text on dark scenes, silver-grey + black text on light pages."
    ),
    SOLID_DARK_SLATE(
        displayName = "Solid Charcoal + Crisp Text",
        shortName = "Solid Dark",
        description = "Opaque dark charcoal cover that completely blocks underlying text bleed-through — crispest readability on games & web."
    ),
    FROSTED_DARK_GREY(
        displayName = "Translucent Charcoal + White",
        shortName = "Dark Grey",
        description = "High-opacity dark grey pill with white text and crisp stroke outline."
    ),
    FROSTED_LIGHT_GREY(
        displayName = "Light Silver + Jet Black",
        shortName = "Light Grey",
        description = "Clean silver-grey pill with deep jet-black text — ideal for bright web articles & manga."
    ),
    GAMING_HIGH_CONTRAST(
        displayName = "Gaming High Contrast",
        shortName = "Game HC",
        description = "Deep opaque obsidian backdrop with bold outlined text and bright border to cut through busy game VFX."
    ),
    MINIMAL_SUBTITLE(
        displayName = "Minimal Outlined Subtitles",
        shortName = "Minimal",
        description = "Lighter smoke backing paired with heavy crisp text outlines so letters stay readable without heavy boxes."
    )
}

/**
 * Font family choices for translated overlay typography.
 */
enum class OverlayFontFamily(val displayName: String, val shortName: String) {
    SANS_CLEAN("Clean Sans-Serif", "Sans"),
    CONDENSED("Condensed (Fits More Text)", "Condensed"),
    SERIF("Editorial Serif", "Serif"),
    MONOSPACE("Gaming Monospace", "Mono"),
    ROUNDED("Soft Casual", "Casual")
}

/**
 * True variable font weight (400–800) supported natively on Android 13–17.
 */
enum class OverlayFontWeight(val displayName: String, val shortName: String, val weightValue: Int) {
    REGULAR("Regular (400)", "Regular", 400),
    MEDIUM("Medium (500)", "Medium", 500),
    SEMI_BOLD("Semi-Bold (600)", "SemiBold", 600),
    BOLD("Bold (700)", "Bold", 700),
    EXTRA_BOLD("Extra Bold (800)", "ExtraBold", 800)
}

/**
 * Custom translated text color presets (Auto adapts to dark vs light backdrop).
 */
enum class OverlayTextColor(val displayName: String, val shortName: String, val argb: Int?) {
    AUTO_CONTRAST("Auto Contrast (White / Black)", "Auto", null),
    PURE_WHITE("Pure White", "White", 0xFFFFFFFF.toInt()),
    WARM_CREAM("Warm Cream (Easy Eyes)", "Cream", 0xFFFEF3C7.toInt()),
    SOFT_YELLOW("Subtitle Yellow", "Yellow", 0xFFFDE047.toInt()),
    CYAN_ICE("Cyan Ice", "Cyan", 0xFF7DD3FC.toInt()),
    MINT_GREEN("Mint Green", "Mint", 0xFF86EFAC.toInt()),
    JET_BLACK("Jet Black", "Black", 0xFF0A0C12.toInt())
}

/**
 * Crisp two-pass stroke outline drawn behind text glyphs so letters never blend into background text.
 */
enum class TextOutlineStyle(val displayName: String, val shortName: String, val strokeDp: Float) {
    NONE("None", "Off", 0f),
    CRISP("Crisp Outline", "Crisp", 1.8f),
    HEAVY("Heavy Outline (Games)", "Heavy", 3.0f)
}

/**
 * Controls how OCR text hierarchy is grouped into floating translation pills.
 */
enum class TextGranularity(val displayName: String, val shortName: String) {
    LINE("Line-by-Line (Balanced)", "Line"),
    BLOCK("Paragraph / Dialogue Box", "Block"),
    WORD("Word-by-Word (Exact)", "Word")
}

/**
 * Balances fluid motion-tracking accuracy against battery life on 120 Hz displays (e.g. S25 Ultra).
 * All profiles automatically enter Active Motion Burst mode (~30 Hz) ONLY while pixels are moving,
 * and drop to [idlePollIntervalMs] with zero optical-flow/OCR work when the screen is static.
 */
enum class TrackingProfile(
    val displayName: String,
    val shortName: String,
    val ocrIntervalMs: Long,
    val activeMotionIntervalMs: Long,
    val idlePollIntervalMs: Long,
    val springStiffness: Float,
    val sceneChangeThreshold: Float
) {
    BALANCED(
        displayName = "Balanced Fluid (Recommended)",
        shortName = "Balanced",
        ocrIntervalMs = 580L,
        activeMotionIntervalMs = 34L, // ~30 Hz during scroll/motion, drops to 300ms when static!
        idlePollIntervalMs = 300L,
        springStiffness = 34f,
        sceneChangeThreshold = 0.055f
    ),
    GAMING_FLUID(
        displayName = "Ultra-Fluid Gaming (Fast Lock)",
        shortName = "Fluid",
        ocrIntervalMs = 400L,
        activeMotionIntervalMs = 26L, // ~38 Hz during active game motion!
        idlePollIntervalMs = 220L,
        springStiffness = 44f,
        sceneChangeThreshold = 0.045f
    ),
    BATTERY_SAVER(
        displayName = "Ultra Low Battery (Reading)",
        shortName = "Eco",
        ocrIntervalMs = 1100L,
        activeMotionIntervalMs = 66L,
        idlePollIntervalMs = 450L,
        springStiffness = 24f,
        sceneChangeThreshold = 0.08f
    )
}

/**
 * Screen capture feedback-prevention strategy.
 */
enum class CaptureStrategy(val displayName: String, val shortName: String) {
    AUTO_SMART("Auto Smart (Zero-Flicker Single-App / Stealth Full-Screen)", "Auto"),
    SINGLE_APP_PURE("Single-App Pure (No Hide Flicker)", "Single App"),
    FULL_SCREEN_STEALTH("Full-Screen Stealth Refresh", "Full Screen")
}

/**
 * Optional normalized [0f..1f] crop region so users can restrict live translation
 * to e.g. a game dialogue box at the bottom of the screen.
 */
data class NormalizedRegion(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val isFullScreen: Boolean
        get() = left <= 0.01f && top <= 0.01f && right >= 0.99f && bottom >= 0.99f

    fun toScreenRect(screenWidth: Int, screenHeight: Int): RectF = RectF(
        left.coerceIn(0f, 1f) * screenWidth,
        top.coerceIn(0f, 1f) * screenHeight,
        right.coerceIn(0f, 1f) * screenWidth,
        bottom.coerceIn(0f, 1f) * screenHeight
    )
}

/**
 * All user-customizable live overlay preferences persisted via DataStore
 * and editable live from both the main app and the floating widget.
 */
data class OverlayConfig(
    val sourceLanguageCode: String = LanguageCatalog.AUTO_DETECT_CODE,
    val targetLanguageCode: String = "en",
    val autoDetectPrimaryAsiaScript: OcrScript = OcrScript.JAPANESE,
    val themePreset: OverlayThemePreset = OverlayThemePreset.ADAPTIVE_FROSTED,
    val backgroundOpacity: Float = 0.95f, // 0.20f .. 1.00f (default 95% prevents bleed-through!)
    val fontFamily: OverlayFontFamily = OverlayFontFamily.SANS_CLEAN,
    val fontWeight: OverlayFontWeight = OverlayFontWeight.SEMI_BOLD,
    val textColor: OverlayTextColor = OverlayTextColor.AUTO_CONTRAST,
    val outlineStyle: TextOutlineStyle = TextOutlineStyle.CRISP,
    val textScale: Float = 1.0f,          // 0.75f .. 1.45f
    val pillPaddingDp: Float = 5.5f,      // 2f .. 12f extra cover padding over source text
    val cornerRadiusDp: Float = 7f,       // 2f .. 16f
    val granularity: TextGranularity = TextGranularity.LINE,
    val trackingProfile: TrackingProfile = TrackingProfile.BALANCED,
    val captureStrategy: CaptureStrategy = CaptureStrategy.AUTO_SMART,
    val fluidMotionTrackingEnabled: Boolean = true,
    val showBorderGlow: Boolean = true,
    val skipEnglishText: Boolean = true,
    val autoHideWidgetOpacity: Boolean = true,
    val useFocusRegion: Boolean = false,
    val focusRegion: NormalizedRegion = NormalizedRegion(0.05f, 0.60f, 0.95f, 0.94f),
    val cloudVisionApiKey: String = ""
)

/**
 * Single OCR detection produced from a captured screen frame (in screen pixel coordinates).
 */
data class DetectedTextBox(
    val sourceText: String,
    val screenRect: RectF,
    val detectedLanguageTag: String? = null,
    val backgroundLuminance: Float = 0.25f, // 0f = pitch black, 1f = pure white
    val backgroundColorRgb: Int = 0xFF1C2028.toInt(),
    val scriptHint: OcrScript = OcrScript.LATIN
)

/**
 * Persistent tracked overlay element rendered at 60–120 FPS on top of the screen.
 */
data class TrackedOverlay(
    val trackId: Long,
    val sourceText: String,
    val translatedText: String,
    val sourceLangCode: String,
    val targetRect: RectF,
    val displayRect: RectF,
    val backgroundLuminance: Float,
    val backgroundColorRgb: Int,
    val alpha: Float = 0f,
    val targetAlpha: Float = 1f,
    val velocityX: Float = 0f,
    val velocityY: Float = 0f,
    val staleFrames: Int = 0,
    val lastUpdatedMs: Long = 0L
)

/**
 * Live telemetry exposed by [com.lingolens.overlay.service.LiveOverlayService] to UI & widget.
 */
data class ServiceRuntimeState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isSingleAppProjection: Boolean = false,
    val activeTracksCount: Int = 0,
    val detectedLanguageLabel: String = "Auto",
    val lastOcrLatencyMs: Long = 0L,
    val lastMotionDx: Float = 0f,
    val lastMotionDy: Float = 0f,
    val statusMessage: String = "Ready to start",
    val lastError: String? = null
)

package com.lingolens.overlay.model

import android.graphics.RectF

/**
 * Visual styling presets for translated text pills overlaid on live content.
 * Defaults to [ADAPTIVE_FROSTED] which samples underlying pixel luminance behind each
 * word/line to pick translucent dark-grey + white text or light-grey + black text automatically.
 */
enum class OverlayThemePreset(
    val displayName: String,
    val shortName: String,
    val description: String
) {
    ADAPTIVE_FROSTED(
        displayName = "Adaptive Grey (Auto)",
        shortName = "Auto Grey",
        description = "Samples screen brightness behind each word: frosted charcoal + white text on dark scenes, translucent silver-grey + black text on light pages."
    ),
    FROSTED_DARK_GREY(
        displayName = "Translucent Charcoal + White",
        shortName = "Dark Grey",
        description = "Semi-transparent dark grey pill with crisp white text and soft shadow — ideal for games & dark mode."
    ),
    FROSTED_LIGHT_GREY(
        displayName = "Translucent Silver + Black",
        shortName = "Light Grey",
        description = "Soft translucent light grey pill with deep charcoal-black text — ideal for bright web articles & manga."
    ),
    GAMING_HIGH_CONTRAST(
        displayName = "Gaming High Contrast",
        shortName = "Game HC",
        description = "Deeper slate backdrop with crisp bold white text and bright rim border to cut through busy game VFX."
    ),
    MINIMAL_SUBTITLE(
        displayName = "Minimal Glass",
        shortName = "Minimal",
        description = "Ultra-subtle translucent smoke backing with shadowed white text for minimal visual footprint."
    )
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
 * Balances fluid tracking responsiveness against battery life on 120 Hz displays (e.g. S25 Ultra).
 * All profiles automatically drop to [idlePollIntervalMs] with zero optical-flow/OCR work
 * whenever the screen pixels are static.
 */
enum class TrackingProfile(
    val displayName: String,
    val shortName: String,
    val ocrIntervalMs: Long,
    val motionSampleIntervalMs: Long,
    val idlePollIntervalMs: Long,
    val springStiffness: Float,
    val sceneChangeThreshold: Float
) {
    BALANCED(
        displayName = "Balanced (Recommended)",
        shortName = "Balanced",
        ocrIntervalMs = 750L,
        motionSampleIntervalMs = 100L,
        idlePollIntervalMs = 300L,
        springStiffness = 24f,
        sceneChangeThreshold = 0.055f
    ),
    GAMING_FLUID(
        displayName = "Fluid Gaming (Fast Motion)",
        shortName = "Fluid",
        ocrIntervalMs = 480L,
        motionSampleIntervalMs = 60L,
        idlePollIntervalMs = 220L,
        springStiffness = 30f,
        sceneChangeThreshold = 0.045f
    ),
    BATTERY_SAVER(
        displayName = "Ultra Low Battery (Reading)",
        shortName = "Eco",
        ocrIntervalMs = 1300L,
        motionSampleIntervalMs = 180L,
        idlePollIntervalMs = 450L,
        springStiffness = 18f,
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
    val backgroundOpacity: Float = 0.82f, // 0.30f .. 0.96f
    val textScale: Float = 1.0f,          // 0.75f .. 1.40f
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

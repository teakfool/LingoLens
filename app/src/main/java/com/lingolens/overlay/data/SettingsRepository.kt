package com.lingolens.overlay.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lingolens.overlay.model.BubbleSizeMode
import com.lingolens.overlay.model.CaptureStrategy
import com.lingolens.overlay.model.ClutterFilterMode
import com.lingolens.overlay.model.LanguageCatalog
import com.lingolens.overlay.model.NormalizedRegion
import com.lingolens.overlay.model.OcrScript
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.OverlayFontFamily
import com.lingolens.overlay.model.OverlayFontWeight
import com.lingolens.overlay.model.OverlayTextColor
import com.lingolens.overlay.model.OverlayThemePreset
import com.lingolens.overlay.model.TextGranularity
import com.lingolens.overlay.model.TextOutlineStyle
import com.lingolens.overlay.model.TrackingProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val Context.overlayDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lingolens_overlay_prefs"
)

class SettingsRepository(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private object Keys {
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val AUTO_ASIA_SCRIPT = stringPreferencesKey("auto_asia_script")
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val BG_OPACITY = floatPreferencesKey("bg_opacity")
        val FONT_FAMILY = stringPreferencesKey("font_family")
        val FONT_WEIGHT = stringPreferencesKey("font_weight")
        val TEXT_COLOR = stringPreferencesKey("text_color")
        val OUTLINE_STYLE = stringPreferencesKey("outline_style")
        val TEXT_SCALE = floatPreferencesKey("text_scale")
        val BUBBLE_SIZE_MODE = stringPreferencesKey("bubble_size_mode")
        val BUBBLE_WIDTH_SCALE = floatPreferencesKey("bubble_width_scale")
        val CLUTTER_FILTER = stringPreferencesKey("clutter_filter")
        val CONCISE_UI_MODE = booleanPreferencesKey("concise_ui_mode")
        val PILL_PADDING = floatPreferencesKey("pill_padding")
        val CORNER_RADIUS = floatPreferencesKey("corner_radius")
        val GRANULARITY = stringPreferencesKey("granularity")
        val TRACKING_PROFILE = stringPreferencesKey("tracking_profile")
        val CAPTURE_STRATEGY = stringPreferencesKey("capture_strategy")
        val FLUID_MOTION = booleanPreferencesKey("fluid_motion")
        val SHOW_BORDER = booleanPreferencesKey("show_border")
        val SKIP_ENGLISH = booleanPreferencesKey("skip_english")
        val AUTO_HIDE_WIDGET = booleanPreferencesKey("auto_hide_widget")
        val USE_FOCUS_REGION = booleanPreferencesKey("use_focus_region")
        val REGION_LEFT = floatPreferencesKey("region_left")
        val REGION_TOP = floatPreferencesKey("region_top")
        val REGION_RIGHT = floatPreferencesKey("region_right")
        val REGION_BOTTOM = floatPreferencesKey("region_bottom")
        val CLOUD_VISION_KEY = stringPreferencesKey("cloud_vision_key")
    }

    val configFlow: StateFlow<OverlayConfig> = context.overlayDataStore.data
        .map { prefs ->
            OverlayConfig(
                sourceLanguageCode = prefs[Keys.SOURCE_LANG] ?: LanguageCatalog.AUTO_DETECT_CODE,
                targetLanguageCode = "en",
                autoDetectPrimaryAsiaScript = parseEnum(prefs[Keys.AUTO_ASIA_SCRIPT], OcrScript.JAPANESE),
                themePreset = parseEnum(prefs[Keys.THEME_PRESET], OverlayThemePreset.ADAPTIVE_FROSTED),
                backgroundOpacity = (prefs[Keys.BG_OPACITY] ?: 0.95f).coerceIn(0.20f, 1.00f),
                fontFamily = parseEnum(prefs[Keys.FONT_FAMILY], OverlayFontFamily.SANS_CLEAN),
                fontWeight = parseEnum(prefs[Keys.FONT_WEIGHT], OverlayFontWeight.SEMI_BOLD),
                textColor = parseEnum(prefs[Keys.TEXT_COLOR], OverlayTextColor.AUTO_CONTRAST),
                outlineStyle = parseEnum(prefs[Keys.OUTLINE_STYLE], TextOutlineStyle.CRISP),
                textScale = (prefs[Keys.TEXT_SCALE] ?: 1.0f).coerceIn(0.75f, 1.45f),
                bubbleSizeMode = parseEnum(prefs[Keys.BUBBLE_SIZE_MODE], BubbleSizeMode.COMPACT_TIGHT),
                bubbleWidthScale = (prefs[Keys.BUBBLE_WIDTH_SCALE] ?: 1.0f).coerceIn(0.70f, 1.35f),
                clutterFilter = parseEnum(prefs[Keys.CLUTTER_FILTER], ClutterFilterMode.SHOW_ALL),
                conciseUiMode = prefs[Keys.CONCISE_UI_MODE] ?: true,
                pillPaddingDp = (prefs[Keys.PILL_PADDING] ?: 4.5f).coerceIn(1.5f, 10f),
                cornerRadiusDp = (prefs[Keys.CORNER_RADIUS] ?: 6f).coerceIn(2f, 16f),
                granularity = parseEnum(prefs[Keys.GRANULARITY], TextGranularity.LINE),
                trackingProfile = parseEnum(prefs[Keys.TRACKING_PROFILE], TrackingProfile.BALANCED),
                captureStrategy = parseEnum(prefs[Keys.CAPTURE_STRATEGY], CaptureStrategy.AUTO_SMART),
                fluidMotionTrackingEnabled = prefs[Keys.FLUID_MOTION] ?: true,
                showBorderGlow = prefs[Keys.SHOW_BORDER] ?: true,
                skipEnglishText = prefs[Keys.SKIP_ENGLISH] ?: true,
                autoHideWidgetOpacity = prefs[Keys.AUTO_HIDE_WIDGET] ?: true,
                useFocusRegion = prefs[Keys.USE_FOCUS_REGION] ?: false,
                focusRegion = NormalizedRegion(
                    left = prefs[Keys.REGION_LEFT] ?: 0.05f,
                    top = prefs[Keys.REGION_TOP] ?: 0.60f,
                    right = prefs[Keys.REGION_RIGHT] ?: 0.95f,
                    bottom = prefs[Keys.REGION_BOTTOM] ?: 0.94f
                ),
                cloudVisionApiKey = prefs[Keys.CLOUD_VISION_KEY] ?: ""
            )
        }
        .stateIn(scope, SharingStarted.Eagerly, OverlayConfig())

    val currentConfig: OverlayConfig
        get() = configFlow.value

    fun update(transform: (OverlayConfig) -> OverlayConfig) {
        val next = transform(configFlow.value)
        scope.launch {
            context.overlayDataStore.edit { prefs ->
                prefs[Keys.SOURCE_LANG] = next.sourceLanguageCode
                prefs[Keys.AUTO_ASIA_SCRIPT] = next.autoDetectPrimaryAsiaScript.name
                prefs[Keys.THEME_PRESET] = next.themePreset.name
                prefs[Keys.BG_OPACITY] = next.backgroundOpacity.coerceIn(0.20f, 1.00f)
                prefs[Keys.FONT_FAMILY] = next.fontFamily.name
                prefs[Keys.FONT_WEIGHT] = next.fontWeight.name
                prefs[Keys.TEXT_COLOR] = next.textColor.name
                prefs[Keys.OUTLINE_STYLE] = next.outlineStyle.name
                prefs[Keys.TEXT_SCALE] = next.textScale.coerceIn(0.75f, 1.45f)
                prefs[Keys.BUBBLE_SIZE_MODE] = next.bubbleSizeMode.name
                prefs[Keys.BUBBLE_WIDTH_SCALE] = next.bubbleWidthScale.coerceIn(0.70f, 1.35f)
                prefs[Keys.CLUTTER_FILTER] = next.clutterFilter.name
                prefs[Keys.CONCISE_UI_MODE] = next.conciseUiMode
                prefs[Keys.PILL_PADDING] = next.pillPaddingDp.coerceIn(1.5f, 10f)
                prefs[Keys.CORNER_RADIUS] = next.cornerRadiusDp.coerceIn(2f, 16f)
                prefs[Keys.GRANULARITY] = next.granularity.name
                prefs[Keys.TRACKING_PROFILE] = next.trackingProfile.name
                prefs[Keys.CAPTURE_STRATEGY] = next.captureStrategy.name
                prefs[Keys.FLUID_MOTION] = next.fluidMotionTrackingEnabled
                prefs[Keys.SHOW_BORDER] = next.showBorderGlow
                prefs[Keys.SKIP_ENGLISH] = next.skipEnglishText
                prefs[Keys.AUTO_HIDE_WIDGET] = next.autoHideWidgetOpacity
                prefs[Keys.USE_FOCUS_REGION] = next.useFocusRegion
                prefs[Keys.REGION_LEFT] = next.focusRegion.left.coerceIn(0f, 0.95f)
                prefs[Keys.REGION_TOP] = next.focusRegion.top.coerceIn(0f, 0.95f)
                prefs[Keys.REGION_RIGHT] = next.focusRegion.right.coerceIn(0.05f, 1f)
                prefs[Keys.REGION_BOTTOM] = next.focusRegion.bottom.coerceIn(0.05f, 1f)
                prefs[Keys.CLOUD_VISION_KEY] = next.cloudVisionApiKey.trim()
            }
        }
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw == null) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }
}

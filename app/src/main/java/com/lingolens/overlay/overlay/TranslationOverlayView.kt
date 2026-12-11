package com.lingolens.overlay.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Choreographer
import android.view.View
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.OverlayFontFamily
import com.lingolens.overlay.model.OverlayFontWeight
import com.lingolens.overlay.model.OverlayThemePreset
import com.lingolens.overlay.model.TextOutlineStyle
import com.lingolens.overlay.model.TrackedOverlay
import com.lingolens.overlay.tracking.TextTrackManager
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% touch pass-through overlay canvas synced to the display refresh rate (60Hz / 120Hz)
 * via [Choreographer]. Renders translated English text directly on top of the tracked
 * foreign words/lines using opaque/frosted covers, Seamless Color-Match, variable typography,
 * and crisp two-pass stroke outlines so underlying foreign text never bleeds through.
 */
class TranslationOverlayView(
    context: Context,
    private val trackManager: TextTrackManager
) : View(context) {

    @Volatile
    private var config: OverlayConfig = OverlayConfig()

    @Volatile
    private var stealthHidden: Boolean = false

    @Volatile
    private var paused: Boolean = false

    private var choreographerRunning = false
    private var lastFrameNanos = 0L

    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(145, 56, 189, 248) // Subtle cyan focus brackets
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)
    }
    private val strokeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)
    }

    private var cachedFontFamily: OverlayFontFamily? = null
    private var cachedFontWeight: OverlayFontWeight? = null
    private var cachedTypeface: Typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)

    private val pillRect = RectF()

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!choreographerRunning) return
            val dtSec = if (lastFrameNanos == 0L) {
                0.016f
            } else {
                ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            }
            lastFrameNanos = frameTimeNanos

            val stiffness = if (config.fluidMotionTrackingEnabled) {
                config.trackingProfile.springStiffness
            } else {
                80f // Fast snap mode
            }

            val stillAnimating = trackManager.stepAnimation(dtSec, stiffness)
            invalidate()

            if (stillAnimating && !paused) {
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                choreographerRunning = false
                lastFrameNanos = 0L
            }
        }
    }

    fun updateConfig(newConfig: OverlayConfig) {
        config = newConfig
        postInvalidateOnAnimation()
    }

    fun setPaused(isPaused: Boolean) {
        paused = isPaused
        if (isPaused) {
            stopChoreographer()
        } else {
            kickAnimationLoop()
        }
        postInvalidateOnAnimation()
    }

    /**
     * Used exclusively during brief 1-vsync clean frame captures in Full-Screen mode
     * so MediaProjection captures the clean underlying browser/game text without our pills.
     */
    fun setStealthHidden(hidden: Boolean) {
        if (stealthHidden != hidden) {
            stealthHidden = hidden
            visibility = if (hidden) INVISIBLE else VISIBLE
            invalidate()
        }
    }

    fun kickAnimationLoop() {
        post {
            if (paused || stealthHidden) return@post
            if (!choreographerRunning) {
                choreographerRunning = true
                lastFrameNanos = 0L
                Choreographer.getInstance().postFrameCallback(frameCallback)
            }
            invalidate()
        }
    }

    fun stopChoreographer() {
        choreographerRunning = false
        lastFrameNanos = 0L
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    override fun onDetachedFromWindow() {
        stopChoreographer()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (stealthHidden || paused) return

        val currentConfig = config
        val canvasW = width.toFloat()
        val canvasH = height.toFloat()
        if (canvasW <= 0f || canvasH <= 0f) return

        // Draw subtle Focus Box corner brackets when Focus Region mode is active
        if (currentConfig.useFocusRegion && !currentConfig.focusRegion.isFullScreen) {
            drawFocusBrackets(canvas, currentConfig.focusRegion.toScreenRect(width, height))
        }

        val items = trackManager.snapshotRenderables()
        if (items.isEmpty()) return

        val resolvedTypeface = resolveTypeface(currentConfig.fontFamily, currentConfig.fontWeight)
        textPaint.typeface = resolvedTypeface
        strokeTextPaint.typeface = resolvedTypeface

        val cornerRadiusPx = currentConfig.cornerRadiusDp * density
        val padH = currentConfig.pillPaddingDp.coerceIn(2f, 12f) * density
        val padV = max(3f * density, currentConfig.pillPaddingDp.coerceIn(2f, 12f) * 0.68f * density)

        for (item in items) {
            drawTranslatedPill(
                canvas = canvas,
                item = item,
                cfg = currentConfig,
                canvasW = canvasW,
                canvasH = canvasH,
                cornerRadiusPx = cornerRadiusPx,
                padH = padH,
                padV = padV
            )
        }
    }

    private fun resolveTypeface(family: OverlayFontFamily, weight: OverlayFontWeight): Typeface {
        if (cachedFontFamily == family && cachedFontWeight == weight) {
            return cachedTypeface
        }
        val base = when (family) {
            OverlayFontFamily.SANS_CLEAN -> Typeface.SANS_SERIF
            OverlayFontFamily.CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
            OverlayFontFamily.SERIF -> Typeface.SERIF
            OverlayFontFamily.MONOSPACE -> Typeface.MONOSPACE
            OverlayFontFamily.ROUNDED -> Typeface.create("casual", Typeface.NORMAL)
        }
        val created = Typeface.create(base, weight.weightValue, false)
        cachedFontFamily = family
        cachedFontWeight = weight
        cachedTypeface = created
        return created
    }

    private fun drawTranslatedPill(
        canvas: Canvas,
        item: TrackedOverlay,
        cfg: OverlayConfig,
        canvasW: Float,
        canvasH: Float,
        cornerRadiusPx: Float,
        padH: Float,
        padV: Float
    ) {
        val box = item.displayRect
        val rawW = max(20f * density, box.width())
        val rawH = max(14f * density, box.height())

        // Allow moderate horizontal expansion when English is longer than compact CJK/Persian glyphs,
        // while staying centered directly over the source text box.
        val minPillW = rawW + padH * 2f
        val maxPillW = min(canvasW - 12f * density, max(minPillW * 1.48f, rawW + 84f * density))
        val targetTextAreaW = max(16f * density, minPillW - padH * 2f)

        val palette = resolvePalette(cfg, item.backgroundLuminance, item.backgroundColorRgb)
        val masterAlpha = item.alpha.coerceIn(0f, 1f)

        val resolvedTextColor = cfg.textColor.argb ?: palette.autoTextColor
        val effectiveOutline = if (cfg.themePreset == OverlayThemePreset.MINIMAL_SUBTITLE &&
            cfg.outlineStyle == TextOutlineStyle.NONE
        ) {
            TextOutlineStyle.CRISP
        } else {
            cfg.outlineStyle
        }
        val strokePx = effectiveOutline.strokeDp * density

        textPaint.color = resolvedTextColor
        textPaint.alpha = (255 * masterAlpha).roundToInt().coerceIn(0, 255)

        if (strokePx <= 0f && palette.useSoftShadow) {
            val shadowColor = if (colorLuminance(resolvedTextColor) >= 0.42f) {
                Color.argb((175 * masterAlpha).roundToInt(), 0, 0, 0)
            } else {
                Color.argb((130 * masterAlpha).roundToInt(), 255, 255, 255)
            }
            textPaint.setShadowLayer(2.0f * density, 0f, 0.8f * density, shadowColor)
        } else {
            textPaint.clearShadowLayer()
        }

        val strokeExtraW = if (strokePx > 0f) ceil(strokePx).toInt() else 0
        val fitted = fitTextLayout(
            text = item.translatedText,
            preferredWidth = targetTextAreaW,
            maxWidth = max(targetTextAreaW, maxPillW - padH * 2f - strokeExtraW),
            boxHeight = rawH,
            textScale = cfg.textScale,
            extraLayoutPadPx = strokeExtraW
        )

        val actualTextW = fitted.actualWidth + strokeExtraW
        val actualTextH = fitted.layout.height.toFloat() + strokeExtraW * 0.4f

        val pillW = max(minPillW, actualTextW + padH * 2f).coerceAtMost(canvasW - 8f * density)
        val pillH = max(rawH + padV * 1.6f, actualTextH + padV * 2f)

        val centerX = box.centerX()
        val centerY = box.centerY()

        var left = centerX - pillW * 0.5f
        var top = centerY - pillH * 0.5f
        left = left.coerceIn(4f * density, max(4f * density, canvasW - pillW - 4f * density))
        top = top.coerceIn(4f * density, max(4f * density, canvasH - pillH - 4f * density))

        pillRect.set(left, top, left + pillW, top + pillH)

        // Draw opaque or translucent backdrop cover (100% opacity = exact 255 alpha -> ZERO bleed-through!)
        val bgAlpha = (255f * palette.effectiveOpacity * masterAlpha)
            .roundToInt().coerceIn(0, 255)
        bgPaint.color = Color.argb(
            bgAlpha,
            Color.red(palette.bgRgb),
            Color.green(palette.bgRgb),
            Color.blue(palette.bgRgb)
        )
        canvas.drawRoundRect(pillRect, cornerRadiusPx, cornerRadiusPx, bgPaint)

        // Optional crisp hairline border for readability over noisy game visuals
        if (cfg.showBorderGlow && palette.borderAlpha > 0) {
            val borderAlpha = (palette.borderAlpha * masterAlpha).roundToInt().coerceIn(0, 255)
            borderPaint.color = Color.argb(
                borderAlpha,
                Color.red(palette.borderRgb),
                Color.green(palette.borderRgb),
                Color.blue(palette.borderRgb)
            )
            canvas.drawRoundRect(pillRect, cornerRadiusPx, cornerRadiusPx, borderPaint)
        }

        // Draw translated text centered inside pill (2-pass rounded stroke outline + crisp fill)
        canvas.save()
        val textOriginX = pillRect.left + (pillRect.width() - fitted.layout.width) * 0.5f
        val textOriginY = pillRect.top + (pillRect.height() - fitted.layout.height) * 0.5f
        canvas.translate(textOriginX, textOriginY)

        if (strokePx > 0f) {
            val outlineRgb = if (colorLuminance(resolvedTextColor) >= 0.42f) {
                Color.rgb(6, 8, 13)
            } else {
                Color.rgb(248, 250, 252)
            }
            strokeTextPaint.textSize = textPaint.textSize
            strokeTextPaint.strokeWidth = strokePx
            strokeTextPaint.color = outlineRgb
            strokeTextPaint.alpha = (242 * masterAlpha).roundToInt().coerceIn(0, 255)
            val strokeLayout = buildLayout(item.translatedText, fitted.layout.width, strokeTextPaint)
            strokeLayout.draw(canvas)
        }

        fitted.layout.draw(canvas)
        canvas.restore()
    }

    private data class PillPalette(
        val bgRgb: Int,
        val effectiveOpacity: Float,
        val autoTextColor: Int,
        val borderRgb: Int,
        val borderAlpha: Int,
        val useSoftShadow: Boolean
    )

    private fun resolvePalette(
        cfg: OverlayConfig,
        bgLuminance: Float,
        sampledBgRgb: Int
    ): PillPalette {
        val userOpacity = cfg.backgroundOpacity.coerceIn(0.20f, 1.00f)

        return when (cfg.themePreset) {
            OverlayThemePreset.NATIVE_SEAMLESS_COVER -> {
                val isLightSurface = bgLuminance > 0.54f
                PillPalette(
                    bgRgb = sampledBgRgb,
                    effectiveOpacity = max(0.96f, userOpacity),
                    autoTextColor = if (isLightSurface) Color.rgb(10, 12, 18) else Color.rgb(252, 253, 255),
                    borderRgb = if (isLightSurface) Color.rgb(100, 116, 139) else Color.rgb(148, 163, 184),
                    borderAlpha = 50,
                    useSoftShadow = !isLightSurface
                )
            }

            OverlayThemePreset.SOLID_DARK_SLATE -> PillPalette(
                bgRgb = Color.rgb(22, 25, 32),
                effectiveOpacity = userOpacity,
                autoTextColor = Color.rgb(252, 253, 255),
                borderRgb = Color.rgb(148, 163, 184),
                borderAlpha = 105,
                useSoftShadow = false
            )

            OverlayThemePreset.GAMING_HIGH_CONTRAST -> PillPalette(
                bgRgb = Color.rgb(14, 17, 24),
                effectiveOpacity = userOpacity,
                autoTextColor = Color.rgb(255, 255, 255),
                borderRgb = Color.rgb(148, 163, 184),
                borderAlpha = 155,
                useSoftShadow = true
            )

            OverlayThemePreset.MINIMAL_SUBTITLE -> PillPalette(
                bgRgb = Color.rgb(20, 23, 30),
                effectiveOpacity = (userOpacity * 0.70f).coerceIn(0.15f, 0.92f),
                autoTextColor = Color.rgb(255, 255, 255),
                borderRgb = Color.rgb(255, 255, 255),
                borderAlpha = 45,
                useSoftShadow = true
            )

            OverlayThemePreset.FROSTED_LIGHT_GREY -> PillPalette(
                bgRgb = Color.rgb(232, 236, 242),
                effectiveOpacity = userOpacity,
                autoTextColor = Color.rgb(12, 15, 22),
                borderRgb = Color.rgb(71, 85, 105),
                borderAlpha = 100,
                useSoftShadow = false
            )

            OverlayThemePreset.FROSTED_DARK_GREY -> PillPalette(
                bgRgb = Color.rgb(28, 32, 40),
                effectiveOpacity = userOpacity,
                autoTextColor = Color.rgb(250, 252, 255),
                borderRgb = Color.rgb(203, 213, 225),
                borderAlpha = 90,
                useSoftShadow = true
            )

            OverlayThemePreset.ADAPTIVE_FROSTED -> {
                if (bgLuminance > 0.57f) {
                    PillPalette(
                        bgRgb = Color.rgb(232, 236, 242),
                        effectiveOpacity = userOpacity,
                        autoTextColor = Color.rgb(12, 15, 22),
                        borderRgb = Color.rgb(71, 85, 105),
                        borderAlpha = 100,
                        useSoftShadow = false
                    )
                } else {
                    PillPalette(
                        bgRgb = Color.rgb(28, 32, 40),
                        effectiveOpacity = userOpacity,
                        autoTextColor = Color.rgb(250, 252, 255),
                        borderRgb = Color.rgb(203, 213, 225),
                        borderAlpha = 90,
                        useSoftShadow = true
                    )
                }
            }
        }
    }

    private fun colorLuminance(argb: Int): Float {
        return (0.299f * Color.red(argb) + 0.587f * Color.green(argb) + 0.114f * Color.blue(argb)) / 255f
    }

    private data class FittedLayout(
        val layout: StaticLayout,
        val actualWidth: Float
    )

    private fun fitTextLayout(
        text: String,
        preferredWidth: Float,
        maxWidth: Float,
        boxHeight: Float,
        textScale: Float,
        extraLayoutPadPx: Int
    ): FittedLayout {
        val minTextPx = spToPx(9.5f) * textScale.coerceAtLeast(0.8f)
        val maxTextPx = (min(boxHeight * 0.80f, spToPx(28f)) * textScale).coerceAtLeast(minTextPx)

        // First try single-line at desired size inside maxWidth
        textPaint.textSize = maxTextPx
        val singleLineWidth = textPaint.measureText(text)
        if (singleLineWidth <= maxWidth) {
            val w = max(1, singleLineWidth.roundToInt() + 2 + extraLayoutPadPx)
            val layout = buildLayout(text, w, textPaint)
            return FittedLayout(layout, singleLineWidth)
        }

        // Otherwise binary-search the largest font size that fits cleanly inside (maxWidth, maxAllowedHeight)
        val maxAllowedH = max(boxHeight * 1.45f, spToPx(18f) * 2.2f)
        val layoutWidth = max(1, maxWidth.roundToInt() + extraLayoutPadPx)

        var low = minTextPx
        var high = maxTextPx
        var bestSize = minTextPx

        repeat(6) {
            val mid = (low + high) * 0.5f
            textPaint.textSize = mid
            val candidate = buildLayout(text, layoutWidth, textPaint)
            if (candidate.height <= maxAllowedH) {
                bestSize = mid
                low = mid
            } else {
                high = mid
            }
        }

        textPaint.textSize = bestSize
        val finalLayout = buildLayout(text, layoutWidth, textPaint)
        var maxLineW = 0f
        for (i in 0 until finalLayout.lineCount) {
            maxLineW = max(maxLineW, finalLayout.getLineWidth(i))
        }
        return FittedLayout(finalLayout, min(maxWidth, max(preferredWidth * 0.6f, maxLineW)))
    }

    private fun buildLayout(text: String, widthPx: Int, paint: TextPaint): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, max(1, widthPx))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.04f)
            .build()
    }

    private fun drawFocusBrackets(canvas: Canvas, rect: RectF) {
        val len = 18f * density
        // Top-left
        canvas.drawLine(rect.left, rect.top, rect.left + len, rect.top, bracketPaint)
        canvas.drawLine(rect.left, rect.top, rect.left, rect.top + len, bracketPaint)
        // Top-right
        canvas.drawLine(rect.right - len, rect.top, rect.right, rect.top, bracketPaint)
        canvas.drawLine(rect.right, rect.top, rect.right, rect.top + len, bracketPaint)
        // Bottom-left
        canvas.drawLine(rect.left, rect.bottom, rect.left + len, rect.bottom, bracketPaint)
        canvas.drawLine(rect.left, rect.bottom - len, rect.left, rect.bottom, bracketPaint)
        // Bottom-right
        canvas.drawLine(rect.right - len, rect.bottom, rect.right, rect.bottom, bracketPaint)
        canvas.drawLine(rect.right, rect.bottom - len, rect.right, rect.bottom, bracketPaint)
    }

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
}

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
import com.lingolens.overlay.model.OverlayThemePreset
import com.lingolens.overlay.model.TrackedOverlay
import com.lingolens.overlay.tracking.TextTrackManager
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% touch pass-through overlay canvas synced to the display refresh rate (60Hz / 120Hz)
 * via [Choreographer]. Renders translated English text directly on top of the tracked
 * foreign words/lines using adaptive translucent grey pills and auto-fit typography.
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
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }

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

        val cornerRadiusPx = currentConfig.cornerRadiusDp * density
        val padH = 5.5f * density
        val padV = 3f * density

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

        // Allow moderate horizontal expansion (up to +35% or screen width) when English
        // translation is longer than compact CJK glyphs, while staying centered on the source word!
        val minPillW = rawW + padH * 2f
        val maxPillW = min(canvasW - 12f * density, max(minPillW * 1.45f, rawW + 76f * density))
        val targetTextAreaW = max(16f * density, minPillW - padH * 2f)

        val palette = resolvePalette(cfg, item.backgroundLuminance)
        val masterAlpha = item.alpha.coerceIn(0f, 1f)

        textPaint.color = palette.textColor
        textPaint.alpha = (255 * masterAlpha).roundToInt().coerceIn(0, 255)
        textPaint.typeface = if (cfg.themePreset == OverlayThemePreset.GAMING_HIGH_CONTRAST) {
            Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        } else {
            Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

        if (palette.useTextShadow) {
            textPaint.setShadowLayer(
                2.4f * density,
                0f,
                1f * density,
                Color.argb((190 * masterAlpha).roundToInt(), 0, 0, 0)
            )
        } else {
            textPaint.clearShadowLayer()
        }

        val fitted = fitTextLayout(
            text = item.translatedText,
            preferredWidth = targetTextAreaW,
            maxWidth = max(targetTextAreaW, maxPillW - padH * 2f),
            boxHeight = rawH,
            textScale = cfg.textScale
        )

        val actualTextW = fitted.actualWidth
        val actualTextH = fitted.layout.height.toFloat()

        val pillW = max(minPillW, actualTextW + padH * 2f).coerceAtMost(canvasW - 8f * density)
        val pillH = max(rawH + padV * 1.4f, actualTextH + padV * 2f)

        val centerX = box.centerX()
        val centerY = box.centerY()

        var left = centerX - pillW * 0.5f
        var top = centerY - pillH * 0.5f
        left = left.coerceIn(4f * density, max(4f * density, canvasW - pillW - 4f * density))
        top = top.coerceIn(4f * density, max(4f * density, canvasH - pillH - 4f * density))

        pillRect.set(left, top, left + pillW, top + pillH)

        // Draw translucent frosted grey pill backdrop
        val bgAlpha = (palette.baseBgAlpha * cfg.backgroundOpacity * masterAlpha)
            .roundToInt().coerceIn(0, 255)
        bgPaint.color = Color.argb(bgAlpha, Color.red(palette.bgRgb), Color.green(palette.bgRgb), Color.blue(palette.bgRgb))
        canvas.drawRoundRect(pillRect, cornerRadiusPx, cornerRadiusPx, bgPaint)

        // Optional crisp hairline border for readability over noisy game visuals
        if (cfg.showBorderGlow) {
            val borderAlpha = (palette.borderAlpha * masterAlpha).roundToInt().coerceIn(0, 255)
            borderPaint.color = Color.argb(
                borderAlpha,
                Color.red(palette.borderRgb),
                Color.green(palette.borderRgb),
                Color.blue(palette.borderRgb)
            )
            canvas.drawRoundRect(pillRect, cornerRadiusPx, cornerRadiusPx, borderPaint)
        }

        // Draw auto-fitted translated text centered inside pill
        canvas.save()
        val textOriginX = pillRect.left + (pillRect.width() - fitted.layout.width) * 0.5f
        val textOriginY = pillRect.top + (pillRect.height() - fitted.layout.height) * 0.5f
        canvas.translate(textOriginX, textOriginY)
        fitted.layout.draw(canvas)
        canvas.restore()
    }

    private data class PillPalette(
        val bgRgb: Int,
        val baseBgAlpha: Int,
        val textColor: Int,
        val borderRgb: Int,
        val borderAlpha: Int,
        val useTextShadow: Boolean
    )

    private fun resolvePalette(cfg: OverlayConfig, bgLuminance: Float): PillPalette {
        val useLightGreyPill = when (cfg.themePreset) {
            OverlayThemePreset.ADAPTIVE_FROSTED -> bgLuminance > 0.57f
            OverlayThemePreset.FROSTED_LIGHT_GREY -> true
            OverlayThemePreset.FROSTED_DARK_GREY,
            OverlayThemePreset.GAMING_HIGH_CONTRAST,
            OverlayThemePreset.MINIMAL_SUBTITLE -> false
        }

        return when (cfg.themePreset) {
            OverlayThemePreset.GAMING_HIGH_CONTRAST -> PillPalette(
                bgRgb = Color.rgb(16, 19, 26),
                baseBgAlpha = 248,
                textColor = Color.rgb(255, 255, 255),
                borderRgb = Color.rgb(148, 163, 184),
                borderAlpha = 130,
                useTextShadow = true
            )
            OverlayThemePreset.MINIMAL_SUBTITLE -> PillPalette(
                bgRgb = Color.rgb(26, 29, 36),
                baseBgAlpha = 185,
                textColor = Color.rgb(250, 252, 255),
                borderRgb = Color.rgb(255, 255, 255),
                borderAlpha = 40,
                useTextShadow = true
            )
            else -> if (useLightGreyPill) {
                // Translucent cool silver-grey pill with crisp near-black text
                PillPalette(
                    bgRgb = Color.rgb(228, 232, 238),
                    baseBgAlpha = 246,
                    textColor = Color.rgb(15, 18, 24),
                    borderRgb = Color.rgb(71, 85, 105),
                    borderAlpha = 95,
                    useTextShadow = false
                )
            } else {
                // Translucent charcoal-grey pill with crisp off-white text
                PillPalette(
                    bgRgb = Color.rgb(30, 34, 42),
                    baseBgAlpha = 242,
                    textColor = Color.rgb(248, 250, 252),
                    borderRgb = Color.rgb(203, 213, 225),
                    borderAlpha = 85,
                    useTextShadow = true
                )
            }
        }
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
        textScale: Float
    ): FittedLayout {
        val minTextPx = spToPx(9.5f) * textScale.coerceAtLeast(0.8f)
        val maxTextPx = (min(boxHeight * 0.80f, spToPx(28f)) * textScale).coerceAtLeast(minTextPx)

        // First try single-line at desired size inside maxWidth
        textPaint.textSize = maxTextPx
        val singleLineWidth = textPaint.measureText(text)
        if (singleLineWidth <= maxWidth) {
            val w = max(1, singleLineWidth.roundToInt() + 2)
            val layout = buildLayout(text, w)
            return FittedLayout(layout, singleLineWidth)
        }

        // Otherwise binary-search the largest font size that fits cleanly inside (maxWidth, maxAllowedHeight)
        val maxAllowedH = max(boxHeight * 1.45f, spToPx(18f) * 2.2f)
        val layoutWidth = max(1, maxWidth.roundToInt())

        var low = minTextPx
        var high = maxTextPx
        var bestSize = minTextPx

        repeat(6) {
            val mid = (low + high) * 0.5f
            textPaint.textSize = mid
            val candidate = buildLayout(text, layoutWidth)
            if (candidate.height <= maxAllowedH) {
                bestSize = mid
                low = mid
            } else {
                high = mid
            }
        }

        textPaint.textSize = bestSize
        val finalLayout = buildLayout(text, layoutWidth)
        var maxLineW = 0f
        for (i in 0 until finalLayout.lineCount) {
            maxLineW = max(maxLineW, finalLayout.getLineWidth(i))
        }
        return FittedLayout(finalLayout, min(maxWidth, max(preferredWidth * 0.6f, maxLineW)))
    }

    private fun buildLayout(text: String, widthPx: Int): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, textPaint, max(1, widthPx))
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

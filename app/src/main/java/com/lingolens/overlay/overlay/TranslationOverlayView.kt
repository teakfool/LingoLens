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
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.View
import com.lingolens.overlay.model.BubbleSizeMode
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.OverlayFontFamily
import com.lingolens.overlay.model.OverlayFontWeight
import com.lingolens.overlay.model.OverlayThemePreset
import com.lingolens.overlay.model.TextOutlineStyle
import com.lingolens.overlay.model.TrackedOverlay
import com.lingolens.overlay.tracking.BoxF
import com.lingolens.overlay.tracking.TextTrackManager
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% touch pass-through overlay canvas synced to the display refresh rate (60Hz / 120Hz)
 * via [Choreographer].
 *
 * v1.3.0 zero-overlap dense-UI rendering pipeline:
 * 1. Filters optional microscopic footnotes via [OverlayConfig.clutterFilter].
 * 2. Computes each box's safe horizontal & vertical lane via [OverlayLayoutSolver.computeAvailableLanes]
 *    so side-by-side game buttons never expand into each other.
 * 3. Shrinks/auto-condenses text cleanly to fit inside its lane + [BubbleSizeMode] + [OverlayConfig.bubbleWidthScale],
 *    cleaning OCR artifacts via [UiTextCompactor].
 * 4. Runs iterative 2D de-overlap relaxation ([OverlayLayoutSolver.resolvePillCollisions]) so no two
 *    rendered pills ever draw on top of each other.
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
    private var cachedCondensedWeight: OverlayFontWeight? = null
    private var cachedCondensedTypeface: Typeface =
        Typeface.create(Typeface.create("sans-serif-condensed", Typeface.NORMAL), 600, false)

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

        val allItems = trackManager.snapshotRenderables()
        if (allItems.isEmpty()) return

        // Instant fine-print clutter filter (hides microscopic legal/ICP footnotes when enabled)
        val minBoxHeightPx = currentConfig.clutterFilter.minBoxHeightDp * density
        val items = if (minBoxHeightPx > 0.5f) {
            allItems.filter { it.displayRect.height() >= minBoxHeightPx }
        } else {
            allItems
        }
        if (items.isEmpty()) return

        val baseTypeface = resolveTypeface(currentConfig.fontFamily, currentConfig.fontWeight)
        val condensedTypeface = resolveCondensedTypeface(currentConfig.fontWeight)

        val bubbleMode = currentConfig.bubbleSizeMode
        val bubbleScale = currentConfig.bubbleWidthScale.coerceIn(0.70f, 1.35f)
        val cornerRadiusPx = (currentConfig.cornerRadiusDp * bubbleMode.padScale.coerceAtLeast(0.75f)) * density
        val rawPad = currentConfig.pillPaddingDp.coerceIn(1.5f, 10f) * bubbleMode.padScale
        val padH = (rawPad * density).coerceAtLeast(2.2f * density)
        val padV = (rawPad * 0.62f * density).coerceAtLeast(1.8f * density)
        val gutterPx = 3.0f * density
        val screenMarginPx = 4.0f * density

        // Pass 1: Compute neighbor-aware safe horizontal/vertical lanes for every pill
        val anchors = items.map { BoxF.fromRectF(it.displayRect) }
        val lanes = OverlayLayoutSolver.computeAvailableLanes(
            anchors = anchors,
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            gutterPx = gutterPx,
            marginPx = screenMarginPx
        )

        // Pass 2: Lay out each pill tightly inside its safe lane + bubble sizing preferences
        val prepared = ArrayList<PreparedPill>(items.size)
        val pillBoxes = ArrayList<BoxF>(items.size)

        for (i in items.indices) {
            val pill = preparePill(
                item = items[i],
                lane = lanes[i],
                cfg = currentConfig,
                baseTypeface = baseTypeface,
                condensedTypeface = condensedTypeface,
                bubbleMode = bubbleMode,
                bubbleScale = bubbleScale,
                canvasW = canvasW,
                canvasH = canvasH,
                padH = padH,
                padV = padV,
                marginPx = screenMarginPx
            ) ?: continue
            prepared += pill
            pillBoxes += pill.initialBox
        }

        if (prepared.isEmpty()) return

        // Pass 3: Resolve any residual 2D overlaps so NO two pills ever cover each other!
        OverlayLayoutSolver.resolvePillCollisions(
            rects = pillBoxes,
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            gutterPx = gutterPx,
            marginPx = screenMarginPx
        )

        // Pass 4: Render every de-conflicted pill cleanly
        for (i in prepared.indices) {
            drawPreparedPill(
                canvas = canvas,
                pill = prepared[i],
                finalBox = pillBoxes[i],
                cfg = currentConfig,
                cornerRadiusPx = cornerRadiusPx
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

    private fun resolveCondensedTypeface(weight: OverlayFontWeight): Typeface {
        if (cachedCondensedWeight == weight) {
            return cachedCondensedTypeface
        }
        val created = Typeface.create(
            Typeface.create("sans-serif-condensed", Typeface.NORMAL),
            weight.weightValue,
            false
        )
        cachedCondensedWeight = weight
        cachedCondensedTypeface = created
        return created
    }

    private data class PreparedPill(
        val displayText: String,
        val initialBox: BoxF,
        val fillLayout: StaticLayout,
        val textSizePx: Float,
        val typeface: Typeface,
        val resolvedTextColor: Int,
        val strokePx: Float,
        val maxLines: Int,
        val palette: PillPalette,
        val masterAlpha: Float
    )

    private fun preparePill(
        item: TrackedOverlay,
        lane: OverlayLayoutSolver.AvailableLane,
        cfg: OverlayConfig,
        baseTypeface: Typeface,
        condensedTypeface: Typeface,
        bubbleMode: BubbleSizeMode,
        bubbleScale: Float,
        canvasW: Float,
        canvasH: Float,
        padH: Float,
        padV: Float,
        marginPx: Float
    ): PreparedPill? {
        val box = item.displayRect
        val rawW = max(18f * density, box.width())
        val rawH = max(12f * density, box.height())

        val isCrowded = lane.hasLeftNeighbor || lane.hasRightNeighbor || lane.hasVerticalNeighbor
        val isTightBox = bubbleMode == BubbleSizeMode.COMPACT_TIGHT || isCrowded || rawW < 110f * density

        val displayText = UiTextCompactor.formatForPill(
            translatedText = item.translatedText,
            isTightBox = isTightBox,
            conciseEnabled = cfg.conciseUiMode
        )
        if (displayText.isEmpty()) return null

        // Auto-condense sans-serif in tight/crowded game buttons so significantly more words fit cleanly!
        val chosenTypeface = if (cfg.fontFamily == OverlayFontFamily.SANS_CLEAN &&
            (bubbleMode == BubbleSizeMode.COMPACT_TIGHT || (isCrowded && displayText.length > 10))
        ) {
            condensedTypeface
        } else {
            baseTypeface
        }
        textPaint.typeface = chosenTypeface

        // Compute horizontal width budget strictly respecting BOTH BubbleSizeMode AND adjacent buttons!
        val baseDesiredMaxW = max(
            rawW * bubbleMode.maxWidthExpansionRatio,
            rawW + bubbleMode.maxExtraWidthDp * density
        ) * bubbleScale
        val laneWidthLimit = if (lane.hasLeftNeighbor || lane.hasRightNeighbor) {
            max(rawW + padH * 1.2f, lane.width)
        } else {
            canvasW - marginPx * 2f
        }
        val maxPillW = min(
            canvasW - marginPx * 2f,
            min(baseDesiredMaxW + padH * 2f, laneWidthLimit)
        ).coerceAtLeast(min(rawW + padH * 1.5f, canvasW - marginPx * 2f))

        // Compute vertical height budget respecting vertical neighbors so stacked footnotes never pile up!
        val neighborHeightCap = if (lane.hasVerticalNeighbor) {
            max(rawH * 1.18f, lane.height)
        } else {
            max(rawH * 1.75f, spToPx(16f) * bubbleMode.maxLinesCompact)
        }
        val maxAllowedTextH = max(
            spToPx(bubbleMode.minFontSp) * 1.25f,
            (neighborHeightCap - padV * 2f) * bubbleScale.coerceIn(0.85f, 1.25f)
        )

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
        val strokeExtraW = if (strokePx > 0f) ceil(strokePx).toInt() else 0

        val textAreaMaxW = max(14f * density, maxPillW - padH * 2f - strokeExtraW)
        val preferredTextW = min(textAreaMaxW, max(14f * density, rawW))

        val maxLines = when {
            lane.hasVerticalNeighbor && rawH < 20f * density -> min(2, bubbleMode.maxLinesCompact)
            else -> bubbleMode.maxLinesCompact
        }

        val fitted = fitTextLayout(
            text = displayText,
            preferredWidth = preferredTextW,
            maxWidth = textAreaMaxW,
            boxHeight = rawH,
            maxAllowedHeight = maxAllowedTextH,
            minFontSp = bubbleMode.minFontSp,
            textScale = cfg.textScale * bubbleScale.coerceIn(0.82f, 1.18f),
            extraLayoutPadPx = strokeExtraW,
            maxLines = maxLines
        )

        val actualTextW = fitted.actualWidth + strokeExtraW
        val actualTextH = fitted.layout.height.toFloat() + strokeExtraW * 0.35f

        val minCoverW = min(maxPillW, rawW + padH * 1.4f)
        val pillW = max(minCoverW, actualTextW + padH * 2f)
            .coerceAtMost(maxPillW)
            .coerceAtMost(canvasW - marginPx * 2f)
        val pillH = max(rawH + padV * 1.1f, actualTextH + padV * 2f)
            .coerceAtMost(max(rawH + padV * 1.4f, neighborHeightCap + 6f * density))

        // Center horizontally inside the safe neighbor lane so side-by-side buttons stay cleanly separated
        val laneMinLeft = if (lane.hasLeftNeighbor) max(marginPx, lane.left) else marginPx
        val laneMaxRight = if (lane.hasRightNeighbor) min(canvasW - marginPx, lane.right) else canvasW - marginPx
        val clampedMaxLeft = max(laneMinLeft, laneMaxRight - pillW)
        val left = (box.centerX() - pillW * 0.5f)
            .coerceIn(laneMinLeft, clampedMaxLeft)
            .coerceIn(marginPx, max(marginPx, canvasW - pillW - marginPx))
        val top = (box.centerY() - pillH * 0.5f)
            .coerceIn(marginPx, max(marginPx, canvasH - pillH - marginPx))

        return PreparedPill(
            displayText = displayText,
            initialBox = BoxF(left, top, left + pillW, top + pillH),
            fillLayout = fitted.layout,
            textSizePx = fitted.textSizePx,
            typeface = chosenTypeface,
            resolvedTextColor = resolvedTextColor,
            strokePx = strokePx,
            maxLines = maxLines,
            palette = palette,
            masterAlpha = masterAlpha
        )
    }

    private fun drawPreparedPill(
        canvas: Canvas,
        pill: PreparedPill,
        finalBox: BoxF,
        cfg: OverlayConfig,
        cornerRadiusPx: Float
    ) {
        pillRect.set(finalBox.left, finalBox.top, finalBox.right, finalBox.bottom)

        // Draw opaque or translucent backdrop cover (100% opacity = exact 255 alpha -> ZERO bleed-through!)
        val bgAlpha = (255f * pill.palette.effectiveOpacity * pill.masterAlpha)
            .roundToInt().coerceIn(0, 255)
        bgPaint.color = Color.argb(
            bgAlpha,
            Color.red(pill.palette.bgRgb),
            Color.green(pill.palette.bgRgb),
            Color.blue(pill.palette.bgRgb)
        )
        canvas.drawRoundRect(pillRect, cornerRadiusPx, cornerRadiusPx, bgPaint)

        // Optional crisp hairline border for readability over noisy game visuals
        if (cfg.showBorderGlow && pill.palette.borderAlpha > 0) {
            val borderAlpha = (pill.palette.borderAlpha * pill.masterAlpha).roundToInt().coerceIn(0, 255)
            borderPaint.color = Color.argb(
                borderAlpha,
                Color.red(pill.palette.borderRgb),
                Color.green(pill.palette.borderRgb),
                Color.blue(pill.palette.borderRgb)
            )
            canvas.drawRoundRect(pillRect, cornerRadiusPx, cornerRadiusPx, borderPaint)
        }

        // Restore exact paint attributes for this pill before drawing StaticLayout
        textPaint.typeface = pill.typeface
        textPaint.textSize = pill.textSizePx
        textPaint.color = pill.resolvedTextColor
        textPaint.alpha = (255 * pill.masterAlpha).roundToInt().coerceIn(0, 255)

        if (pill.strokePx <= 0f && pill.palette.useSoftShadow) {
            val shadowColor = if (colorLuminance(pill.resolvedTextColor) >= 0.42f) {
                Color.argb((175 * pill.masterAlpha).roundToInt(), 0, 0, 0)
            } else {
                Color.argb((130 * pill.masterAlpha).roundToInt(), 255, 255, 255)
            }
            textPaint.setShadowLayer(2.0f * density, 0f, 0.8f * density, shadowColor)
        } else {
            textPaint.clearShadowLayer()
        }

        // Draw translated text centered inside pill (2-pass rounded stroke outline + crisp fill)
        canvas.save()
        canvas.clipRect(pillRect)
        val textOriginX = pillRect.left + (pillRect.width() - pill.fillLayout.width) * 0.5f
        val textOriginY = pillRect.top + (pillRect.height() - pill.fillLayout.height) * 0.5f
        canvas.translate(textOriginX, textOriginY)

        if (pill.strokePx > 0f) {
            val outlineRgb = if (colorLuminance(pill.resolvedTextColor) >= 0.42f) {
                Color.rgb(6, 8, 13)
            } else {
                Color.rgb(248, 250, 252)
            }
            strokeTextPaint.typeface = pill.typeface
            strokeTextPaint.textSize = pill.textSizePx
            strokeTextPaint.strokeWidth = pill.strokePx
            strokeTextPaint.color = outlineRgb
            strokeTextPaint.alpha = (242 * pill.masterAlpha).roundToInt().coerceIn(0, 255)
            val strokeLayout = buildLayout(pill.displayText, pill.fillLayout.width, strokeTextPaint, pill.maxLines)
            strokeLayout.draw(canvas)
        }

        pill.fillLayout.draw(canvas)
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
        val actualWidth: Float,
        val textSizePx: Float
    )

    private fun fitTextLayout(
        text: String,
        preferredWidth: Float,
        maxWidth: Float,
        boxHeight: Float,
        maxAllowedHeight: Float,
        minFontSp: Float,
        textScale: Float,
        extraLayoutPadPx: Int,
        maxLines: Int
    ): FittedLayout {
        val minTextPx = spToPx(minFontSp) * textScale.coerceIn(0.75f, 1.10f)
        val maxTextPx = (min(boxHeight * 0.78f, spToPx(24f)) * textScale).coerceAtLeast(minTextPx)

        // First try single-line at desired size inside maxWidth
        textPaint.textSize = maxTextPx
        val singleLineWidth = textPaint.measureText(text)
        if (singleLineWidth <= maxWidth) {
            val w = max(1, singleLineWidth.roundToInt() + 2 + extraLayoutPadPx)
            val layout = buildLayout(text, w, textPaint, maxLines)
            return FittedLayout(layout, singleLineWidth, maxTextPx)
        }

        // Binary-search the largest font size that fits cleanly inside (maxWidth, maxAllowedHeight, maxLines)
        val layoutWidth = max(1, maxWidth.roundToInt() + extraLayoutPadPx)

        var low = minTextPx
        var high = maxTextPx
        var bestSize = minTextPx

        repeat(7) {
            val mid = (low + high) * 0.5f
            textPaint.textSize = mid
            val candidate = buildLayout(text, layoutWidth, textPaint, Int.MAX_VALUE)
            if (candidate.height <= maxAllowedHeight && candidate.lineCount <= maxLines) {
                bestSize = mid
                low = mid
            } else {
                high = mid
            }
        }

        textPaint.textSize = bestSize
        val finalLayout = buildLayout(text, layoutWidth, textPaint, maxLines)
        var maxLineW = 0f
        for (i in 0 until finalLayout.lineCount) {
            maxLineW = max(maxLineW, finalLayout.getLineWidth(i))
        }
        return FittedLayout(
            layout = finalLayout,
            actualWidth = min(maxWidth, max(preferredWidth * 0.55f, maxLineW)),
            textSizePx = bestSize
        )
    }

    private fun buildLayout(text: String, widthPx: Int, paint: TextPaint, maxLines: Int): StaticLayout {
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, max(1, widthPx))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.02f)
        if (maxLines in 1..10) {
            builder.setMaxLines(maxLines)
            builder.setEllipsize(TextUtils.TruncateAt.END)
        }
        return builder.build()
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

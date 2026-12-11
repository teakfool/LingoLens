package com.lingolens.overlay.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.lingolens.overlay.compat.CrashDiagnostics
import com.lingolens.overlay.compat.DeviceCompat
import com.lingolens.overlay.data.SettingsRepository
import com.lingolens.overlay.model.LanguageCatalog
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.OverlayThemePreset
import com.lingolens.overlay.model.TextGranularity
import com.lingolens.overlay.model.TrackingProfile
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Unobtrusive floating bubble + expandable real-time customization panel that sits above
 * browsers, games, and any other Android app so users can customize language, grey theme,
 * opacity, text size, Focus Box, and fluid tracking without leaving their app.
 *
 * v1.1.0 fixes:
 * - Adds `FLAG_NOT_FOCUSABLE` to the expanded panel so opening it never steals window focus
 *   or drops Android 14–17 Single-App MediaProjection visibility.
 * - Guards slider drags (`isDraggingSlider`) so `updateConfig()` never tears down a `SeekBar`
 *   while the user's finger is actively moving it.
 * - Shows a compact live status line inside the floating panel so users can verify OCR & language
 *   status directly over their browser or game.
 */
class FloatingWidgetController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val settingsRepository: SettingsRepository,
    private val onTogglePause: () -> Unit,
    private val onForceRescan: () -> Unit,
    private val onOpenRegionSelector: () -> Unit,
    private val onOpenMainApp: () -> Unit,
    private val onStopService: () -> Unit
) {

    private val density = context.resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())

    private var screenW = 1080
    private var screenH = 2400

    private var bubbleView: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelView: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var statusTextView: TextView? = null

    private var isPanelOpen = false
    private var isPaused = false
    private var isDraggingSlider = false
    private var lastLiveStatus = "Watching screen…"
    private var config: OverlayConfig = settingsRepository.currentConfig
    private var lastTapMs = 0L

    private val bubbleSizePx = dp(46)
    private val edgeMarginPx = dp(8)

    private val idleDimRunnable = Runnable {
        if (!isPanelOpen && config.autoHideWidgetOpacity) {
            bubbleView?.animate()?.alpha(0.42f)?.setDuration(350L)?.start()
        }
    }

    fun attach(screenWidth: Int, screenHeight: Int) {
        screenW = screenWidth
        screenH = screenHeight
        if (bubbleView != null) return

        val bubble = createBubbleView()
        val params = WindowManager.LayoutParams(
            bubbleSizePx,
            bubbleSizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            // Avoid Samsung One UI Edge Panel handle region
            y = DeviceCompat.getSafeFloatingWidgetInitialY(screenH)
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

        runCatching {
            windowManager.addView(bubble, params)
            bubbleView = bubble
            bubbleParams = params
            scheduleIdleDim()
        }.onFailure { t ->
            CrashDiagnostics.recordError(context, "FloatingWidget.attach", t)
        }
    }

    fun detach() {
        mainHandler.removeCallbacks(idleDimRunnable)
        mainHandler.removeCallbacks(singleTapRunnable)
        closePanel()
        bubbleView?.let { v ->
            runCatching { windowManager.removeView(v) }
            bubbleView = null
            bubbleParams = null
        }
    }

    fun onScreenBoundsChanged(newW: Int, newH: Int) {
        screenW = newW
        screenH = newH
        val bp = bubbleParams ?: return
        val bv = bubbleView ?: return
        bp.x = if (bp.x > screenW / 2) (screenW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx) else edgeMarginPx
        bp.y = bp.y.coerceIn(dp(48), (screenH - bubbleSizePx - dp(48)).coerceAtLeast(dp(48)))
        runCatching { windowManager.updateViewLayout(bv, bp) }
        if (isPanelOpen) {
            closePanel()
        }
    }

    fun updateConfig(newConfig: OverlayConfig) {
        config = newConfig
        refreshBubbleAppearance()
        if (isPanelOpen && !isDraggingSlider) {
            rebuildPanelContents()
        }
    }

    fun setPausedState(paused: Boolean) {
        isPaused = paused
        refreshBubbleAppearance()
        if (isPanelOpen && !isDraggingSlider) {
            rebuildPanelContents()
        }
    }

    fun updateLiveStatus(status: String) {
        lastLiveStatus = status
        statusTextView?.text = status
    }

    fun getOccupiedScreenRects(): List<RectF> {
        val rects = mutableListOf<RectF>()
        bubbleParams?.let { bp ->
            rects += RectF(
                bp.x.toFloat(),
                bp.y.toFloat(),
                (bp.x + bubbleSizePx).toFloat(),
                (bp.y + bubbleSizePx).toFloat()
            )
        }
        if (isPanelOpen) {
            panelView?.let { pv ->
                panelParams?.let { pp ->
                    val w = if (pv.width > 0) pv.width else dp(286)
                    val h = if (pv.height > 0) pv.height else dp(380)
                    rects += RectF(
                        pp.x.toFloat(),
                        pp.y.toFloat(),
                        (pp.x + w).toFloat(),
                        (pp.y + h).toFloat()
                    )
                }
            }
        }
        return rects
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBubbleView(): TextView {
        val tv = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            elevation = dp(6).toFloat()
        }

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        val touchSlop = dp(6)

        tv.setOnTouchListener { _, event ->
            val bp = bubbleParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    wakeBubbleOpacity()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = bp.x
                    startY = bp.y
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx, dy) > touchSlop) {
                        dragging = true
                    }
                    if (dragging) {
                        bp.x = (startX + dx).roundToInt().coerceIn(0, (screenW - bubbleSizePx).coerceAtLeast(0))
                        bp.y = (startY + dy).roundToInt().coerceIn(dp(24), (screenH - bubbleSizePx - dp(24)).coerceAtLeast(dp(24)))
                        runCatching { windowManager.updateViewLayout(tv, bp) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        snapBubbleToNearestEdge()
                        scheduleIdleDim()
                    } else {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastTapMs < 290L) {
                            lastTapMs = 0L
                            mainHandler.removeCallbacks(singleTapRunnable)
                            onTogglePause()
                            scheduleIdleDim()
                        } else {
                            lastTapMs = now
                            mainHandler.postDelayed(singleTapRunnable, 290L)
                        }
                    }
                    true
                }

                else -> false
            }
        }

        bubbleView = tv
        refreshBubbleAppearance()
        return tv
    }

    private val singleTapRunnable = Runnable {
        togglePanel()
    }

    private fun refreshBubbleAppearance() {
        val tv = bubbleView ?: return
        val label = if (isPaused) "II" else LanguageCatalog.shortLabelFor(config.sourceLanguageCode)
        tv.text = label
        tv.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (isPaused) Color.argb(225, 30, 41, 59) else Color.argb(235, 15, 23, 42))
            setStroke(
                dp(2),
                if (isPaused) Color.rgb(148, 163, 184) else Color.rgb(56, 189, 248)
            )
        }
    }

    private fun snapBubbleToNearestEdge() {
        val bp = bubbleParams ?: return
        val bv = bubbleView ?: return
        val targetX = if (bp.x + bubbleSizePx / 2 >= screenW / 2) {
            (screenW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        } else {
            edgeMarginPx
        }
        val anim = ValueAnimator.ofInt(bp.x, targetX).apply {
            duration = 210L
            interpolator = DecelerateInterpolator()
            addUpdateListener { va ->
                bp.x = va.animatedValue as Int
                runCatching { windowManager.updateViewLayout(bv, bp) }
            }
        }
        anim.start()
    }

    private fun wakeBubbleOpacity() {
        mainHandler.removeCallbacks(idleDimRunnable)
        bubbleView?.animate()?.alpha(1f)?.setDuration(120L)?.start()
    }

    private fun scheduleIdleDim() {
        mainHandler.removeCallbacks(idleDimRunnable)
        if (config.autoHideWidgetOpacity && !isPanelOpen) {
            mainHandler.postDelayed(idleDimRunnable, 3000L)
        }
    }

    private fun togglePanel() {
        if (isPanelOpen) closePanel() else openPanel()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun openPanel() {
        if (isPanelOpen) return
        wakeBubbleOpacity()
        val panelWidth = dp(296).coerceAtMost((screenW - dp(24)).coerceAtLeast(dp(220)))
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.argb(244, 15, 20, 30))
                setStroke(dp(1), Color.argb(110, 148, 163, 184))
            }
            elevation = dp(10).toFloat()
        }

        val bp = bubbleParams
        val startX = ((screenW - panelWidth) / 2).coerceAtLeast(dp(12))
        val startY = ((bp?.y ?: dp(140)) - dp(120)).coerceIn(dp(44), (screenH - dp(430)).coerceAtLeast(dp(44)))

        // FLAG_NOT_FOCUSABLE keeps the underlying browser/game focused and prevents
        // Android 14–17 Single-App MediaProjection visibility dropouts!
        val params = WindowManager.LayoutParams(
            panelWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

        container.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                closePanel()
                true
            } else {
                false
            }
        }

        panelView = container
        panelParams = params
        isPanelOpen = true
        rebuildPanelContents()
        runCatching {
            windowManager.addView(container, params)
        }.onFailure { t ->
            isPanelOpen = false
            panelView = null
            panelParams = null
            CrashDiagnostics.recordError(context, "FloatingWidget.openPanel", t)
        }
    }

    private fun closePanel() {
        if (!isPanelOpen) return
        isPanelOpen = false
        isDraggingSlider = false
        statusTextView = null
        panelView?.let { pv ->
            runCatching { windowManager.removeView(pv) }
        }
        panelView = null
        panelParams = null
        scheduleIdleDim()
    }

    private fun rebuildPanelContents() {
        val root = panelView ?: return
        root.removeAllViews()

        // 1. Header row
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = if (isPaused) "LingoLens • Paused" else "LingoLens • Live"
            setTextColor(if (isPaused) Color.rgb(148, 163, 184) else Color.rgb(56, 189, 248))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(title)
        header.addView(makeMiniIconButton("↻") { onForceRescan() })
        header.addView(makeSpacer(dp(6)))
        header.addView(makeMiniIconButton("App") {
            closePanel()
            onOpenMainApp()
        })
        header.addView(makeSpacer(dp(6)))
        header.addView(makeMiniIconButton("✕") { closePanel() })
        root.addView(header)

        // Compact live status telemetry line
        val statusTv = TextView(context).apply {
            text = lastLiveStatus
            setTextColor(Color.rgb(148, 163, 184))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, dp(3), 0, dp(4))
            maxLines = 2
        }
        statusTextView = statusTv
        root.addView(statusTv)

        // 2. Primary action buttons (Pause / Focus Box / Stop)
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(8))
        }
        actions.addView(
            makePillButton(
                label = if (isPaused) "▶ Resume" else "❚❚ Pause",
                active = !isPaused,
                weight = 1f
            ) { onTogglePause() }
        )
        actions.addView(makeSpacer(dp(6)))
        actions.addView(
            makePillButton(
                label = if (config.useFocusRegion) "Box: ON" else "Focus Box",
                active = config.useFocusRegion,
                weight = 1f
            ) {
                if (config.useFocusRegion) {
                    settingsRepository.update { it.copy(useFocusRegion = false) }
                } else {
                    closePanel()
                    onOpenRegionSelector()
                }
            }
        )
        actions.addView(makeSpacer(dp(6)))
        actions.addView(
            makePillButton(
                label = "Stop",
                active = false,
                danger = true,
                weight = 0.72f
            ) { onStopService() }
        )
        root.addView(actions)

        // 3. Asia-First Quick Language Picker Strip
        root.addView(makeSectionLabel("Source Language → English"))
        val langScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val langRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(8))
        }
        for (code in LanguageCatalog.quickWidgetLanguageCodes) {
            val selected = config.sourceLanguageCode == code
            val chip = makeChip(
                label = LanguageCatalog.shortLabelFor(code),
                selected = selected
            ) {
                settingsRepository.update { it.copy(sourceLanguageCode = code) }
            }
            langRow.addView(chip)
            langRow.addView(makeSpacer(dp(5)))
        }
        langScroll.addView(langRow)
        root.addView(langScroll)

        // 4. Overlay Style Presets
        root.addView(makeSectionLabel("Overlay Style"))
        val themeScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val themeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(8))
        }
        for (preset in OverlayThemePreset.entries) {
            val chip = makeChip(
                label = preset.shortName,
                selected = config.themePreset == preset
            ) {
                settingsRepository.update { it.copy(themePreset = preset) }
            }
            themeRow.addView(chip)
            themeRow.addView(makeSpacer(dp(5)))
        }
        themeScroll.addView(themeRow)
        root.addView(themeScroll)

        // 5. Live Opacity Slider (guarded against mid-drag teardown!)
        val opacityPct = (config.backgroundOpacity * 100).roundToInt()
        val opacityLabel = makeSectionLabel("Backdrop Opacity: $opacityPct%")
        root.addView(opacityLabel)
        root.addView(SeekBar(context).apply {
            max = 66 // 30..96
            progress = (opacityPct - 30).coerceIn(0, 66)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val pct = progress + 30
                    opacityLabel.text = "Backdrop Opacity: $pct%"
                    if (fromUser) {
                        settingsRepository.update { it.copy(backgroundOpacity = pct / 100f) }
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    isDraggingSlider = true
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    isDraggingSlider = false
                }
            })
        })

        // 6. Live Text Scale Slider (guarded against mid-drag teardown!)
        val scalePct = (config.textScale * 100).roundToInt()
        val scaleLabel = makeSectionLabel("Text Size: $scalePct%")
        root.addView(scaleLabel)
        root.addView(SeekBar(context).apply {
            max = 65 // 75..140
            progress = (scalePct - 75).coerceIn(0, 65)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val pct = progress + 75
                    scaleLabel.text = "Text Size: $pct%"
                    if (fromUser) {
                        settingsRepository.update { it.copy(textScale = pct / 100f) }
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    isDraggingSlider = true
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    isDraggingSlider = false
                }
            })
        })

        // 7. Tracking & Grouping quick toggles
        val bottomRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        bottomRow.addView(
            makePillButton(
                label = "Mode: ${config.granularity.shortName}",
                active = false,
                weight = 1f
            ) {
                val entries = TextGranularity.entries
                val next = entries[(entries.indexOf(config.granularity) + 1) % entries.size]
                settingsRepository.update { it.copy(granularity = next) }
            }
        )
        bottomRow.addView(makeSpacer(dp(6)))
        bottomRow.addView(
            makePillButton(
                label = if (config.fluidMotionTrackingEnabled) "Track: ${config.trackingProfile.shortName}" else "Track: Snap",
                active = config.fluidMotionTrackingEnabled,
                weight = 1f
            ) {
                val entries = TrackingProfile.entries
                val next = entries[(entries.indexOf(config.trackingProfile) + 1) % entries.size]
                settingsRepository.update {
                    it.copy(fluidMotionTrackingEnabled = true, trackingProfile = next)
                }
            }
        )
        root.addView(bottomRow)
    }

    private fun makeSectionLabel(text: String): TextView = TextView(context).apply {
        this.text = text
        setTextColor(Color.rgb(148, 163, 184))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(0, dp(2), 0, dp(2))
    }

    private fun makeMiniIconButton(text: String, onClick: () -> Unit): TextView = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(226, 232, 240))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setPadding(dp(9), dp(4), dp(9), dp(4))
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(Color.argb(180, 51, 65, 85))
        }
        setOnClickListener { onClick() }
    }

    private fun makePillButton(
        label: String,
        active: Boolean,
        danger: Boolean = false,
        weight: Float,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(
            when {
                danger -> Color.rgb(254, 202, 202)
                active -> Color.rgb(15, 23, 42)
                else -> Color.rgb(226, 232, 240)
            }
        )
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(
                when {
                    danger -> Color.argb(210, 153, 27, 27)
                    active -> Color.rgb(56, 189, 248)
                    else -> Color.argb(200, 30, 41, 59)
                }
            )
        }
        setOnClickListener { onClick() }
    }

    private fun makeChip(label: String, selected: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(if (selected) Color.rgb(15, 23, 42) else Color.rgb(203, 213, 225))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        typeface = if (selected) {
            Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        } else {
            Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        setPadding(dp(11), dp(6), dp(11), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (selected) Color.rgb(56, 189, 248) else Color.argb(200, 30, 41, 59))
        }
        setOnClickListener { onClick() }
    }

    private fun makeSpacer(widthPx: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(widthPx, 1)
    }

    private fun dp(value: Int): Int = (value * density).roundToInt()
}

package com.lingolens.overlay.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.lingolens.overlay.model.NormalizedRegion
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Interactive Focus Box overlay letting the user drag corners or move a translation
 * crop box directly over a game dialogue window or web article column.
 */
class RegionSelectorView(
    context: Context,
    initialRegion: NormalizedRegion,
    private val onConfirm: (NormalizedRegion) -> Unit,
    private val onCancel: () -> Unit
) : View(context) {

    private val density = resources.displayMetrics.density
    private val regionRect = RectF()
    private var initialized = false
    private val startNorm = initialRegion

    private enum class DragMode { NONE, MOVE, TL, TR, BL, BR }
    private var dragMode = DragMode.NONE
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private val scrimPaint = Paint().apply { color = Color.argb(120, 8, 12, 20) }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = Color.rgb(56, 189, 248)
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(56, 189, 248)
    }
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 15, 23, 42)
    }
    private val btnConfirmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(14, 165, 233)
    }
    private val btnCancelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(51, 65, 85)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 14f * density
        textAlign = Paint.Align.CENTER
    }

    private val confirmBtnRect = RectF()
    private val cancelBtnRect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initialized && w > 0 && h > 0) {
            regionRect.set(
                startNorm.left * w,
                startNorm.top * h,
                startNorm.right * w,
                startNorm.bottom * h
            )
            initialized = true
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Dim outside the focus box
        canvas.drawRect(0f, 0f, w, regionRect.top, scrimPaint)
        canvas.drawRect(0f, regionRect.bottom, w, h, scrimPaint)
        canvas.drawRect(0f, regionRect.top, regionRect.left, regionRect.bottom, scrimPaint)
        canvas.drawRect(regionRect.right, regionRect.top, w, regionRect.bottom, scrimPaint)

        // Focus frame & draggable corner handles
        canvas.drawRoundRect(regionRect, 8f * density, 8f * density, borderPaint)
        val hr = 10f * density
        canvas.drawCircle(regionRect.left, regionRect.top, hr, handlePaint)
        canvas.drawCircle(regionRect.right, regionRect.top, hr, handlePaint)
        canvas.drawCircle(regionRect.left, regionRect.bottom, hr, handlePaint)
        canvas.drawCircle(regionRect.right, regionRect.bottom, hr, handlePaint)

        // Top instructional banner
        val bannerW = min(w - 32f * density, 310f * density)
        val bannerTop = 56f * density
        val bannerRect = RectF((w - bannerW) * 0.5f, bannerTop, (w + bannerW) * 0.5f, bannerTop + 38f * density)
        canvas.drawRoundRect(bannerRect, 19f * density, 19f * density, labelBgPaint)
        canvas.drawText(
            "Drag corners over text / game dialogue",
            bannerRect.centerX(),
            bannerRect.centerY() + 5f * density,
            textPaint
        )

        // Bottom Confirm / Cancel pills
        val btnW = 128f * density
        val btnH = 44f * density
        val btnTop = (regionRect.bottom + 18f * density).coerceAtMost(h - btnH - 42f * density)
        val gap = 14f * density
        val totalW = btnW * 2f + gap
        val startX = (w - totalW) * 0.5f

        cancelBtnRect.set(startX, btnTop, startX + btnW, btnTop + btnH)
        confirmBtnRect.set(startX + btnW + gap, btnTop, startX + totalW, btnTop + btnH)

        canvas.drawRoundRect(cancelBtnRect, 22f * density, 22f * density, btnCancelPaint)
        canvas.drawText("Cancel", cancelBtnRect.centerX(), cancelBtnRect.centerY() + 5f * density, textPaint)

        canvas.drawRoundRect(confirmBtnRect, 22f * density, 22f * density, btnConfirmPaint)
        canvas.drawText("Apply Box", confirmBtnRect.centerX(), confirmBtnRect.centerY() + 5f * density, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        val hitRadius = 34f * density
        val minSize = 72f * density

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (confirmBtnRect.contains(x, y)) {
                    val norm = NormalizedRegion(
                        left = (regionRect.left / width).coerceIn(0f, 0.9f),
                        top = (regionRect.top / height).coerceIn(0f, 0.9f),
                        right = (regionRect.right / width).coerceIn(0.1f, 1f),
                        bottom = (regionRect.bottom / height).coerceIn(0.1f, 1f)
                    )
                    onConfirm(norm)
                    return true
                }
                if (cancelBtnRect.contains(x, y)) {
                    onCancel()
                    return true
                }

                dragMode = when {
                    hypot(x - regionRect.left, y - regionRect.top) <= hitRadius -> DragMode.TL
                    hypot(x - regionRect.right, y - regionRect.top) <= hitRadius -> DragMode.TR
                    hypot(x - regionRect.left, y - regionRect.bottom) <= hitRadius -> DragMode.BL
                    hypot(x - regionRect.right, y - regionRect.bottom) <= hitRadius -> DragMode.BR
                    regionRect.contains(x, y) -> DragMode.MOVE
                    else -> DragMode.NONE
                }
                lastTouchX = x
                lastTouchY = y
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = x - lastTouchX
                val dy = y - lastTouchY
                when (dragMode) {
                    DragMode.TL -> {
                        regionRect.left = (regionRect.left + dx).coerceIn(8f, regionRect.right - minSize)
                        regionRect.top = (regionRect.top + dy).coerceIn(8f, regionRect.bottom - minSize)
                    }
                    DragMode.TR -> {
                        regionRect.right = (regionRect.right + dx).coerceIn(regionRect.left + minSize, width - 8f)
                        regionRect.top = (regionRect.top + dy).coerceIn(8f, regionRect.bottom - minSize)
                    }
                    DragMode.BL -> {
                        regionRect.left = (regionRect.left + dx).coerceIn(8f, regionRect.right - minSize)
                        regionRect.bottom = (regionRect.bottom + dy).coerceIn(regionRect.top + minSize, height - 8f)
                    }
                    DragMode.BR -> {
                        regionRect.right = (regionRect.right + dx).coerceIn(regionRect.left + minSize, width - 8f)
                        regionRect.bottom = (regionRect.bottom + dy).coerceIn(regionRect.top + minSize, height - 8f)
                    }
                    DragMode.MOVE -> {
                        val boxW = regionRect.width()
                        val boxH = regionRect.height()
                        val nl = (regionRect.left + dx).coerceIn(8f, max(8f, width - boxW - 8f))
                        val nt = (regionRect.top + dy).coerceIn(8f, max(8f, height - boxH - 8f))
                        regionRect.set(nl, nt, nl + boxW, nt + boxH)
                    }
                    DragMode.NONE -> Unit
                }
                if (abs(dx) > 0.5f || abs(dy) > 0.5f) {
                    lastTouchX = x
                    lastTouchY = y
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragMode = DragMode.NONE
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

package com.lingolens.overlay.tracking

import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin axis-aligned rectangle used throughout the tracking & optical-flow pipeline
 * so tracking algorithms are fast, allocation-light, and 100% JVM unit-testable.
 */
data class BoxF(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    val area: Float get() = width * height

    fun offset(dx: Float, dy: Float): BoxF = BoxF(
        left = left + dx,
        top = top + dy,
        right = right + dx,
        bottom = bottom + dy
    )

    fun expanded(padX: Float, padY: Float): BoxF = BoxF(
        left = left - padX,
        top = top - padY,
        right = right + padX,
        bottom = bottom + padY
    )

    fun clamped(maxW: Float, maxH: Float): BoxF = BoxF(
        left = left.coerceIn(0f, maxW),
        top = top.coerceIn(0f, maxH),
        right = right.coerceIn(0f, maxW),
        bottom = bottom.coerceIn(0f, maxH)
    )

    fun iou(other: BoxF): Float {
        val il = max(left, other.left)
        val it = max(top, other.top)
        val ir = min(right, other.right)
        val ib = min(bottom, other.bottom)
        if (ir <= il || ib <= it) return 0f
        val inter = (ir - il) * (ib - it)
        val union = area + other.area - inter
        return if (union > 0f) inter / union else 0f
    }

    fun centerDistanceTo(other: BoxF): Float = hypot(centerX - other.centerX, centerY - other.centerY)

    fun isOffScreen(screenW: Float, screenH: Float, margin: Float = 24f): Boolean =
        right < -margin || left > screenW + margin || bottom < -margin || top > screenH + margin

    fun lerpTo(target: BoxF, factor: Float): BoxF {
        val t = factor.coerceIn(0f, 1f)
        return BoxF(
            left = left + (target.left - left) * t,
            top = top + (target.top - top) * t,
            right = right + (target.right - right) * t,
            bottom = bottom + (target.bottom - bottom) * t
        )
    }

    fun maxCornerDelta(other: BoxF): Float = max(
        max(abs(left - other.left), abs(right - other.right)),
        max(abs(top - other.top), abs(bottom - other.bottom))
    )

    fun toRectF(): RectF = RectF(left, top, right, bottom)

    companion object {
        fun fromRectF(rect: RectF): BoxF = BoxF(rect.left, rect.top, rect.right, rect.bottom)
    }
}

package com.lingolens.overlay.overlay

import com.lingolens.overlay.tracking.BoxF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin 2D layout & collision solver for live translated overlay pills.
 *
 * Solves two root causes of messy dense game screens:
 * 1. [computeAvailableLanes] calculates each text box's non-overlapping horizontal & vertical
 *    territory against neighboring buttons/lines BEFORE typography layout, so adjacent buttons
 *    never expand into each other.
 * 2. [resolvePillCollisions] runs fast iterative 2D relaxation on the final fitted pill rects
 *    so no two rendered pills draw on top of one another, even on tightly stacked multi-line text.
 */
object OverlayLayoutSolver {

    data class AvailableLane(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val hasLeftNeighbor: Boolean,
        val hasRightNeighbor: Boolean,
        val hasVerticalNeighbor: Boolean
    ) {
        val width: Float get() = max(0f, right - left)
        val height: Float get() = max(0f, bottom - top)
    }

    /**
     * Computes each anchor's safe expansion lane so neighboring buttons/labels share the gap
     * cleanly instead of expanding across each other.
     */
    fun computeAvailableLanes(
        anchors: List<BoxF>,
        canvasWidth: Float,
        canvasHeight: Float,
        gutterPx: Float,
        marginPx: Float
    ): List<AvailableLane> {
        val count = anchors.size
        if (count == 0) return emptyList()

        val result = ArrayList<AvailableLane>(count)
        for (i in 0 until count) {
            val a = anchors[i]
            var laneL = marginPx
            var laneR = max(marginPx + 1f, canvasWidth - marginPx)
            var laneT = marginPx
            var laneB = max(marginPx + 1f, canvasHeight - marginPx)
            var hasL = false
            var hasR = false
            var hasV = false

            val aCenterX = a.centerX
            val aCenterY = a.centerY

            for (j in 0 until count) {
                if (i == j) continue
                val b = anchors[j]

                // Same horizontal row check: overlapping vertical bands
                val vOverlap = min(a.bottom, b.bottom) - max(a.top, b.top)
                val minH = max(1f, min(a.height, b.height))
                if (vOverlap > minH * 0.22f) {
                    if (b.centerX < aCenterX) {
                        val midpoint = if (b.right <= a.left) {
                            (b.right + a.left) * 0.5f + gutterPx * 0.5f
                        } else {
                            (b.centerX + aCenterX) * 0.5f + gutterPx * 0.5f
                        }
                        if (midpoint > laneL) {
                            laneL = min(midpoint, a.left)
                            hasL = true
                        }
                    } else if (b.centerX > aCenterX) {
                        val midpoint = if (a.right <= b.left) {
                            (a.right + b.left) * 0.5f - gutterPx * 0.5f
                        } else {
                            (aCenterX + b.centerX) * 0.5f - gutterPx * 0.5f
                        }
                        if (midpoint < laneR) {
                            laneR = max(midpoint, a.right)
                            hasR = true
                        }
                    }
                }

                // Vertical stack check: overlapping or nearby horizontal bands
                val hExpandedOverlap = min(a.right + 16f, b.right + 16f) - max(a.left - 16f, b.left - 16f)
                if (hExpandedOverlap > 8f) {
                    if (b.centerY < aCenterY) {
                        val midpoint = (b.bottom + a.top) * 0.5f + gutterPx * 0.5f
                        if (midpoint > laneT && midpoint <= aCenterY) {
                            laneT = midpoint
                            hasV = true
                        }
                    } else if (b.centerY > aCenterY) {
                        val midpoint = (a.bottom + b.top) * 0.5f - gutterPx * 0.5f
                        if (midpoint < laneB && midpoint >= aCenterY) {
                            laneB = midpoint
                            hasV = true
                        }
                    }
                }
            }

            result += AvailableLane(
                left = min(laneL, a.left),
                top = min(laneT, a.top),
                right = max(laneR, a.right),
                bottom = max(laneB, a.bottom),
                hasLeftNeighbor = hasL,
                hasRightNeighbor = hasR,
                hasVerticalNeighbor = hasV
            )
        }
        return result
    }

    /**
     * Iteratively pushes overlapping fitted pills apart along the minimum-penetration axis
     * while staying within `[marginPx, canvas - marginPx]`.
     */
    fun resolvePillCollisions(
        rects: MutableList<BoxF>,
        canvasWidth: Float,
        canvasHeight: Float,
        gutterPx: Float,
        marginPx: Float,
        maxIterations: Int = 8
    ) {
        val n = rects.size
        if (n <= 1) return

        val minX = marginPx
        val maxX = max(marginPx + 1f, canvasWidth - marginPx)
        val minY = marginPx
        val maxY = max(marginPx + 1f, canvasHeight - marginPx)

        for (iter in 0 until maxIterations) {
            var anyMoved = false

            for (i in 0 until n) {
                for (j in (i + 1) until n) {
                    val a = rects[i]
                    val b = rects[j]

                    val ovX = min(a.right, b.right) + gutterPx - max(a.left, b.left)
                    val ovY = min(a.bottom, b.bottom) + gutterPx - max(a.top, b.top)
                    if (ovX <= 0.5f || ovY <= 0.5f) continue

                    val dxCenters = abs(a.centerX - b.centerX)
                    val dyCenters = abs(a.centerY - b.centerY)

                    // Separate horizontally if pills are side-by-side AND horizontal push is reasonable
                    val preferHorizontal = (dxCenters > dyCenters * 1.1f && ovX < ovY * 2.4f) &&
                        (a.width + b.width + gutterPx <= (maxX - minX))

                    if (preferHorizontal) {
                        val leftIdx = if (a.centerX <= b.centerX) i else j
                        val rightIdx = if (leftIdx == i) j else i
                        val leftBox = rects[leftIdx]
                        val rightBox = rects[rightIdx]

                        val half = ovX * 0.5f
                        val canPushLeft = max(0f, leftBox.left - minX)
                        val canPushRight = max(0f, maxX - rightBox.right)

                        var pushL = min(half, canPushLeft)
                        var pushR = min(half, canPushRight)
                        val leftoverL = half - pushL
                        val leftoverR = half - pushR
                        if (leftoverL > 0f) pushR = min(canPushRight, pushR + leftoverL)
                        if (leftoverR > 0f) pushL = min(canPushLeft, pushL + leftoverR)

                        if (pushL > 0.25f) {
                            rects[leftIdx] = leftBox.offset(-pushL, 0f)
                            anyMoved = true
                        }
                        if (pushR > 0.25f) {
                            rects[rightIdx] = rightBox.offset(pushR, 0f)
                            anyMoved = true
                        }
                    } else {
                        val topIdx = if (a.centerY <= b.centerY) i else j
                        val bottomIdx = if (topIdx == i) j else i
                        val topBox = rects[topIdx]
                        val bottomBox = rects[bottomIdx]

                        // Bias push slightly downward unless near screen bottom, where we pull upward cleanly
                        val wantUp = ovY * 0.42f
                        val wantDown = ovY * 0.58f
                        val canPushUp = max(0f, topBox.top - minY)
                        val canPushDown = max(0f, maxY - bottomBox.bottom)

                        var pushU = min(wantUp, canPushUp)
                        var pushD = min(wantDown, canPushDown)
                        val leftoverU = wantUp - pushU
                        val leftoverD = wantDown - pushD
                        if (leftoverD > 0f) pushU = min(canPushUp, pushU + leftoverD)
                        if (leftoverU > 0f) pushD = min(canPushDown, pushD + leftoverU)

                        if (pushU > 0.25f) {
                            rects[topIdx] = topBox.offset(0f, -pushU)
                            anyMoved = true
                        }
                        if (pushD > 0.25f) {
                            rects[bottomIdx] = bottomBox.offset(0f, pushD)
                            anyMoved = true
                        }
                    }
                }
            }

            if (!anyMoved) break
        }
    }
}

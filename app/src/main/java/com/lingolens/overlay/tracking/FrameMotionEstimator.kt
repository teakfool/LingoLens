package com.lingolens.overlay.tracking

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lightweight masked 2D optical-flow & scene-change estimator.
 *
 * Operates on downscaled grayscale frames (~120x210) in < 3 ms with zero per-frame
 * heap churn for pixel buffers. Supports:
 * - Masking out our own rendered overlay pills + floating widget in Full-Screen capture mode
 *   so stationary overlay badges never bias screen-scroll motion estimation.
 * - Hierarchical coarse-to-fine 2D SAD block matching across a 4x6 patch grid.
 * - Robust median global displacement consensus (tracks browser scrolling & game camera pans
 *   even when localized HUD elements stay fixed or VFX particles animate).
 * - Per-patch localized motion sampling (tracks moving game speech bubbles or inner scroll views!).
 * - Motion-compensated residual scene-change score (detects new RPG dialogue or page navigation
 *   to trigger an immediate OCR pass).
 */
class FrameMotionEstimator(
    private val maxAnalysisDimension: Int = 200
) {

    data class PatchMotion(
        val screenCenterX: Float,
        val screenCenterY: Float,
        val dxScreen: Float,
        val dyScreen: Float,
        val confidence: Float
    )

    data class MotionResult(
        val globalDxScreen: Float,
        val globalDyScreen: Float,
        val residualChangeScore: Float, // 0f = identical after motion compensation, 1f = total scene change
        val rawFrameDiffScore: Float,   // 0f..1f uncompensated change
        val patchMotions: List<PatchMotion>,
        val hasReliableMotion: Boolean
    ) {
        /**
         * Samples localized motion at [box] by blending nearby confident patch vectors
         * with global consensus. If a localized element (like a moving game dialogue box)
         * moves differently from the background, nearby textured patches guide it smoothly.
         */
        fun sampleMotionFor(box: BoxF, screenWidth: Float, screenHeight: Float): Pair<Float, Float> {
            if (!hasReliableMotion) return 0f to 0f
            if (patchMotions.isEmpty()) return globalDxScreen to globalDyScreen

            val radius = max(screenWidth, screenHeight) * 0.22f
            var weightSum = 0.6f // Prior weight on global consensus for stability
            var accDx = globalDxScreen * weightSum
            var accDy = globalDyScreen * weightSum

            val cx = box.centerX
            val cy = box.centerY

            for (patch in patchMotions) {
                val dist = kotlin.math.hypot(patch.screenCenterX - cx, patch.screenCenterY - cy)
                if (dist <= radius) {
                    val spatialW = (1f - dist / radius) * patch.confidence
                    if (spatialW > 0.05f) {
                        accDx += patch.dxScreen * spatialW
                        accDy += patch.dyScreen * spatialW
                        weightSum += spatialW
                    }
                }
            }
            return (accDx / weightSum) to (accDy / weightSum)
        }
    }

    private var prevWidth = 0
    private var prevHeight = 0
    private var prevLuma: ByteArray? = null
    private var currLuma: ByteArray? = null
    private var maskBuffer: BooleanArray? = null
    private var rowPixels: IntArray? = null

    fun reset() {
        prevLuma = null
        prevWidth = 0
        prevHeight = 0
    }

    /**
     * Extracts downscaled luma from [bitmap] and estimates motion relative to the previous frame.
     */
    fun estimateFromBitmap(
        bitmap: Bitmap,
        screenWidth: Int,
        screenHeight: Int,
        maskedScreenRects: List<BoxF> = emptyList()
    ): MotionResult {
        val srcW = bitmap.width
        val srcH = bitmap.height
        if (srcW < 16 || srcH < 16) {
            return MotionResult(0f, 0f, 0f, 0f, emptyList(), false)
        }

        val scale = maxAnalysisDimension.toFloat() / max(srcW, srcH).toFloat()
        val dstW = max(32, (srcW * scale).roundToInt())
        val dstH = max(32, (srcH * scale).roundToInt())

        val luma = ensureCurrBuffer(dstW, dstH)
        val row = ensureRowBuffer(srcW)

        // Fast nearest-grid luma subsampling (reads only dstH rows instead of full bitmap copy)
        val stepX = srcW.toFloat() / dstW.toFloat()
        val stepY = srcH.toFloat() / dstH.toFloat()

        for (y in 0 until dstH) {
            val sy = (y * stepY).toInt().coerceIn(0, srcH - 1)
            bitmap.getPixels(row, 0, srcW, 0, sy, srcW, 1)
            val rowOffset = y * dstW
            for (x in 0 until dstW) {
                val sx = (x * stepX).toInt().coerceIn(0, srcW - 1)
                val px = row[sx]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                // Fast integer BT.601 luma approximation
                val lum = (77 * r + 150 * g + 29 * b) ushr 8
                luma[rowOffset + x] = lum.toByte()
            }
        }

        return estimateFromLuma(
            lumaFrame = luma,
            width = dstW,
            height = dstH,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            maskedScreenRects = maskedScreenRects
        )
    }

    /**
     * Pure-Kotlin luma estimator suitable for both live pipeline and deterministic JVM tests.
     */
    fun estimateFromLuma(
        lumaFrame: ByteArray,
        width: Int,
        height: Int,
        screenWidth: Int,
        screenHeight: Int,
        maskedScreenRects: List<BoxF> = emptyList()
    ): MotionResult {
        val previous = prevLuma
        if (previous == null || prevWidth != width || prevHeight != height) {
            prevLuma = lumaFrame.copyOf()
            prevWidth = width
            prevHeight = height
            return MotionResult(0f, 0f, 0f, 0f, emptyList(), false)
        }

        val scaleToScreenX = screenWidth.toFloat() / width.toFloat()
        val scaleToScreenY = screenHeight.toFloat() / height.toFloat()
        val mask = buildMask(width, height, screenWidth, screenHeight, maskedScreenRects)

        val gridCols = 4
        val gridRows = 6
        val patchW = max(10, width / (gridCols + 1))
        val patchH = max(10, height / (gridRows + 1))
        val maxShiftX = max(8, min(20, width / 6))
        val maxShiftY = max(10, min(28, height / 6))

        val patchResults = mutableListOf<PatchMotion>()
        val candidateDx = mutableListOf<Float>()
        val candidateDy = mutableListOf<Float>()

        for (gr in 0 until gridRows) {
            for (gc in 0 until gridCols) {
                val px = ((gc + 0.5f) * width / gridCols - patchW * 0.5f).toInt()
                    .coerceIn(maxShiftX, max(maxShiftX, width - patchW - maxShiftX))
                val py = ((gr + 0.5f) * height / gridRows - patchH * 0.5f).toInt()
                    .coerceIn(maxShiftY, max(maxShiftY, height - patchH - maxShiftY))

                if (px + patchW >= width - 1 || py + patchH >= height - 1) continue

                // Skip patches that are heavily masked or have near-zero visual texture
                val textureInfo = inspectPatchTextureAndMask(previous, mask, width, px, py, patchW, patchH)
                if (textureInfo.unmaskedCount < (patchW * patchH) / 4 || textureInfo.meanAbsGradient < 4.5f) {
                    continue
                }

                // 1. Coarse search (stride 3px) with mild distance regularization to prevent periodic aliasing
                var bestDx = 0
                var bestDy = 0
                var bestScore = Float.MAX_VALUE
                var bestRawSad = Float.MAX_VALUE

                var dy = -maxShiftY
                while (dy <= maxShiftY) {
                    var dx = -maxShiftX
                    while (dx <= maxShiftX) {
                        val sad = computeMaskedSad(
                            prev = previous,
                            curr = lumaFrame,
                            mask = mask,
                            w = width,
                            h = height,
                            px = px,
                            py = py,
                            pw = patchW,
                            ph = patchH,
                            shiftX = dx,
                            shiftY = dy,
                            step = 2
                        )
                        val score = if (sad < Float.MAX_VALUE) sad + 0.14f * (abs(dx) + abs(dy)) else Float.MAX_VALUE
                        if (score < bestScore) {
                            bestScore = score
                            bestRawSad = sad
                            bestDx = dx
                            bestDy = dy
                        }
                        dx += 3
                    }
                    dy += 3
                }

                // 2. Fine refinement around coarse winner (stride 1px within [-2..+2])
                val coarseDx = bestDx
                val coarseDy = bestDy
                bestScore = Float.MAX_VALUE
                for (ry in (coarseDy - 2)..(coarseDy + 2)) {
                    if (ry < -maxShiftY || ry > maxShiftY) continue
                    for (rx in (coarseDx - 2)..(coarseDx + 2)) {
                        if (rx < -maxShiftX || rx > maxShiftX) continue
                        val sad = computeMaskedSad(
                            prev = previous,
                            curr = lumaFrame,
                            mask = mask,
                            w = width,
                            h = height,
                            px = px,
                            py = py,
                            pw = patchW,
                            ph = patchH,
                            shiftX = rx,
                            shiftY = ry,
                            step = 1
                        )
                        val score = if (sad < Float.MAX_VALUE) sad + 0.14f * (abs(rx) + abs(ry)) else Float.MAX_VALUE
                        if (score < bestScore) {
                            bestScore = score
                            bestRawSad = sad
                            bestDx = rx
                            bestDy = ry
                        }
                    }
                }

                // Compare against zero-motion SAD to avoid noise jitter on static screens
                val zeroSad = computeMaskedSad(
                    prev = previous,
                    curr = lumaFrame,
                    mask = mask,
                    w = width,
                    h = height,
                    px = px,
                    py = py,
                    pw = patchW,
                    ph = patchH,
                    shiftX = 0,
                    shiftY = 0,
                    step = 1
                )

                val finalDx: Int
                val finalDy: Int
                val chosenSad: Float
                if (zeroSad <= bestRawSad + 1.2f) {
                    finalDx = 0
                    finalDy = 0
                    chosenSad = zeroSad
                } else {
                    finalDx = bestDx
                    finalDy = bestDy
                    chosenSad = bestRawSad
                }

                // Confidence inversely proportional to residual SAD (good match < 18 luma levels)
                val confidence = (1f - (chosenSad / 32f)).coerceIn(0f, 1f)
                if (confidence >= 0.30f) {
                    val dxScreen = finalDx * scaleToScreenX
                    val dyScreen = finalDy * scaleToScreenY
                    candidateDx += dxScreen
                    candidateDy += dyScreen
                    patchResults += PatchMotion(
                        screenCenterX = (px + patchW * 0.5f) * scaleToScreenX,
                        screenCenterY = (py + patchH * 0.5f) * scaleToScreenY,
                        dxScreen = dxScreen,
                        dyScreen = dyScreen,
                        confidence = confidence
                    )
                }
            }
        }

        val hasReliable = candidateDx.size >= 2
        val globalDx = if (hasReliable) median(candidateDx) else 0f
        val globalDy = if (hasReliable) median(candidateDy) else 0f

        val shiftXInt = (globalDx / scaleToScreenX).roundToInt()
        val shiftYInt = (globalDy / scaleToScreenY).roundToInt()

        val rawDiff = computeGlobalDiffRatio(previous, lumaFrame, mask, width, height, 0, 0)
        val residualDiff = computeGlobalDiffRatio(previous, lumaFrame, mask, width, height, shiftXInt, shiftYInt)

        // Store current frame as previous for next iteration
        System.arraycopy(lumaFrame, 0, previous, 0, lumaFrame.size)

        return MotionResult(
            globalDxScreen = globalDx,
            globalDyScreen = globalDy,
            residualChangeScore = residualDiff,
            rawFrameDiffScore = rawDiff,
            patchMotions = patchResults,
            hasReliableMotion = hasReliable
        )
    }

    private data class TextureInfo(val unmaskedCount: Int, val meanAbsGradient: Float)

    private fun inspectPatchTextureAndMask(
        luma: ByteArray,
        mask: BooleanArray,
        w: Int,
        px: Int,
        py: Int,
        pw: Int,
        ph: Int
    ): TextureInfo {
        var unmasked = 0
        var gradSum = 0L
        var gradSamples = 0
        for (y in py until (py + ph) step 2) {
            val row = y * w
            for (x in px until (px + pw - 1) step 2) {
                val idx = row + x
                if (!mask[idx]) {
                    unmasked++
                    val a = luma[idx].toInt() and 0xFF
                    val b = luma[idx + 1].toInt() and 0xFF
                    val c = luma[idx + w].toInt() and 0xFF
                    gradSum += abs(a - b) + abs(a - c)
                    gradSamples++
                }
            }
        }
        val meanGrad = if (gradSamples > 0) gradSum.toFloat() / gradSamples.toFloat() else 0f
        return TextureInfo(unmasked * 4, meanGrad)
    }

    private fun computeMaskedSad(
        prev: ByteArray,
        curr: ByteArray,
        mask: BooleanArray,
        w: Int,
        h: Int,
        px: Int,
        py: Int,
        pw: Int,
        ph: Int,
        shiftX: Int,
        shiftY: Int,
        step: Int
    ): Float {
        var sadSum = 0L
        var count = 0
        val yEnd = min(py + ph, h)
        val xEnd = min(px + pw, w)

        var y = py
        while (y < yEnd) {
            val ny = y + shiftY
            if (ny in 0 until h) {
                val prevRow = y * w
                val currRow = ny * w
                var x = px
                while (x < xEnd) {
                    val nx = x + shiftX
                    if (nx in 0 until w) {
                        val pIdx = prevRow + x
                        val cIdx = currRow + nx
                        if (!mask[pIdx] && !mask[cIdx]) {
                            val a = prev[pIdx].toInt() and 0xFF
                            val b = curr[cIdx].toInt() and 0xFF
                            sadSum += abs(a - b)
                            count++
                        }
                    }
                    x += step
                }
            }
            y += step
        }
        return if (count >= 12) sadSum.toFloat() / count.toFloat() else Float.MAX_VALUE
    }

    private fun computeGlobalDiffRatio(
        prev: ByteArray,
        curr: ByteArray,
        mask: BooleanArray,
        w: Int,
        h: Int,
        shiftX: Int,
        shiftY: Int
    ): Float {
        var changed = 0
        var total = 0
        val marginX = max(2, abs(shiftX))
        val marginY = max(2, abs(shiftY))
        var y = marginY
        while (y < h - marginY) {
            val ny = y + shiftY
            if (ny in 0 until h) {
                val pRow = y * w
                val cRow = ny * w
                var x = marginX
                while (x < w - marginX) {
                    val nx = x + shiftX
                    if (nx in 0 until w) {
                        val pIdx = pRow + x
                        val cIdx = cRow + nx
                        if (!mask[pIdx] && !mask[cIdx]) {
                            val diff = abs((prev[pIdx].toInt() and 0xFF) - (curr[cIdx].toInt() and 0xFF))
                            if (diff > 18) changed++
                            total++
                        }
                    }
                    x += 2
                }
            }
            y += 2
        }
        return if (total > 0) changed.toFloat() / total.toFloat() else 0f
    }

    private fun buildMask(
        w: Int,
        h: Int,
        screenW: Int,
        screenH: Int,
        maskedScreenRects: List<BoxF>
    ): BooleanArray {
        val needed = w * h
        var buf = maskBuffer
        if (buf == null || buf.size != needed) {
            buf = BooleanArray(needed)
            maskBuffer = buf
        } else {
            buf.fill(false)
        }

        if (maskedScreenRects.isEmpty() || screenW <= 0 || screenH <= 0) return buf

        val sx = w.toFloat() / screenW.toFloat()
        val sy = h.toFloat() / screenH.toFloat()

        for (rect in maskedScreenRects) {
            val l = (rect.left * sx - 2f).toInt().coerceIn(0, w - 1)
            val t = (rect.top * sy - 2f).toInt().coerceIn(0, h - 1)
            val r = (rect.right * sx + 2f).toInt().coerceIn(0, w - 1)
            val b = (rect.bottom * sy + 2f).toInt().coerceIn(0, h - 1)
            for (y in t..b) {
                val row = y * w
                for (x in l..r) {
                    buf[row + x] = true
                }
            }
        }
        return buf
    }

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) * 0.5f
    }

    private fun ensureCurrBuffer(w: Int, h: Int): ByteArray {
        val size = w * h
        val existing = currLuma
        if (existing != null && existing.size == size) return existing
        return ByteArray(size).also { currLuma = it }
    }

    private fun ensureRowBuffer(srcW: Int): IntArray {
        val existing = rowPixels
        if (existing != null && existing.size >= srcW) return existing
        return IntArray(srcW).also { rowPixels = it }
    }
}

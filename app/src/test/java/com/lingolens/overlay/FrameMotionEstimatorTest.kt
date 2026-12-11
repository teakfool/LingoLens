package com.lingolens.overlay

import com.lingolens.overlay.tracking.BoxF
import com.lingolens.overlay.tracking.FrameMotionEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FrameMotionEstimatorTest {

    /**
     * Generates a realistic non-periodic synthetic screen (like a webpage/game UI with
     * varied blocks, borders, and pseudo-random hashed detail) shifted by (shiftX, shiftY).
     */
    private fun generateSceneFrame(w: Int, h: Int, shiftX: Int, shiftY: Int, seed: Int = 1): ByteArray {
        val out = ByteArray(w * h)
        for (y in 0 until h) {
            val sy = y - shiftY
            for (x in 0 until w) {
                val sx = x - shiftX
                // Non-periodic multi-scale spatial hash (blocky UI cards + fine text-like glyphs)
                val bx = Math.floorDiv(sx, 7)
                val by = Math.floorDiv(sy, 7)
                val blockHash = hash2d(bx, by, seed) and 0xFF
                val fineHash = hash2d(sx / 2, sy / 2, seed * 31 + 7) and 0x7F
                val lum = ((blockHash * 2 + fineHash) / 3).coerceIn(10, 245)
                out[y * w + x] = lum.toByte()
            }
        }
        return out
    }

    private fun hash2d(x: Int, y: Int, seed: Int): Int {
        var h = x * 374761393 + y * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        return h xor (h ushr 16)
    }

    @Test
    fun recoversVerticalScrollMotionAccurately() {
        val w = 100
        val h = 180
        val screenW = 1000
        val screenH = 1800
        val estimator = FrameMotionEstimator()

        val f0 = generateSceneFrame(w, h, shiftX = 0, shiftY = 0, seed = 1)
        estimator.estimateFromLuma(f0, w, h, screenW, screenH)

        // Simulate user scrolling content UP by 6 downscaled px (= -60 screen px)
        val f1 = generateSceneFrame(w, h, shiftX = 0, shiftY = -6, seed = 1)
        val result = estimator.estimateFromLuma(f1, w, h, screenW, screenH)

        assertTrue("Motion should be reliable", result.hasReliableMotion)
        assertTrue("Horizontal drift should be near 0, got ${result.globalDxScreen}", abs(result.globalDxScreen) <= 10f)
        assertEquals(-60f, result.globalDyScreen, 10f)
        assertTrue("Compensated residual diff should stay low: ${result.residualChangeScore}", result.residualChangeScore < 0.06f)
    }

    @Test
    fun ignoresMaskedStationaryOverlayWhileTrackingBackgroundScroll() {
        val w = 100
        val h = 180
        val screenW = 1000
        val screenH = 1800
        val estimator = FrameMotionEstimator()

        val f0 = generateSceneFrame(w, h, shiftX = 0, shiftY = 0, seed = 2)
        // Paint a static bright overlay pill across the middle
        val pillScreen = BoxF(200f, 700f, 800f, 950f)
        paintStaticRect(f0, w, h, 20, 70, 80, 95, 240)
        estimator.estimateFromLuma(f0, w, h, screenW, screenH, listOf(pillScreen))

        // Background scrolls down by +5 downscaled px (+50 screen px), while overlay pill stays fixed!
        val f1 = generateSceneFrame(w, h, shiftX = 0, shiftY = 5, seed = 2)
        paintStaticRect(f1, w, h, 20, 70, 80, 95, 240)
        val result = estimator.estimateFromLuma(f1, w, h, screenW, screenH, listOf(pillScreen))

        assertTrue("Motion should remain reliable with masked overlay", result.hasReliableMotion)
        assertEquals(50f, result.globalDyScreen, 10f)
    }

    @Test
    fun detectsSuddenSceneChange() {
        val w = 100
        val h = 180
        val estimator = FrameMotionEstimator()

        val f0 = generateSceneFrame(w, h, shiftX = 0, shiftY = 0, seed = 10)
        estimator.estimateFromLuma(f0, w, h, 1000, 1800)

        // Brand-new screen (different page / game menu)
        val f1 = generateSceneFrame(w, h, shiftX = 0, shiftY = 0, seed = 99)
        val result = estimator.estimateFromLuma(f1, w, h, 1000, 1800)

        assertTrue("Residual scene change should be high, got ${result.residualChangeScore}", result.residualChangeScore > 0.35f)
    }

    private fun paintStaticRect(buf: ByteArray, w: Int, h: Int, l: Int, t: Int, r: Int, b: Int, lum: Int) {
        for (y in t.coerceIn(0, h - 1)..b.coerceIn(0, h - 1)) {
            for (x in l.coerceIn(0, w - 1)..r.coerceIn(0, w - 1)) {
                buf[y * w + x] = lum.toByte()
            }
        }
    }
}

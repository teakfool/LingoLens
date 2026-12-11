package com.lingolens.overlay

import com.lingolens.overlay.tracking.BoxF
import com.lingolens.overlay.tracking.FrameMotionEstimator
import com.lingolens.overlay.tracking.TextTrackManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTrackManagerTest {

    @Test
    fun preservesTrackIdAndCachedTranslationWhenTextMoves() {
        val tracker = TextTrackManager(maxStaleOcrCycles = 2)

        val jobs1 = tracker.reconcileOcrFrame(
            observations = listOf(
                TextTrackManager.OcrObservation(
                    sourceText = "冒険を始める",
                    box = BoxF(100f, 500f, 400f, 560f),
                    backgroundLuminance = 0.15f,
                    langHint = "ja"
                )
            ),
            nowMs = 1000L,
            screenWidth = 1080f,
            screenHeight = 2400f
        )
        assertEquals(1, jobs1.size)
        val firstId = jobs1.first().trackId
        tracker.applyTranslationResult(firstId, "冒険を始める", "Start Adventure", "ja")

        // Step animation so pill fades in
        repeat(20) { tracker.stepAnimation(0.016f, 25f) }
        assertEquals(1, tracker.activeCount())

        // Apply optical-flow vertical motion (-80px)
        val motion = FrameMotionEstimator.MotionResult(
            globalDxScreen = 0f,
            globalDyScreen = -80f,
            residualChangeScore = 0.01f,
            rawFrameDiffScore = 0.1f,
            patchMotions = emptyList(),
            hasReliableMotion = true
        )
        assertTrue(tracker.applyVisualMotion(motion, 1080f, 2400f, 0.033f))

        // Next OCR frame confirms same text at shifted Y (420..480) -> should NOT request re-translation!
        val jobs2 = tracker.reconcileOcrFrame(
            observations = listOf(
                TextTrackManager.OcrObservation(
                    sourceText = "冒険を始める",
                    box = BoxF(100f, 420f, 400f, 480f),
                    backgroundLuminance = 0.15f,
                    langHint = "ja"
                )
            ),
            nowMs = 1350L,
            screenWidth = 1080f,
            screenHeight = 2400f
        )
        assertEquals("Matched moved track should reuse cached translation", 0, jobs2.size)
        assertEquals(1, tracker.activeCount())
    }

    @Test
    fun filtersSelfOverlayEnglishEchoInFullScreenMode() {
        val tracker = TextTrackManager(maxStaleOcrCycles = 2)

        val jobs1 = tracker.reconcileOcrFrame(
            observations = listOf(
                TextTrackManager.OcrObservation(
                    sourceText = "設定を開く",
                    box = BoxF(120f, 300f, 360f, 355f),
                    backgroundLuminance = 0.2f,
                    langHint = "ja"
                )
            ),
            nowMs = 1000L,
            screenWidth = 1080f,
            screenHeight = 2400f
        )
        tracker.applyTranslationResult(jobs1.first().trackId, "設定を開く", "Open Settings", "ja")
        repeat(15) { tracker.stepAnimation(0.016f, 25f) }

        // If OCR accidentally reads our own rendered "Open Settings" at the exact same location, reject it!
        val jobs2 = tracker.reconcileOcrFrame(
            observations = listOf(
                TextTrackManager.OcrObservation(
                    sourceText = "Open Settings",
                    box = BoxF(122f, 302f, 362f, 354f),
                    backgroundLuminance = 0.2f,
                    langHint = "en"
                )
            ),
            nowMs = 1500L,
            screenWidth = 1080f,
            screenHeight = 2400f,
            enableSelfFeedbackFilter = true
        )
        assertEquals("Self-rendered English badge should be ignored by echo filter", 0, jobs2.size)
    }

    @Test
    fun survivesTransientSingleFrameDropoutAndFadesOutAfterGraceWindow() {
        val tracker = TextTrackManager(maxStaleOcrCycles = 2)
        val jobs = tracker.reconcileOcrFrame(
            observations = listOf(
                TextTrackManager.OcrObservation(
                    sourceText = "메뉴",
                    box = BoxF(50f, 100f, 200f, 150f),
                    backgroundLuminance = 0.1f,
                    langHint = "ko"
                )
            ),
            nowMs = 1000L,
            screenWidth = 1080f,
            screenHeight = 2400f
        )
        tracker.applyTranslationResult(jobs.first().trackId, "메뉴", "Menu", "ko")
        repeat(20) { tracker.stepAnimation(0.016f, 25f) }

        // 1 missed OCR frame -> still alive (staleCycles = 1 <= 2)
        tracker.reconcileOcrFrame(emptyList(), 1300L, 1080f, 2400f)
        assertEquals(1, tracker.activeCount())

        // 2 more missed OCR frames -> exceeds grace window and fades out
        tracker.reconcileOcrFrame(emptyList(), 1600L, 1080f, 2400f)
        tracker.reconcileOcrFrame(emptyList(), 1900L, 1080f, 2400f)
        repeat(35) { tracker.stepAnimation(0.016f, 25f) }
        assertEquals(0, tracker.activeCount())
    }

    @Test
    fun compensatesAsyncOcrLatencyWithoutSnapBackDuringScroll() {
        val tracker = TextTrackManager(maxStaleOcrCycles = 2)

        // Frame captured when Persian headline was at Y = 800..860
        val jobs1 = tracker.reconcileOcrFrame(
            observations = listOf(
                TextTrackManager.OcrObservation(
                    sourceText = "سلام دنیا",
                    box = BoxF(100f, 800f, 500f, 860f),
                    backgroundLuminance = 0.9f,
                    langHint = "fa"
                )
            ),
            nowMs = 1000L,
            screenWidth = 1080f,
            screenHeight = 2400f
        )
        tracker.applyTranslationResult(jobs1.first().trackId, "سلام دنیا", "Hello World", "fa")
        repeat(15) { tracker.stepAnimation(0.016f, 34f) }

        // While next OCR pass is in flight (~120 ms), user scrolls UP by -140 px (3 optical-flow steps)
        val scrollStep = FrameMotionEstimator.MotionResult(
            globalDxScreen = 0f,
            globalDyScreen = -70f,
            residualChangeScore = 0.01f,
            rawFrameDiffScore = 0.08f,
            patchMotions = emptyList(),
            hasReliableMotion = true
        )
        tracker.applyVisualMotion(scrollStep, 1080f, 2400f, 0.034f)
        tracker.applyVisualMotion(scrollStep, 1080f, 2400f, 0.034f)

        // OCR finally returns the old snapshot box (Y=800..860) WITH motionCompDy = -140f!
        // Because of latency compensation, it matches the scrolled track at Y=660..720 and does NOT snap back to 800!
        val jobs2 = tracker.reconcileOcrFrame(
            observations = listOf(
                TextTrackManager.OcrObservation(
                    sourceText = "سلام دنیا",
                    box = BoxF(100f, 800f, 500f, 860f),
                    backgroundLuminance = 0.9f,
                    langHint = "fa"
                )
            ),
            nowMs = 1150L,
            screenWidth = 1080f,
            screenHeight = 2400f,
            motionCompDx = 0f,
            motionCompDy = -140f
        )
        assertEquals("Latency-compensated OCR result should reuse existing track", 0, jobs2.size)
        val boxes = tracker.snapshotTargetBoxes()
        assertEquals(1, boxes.size)
        assertTrue(
            "Target Y should stay near scrolled position (~660), not snap back to 800 (got ${boxes.first().top})",
            boxes.first().top < 690f && boxes.first().top > 630f
        )
    }
}

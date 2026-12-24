package com.lingolens.overlay

import com.lingolens.overlay.overlay.OverlayLayoutSolver
import com.lingolens.overlay.overlay.UiTextCompactor
import com.lingolens.overlay.tracking.BoxF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class OverlayLayoutSolverTest {

    @Test
    fun clampsHorizontalLanesBetweenAdjacentGameButtons() {
        // Simulates adjacent buttons: [Server 23] right next to [Switch Server]
        val anchors = listOf(
            BoxF(240f, 1650f, 650f, 1715f),
            BoxF(680f, 1655f, 890f, 1715f)
        )
        val lanes = OverlayLayoutSolver.computeAvailableLanes(
            anchors = anchors,
            canvasWidth = 1080f,
            canvasHeight = 2400f,
            gutterPx = 10f,
            marginPx = 12f
        )
        assertEquals(2, lanes.size)
        assertTrue("Left button should detect right neighbor", lanes[0].hasRightNeighbor)
        assertTrue("Right button should detect left neighbor", lanes[1].hasLeftNeighbor)
        assertTrue(
            "Horizontal lanes must not overlap (${lanes[0].right} vs ${lanes[1].left})",
            lanes[0].right <= lanes[1].left + 0.5f
        )
    }

    @Test
    fun resolvesDenseBottomStackedFootnotesWithZeroOverlap() {
        // Simulates 5 tightly stacked legal/ICP lines near the bottom of a 1080x2400 screen
        val rects = mutableListOf(
            BoxF(60f, 2120f, 1020f, 2180f),
            BoxF(60f, 2155f, 1020f, 2220f),
            BoxF(60f, 2195f, 1020f, 2260f),
            BoxF(60f, 2235f, 520f, 2300f),
            BoxF(480f, 2240f, 1020f, 2305f)
        )

        OverlayLayoutSolver.resolvePillCollisions(
            rects = rects,
            canvasWidth = 1080f,
            canvasHeight = 2400f,
            gutterPx = 6f,
            marginPx = 10f,
            maxIterations = 10
        )

        // Verify all pills stay inside screen bounds and zero pairs have significant overlap
        for (i in rects.indices) {
            val a = rects[i]
            assertTrue("Top bound violated: ${a.top}", a.top >= 9.5f)
            assertTrue("Bottom bound violated: ${a.bottom}", a.bottom <= 2390.5f)
            for (j in (i + 1) until rects.size) {
                val b = rects[j]
                val ovX = min(a.right, b.right) - max(a.left, b.left)
                val ovY = min(a.bottom, b.bottom) - max(a.top, b.top)
                assertTrue(
                    "Pills $i and $j still overlap significantly: ovX=$ovX, ovY=$ovY",
                    ovX <= 1.0f || ovY <= 1.0f
                )
            }
        }
    }

    @Test
    fun compactsNoisyGameUiTranslationsCleanly() {
        assertEquals(
            "Relaxation tips",
            UiTextCompactor.formatForPill("Relaxation tips \"", isTightBox = true, conciseEnabled = true)
        )
        assertEquals(
            "23 service three countries",
            UiTextCompactor.formatForPill(
                "23 service three countries 23 service",
                isTightBox = true,
                conciseEnabled = true
            )
        )
        assertEquals(
            "Hottoria Tech Ltd.",
            UiTextCompactor.formatForPill(
                "Hottoria Technology Co., Ltd.",
                isTightBox = true,
                conciseEnabled = true
            )
        )
        assertEquals(
            "Settings",
            UiTextCompactor.formatForPill("The Settings.", isTightBox = true, conciseEnabled = true)
        )
    }
}

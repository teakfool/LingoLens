package com.lingolens.overlay.tracking

import android.graphics.Color
import com.lingolens.overlay.model.TrackedOverlay
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Persistent multi-object text tracker keeping translated overlay pills tightly glued
 * on top of scrolling web articles and moving game text.
 *
 * v1.2.0 accuracy improvements:
 * 1. **Async OCR Latency Compensation (`motionCompDx`, `motionCompDy`)**: Shifts incoming
 *    OCR bounding boxes forward by the visual motion accumulated while OCR was executing,
 *    eliminating rubber-band snap-backs during scrolling.
 * 2. **120 Hz Velocity-Extrapolated Interpolation**: Predicts gently forward along smoothed
 *    velocity `(velocityX, velocityY)` for up to 42 ms between 30 Hz optical-flow updates,
 *    eliminating visible trailing lag while decaying rapidly to zero when motion stops.
 * 3. Preserves sampled perimeter background RGB color (`backgroundColorRgb`) for Seamless Cover.
 */
class TextTrackManager(
    private val maxStaleOcrCycles: Int = 2
) {

    data class OcrObservation(
        val sourceText: String,
        val box: BoxF,
        val backgroundLuminance: Float,
        val backgroundColorRgb: Int = 0xFF1C2028.toInt(),
        val langHint: String? = null
    )

    data class PendingTranslationJob(
        val trackId: Long,
        val sourceText: String,
        val langHint: String?
    )

    data class TrackRecord(
        val trackId: Long,
        var sourceText: String,
        var translatedText: String,
        var sourceLangCode: String,
        var targetBox: BoxF,
        var displayBox: BoxF,
        var backgroundLuminance: Float,
        var backgroundColorRgb: Int = 0xFF1C2028.toInt(),
        var alpha: Float = 0f,
        var targetAlpha: Float = 1f,
        var velocityX: Float = 0f,
        var velocityY: Float = 0f,
        var predictionElapsedSec: Float = 0f,
        var staleCycles: Int = 0,
        var lastSeenMs: Long = 0L
    )

    private val lock = Any()
    private val tracks = LinkedHashMap<Long, TrackRecord>()
    private var nextTrackId = 1L

    /**
     * Propagates high-precision sub-pixel optical flow to the true measured anchor (`targetBox`)
     * and updates smoothed velocity for non-mutating 120 Hz visual lookahead (zero double-counting!).
     */
    fun applyVisualMotion(
        motion: FrameMotionEstimator.MotionResult,
        screenWidth: Float,
        screenHeight: Float,
        dtSeconds: Float
    ): Boolean = synchronized(lock) {
        if (!motion.hasReliableMotion || tracks.isEmpty()) return false
        val safeDt = dtSeconds.coerceIn(0.010f, 0.16f)
        var anyMoved = false

        val iterator = tracks.values.iterator()
        while (iterator.hasNext()) {
            val track = iterator.next()
            val (dx, dy) = motion.sampleMotionFor(track.targetBox, screenWidth, screenHeight)
            val mag = hypot(dx, dy)
            if (mag > 0.25f) {
                // Always update TRUE anchor solely with measured optical-flow delta
                track.targetBox = track.targetBox.offset(dx, dy)

                // Gently close any remaining gap between displayBox and true anchor without snapping
                val gapX = track.targetBox.left - track.displayBox.left
                val gapY = track.targetBox.top - track.displayBox.top
                track.displayBox = track.displayBox.offset(gapX * 0.45f, gapY * 0.45f)

                val instVx = (dx / safeDt).coerceIn(-5200f, 5200f)
                val instVy = (dy / safeDt).coerceIn(-7500f, 7500f)
                track.velocityX = track.velocityX * 0.30f + instVx * 0.70f
                track.velocityY = track.velocityY * 0.30f + instVy * 0.70f
                track.predictionElapsedSec = 0f
                anyMoved = true

                if (track.targetBox.isOffScreen(screenWidth, screenHeight, margin = 12f)) {
                    track.targetAlpha = 0f
                    if (track.alpha <= 0.05f) {
                        iterator.remove()
                    }
                }
            } else {
                // Screen stopped moving -> kill residual velocity immediately so pills halt dead-on!
                track.velocityX = 0f
                track.velocityY = 0f
                track.predictionElapsedSec = MAX_PREDICTION_HORIZON_SEC
            }
        }
        anyMoved
    }

    /**
     * Reconciles a new OCR frame's detections against active tracks, compensating for
     * `(motionCompDx, motionCompDy)` accumulated while async OCR was executing.
     */
    fun reconcileOcrFrame(
        observations: List<OcrObservation>,
        nowMs: Long,
        screenWidth: Float,
        screenHeight: Float,
        enableSelfFeedbackFilter: Boolean = true,
        motionCompDx: Float = 0f,
        motionCompDy: Float = 0f,
        isActivelyScrolling: Boolean = false
    ): List<PendingTranslationJob> = synchronized(lock) {
        val pendingJobs = mutableListOf<PendingTranslationJob>()

        // Compensate OCR bounding boxes forward by visual motion observed during OCR flight
        val compensatedObs = if (abs(motionCompDx) > 0.5f || abs(motionCompDy) > 0.5f) {
            observations.mapNotNull { obs ->
                val shifted = obs.box.offset(motionCompDx, motionCompDy)
                if (shifted.isOffScreen(screenWidth, screenHeight, margin = 20f)) {
                    null
                } else {
                    obs.copy(box = shifted)
                }
            }
        } else {
            observations
        }

        val cleanObs = if (enableSelfFeedbackFilter && tracks.isNotEmpty()) {
            compensatedObs.filterNot { obs -> isSelfOverlayEcho(obs) }
        } else {
            compensatedObs
        }

        val activeList = tracks.values.filter { it.targetAlpha > 0f }.toList()
        val matchedTrackIds = HashSet<Long>()
        val matchedObsIndices = HashSet<Int>()

        data class MatchCandidate(val track: TrackRecord, val obsIndex: Int, val score: Float)
        val candidates = mutableListOf<MatchCandidate>()

        val diagNorm = max(1f, hypot(screenWidth, screenHeight) * 0.18f)

        for (track in activeList) {
            for (i in cleanObs.indices) {
                val obs = cleanObs[i]
                val iou = track.targetBox.iou(obs.box)
                val dist = track.targetBox.centerDistanceTo(obs.box)
                val distScore = (1f - dist / diagNorm).coerceIn(0f, 1f)
                val textSim = normalizedSimilarity(track.sourceText, obs.sourceText)

                val combined = (iou * 0.45f) + (distScore * 0.25f) + (textSim * 0.30f)
                val spatiallyPlausible = iou > 0.14f || (dist < diagNorm && textSim >= 0.55f) ||
                    (iou > 0.32f && abs(track.targetBox.height - obs.box.height) < max(track.targetBox.height, obs.box.height) * 0.6f)

                if (spatiallyPlausible && combined >= 0.33f) {
                    candidates += MatchCandidate(track, i, combined)
                }
            }
        }

        candidates.sortByDescending { it.score }

        for (cand in candidates) {
            if (cand.track.trackId in matchedTrackIds || cand.obsIndex in matchedObsIndices) continue
            matchedTrackIds += cand.track.trackId
            matchedObsIndices += cand.obsIndex

            val obs = cleanObs[cand.obsIndex]
            val track = cand.track
            val textChanged = normalizedSimilarity(track.sourceText, obs.sourceText) < 0.88f

            // While actively scrolling, blend small OCR box corrections softly so pills never micro-stutter!
            val boxDrift = track.targetBox.centerDistanceTo(obs.box)
            track.targetBox = if (isActivelyScrolling && !textChanged && boxDrift < 28f) {
                track.targetBox.lerpTo(obs.box, 0.35f)
            } else {
                obs.box
            }
            track.backgroundLuminance = track.backgroundLuminance * 0.35f + obs.backgroundLuminance * 0.65f
            track.backgroundColorRgb = obs.backgroundColorRgb
            track.staleCycles = 0
            track.targetAlpha = 1f
            track.lastSeenMs = nowMs

            if (textChanged) {
                track.sourceText = obs.sourceText
                pendingJobs += PendingTranslationJob(
                    trackId = track.trackId,
                    sourceText = obs.sourceText,
                    langHint = obs.langHint
                )
            } else if (track.translatedText.isEmpty()) {
                pendingJobs += PendingTranslationJob(
                    trackId = track.trackId,
                    sourceText = obs.sourceText,
                    langHint = obs.langHint
                )
            }
        }

        val removeIds = mutableListOf<Long>()
        for (track in tracks.values) {
            if (track.trackId !in matchedTrackIds) {
                track.staleCycles++
                if (track.staleCycles > maxStaleOcrCycles) {
                    track.targetAlpha = 0f
                    if (track.alpha <= 0.03f) {
                        removeIds += track.trackId
                    }
                }
            }
        }
        removeIds.forEach { tracks.remove(it) }

        for (i in cleanObs.indices) {
            if (i in matchedObsIndices) continue
            val obs = cleanObs[i]
            val id = nextTrackId++
            val record = TrackRecord(
                trackId = id,
                sourceText = obs.sourceText,
                translatedText = "",
                sourceLangCode = obs.langHint ?: "auto",
                targetBox = obs.box,
                displayBox = obs.box,
                backgroundLuminance = obs.backgroundLuminance,
                backgroundColorRgb = obs.backgroundColorRgb,
                alpha = 0f,
                targetAlpha = 1f,
                staleCycles = 0,
                lastSeenMs = nowMs
            )
            tracks[id] = record
            pendingJobs += PendingTranslationJob(
                trackId = id,
                sourceText = obs.sourceText,
                langHint = obs.langHint
            )
        }

        pendingJobs
    }

    fun applyTranslationResult(
        trackId: Long,
        expectedSourceText: String,
        translatedText: String?,
        resolvedLangCode: String?
    ) {
        synchronized(lock) {
            val track = tracks[trackId] ?: return
            if (track.sourceText != expectedSourceText) return
            if (translatedText.isNullOrBlank()) {
                tracks.remove(trackId)
            } else {
                track.translatedText = translatedText
                if (!resolvedLangCode.isNullOrBlank()) {
                    track.sourceLangCode = resolvedLangCode
                }
            }
        }
    }

    /**
     * Advances non-mutating visual lead prediction + critically-damped interpolation + fade curves
     * at native display refresh rate (60Hz / 120Hz).
     *
     * Because `targetBox` is NEVER permanently mutated by velocity, pills glide smoothly at 120 Hz
     * between 50–60 Hz optical-flow ticks with ZERO overshoot and ZERO snap-back!
     */
    fun stepAnimation(dtSeconds: Float, stiffness: Float): Boolean = synchronized(lock) {
        if (tracks.isEmpty()) return false
        val safeDt = dtSeconds.coerceIn(0.001f, 0.05f)
        val posAlpha = 1f - exp(-stiffness * safeDt)
        val fadeSpeed = 9.0f
        var stillAnimating = false

        val iter = tracks.values.iterator()
        while (iter.hasNext()) {
            val track = iter.next()

            val visualTarget = if (track.predictionElapsedSec < MAX_PREDICTION_HORIZON_SEC &&
                (abs(track.velocityX) > 25f || abs(track.velocityY) > 25f)
            ) {
                track.predictionElapsedSec = min(MAX_PREDICTION_HORIZON_SEC, track.predictionElapsedSec + safeDt)
                val leadSec = track.predictionElapsedSec
                val leadX = (track.velocityX * leadSec).coerceIn(-65f, 65f)
                val leadY = (track.velocityY * leadSec).coerceIn(-90f, 90f)
                val decay = exp(-12f * safeDt)
                track.velocityX *= decay
                track.velocityY *= decay
                stillAnimating = true
                track.targetBox.offset(leadX, leadY)
            } else {
                // Smoothly decay any tiny leftover velocity so pills settle dead-on at targetBox
                track.velocityX = 0f
                track.velocityY = 0f
                track.targetBox
            }

            val delta = track.displayBox.maxCornerDelta(visualTarget)
            if (delta > 0.25f) {
                track.displayBox = track.displayBox.lerpTo(visualTarget, posAlpha)
                stillAnimating = true
            } else if (delta > 0f) {
                track.displayBox = visualTarget
            }

            val effectiveTargetAlpha = if (track.translatedText.isNotEmpty()) track.targetAlpha else 0f
            val alphaDiff = effectiveTargetAlpha - track.alpha
            if (abs(alphaDiff) > 0.015f) {
                track.alpha = (track.alpha + alphaDiff * min(1f, fadeSpeed * safeDt)).coerceIn(0f, 1f)
                stillAnimating = true
            } else {
                track.alpha = effectiveTargetAlpha
            }

            if (track.targetAlpha <= 0f && track.alpha <= 0.02f) {
                iter.remove()
            }
        }
        stillAnimating
    }

    fun snapshotRenderables(): List<TrackedOverlay> = synchronized(lock) {
        tracks.values.mapNotNull { t ->
            if (t.translatedText.isBlank() || t.alpha <= 0.01f) return@mapNotNull null
            TrackedOverlay(
                trackId = t.trackId,
                sourceText = t.sourceText,
                translatedText = t.translatedText,
                sourceLangCode = t.sourceLangCode,
                targetRect = t.targetBox.toRectF(),
                displayRect = t.displayBox.toRectF(),
                backgroundLuminance = t.backgroundLuminance,
                backgroundColorRgb = t.backgroundColorRgb,
                alpha = t.alpha,
                targetAlpha = t.targetAlpha,
                velocityX = t.velocityX,
                velocityY = t.velocityY,
                staleFrames = t.staleCycles,
                lastUpdatedMs = t.lastSeenMs
            )
        }
    }

    fun activeMaskBoxes(): List<BoxF> = synchronized(lock) {
        tracks.values
            .filter { it.translatedText.isNotEmpty() && it.alpha > 0.05f }
            .map { it.displayBox.expanded(8f, 6f) }
    }

    fun activeCount(): Int = synchronized(lock) {
        tracks.values.count { it.translatedText.isNotEmpty() && it.targetAlpha > 0f }
    }

    fun snapshotTargetBoxes(): List<BoxF> = synchronized(lock) {
        tracks.values.filter { it.targetAlpha > 0f }.map { it.targetBox }
    }

    fun clear() = synchronized(lock) {
        tracks.clear()
    }

    private fun isSelfOverlayEcho(obs: OcrObservation): Boolean {
        val candidate = obs.sourceText.trim().lowercase()
        if (candidate.isEmpty()) return false
        for (track in tracks.values) {
            if (track.translatedText.isBlank()) continue
            if (track.displayBox.iou(obs.box) > 0.35f) {
                val rendered = track.translatedText.trim().lowercase()
                if (normalizedSimilarity(candidate, rendered) >= 0.72f) {
                    return true
                }
            }
        }
        return false
    }

    private fun resolveVerticalOverlaps(screenHeight: Float) {
        val sorted = tracks.values
            .filter { it.targetAlpha > 0f }
            .sortedBy { it.targetBox.top }

        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val curr = sorted[i]
            val horizOverlap = min(prev.targetBox.right, curr.targetBox.right) -
                max(prev.targetBox.left, curr.targetBox.left)
            if (horizOverlap > 12f) {
                val overlapY = prev.targetBox.bottom + 2f - curr.targetBox.top
                if (overlapY > 0f && overlapY < curr.targetBox.height * 0.45f) {
                    val shift = min(overlapY, max(0f, screenHeight - curr.targetBox.bottom))
                    if (shift > 0f) {
                        curr.targetBox = curr.targetBox.offset(0f, shift)
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_PREDICTION_HORIZON_SEC = 0.024f

        fun normalizedSimilarity(a: String, b: String): Float {
            val s1 = a.trim().lowercase()
            val s2 = b.trim().lowercase()
            if (s1 == s2) return 1f
            if (s1.isEmpty() || s2.isEmpty()) return 0f
            val maxLen = max(s1.length, s2.length)
            if (maxLen > 96) {
                val prefixLen = min(s1.length, s2.length)
                var same = 0
                for (i in 0 until prefixLen) if (s1[i] == s2[i]) same++
                return same.toFloat() / maxLen.toFloat()
            }
            val dist = levenshtein(s1, s2)
            return (1f - dist.toFloat() / maxLen.toFloat()).coerceIn(0f, 1f)
        }

        private fun levenshtein(a: String, b: String): Int {
            val m = a.length
            val n = b.length
            var prev = IntArray(n + 1) { it }
            var curr = IntArray(n + 1)
            for (i in 1..m) {
                curr[0] = i
                val ca = a[i - 1]
                for (j in 1..n) {
                    val cost = if (ca == b[j - 1]) 0 else 1
                    curr[j] = min(
                        min(curr[j - 1] + 1, prev[j] + 1),
                        prev[j - 1] + cost
                    )
                }
                val tmp = prev
                prev = curr
                curr = tmp
            }
            return prev[n]
        }
    }
}

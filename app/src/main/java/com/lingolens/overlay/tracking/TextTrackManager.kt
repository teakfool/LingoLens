package com.lingolens.overlay.tracking

import com.lingolens.overlay.model.TrackedOverlay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Persistent multi-object text tracker that keeps translated overlay pills glued smoothly
 * on top of moving, scrolling, or dynamically updating screen text.
 *
 * Key responsibilities:
 * 1. Applies real-time optical-flow motion vectors (20–30 Hz) to all active tracks between OCR passes.
 * 2. Reconciles fresh OCR detections against active tracks via spatial IoU + center distance
 *    + normalized Levenshtein text similarity so translations never flicker or restart unnecessarily.
 * 3. Protects against self-capture feedback (rejects detections whose text matches our own
 *    already-displayed English translation at the same location).
 * 4. Gracefully fades out tracks that disappear instead of abrupt popping, and resolves vertical
 *    collisions between adjacent lines so text stays crisp and legible.
 */
class TextTrackManager(
    private val maxStaleOcrCycles: Int = 2
) {

    data class OcrObservation(
        val sourceText: String,
        val box: BoxF,
        val backgroundLuminance: Float,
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
        var alpha: Float = 0f,
        var targetAlpha: Float = 1f,
        var velocityX: Float = 0f,
        var velocityY: Float = 0f,
        var staleCycles: Int = 0,
        var lastSeenMs: Long = 0L
    )

    private val lock = Any()
    private val tracks = LinkedHashMap<Long, TrackRecord>()
    private var nextTrackId = 1L

    /**
     * Propagates visual motion (scroll / game camera pan / moving UI element) to all active
     * tracks immediately so translated pills glide fluidly on top of moving text.
     */
    fun applyVisualMotion(
        motion: FrameMotionEstimator.MotionResult,
        screenWidth: Float,
        screenHeight: Float,
        dtSeconds: Float
    ): Boolean = synchronized(lock) {
        if (!motion.hasReliableMotion || tracks.isEmpty()) return false
        val safeDt = dtSeconds.coerceIn(0.008f, 0.25f)
        var anyMoved = false

        val iterator = tracks.values.iterator()
        while (iterator.hasNext()) {
            val track = iterator.next()
            val (dx, dy) = motion.sampleMotionFor(track.targetBox, screenWidth, screenHeight)
            if (abs(dx) > 0.25f || abs(dy) > 0.25f) {
                track.targetBox = track.targetBox.offset(dx, dy)
                track.velocityX = dx / safeDt
                track.velocityY = dy / safeDt
                anyMoved = true

                // Fade out smoothly once scrolled off screen
                if (track.targetBox.isOffScreen(screenWidth, screenHeight, margin = 12f)) {
                    track.targetAlpha = 0f
                    if (track.alpha <= 0.05f) {
                        iterator.remove()
                    }
                }
            } else {
                track.velocityX *= 0.6f
                track.velocityY *= 0.6f
            }
        }
        anyMoved
    }

    /**
     * Reconciles a new OCR frame's detections against active tracks.
     * Returns only the tracks that genuinely need translation (brand-new text or edited text).
     */
    fun reconcileOcrFrame(
        observations: List<OcrObservation>,
        nowMs: Long,
        screenWidth: Float,
        screenHeight: Float,
        enableSelfFeedbackFilter: Boolean = true
    ): List<PendingTranslationJob> = synchronized(lock) {
        val pendingJobs = mutableListOf<PendingTranslationJob>()

        // 1. Filter out accidental OCR reads of our own rendered English overlay badges
        val cleanObs = if (enableSelfFeedbackFilter && tracks.isNotEmpty()) {
            observations.filterNot { obs -> isSelfOverlayEcho(obs) }
        } else {
            observations
        }

        val activeList = tracks.values.filter { it.targetAlpha > 0f }.toList()
        val matchedTrackIds = HashSet<Long>()
        val matchedObsIndices = HashSet<Int>()

        // 2. Score every (track, observation) pair and greedily match highest-affinity pairs
        data class MatchCandidate(val track: TrackRecord, val obsIndex: Int, val score: Float)
        val candidates = mutableListOf<MatchCandidate>()

        val diagNorm = max(1f, kotlin.math.hypot(screenWidth, screenHeight) * 0.16f)

        for (track in activeList) {
            for (i in cleanObs.indices) {
                val obs = cleanObs[i]
                val iou = track.targetBox.iou(obs.box)
                val dist = track.targetBox.centerDistanceTo(obs.box)
                val distScore = (1f - dist / diagNorm).coerceIn(0f, 1f)
                val textSim = normalizedSimilarity(track.sourceText, obs.sourceText)

                // Strong match if either spatial overlap is solid OR text moved smoothly nearby
                val combined = (iou * 0.45f) + (distScore * 0.25f) + (textSim * 0.30f)
                val spatiallyPlausible = iou > 0.15f || (dist < diagNorm && textSim >= 0.55f) ||
                    (iou > 0.35f && abs(track.targetBox.height - obs.box.height) < max(track.targetBox.height, obs.box.height) * 0.6f)

                if (spatiallyPlausible && combined >= 0.34f) {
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

            track.targetBox = obs.box
            track.backgroundLuminance = track.backgroundLuminance * 0.4f + obs.backgroundLuminance * 0.6f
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

        // 3. Age unmatched tracks; allow brief grace period before smooth fade-out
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

        // 4. Create brand-new tracks for unmatched observations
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

        resolveVerticalOverlaps(screenHeight)
        pendingJobs
    }

    /**
     * Updates the translated text for [trackId] once on-device translation completes.
     * If [translatedText] is null (e.g. skipped because text is already English), removes the track.
     */
    fun applyTranslationResult(
        trackId: Long,
        expectedSourceText: String,
        translatedText: String?,
        resolvedLangCode: String?
    ) {
        synchronized(lock) {
            val track = tracks[trackId] ?: return
            if (track.sourceText != expectedSourceText) return // Superseded by newer text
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
     * Advances spring-damped display interpolation and fade animations by [dtSeconds].
     * Returns true if any track is still animating (so the Choreographer knows whether to keep ticking).
     */
    fun stepAnimation(dtSeconds: Float, stiffness: Float): Boolean = synchronized(lock) {
        if (tracks.isEmpty()) return false
        val safeDt = dtSeconds.coerceIn(0.001f, 0.06f)
        // Frame-rate-independent exponential smoothing (works identically on 60Hz and 120Hz Galaxy screens)
        val posAlpha = 1f - kotlin.math.exp(-stiffness * safeDt)
        val fadeSpeed = 7.5f // ~135ms smooth fade-in / fade-out
        var stillAnimating = false

        val iter = tracks.values.iterator()
        while (iter.hasNext()) {
            val track = iter.next()

            // Interpolate display rect smoothly toward target rect
            val delta = track.displayBox.maxCornerDelta(track.targetBox)
            if (delta > 0.35f) {
                track.displayBox = track.displayBox.lerpTo(track.targetBox, posAlpha)
                stillAnimating = true
            } else if (delta > 0f) {
                track.displayBox = track.targetBox
            }

            // Only fade in once translated text is ready (never draw empty grey boxes!)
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

    /**
     * Returns a snapshot of renderable overlays for [com.lingolens.overlay.overlay.TranslationOverlayView].
     */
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
                alpha = t.alpha,
                targetAlpha = t.targetAlpha,
                velocityX = t.velocityX,
                velocityY = t.velocityY,
                staleFrames = t.staleCycles,
                lastUpdatedMs = t.lastSeenMs
            )
        }
    }

    /**
     * Returns current active bounding boxes (for optical-flow masking in Full-Screen capture mode).
     */
    fun activeMaskBoxes(): List<BoxF> = synchronized(lock) {
        tracks.values
            .filter { it.translatedText.isNotEmpty() && it.alpha > 0.05f }
            .map { it.displayBox.expanded(8f, 6f) }
    }

    fun activeCount(): Int = synchronized(lock) {
        tracks.values.count { it.translatedText.isNotEmpty() && it.targetAlpha > 0f }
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

    /**
     * Prevents vertically adjacent translated lines from slightly overlapping each other
     * when line-spacing is tight in browser articles or RPG menus.
     */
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
        fun normalizedSimilarity(a: String, b: String): Float {
            val s1 = a.trim().lowercase()
            val s2 = b.trim().lowercase()
            if (s1 == s2) return 1f
            if (s1.isEmpty() || s2.isEmpty()) return 0f
            val maxLen = max(s1.length, s2.length)
            if (maxLen > 96) {
                // Fast prefix/token overlap for long paragraphs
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

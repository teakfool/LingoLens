package com.lingolens.overlay.service

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.lingolens.overlay.LingoLensApp
import com.lingolens.overlay.R
import com.lingolens.overlay.compat.DeviceCompat
import com.lingolens.overlay.model.CaptureStrategy
import com.lingolens.overlay.model.LanguageCatalog
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.ServiceRuntimeState
import com.lingolens.overlay.ocr.ScreenOcrEngine
import com.lingolens.overlay.overlay.FloatingWidgetController
import com.lingolens.overlay.overlay.RegionSelectorView
import com.lingolens.overlay.overlay.TranslationOverlayView
import com.lingolens.overlay.tracking.BoxF
import com.lingolens.overlay.tracking.FrameMotionEstimator
import com.lingolens.overlay.tracking.TextTrackManager
import com.lingolens.overlay.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Core Android 13–17 / Samsung One UI 5–9 live translation foreground service.
 *
 * Orchestrates:
 * - Compliant `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` lifecycle (strict startForeground ->
 *   getMediaProjection -> registerCallback -> createVirtualDisplay order required on API 34–37).
 * - Hybrid 20–30 Hz masked optical-flow motion tracking + on-demand / adaptive-cadence ML Kit OCR
 *   so translated text glides fluidly on top of scrolling articles & moving game dialogue.
 * - Automatic Single-App zero-flicker isolation (Android 14–17) AND Full-Screen stealth refresh
 *   (Android 13–17) so OCR never suffers feedback loops from its own English overlay.
 * - Dynamic orientation & Samsung Galaxy Z Fold/Flip display resize recovery.
 */
class LiveOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private lateinit var windowManager: WindowManager
    private lateinit var ocrEngine: ScreenOcrEngine
    private val motionEstimator = FrameMotionEstimator()
    private val trackManager = TextTrackManager(maxStaleOcrCycles = 2)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var overlayView: TranslationOverlayView? = null
    private var floatingWidget: FloatingWidgetController? = null
    private var regionSelectorView: RegionSelectorView? = null

    private var screenWidth = 1080
    private var screenHeight = 2400
    private var captureWidth = 540
    private var captureHeight = 1200
    private var screenDensityDpi = 420

    private val ocrInFlight = AtomicBoolean(false)
    private val ocrMutex = Mutex()
    private var stealthCapturePending = AtomicBoolean(false)

    @Volatile
    private var isPaused = false

    @Volatile
    private var isSingleAppProjection = false

    @Volatile
    private var forceOcrRequested = true

    @Volatile
    private var lastMotionEvalMs = 0L

    @Volatile
    private var lastOcrCompletedMs = 0L

    @Volatile
    private var cumulativeScrollPx = 0f

    @Volatile
    private var lastMotionSeenMs = 0L

    private var configCollectorJob: Job? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system or user")
            mainHandler.post { stopSelfSafely() }
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            // Fired on Android 14–17 (API 34–37) when single-app window resizes / rotates / unfolds!
            if (width > 0 && height > 0) {
                isSingleAppProjection = true
                updateRuntimeState {
                    it.copy(
                        isSingleAppProjection = true,
                        statusMessage = "Zero-flicker Single-App Live Mode"
                    )
                }
                refreshDisplayDimensionsAndRecreateCapture()
            }
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            if (!isVisible) {
                trackManager.clear()
                overlayView?.postInvalidateOnAnimation()
            } else {
                forceOcrRequested = true
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        ocrEngine = ScreenOcrEngine(this)
        ocrEngine.prefetchOcrModules()

        captureThread = HandlerThread("LingoLensCapture").apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        refreshScreenMetrics()
        observeSettings()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelfSafely()
                return START_NOT_STICKY
            }

            ACTION_TOGGLE_PAUSE -> {
                setPaused(!isPaused)
                return START_STICKY
            }

            ACTION_FORCE_SCAN -> {
                forceOcrRequested = true
                return START_STICKY
            }

            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val projectionData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
                }

                if (resultCode != Activity.RESULT_OK || projectionData == null) {
                    Log.e(TAG, "Missing MediaProjection consent token; stopping service")
                    stopSelfSafely()
                    return START_NOT_STICKY
                }

                // Step 1 (MANDATORY on Android 14–17): enter foreground with mediaProjection type BEFORE getMediaProjection
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification(paused = false),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )

                // Step 2: acquire MediaProjection token
                val mpm = getSystemService(MediaProjectionManager::class.java)
                val projection = mpm?.getMediaProjection(resultCode, projectionData)
                if (projection == null) {
                    Log.e(TAG, "Failed to obtain MediaProjection")
                    stopSelfSafely()
                    return START_NOT_STICKY
                }

                teardownProjectionOnly()
                mediaProjection = projection

                // Step 3 (MANDATORY on Android 14–17): register callback BEFORE createVirtualDisplay
                projection.registerCallback(projectionCallback, mainHandler)

                // Step 4: attach pass-through translation overlay & floating widget
                attachOverlaysIfNeeded()

                // Step 5: start VirtualDisplay -> ImageReader capture pipeline
                setupVirtualDisplayAndReader()

                isPaused = false
                forceOcrRequested = true
                updateRuntimeState {
                    it.copy(
                        isRunning = true,
                        isPaused = false,
                        statusMessage = "Live translating on-screen text"
                    )
                }
                // Warm up offline model list
                serviceScope.launch {
                    LingoLensApp.instance.translationEngine.refreshDownloadedModels()
                }
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshDisplayDimensionsAndRecreateCapture()
    }

    private fun observeSettings() {
        val repo = LingoLensApp.instance.settingsRepository
        configCollectorJob?.cancel()
        configCollectorJob = serviceScope.launch {
            var prevLang = repo.currentConfig.sourceLanguageCode
            var prevGranularity = repo.currentConfig.granularity
            var prevRegion = repo.currentConfig.useFocusRegion to repo.currentConfig.focusRegion

            repo.configFlow.collect { cfg ->
                mainHandler.post {
                    overlayView?.updateConfig(cfg)
                    floatingWidget?.updateConfig(cfg)
                }
                val regionNow = cfg.useFocusRegion to cfg.focusRegion
                if (cfg.sourceLanguageCode != prevLang ||
                    cfg.granularity != prevGranularity ||
                    regionNow != prevRegion
                ) {
                    prevLang = cfg.sourceLanguageCode
                    prevGranularity = cfg.granularity
                    prevRegion = regionNow
                    trackManager.clear()
                    motionEstimator.reset()
                    forceOcrRequested = true
                    mainHandler.post { overlayView?.postInvalidateOnAnimation() }
                }
            }
        }
    }

    private fun refreshScreenMetrics() {
        val bounds = DeviceCompat.getDisplayBounds(this)
        screenWidth = max(1, bounds.width())
        screenHeight = max(1, bounds.height())
        screenDensityDpi = resources.displayMetrics.densityDpi

        // Scale capture buffer cleanly to ~720px on the shorter axis:
        // razor-sharp OCR even for small Japanese Kanji / Hangul while keeping capture & ML fast!
        val shortEdge = minOf(screenWidth, screenHeight)
        val scale = if (shortEdge > 720) 720f / shortEdge.toFloat() else 1f
        captureWidth = max(64, (screenWidth * scale).roundToInt() and 0xFFFE)
        captureHeight = max(64, (screenHeight * scale).roundToInt() and 0xFFFE)
    }

    private fun refreshDisplayDimensionsAndRecreateCapture() {
        mainHandler.post {
            refreshScreenMetrics()
            motionEstimator.reset()
            trackManager.clear()
            overlayView?.postInvalidateOnAnimation()
            floatingWidget?.onScreenBoundsChanged(screenWidth, screenHeight)
            if (mediaProjection != null) {
                setupVirtualDisplayAndReader()
                forceOcrRequested = true
            }
        }
    }

    private fun attachOverlaysIfNeeded() {
        if (!DeviceCompat.canDrawOverlays(this)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW not granted; cannot attach overlay")
            return
        }

        val currentCfg = LingoLensApp.instance.settingsRepository.currentConfig

        if (overlayView == null) {
            val view = TranslationOverlayView(this, trackManager).apply {
                updateConfig(currentCfg)
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            windowManager.addView(view, params)
            overlayView = view
        }

        if (floatingWidget == null) {
            val widget = FloatingWidgetController(
                context = this,
                windowManager = windowManager,
                settingsRepository = LingoLensApp.instance.settingsRepository,
                onTogglePause = { setPaused(!isPaused) },
                onForceRescan = {
                    forceOcrRequested = true
                    updateRuntimeState { it.copy(statusMessage = "Rescanning screen…") }
                },
                onOpenRegionSelector = { openFocusRegionSelector() },
                onOpenMainApp = {
                    val launchIntent = Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    startActivity(launchIntent)
                },
                onStopService = { stopSelfSafely() }
            )
            widget.attach(screenWidth, screenHeight)
            widget.updateConfig(currentCfg)
            floatingWidget = widget
        }
    }

    private fun openFocusRegionSelector() {
        mainHandler.post {
            if (regionSelectorView != null) return@post
            val repo = LingoLensApp.instance.settingsRepository
            val selector = RegionSelectorView(
                context = this,
                initialRegion = repo.currentConfig.focusRegion,
                onConfirm = { newNorm ->
                    repo.update { it.copy(useFocusRegion = true, focusRegion = newNorm) }
                    closeFocusRegionSelector()
                    forceOcrRequested = true
                },
                onCancel = { closeFocusRegionSelector() }
            )
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            windowManager.addView(selector, params)
            regionSelectorView = selector
        }
    }

    private fun closeFocusRegionSelector() {
        regionSelectorView?.let { view ->
            runCatching { windowManager.removeView(view) }
            regionSelectorView = null
        }
    }

    private fun setupVirtualDisplayAndReader() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null

        val reader = ImageReader.newInstance(
            captureWidth,
            captureHeight,
            PixelFormat.RGBA_8888,
            3
        )
        reader.setOnImageAvailableListener({ r -> onNewImageAvailable(r) }, captureHandler)
        imageReader = reader

        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "LingoLensVirtualDisplay",
            captureWidth,
            captureHeight,
            screenDensityDpi,
            flags,
            reader.surface,
            null,
            captureHandler
        )
    }

    /**
     * Runs on [captureThread] whenever MediaProjection delivers a fresh screen frame.
     * Coordinates fast masked optical-flow motion tracking (~20–30 Hz) and adaptive ML Kit OCR.
     */
    private fun onNewImageAvailable(reader: ImageReader) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        try {
            if (isPaused || regionSelectorView != null) return

            val config = LingoLensApp.instance.settingsRepository.currentConfig
            val nowMs = SystemClock.elapsedRealtime()

            // If we explicitly hid the overlay for a clean single-vsync stealth capture, grab it immediately!
            if (stealthCapturePending.compareAndSet(true, false)) {
                val cleanBitmap = imageToBitmap(image)
                mainHandler.post { overlayView?.setStealthHidden(false) }
                if (cleanBitmap != null) {
                    launchOcrPass(cleanBitmap, config, nowMs, isStealthClean = true)
                }
                return
            }

            val profile = config.trackingProfile
            val elapsedSinceMotion = nowMs - lastMotionEvalMs
            if (elapsedSinceMotion < profile.motionSampleIntervalMs && !forceOcrRequested) {
                return
            }

            val bitmap = imageToBitmap(image) ?: return
            lastMotionEvalMs = nowMs

            val pureSingleApp = isUsingPureSingleAppMode(config)

            // 1. Run fast masked 2D optical-flow motion estimator (~2–3 ms)
            val maskBoxes = if (pureSingleApp) {
                emptyList()
            } else {
                buildList {
                    addAll(trackManager.activeMaskBoxes())
                    floatingWidget?.getOccupiedScreenRects()?.forEach { add(BoxF.fromRectF(it)) }
                }
            }

            val motion = motionEstimator.estimateFromBitmap(
                bitmap = bitmap,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                maskedScreenRects = maskBoxes
            )

            // 2. Immediately propagate fluid visual motion to all active tracked overlays
            val motionMag = hypot(motion.globalDxScreen, motion.globalDyScreen)
            if (config.fluidMotionTrackingEnabled && motion.hasReliableMotion && motionMag > 0.6f) {
                val moved = trackManager.applyVisualMotion(
                    motion = motion,
                    screenWidth = screenWidth.toFloat(),
                    screenHeight = screenHeight.toFloat(),
                    dtSeconds = elapsedSinceMotion / 1000f
                )
                cumulativeScrollPx += motionMag
                lastMotionSeenMs = nowMs
                if (moved) {
                    overlayView?.kickAnimationLoop()
                }
            }

            // 3. Decide whether to trigger a fresh OCR pass
            val elapsedSinceOcr = nowMs - lastOcrCompletedMs
            val sceneChanged = motion.residualChangeScore >= profile.sceneChangeThreshold
            val scrollSettled = cumulativeScrollPx >= 55f && (nowMs - lastMotionSeenMs) >= 140L
            val initialEmpty = trackManager.activeCount() == 0 && elapsedSinceOcr >= profile.ocrIntervalMs
            val periodicDue = if (pureSingleApp) {
                elapsedSinceOcr >= profile.ocrIntervalMs
            } else {
                // In Full-Screen mode, NEVER flicker while screen is totally static!
                // Only refresh periodically if content actually moved/changed.
                (motion.rawFrameDiffScore > 0.015f || cumulativeScrollPx > 10f) &&
                    elapsedSinceOcr >= profile.ocrIntervalMs * 2L
            }

            val shouldRunOcr = forceOcrRequested || sceneChanged || scrollSettled || initialEmpty || periodicDue

            if (shouldRunOcr && !ocrInFlight.get()) {
                forceOcrRequested = false
                cumulativeScrollPx = 0f

                if (pureSingleApp || trackManager.activeCount() == 0) {
                    // Clean frame already available! Run OCR directly with zero overlay hiding!
                    launchOcrPass(bitmap, config, nowMs, isStealthClean = pureSingleApp)
                    return // bitmap ownership transferred to launchOcrPass
                } else {
                    // Full-Screen stealth refresh: hide overlay for 1 single vsync, grab next frame, restore immediately!
                    bitmap.recycle()
                    triggerStealthCleanCapture()
                    return
                }
            }

            bitmap.recycle()
        } catch (e: Exception) {
            Log.w(TAG, "Frame processing error: ${e.message}")
        } finally {
            runCatching { image.close() }
        }
    }

    private fun triggerStealthCleanCapture() {
        if (!ocrInFlight.compareAndSet(false, true)) return
        mainHandler.post {
            overlayView?.setStealthHidden(true)
            // Arm next frame after 1 vsync (~18ms) so SurfaceFlinger composited without our overlay
            mainHandler.postDelayed({
                stealthCapturePending.set(true)
                // Safety fallback: never leave overlay hidden if screen stops producing frames!
                mainHandler.postDelayed({
                    if (stealthCapturePending.compareAndSet(true, false)) {
                        overlayView?.setStealthHidden(false)
                        ocrInFlight.set(false)
                    }
                }, 90L)
            }, 18L)
        }
    }

    private fun launchOcrPass(
        bitmap: Bitmap,
        config: OverlayConfig,
        startedMs: Long,
        isStealthClean: Boolean
    ) {
        if (!isStealthClean && !ocrInFlight.compareAndSet(false, true)) {
            bitmap.recycle()
            return
        }

        serviceScope.launch {
            ocrMutex.withLock {
                try {
                    val excludedRects: List<RectF> = if (isUsingPureSingleAppMode(config)) {
                        emptyList()
                    } else {
                        floatingWidget?.getOccupiedScreenRects() ?: emptyList()
                    }

                    val detections = ocrEngine.recognizeScreen(
                        frame = bitmap,
                        screenWidth = screenWidth,
                        screenHeight = screenHeight,
                        config = config,
                        excludedRects = excludedRects
                    )

                    val observations = detections.map { d ->
                        TextTrackManager.OcrObservation(
                            sourceText = d.sourceText,
                            box = BoxF.fromRectF(d.screenRect),
                            backgroundLuminance = d.backgroundLuminance,
                            langHint = d.detectedLanguageTag
                        )
                    }

                    val pendingJobs = trackManager.reconcileOcrFrame(
                        observations = observations,
                        nowMs = SystemClock.elapsedRealtime(),
                        screenWidth = screenWidth.toFloat(),
                        screenHeight = screenHeight.toFloat(),
                        enableSelfFeedbackFilter = !isUsingPureSingleAppMode(config)
                    )

                    overlayView?.kickAnimationLoop()

                    // Translate all new/changed boxes concurrently using ML Kit on-device translator + LRU cache
                    val engine = LingoLensApp.instance.translationEngine
                    var lastDetectedLang: String? = null

                    pendingJobs.map { job ->
                        async {
                            val result = engine.translateToEnglish(
                                text = job.sourceText,
                                configuredSourceCode = config.sourceLanguageCode,
                                ocrLangHint = job.langHint,
                                skipEnglish = config.skipEnglishText
                            )
                            if (result != null) {
                                lastDetectedLang = result.resolvedSourceLang
                            }
                            trackManager.applyTranslationResult(
                                trackId = job.trackId,
                                expectedSourceText = job.sourceText,
                                translatedText = result?.translatedText,
                                resolvedLangCode = result?.resolvedSourceLang
                            )
                        }
                    }.awaitAll()

                    val latency = SystemClock.elapsedRealtime() - startedMs
                    lastOcrCompletedMs = SystemClock.elapsedRealtime()
                    overlayView?.kickAnimationLoop()

                    val activeCount = trackManager.activeCount()
                    val langLabel = lastDetectedLang?.let { LanguageCatalog.shortLabelFor(it) }
                        ?: LanguageCatalog.shortLabelFor(config.sourceLanguageCode)

                    updateRuntimeState {
                        it.copy(
                            activeTracksCount = activeCount,
                            detectedLanguageLabel = langLabel,
                            lastOcrLatencyMs = latency,
                            statusMessage = if (activeCount > 0) {
                                "Translating $activeCount text region${if (activeCount == 1) "" else "s"} ($langLabel → EN)"
                            } else {
                                "Watching screen ($langLabel → EN)"
                            }
                        )
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "OCR/Translation cycle error: ${e.message}")
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    ocrInFlight.set(false)
                }
            }
        }
    }

    private fun isUsingPureSingleAppMode(config: OverlayConfig): Boolean = when (config.captureStrategy) {
        CaptureStrategy.SINGLE_APP_PURE -> true
        CaptureStrategy.FULL_SCREEN_STEALTH -> false
        CaptureStrategy.AUTO_SMART -> isSingleAppProjection
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / max(1, pixelStride)

        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(buffer)
        return if (paddedWidth == image.width) {
            padded
        } else {
            val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            padded.recycle()
            cropped
        }
    }

    private fun setPaused(pause: Boolean) {
        isPaused = pause
        if (pause) {
            trackManager.clear()
        } else {
            motionEstimator.reset()
            forceOcrRequested = true
        }
        mainHandler.post {
            overlayView?.setPaused(pause)
            floatingWidget?.setPausedState(pause)
            val nm = getSystemService(android.app.NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, buildNotification(pause))
        }
        updateRuntimeState {
            it.copy(
                isPaused = pause,
                activeTracksCount = if (pause) 0 else it.activeTracksCount,
                statusMessage = if (pause) "Paused — tap floating bubble to resume" else "Resuming live translation…"
            )
        }
    }

    private fun buildNotification(paused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, LiveOverlayService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, LiveOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, LingoLensApp.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_translate_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(
                if (paused) getString(R.string.notification_text_paused)
                else getString(R.string.notification_text_live)
            )
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .addAction(0, if (paused) "Resume" else "Pause", toggleIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun teardownProjectionOnly() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.let { proj ->
            runCatching { proj.unregisterCallback(projectionCallback) }
            runCatching { proj.stop() }
        }
        mediaProjection = null
    }

    private fun stopSelfSafely() {
        teardownProjectionOnly()
        closeFocusRegionSelector()
        overlayView?.let { view ->
            view.stopChoreographer()
            runCatching { windowManager.removeView(view) }
            overlayView = null
        }
        floatingWidget?.detach()
        floatingWidget = null
        trackManager.clear()
        motionEstimator.reset()
        updateRuntimeState { ServiceRuntimeState(isRunning = false, statusMessage = "Stopped") }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        configCollectorJob?.cancel()
        teardownProjectionOnly()
        closeFocusRegionSelector()
        overlayView?.let { view ->
            view.stopChoreographer()
            runCatching { windowManager.removeView(view) }
            overlayView = null
        }
        floatingWidget?.detach()
        floatingWidget = null
        ocrEngine.close()
        captureThread?.quitSafely()
        serviceScope.cancel()
        updateRuntimeState { ServiceRuntimeState(isRunning = false, statusMessage = "Ready to start") }
        super.onDestroy()
    }

    private fun updateRuntimeState(transform: (ServiceRuntimeState) -> ServiceRuntimeState) {
        _runtimeState.value = transform(_runtimeState.value)
    }

    companion object {
        private const val TAG = "LiveOverlayService"
        private const val NOTIFICATION_ID = 7041

        const val ACTION_START = "com.lingolens.overlay.ACTION_START"
        const val ACTION_STOP = "com.lingolens.overlay.ACTION_STOP"
        const val ACTION_TOGGLE_PAUSE = "com.lingolens.overlay.ACTION_TOGGLE_PAUSE"
        const val ACTION_FORCE_SCAN = "com.lingolens.overlay.ACTION_FORCE_SCAN"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_PROJECTION_DATA = "extra_projection_data"

        private val _runtimeState = MutableStateFlow(ServiceRuntimeState())
        val runtimeState: StateFlow<ServiceRuntimeState> = _runtimeState.asStateFlow()

        fun startWithProjection(context: Context, resultCode: Int, projectionData: Intent) {
            val intent = Intent(context, LiveOverlayService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_PROJECTION_DATA, projectionData)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LiveOverlayService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun togglePause(context: Context) {
            val intent = Intent(context, LiveOverlayService::class.java).setAction(ACTION_TOGGLE_PAUSE)
            context.startService(intent)
        }
    }
}

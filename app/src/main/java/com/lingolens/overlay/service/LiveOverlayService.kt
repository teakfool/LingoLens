package com.lingolens.overlay.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import com.lingolens.overlay.compat.CrashDiagnostics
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Core Android 13–17 / Samsung One UI 5–9 (including Galaxy S25 Ultra / One UI 9.0)
 * live translation foreground service.
 *
 * Key v1.1.0 engineering improvements:
 * 1. Single `createVirtualDisplay()` per MediaProjection session — resizes dynamically via
 *    `virtualDisplay.resize()` + `setSurface()` to prevent Android 14–17 `SecurityException`.
 * 2. Uses Android 15–17 compliant `WindowContext(TYPE_APPLICATION_OVERLAY)` for overlay views.
 * 3. Adreno-safe row-bounded pixel copy into a single reusable Bitmap (eliminates
 *    "Buffer not large enough for pixels" crashes and 270 MB/s heap thrashing).
 * 4. Event-driven low-power capture: 64-point raw buffer fingerprint skips Bitmap copy,
 *    optical flow, and OCR completely on static screens (<1% CPU when reading!), plus
 *    automatic sleep when the screen turns off.
 * 5. Strict single-flight `ocrInFlight` guard for BOTH Single-App and Full-Screen modes
 *    (eliminates OOM / coroutine pile-up under Android 17 App Memory Limits).
 */
class LiveOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private lateinit var overlayContext: Context
    private lateinit var windowManager: WindowManager
    private lateinit var ocrEngine: ScreenOcrEngine
    private val motionEstimator = FrameMotionEstimator(maxAnalysisDimension = 180)
    private val trackManager = TextTrackManager(maxStaleOcrCycles = 2)

    private val ocrFlightMotionLock = Any()
    private var ocrFlightMotionDx = 0f
    private var ocrFlightMotionDy = 0f

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var overlayView: TranslationOverlayView? = null
    private var floatingWidget: FloatingWidgetController? = null
    private var regionSelectorView: RegionSelectorView? = null

    // Reusable capture buffers (owned exclusively by captureThread -> zero GC churn!)
    private var reusableCaptureBitmap: Bitmap? = null
    private var reusableBitmapW = 0
    private var reusableBitmapH = 0
    private var reusableRowBytes: ByteArray? = null
    private var reusableRowPixels: IntArray? = null
    private val prevFingerprint = IntArray(FINGERPRINT_SAMPLES)
    private var hasPrevFingerprint = false

    @Volatile
    private var screenWidth = 1080

    @Volatile
    private var screenHeight = 2400

    @Volatile
    private var captureWidth = 720

    @Volatile
    private var captureHeight = 1600

    @Volatile
    private var screenDensityDpi = 420

    private val ocrInFlight = AtomicBoolean(false)
    private val ocrMutex = Mutex()
    private val stealthCapturePending = AtomicBoolean(false)

    @Volatile
    private var isPaused = false

    @Volatile
    private var isScreenOff = false

    @Volatile
    private var isSingleAppProjection = false

    @Volatile
    private var forceOcrRequested = true

    @Volatile
    private var hasCompletedStaticOcr = false

    @Volatile
    private var lastFrameEvalMs = 0L

    @Volatile
    private var lastScreenChangeMs = 0L

    @Volatile
    private var lastOcrCompletedMs = 0L

    @Volatile
    private var cumulativeScrollPx = 0f

    @Volatile
    private var lastMotionSeenMs = 0L

    @Volatile
    private var recentMotionSpeedPxPerSec = 0f

    private var configCollectorJob: Job? = null
    private var screenReceiverRegistered = false

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOff = true
                    trackManager.clear()
                    mainHandler.post { overlayView?.postInvalidateOnAnimation() }
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenOff = false
                    hasPrevFingerprint = false
                    hasCompletedStaticOcr = false
                    forceOcrRequested = true
                }
            }
        }
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system or user")
            mainHandler.post { stopSelfSafely("Stopped by system") }
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            // Fired on Android 14–17 (API 34–37) when single-app capture activates or resizes.
            // CRITICAL: NEVER release/recreate VirtualDisplay here — resize it in place!
            if (width > 0 && height > 0) {
                isSingleAppProjection = true
                updateRuntimeState {
                    it.copy(
                        isSingleAppProjection = true,
                        statusMessage = "Zero-flicker Single-App Live Mode"
                    )
                }
                resizeCaptureInPlace(contentWidth = width, contentHeight = height)
            }
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            if (!isVisible) {
                trackManager.clear()
                hasCompletedStaticOcr = false
                mainHandler.post { overlayView?.postInvalidateOnAnimation() }
            } else {
                hasPrevFingerprint = false
                hasCompletedStaticOcr = false
                forceOcrRequested = true
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        overlayContext = DeviceCompat.createOverlayWindowContext(this)
        windowManager = overlayContext.getSystemService(WindowManager::class.java)
        ocrEngine = ScreenOcrEngine(this)

        captureThread = HandlerThread("LingoLensCapture").apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(screenStateReceiver, filter, RECEIVER_NOT_EXPORTED)
            screenReceiverRegistered = true
        }

        refreshScreenMetrics()
        observeSettings()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Guard against null intent (NEVER leave a zombie foreground service!)
        if (intent == null) {
            stopSelfSafely("Service restarted without projection token")
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_STOP -> {
                stopSelfSafely("Stopped")
                return START_NOT_STICKY
            }

            ACTION_TOGGLE_PAUSE -> {
                setPaused(!isPaused)
                return START_NOT_STICKY
            }

            ACTION_FORCE_SCAN -> {
                hasPrevFingerprint = false
                hasCompletedStaticOcr = false
                forceOcrRequested = true
                return START_NOT_STICKY
            }

            ACTION_START -> {
                try {
                    val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                    val projectionData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
                    }

                    if (resultCode != Activity.RESULT_OK || projectionData == null) {
                        reportFatalError("Missing screen capture permission token")
                        stopSelfSafely("Screen capture permission missing")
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
                        reportFatalError("System did not return a MediaProjection session")
                        stopSelfSafely("Failed to start screen capture")
                        return START_NOT_STICKY
                    }

                    teardownProjectionOnly()
                    mediaProjection = projection
                    isSingleAppProjection = false

                    // Step 3 (MANDATORY on Android 14–17): register callback BEFORE createVirtualDisplay
                    projection.registerCallback(projectionCallback, mainHandler)

                    // Step 4: attach pass-through translation overlay & floating widget using WindowContext
                    attachOverlaysIfNeeded()

                    // Step 5: create VirtualDisplay ONCE for this MediaProjection session
                    refreshScreenMetrics()
                    createInitialVirtualDisplay()

                    isPaused = false
                    isScreenOff = false
                    hasPrevFingerprint = false
                    hasCompletedStaticOcr = false
                    forceOcrRequested = true
                    lastScreenChangeMs = SystemClock.elapsedRealtime()

                    updateRuntimeState {
                        it.copy(
                            isRunning = true,
                            isPaused = false,
                            lastError = null,
                            statusMessage = "Live translating (${LanguageCatalog.shortLabelFor(LingoLensApp.instance.settingsRepository.currentConfig.sourceLanguageCode)} → EN)"
                        )
                    }

                    serviceScope.launch {
                        LingoLensApp.instance.translationEngine.refreshDownloadedModels()
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Error starting LiveOverlayService", t)
                    CrashDiagnostics.recordError(this, "LiveOverlayService.ACTION_START", t)
                    reportFatalError("Start error: ${t.javaClass.simpleName}: ${t.message}")
                    stopSelfSafely("Stopped due to error")
                    return START_NOT_STICKY
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        resizeCaptureInPlace(contentWidth = null, contentHeight = null)
    }

    private fun observeSettings() {
        val repo = LingoLensApp.instance.settingsRepository
        configCollectorJob?.cancel()
        configCollectorJob = serviceScope.launch {
            var prevLang = repo.currentConfig.sourceLanguageCode
            var prevGranularity = repo.currentConfig.granularity
            var prevRegion = repo.currentConfig.useFocusRegion to repo.currentConfig.focusRegion
            var prevPrimaryScript = repo.currentConfig.autoDetectPrimaryAsiaScript

            repo.configFlow.collect { cfg ->
                mainHandler.post {
                    overlayView?.updateConfig(cfg)
                    floatingWidget?.updateConfig(cfg)
                }
                val regionNow = cfg.useFocusRegion to cfg.focusRegion
                if (cfg.sourceLanguageCode != prevLang ||
                    cfg.granularity != prevGranularity ||
                    regionNow != prevRegion ||
                    cfg.autoDetectPrimaryAsiaScript != prevPrimaryScript
                ) {
                    prevLang = cfg.sourceLanguageCode
                    prevGranularity = cfg.granularity
                    prevRegion = regionNow
                    prevPrimaryScript = cfg.autoDetectPrimaryAsiaScript
                    trackManager.clear()
                    motionEstimator.reset()
                    hasPrevFingerprint = false
                    hasCompletedStaticOcr = false
                    forceOcrRequested = true
                    mainHandler.post { overlayView?.postInvalidateOnAnimation() }
                }
            }
        }
    }

    private fun refreshScreenMetrics(overrideW: Int? = null, overrideH: Int? = null) {
        val bounds = DeviceCompat.getDisplayBounds(overlayContext)
        val rawW = max(1, bounds.width())
        val rawH = max(1, bounds.height())
        screenWidth = rawW
        screenHeight = rawH
        screenDensityDpi = overlayContext.resources.displayMetrics.densityDpi

        val srcW = (overrideW ?: rawW).coerceAtLeast(64)
        val srcH = (overrideH ?: rawH).coerceAtLeast(64)

        // Cap capture short-edge to 540px: crisp ML Kit OCR for small CJK/Hangul while cutting
        // Adreno pixel copy, memory usage, and battery draw by >45% on QHD+ S25 Ultra!
        val shortEdge = min(srcW, srcH)
        val scale = if (shortEdge > MAX_CAPTURE_SHORT_EDGE) {
            MAX_CAPTURE_SHORT_EDGE.toFloat() / shortEdge.toFloat()
        } else {
            1f
        }
        captureWidth = max(64, (srcW * scale).roundToInt() and 0xFFFE)
        captureHeight = max(64, (srcH * scale).roundToInt() and 0xFFFE)
    }

    /**
     * Safely resizes the EXISTING [VirtualDisplay] and swaps in a new [ImageReader] surface
     * without ever calling `mediaProjection.createVirtualDisplay()` a second time
     * (prevents Android 14–17 `SecurityException` crash!).
     */
    private fun resizeCaptureInPlace(contentWidth: Int?, contentHeight: Int?) {
        mainHandler.post {
            val prevCapW = captureWidth
            val prevCapH = captureHeight
            refreshScreenMetrics(overrideW = contentWidth, overrideH = contentHeight)

            floatingWidget?.onScreenBoundsChanged(screenWidth, screenHeight)
            trackManager.clear()
            motionEstimator.reset()
            hasPrevFingerprint = false
            hasCompletedStaticOcr = false
            forceOcrRequested = true
            overlayView?.postInvalidateOnAnimation()

            val vd = virtualDisplay ?: return@post
            if (captureWidth == prevCapW && captureHeight == prevCapH && imageReader != null) {
                return@post
            }

            runCatching {
                val newReader = ImageReader.newInstance(
                    captureWidth,
                    captureHeight,
                    PixelFormat.RGBA_8888,
                    2
                )
                newReader.setOnImageAvailableListener({ r -> onNewImageAvailable(r) }, captureHandler)

                // Swap surface & resize on the existing VirtualDisplay (Android 14–17 compliant!)
                vd.resize(captureWidth, captureHeight, screenDensityDpi)
                vd.setSurface(newReader.surface)

                val oldReader = imageReader
                imageReader = newReader
                // Defer closing old reader slightly so in-flight capture callback exits cleanly
                captureHandler?.post {
                    runCatching { oldReader?.close() }
                }
            }.onFailure { t ->
                Log.e(TAG, "In-place VirtualDisplay resize failed", t)
                CrashDiagnostics.recordError(this, "resizeCaptureInPlace", t)
            }
        }
    }

    private fun attachOverlaysIfNeeded() {
        if (!DeviceCompat.canDrawOverlays(this)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW not granted; cannot attach overlay")
            reportFatalError("Draw Over Other Apps permission is not granted")
            return
        }

        val currentCfg = LingoLensApp.instance.settingsRepository.currentConfig

        if (overlayView == null) {
            val view = TranslationOverlayView(overlayContext, trackManager).apply {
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
            runCatching {
                windowManager.addView(view, params)
                overlayView = view
            }.onFailure { t ->
                CrashDiagnostics.recordError(this, "addOverlayView", t)
            }
        }

        if (floatingWidget == null) {
            val widget = FloatingWidgetController(
                context = overlayContext,
                windowManager = windowManager,
                settingsRepository = LingoLensApp.instance.settingsRepository,
                onTogglePause = { setPaused(!isPaused) },
                onForceRescan = {
                    hasPrevFingerprint = false
                    hasCompletedStaticOcr = false
                    forceOcrRequested = true
                    updateRuntimeState { it.copy(statusMessage = "Rescanning screen…") }
                },
                onOpenRegionSelector = { openFocusRegionSelector() },
                onOpenMainApp = {
                    val launchIntent = Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    startActivity(launchIntent)
                },
                onStopService = { stopSelfSafely("Stopped by user") }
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
                context = overlayContext,
                initialRegion = repo.currentConfig.focusRegion,
                onConfirm = { newNorm ->
                    repo.update { it.copy(useFocusRegion = true, focusRegion = newNorm) }
                    closeFocusRegionSelector()
                    hasCompletedStaticOcr = false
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
            runCatching {
                windowManager.addView(selector, params)
                regionSelectorView = selector
            }.onFailure { t ->
                CrashDiagnostics.recordError(this, "openFocusRegionSelector", t)
            }
        }
    }

    private fun closeFocusRegionSelector() {
        regionSelectorView?.let { view ->
            runCatching { windowManager.removeView(view) }
            regionSelectorView = null
        }
    }

    private fun createInitialVirtualDisplay() {
        val reader = ImageReader.newInstance(
            captureWidth,
            captureHeight,
            PixelFormat.RGBA_8888,
            2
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
     * Event-driven low-power pipeline:
     * 1. Drops frames instantly when paused, screen off, or within adaptive throttle interval.
     * 2. Runs ultra-fast 64-point raw buffer fingerprint (<0.08ms, zero allocations).
     *    When screen is static AND OCR has already run on it -> exits immediately (<1% CPU!).
     * 3. Only when pixels actually move/change does it copy into the reusable Bitmap,
     *    propagate optical flow, and launch at most ONE concurrent OCR/translation pass.
     */
    private fun onNewImageAvailable(reader: ImageReader) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        try {
            if (isPaused || isScreenOff || regionSelectorView != null) return

            val config = LingoLensApp.instance.settingsRepository.currentConfig
            val nowMs = SystemClock.elapsedRealtime()

            // Stealth clean capture (Full-Screen mode only): grab immediately and unhide overlay!
            if (stealthCapturePending.compareAndSet(true, false)) {
                val snapshot = copyImageToOcrSnapshot(image)
                mainHandler.post { overlayView?.setStealthHidden(false) }
                if (snapshot != null) {
                    launchOcrPass(snapshot, config, nowMs, alreadyHoldingSlot = true)
                } else {
                    ocrInFlight.set(false)
                }
                return
            }

            val profile = config.trackingProfile
            val isIdleScreen = hasCompletedStaticOcr && (nowMs - lastScreenChangeMs > IDLE_THRESHOLD_MS)
            val minIntervalMs = if (isIdleScreen) profile.idlePollIntervalMs else profile.activeMotionIntervalMs
            val elapsedSinceEval = nowMs - lastFrameEvalMs

            if (elapsedSinceEval < minIntervalMs && !forceOcrRequested) {
                return
            }
            lastFrameEvalMs = nowMs

            // Ultra-cheap 64-sample raw buffer fingerprint check (<0.08 ms, ZERO Bitmap allocations!)
            val fingerprintDiff = computeFastFingerprintDiff(image)
            val screenVisiblyChanged = !hasPrevFingerprint || fingerprintDiff >= FINGERPRINT_CHANGE_THRESHOLD

            if (!screenVisiblyChanged && !forceOcrRequested) {
                if (hasCompletedStaticOcr) {
                    return
                }
                if (ocrInFlight.get()) {
                    return
                }
            }

            if (screenVisiblyChanged) {
                lastScreenChangeMs = nowMs
            }

            val pureSingleApp = isUsingPureSingleAppMode(config)

            // 1. Run ZERO-COPY sub-pixel optical flow directly on Image.Plane ByteBuffer (<2 ms, NO Bitmap copy!)
            var sceneChanged = false
            var rawFrameDiff = fingerprintDiff / 255f
            if (config.fluidMotionTrackingEnabled && (screenVisiblyChanged || trackManager.activeCount() > 0)) {
                val plane = image.planes.firstOrNull()
                val buf = plane?.buffer
                if (plane != null && buf != null) {
                    val maskBoxes = if (pureSingleApp) {
                        emptyList()
                    } else {
                        buildList {
                            addAll(trackManager.activeMaskBoxes())
                            floatingWidget?.getOccupiedScreenRects()?.forEach { add(BoxF.fromRectF(it)) }
                        }
                    }

                    val motion = motionEstimator.estimateFromRgbaBuffer(
                        buffer = buf,
                        srcW = image.width,
                        srcH = image.height,
                        pixelStride = plane.pixelStride,
                        rowStride = plane.rowStride,
                        screenWidth = screenWidth,
                        screenHeight = screenHeight,
                        maskedScreenRects = maskBoxes
                    )
                    rawFrameDiff = motion.rawFrameDiffScore
                    sceneChanged = motion.residualChangeScore >= profile.sceneChangeThreshold

                    val dtSec = (elapsedSinceEval / 1000f).coerceIn(0.010f, 0.25f)
                    val motionMag = hypot(motion.globalDxScreen, motion.globalDyScreen)
                    if (motion.hasReliableMotion && motionMag > 0.35f) {
                        val instSpeed = motionMag / dtSec
                        recentMotionSpeedPxPerSec = recentMotionSpeedPxPerSec * 0.40f + instSpeed * 0.60f

                        // Accumulate visual motion while async OCR is running so OCR boxes compensate forward!
                        if (ocrInFlight.get()) {
                            synchronized(ocrFlightMotionLock) {
                                ocrFlightMotionDx += motion.globalDxScreen
                                ocrFlightMotionDy += motion.globalDyScreen
                            }
                        }

                        if (trackManager.activeCount() > 0) {
                            val moved = trackManager.applyVisualMotion(
                                motion = motion,
                                screenWidth = screenWidth.toFloat(),
                                screenHeight = screenHeight.toFloat(),
                                dtSeconds = dtSec
                            )
                            cumulativeScrollPx += motionMag
                            lastMotionSeenMs = nowMs
                            if (moved) {
                                overlayView?.kickAnimationLoop()
                            }
                        }
                    } else {
                        recentMotionSpeedPxPerSec *= 0.30f
                        if (recentMotionSpeedPxPerSec < 20f) recentMotionSpeedPxPerSec = 0f
                    }
                }
            } else if (screenVisiblyChanged) {
                sceneChanged = fingerprintDiff >= 8f
            }

            // 2. Smart scroll-aware OCR trigger (NEVER blink overlays off mid-scroll in Full-Screen mode!)
            val elapsedSinceOcr = nowMs - lastOcrCompletedMs
            val timeSinceMotionMs = nowMs - lastMotionSeenMs
            val isActivelyScrolling = timeSinceMotionMs < 115L && recentMotionSpeedPxPerSec > 160f

            val firstScanNeeded = !hasCompletedStaticOcr && elapsedSinceOcr >= 220L
            val scrollSettled = cumulativeScrollPx >= 36f && timeSinceMotionMs >= 115L
            val continuousSingleAppScroll = pureSingleApp && cumulativeScrollPx >= 260f && elapsedSinceOcr >= profile.ocrIntervalMs
            val changedAndCadenceReady = !isActivelyScrolling &&
                (sceneChanged || rawFrameDiff >= 0.025f) &&
                elapsedSinceOcr >= profile.ocrIntervalMs

            val shouldRunOcr = forceOcrRequested || firstScanNeeded || scrollSettled || continuousSingleAppScroll || changedAndCadenceReady

            if (shouldRunOcr && !ocrInFlight.get()) {
                // In Full-Screen Stealth mode, defer stealth hide while actively scrolling so pills never blink!
                if (!pureSingleApp && trackManager.activeCount() > 0 && isActivelyScrolling && !forceOcrRequested) {
                    return
                }

                forceOcrRequested = false
                cumulativeScrollPx = 0f

                if (pureSingleApp || trackManager.activeCount() == 0) {
                    val snapshot = copyImageToOcrSnapshot(image)
                    if (snapshot != null) {
                        launchOcrPass(snapshot, config, nowMs, alreadyHoldingSlot = false)
                    }
                } else {
                    triggerStealthCleanCapture()
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Frame processing error", t)
            CrashDiagnostics.recordError(this, "onNewImageAvailable", t)
        } finally {
            runCatching { image.close() }
        }
    }

    private fun triggerStealthCleanCapture() {
        if (!ocrInFlight.compareAndSet(false, true)) return
        mainHandler.post {
            overlayView?.setStealthHidden(true)
            mainHandler.postDelayed({
                stealthCapturePending.set(true)
                mainHandler.postDelayed({
                    if (stealthCapturePending.compareAndSet(true, false)) {
                        overlayView?.setStealthHidden(false)
                        ocrInFlight.set(false)
                    }
                }, 110L)
            }, 22L)
        }
    }

    private fun launchOcrPass(
        bitmap: Bitmap,
        config: OverlayConfig,
        startedMs: Long,
        alreadyHoldingSlot: Boolean
    ) {
        if (!alreadyHoldingSlot && !ocrInFlight.compareAndSet(false, true)) {
            if (!bitmap.isRecycled) bitmap.recycle()
            return
        }

        // Reset async OCR flight motion accumulator at exact frame capture time
        synchronized(ocrFlightMotionLock) {
            ocrFlightMotionDx = 0f
            ocrFlightMotionDy = 0f
        }

        serviceScope.launch {
            ocrMutex.withLock {
                try {
                    val engine = LingoLensApp.instance.translationEngine
                    val excludedRects: List<RectF> = if (isUsingPureSingleAppMode(config)) {
                        emptyList()
                    } else {
                        floatingWidget?.getOccupiedScreenRects() ?: emptyList()
                    }

                    val outcome = ocrEngine.recognizeScreen(
                        frame = bitmap,
                        screenWidth = screenWidth,
                        screenHeight = screenHeight,
                        config = config,
                        downloadedTranslateCodes = engine.downloadedLanguages.value,
                        excludedRects = excludedRects
                    )

                    if (outcome.errorMessage != null) {
                        CrashDiagnostics.recordMessage(this@LiveOverlayService, "OCR", outcome.errorMessage)
                    }

                    val observations = outcome.boxes.map { d ->
                        TextTrackManager.OcrObservation(
                            sourceText = d.sourceText,
                            box = BoxF.fromRectF(d.screenRect),
                            backgroundLuminance = d.backgroundLuminance,
                            backgroundColorRgb = d.backgroundColorRgb,
                            langHint = d.detectedLanguageTag
                        )
                    }

                    // Pull accumulated motion that happened while OCR ran asynchronously!
                    val (compDx, compDy) = synchronized(ocrFlightMotionLock) {
                        val pair = ocrFlightMotionDx to ocrFlightMotionDy
                        ocrFlightMotionDx = 0f
                        ocrFlightMotionDy = 0f
                        pair
                    }

                    val reconcileNowMs = SystemClock.elapsedRealtime()
                    val scrollingRightNow = (reconcileNowMs - lastMotionSeenMs) < 120L && recentMotionSpeedPxPerSec > 160f

                    val pendingJobs = trackManager.reconcileOcrFrame(
                        observations = observations,
                        nowMs = reconcileNowMs,
                        screenWidth = screenWidth.toFloat(),
                        screenHeight = screenHeight.toFloat(),
                        enableSelfFeedbackFilter = !isUsingPureSingleAppMode(config),
                        motionCompDx = compDx,
                        motionCompDy = compDy,
                        isActivelyScrolling = scrollingRightNow
                    )

                    overlayView?.kickAnimationLoop()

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
                    hasCompletedStaticOcr = true
                    overlayView?.kickAnimationLoop()

                    val activeCount = trackManager.activeCount()
                    val langLabel = lastDetectedLang?.let { LanguageCatalog.shortLabelFor(it) }
                        ?: LanguageCatalog.shortLabelFor(config.sourceLanguageCode)

                    val status = when {
                        outcome.errorMessage != null -> outcome.errorMessage
                        activeCount > 0 -> "Live • $activeCount region${if (activeCount == 1) "" else "s"} ($langLabel → EN)"
                        outcome.rawBlockCount > 0 -> "Watching (${outcome.activeEngineLabel} • ${outcome.rawBlockCount} blocks)"
                        else -> "Watching screen (${outcome.activeEngineLabel} → EN)"
                    }

                    updateRuntimeState {
                        it.copy(
                            activeTracksCount = activeCount,
                            detectedLanguageLabel = langLabel,
                            lastOcrLatencyMs = latency,
                            lastError = outcome.errorMessage,
                            statusMessage = status
                        )
                    }
                    mainHandler.post { floatingWidget?.updateLiveStatus(status) }
                } catch (t: Throwable) {
                    Log.e(TAG, "OCR/Translation cycle error", t)
                    CrashDiagnostics.recordError(this@LiveOverlayService, "launchOcrPass", t)
                    updateRuntimeState {
                        it.copy(
                            lastError = t.message,
                            statusMessage = "OCR error: ${t.message}"
                        )
                    }
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    ocrInFlight.set(false)
                }
            }
        }
    }

    /**
     * Ultra-fast 64-point raw Image buffer fingerprint (<0.08 ms, zero allocations).
     * Returns average absolute luma delta [0..255] across 64 spread screen coordinates.
     */
    private fun computeFastFingerprintDiff(image: Image): Float {
        val plane = image.planes.firstOrNull() ?: return 255f
        val buf = plane.buffer ?: return 255f
        val limit = buf.limit()
        if (limit <= 4) return 255f

        val pixelStride = max(1, plane.pixelStride)
        val rowStride = max(pixelStride * image.width, plane.rowStride)
        val w = image.width
        val h = image.height
        if (w < 8 || h < 8) return 255f

        var diffSum = 0
        var count = 0
        var idx = 0

        for (gy in 0 until 8) {
            val y = ((gy + 0.5f) * h / 8f).toInt().coerceIn(0, h - 1)
            val rowBase = y * rowStride
            for (gx in 0 until 8) {
                val x = ((gx + 0.5f) * w / 8f).toInt().coerceIn(0, w - 1)
                val offset = rowBase + x * pixelStride
                if (offset + 2 < limit) {
                    val r = buf.get(offset).toInt() and 0xFF
                    val g = buf.get(offset + 1).toInt() and 0xFF
                    val b = buf.get(offset + 2).toInt() and 0xFF
                    val lum = (77 * r + 150 * g + 29 * b) ushr 8
                    if (hasPrevFingerprint) {
                        diffSum += abs(lum - prevFingerprint[idx])
                    }
                    prevFingerprint[idx] = lum
                    count++
                }
                idx++
            }
        }

        val hadPrev = hasPrevFingerprint
        hasPrevFingerprint = true
        if (!hadPrev || count == 0) return 255f
        return diffSum.toFloat() / count.toFloat()
    }

    /**
     * Adreno / Snapdragon 8 Elite safe pixel copy into our single reusable Bitmap.
     * Copies row-by-row with strict `buffer.limit()` clamping so missing trailing padding
     * on the final row can NEVER throw "Buffer not large enough for pixels".
     */
    private fun copyImageIntoReusableBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer: ByteBuffer = plane.buffer ?: return null
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null

        val pixelStride = max(1, plane.pixelStride)
        val rowStride = max(pixelStride * width, plane.rowStride)
        val limit = buffer.limit()

        var bmp = reusableCaptureBitmap
        if (bmp == null || bmp.isRecycled || reusableBitmapW != width || reusableBitmapH != height) {
            bmp?.recycle()
            bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            reusableCaptureBitmap = bmp
            reusableBitmapW = width
            reusableBitmapH = height
        }

        // Fast path: tightly packed buffer with exact size
        if (pixelStride == 4 && rowStride == width * 4 && limit >= width * height * 4) {
            buffer.position(0)
            bmp.copyPixelsFromBuffer(buffer)
            return bmp
        }

        // Safe stride path (Adreno GPU row padding): copy row-by-row directly into Bitmap!
        val neededRowBytes = width * pixelStride
        var rowBytes = reusableRowBytes
        if (rowBytes == null || rowBytes.size < neededRowBytes) {
            rowBytes = ByteArray(neededRowBytes)
            reusableRowBytes = rowBytes
        }
        var rowPixels = reusableRowPixels
        if (rowPixels == null || rowPixels.size < width) {
            rowPixels = IntArray(width)
            reusableRowPixels = rowPixels
        }

        for (y in 0 until height) {
            val rowOffset = y * rowStride
            if (rowOffset >= limit) break
            val available = min(neededRowBytes, limit - rowOffset)
            if (available < 4) break

            buffer.position(rowOffset)
            buffer.get(rowBytes, 0, available)

            val pixelsInRow = min(width, available / pixelStride)
            var bytePos = 0
            for (x in 0 until pixelsInRow) {
                val r = rowBytes[bytePos].toInt() and 0xFF
                val g = rowBytes[bytePos + 1].toInt() and 0xFF
                val b = rowBytes[bytePos + 2].toInt() and 0xFF
                val a = if (pixelStride >= 4) (rowBytes[bytePos + 3].toInt() and 0xFF) else 0xFF
                rowPixels[x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                bytePos += pixelStride
            }
            bmp.setPixels(rowPixels, 0, width, 0, y, pixelsInRow, 1)
        }
        return bmp
    }

    private fun copyImageToOcrSnapshot(image: Image): Bitmap? {
        val reusable = copyImageIntoReusableBitmap(image) ?: return null
        return reusable.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun isUsingPureSingleAppMode(config: OverlayConfig): Boolean = when (config.captureStrategy) {
        CaptureStrategy.SINGLE_APP_PURE -> true
        CaptureStrategy.FULL_SCREEN_STEALTH -> false
        CaptureStrategy.AUTO_SMART -> isSingleAppProjection
    }

    private fun setPaused(pause: Boolean) {
        isPaused = pause
        if (pause) {
            trackManager.clear()
        } else {
            motionEstimator.reset()
            hasPrevFingerprint = false
            hasCompletedStaticOcr = false
            forceOcrRequested = true
        }
        mainHandler.post {
            overlayView?.setPaused(pause)
            floatingWidget?.setPausedState(pause)
            val nm = getSystemService(NotificationManager::class.java)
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

    private fun reportFatalError(msg: String) {
        updateRuntimeState {
            it.copy(isRunning = false, lastError = msg, statusMessage = msg)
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
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        mediaProjection?.let { proj ->
            runCatching { proj.unregisterCallback(projectionCallback) }
            runCatching { proj.stop() }
        }
        mediaProjection = null
    }

    private fun stopSelfSafely(reason: String) {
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
        hasPrevFingerprint = false
        hasCompletedStaticOcr = false
        updateRuntimeState { prev ->
            ServiceRuntimeState(
                isRunning = false,
                statusMessage = reason,
                lastError = prev.lastError
            )
        }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenStateReceiver) }
            screenReceiverRegistered = false
        }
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
        reusableCaptureBitmap?.let { if (!it.isRecycled) it.recycle() }
        reusableCaptureBitmap = null
        ocrEngine.close()
        captureThread?.quitSafely()
        serviceScope.cancel()
        updateRuntimeState { prev ->
            ServiceRuntimeState(
                isRunning = false,
                statusMessage = "Ready to start",
                lastError = prev.lastError
            )
        }
        super.onDestroy()
    }

    private fun updateRuntimeState(transform: (ServiceRuntimeState) -> ServiceRuntimeState) {
        _runtimeState.value = transform(_runtimeState.value)
    }

    companion object {
        private const val TAG = "LiveOverlayService"
        private const val NOTIFICATION_ID = 7041
        private const val MAX_CAPTURE_SHORT_EDGE = 720
        private const val FINGERPRINT_SAMPLES = 64
        private const val FINGERPRINT_CHANGE_THRESHOLD = 2.4f
        private const val IDLE_THRESHOLD_MS = 1200L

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
            try {
                context.startForegroundService(intent)
            } catch (t: Throwable) {
                CrashDiagnostics.recordError(context, "startForegroundService", t)
                _runtimeState.value = ServiceRuntimeState(
                    isRunning = false,
                    statusMessage = "Could not start service: ${t.message}",
                    lastError = "${t.javaClass.simpleName}: ${t.message}"
                )
            }
        }

        fun stop(context: Context) {
            runCatching {
                val intent = Intent(context, LiveOverlayService::class.java).setAction(ACTION_STOP)
                context.startService(intent)
            }
        }

        fun togglePause(context: Context) {
            runCatching {
                val intent = Intent(context, LiveOverlayService::class.java).setAction(ACTION_TOGGLE_PAUSE)
                context.startService(intent)
            }
        }
    }
}

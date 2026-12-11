package com.lingolens.overlay.compat

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.WindowManager
import com.lingolens.overlay.R

/**
 * Compatibility & runtime detection helper covering:
 * - 3 newest Android versions: Android 15 (API 35), Android 16 (API 36), Android 17 (API 37)
 * - 5 latest Samsung One UI versions: One UI 5 (API 33), One UI 6/6.1 (API 34),
 *   One UI 7 (API 35), One UI 8/8.5 (API 36), One UI 9 (API 37).
 */
object DeviceCompat {

    data class DeviceProfile(
        val androidVersionName: String,
        val apiLevel: Int,
        val isSamsungDevice: Boolean,
        val oneUiVersion: String?,
        val supportsSingleAppCapture: Boolean,
        val isWithinTargetMatrix: Boolean,
        val summaryLabel: String
    )

    fun detectDeviceProfile(): DeviceProfile {
        val api = Build.VERSION.SDK_INT
        val androidRelease = Build.VERSION.RELEASE ?: api.toString()
        val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true) ||
            Build.BRAND.equals("samsung", ignoreCase = true)
        val oneUi = if (isSamsung) detectOneUiVersion(api) else null
        val supportsSingleApp = api >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE // API 34+ (Android 14–17 / One UI 6–9)
        val inMatrix = api >= Build.VERSION_CODES.TIRAMISU // API 33+ (Android 13–17 / One UI 5–9)

        val summary = buildString {
            append("Android ")
            append(androidRelease)
            append(" (API ")
            append(api)
            append(")")
            if (oneUi != null) {
                append(" • Samsung One UI ")
                append(oneUi)
            } else if (isSamsung) {
                append(" • Samsung Galaxy")
            }
        }

        return DeviceProfile(
            androidVersionName = androidRelease,
            apiLevel = api,
            isSamsungDevice = isSamsung,
            oneUiVersion = oneUi,
            supportsSingleAppCapture = supportsSingleApp,
            isWithinTargetMatrix = inMatrix,
            summaryLabel = summary
        )
    }

    /**
     * Reads Samsung's `SEM_PLATFORM_INT` (e.g. 160000 -> One UI 7.0, 170000 -> One UI 8.0,
     * 170500 -> One UI 8.5, 180000 -> One UI 9.0; formula: major = (sem - 90000) / 10000).
     * Falls back cleanly to Android API-to-One UI mapping if reflection is restricted.
     */
    private fun detectOneUiVersion(apiLevel: Int): String {
        val semPlatform = runCatching {
            val field = Build.VERSION::class.java.getDeclaredField("SEM_PLATFORM_INT")
            field.getInt(null)
        }.getOrDefault(0)

        if (semPlatform >= 100000) {
            val major = (semPlatform - 90000) / 10000
            val minor = ((semPlatform - 90000) % 10000) / 100
            return if (minor > 0) "$major.$minor" else "$major.0"
        }

        return when {
            apiLevel >= 37 -> "9.0"
            apiLevel == 36 -> "8.0"
            apiLevel == 35 -> "7.0"
            apiLevel == 34 -> "6.1"
            apiLevel == 33 -> "5.1"
            else -> "5+"
        }
    }

    /**
     * Creates a proper API 33–37 [WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY] WindowContext
     * bound to the default display and wrapped with our Material 3 theme so Views (SeekBar, TextView,
     * Canvas overlay) and `WindowManager.maximumWindowMetrics` work strictly per Android 15–17 / One UI 9 rules.
     */
    fun createOverlayWindowContext(baseContext: Context): Context {
        return runCatching {
            val dm = baseContext.getSystemService(DisplayManager::class.java)
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            val winCtx = if (display != null) {
                baseContext.createDisplayContext(display)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            } else {
                baseContext.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            }
            ContextThemeWrapper(winCtx, R.style.Theme_LingoLens)
        }.getOrElse {
            ContextThemeWrapper(baseContext, R.style.Theme_LingoLens)
        }
    }

    /**
     * Returns true physical display bounds accounting for Samsung S25 Ultra QHD+ resolution,
     * foldables, multi-window, landscape gaming, and display cutouts on API 33–37.
     */
    fun getDisplayBounds(context: Context): Rect {
        return runCatching {
            val wm = context.getSystemService(WindowManager::class.java)
            wm.maximumWindowMetrics.bounds
        }.getOrElse {
            val metrics = context.resources.displayMetrics
            Rect(0, 0, metrics.widthPixels.coerceAtLeast(1), metrics.heightPixels.coerceAtLeast(1))
        }
    }

    /**
     * Computes a safe initial Y coordinate for the floating widget that avoids Samsung One UI's
     * default Edge Panel handle zone (typically upper-right 18%..42% of screen height).
     */
    fun getSafeFloatingWidgetInitialY(screenHeight: Int): Int {
        return (screenHeight * 0.56f).toInt()
    }

    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun buildOverlayPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java)
        return pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }

    fun buildBatteryOptimizationIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

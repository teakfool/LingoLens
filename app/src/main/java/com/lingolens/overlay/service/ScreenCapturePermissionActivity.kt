package com.lingolens.overlay.service

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Transparent trampoline activity that launches Android's system MediaProjection consent dialog
 * (supporting both Single-App zero-flicker sharing and Entire-Screen capture on Android 14–17
 * and Samsung One UI 6–9, plus Entire-Screen capture on One UI 5 / Android 13) and forwards
 * the fresh consent token to [LiveOverlayService].
 */
class ScreenCapturePermissionActivity : ComponentActivity() {

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            LiveOverlayService.startWithProjection(
                context = this,
                resultCode = result.resultCode,
                projectionData = result.data!!
            )
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        if (mpm == null) {
            finish()
            return
        }
        // Default createScreenCaptureIntent() lets Android 14/15/16/17 users choose
        // "A single app" (zero-flicker SurfaceFlinger isolation) or "Entire screen".
        captureLauncher.launch(mpm.createScreenCaptureIntent())
    }

    companion object {
        fun launch(context: Context) {
            val intent = Intent(context, ScreenCapturePermissionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}

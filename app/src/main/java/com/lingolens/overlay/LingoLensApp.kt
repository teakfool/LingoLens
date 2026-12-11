package com.lingolens.overlay

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.lingolens.overlay.compat.CrashDiagnostics
import com.lingolens.overlay.data.SettingsRepository
import com.lingolens.overlay.ocr.TranslationEngine

class LingoLensApp : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var translationEngine: TranslationEngine
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        CrashDiagnostics.installUncaughtHandler(this)
        settingsRepository = SettingsRepository(this)
        translationEngine = TranslationEngine(this)
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(channel)
    }

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "lingolens_live_overlay"

        @Volatile
        lateinit var instance: LingoLensApp
            private set
    }
}

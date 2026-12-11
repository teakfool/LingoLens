package com.lingolens.overlay.ui

import android.Manifest
import android.app.Activity
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lingolens.overlay.compat.DeviceCompat
import com.lingolens.overlay.service.LiveOverlayService
import com.lingolens.overlay.ui.screens.CustomizeScreen
import com.lingolens.overlay.ui.screens.DashboardScreen
import com.lingolens.overlay.ui.screens.LanguagesScreen
import com.lingolens.overlay.ui.theme.LingoLensTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val pendingMinimizeAfterStart = mutableStateOf(false)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            // Wait for LiveOverlayService to confirm startForeground() succeeded before minimizing
            // (prevents Android 15–17 / One UI 9 ForegroundServiceStartNotAllowedException races!)
            pendingMinimizeAfterStart.value = true
            LiveOverlayService.startWithProjection(
                context = this,
                resultCode = result.resultCode,
                projectionData = result.data!!
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        setContent {
            LingoLensTheme {
                val config by viewModel.config.collectAsStateWithLifecycle()
                val serviceState by viewModel.serviceState.collectAsStateWithLifecycle()
                val permissions by viewModel.permissions.collectAsStateWithLifecycle()
                val downloadedModels by viewModel.downloadedModels.collectAsStateWithLifecycle()
                val downloadingModels by viewModel.downloadingModels.collectAsStateWithLifecycle()
                val packMessage by viewModel.packMessage.collectAsStateWithLifecycle()
                val selfTestResult by viewModel.selfTestResult.collectAsStateWithLifecycle()
                val lastCrashLog by viewModel.lastCrashLog.collectAsStateWithLifecycle()

                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                val shouldMinimize by pendingMinimizeAfterStart

                // Safely minimize ONLY after the foreground service is confirmed live
                LaunchedEffect(shouldMinimize, serviceState.isRunning) {
                    if (shouldMinimize && serviceState.isRunning) {
                        delay(300L)
                        pendingMinimizeAfterStart.value = false
                        // In Single-App mode, Android already switched focus to the chosen app;
                        // in Full-Screen mode, move LingoLens to background cleanly.
                        if (!serviceState.isSingleAppProjection) {
                            moveTaskToBack(true)
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                                label = { Text("Live") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                icon = { Icon(Icons.Rounded.Translate, contentDescription = null) },
                                label = { Text("Languages") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                                label = { Text("Customize") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (selectedTab) {
                            0 -> DashboardScreen(
                                config = config,
                                serviceState = serviceState,
                                permissions = permissions,
                                deviceProfile = viewModel.deviceProfile,
                                downloadedCount = downloadedModels.size,
                                selfTestResult = selfTestResult,
                                lastCrashLog = lastCrashLog,
                                onRequestOverlayPermission = {
                                    startActivity(DeviceCompat.buildOverlayPermissionIntent(this@MainActivity))
                                },
                                onRequestNotificationPermission = {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                                onRequestBatteryUnrestricted = {
                                    startActivity(DeviceCompat.buildBatteryOptimizationIntent(this@MainActivity))
                                },
                                onLaunchOverlay = { launchScreenCaptureConsent() },
                                onTogglePause = { viewModel.togglePauseOverlay() },
                                onStopOverlay = { viewModel.stopOverlayService() },
                                onRunSelfTest = { viewModel.runEngineSelfTest() },
                                onClearCrashLog = { viewModel.clearDiagnostics() }
                            )

                            1 -> LanguagesScreen(
                                config = config,
                                downloadedModels = downloadedModels,
                                downloadingModels = downloadingModels,
                                packMessage = packMessage,
                                onSelectSourceLanguage = { code ->
                                    viewModel.updateConfig { it.copy(sourceLanguageCode = code) }
                                },
                                onSelectAutoAsiaScript = { script ->
                                    viewModel.updateConfig { it.copy(autoDetectPrimaryAsiaScript = script) }
                                },
                                onDownloadModel = { code -> viewModel.downloadLanguage(code) },
                                onDeleteModel = { code -> viewModel.deleteLanguage(code) },
                                onDownloadCoreAsianPack = { viewModel.downloadCoreAsianPack() }
                            )

                            2 -> CustomizeScreen(
                                config = config,
                                onUpdateConfig = { transform -> viewModel.updateConfig(transform) }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
        viewModel.refreshDiagnostics()
    }

    private fun launchScreenCaptureConsent() {
        val mpm = getSystemService(MediaProjectionManager::class.java) ?: return
        mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
    }
}

package com.lingolens.overlay.ui

import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lingolens.overlay.LingoLensApp
import com.lingolens.overlay.compat.CrashDiagnostics
import com.lingolens.overlay.compat.DeviceCompat
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.ServiceRuntimeState
import com.lingolens.overlay.service.LiveOverlayService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PermissionSnapshot(
    val canDrawOverlays: Boolean = false,
    val hasNotifications: Boolean = true,
    val batteryUnrestricted: Boolean = true
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as LingoLensApp
    val settingsRepo = app.settingsRepository
    private val translationEngine = app.translationEngine

    val config: StateFlow<OverlayConfig> = settingsRepo.configFlow
    val serviceState: StateFlow<ServiceRuntimeState> = LiveOverlayService.runtimeState
    val downloadedModels: StateFlow<Set<String>> = translationEngine.downloadedLanguages
    val downloadingModels: StateFlow<Set<String>> = translationEngine.downloadingLanguages
    val deviceProfile: DeviceCompat.DeviceProfile = DeviceCompat.detectDeviceProfile()

    private val _permissions = MutableStateFlow(PermissionSnapshot())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _packMessage = MutableStateFlow<String?>(null)
    val packMessage: StateFlow<String?> = _packMessage.asStateFlow()

    private val _selfTestResult = MutableStateFlow<String?>(null)
    val selfTestResult: StateFlow<String?> = _selfTestResult.asStateFlow()

    private val _lastCrashLog = MutableStateFlow<String?>(null)
    val lastCrashLog: StateFlow<String?> = _lastCrashLog.asStateFlow()

    init {
        refreshPermissions()
        refreshDiagnostics()
        viewModelScope.launch {
            translationEngine.refreshDownloadedModels()
        }
    }

    fun refreshPermissions() {
        val ctx = getApplication<Application>()
        val notifGranted = ContextCompat.checkSelfPermission(
            ctx,
            android.Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

        _permissions.value = PermissionSnapshot(
            canDrawOverlays = DeviceCompat.canDrawOverlays(ctx),
            hasNotifications = notifGranted,
            batteryUnrestricted = DeviceCompat.isIgnoringBatteryOptimizations(ctx)
        )
    }

    fun refreshDiagnostics() {
        _lastCrashLog.value = CrashDiagnostics.getLastError(getApplication())
    }

    fun clearDiagnostics() {
        CrashDiagnostics.clear(getApplication())
        _lastCrashLog.value = null
    }

    fun runEngineSelfTest() {
        viewModelScope.launch {
            _selfTestResult.value = "Testing offline neural translator…"
            val result = translationEngine.runSelfTest(config.value.sourceLanguageCode)
            _selfTestResult.value = result
        }
    }

    fun updateConfig(transform: (OverlayConfig) -> OverlayConfig) {
        settingsRepo.update(transform)
    }

    fun downloadLanguage(mlKitCode: String) {
        viewModelScope.launch {
            _packMessage.value = "Downloading offline model (${mlKitCode.uppercase()})…"
            val ok = translationEngine.downloadLanguageModel(mlKitCode, requireWifi = false)
            _packMessage.value = if (ok) {
                "Offline model ready (${mlKitCode.uppercase()})"
            } else {
                "Download failed for ${mlKitCode.uppercase()} — check connection"
            }
        }
    }

    fun deleteLanguage(mlKitCode: String) {
        viewModelScope.launch {
            translationEngine.deleteLanguageModel(mlKitCode)
            _packMessage.value = "Removed offline model (${mlKitCode.uppercase()})"
        }
    }

    fun downloadCoreAsianPack() {
        viewModelScope.launch {
            _packMessage.value = "Downloading Major Asian Pack (JA, ZH, KO, HI, VI, ID)…"
            val count = translationEngine.downloadCoreAsianPack()
            _packMessage.value = "Asian Pack ready ($count/6 offline models installed)"
        }
    }

    fun stopOverlayService() {
        LiveOverlayService.stop(getApplication())
    }

    fun togglePauseOverlay() {
        LiveOverlayService.togglePause(getApplication())
    }
}

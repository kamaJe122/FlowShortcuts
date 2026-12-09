package com.flowshortcuts.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.engine.AppUpdater
import com.flowshortcuts.app.engine.FocusModeManager
import com.flowshortcuts.app.engine.LauncherPinHelper
import com.flowshortcuts.app.engine.LiveLocationSnapshot
import com.flowshortcuts.app.engine.LocationScheduleEngine
import com.flowshortcuts.app.engine.OtaReleaseInfo
import com.flowshortcuts.app.engine.PermissionHealth
import com.flowshortcuts.app.engine.PixelSystemModesBridge
import com.flowshortcuts.app.engine.PlaceCandidate
import com.flowshortcuts.app.engine.ScheduleCoordinator
import com.flowshortcuts.app.engine.ShortcutRunner
import com.flowshortcuts.app.engine.StepExecutionProgress
import com.flowshortcuts.app.engine.SystemPermissionHelper
import com.flowshortcuts.app.engine.WallpaperController
import com.flowshortcuts.app.model.AppPersistedState
import com.flowshortcuts.app.model.AutomationRule
import com.flowshortcuts.app.model.FocusMode
import com.flowshortcuts.app.model.FocusSchedule
import com.flowshortcuts.app.model.Shortcut
import com.flowshortcuts.app.model.SystemModeMapping
import com.flowshortcuts.app.service.AutomationMonitorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class InstalledAppItem(
    val appName: String,
    val packageName: String
)

data class ShortcutRunDialogState(
    val shortcutName: String,
    val running: Boolean,
    val steps: List<StepExecutionProgress> = emptyList(),
    val finalSummary: String? = null,
    val isError: Boolean = false
)

data class OtaUiState(
    val dialogVisible: Boolean = false,
    val checking: Boolean = false,
    val releaseInfo: OtaReleaseInfo? = null,
    val downloading: Boolean = false,
    val downloadPercent: Int = 0,
    val downloadedApkPath: String? = null,
    val awaitingInstallPermission: Boolean = false,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repo = AppRepository.getInstance(appContext)

    val persistedState: StateFlow<AppPersistedState> = repo.stateFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppPersistedState()
    )

    private val _permissions = MutableStateFlow(SystemPermissionHelper.checkAll(appContext))
    val permissions: StateFlow<PermissionHealth> = _permissions.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    private val _runDialogState = MutableStateFlow<ShortcutRunDialogState?>(null)
    val runDialogState: StateFlow<ShortcutRunDialogState?> = _runDialogState.asStateFlow()

    private val _otaState = MutableStateFlow(OtaUiState())
    val otaState: StateFlow<OtaUiState> = _otaState.asStateFlow()

    private val _locatingInProgress = MutableStateFlow(false)
    val locatingInProgress: StateFlow<Boolean> = _locatingInProgress.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    val currentVersionLabel: String
        get() = "v${AppUpdater.currentVersionName(appContext)} (Build ${AppUpdater.currentVersionCode(appContext)})"

    init {
        loadInstalledApps()
        checkUpdateSilentlyOnStartup()
    }

    fun refreshPermissions() {
        val prev = _permissions.value
        val latest = SystemPermissionHelper.checkAll(appContext)
        _permissions.value = latest
        if (!prev.dndGranted && latest.dndGranted) {
            viewModelScope.launch(Dispatchers.IO) {
                PixelSystemModesBridge.syncModesToAndroidSystem(appContext)
            }
        }
        if (!prev.foregroundLocationGranted && latest.foregroundLocationGranted) {
            viewModelScope.launch(Dispatchers.IO) {
                LocationScheduleEngine.syncSystemLocationSubscription(appContext)
            }
        }
        // 若使用者剛從「允許安裝未知應用程式」授權頁返回，自動接續開啟 APK 安裝視窗！
        val currOta = _otaState.value
        if (currOta.awaitingInstallPermission &&
            !currOta.downloadedApkPath.isNullOrBlank() &&
            AppUpdater.canRequestPackageInstalls(appContext)
        ) {
            _otaState.value = currOta.copy(awaitingInstallPermission = false)
            installDownloadedApkNow()
        }
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun dismissRunDialog() {
        _runDialogState.value = null
    }

    private fun postMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    private fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            val pm = appContext.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(mainIntent, 0)
            val items = resolved
                .mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                    InstalledAppItem(appName = label, packageName = pkg)
                }
                .distinctBy { it.packageName }
                .sortedBy { it.appName.lowercase() }
            _installedApps.value = items
        }
    }

    // ── 專注模式操作 ──

    fun activateFocusModeNow(focusModeId: String) {
        viewModelScope.launch {
            val res = FocusModeManager.activateFocusMode(
                context = appContext,
                focusModeId = focusModeId,
                source = "App 手動切換"
            )
            res.onSuccess { summary -> postMessage("已切換專注桌布：$summary") }
                .onFailure { err -> postMessage("切換失敗：${err.message}") }
        }
    }

    fun saveFocusMode(mode: FocusMode, applyImmediatelyIfActive: Boolean = true) {
        viewModelScope.launch {
            repo.upsertFocusMode(mode)
            PixelSystemModesBridge.syncModesToAndroidSystem(appContext)
            val currentActive = repo.getSnapshot().activeFocusModeId
            if (applyImmediatelyIfActive && currentActive == mode.id) {
                FocusModeManager.activateFocusMode(
                    context = appContext,
                    focusModeId = mode.id,
                    source = "更新目前專注設定"
                )
            }
            postMessage("已儲存專注模式「${mode.name}」並同步至 Pixel 系統模式")
        }
    }

    fun deleteFocusMode(modeId: String) {
        viewModelScope.launch {
            repo.deleteFocusMode(modeId)
            PixelSystemModesBridge.syncModesToAndroidSystem(appContext)
            ScheduleCoordinator.syncAllAlarms(appContext)
            postMessage("已刪除專注模式")
        }
    }

    suspend fun importWallpaperFromGallery(uri: Uri, slotPrefix: String): String? {
        val result = WallpaperController.importGalleryImage(appContext, uri, slotPrefix)
        return result.fold(
            onSuccess = { path ->
                postMessage("已成功匯入桌布圖片")
                path
            },
            onFailure = { err ->
                postMessage("匯入圖片失敗：${err.message}")
                null
            }
        )
    }

    fun pinFocusMode(mode: FocusMode) {
        val ok = LauncherPinHelper.pinFocusModeToHomeScreen(appContext, mode)
        postMessage(if (ok) "已送出桌面圖示釘選請求" else "目前桌面啟動器不支援直接釘選")
    }

    // ── 排程操作 ──

    fun saveSchedule(schedule: FocusSchedule) {
        viewModelScope.launch {
            repo.upsertSchedule(schedule)
            val summary = ScheduleCoordinator.evaluateCurrentSchedules(
                context = appContext,
                source = "儲存排程即時檢查",
                revertIfNoneActive = false
            )
            postMessage(
                if (schedule.enabled) "已啟用排程「${schedule.name}」• $summary"
                else "已儲存排程「${schedule.name}」"
            )
        }
    }

    fun toggleSchedule(schedule: FocusSchedule, enabled: Boolean) {
        viewModelScope.launch {
            val updated = schedule.copy(enabled = enabled)
            repo.upsertSchedule(updated)
            ScheduleCoordinator.evaluateCurrentSchedules(
                context = appContext,
                source = "切換排程開關",
                revertIfNoneActive = !enabled
            )
            postMessage(if (enabled) "排程「${schedule.name}」已開啟" else "排程「${schedule.name}」已關閉")
        }
    }

    fun deleteSchedule(scheduleId: String) {
        viewModelScope.launch {
            repo.deleteSchedule(scheduleId)
            ScheduleCoordinator.syncAllAlarms(appContext)
            postMessage("已刪除排程")
        }
    }

    /**
     * 一鍵執行「即時 GPS 定位 ＋ 確認並自動切換現在符合的專注模式」！
     */
    fun checkLocationAndConfirmModeNow() {
        if (_locatingInProgress.value) return
        _locatingInProgress.value = true
        viewModelScope.launch {
            try {
                val locRes = LocationScheduleEngine.fetchCurrentLocation(appContext)
                locRes.onSuccess { snap ->
                    val summary = ScheduleCoordinator.evaluateCurrentSchedules(
                        context = appContext,
                        source = "手動即時定位確認",
                        revertIfNoneActive = true,
                        overrideLat = snap.latitude,
                        overrideLon = snap.longitude
                    )
                    postMessage("📍 定位成功 (${snap.addressLabel})：$summary")
                }.onFailure { err ->
                    postMessage("定位失敗：${err.message}")
                }
            } finally {
                _locatingInProgress.value = false
            }
        }
    }

    fun fetchGpsForScheduleEditor(onSuccess: (LiveLocationSnapshot) -> Unit) {
        if (_locatingInProgress.value) return
        _locatingInProgress.value = true
        viewModelScope.launch {
            try {
                LocationScheduleEngine.fetchCurrentLocation(appContext)
                    .onSuccess { snap ->
                        onSuccess(snap)
                        postMessage("已帶入目前 GPS 位置：${snap.addressLabel}")
                    }
                    .onFailure { err ->
                        postMessage("取得目前位置失敗：${err.message}")
                    }
            } finally {
                _locatingInProgress.value = false
            }
        }
    }

    fun searchPlacesForEditor(
        query: String,
        onResult: (List<PlaceCandidate>) -> Unit
    ) {
        viewModelScope.launch {
            LocationScheduleEngine.searchPlacesByName(appContext, query)
                .onSuccess { list ->
                    onResult(list)
                    if (list.isEmpty()) {
                        postMessage("找不到符合「$query」的地點，可改按「抓取目前 GPS 位置」或輸入詳細地址")
                    }
                }
                .onFailure { err ->
                    postMessage("搜尋失敗：${err.message}")
                }
        }
    }

    // ── 捷徑操作 ──

    fun executeShortcutInteractive(shortcut: Shortcut) {
        viewModelScope.launch {
            val trackedSteps = mutableListOf<StepExecutionProgress>()
            _runDialogState.value = ShortcutRunDialogState(
                shortcutName = shortcut.name,
                running = true,
                steps = emptyList()
            )

            val res = withContext(Dispatchers.IO) {
                ShortcutRunner.runShortcut(
                    context = appContext,
                    shortcut = shortcut,
                    source = "手動點擊捷徑",
                    onProgress = { progress ->
                        val idx = trackedSteps.indexOfFirst { it.stepIndex == progress.stepIndex }
                        if (idx >= 0) trackedSteps[idx] = progress else trackedSteps += progress
                        _runDialogState.value = ShortcutRunDialogState(
                            shortcutName = shortcut.name,
                            running = true,
                            steps = trackedSteps.toList()
                        )
                    }
                )
            }

            res.onSuccess { summary ->
                _runDialogState.value = ShortcutRunDialogState(
                    shortcutName = shortcut.name,
                    running = false,
                    steps = trackedSteps.toList(),
                    finalSummary = summary,
                    isError = false
                )
            }.onFailure { err ->
                _runDialogState.value = ShortcutRunDialogState(
                    shortcutName = shortcut.name,
                    running = false,
                    steps = trackedSteps.toList(),
                    finalSummary = err.message ?: "執行發生錯誤",
                    isError = true
                )
            }
        }
    }

    fun saveShortcut(shortcut: Shortcut) {
        viewModelScope.launch {
            repo.upsertShortcut(shortcut)
            postMessage("已儲存捷徑「${shortcut.name}」")
        }
    }

    fun deleteShortcut(shortcutId: String) {
        viewModelScope.launch {
            repo.deleteShortcut(shortcutId)
            postMessage("已刪除捷徑")
        }
    }

    fun pinShortcut(shortcut: Shortcut) {
        val ok = LauncherPinHelper.pinShortcutToHomeScreen(appContext, shortcut)
        postMessage(if (ok) "已送出桌面捷徑釘選請求" else "目前桌面啟動器不支援直接釘選")
    }

    // ── 自動化與系統連動 ──

    fun saveAutomation(rule: AutomationRule) {
        viewModelScope.launch {
            repo.upsertAutomation(rule)
            ScheduleCoordinator.syncAllAlarms(appContext)
            postMessage("已儲存自動化規則「${rule.name}」")
        }
    }

    fun toggleAutomation(rule: AutomationRule, enabled: Boolean) {
        viewModelScope.launch {
            repo.upsertAutomation(rule.copy(enabled = enabled))
            ScheduleCoordinator.syncAllAlarms(appContext)
            // 若為充電/低電量/系統勿擾觸發且開啟，自動確保背景監聽服務啟動
            if (enabled && rule.triggerType in listOf(
                    com.flowshortcuts.app.model.AutomationTriggerType.CHARGER_CONNECTED,
                    com.flowshortcuts.app.model.AutomationTriggerType.CHARGER_DISCONNECTED,
                    com.flowshortcuts.app.model.AutomationTriggerType.BATTERY_LOW,
                    com.flowshortcuts.app.model.AutomationTriggerType.SYSTEM_DND_CHANGED
                )
            ) {
                repo.setBackgroundMonitorEnabled(true)
                AutomationMonitorService.start(appContext)
            }
        }
    }

    fun deleteAutomation(ruleId: String) {
        viewModelScope.launch {
            repo.deleteAutomation(ruleId)
            ScheduleCoordinator.syncAllAlarms(appContext)
            postMessage("已刪除自動化規則")
        }
    }

    fun setSyncSystemDnd(enabled: Boolean) {
        viewModelScope.launch {
            repo.setSyncWithSystemDnd(enabled)
            postMessage(if (enabled) "已開啟系統勿擾雙向連動桌布" else "已關閉系統勿擾雙向連動")
        }
    }

    fun setSystemDndFallbackMode(focusModeId: String) {
        viewModelScope.launch {
            repo.setSystemDndFallbackFocusModeId(focusModeId)
            val modeName = repo.getSnapshot().focusModes.firstOrNull { it.id == focusModeId }?.name ?: focusModeId
            postMessage("已將 Pixel 一般勿擾 / 原生自建模式預設對應為「$modeName」桌布")
        }
    }

    fun setEmbedModesInSystem(enabled: Boolean) {
        viewModelScope.launch {
            repo.setEmbedModesInAndroidSystem(enabled)
            val res = PixelSystemModesBridge.syncModesToAndroidSystem(appContext)
            res.onSuccess { count ->
                postMessage(
                    if (enabled) "已將 $count 組專注模式嵌入 Pixel 系統「模式」清單！"
                    else "已從 Pixel 系統「模式」清單移除嵌入項目"
                )
            }.onFailure { err ->
                postMessage(err.message ?: "請先開啟勿擾 / 模式存取權")
            }
        }
    }

    fun syncModesToPixelSystemNow() {
        viewModelScope.launch {
            val res = PixelSystemModesBridge.syncModesToAndroidSystem(appContext)
            res.onSuccess { count ->
                postMessage("成功同步 $count 組專注模式至 Pixel 控制中心「模式」選單！")
            }.onFailure { err ->
                postMessage(err.message ?: "同步失敗，請先確認已開啟模式存取權")
            }
        }
    }

    fun saveSystemModeMapping(mapping: SystemModeMapping) {
        viewModelScope.launch {
            repo.upsertSystemModeMapping(mapping)
            postMessage("已儲存對應規則「${mapping.label}」")
        }
    }

    fun toggleSystemModeMapping(mapping: SystemModeMapping, enabled: Boolean) {
        viewModelScope.launch {
            repo.upsertSystemModeMapping(mapping.copy(enabled = enabled))
        }
    }

    fun deleteSystemModeMapping(mappingId: String) {
        viewModelScope.launch {
            repo.deleteSystemModeMapping(mappingId)
            postMessage("已刪除對應規則")
        }
    }

    fun setBackgroundMonitor(enabled: Boolean) {
        viewModelScope.launch {
            repo.setBackgroundMonitorEnabled(enabled)
            if (enabled) {
                AutomationMonitorService.start(appContext)
                postMessage("已啟動背景自動化即時監聽")
            } else {
                AutomationMonitorService.stop(appContext)
                postMessage("已停止背景自動化即時監聽")
            }
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repo.clearLogs()
            postMessage("已清除執行紀錄")
        }
    }

    // ── App 內一鍵下載更新 (GitHub Releases OTA) ──

    private fun checkUpdateSilentlyOnStartup() {
        viewModelScope.launch {
            AppUpdater.checkLatestRelease(appContext).onSuccess { info ->
                _otaState.value = _otaState.value.copy(releaseInfo = info)
            }
        }
    }

    fun openUpdateDialogAndCheck() {
        _otaState.value = _otaState.value.copy(
            dialogVisible = true,
            checking = true,
            errorMessage = null
        )
        viewModelScope.launch {
            val res = AppUpdater.checkLatestRelease(appContext)
            res.onSuccess { info ->
                _otaState.value = _otaState.value.copy(
                    checking = false,
                    releaseInfo = info,
                    errorMessage = null
                )
            }.onFailure { err ->
                _otaState.value = _otaState.value.copy(
                    checking = false,
                    errorMessage = err.message ?: "檢查更新失敗"
                )
            }
        }
    }

    fun dismissUpdateDialog() {
        if (_otaState.value.downloading) return
        _otaState.value = _otaState.value.copy(dialogVisible = false, errorMessage = null)
    }

    fun startOtaDownloadAndInstall() {
        val info = _otaState.value.releaseInfo ?: return
        if (_otaState.value.downloading) return

        _otaState.value = _otaState.value.copy(
            downloading = true,
            downloadPercent = 0,
            errorMessage = null
        )

        viewModelScope.launch {
            val res = AppUpdater.downloadUpdateApk(
                context = appContext,
                downloadUrl = info.apkDownloadUrl,
                onProgress = { pct ->
                    _otaState.value = _otaState.value.copy(downloadPercent = pct)
                }
            )

            res.onSuccess { apkFile ->
                _otaState.value = _otaState.value.copy(
                    downloading = false,
                    downloadPercent = 100,
                    downloadedApkPath = apkFile.absolutePath
                )
                installDownloadedApkNow()
            }.onFailure { err ->
                _otaState.value = _otaState.value.copy(
                    downloading = false,
                    errorMessage = err.message ?: "下載安裝檔失敗"
                )
            }
        }
    }

    fun installDownloadedApkNow() {
        val path = _otaState.value.downloadedApkPath ?: return
        val apkFile = java.io.File(path)
        if (!apkFile.exists()) {
            _otaState.value = _otaState.value.copy(errorMessage = "找不到已下載的 APK，請重新點擊下載")
            return
        }

        if (!AppUpdater.canRequestPackageInstalls(appContext)) {
            _otaState.value = _otaState.value.copy(awaitingInstallPermission = true)
            AppUpdater.openInstallUnknownAppsPermission(appContext)
            postMessage("請開啟「允許來自此來源的應用程式」，返回後將自動啟動安裝！")
            return
        }

        AppUpdater.launchPackageInstaller(appContext, apkFile)
            .onFailure { err ->
                _otaState.value = _otaState.value.copy(
                    errorMessage = "啟動系統安裝器失敗：${err.message}"
                )
            }
    }

    fun openGithubReleasePage() {
        AppUpdater.openReleasesInBrowser(appContext)
    }
}

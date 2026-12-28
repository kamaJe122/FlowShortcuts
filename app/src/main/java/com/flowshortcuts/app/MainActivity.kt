package com.flowshortcuts.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flowshortcuts.app.permission.AppPermissions
import com.flowshortcuts.app.ui.MainViewModel
import com.flowshortcuts.app.ui.OtaUiState
import com.flowshortcuts.app.ui.ShortcutRunDialogState
import com.flowshortcuts.app.ui.screens.AutomationsScreen
import com.flowshortcuts.app.ui.screens.FocusScreen
import com.flowshortcuts.app.ui.screens.SettingsAndLogsScreen
import com.flowshortcuts.app.ui.screens.ShortcutsScreen
import com.flowshortcuts.app.ui.theme.FlowShortcutsTheme
import java.util.Locale
import kotlinx.coroutines.launch

private enum class NavTab(val label: String, val icon: ImageVector) {
    FOCUS("專注桌布", Icons.Rounded.CenterFocusStrong),
    SHORTCUTS("我的捷徑", Icons.Rounded.Bolt),
    AUTOMATIONS("自動化", Icons.Rounded.AutoMode),
    SETTINGS("設定與權限", Icons.Rounded.Tune)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FlowShortcutsTheme {
                FlowShortcutsRoot()
            }
        }
    }

    /** 每一版第一次打開時，把還沒開的權限一次列出來 */
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            if (AppPermissions.due(this@MainActivity) > 0) AppPermissions.open(this@MainActivity)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FlowShortcutsRoot(viewModel: MainViewModel = viewModel()) {
    val state by viewModel.persistedState.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val runDialog by viewModel.runDialogState.collectAsStateWithLifecycle()
    val otaState by viewModel.otaState.collectAsStateWithLifecycle()
    val snackbarMsg by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var currentTabIdx by rememberSaveable { mutableIntStateOf(0) }
    val currentTab = NavTab.entries[currentTabIdx]

    // 從系統設定頁返回時自動重新整理權限燈號與接續 APK 安裝
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(snackbarMsg) {
        val msg = snackbarMsg
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    val hasNewerOta = otaState.releaseInfo?.hasNewerUpdate == true

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Flow 捷徑",
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "• ${currentTab.label}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    if (hasNewerOta) {
                        Button(
                            onClick = { viewModel.openUpdateDialogAndCheck() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF10B981)
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 10.dp)
                        ) {
                            Icon(
                                Icons.Rounded.SystemUpdateAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "有新版本 v${otaState.releaseInfo?.cleanVersion}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = { viewModel.openUpdateDialogAndCheck() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 10.dp)
                        ) {
                            Icon(
                                Icons.Rounded.SystemUpdateAlt,
                                contentDescription = "檢查與下載更新",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("下載更新", fontSize = 12.sp)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavTab.entries.forEachIndexed { idx, tab ->
                    NavigationBarItem(
                        selected = currentTabIdx == idx,
                        onClick = { currentTabIdx = idx },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                NavTab.FOCUS -> FocusScreen(
                    state = state,
                    permissions = permissions,
                    viewModel = viewModel
                )

                NavTab.SHORTCUTS -> ShortcutsScreen(
                    state = state,
                    installedApps = installedApps,
                    viewModel = viewModel
                )

                NavTab.AUTOMATIONS -> AutomationsScreen(
                    state = state,
                    viewModel = viewModel
                )

                NavTab.SETTINGS -> SettingsAndLogsScreen(
                    state = state,
                    permissions = permissions,
                    otaState = otaState,
                    viewModel = viewModel
                )
            }
        }
    }

    runDialog?.let { dlg ->
        ShortcutLiveExecutionDialog(
            state = dlg,
            onDismiss = { viewModel.dismissRunDialog() }
        )
    }

    if (otaState.dialogVisible) {
        OtaUpdateDialog(
            currentVersionLabel = viewModel.currentVersionLabel,
            otaState = otaState,
            onStartDownload = { viewModel.startOtaDownloadAndInstall() },
            onInstallDownloaded = { viewModel.installDownloadedApkNow() },
            onOpenBrowser = { viewModel.openGithubReleasePage() },
            onDismiss = { viewModel.dismissUpdateDialog() }
        )
    }
}

@Composable
private fun OtaUpdateDialog(
    currentVersionLabel: String,
    otaState: OtaUiState,
    onStartDownload: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onOpenBrowser: () -> Unit,
    onDismiss: () -> Unit
) {
    val info = otaState.releaseInfo

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "App 檢查與直接下載更新",
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "目前安裝版本：$currentVersionLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (otaState.checking) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在連線 GitHub 檢查最新版本...")
                    }
                } else if (info != null) {
                    val sizeMb = if (info.sizeBytes > 0) {
                        String.format(Locale.US, "%.1f MB", info.sizeBytes / (1024.0 * 1024.0))
                    } else {
                        "APK"
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (info.hasNewerUpdate) {
                            Color(0xFF10B981).copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = if (info.hasNewerUpdate) {
                                    "發現新版本：v${info.cleanVersion} ($sizeMb)"
                                } else {
                                    "目前已是最新版本：v${info.cleanVersion} ($sizeMb)"
                                },
                                fontWeight = FontWeight.Bold,
                                color = if (info.hasNewerUpdate) Color(0xFF10B981)
                                else MaterialTheme.colorScheme.onSurface
                            )
                            if (info.changelog.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Column(
                                    modifier = Modifier
                                        .heightIn(max = 180.dp)
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = info.changelog,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                if (otaState.downloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "正在下載最新 APK 安裝檔... ${otaState.downloadPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        LinearProgressIndicator(
                            progress = { (otaState.downloadPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (!otaState.errorMessage.isNullOrBlank()) {
                    Text(
                        text = otaState.errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                TextButton(
                    onClick = onOpenBrowser,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("改用瀏覽器開啟 GitHub Release 下載頁", fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            if (!otaState.downloadedApkPath.isNullOrBlank() && !otaState.downloading) {
                Button(onClick = onInstallDownloaded) {
                    Text("立即啟動安裝程式")
                }
            } else if (info != null) {
                Button(
                    onClick = onStartDownload,
                    enabled = !otaState.downloading && !otaState.checking
                ) {
                    Text(
                        when {
                            otaState.downloading -> "下載中 (${otaState.downloadPercent}%)"
                            info.hasNewerUpdate -> "直接下載並更新 APK"
                            else -> "重新下載並覆蓋安裝"
                        }
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !otaState.downloading
            ) {
                Text("關閉")
            }
        }
    )
}

@Composable
private fun ShortcutLiveExecutionDialog(
    state: ShortcutRunDialogState,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {
            if (!state.running) onDismiss()
        },
        title = {
            Text(
                text = if (state.running) "正在執行：${state.shortcutName}" else "執行結果：${state.shortcutName}",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.steps.forEach { step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (step.completed) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${step.stepIndex}/${step.totalSteps} ${step.actionTitle}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = step.outputMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (!state.running && state.finalSummary != null && state.isError) {
                    Text(
                        text = state.finalSummary,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                enabled = !state.running
            ) {
                Text(if (state.running) "執行中..." else "完成")
            }
        }
    )
}

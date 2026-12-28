package com.flowshortcuts.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowshortcuts.app.engine.PermissionHealth
import com.flowshortcuts.app.engine.PixelSystemModesBridge
import com.flowshortcuts.app.engine.SystemPermissionHelper
import com.flowshortcuts.app.model.AppPersistedState
import com.flowshortcuts.app.model.ExecutionLog
import com.flowshortcuts.app.model.FocusMode
import com.flowshortcuts.app.model.SystemModeMapping
import com.flowshortcuts.app.permission.AppPermissions
import com.flowshortcuts.app.ui.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import androidx.compose.material.icons.rounded.SystemUpdateAlt
import com.flowshortcuts.app.ui.OtaUiState

@Composable
fun SettingsAndLogsScreen(
    state: AppPersistedState,
    permissions: PermissionHealth,
    otaState: OtaUiState,
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    var editingMapping by remember { mutableStateOf<SystemModeMapping?>(null) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val embeddedCount = state.focusModes.count {
        !it.isBuiltInDefault && it.embedInSystemModes && !it.systemZenRuleId.isNullOrBlank()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 0. App 版本與一鍵直接下載更新卡 (GitHub Releases OTA)
        item {
            val hasNew = otaState.releaseInfo?.hasNewerUpdate == true
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (hasNew) {
                        Color(0xFF10B981).copy(alpha = 0.18f)
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    }
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.SystemUpdateAlt,
                            contentDescription = null,
                            tint = if (hasNew) Color(0xFF10B981) else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "App 線上直接下載更新",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "目前版本：${viewModel.currentVersionLabel}" +
                                    (otaState.releaseInfo?.let { " • 最新發佈：v${it.cleanVersion}" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.openUpdateDialogAndCheck() }
                        ) {
                            Icon(
                                Icons.Rounded.SystemUpdateAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (hasNew) "發現新版本！點此直接下載安裝" else "檢查並直接下載最新 APK")
                        }
                        OutlinedButton(
                            onClick = { viewModel.openGithubReleasePage() }
                        ) {
                            Text("GitHub 下載頁", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 1. Pixel 原生模式 & 數位健康 雙向即時同步中心
        item {
            Text(
                text = "Pixel 原生模式 ＆ 數位健康即時同步",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "將本 App 專注模式直接寫入 Pixel 系統控制中心「模式 (Modes)」清單，並 0 秒同步數位健康專注/就寢模式（滑掉 App 也能自動換桌布）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 嵌入 Pixel 系統「模式 (Modes)」控制卡
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.PhonelinkSetup,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "嵌入 Pixel 系統「模式 (Modes)」選單",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (permissions.dndGranted) {
                                    "目前狀態：已同步嵌入 $embeddedCount 組專注模式至 Pixel 系統選單"
                                } else {
                                    "請先開啟下方「1. 模式 / 勿擾控制權限」，即可自動寫入 Pixel 系統模式清單"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.embedModesInAndroidSystem,
                            onCheckedChange = { viewModel.setEmbedModesInSystem(it) }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { viewModel.syncModesToPixelSystemNow() }
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("立即重新同步至系統", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { PixelSystemModesBridge.openPixelSystemModesSettings(context) }
                        ) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("打開 Pixel 系統模式設定", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 雙向系統勿擾同步開關 + 預設對應專注桌布選擇器
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Pixel「⊖ 零打擾」按鈕雙向同步", fontWeight = FontWeight.Bold)
                            Text(
                                text = "直接點擊 Pixel 控制中心最上方的原生「零打擾」按鈕時，自動套用下方勾選的專注桌布（預設為「零打擾」專屬桌布）；關閉零打擾時自動還原日常桌布",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.syncWithSystemDnd,
                            onCheckedChange = { viewModel.setSyncSystemDnd(it) }
                        )
                    }

                    if (state.syncWithSystemDnd) {
                        Text(
                            text = "點開 Pixel「零打擾」時要套用哪一組桌布：",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            state.focusModes.filterNot { it.isBuiltInDefault }.forEach { m ->
                                FilterChip(
                                    selected = state.systemDndFallbackFocusModeId == m.id,
                                    onClick = { viewModel.setSystemDndFallbackMode(m.id) },
                                    label = { Text(m.name) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Google 數位健康 & 系統模式 ↔ 桌布對應表
        item {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "數位健康 / 通知關鍵字 ↔ 桌布對應表",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "當開啟「數位健康專注模式 / 就寢模式」等會發送狀態通知的模式時，自動依名稱與關鍵字切換對應桌布",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = {
                        editingMapping = SystemModeMapping(
                            label = "",
                            keywordsCsv = "",
                            packageFilterCsv = "",
                            targetFocusModeId = state.focusModes.firstOrNull { !it.isBuiltInDefault }?.id ?: "work"
                        )
                    }
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新增對應")
                }
            }
        }

        items(state.systemModeMappings, key = { it.id }) { mapping ->
            val targetName = state.focusModes.firstOrNull { it.id == mapping.targetFocusModeId }?.name
                ?: mapping.targetFocusModeId
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { editingMapping = mapping }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mapping.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = "偵測關鍵字：${mapping.keywordsCsv}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "→ 自動切換至「$targetName」桌布" +
                                if (mapping.revertOnEnd) "（關閉時還原日常）" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    IconButton(onClick = { viewModel.deleteSystemModeMapping(mapping.id) }) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "刪除",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = mapping.enabled,
                        onCheckedChange = { viewModel.toggleSystemModeMapping(mapping, it) }
                    )
                }
            }
        }

        if (state.recentSystemSignals.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "最近捕捉到的 Pixel 系統模式訊號：",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        state.recentSystemSignals.take(5).forEach { sig ->
                            Text(
                                text = "• $sig",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item { GoogleMapsCard() }

        // 2. 系統權限檢查清單
        item {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "系統授權檢查清單",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        item {
            PermissionCheckRow(
                title = "1. 模式 / 勿擾存取權限 (嵌入 Pixel 模式必備)",
                description = "允許把 App 專注模式寫入 Pixel 控制中心「模式」清單，並雙向同步勿擾狀態",
                granted = permissions.dndGranted,
                onAction = { SystemPermissionHelper.openDndPolicySettings(context) }
            )
        }
        item {
            PermissionCheckRow(
                title = "2. 通知存取權 (同步 Google 數位健康專注/就寢模式)",
                description = "由 Android 系統底層 24 小時常駐喚醒，滑掉 App 仍能 0 秒捕捉數位健康專注模式換桌布。\n💡 Pixel 小提示：若 APK 安裝後開關顯示反灰，請先點『系統設定 → 應用程式 → Flow 捷徑 → 右上角 ⋮ → 允許受限制的設定』即可開啟！",
                granted = permissions.notificationListenerGranted,
                onAction = { SystemPermissionHelper.openNotificationListenerSettings(context) }
            )
        }
        item {
            PermissionCheckRow(
                title = "3. 精準鬧鐘排程權限 (Exact Alarms)",
                description = "確保您設定的「09:00 上班 / 23:00 睡眠」在待機休眠下也能一秒不差換桌布",
                granted = permissions.exactAlarmGranted,
                onAction = { SystemPermissionHelper.openExactAlarmSettings(context) }
            )
        }
        item {
            PermissionCheckRow(
                title = "4. 系統通知權限 (Notifications)",
                description = "用於顯示捷徑通知積木，以及狀態列一鍵「結束專注」按鈕",
                granted = permissions.notificationsGranted,
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        SystemPermissionHelper.openAppDetails(context)
                    }
                }
            )
        }
        item {
            PermissionCheckRow(
                title = "5. 忽略電池省電限制 (建議開啟)",
                description = "防止系統於夜間休眠時延遲背景桌布渲染",
                granted = permissions.batteryUnrestricted,
                onAction = { SystemPermissionHelper.openIgnoreBatteryOptimizations(context) }
            )
        }
        item {
            val locPermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) {
                viewModel.refreshPermissions()
            }
            val bgLocLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) {
                viewModel.refreshPermissions()
            }

            PermissionCheckRow(
                title = "6. 即時定位與背景地點排程權限 (Location)",
                description = if (permissions.foregroundLocationGranted && !permissions.backgroundLocationGranted) {
                    "已取得基本定位！點右方按鈕可進一步開啟「一律允許」，讓手機放在口袋移動時也能自動進出地點換桌布"
                } else {
                    "供「即時定位確認模式」與「抵達/離開指定地點（如學校、公司）自動切換專注桌布」使用"
                },
                granted = permissions.foregroundLocationGranted && permissions.backgroundLocationGranted,
                onAction = {
                    if (!permissions.foregroundLocationGranted) {
                        locPermLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        bgLocLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    } else {
                        SystemPermissionHelper.openAppDetails(context)
                    }
                }
            )
        }
        item {
            PermissionCheckRow(
                title = "7. 修改系統設定權限 (選用)",
                description = "供捷徑中的「調整螢幕亮度」動作積木使用",
                granted = permissions.writeSettingsGranted,
                onAction = { SystemPermissionHelper.openWriteSettings(context) }
            )
        }
        item {
            OutlinedButton(onClick = { AppPermissions.open(context) }, modifier = Modifier.fillMaxWidth()) {
                Text("查看全部權限（每次更新後會自動檢查）")
            }
        }

        // 3. 執行紀錄標題
        item {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "自動切換與捷徑執行紀錄 (${state.logs.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (state.logs.isNotEmpty()) {
                    TextButton(onClick = { viewModel.clearLogs() }) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("清空")
                    }
                }
            }
        }

        if (state.logs.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Text(
                        text = "尚無執行紀錄。試著從 Pixel 控制中心開啟「模式 / 數位健康專注模式」或於 App 切換專注，即時同步紀錄會顯示於此！",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(state.logs, key = { it.id }) { log ->
                ExecutionLogRow(log)
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    editingMapping?.let { target ->
        SystemModeMappingDialog(
            initial = target,
            focusModes = state.focusModes.filterNot { it.isBuiltInDefault },
            onDismiss = { editingMapping = null },
            onSave = { updated ->
                viewModel.saveSystemModeMapping(updated)
                editingMapping = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SystemModeMappingDialog(
    initial: SystemModeMapping,
    focusModes: List<FocusMode>,
    onDismiss: () -> Unit,
    onSave: (SystemModeMapping) -> Unit
) {
    var label by remember { mutableStateOf(initial.label) }
    var keywordsCsv by remember { mutableStateOf(initial.keywordsCsv) }
    var targetFocusId by remember { mutableStateOf(initial.targetFocusModeId) }
    var revertOnEnd by remember { mutableStateOf(initial.revertOnEnd) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("編輯手機內建模式對應規則", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("規則名稱") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = keywordsCsv,
                    onValueChange = { keywordsCsv = it },
                    label = { Text("偵測關鍵字（以逗號分隔，如：專注模式,Focus mode）") },
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider()
                Text("對應套用的 App 專注模式與桌布：", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    focusModes.forEach { m ->
                        FilterChip(
                            selected = targetFocusId == m.id,
                            onClick = { targetFocusId = m.id },
                            label = { Text(m.name) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("手機模式結束時自動還原日常桌布", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = revertOnEnd, onCheckedChange = { revertOnEnd = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanLabel = label.trim().ifBlank {
                        focusModes.firstOrNull { it.id == targetFocusId }?.name ?: "自訂模式對應"
                    }
                    val targetName = focusModes.firstOrNull { it.id == targetFocusId }?.name.orEmpty()
                    val cleanKw = keywordsCsv.trim().ifBlank {
                        listOf(cleanLabel, targetName).filter { it.isNotBlank() }.distinct().joinToString(",")
                    }
                    onSave(
                        initial.copy(
                            label = cleanLabel,
                            keywordsCsv = cleanKw,
                            targetFocusModeId = targetFocusId,
                            revertOnEnd = revertOnEnd,
                            enabled = true
                        )
                    )
                }
            ) {
                Text("儲存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun PermissionCheckRow(
    title: String,
    description: String,
    granted: Boolean,
    onAction: () -> Unit
) {
    val okColor = Color(0xFF10B981)
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = if (granted) okColor else Color(0xFFF59E0B),
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            if (granted) {
                Surface(
                    color = okColor.copy(alpha = 0.16f),
                    shape = CircleShape
                ) {
                    Text(
                        text = "已就緒",
                        color = okColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            } else {
                FilledTonalButton(onClick = onAction) {
                    Text("前往開啟")
                }
            }
        }
    }
}

@Composable
private fun ExecutionLogRow(log: ExecutionLog) {
    val timeStr = SimpleDateFormat("MM/dd HH:mm:ss", Locale.getDefault())
        .format(Date(log.timestampMillis))
    val badgeColor = if (log.success) Color(0xFF10B981) else MaterialTheme.colorScheme.error

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(badgeColor, CircleShape)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = log.source,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = timeStr,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(log.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = log.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

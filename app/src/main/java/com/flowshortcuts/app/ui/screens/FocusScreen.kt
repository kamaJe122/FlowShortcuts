package com.flowshortcuts.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flowshortcuts.app.engine.LocationScheduleEngine
import com.flowshortcuts.app.engine.PermissionHealth
import com.flowshortcuts.app.engine.PlaceCandidate
import com.flowshortcuts.app.engine.ScheduleCoordinator
import com.flowshortcuts.app.engine.SystemPermissionHelper
import com.flowshortcuts.app.engine.WallpaperController
import com.flowshortcuts.app.model.AppPersistedState
import com.flowshortcuts.app.model.DndFilterMode
import com.flowshortcuts.app.model.FocusMode
import com.flowshortcuts.app.model.FocusSchedule
import com.flowshortcuts.app.model.PresetWallpaperTheme
import com.flowshortcuts.app.model.ScheduleTriggerMode
import com.flowshortcuts.app.model.Shortcut
import com.flowshortcuts.app.model.WallpaperTarget
import com.flowshortcuts.app.ui.MainViewModel
import com.flowshortcuts.app.ui.theme.AccentSwatches
import com.flowshortcuts.app.ui.theme.SelectableIconNames
import com.flowshortcuts.app.ui.theme.WallpaperThumbnail
import com.flowshortcuts.app.ui.theme.iconByName
import com.flowshortcuts.app.ui.theme.toComposeColor
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusScreen(
    state: AppPersistedState,
    permissions: PermissionHealth,
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    var editingMode by remember { mutableStateOf<FocusMode?>(null) }
    var editingSchedule by remember { mutableStateOf<FocusSchedule?>(null) }
    val locating by viewModel.locatingInProgress.collectAsStateWithLifecycle()

    val quickLocatePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grantedMap ->
        viewModel.refreshPermissions()
        if (grantedMap.values.any { it }) {
            viewModel.checkLocationAndConfirmModeNow()
        }
    }

    val activeMode = state.focusModes.firstOrNull { it.id == state.activeFocusModeId }
        ?: state.focusModes.first()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. 權限快速提示橫幅（在尚未授權 Pixel 模式嵌入、數位健康即時監聽或精準鬧鐘時顯示）
        if (!permissions.dndGranted || !permissions.notificationListenerGranted || !permissions.exactAlarmGranted) {
            item {
                PermissionQuickBanner(
                    dndGranted = permissions.dndGranted,
                    listenerGranted = permissions.notificationListenerGranted,
                    exactAlarmGranted = permissions.exactAlarmGranted,
                    onGrantDnd = { SystemPermissionHelper.openDndPolicySettings(context) },
                    onGrantListener = { SystemPermissionHelper.openNotificationListenerSettings(context) },
                    onGrantExactAlarm = { SystemPermissionHelper.openExactAlarmSettings(context) }
                )
            }
        }

        // 2. 目前啟用中的專注模式與雙畫面桌布即時預覽卡
        item {
            ActiveFocusHeroCard(
                activeMode = activeMode,
                nextScheduleHint = ScheduleCoordinator.describeNextTransitionSummary(state.schedules),
                onRestoreDefault = { viewModel.activateFocusModeNow("default") },
                onEditActive = { editingMode = activeMode }
            )
        }

        // 3. 專注模式清單標題 + 新增按鈕
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "專注模式與專屬桌布",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "點擊卡片立即切換桌布與勿擾；點選「編輯」綁定相簿圖片",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = {
                        editingMode = FocusMode(
                            name = "自訂專注",
                            subtitle = "專屬桌布與通知過濾",
                            iconName = "AutoAwesome",
                            colorHex = 0xFF0EA5E9
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新增模式")
                }
            }
        }

        // 4. 專注模式卡片列表
        items(state.focusModes, key = { it.id }) { mode ->
            FocusModeRowCard(
                mode = mode,
                isActive = mode.id == activeMode.id,
                onActivate = { viewModel.activateFocusModeNow(mode.id) },
                onEdit = { editingMode = mode },
                onPin = { viewModel.pinFocusMode(mode) }
            )
        }

        // 5. 專注排程標題 + 即時定位確認模式 + 新增排程按鈕
        item {
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column {
                    Text(
                        text = "自動切換排程（時間 ＆ 即時定位）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "支援設定「時間區間」、「GPS 地點圍欄」或「時間＋定位雙重確認」，進出範圍自動換模式與桌布",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            if (permissions.foregroundLocationGranted) {
                                viewModel.checkLocationAndConfirmModeNow()
                            } else {
                                quickLocatePermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        },
                        enabled = !locating,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        if (locating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Rounded.MyLocation,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(if (locating) "正在即時定位..." else "即時定位確認模式", fontSize = 13.sp)
                    }

                    Button(
                        onClick = {
                            editingSchedule = FocusSchedule(
                                name = "新定位 / 時間排程",
                                focusModeId = state.focusModes.firstOrNull {
                                    !it.isBuiltInDefault && !it.isBuiltInPixelDnd
                                }?.id ?: "work",
                                triggerMode = ScheduleTriggerMode.LOCATION_ONLY,
                                radiusMeters = 250,
                                startHour = 8,
                                startMinute = 0,
                                endHour = 17,
                                endMinute = 30,
                                daysOfWeek = setOf(1, 2, 3, 4, 5),
                                enabled = true
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新增排程", fontSize = 13.sp)
                    }
                }

                if (!state.lastKnownLocationLabel.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "最近確認定位：${state.lastKnownLocationLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 6. 排程卡片列表
        items(state.schedules, key = { it.id }) { schedule ->
            val linkedMode = state.focusModes.firstOrNull { it.id == schedule.focusModeId }
            ScheduleItemCard(
                schedule = schedule,
                linkedMode = linkedMode,
                lastKnownLat = state.lastKnownLat,
                lastKnownLon = state.lastKnownLon,
                onToggle = { enabled -> viewModel.toggleSchedule(schedule, enabled) },
                onEdit = { editingSchedule = schedule },
                onDelete = { viewModel.deleteSchedule(schedule.id) }
            )
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    // 專注模式編輯 BottomSheet
    editingMode?.let { target ->
        FocusModeEditorSheet(
            initialMode = target,
            shortcuts = state.shortcuts,
            viewModel = viewModel,
            onDismiss = { editingMode = null },
            onSave = { updated ->
                viewModel.saveFocusMode(updated)
                editingMode = null
            },
            onDelete = {
                viewModel.deleteFocusMode(target.id)
                editingMode = null
            }
        )
    }

    // 排程編輯 BottomSheet (支援時間、即時定位、時間+定位)
    editingSchedule?.let { sched ->
        ScheduleEditorSheet(
            initialSchedule = sched,
            focusModes = state.focusModes.filterNot { it.isBuiltInDefault },
            permissions = permissions,
            locating = locating,
            viewModel = viewModel,
            onDismiss = { editingSchedule = null },
            onSave = { updated ->
                viewModel.saveSchedule(updated)
                editingSchedule = null
            },
            onDelete = {
                viewModel.deleteSchedule(sched.id)
                editingSchedule = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PermissionQuickBanner(
    dndGranted: Boolean,
    listenerGranted: Boolean,
    exactAlarmGranted: Boolean,
    onGrantDnd: () -> Unit,
    onGrantListener: () -> Unit,
    onGrantExactAlarm: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
        ),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "開啟 Pixel 原生模式 & 數位健康 0 秒雙向同步",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = "• 授權「模式/勿擾控制」即可自動把專注模式嵌入 Pixel 控制中心「模式」選單！\n• 授權「通知存取」即可在滑掉 App 時仍 0 秒捕捉 Google 數位健康專注/就寢模式自動換桌布：",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!dndGranted) {
                    FilledTonalButton(onClick = onGrantDnd) {
                        Text("1. 授權嵌入 Pixel 模式")
                    }
                }
                if (!listenerGranted) {
                    FilledTonalButton(onClick = onGrantListener) {
                        Text("2. 開啟數位健康即時同步")
                    }
                }
                if (!exactAlarmGranted) {
                    FilledTonalButton(onClick = onGrantExactAlarm) {
                        Text("3. 授權精準排程")
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveFocusHeroCard(
    activeMode: FocusMode,
    nextScheduleHint: String,
    onRestoreDefault: () -> Unit,
    onEditActive: () -> Unit
) {
    val accent = activeMode.colorHex.toComposeColor()
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.28f),
                        MaterialTheme.colorScheme.surfaceVariant
                    )
                ),
                shape = RoundedCornerShape(24.dp)
            )
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    color = accent.copy(alpha = 0.22f),
                    shape = CircleShape
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = iconByName(activeMode.iconName),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (activeMode.isBuiltInDefault) "目前為日常狀態" else "專注模式啟用中",
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Text(
                    text = activeMode.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${activeMode.dndMode.label} • ${activeMode.wallpaperTarget.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Schedule,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = nextScheduleHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!activeMode.isBuiltInDefault) {
                        Button(
                            onClick = onRestoreDefault,
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("結束專注 (還原日常桌布)", fontSize = 12.sp)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onEditActive,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("設定日常預設桌布", fontSize = 12.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            // 迷你雙手機預覽（鎖定畫面 + 主畫面）
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniPhoneFrame(
                    label = "鎖屏",
                    uri = if (activeMode.wallpaperTarget == WallpaperTarget.SEPARATE ||
                        activeMode.wallpaperTarget == WallpaperTarget.LOCK_ONLY
                    ) activeMode.lockWallpaperUri else activeMode.homeWallpaperUri
                )
                MiniPhoneFrame(
                    label = "主屏",
                    uri = activeMode.homeWallpaperUri
                )
            }
        }
    }
}

@Composable
private fun MiniPhoneFrame(label: String, uri: String?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .width(48.dp)
                .height(92.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
        ) {
            WallpaperThumbnail(uri = uri, modifier = Modifier.fillMaxSize())
            if (label == "鎖屏") {
                Text(
                    text = "09:41",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp)
    }
}

@Composable
private fun FocusModeRowCard(
    mode: FocusMode,
    isActive: Boolean,
    onActivate: () -> Unit,
    onEdit: () -> Unit,
    onPin: () -> Unit
) {
    val accent = mode.colorHex.toComposeColor()
    Card(
        shape = RoundedCornerShape(20.dp),
        border = if (isActive) BorderStroke(2.dp, accent) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) {
                accent.copy(alpha = 0.14f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onActivate() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 桌布縮圖與模式圖示疊合
            Box(
                modifier = Modifier
                    .width(52.dp)
                    .height(74.dp)
                    .clip(RoundedCornerShape(12.dp))
            ) {
                WallpaperThumbnail(uri = mode.homeWallpaperUri, modifier = Modifier.fillMaxSize())
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .size(24.dp)
                        .background(accent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = iconByName(mode.iconName),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = mode.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (isActive) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = "啟用中",
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (mode.subtitle.isNotBlank()) {
                    Text(
                        text = mode.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append(WallpaperController.describeSource(mode.homeWallpaperUri))
                        append(" • ")
                        append(mode.dndMode.label)
                        if (mode.isBuiltInPixelDnd) {
                            append(" • 連動 Pixel「⊖ 零打擾」")
                        } else if (!mode.isBuiltInDefault && !mode.systemZenRuleId.isNullOrBlank()) {
                            append(" • 已嵌入 Pixel 模式")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = accent
                )
            }

            IconButton(onClick = onPin) {
                Icon(
                    Icons.Rounded.PushPin,
                    contentDescription = "釘選至主畫面",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onEdit) {
                Icon(
                    Icons.Rounded.Edit,
                    contentDescription = "編輯桌布與設定",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun ScheduleItemCard(
    schedule: FocusSchedule,
    linkedMode: FocusMode?,
    lastKnownLat: Double?,
    lastKnownLon: Double?,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = (linkedMode?.colorHex ?: 0xFF6366F1L).toComposeColor()
    val startStr = String.format(Locale.US, "%02d:%02d", schedule.startHour, schedule.startMinute)
    val endStr = String.format(Locale.US, "%02d:%02d", schedule.endHour, schedule.endMinute)
    val isOvernight = (schedule.startHour * 60 + schedule.startMinute) >=
        (schedule.endHour * 60 + schedule.endMinute)

    val liveDistanceMeters: Float? = if (
        schedule.usesLocation &&
        schedule.latitude != null &&
        schedule.longitude != null &&
        lastKnownLat != null &&
        lastKnownLon != null
    ) {
        LocationScheduleEngine.distanceMetersBetween(
            lastKnownLat,
            lastKnownLon,
            schedule.latitude,
            schedule.longitude
        )
    } else {
        null
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEdit() }
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = accent.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = linkedMode?.name ?: "專注模式",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = schedule.triggerMode.shortTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = schedule.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (schedule.usesLocation) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (schedule.hasValidCoordinates) {
                                    "${schedule.locationName.ifBlank { "自訂定位點" }}（半徑 ${schedule.radiusMeters}m）"
                                } else {
                                    "尚未設定座標（點此設定地點）"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (liveDistanceMeters != null) {
                            val inside = liveDistanceMeters <= schedule.radiusMeters
                            val distText = if (liveDistanceMeters >= 1000f) {
                                String.format(Locale.US, "%.1f 公里", liveDistanceMeters / 1000f)
                            } else {
                                "${liveDistanceMeters.toInt()} 公尺"
                            }
                            Text(
                                text = if (inside) {
                                    "🟢 目前位於範圍內（距離 $distText）"
                                } else {
                                    "⚪ 目前在範圍外（距離 $distText）"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (inside) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (inside) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }

                    if (schedule.usesTime) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = "$startStr  →  $endStr",
                                style = if (schedule.usesLocation) {
                                    MaterialTheme.typography.titleMedium
                                } else {
                                    MaterialTheme.typography.headlineSmall
                                },
                                fontWeight = FontWeight.ExtraBold
                            )
                            if (isOvernight) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "跨午夜至隔日",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.padding(bottom = 2.dp)
                                )
                            }
                        }
                    }
                }

                Switch(
                    checked = schedule.enabled,
                    onCheckedChange = onToggle
                )
            }

            // 星期列 (若含時間條件) + 刪除按鈕
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (schedule.usesTime) {
                    val dayLabels = listOf(1 to "一", 2 to "二", 3 to "三", 4 to "四", 5 to "五", 6 to "六", 7 to "日")
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        dayLabels.forEach { (dayNum, text) ->
                            val selected = dayNum in schedule.daysOfWeek
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .background(
                                        if (selected) accent else MaterialTheme.colorScheme.surfaceVariant,
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = text,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = if (schedule.revertToDefaultOnEnd) "離開範圍自動還原日常" else "僅進入範圍時切換",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "刪除排程",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FocusModeEditorSheet(
    initialMode: FocusMode,
    shortcuts: List<Shortcut>,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onSave: (FocusMode) -> Unit,
    onDelete: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by remember { mutableStateOf(initialMode.name) }
    var subtitle by remember { mutableStateOf(initialMode.subtitle) }
    var iconName by remember { mutableStateOf(initialMode.iconName) }
    var colorHex by remember { mutableLongStateOf(initialMode.colorHex) }
    var dndMode by remember { mutableStateOf(initialMode.dndMode) }
    var wallpaperTarget by remember { mutableStateOf(initialMode.wallpaperTarget) }
    var homeUri by remember { mutableStateOf(initialMode.homeWallpaperUri) }
    var lockUri by remember { mutableStateOf(initialMode.lockWallpaperUri) }

    var enableAutoVolume by remember { mutableStateOf(initialMode.autoVolumePercent != null) }
    var autoVolumeSlider by remember { mutableFloatStateOf((initialMode.autoVolumePercent ?: 30).toFloat()) }
    var onEnterShortcutId by remember { mutableStateOf(initialMode.onEnterShortcutId) }
    var onExitShortcutId by remember { mutableStateOf(initialMode.onExitShortcutId) }
    var embedInSystemModes by remember { mutableStateOf(initialMode.embedInSystemModes) }
    var pixelGrayscale by remember { mutableStateOf(initialMode.pixelGrayscale) }
    var pixelDimWallpaper by remember { mutableStateOf(initialMode.pixelDimWallpaper) }
    var pixelDarkTheme by remember { mutableStateOf(initialMode.pixelDarkTheme) }

    // 相簿挑選器：主畫面桌布
    val homeGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { pickedUri ->
        if (pickedUri != null) {
            scope.launch {
                val savedPath = viewModel.importWallpaperFromGallery(pickedUri, "focus_home")
                if (savedPath != null) {
                    homeUri = savedPath
                    if (wallpaperTarget == WallpaperTarget.BOTH) {
                        lockUri = savedPath
                    }
                }
            }
        }
    }

    // 相簿挑選器：鎖定畫面桌布
    val lockGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { pickedUri ->
        if (pickedUri != null) {
            scope.launch {
                val savedPath = viewModel.importWallpaperFromGallery(pickedUri, "focus_lock")
                if (savedPath != null) {
                    lockUri = savedPath
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = when {
                    initialMode.isBuiltInDefault -> "設定日常預設桌布與狀態"
                    initialMode.isBuiltInPixelDnd -> "設定 Pixel「⊖ 零打擾」專屬桌布"
                    else -> "編輯專注模式與桌布"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("專注模式名稱") },
                enabled = !initialMode.isBuiltInDefault && !initialMode.isBuiltInPixelDnd,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = subtitle,
                onValueChange = { subtitle = it },
                label = { Text("簡短描述（選填）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // 代表顏色與圖示
            Text("代表色與圖示", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AccentSwatches.forEach { swatch ->
                    val selected = colorHex == swatch
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(swatch.toComposeColor())
                            .border(
                                width = if (selected) 3.dp else 0.dp,
                                color = if (selected) Color.White else Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { colorHex = swatch }
                    )
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SelectableIconNames.forEach { (id, label) ->
                    FilterChip(
                        selected = iconName == id,
                        onClick = { iconName = id },
                        label = { Text(label) },
                        leadingIcon = {
                            Icon(iconByName(id), contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
            }

            // 桌布綁定區塊
            Text("專屬桌布設定", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                WallpaperTarget.entries.forEach { target ->
                    FilterChip(
                        selected = wallpaperTarget == target,
                        onClick = { wallpaperTarget = target },
                        label = { Text(target.label) }
                    )
                }
            }

            if (wallpaperTarget != WallpaperTarget.NONE) {
                val showHomeSlot = wallpaperTarget != WallpaperTarget.LOCK_ONLY
                val showLockSlot = wallpaperTarget == WallpaperTarget.SEPARATE ||
                    wallpaperTarget == WallpaperTarget.LOCK_ONLY

                if (showHomeSlot) {
                    WallpaperSlotSelector(
                        slotTitle = if (wallpaperTarget == WallpaperTarget.BOTH) {
                            "主畫面 + 鎖定畫面桌布"
                        } else {
                            "主畫面桌布 (Home Screen)"
                        },
                        currentUri = homeUri,
                        onPickFromGallery = { homeGalleryLauncher.launch("image/*") },
                        onSelectPreset = { presetId ->
                            homeUri = presetId
                            if (wallpaperTarget == WallpaperTarget.BOTH) lockUri = presetId
                        }
                    )
                }

                if (showLockSlot) {
                    WallpaperSlotSelector(
                        slotTitle = "鎖定畫面桌布 (Lock Screen)",
                        currentUri = lockUri,
                        onPickFromGallery = { lockGalleryLauncher.launch("image/*") },
                        onSelectPreset = { presetId -> lockUri = presetId }
                    )
                }
            }

            // 勿擾通知過濾
            Text("系統勿擾連動", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DndFilterMode.entries.forEach { dnd ->
                    FilterChip(
                        selected = dndMode == dnd,
                        onClick = { dndMode = dnd },
                        label = { Text(dnd.label) }
                    )
                }
            }

            // Pixel 原生「模式 (Modes)」嵌入與 Android 15 視覺護眼連動
            if (initialMode.isBuiltInPixelDnd) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    )
                ) {
                    Text(
                        text = "✅ 此模式已直接綁定 Pixel 控制中心最上方的原生「⊖ 零打擾」按鈕！\n在上方選好相簿照片或主題桌布並按儲存後，從 Pixel 控制中心開關「零打擾」就會 0 秒自動切換此桌布（關閉時自動還原日常預設桌布）。",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else if (!initialMode.isBuiltInDefault) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "嵌入 Pixel 控制中心「模式」選單",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "直接在 Pixel 原廠下拉選單點開此模式，App 即 0 秒自動換上專屬桌布",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = embedInSystemModes,
                                onCheckedChange = { embedInSystemModes = it }
                            )
                        }
                        if (embedInSystemModes) {
                            Text(
                                text = "Pixel (Android 15+) 系統視覺效果連動：",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = pixelGrayscale,
                                    onClick = { pixelGrayscale = !pixelGrayscale },
                                    label = { Text("黑白灰階螢幕") }
                                )
                                FilterChip(
                                    selected = pixelDimWallpaper,
                                    onClick = { pixelDimWallpaper = !pixelDimWallpaper },
                                    label = { Text("系統桌布微調壓暗") }
                                )
                                FilterChip(
                                    selected = pixelDarkTheme,
                                    onClick = { pixelDarkTheme = !pixelDarkTheme },
                                    label = { Text("自動深色主題") }
                                )
                            }
                        }
                    }
                }
            }

            // 自動音量調整
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("進入此模式時自動調整媒體音量", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = enableAutoVolume, onCheckedChange = { enableAutoVolume = it })
            }
            if (enableAutoVolume) {
                Text("目標音量：${autoVolumeSlider.toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = autoVolumeSlider,
                    onValueChange = { autoVolumeSlider = it },
                    valueRange = 0f..100f
                )
            }

            // 綁定進出場自動執行捷徑
            ShortcutLinkDropdown(
                label = "啟動此專注時自動執行捷徑（選填）",
                selectedShortcutId = onEnterShortcutId,
                shortcuts = shortcuts,
                onSelected = { onEnterShortcutId = it }
            )
            ShortcutLinkDropdown(
                label = "離開此專注時自動執行捷徑（選填）",
                selectedShortcutId = onExitShortcutId,
                shortcuts = shortcuts,
                onSelected = { onExitShortcutId = it }
            )

            // 儲存與刪除按鈕
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!initialMode.isBuiltInDefault && !initialMode.isBuiltInPixelDnd) {
                    OutlinedButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("刪除")
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(
                    onClick = {
                        onSave(
                            initialMode.copy(
                                name = name.trim().ifBlank { "自訂專注" },
                                subtitle = subtitle.trim(),
                                iconName = iconName,
                                colorHex = colorHex,
                                dndMode = dndMode,
                                wallpaperTarget = wallpaperTarget,
                                homeWallpaperUri = homeUri,
                                lockWallpaperUri = if (wallpaperTarget == WallpaperTarget.BOTH) homeUri else lockUri,
                                autoVolumePercent = if (enableAutoVolume) autoVolumeSlider.toInt() else null,
                                onEnterShortcutId = onEnterShortcutId,
                                onExitShortcutId = onExitShortcutId,
                                embedInSystemModes = if (initialMode.isBuiltInPixelDnd) false else embedInSystemModes,
                                pixelGrayscale = pixelGrayscale,
                                pixelDimWallpaper = pixelDimWallpaper,
                                pixelDarkTheme = pixelDarkTheme
                            )
                        )
                    }
                ) {
                    Text("儲存設定")
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
fun WallpaperSlotSelector(
    slotTitle: String,
    currentUri: String?,
    onPickFromGallery: () -> Unit,
    onSelectPreset: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(slotTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = WallpaperController.describeSource(currentUri),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(onClick = onPickFromGallery) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("從相簿挑選")
                }
            }

            Text(
                text = "或點選內建高解析美學桌布：",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PresetWallpaperTheme.entries.forEach { preset ->
                    val isSelected = currentUri == preset.id
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(74.dp)
                            .clickable { onSelectPreset(preset.id) }
                    ) {
                        Box(
                            modifier = Modifier
                                .width(70.dp)
                                .height(110.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else Color.White.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                        ) {
                            WallpaperThumbnail(uri = preset.id, modifier = Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = preset.title,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShortcutLinkDropdown(
    label: String,
    selectedShortcutId: String?,
    shortcuts: List<Shortcut>,
    onSelected: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedTitle = shortcuts.firstOrNull { it.id == selectedShortcutId }?.name ?: "無（不額外執行捷徑）"

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = selectedTitle,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("無（不額外執行捷徑）") },
                onClick = {
                    onSelected(null)
                    expanded = false
                }
            )
            shortcuts.forEach { sc ->
                DropdownMenuItem(
                    text = { Text(sc.name) },
                    onClick = {
                        onSelected(sc.id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEditorSheet(
    initialSchedule: FocusSchedule,
    focusModes: List<FocusMode>,
    permissions: PermissionHealth,
    locating: Boolean,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onSave: (FocusSchedule) -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf(initialSchedule.name) }
    var focusModeId by remember { mutableStateOf(initialSchedule.focusModeId) }
    var triggerMode by remember { mutableStateOf(initialSchedule.triggerMode) }

    var startHour by remember { mutableIntStateOf(initialSchedule.startHour) }
    var startMinute by remember { mutableIntStateOf(initialSchedule.startMinute) }
    var endHour by remember { mutableIntStateOf(initialSchedule.endHour) }
    var endMinute by remember { mutableIntStateOf(initialSchedule.endMinute) }
    var daysOfWeek by remember { mutableStateOf(initialSchedule.daysOfWeek) }

    var locationName by remember { mutableStateOf(initialSchedule.locationName) }
    var latitudeText by remember { mutableStateOf(initialSchedule.latitude?.toString().orEmpty()) }
    var longitudeText by remember { mutableStateOf(initialSchedule.longitude?.toString().orEmpty()) }
    var radiusSlider by remember { mutableFloatStateOf(initialSchedule.radiusMeters.toFloat()) }

    var searchQuery by remember { mutableStateOf(initialSchedule.locationName) }
    var searchResults by remember { mutableStateOf<List<PlaceCandidate>>(emptyList()) }

    var revertToDefault by remember { mutableStateOf(initialSchedule.revertToDefaultOnEnd) }

    var pickingStartTime by remember { mutableStateOf(false) }
    var pickingEndTime by remember { mutableStateOf(false) }

    val editorLocPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grantedMap ->
        viewModel.refreshPermissions()
        if (grantedMap.values.any { it }) {
            viewModel.fetchGpsForScheduleEditor { snap ->
                latitudeText = String.format(Locale.US, "%.6f", snap.latitude)
                longitudeText = String.format(Locale.US, "%.6f", snap.longitude)
                if (locationName.isBlank()) {
                    locationName = snap.addressLabel
                }
            }
        }
    }

    val bgLocPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val usesTime = triggerMode == ScheduleTriggerMode.TIME_ONLY ||
        triggerMode == ScheduleTriggerMode.TIME_AND_LOCATION
    val usesLocation = triggerMode == ScheduleTriggerMode.LOCATION_ONLY ||
        triggerMode == ScheduleTriggerMode.TIME_AND_LOCATION

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp)
        ) {
            Text(
                text = "設定自動切換排程（時間 ＆ 即時定位）",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("排程名稱（例如：抵達東海高中、平日上班）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // 1. 排程觸發方式
            Text("1. 選擇排程觸發方式", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ScheduleTriggerMode.entries.forEach { tm ->
                    FilterChip(
                        selected = triggerMode == tm,
                        onClick = { triggerMode = tm },
                        label = { Text(tm.label) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (tm == ScheduleTriggerMode.TIME_ONLY) {
                                    Icons.Rounded.Schedule
                                } else {
                                    Icons.Rounded.LocationOn
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            // 2. 目標專注模式
            Text("2. 確認符合時要切換的專注模式", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                focusModes.forEach { mode ->
                    FilterChip(
                        selected = focusModeId == mode.id,
                        onClick = {
                            focusModeId = mode.id
                            if (name == "新定位 / 時間排程") {
                                name = "${mode.name}排程"
                            }
                        },
                        label = { Text(mode.name) },
                        leadingIcon = {
                            Icon(iconByName(mode.iconName), contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
            }

            // 3. 即時定位與地理圍欄設定區塊
            if (usesLocation) {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "📍 地點座標與感應範圍設定",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )

                        Button(
                            onClick = {
                                if (permissions.foregroundLocationGranted) {
                                    viewModel.fetchGpsForScheduleEditor { snap ->
                                        latitudeText = String.format(Locale.US, "%.6f", snap.latitude)
                                        longitudeText = String.format(Locale.US, "%.6f", snap.longitude)
                                        locationName = snap.addressLabel
                                    }
                                } else {
                                    editorLocPermLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                            },
                            enabled = !locating,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (locating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(if (locating) "正在取得 GPS 座標..." else "一鍵抓取我目前所在的 GPS 位置")
                        }

                        // 搜尋地點名稱或地址
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("或輸入地點名稱搜尋（如：東海高中）") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalButton(
                                onClick = {
                                    viewModel.searchPlacesForEditor(searchQuery) { list ->
                                        searchResults = list
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("搜尋")
                            }
                        }

                        if (searchResults.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "點選下方搜尋結果直接套用座標：",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                searchResults.forEach { place ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                locationName = place.title
                                                latitudeText = String.format(Locale.US, "%.6f", place.latitude)
                                                longitudeText = String.format(Locale.US, "%.6f", place.longitude)
                                                searchResults = emptyList()
                                            }
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Text(place.title, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                            Text(
                                                text = place.address,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = locationName,
                            onValueChange = { locationName = it },
                            label = { Text("地點顯示名稱（如：東海高中、公司、住家）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = latitudeText,
                                onValueChange = { latitudeText = it },
                                label = { Text("緯度 Latitude") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = longitudeText,
                                onValueChange = { longitudeText = it },
                                label = { Text("經度 Longitude") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text(
                            text = "判定進入範圍半徑：${radiusSlider.toInt()} 公尺",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Slider(
                            value = radiusSlider,
                            onValueChange = { radiusSlider = it },
                            valueRange = 60f..1500f
                        )

                        if (permissions.foregroundLocationGranted &&
                            !permissions.backgroundLocationGranted &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        ) {
                            OutlinedButton(
                                onClick = {
                                    bgLocPermLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("建議開啟「一律允許」背景定位（口袋待機也能進出自動換桌布）", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            // 4. 起訖時間與星期設定區塊
            if (usesTime) {
                HorizontalDivider()
                Text("🕒 時間區間與星期設定", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { pickingStartTime = true },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("開始時間", style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = String.format(Locale.US, "%02d:%02d", startHour, startMinute),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { pickingEndTime = true },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("結束時間", style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = String.format(Locale.US, "%02d:%02d", endHour, endMinute),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("重複星期", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { daysOfWeek = setOf(1, 2, 3, 4, 5) }) { Text("平日") }
                        TextButton(onClick = { daysOfWeek = setOf(6, 7) }) { Text("週末") }
                        TextButton(onClick = { daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7) }) { Text("每天") }
                    }
                }

                val dayLabels = listOf(1 to "週一", 2 to "週二", 3 to "週三", 4 to "週四", 5 to "週五", 6 to "週六", 7 to "週日")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    dayLabels.forEach { (d, label) ->
                        val checked = d in daysOfWeek
                        FilterChip(
                            selected = checked,
                            onClick = {
                                daysOfWeek = if (checked && daysOfWeek.size > 1) {
                                    daysOfWeek - d
                                } else {
                                    daysOfWeek + d
                                }
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (usesLocation) "離開地點範圍 / 結束時自動還原「日常預設」"
                        else "結束時自動還原「日常預設」桌布",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "條件結束時，自動恢復日常桌布與一般通知",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = revertToDefault, onCheckedChange = { revertToDefault = it })
            }

            val parsedLat = latitudeText.trim().toDoubleOrNull()
            val parsedLon = longitudeText.trim().toDoubleOrNull()
            val canSave = !usesLocation || (parsedLat != null && parsedLon != null)

            if (usesLocation && !canSave) {
                Text(
                    text = "⚠️ 請先點擊上方「抓取目前 GPS 位置」或「搜尋地點」填入有效經緯度後再儲存",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("刪除")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(
                    enabled = canSave,
                    onClick = {
                        onSave(
                            initialSchedule.copy(
                                name = name.trim().ifBlank {
                                    locationName.trim().ifBlank { "專注排程" }
                                },
                                focusModeId = focusModeId,
                                triggerMode = triggerMode,
                                startHour = startHour,
                                startMinute = startMinute,
                                endHour = endHour,
                                endMinute = endMinute,
                                daysOfWeek = daysOfWeek,
                                locationName = locationName.trim(),
                                latitude = parsedLat,
                                longitude = parsedLon,
                                radiusMeters = radiusSlider.toInt(),
                                enabled = true,
                                revertToDefaultOnEnd = revertToDefault
                            )
                        )
                    }
                ) {
                    Text("儲存並啟用排程")
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    if (pickingStartTime) {
        ClockPickerDialog(
            title = "選擇排程開始時間",
            initialHour = startHour,
            initialMinute = startMinute,
            onDismiss = { pickingStartTime = false },
            onConfirm = { h, m ->
                startHour = h
                startMinute = m
                pickingStartTime = false
            }
        )
    }

    if (pickingEndTime) {
        ClockPickerDialog(
            title = "選擇排程結束時間",
            initialHour = endHour,
            initialMinute = endMinute,
            onDismiss = { pickingEndTime = false },
            onConfirm = { h, m ->
                endHour = h
                endMinute = m
                pickingEndTime = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClockPickerDialog(
    title: String,
    initialHour: Int,
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit
) {
    val pickerState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = pickerState)
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(pickerState.hour, pickerState.minute) }) {
                Text("確定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

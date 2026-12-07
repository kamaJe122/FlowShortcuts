package com.flowshortcuts.app.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flowshortcuts.app.model.AppPersistedState
import com.flowshortcuts.app.model.AutomationRule
import com.flowshortcuts.app.model.AutomationTriggerType
import com.flowshortcuts.app.model.FocusMode
import com.flowshortcuts.app.model.Shortcut
import com.flowshortcuts.app.ui.MainViewModel
import com.flowshortcuts.app.ui.theme.iconByName
import java.util.Locale

@Composable
fun AutomationsScreen(
    state: AppPersistedState,
    viewModel: MainViewModel
) {
    var editingRule by remember { mutableStateOf<AutomationRule?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "個人自動化",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "設定「當某條件發生時」自動切換專注桌布或執行多步驟捷徑",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = {
                        editingRule = AutomationRule(
                            name = "新個人自動化",
                            enabled = true,
                            triggerType = AutomationTriggerType.CHARGER_CONNECTED,
                            applyFocusModeId = "work"
                        )
                    }
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新增自動化")
                }
            }
        }

        // 背景事件即時監聽開關卡
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Sensors,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "背景即時觸發監聽器",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "確保 App 關閉於背景時，仍能即時捕捉「插拔充電、電量低於門檻、系統勿擾開關」事件（時間排程無須此項也能準點運作）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = state.backgroundMonitorEnabled,
                        onCheckedChange = { viewModel.setBackgroundMonitor(it) }
                    )
                }
            }
        }

        items(state.automations, key = { it.id }) { rule ->
            AutomationRuleCard(
                rule = rule,
                focusModes = state.focusModes,
                shortcuts = state.shortcuts,
                onToggle = { enabled -> viewModel.toggleAutomation(rule, enabled) },
                onEdit = { editingRule = rule },
                onDelete = { viewModel.deleteAutomation(rule.id) }
            )
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    editingRule?.let { target ->
        AutomationEditorSheet(
            initialRule = target,
            focusModes = state.focusModes,
            shortcuts = state.shortcuts,
            onDismiss = { editingRule = null },
            onSave = { updated ->
                viewModel.saveAutomation(updated)
                editingRule = null
            },
            onDelete = {
                viewModel.deleteAutomation(target.id)
                editingRule = null
            }
        )
    }
}

@Composable
private fun AutomationRuleCard(
    rule: AutomationRule,
    focusModes: List<FocusMode>,
    shortcuts: List<Shortcut>,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val whenDetail = when (rule.triggerType) {
        AutomationTriggerType.TIME_OF_DAY ->
            "當時間到達 ${String.format(Locale.US, "%02d:%02d", rule.hour, rule.minute)}"
        AutomationTriggerType.FOCUS_ENTER -> {
            val m = focusModes.firstOrNull { it.id == rule.targetFocusModeId }?.name ?: rule.targetFocusModeId
            "當進入「$m」專注模式時"
        }
        AutomationTriggerType.FOCUS_EXIT -> {
            val m = focusModes.firstOrNull { it.id == rule.targetFocusModeId }?.name ?: rule.targetFocusModeId
            "當離開「$m」專注模式時"
        }
        AutomationTriggerType.CHARGER_CONNECTED -> "當插上充電器時"
        AutomationTriggerType.CHARGER_DISCONNECTED -> "當拔除充電器時"
        AutomationTriggerType.BATTERY_LOW -> "當電量低於 ${rule.batteryThreshold}% 時"
        AutomationTriggerType.SYSTEM_DND_CHANGED ->
            if (rule.whenSystemDndOn) "當從控制中心開啟系統勿擾時" else "當關閉系統勿擾時"
    }

    val doParts = buildList {
        rule.applyFocusModeId?.let { fid ->
            val fname = focusModes.firstOrNull { it.id == fid }?.name ?: fid
            add("切換專注與桌布：$fname")
        }
        rule.runShortcutId?.let { sid ->
            val sname = shortcuts.firstOrNull { it.id == sid }?.name ?: sid
            add("執行捷徑：$sname")
        }
    }.joinToString(" + ").ifBlank { "尚未指定執行動作" }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEdit() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = iconByName(rule.triggerType.iconName),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(rule.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = whenDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "→ $doParts",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "刪除",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = rule.enabled, onCheckedChange = onToggle)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AutomationEditorSheet(
    initialRule: AutomationRule,
    focusModes: List<FocusMode>,
    shortcuts: List<Shortcut>,
    onDismiss: () -> Unit,
    onSave: (AutomationRule) -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf(initialRule.name) }
    var triggerType by remember { mutableStateOf(initialRule.triggerType) }
    var hour by remember { mutableIntStateOf(initialRule.hour) }
    var minute by remember { mutableIntStateOf(initialRule.minute) }
    var daysOfWeek by remember { mutableStateOf(initialRule.daysOfWeek) }
    var targetFocusModeId by remember { mutableStateOf(initialRule.targetFocusModeId) }
    var batterySlider by remember { mutableFloatStateOf(initialRule.batteryThreshold.toFloat()) }
    var whenDndOn by remember { mutableStateOf(initialRule.whenSystemDndOn) }

    var applyFocusModeId by remember { mutableStateOf(initialRule.applyFocusModeId) }
    var runShortcutId by remember { mutableStateOf(initialRule.runShortcutId) }
    var showTimePicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "設定個人自動化 (When → Do)",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("自動化名稱") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("1. 當發生此觸發條件時 (When)：", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AutomationTriggerType.entries.forEach { t ->
                    FilterChip(
                        selected = triggerType == t,
                        onClick = { triggerType = t },
                        label = { Text(t.title) },
                        leadingIcon = {
                            Icon(iconByName(t.iconName), contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
            }

            // 依觸發條件顯示細項
            when (triggerType) {
                AutomationTriggerType.TIME_OF_DAY -> {
                    OutlinedButton(onClick = { showTimePicker = true }) {
                        Text("觸發時間：${String.format(Locale.US, "%02d:%02d", hour, minute)}（點此修改）")
                    }
                    val dayLabels = listOf(1 to "一", 2 to "二", 3 to "三", 4 to "四", 5 to "五", 6 to "六", 7 to "日")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        dayLabels.forEach { (d, l) ->
                            val selected = d in daysOfWeek
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    daysOfWeek = if (selected && daysOfWeek.size > 1) daysOfWeek - d else daysOfWeek + d
                                },
                                label = { Text("週$l") }
                            )
                        }
                    }
                }

                AutomationTriggerType.FOCUS_ENTER,
                AutomationTriggerType.FOCUS_EXIT -> {
                    Text("偵測哪個專注模式：", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        focusModes.forEach { m ->
                            FilterChip(
                                selected = targetFocusModeId == m.id,
                                onClick = { targetFocusModeId = m.id },
                                label = { Text(m.name) }
                            )
                        }
                    }
                }

                AutomationTriggerType.BATTERY_LOW -> {
                    Text("電量低於門檻：${batterySlider.toInt()}%", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = batterySlider,
                        onValueChange = { batterySlider = it },
                        valueRange = 5f..80f
                    )
                }

                AutomationTriggerType.SYSTEM_DND_CHANGED -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = whenDndOn,
                            onClick = { whenDndOn = true },
                            label = { Text("當系統開啟勿擾時") }
                        )
                        FilterChip(
                            selected = !whenDndOn,
                            onClick = { whenDndOn = false },
                            label = { Text("當系統關閉勿擾時") }
                        )
                    }
                }

                AutomationTriggerType.CHARGER_CONNECTED,
                AutomationTriggerType.CHARGER_DISCONNECTED -> Unit
            }

            Text(
                text = "2. 自動執行的反應動作 (Do)：",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            // 下拉選單 1：直接切換專注模式與桌布
            var expandFocus by remember { mutableStateOf(false) }
            val chosenFocusTitle = focusModes.firstOrNull { it.id == applyFocusModeId }?.name
                ?: "不變更專注模式"
            ExposedDropdownMenuBox(
                expanded = expandFocus,
                onExpandedChange = { expandFocus = !expandFocus }
            ) {
                OutlinedTextField(
                    value = chosenFocusTitle,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("自動切換專注模式與桌布") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandFocus) },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = expandFocus,
                    onDismissRequest = { expandFocus = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("不變更專注模式") },
                        onClick = {
                            applyFocusModeId = null
                            expandFocus = false
                        }
                    )
                    focusModes.forEach { m ->
                        DropdownMenuItem(
                            text = { Text(m.name) },
                            onClick = {
                                applyFocusModeId = m.id
                                expandFocus = false
                            }
                        )
                    }
                }
            }

            // 下拉選單 2：自動執行自訂捷徑
            var expandSc by remember { mutableStateOf(false) }
            val chosenScTitle = shortcuts.firstOrNull { it.id == runShortcutId }?.name
                ?: "不執行額外捷徑"
            ExposedDropdownMenuBox(
                expanded = expandSc,
                onExpandedChange = { expandSc = !expandSc }
            ) {
                OutlinedTextField(
                    value = chosenScTitle,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("自動執行多步驟捷徑") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandSc) },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = expandSc,
                    onDismissRequest = { expandSc = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("不執行額外捷徑") },
                        onClick = {
                            runShortcutId = null
                            expandSc = false
                        }
                    )
                    shortcuts.forEach { sc ->
                        DropdownMenuItem(
                            text = { Text(sc.name) },
                            onClick = {
                                runShortcutId = sc.id
                                expandSc = false
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("刪除")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(
                    onClick = {
                        onSave(
                            initialRule.copy(
                                name = name.trim().ifBlank { "個人自動化" },
                                enabled = true,
                                triggerType = triggerType,
                                hour = hour,
                                minute = minute,
                                daysOfWeek = daysOfWeek,
                                targetFocusModeId = targetFocusModeId,
                                batteryThreshold = batterySlider.toInt(),
                                whenSystemDndOn = whenDndOn,
                                applyFocusModeId = applyFocusModeId,
                                runShortcutId = runShortcutId
                            )
                        )
                    }
                ) {
                    Text("儲存並啟用")
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    if (showTimePicker) {
        ClockPickerDialog(
            title = "選擇自動化執行時間",
            initialHour = hour,
            initialMinute = minute,
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m ->
                hour = h
                minute = m
                showTimePicker = false
            }
        )
    }
}

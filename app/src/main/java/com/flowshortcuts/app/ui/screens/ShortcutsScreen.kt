package com.flowshortcuts.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowshortcuts.app.engine.WallpaperController
import com.flowshortcuts.app.model.ActionType
import com.flowshortcuts.app.model.AppPersistedState
import com.flowshortcuts.app.model.ConditionType
import com.flowshortcuts.app.model.DndFilterMode
import com.flowshortcuts.app.model.FocusMode
import com.flowshortcuts.app.model.PresetWallpaperTheme
import com.flowshortcuts.app.model.Shortcut
import com.flowshortcuts.app.model.ShortcutAction
import com.flowshortcuts.app.ui.InstalledAppItem
import com.flowshortcuts.app.ui.MainViewModel
import com.flowshortcuts.app.ui.theme.AccentSwatches
import com.flowshortcuts.app.ui.theme.SelectableIconNames
import com.flowshortcuts.app.ui.theme.iconByName
import com.flowshortcuts.app.ui.theme.toComposeColor
import kotlinx.coroutines.launch

@Composable
fun ShortcutsScreen(
    state: AppPersistedState,
    installedApps: List<InstalledAppItem>,
    viewModel: MainViewModel
) {
    var editingShortcut by remember { mutableStateOf<Shortcut?>(null) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(2) }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "所有捷徑 (${state.shortcuts.size})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "點擊卡片立即串聯執行；點「⋯」編輯多步驟動作或釘選桌面",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = {
                        editingShortcut = Shortcut(
                            name = "新自訂捷徑",
                            description = "串聯多個系統與桌布動作",
                            iconName = "Bolt",
                            colorHex = 0xFF6366F1,
                            actions = listOf(
                                ShortcutAction(
                                    type = ActionType.SHOW_TOAST,
                                    params = mapOf("message" to "Hello！現在時間 {{time}}")
                                )
                            )
                        )
                    }
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新增捷徑")
                }
            }
        }

        items(state.shortcuts, key = { it.id }) { shortcut ->
            IosStyleShortcutTile(
                shortcut = shortcut,
                onRun = { viewModel.executeShortcutInteractive(shortcut) },
                onEdit = { editingShortcut = shortcut },
                onPin = { viewModel.pinShortcut(shortcut) }
            )
        }
    }

    editingShortcut?.let { target ->
        ShortcutEditorSheet(
            initialShortcut = target,
            focusModes = state.focusModes,
            installedApps = installedApps,
            viewModel = viewModel,
            onDismiss = { editingShortcut = null },
            onTestRun = { draft -> viewModel.executeShortcutInteractive(draft) },
            onSave = { updated ->
                viewModel.saveShortcut(updated)
                editingShortcut = null
            },
            onDelete = {
                viewModel.deleteShortcut(target.id)
                editingShortcut = null
            }
        )
    }
}

@Composable
private fun IosStyleShortcutTile(
    shortcut: Shortcut,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onPin: () -> Unit
) {
    val c1 = shortcut.colorHex.toComposeColor()
    val c2 = Color(
        red = (c1.red * 0.68f).coerceIn(0f, 1f),
        green = (c1.green * 0.68f).coerceIn(0f, 1f),
        blue = (c1.blue * 0.78f).coerceIn(0f, 1f),
        alpha = 1f
    )

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .background(
                brush = Brush.linearGradient(listOf(c1, c2)),
                shape = RoundedCornerShape(22.dp)
            )
            .clickable { onRun() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(Color.White.copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = iconByName(shortcut.iconName),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.2f))
                            .clickable { onPin() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.PushPin,
                            contentDescription = "釘選至桌面",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.2f))
                            .clickable { onEdit() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.MoreHoriz,
                            contentDescription = "編輯動作",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Column {
                Text(
                    text = shortcut.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${shortcut.actions.size} 個動作",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "執行",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShortcutEditorSheet(
    initialShortcut: Shortcut,
    focusModes: List<FocusMode>,
    installedApps: List<InstalledAppItem>,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onTestRun: (Shortcut) -> Unit,
    onSave: (Shortcut) -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf(initialShortcut.name) }
    var description by remember { mutableStateOf(initialShortcut.description) }
    var iconName by remember { mutableStateOf(initialShortcut.iconName) }
    var colorHex by remember { mutableLongStateOf(initialShortcut.colorHex) }
    var actions by remember { mutableStateOf(initialShortcut.actions) }
    var showAddActionDialog by remember { mutableStateOf(false) }

    fun buildDraft(): Shortcut = initialShortcut.copy(
        name = name.trim().ifBlank { "未命名捷徑" },
        description = description.trim(),
        iconName = iconName,
        colorHex = colorHex,
        actions = actions
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "捷徑動作編輯器",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold
                )
                FilledTonalButton(onClick = { onTestRun(buildDraft()) }) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("測試執行")
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("捷徑名稱") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("捷徑用途說明（選填）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // 卡片配色與圖示挑選
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AccentSwatches.forEach { swatch ->
                    val selected = colorHex == swatch
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(swatch.toComposeColor())
                            .border(
                                if (selected) 2.5.dp else 0.dp,
                                if (selected) Color.White else Color.Transparent,
                                CircleShape
                            )
                            .clickable { colorHex = swatch }
                    )
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SelectableIconNames.forEach { (id, label) ->
                    FilterChip(
                        selected = iconName == id,
                        onClick = { iconName = id },
                        label = { Text(label) },
                        leadingIcon = {
                            Icon(iconByName(id), contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                    )
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "動作步驟流程 (${actions.size} 步)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Button(onClick = { showAddActionDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新增動作積木")
                }
            }

            if (actions.isEmpty()) {
                Text(
                    text = "尚未加入任何動作，請點選右上角「+ 新增動作積木」開始串聯！",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            actions.forEachIndexed { idx, action ->
                ActionStepEditorCard(
                    stepNumber = idx + 1,
                    totalSteps = actions.size,
                    action = action,
                    focusModes = focusModes,
                    installedApps = installedApps,
                    viewModel = viewModel,
                    onUpdateParams = { newParams ->
                        actions = actions.toMutableList().also { list ->
                            list[idx] = action.copy(params = newParams)
                        }
                    },
                    onMoveUp = {
                        if (idx > 0) {
                            actions = actions.toMutableList().also { list ->
                                val tmp = list[idx - 1]
                                list[idx - 1] = list[idx]
                                list[idx] = tmp
                            }
                        }
                    },
                    onMoveDown = {
                        if (idx < actions.lastIndex) {
                            actions = actions.toMutableList().also { list ->
                                val tmp = list[idx + 1]
                                list[idx + 1] = list[idx]
                                list[idx] = tmp
                            }
                        }
                    },
                    onRemove = {
                        actions = actions.filterIndexed { i, _ -> i != idx }
                    }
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
                    Text("刪除此捷徑")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(onClick = { onSave(buildDraft()) }) {
                    Text("儲存捷徑")
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    if (showAddActionDialog) {
        ActionCatalogDialog(
            onDismiss = { showAddActionDialog = false },
            onPickType = { pickedType ->
                actions = actions + createDefaultActionFor(pickedType)
                showAddActionDialog = false
            }
        )
    }
}

private fun createDefaultActionFor(type: ActionType): ShortcutAction {
    val defaultParams = when (type) {
        ActionType.SET_FOCUS_MODE -> mapOf("focusModeId" to "work")
        ActionType.SET_WALLPAPER -> mapOf(
            "sourceUri" to PresetWallpaperTheme.AURORA_WORK.id,
            "target" to "BOTH"
        )
        ActionType.SET_DND -> mapOf("dndMode" to DndFilterMode.PRIORITY.name)
        ActionType.SET_VOLUME -> mapOf("stream" to "MUSIC", "percent" to "40")
        ActionType.SET_BRIGHTNESS -> mapOf("percent" to "50")
        ActionType.TOGGLE_FLASHLIGHT -> mapOf("state" to "TOGGLE")
        ActionType.VIBRATE -> mapOf("pattern" to "SHORT")
        ActionType.OPEN_SYSTEM_SETTINGS -> mapOf("panel" to "WIFI")
        ActionType.LAUNCH_APP -> mapOf("packageName" to "com.android.settings", "appName" to "系統設定")
        ActionType.OPEN_URL -> mapOf("url" to "https://www.google.com")
        ActionType.HTTP_REQUEST -> mapOf("method" to "GET", "url" to "https://httpbin.org/get", "body" to "")
        ActionType.GET_ROUTE -> mapOf("destination" to "", "origin" to "", "mode" to "DRIVE")
        ActionType.GET_WEATHER -> mapOf("place" to "", "time" to "TODAY")
        ActionType.SHOW_NOTIFICATION -> mapOf(
            "title" to "捷徑提醒",
            "message" to "現在時間 {{time}}，電量 {{battery}}%"
        )
        ActionType.SHOW_TOAST -> mapOf("message" to "動作已完成 ({{time}})")
        ActionType.SPEAK_TEXT -> mapOf("text" to "現在時間 {{time}}，專注模式為 {{focus_mode}}")
        ActionType.SET_CLIPBOARD -> mapOf("text" to "{{time}} - 來自 Flow 捷徑")
        ActionType.DELAY -> mapOf("seconds" to "2")
        ActionType.IF_CONDITION -> mapOf(
            "conditionType" to ConditionType.BATTERY_BELOW.name,
            "conditionValue" to "30",
            "thenActionType" to ActionType.SET_FOCUS_MODE.name,
            "thenParam1" to "sleep",
            "thenParam2" to "",
            "elseActionType" to ActionType.SHOW_TOAST.name,
            "elseParam1" to "條件未觸發，目前電量 {{battery}}%",
            "elseParam2" to ""
        )
    }
    return ShortcutAction(type = type, params = defaultParams)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionStepEditorCard(
    stepNumber: Int,
    totalSteps: Int,
    action: ShortcutAction,
    focusModes: List<FocusMode>,
    installedApps: List<InstalledAppItem>,
    viewModel: MainViewModel,
    onUpdateParams: (Map<String, String>) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val badgeColor = action.type.badgeColorHex.toComposeColor()
    val params = action.params
    var showAppPicker by remember { mutableStateOf(false) }

    val stepWallpaperLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val path = viewModel.importWallpaperFromGallery(uri, "shortcut_wp")
                if (path != null) {
                    onUpdateParams(params + ("sourceUri" to path))
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 步驟標題列與上下移動/刪除按鈕
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(badgeColor, RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            iconByName(action.type.iconName),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "步驟 $stepNumber・${action.type.title}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = action.type.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = stepNumber > 1,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "上移", modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = stepNumber < totalSteps,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "下移", modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "移除步驟",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // 依動作類型顯示對應參數控制項
            when (action.type) {
                ActionType.SET_FOCUS_MODE -> {
                    val selectedId = params["focusModeId"] ?: "work"
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        focusModes.forEach { mode ->
                            FilterChip(
                                selected = selectedId == mode.id,
                                onClick = { onUpdateParams(params + ("focusModeId" to mode.id)) },
                                label = { Text(mode.name) }
                            )
                        }
                    }
                }

                ActionType.SET_WALLPAPER -> {
                    val currentUri = params["sourceUri"] ?: PresetWallpaperTheme.AURORA_WORK.id
                    val target = params["target"] ?: "BOTH"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = WallpaperController.describeSource(currentUri),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(onClick = { stepWallpaperLauncher.launch("image/*") }) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("選相簿圖片")
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PresetWallpaperTheme.entries.forEach { preset ->
                            FilterChip(
                                selected = currentUri == preset.id,
                                onClick = { onUpdateParams(params + ("sourceUri" to preset.id)) },
                                label = { Text(preset.title) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("BOTH" to "主屏+鎖屏", "HOME" to "僅主畫面", "LOCK" to "僅鎖定畫面").forEach { (code, label) ->
                            FilterChip(
                                selected = target == code,
                                onClick = { onUpdateParams(params + ("target" to code)) },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                ActionType.SET_DND -> {
                    val selected = params["dndMode"] ?: DndFilterMode.PRIORITY.name
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DndFilterMode.entries.filter { it != DndFilterMode.UNCHANGED }.forEach { dnd ->
                            FilterChip(
                                selected = selected == dnd.name,
                                onClick = { onUpdateParams(params + ("dndMode" to dnd.name)) },
                                label = { Text(dnd.label) }
                            )
                        }
                    }
                }

                ActionType.SET_VOLUME -> {
                    val stream = params["stream"] ?: "MUSIC"
                    val pct = (params["percent"]?.toFloatOrNull() ?: 50f).coerceIn(0f, 100f)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "MUSIC" to "媒體音樂",
                            "RING" to "來電鈴聲",
                            "NOTIFICATION" to "通知音",
                            "ALARM" to "鬧鐘"
                        ).forEach { (k, label) ->
                            FilterChip(
                                selected = stream == k,
                                onClick = { onUpdateParams(params + ("stream" to k)) },
                                label = { Text(label) }
                            )
                        }
                    }
                    Text("音量：${pct.toInt()}%", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = pct,
                        onValueChange = { onUpdateParams(params + ("percent" to it.toInt().toString())) },
                        valueRange = 0f..100f
                    )
                }

                ActionType.SET_BRIGHTNESS -> {
                    val pct = (params["percent"]?.toFloatOrNull() ?: 50f).coerceIn(5f, 100f)
                    Text("目標亮度：${pct.toInt()}%", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = pct,
                        onValueChange = { onUpdateParams(params + ("percent" to it.toInt().toString())) },
                        valueRange = 5f..100f
                    )
                }

                ActionType.TOGGLE_FLASHLIGHT -> {
                    val stateVal = params["state"] ?: "TOGGLE"
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("TOGGLE" to "自動切換開關", "ON" to "強制開啟", "OFF" to "強制關閉").forEach { (k, l) ->
                            FilterChip(
                                selected = stateVal == k,
                                onClick = { onUpdateParams(params + ("state" to k)) },
                                label = { Text(l) }
                            )
                        }
                    }
                }

                ActionType.VIBRATE -> {
                    val pat = params["pattern"] ?: "SHORT"
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("SHORT" to "輕快短震", "DOUBLE" to "雙連震動", "LONG" to "長震提示").forEach { (k, l) ->
                            FilterChip(
                                selected = pat == k,
                                onClick = { onUpdateParams(params + ("pattern" to k)) },
                                label = { Text(l) }
                            )
                        }
                    }
                }

                ActionType.OPEN_SYSTEM_SETTINGS -> {
                    val panel = params["panel"] ?: "WIFI"
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "WIFI" to "Wi-Fi 設定",
                            "BLUETOOTH" to "藍牙設定",
                            "DISPLAY" to "顯示設定",
                            "SOUND" to "音效設定",
                            "DND" to "勿擾偏好"
                        ).forEach { (k, l) ->
                            FilterChip(
                                selected = panel == k,
                                onClick = { onUpdateParams(params + ("panel" to k)) },
                                label = { Text(l) }
                            )
                        }
                    }
                }

                ActionType.LAUNCH_APP -> {
                    val appName = params["appName"] ?: "未選擇"
                    val pkg = params["packageName"].orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("目標 App：$appName", fontWeight = FontWeight.SemiBold)
                            Text(pkg, style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(onClick = { showAppPicker = true }) {
                            Text("挑選已安裝 App")
                        }
                    }
                }

                ActionType.OPEN_URL -> {
                    OutlinedTextField(
                        value = params["url"].orEmpty(),
                        onValueChange = { onUpdateParams(params + ("url" to it)) },
                        label = { Text("網址或 Deep Link (例如 https://...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                ActionType.HTTP_REQUEST -> {
                    val method = params["method"] ?: "GET"
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("GET", "POST", "PUT").forEach { m ->
                            FilterChip(
                                selected = method == m,
                                onClick = { onUpdateParams(params + ("method" to m)) },
                                label = { Text(m) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = params["url"].orEmpty(),
                        onValueChange = { onUpdateParams(params + ("url" to it)) },
                        label = { Text("API Endpoint URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (method != "GET") {
                        OutlinedTextField(
                            value = params["body"].orEmpty(),
                            onValueChange = { onUpdateParams(params + ("body" to it)) },
                            label = { Text("JSON Body (支援變數如 {{battery}})") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                ActionType.GET_ROUTE -> RouteActionEditor(params, onUpdateParams)

                ActionType.GET_WEATHER -> WeatherActionEditor(params, onUpdateParams)

                ActionType.SHOW_NOTIFICATION -> {
                    OutlinedTextField(
                        value = params["title"].orEmpty(),
                        onValueChange = { onUpdateParams(params + ("title" to it)) },
                        label = { Text("通知標題") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val msg = params["message"].orEmpty()
                    OutlinedTextField(
                        value = msg,
                        onValueChange = { onUpdateParams(params + ("message" to it)) },
                        label = { Text("通知內容") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    MagicVariableRow(onInsert = { token ->
                        onUpdateParams(params + ("message" to "$msg$token"))
                    })
                }

                ActionType.SHOW_TOAST -> {
                    val msg = params["message"].orEmpty()
                    OutlinedTextField(
                        value = msg,
                        onValueChange = { onUpdateParams(params + ("message" to it)) },
                        label = { Text("提示訊息文字") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    MagicVariableRow(onInsert = { token ->
                        onUpdateParams(params + ("message" to "$msg$token"))
                    })
                }

                ActionType.SPEAK_TEXT -> {
                    val txt = params["text"].orEmpty()
                    OutlinedTextField(
                        value = txt,
                        onValueChange = { onUpdateParams(params + ("text" to it)) },
                        label = { Text("要朗讀的文字內容") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    MagicVariableRow(onInsert = { token ->
                        onUpdateParams(params + ("text" to "$txt$token"))
                    })
                }

                ActionType.SET_CLIPBOARD -> {
                    val txt = params["text"].orEmpty()
                    OutlinedTextField(
                        value = txt,
                        onValueChange = { onUpdateParams(params + ("text" to it)) },
                        label = { Text("寫入剪貼簿的內容") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    MagicVariableRow(onInsert = { token ->
                        onUpdateParams(params + ("text" to "$txt$token"))
                    })
                }

                ActionType.DELAY -> {
                    val sec = (params["seconds"]?.toFloatOrNull() ?: 2f).coerceIn(1f, 60f)
                    Text("等待時間：${sec.toInt()} 秒", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = sec,
                        onValueChange = { onUpdateParams(params + ("seconds" to it.toInt().toString())) },
                        valueRange = 1f..60f
                    )
                }

                ActionType.IF_CONDITION -> {
                    IfConditionInlineEditor(
                        params = params,
                        focusModes = focusModes,
                        onUpdateParams = onUpdateParams
                    )
                }
            }
        }
    }

    if (showAppPicker) {
        InstalledAppPickerDialog(
            apps = installedApps,
            onDismiss = { showAppPicker = false },
            onSelect = { item ->
                onUpdateParams(
                    params + mapOf(
                        "packageName" to item.packageName,
                        "appName" to item.appName
                    )
                )
                showAppPicker = false
            }
        )
    }
}

@Composable
private fun MagicVariableRow(onInsert: (String) -> Unit) {
    val vars = listOf(
        "時間" to "{{time}}",
        "電量%" to "{{battery}}",
        "目前專注" to "{{focus_mode}}",
        "剪貼簿" to "{{clipboard}}",
        "上步結果" to "{{last_output}}"
    )
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        vars.forEach { (label, token) ->
            AssistChip(
                onClick = { onInsert(token) },
                label = { Text("+ $label", fontSize = 11.sp) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IfConditionInlineEditor(
    params: Map<String, String>,
    focusModes: List<FocusMode>,
    onUpdateParams: (Map<String, String>) -> Unit
) {
    val condType = runCatching {
        ConditionType.valueOf(params["conditionType"] ?: ConditionType.BATTERY_BELOW.name)
    }.getOrDefault(ConditionType.BATTERY_BELOW)

    Text("如果 (If) 符合條件：", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ConditionType.entries.forEach { ct ->
            FilterChip(
                selected = condType == ct,
                onClick = { onUpdateParams(params + ("conditionType" to ct.name)) },
                label = { Text(ct.label, fontSize = 11.sp) }
            )
        }
    }

    if (condType != ConditionType.IS_CHARGING) {
        OutlinedTextField(
            value = params["conditionValue"].orEmpty(),
            onValueChange = { onUpdateParams(params + ("conditionValue" to it)) },
            label = { Text(condType.valueHint) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }

    val branchChoices = listOf(
        ActionType.SET_FOCUS_MODE.name to "切換專注模式",
        ActionType.SET_WALLPAPER.name to "更換內建桌布",
        ActionType.SHOW_TOAST.name to "顯示提示文字",
        ActionType.SHOW_NOTIFICATION.name to "發送系統通知",
        ActionType.SPEAK_TEXT.name to "語音朗讀",
        "NONE" to "不執行動作"
    )

    // THEN 分支
    Text("成立時執行 (Then)：", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    val thenType = params["thenActionType"] ?: ActionType.SET_FOCUS_MODE.name
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        branchChoices.forEach { (code, label) ->
            FilterChip(
                selected = thenType == code,
                onClick = { onUpdateParams(params + ("thenActionType" to code)) },
                label = { Text(label, fontSize = 11.sp) }
            )
        }
    }
    BranchParamInput(
        branchActionCode = thenType,
        param1 = params["thenParam1"].orEmpty(),
        focusModes = focusModes,
        onChangeParam1 = { onUpdateParams(params + ("thenParam1" to it)) }
    )

    // ELSE 分支
    Text("否則執行 (Else)：", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    val elseType = params["elseActionType"] ?: "NONE"
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        branchChoices.forEach { (code, label) ->
            FilterChip(
                selected = elseType == code,
                onClick = { onUpdateParams(params + ("elseActionType" to code)) },
                label = { Text(label, fontSize = 11.sp) }
            )
        }
    }
    BranchParamInput(
        branchActionCode = elseType,
        param1 = params["elseParam1"].orEmpty(),
        focusModes = focusModes,
        onChangeParam1 = { onUpdateParams(params + ("elseParam1" to it)) }
    )
}

@Composable
private fun BranchParamInput(
    branchActionCode: String,
    param1: String,
    focusModes: List<FocusMode>,
    onChangeParam1: (String) -> Unit
) {
    when (branchActionCode) {
        ActionType.SET_FOCUS_MODE.name -> {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                focusModes.forEach { m ->
                    FilterChip(
                        selected = param1 == m.id,
                        onClick = { onChangeParam1(m.id) },
                        label = { Text(m.name) }
                    )
                }
            }
        }

        ActionType.SET_WALLPAPER.name -> {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PresetWallpaperTheme.entries.forEach { wp ->
                    FilterChip(
                        selected = param1 == wp.id,
                        onClick = { onChangeParam1(wp.id) },
                        label = { Text(wp.title) }
                    )
                }
            }
        }

        "NONE" -> Unit

        else -> {
            OutlinedTextField(
                value = param1,
                onValueChange = onChangeParam1,
                label = { Text("分支訊息內容（支援 {{battery}}、{{time}}、{{last_output}}）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ActionCatalogDialog(
    onDismiss: () -> Unit,
    onPickType: (ActionType) -> Unit
) {
    val grouped = remember { ActionType.entries.groupBy { it.category } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("加入動作積木", fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(
                modifier = Modifier.height(420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                grouped.forEach { (category, itemsInCat) ->
                    item {
                        Text(
                            text = category,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(itemsInCat) { type ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickType(type) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .background(type.badgeColorHex.toComposeColor(), RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        iconByName(type.iconName),
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(type.title, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("關閉") }
        }
    )
}

@Composable
private fun InstalledAppPickerDialog(
    apps: List<InstalledAppItem>,
    onDismiss: () -> Unit,
    onSelect: (InstalledAppItem) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps
        else apps.filter {
            it.appName.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("選擇手機上的 App") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("搜尋名稱或 Package") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(modifier = Modifier.height(320.dp)) {
                    items(filtered, key = { it.packageName }) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(item) }
                                .padding(vertical = 10.dp, horizontal = 4.dp)
                        ) {
                            Text(item.appName, fontWeight = FontWeight.SemiBold)
                            Text(
                                item.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

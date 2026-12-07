package com.flowshortcuts.app.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.engine.FocusModeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android 下拉控制中心「專注模式」快速設定磁貼：
 * 點擊即可循環切換專注模式（日常預設 -> 工作 -> 睡眠 -> ...）並同步更換桌布！
 */
class FocusTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        tileScope.launch {
            val repo = AppRepository.getInstance(applicationContext)
            val state = repo.getSnapshot()
            val modes = state.focusModes
            if (modes.isEmpty()) return@launch

            val currentIdx = modes.indexOfFirst { it.id == state.activeFocusModeId }
            val nextMode = if (currentIdx < 0 || currentIdx + 1 >= modes.size) {
                modes.first()
            } else {
                modes[currentIdx + 1]
            }

            FocusModeManager.activateFocusMode(
                context = applicationContext,
                focusModeId = nextMode.id,
                source = "控制中心磁貼"
            )
            refreshTileState()
        }
    }

    private fun refreshTileState() {
        tileScope.launch {
            val state = AppRepository.getInstance(applicationContext).getSnapshot()
            val currentMode = state.focusModes.firstOrNull { it.id == state.activeFocusModeId }
            val tile = qsTile ?: return@launch

            val isActiveFocus = currentMode != null && !currentMode.isBuiltInDefault
            tile.state = if (isActiveFocus) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.label = currentMode?.name ?: "專注模式"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = if (isActiveFocus) "點擊切換下一個" else "日常桌布中"
            }
            tile.updateTile()
        }
    }

    override fun onDestroy() {
        tileScope.cancel()
        super.onDestroy()
    }
}

package com.flowshortcuts.app

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.flowshortcuts.app.engine.FocusModeManager
import com.flowshortcuts.app.engine.ShortcutRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 桌面釘選一鍵圖示的透明啟動器：不開啟主視窗即可瞬間執行捷徑或切換專注桌布！
 */
class ShortcutLaunchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val action = intent?.action
        val targetId = intent?.getStringExtra(EXTRA_TARGET_ID)
        val appCtx = applicationContext

        if (!targetId.isNullOrBlank()) {
            Toast.makeText(appCtx, "正在執行...", Toast.LENGTH_SHORT).show()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                when (action) {
                    ACTION_RUN_SHORTCUT -> {
                        ShortcutRunner.runShortcutById(
                            context = appCtx,
                            shortcutId = targetId,
                            source = "桌面捷徑圖示"
                        )
                    }

                    ACTION_SWITCH_FOCUS -> {
                        FocusModeManager.activateFocusMode(
                            context = appCtx,
                            focusModeId = targetId,
                            source = "桌面專注圖示"
                        )
                    }
                }
            }
        }
        finish()
    }

    companion object {
        const val ACTION_RUN_SHORTCUT = "com.flowshortcuts.app.ACTION_PIN_RUN_SHORTCUT"
        const val ACTION_SWITCH_FOCUS = "com.flowshortcuts.app.ACTION_PIN_SWITCH_FOCUS"
        const val EXTRA_TARGET_ID = "extra_target_id"
    }
}

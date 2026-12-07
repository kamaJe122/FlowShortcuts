package com.flowshortcuts.app.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.flowshortcuts.app.engine.PixelSystemModesBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 系統級常駐即時監聽器（由 Android 系統底層直接綁定，即使滑掉 Flow 捷徑 App 仍 24 小時 0 延遲運作）：
 * 1. 即時捕捉 Google Pixel「數位健康 (com.google.android.apps.wellbeing)」的「專注模式」與「就寢模式」開關/暫停狀態。
 * 2. 即時捕捉 Android 系統控制中心「模式 (Modes) / 勿擾模式」狀態切換 (onInterruptionFilterChanged)。
 * 隱私保護：僅檢查系統與數位健康狀態套件，絕不讀取任何個人通訊或一般 App 通知內容。
 */
class PixelFocusNotificationListenerService : NotificationListenerService() {

    private val listenerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 記錄目前仍在狀態列上的系統專注通知摘要，以便於通知消失 (關閉專注) 時精準還原日常桌布 */
    private val activeSystemModeNotifications = mutableMapOf<String, String>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        listenerScope.launch {
            // 連線瞬間先檢查一次目前是否已經開著數位健康專注模式或系統模式
            runCatching {
                activeNotifications?.forEach { sbn ->
                    inspectStatusBarNotification(sbn, isPosted = true)
                }
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        listenerScope.launch {
            inspectStatusBarNotification(sbn, isPosted = true)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        listenerScope.launch {
            inspectStatusBarNotification(sbn, isPosted = false)
        }
    }

    override fun onInterruptionFilterChanged(interruptionFilter: Int) {
        super.onInterruptionFilterChanged(interruptionFilter)
        listenerScope.launch {
            PixelSystemModesBridge.onSystemInterruptionFilterChanged(
                context = applicationContext,
                currentFilter = interruptionFilter
            )
        }
    }

    private suspend fun inspectStatusBarNotification(
        sbn: StatusBarNotification,
        isPosted: Boolean
    ) {
        val pkg = sbn.packageName ?: return
        // 排除本 App 自己的常駐專注通知，並僅檢查系統/數位健康/模式相關套件
        if (pkg == applicationContext.packageName) return
        if (!isSystemFocusCapablePackage(pkg)) return

        val key = sbn.key ?: "$pkg:${sbn.id}"

        if (isPosted) {
            val extras = sbn.notification?.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val combined = "$title $text".trim()
            if (combined.isBlank()) return

            // Google Pixel 數位健康「專注模式」點擊「休息 5/15/30 分鐘」時，通知仍存在但標題會變成「專注模式已暫停 / paused」
            val isPausedTakeABreak = combined.contains("已暫停") ||
                combined.contains("休息中") ||
                combined.contains("paused", ignoreCase = true) ||
                combined.contains("on a break", ignoreCase = true)

            activeSystemModeNotifications[key] = combined

            PixelSystemModesBridge.matchTextToMappingAndApply(
                context = applicationContext,
                signalText = combined,
                packageName = pkg,
                isTurningOn = !isPausedTakeABreak,
                sourceLabel = if (pkg == WELLBEING_PKG) "Pixel 數位健康即時同步" else "系統模式通知同步"
            )
        } else {
            val previousText = activeSystemModeNotifications.remove(key) ?: run {
                val extras = sbn.notification?.extras
                val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                "$title $text".trim()
            }
            if (previousText.isBlank()) return

            PixelSystemModesBridge.matchTextToMappingAndApply(
                context = applicationContext,
                signalText = previousText,
                packageName = pkg,
                isTurningOn = false,
                sourceLabel = if (pkg == WELLBEING_PKG) "Pixel 數位健康關閉同步" else "系統模式結束同步"
            )
        }
    }

    private fun isSystemFocusCapablePackage(pkg: String): Boolean {
        return pkg in WATCHED_SYSTEM_PACKAGES ||
            pkg.contains("wellbeing", ignoreCase = true) ||
            pkg.contains("routines", ignoreCase = true) ||
            pkg.contains("zenmode", ignoreCase = true)
    }

    override fun onDestroy() {
        listenerScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val WELLBEING_PKG = "com.google.android.apps.wellbeing"

        private val WATCHED_SYSTEM_PACKAGES = setOf(
            WELLBEING_PKG,
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.samsung.android.app.routines",
            "com.xiaomi.misettings"
        )
    }
}

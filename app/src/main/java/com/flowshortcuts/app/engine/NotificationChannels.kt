package com.flowshortcuts.app.engine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

object NotificationChannels {
    const val CHANNEL_FOCUS_STATUS = "focus_status_channel"
    const val CHANNEL_SHORTCUT_OUTPUT = "shortcut_output_channel"
    const val CHANNEL_AUTOMATION_MONITOR = "automation_monitor_channel"

    const val NOTIF_ID_ACTIVE_FOCUS = 1001
    const val NOTIF_ID_MONITOR_SERVICE = 1002

    fun ensureCreated(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val focusChannel = NotificationChannel(
            CHANNEL_FOCUS_STATUS,
            "專注模式狀態",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "顯示目前啟用中的專注模式與快速還原日常按鈕"
            setShowBadge(false)
        }

        val shortcutChannel = NotificationChannel(
            CHANNEL_SHORTCUT_OUTPUT,
            "捷徑與自動化通知",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "顯示由捷徑動作或自動化規則發出的自訂通知"
        }

        val monitorChannel = NotificationChannel(
            CHANNEL_AUTOMATION_MONITOR,
            "背景自動化監聽服務",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "持續監聽插拔充電器、電量變化與系統勿擾連動"
            setShowBadge(false)
        }

        nm.createNotificationChannels(listOf(focusChannel, shortcutChannel, monitorChannel))
    }
}

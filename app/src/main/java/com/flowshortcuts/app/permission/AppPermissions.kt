package com.flowshortcuts.app.permission

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.pm.PackageInfoCompat
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.engine.SystemPermissionHelper
import com.flowshortcuts.app.model.ActionType

/**
 * 需要手機允許的全部項目。每次更新後第一次打開 App 時檢查一次，缺的一次列出來（[PermissionActivity]）。
 * 只列有在用的功能；以後新功能要用手機權限，一定要在 [all] 加一項。
 */
object AppPermissions {
    data class Item(
        val key: String,
        /** 和系統設定頁上的名稱接近，才找得到 */
        val title: String,
        val why: String,
        val on: Boolean,
        /** 手機會跳視窗問的；空的 = 只能到設定頁打開開關 */
        val ask: List<String>,
        val settings: Intent,
        /** 使用者說不需要，不用再提醒 */
        val ignored: Boolean,
    )

    suspend fun all(context: Context): List<Item> {
        val prefs = prefs(context)
        val pkg = Uri.parse("package:${context.packageName}")
        val now = SystemPermissionHelper.checkAll(context)
        val state = AppRepository.getInstance(context).getSnapshot()
        return buildList {
            fun item(
                key: String, title: String, why: String, on: Boolean, ask: List<String> = emptyList(),
                page: Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg),
            ) = add(Item(key, title, why, on, ask, page, prefs.getBoolean("ignored_$key", false)))

            item("dnd", "模式／零打擾存取權", "把專注模式放進控制中心的「模式」，並同步零打擾", now.dndGranted,
                page = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            item("listener", "通知存取權", "手機切換專注或就寢模式時，馬上換桌布。如果顯示「受限制的設定」：設定 → 應用程式 → Flow 捷徑 → 右上角 ⋮ → 允許受限制的設定",
                now.notificationListenerGranted, page = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            if (Build.VERSION.SDK_INT >= 31) {
                item("alarm", "鬧鐘和提醒", "排程準時切換", now.exactAlarmGranted, page = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg))
            }
            item("notifications", "通知", "捷徑的通知，以及狀態列的「結束專注」按鈕", NotificationManagerCompat.from(context).areNotificationsEnabled(),
                if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList(),
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            item("battery", "電池：不受省電限制", "手機休眠時，也能準時換桌布", now.batteryUnrestricted,
                page = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
            val placeSchedule = state.schedules.any { it.enabled && it.usesLocation }
            val hereShortcuts = state.shortcuts.filter { s -> s.actions.any { it.usesCurrentLocation } }.map { it.id }
            // 專注模式或自動化會在沒打開 App 時跑捷徑
            val hereInBackground = state.automations.any { it.enabled && it.runShortcutId in hereShortcuts } ||
                state.focusModes.any { it.onEnterShortcutId in hereShortcuts || it.onExitShortcutId in hereShortcuts }
            if (placeSchedule || hereShortcuts.isNotEmpty()) {
                val why = listOfNotNull(
                    "到了指定地點自動切換".takeIf { placeSchedule },
                    "捷徑裡從現在位置查路程或天氣".takeIf { hereShortcuts.isNotEmpty() },
                ).joinToString("、")
                item("location", "位置", why, now.foregroundLocationGranted,
                    listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                // 手機規定要先允許「位置」，才能再要「一律允許」
                if ((placeSchedule || hereInBackground) && now.foregroundLocationGranted && Build.VERSION.SDK_INT >= 29) {
                    item("background", "位置：一律允許", "沒打開 App 時，也能" + (if (placeSchedule) "依地點切換" else "從現在位置查路程或天氣"), now.backgroundLocationGranted,
                        listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                }
            }
            if (state.shortcuts.any { s -> s.actions.any { it.type == ActionType.SET_BRIGHTNESS } }) {
                item("write", "修改系統設定", "捷徑裡的「調整螢幕亮度」", now.writeSettingsGranted, page = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg))
            }
            item("install", "安裝不明應用程式", "直接在 App 裡更新到新版", context.packageManager.canRequestPackageInstalls(),
                page = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkg))
        }
    }

    /** 沒開的，不含使用者說不需要的 */
    suspend fun missing(context: Context) = all(context).filter { !it.on && !it.ignored }

    /** 這一版還沒看過的話，回傳缺幾個；看過了、或都開好了 = 0 */
    suspend fun due(context: Context): Int {
        if (prefs(context).getLong("checkedVersion", 0) == version(context)) return 0
        return missing(context).size.also { if (it == 0) markSeen(context) }
    }

    fun markSeen(context: Context) = prefs(context).edit().putLong("checkedVersion", version(context)).apply()

    fun setIgnored(context: Context, key: String, ignored: Boolean) =
        prefs(context).edit().putBoolean("ignored_$key", ignored).apply()

    fun open(context: Context) = context.startActivity(Intent(context, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun prefs(context: Context) = context.getSharedPreferences("app_permissions", Context.MODE_PRIVATE)

    private fun version(context: Context): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
}

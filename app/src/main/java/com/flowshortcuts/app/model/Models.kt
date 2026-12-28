package com.flowshortcuts.app.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class DndFilterMode(val label: String, val description: String) {
    UNCHANGED("不變更勿擾", "保留系統目前的通知與勿擾狀態"),
    ALL("允許所有通知", "關閉系統勿擾模式，正常接收來電與通知"),
    PRIORITY("僅限優先通知 (勿擾)", "開啟系統勿擾，僅允許星號聯絡人與優先通知"),
    ALARMS("僅允許鬧鐘", "阻擋所有通知與來電，但保留系統鬧鐘響鈴"),
    NONE("完全靜音", "阻擋所有聲音、震動與視覺干擾")
}

@Serializable
enum class WallpaperTarget(val label: String) {
    BOTH("主畫面與鎖定畫面共用"),
    SEPARATE("主畫面與鎖定畫面分別設定"),
    HOME_ONLY("僅更換主畫面"),
    LOCK_ONLY("僅更換鎖定畫面"),
    NONE("不更換桌布")
}

@Serializable
enum class PresetWallpaperTheme(
    val id: String,
    val title: String,
    val subtitle: String,
    val primaryColorHex: Long,
    val secondaryColorHex: Long,
    val accentColorHex: Long
) {
    MINIMAL_DAYLIGHT(
        id = "preset:minimal_daylight",
        title = "晨光極簡",
        subtitle = "柔和天空藍與雲霧白，適合日常預設模式",
        primaryColorHex = 0xFF1E3A8A,
        secondaryColorHex = 0xFF3B82F6,
        accentColorHex = 0xFF93C5FD
    ),
    AURORA_WORK(
        id = "preset:aurora_work",
        title = "極光靛藍",
        subtitle = "沉穩深靛色搭配幾何科技光暈，幫助高度專注工作",
        primaryColorHex = 0xFF0F172A,
        secondaryColorHex = 0xFF312E81,
        accentColorHex = 0xFF6366F1
    ),
    MIDNIGHT_SLEEP(
        id = "preset:midnight_sleep",
        title = "靜謐午夜星空",
        subtitle = "OLED 純黑護眼低藍光微星點，適合夜間與睡眠",
        primaryColorHex = 0xFF030712,
        secondaryColorHex = 0xFF111827,
        accentColorHex = 0xFF4C1D95
    ),
    WARM_READING(
        id = "preset:warm_reading",
        title = "琥珀暖陽書頁",
        subtitle = "溫潤大地木質與暖琥珀漸層，適合閱讀與思考",
        primaryColorHex = 0xFF291D12,
        secondaryColorHex = 0xFF78350F,
        accentColorHex = 0xFFD97706
    ),
    EMERALD_PERSONAL(
        id = "preset:emerald_personal",
        title = "森林松石綠",
        subtitle = "舒緩療癒深森綠與青玉光影，適合下班個人時光",
        primaryColorHex = 0xFF062C22,
        secondaryColorHex = 0xFF065F46,
        accentColorHex = 0xFF10B981
    ),
    CYBER_FITNESS(
        id = "preset:cyber_fitness",
        title = "動能珊瑚橘",
        subtitle = "充滿活力的緋紅與珊瑚流線，適合運動與健身",
        primaryColorHex = 0xFF2A0A18,
        secondaryColorHex = 0xFF9D174D,
        accentColorHex = 0xFFF43F5E
    );

    companion object {
        fun fromUri(uri: String?): PresetWallpaperTheme? =
            entries.firstOrNull { it.id == uri }
    }
}

@Serializable
data class FocusMode(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val subtitle: String = "",
    val iconName: String = "Bedtime",
    val colorHex: Long = 0xFF6366F1,
    val dndMode: DndFilterMode = DndFilterMode.PRIORITY,
    val wallpaperTarget: WallpaperTarget = WallpaperTarget.BOTH,
    val homeWallpaperUri: String? = PresetWallpaperTheme.AURORA_WORK.id,
    val lockWallpaperUri: String? = PresetWallpaperTheme.AURORA_WORK.id,
    val autoVolumePercent: Int? = null,
    val onEnterShortcutId: String? = null,
    val onExitShortcutId: String? = null,
    val isBuiltInDefault: Boolean = false,
    /** 是否為直接綁定 Pixel 控制中心最上方原生「⊖ 零打擾」按鈕的內建連動模式 */
    val isBuiltInPixelDnd: Boolean = false,
    /** 是否嵌入註冊至 Google Pixel / Android 系統原生的「模式 (Modes)」控制中心選單 */
    val embedInSystemModes: Boolean = true,
    /** Android NotificationManager 配發的 AutomaticZenRule ID */
    val systemZenRuleId: String? = null,
    /** Android 15 (Pixel) 原生 ZenDeviceEffects 護眼視覺效果 */
    val pixelGrayscale: Boolean = false,
    val pixelDimWallpaper: Boolean = false,
    val pixelDarkTheme: Boolean = false
)

@Serializable
enum class ScheduleTriggerMode(val label: String, val shortTag: String) {
    TIME_ONLY("時間排程", "時間"),
    LOCATION_ONLY("即時定位排程", "定位"),
    TIME_AND_LOCATION("時間 ＋ 定位雙重確認", "時間+定位")
}

@Serializable
data class FocusSchedule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val focusModeId: String,
    val triggerMode: ScheduleTriggerMode = ScheduleTriggerMode.TIME_ONLY,
    val startHour: Int = 9,
    val startMinute: Int = 0,
    val endHour: Int = 18,
    val endMinute: Int = 0,
    /** 1 = 週一, 2 = 週二 ... 7 = 週日 (對應 java.time.DayOfWeek.value) */
    val daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5),
    /** 地點定位排程參數 */
    val locationName: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radiusMeters: Int = 250,
    val enabled: Boolean = true,
    val revertToDefaultOnEnd: Boolean = true
) {
    val usesTime: Boolean
        get() = triggerMode == ScheduleTriggerMode.TIME_ONLY ||
            triggerMode == ScheduleTriggerMode.TIME_AND_LOCATION

    val usesLocation: Boolean
        get() = triggerMode == ScheduleTriggerMode.LOCATION_ONLY ||
            triggerMode == ScheduleTriggerMode.TIME_AND_LOCATION

    val hasValidCoordinates: Boolean
        get() = latitude != null && longitude != null
}

@Serializable
enum class ActionType(
    val title: String,
    val category: String,
    val iconName: String,
    val badgeColorHex: Long
) {
    SET_FOCUS_MODE("切換專注模式", "專注與桌布", "CenterFocusStrong", 0xFF6366F1),
    SET_WALLPAPER("更換手機桌布", "專注與桌布", "Wallpaper", 0xFF8B5CF6),
    SET_DND("設定勿擾模式", "系統控制", "DoNotDisturbOn", 0xFFEC4899),
    SET_VOLUME("調整系統音量", "系統控制", "VolumeUp", 0xFF3B82F6),
    SET_BRIGHTNESS("調整螢幕亮度", "系統控制", "Brightness6", 0xFFF59E0B),
    TOGGLE_FLASHLIGHT("開關手電筒", "系統控制", "FlashlightOn", 0xFFEAB308),
    VIBRATE("震動回饋", "系統控制", "Vibration", 0xFF14B8A6),
    OPEN_SYSTEM_SETTINGS("開啟系統設定面板", "系統控制", "Settings", 0xFF64748B),
    LAUNCH_APP("開啟指定 App", "啟動與連線", "Apps", 0xFF10B981),
    OPEN_URL("開啟網址 / Deep Link", "啟動與連線", "OpenInBrowser", 0xFF0EA5E9),
    HTTP_REQUEST("發送 HTTP API 請求", "啟動與連線", "CloudSync", 0xFF06B6D4),
    GET_ROUTE("查路程要多久", "Google 地圖", "Directions", 0xFF4285F4),
    GET_WEATHER("查天氣與降雨機率", "Google 地圖", "Umbrella", 0xFF0284C7),
    SHOW_NOTIFICATION("發送自訂通知", "通知與文字", "NotificationsActive", 0xFFF43F5E),
    SHOW_TOAST("顯示底部提示訊息", "通知與文字", "ChatBubble", 0xFFA855F7),
    SPEAK_TEXT("語音朗讀文字 (TTS)", "通知與文字", "RecordVoiceOver", 0xFFF97316),
    SET_CLIPBOARD("寫入文字至剪貼簿", "通知與文字", "ContentCopy", 0xFF22C55E),
    DELAY("等待 / 延遲秒數", "流程邏輯", "Schedule", 0xFF94A3B8),
    IF_CONDITION("條件判斷 (If / Else)", "流程邏輯", "AccountTree", 0xFFEF4444)
}

@Serializable
enum class ConditionType(val label: String, val valueHint: String) {
    BATTERY_BELOW("目前電量低於 (%)", "例如：30"),
    BATTERY_ABOVE("目前電量高於 (%)", "例如：80"),
    IS_CHARGING("手機正在充電中", "不需填寫數值"),
    TIME_BETWEEN("目前時間介於區間 (HH:mm-HH:mm)", "例如：22:00-07:00"),
    ACTIVE_FOCUS_IS("目前專注模式 ID 為", "例如：work 或 sleep"),
    LAST_OUTPUT_CONTAINS("上一步輸出包含關鍵字", "例如：200 或 ok"),
    LAST_NUMBER_ABOVE("上一步的數字高於", "例如：30（路程幾分鐘，或降雨機率幾 %）")
}

@Serializable
data class ShortcutAction(
    val id: String = UUID.randomUUID().toString(),
    val type: ActionType,
    val params: Map<String, String> = emptyMap()
) {
    /** 跑這一步時要不要讀現在位置（查路程沒填出發地、查天氣沒填地點） */
    val usesCurrentLocation: Boolean
        get() = when (type) {
            ActionType.GET_ROUTE -> params["origin"].isNullOrBlank()
            ActionType.GET_WEATHER -> params["place"].isNullOrBlank()
            else -> false
        }
}

@Serializable
data class Shortcut(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    val iconName: String = "Bolt",
    val colorHex: Long = 0xFF6366F1,
    val actions: List<ShortcutAction> = emptyList()
)

@Serializable
enum class AutomationTriggerType(val title: String, val subtitle: String, val iconName: String) {
    TIME_OF_DAY("特定時間排程", "在指定的時間與星期自動執行", "Schedule"),
    FOCUS_ENTER("啟動專注模式時", "當切換進入指定的專注模式時觸發", "Bedtime"),
    FOCUS_EXIT("離開專注模式時", "當結束指定的專注模式時觸發", "WbSunny"),
    CHARGER_CONNECTED("接上充電器時", "插上電源線或無線充電盤時自動執行", "BatteryChargingFull"),
    CHARGER_DISCONNECTED("拔除充電器時", "離開充電狀態時自動執行", "PowerOff"),
    BATTERY_LOW("電量低於設定百分比時", "電量下降跨越門檻時自動執行", "BatteryAlert"),
    SYSTEM_DND_CHANGED("系統勿擾模式變更時", "從手機控制中心手動切換勿擾時觸發", "DoNotDisturbOn")
}

@Serializable
data class AutomationRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val enabled: Boolean = true,
    val triggerType: AutomationTriggerType,
    val hour: Int = 8,
    val minute: Int = 0,
    val daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7),
    val targetFocusModeId: String = "work",
    val batteryThreshold: Int = 25,
    val whenSystemDndOn: Boolean = true,
    /** 觸發後可選擇執行某條捷徑，或直接切換專注模式（兩者可單選或同時配置） */
    val runShortcutId: String? = null,
    val applyFocusModeId: String? = null
)

@Serializable
data class ExecutionLog(
    val id: String = UUID.randomUUID().toString(),
    val timestampMillis: Long = System.currentTimeMillis(),
    val source: String,
    val title: String,
    val detail: String,
    val success: Boolean = true
)

@Serializable
data class SystemModeMapping(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    /** 以逗號分隔的比對關鍵字（比對 Pixel 系統模式名稱或 Google 數位健康狀態通知標題） */
    val keywordsCsv: String,
    /** 選填：限定系統套件名稱，留空代表比對所有系統模式與數位健康套件 */
    val packageFilterCsv: String = "com.google.android.apps.wellbeing,android,com.android.systemui",
    val targetFocusModeId: String,
    val revertOnEnd: Boolean = true,
    val enabled: Boolean = true
)

@Serializable
data class AppPersistedState(
    val activeFocusModeId: String = "default",
    val syncWithSystemDnd: Boolean = true,
    /** 當點選 Pixel 控制中心最上方原生「⊖ 零打擾」按鈕時，自動套用的專注桌布模式 ID（預設即為「零打擾」專屬桌布） */
    val systemDndFallbackFocusModeId: String = "pixel_dnd",
    /** 是否將 App 內的專注模式自動註冊嵌入至 Pixel / Android 原生「模式 (Modes)」控制中心選單 */
    val embedModesInAndroidSystem: Boolean = true,
    val backgroundMonitorEnabled: Boolean = false,
    val focusModes: List<FocusMode> = DefaultSeeds.focusModes(),
    val schedules: List<FocusSchedule> = DefaultSeeds.schedules(),
    val shortcuts: List<Shortcut> = DefaultSeeds.shortcuts(),
    val automations: List<AutomationRule> = DefaultSeeds.automations(),
    val systemModeMappings: List<SystemModeMapping> = DefaultSeeds.systemModeMappings(),
    val recentSystemSignals: List<String> = emptyList(),
    val lastKnownLat: Double? = null,
    val lastKnownLon: Double? = null,
    val lastKnownLocationLabel: String? = null,
    val lastLocationCheckMillis: Long = 0L,
    val logs: List<ExecutionLog> = emptyList()
)

object DefaultSeeds {
    fun pixelDndFocusMode(): FocusMode = FocusMode(
        id = "pixel_dnd",
        name = "零打擾",
        subtitle = "直接連動 Pixel 控制中心最上方「⊖ 零打擾」按鈕雙向換桌布",
        iconName = "DoNotDisturbOn",
        colorHex = 0xFFEC4899,
        dndMode = DndFilterMode.PRIORITY,
        wallpaperTarget = WallpaperTarget.BOTH,
        homeWallpaperUri = PresetWallpaperTheme.MIDNIGHT_SLEEP.id,
        lockWallpaperUri = PresetWallpaperTheme.MIDNIGHT_SLEEP.id,
        isBuiltInDefault = false,
        isBuiltInPixelDnd = true,
        embedInSystemModes = false
    )

    fun focusModes(): List<FocusMode> = listOf(
        FocusMode(
            id = "default",
            name = "日常預設",
            subtitle = "專注模式結束時自動還原的日常桌布與通知狀態",
            iconName = "WbSunny",
            colorHex = 0xFF3B82F6,
            dndMode = DndFilterMode.ALL,
            wallpaperTarget = WallpaperTarget.BOTH,
            homeWallpaperUri = PresetWallpaperTheme.MINIMAL_DAYLIGHT.id,
            lockWallpaperUri = PresetWallpaperTheme.MINIMAL_DAYLIGHT.id,
            isBuiltInDefault = true,
            embedInSystemModes = false
        ),
        pixelDndFocusMode(),
        FocusMode(
            id = "work",
            name = "工作專注",
            subtitle = "極光靛藍桌布 + 僅限優先通知，減少分心",
            iconName = "Work",
            colorHex = 0xFF6366F1,
            dndMode = DndFilterMode.PRIORITY,
            wallpaperTarget = WallpaperTarget.BOTH,
            homeWallpaperUri = PresetWallpaperTheme.AURORA_WORK.id,
            lockWallpaperUri = PresetWallpaperTheme.AURORA_WORK.id,
            autoVolumePercent = 25,
            embedInSystemModes = true
        ),
        FocusMode(
            id = "sleep",
            name = "睡眠模式",
            subtitle = "純黑護眼星空桌布 + 僅允許鬧鐘響鈴",
            iconName = "Bedtime",
            colorHex = 0xFF8B5CF6,
            dndMode = DndFilterMode.ALARMS,
            wallpaperTarget = WallpaperTarget.BOTH,
            homeWallpaperUri = PresetWallpaperTheme.MIDNIGHT_SLEEP.id,
            lockWallpaperUri = PresetWallpaperTheme.MIDNIGHT_SLEEP.id,
            autoVolumePercent = 0,
            embedInSystemModes = true,
            pixelDimWallpaper = true,
            pixelDarkTheme = true
        ),
        FocusMode(
            id = "reading",
            name = "深度閱讀",
            subtitle = "琥珀暖陽書頁桌布 + 阻擋一般干擾",
            iconName = "MenuBook",
            colorHex = 0xFFD97706,
            dndMode = DndFilterMode.PRIORITY,
            wallpaperTarget = WallpaperTarget.BOTH,
            homeWallpaperUri = PresetWallpaperTheme.WARM_READING.id,
            lockWallpaperUri = PresetWallpaperTheme.WARM_READING.id
        ),
        FocusMode(
            id = "personal",
            name = "個人時光",
            subtitle = "療癒森林松石綠桌布 + 正常通知但保有生活儀式感",
            iconName = "SelfImprovement",
            colorHex = 0xFF10B981,
            dndMode = DndFilterMode.ALL,
            wallpaperTarget = WallpaperTarget.BOTH,
            homeWallpaperUri = PresetWallpaperTheme.EMERALD_PERSONAL.id,
            lockWallpaperUri = PresetWallpaperTheme.EMERALD_PERSONAL.id
        ),
        FocusMode(
            id = "fitness",
            name = "運動健身",
            subtitle = "動能珊瑚紅桌布 + 提高媒體音樂音量",
            iconName = "FitnessCenter",
            colorHex = 0xFFF43F5E,
            dndMode = DndFilterMode.PRIORITY,
            wallpaperTarget = WallpaperTarget.BOTH,
            homeWallpaperUri = PresetWallpaperTheme.CYBER_FITNESS.id,
            lockWallpaperUri = PresetWallpaperTheme.CYBER_FITNESS.id,
            autoVolumePercent = 70
        )
    )

    fun schedules(): List<FocusSchedule> = listOf(
        FocusSchedule(
            id = "sched_weekday_work",
            name = "平日上班專注",
            focusModeId = "work",
            startHour = 9,
            startMinute = 0,
            endHour = 18,
            endMinute = 0,
            daysOfWeek = setOf(1, 2, 3, 4, 5),
            enabled = false,
            revertToDefaultOnEnd = true
        ),
        FocusSchedule(
            id = "sched_night_sleep",
            name = "夜間自動睡眠護眼",
            focusModeId = "sleep",
            startHour = 23,
            startMinute = 0,
            endHour = 7,
            endMinute = 0,
            daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7),
            enabled = false,
            revertToDefaultOnEnd = true
        ),
        FocusSchedule(
            id = "sched_weekend_reading",
            name = "週末午後閱讀",
            focusModeId = "reading",
            startHour = 14,
            startMinute = 0,
            endHour = 16,
            endMinute = 30,
            daysOfWeek = setOf(6, 7),
            enabled = false,
            revertToDefaultOnEnd = true
        )
    )

    fun shortcuts(): List<Shortcut> = listOf(
        Shortcut(
            id = "sc_deep_work",
            name = "一鍵進入深度工作",
            description = "切換工作專注與桌布、降低音量並發送專注提醒",
            iconName = "Work",
            colorHex = 0xFF6366F1,
            actions = listOf(
                ShortcutAction(
                    type = ActionType.SET_FOCUS_MODE,
                    params = mapOf("focusModeId" to "work")
                ),
                ShortcutAction(
                    type = ActionType.SET_VOLUME,
                    params = mapOf("stream" to "MUSIC", "percent" to "20")
                ),
                ShortcutAction(
                    type = ActionType.VIBRATE,
                    params = mapOf("pattern" to "DOUBLE")
                ),
                ShortcutAction(
                    type = ActionType.SHOW_NOTIFICATION,
                    params = mapOf(
                        "title" to "已啟動深度工作模式",
                        "message" to "時間 {{time}}，桌布與勿擾模式已就緒，開始高效專注！"
                    )
                )
            )
        ),
        Shortcut(
            id = "sc_goodnight",
            name = "晚安就寢儀式",
            description = "換上純黑星空桌布、開啟鬧鐘專用勿擾並調暗亮度",
            iconName = "Bedtime",
            colorHex = 0xFF8B5CF6,
            actions = listOf(
                ShortcutAction(
                    type = ActionType.SET_FOCUS_MODE,
                    params = mapOf("focusModeId" to "sleep")
                ),
                ShortcutAction(
                    type = ActionType.SET_BRIGHTNESS,
                    params = mapOf("percent" to "10")
                ),
                ShortcutAction(
                    type = ActionType.SPEAK_TEXT,
                    params = mapOf("text" to "晚安，睡眠模式與護眼桌布已開啟，目前電量百分之 {{battery}}")
                )
            )
        ),
        Shortcut(
            id = "sc_smart_battery",
            name = "智慧電量判斷 (If/Else)",
            description = "若電量低於 35% 自動換上純黑省電桌布並提醒充電，否則恢復日常",
            iconName = "BatteryChargingFull",
            colorHex = 0xFF10B981,
            actions = listOf(
                ShortcutAction(
                    type = ActionType.IF_CONDITION,
                    params = mapOf(
                        "conditionType" to ConditionType.BATTERY_BELOW.name,
                        "conditionValue" to "35",
                        "thenActionType" to ActionType.SET_WALLPAPER.name,
                        "thenParam1" to PresetWallpaperTheme.MIDNIGHT_SLEEP.id,
                        "thenParam2" to "BOTH",
                        "elseActionType" to ActionType.SHOW_TOAST.name,
                        "elseParam1" to "目前電量充足 ({{battery}}%)，無須進入省電桌布",
                        "elseParam2" to ""
                    )
                ),
                ShortcutAction(
                    type = ActionType.SHOW_NOTIFICATION,
                    params = mapOf(
                        "title" to "智慧電量巡檢完成",
                        "message" to "目前電量：{{battery}}% | 執行時間：{{time}}"
                    )
                )
            )
        ),
        Shortcut(
            id = "sc_restore_daylight",
            name = "下班還原日常模式",
            description = "結束專注並恢復日常晨光桌布與正常通知音量",
            iconName = "WbSunny",
            colorHex = 0xFF0EA5E9,
            actions = listOf(
                ShortcutAction(
                    type = ActionType.SET_FOCUS_MODE,
                    params = mapOf("focusModeId" to "default")
                ),
                ShortcutAction(
                    type = ActionType.SET_VOLUME,
                    params = mapOf("stream" to "RING", "percent" to "70")
                ),
                ShortcutAction(
                    type = ActionType.SHOW_TOAST,
                    params = mapOf("message" to "辛苦了！已切換回日常預設桌布與通知")
                )
            )
        ),
        Shortcut(
            id = "sc_flashlight_toggle",
            name = "快速手電筒開關",
            description = "一鍵切換相機補光燈並產生短震動回饋",
            iconName = "FlashlightOn",
            colorHex = 0xFFEAB308,
            actions = listOf(
                ShortcutAction(
                    type = ActionType.TOGGLE_FLASHLIGHT,
                    params = mapOf("state" to "TOGGLE")
                ),
                ShortcutAction(
                    type = ActionType.VIBRATE,
                    params = mapOf("pattern" to "SHORT")
                )
            )
        ),
        Shortcut(
            id = "sc_morning_brief",
            name = "早安資訊播報",
            description = "切回日常桌布並語音播報現在時間與電量",
            iconName = "RecordVoiceOver",
            colorHex = 0xFFF43F5E,
            actions = listOf(
                ShortcutAction(
                    type = ActionType.SET_FOCUS_MODE,
                    params = mapOf("focusModeId" to "default")
                ),
                ShortcutAction(
                    type = ActionType.SPEAK_TEXT,
                    params = mapOf("text" to "早安！現在時間是 {{time}}，手機電量百分之 {{battery}}，祝你有美好的一天。")
                )
            )
        )
    )

    fun automations(): List<AutomationRule> = listOf(
        AutomationRule(
            id = "auto_charger_in",
            name = "接上充電器自動播報電量",
            enabled = false,
            triggerType = AutomationTriggerType.CHARGER_CONNECTED,
            runShortcutId = "sc_smart_battery"
        ),
        AutomationRule(
            id = "auto_low_battery_dark",
            name = "低電量自動切換睡眠黑桌布",
            enabled = false,
            triggerType = AutomationTriggerType.BATTERY_LOW,
            batteryThreshold = 20,
            applyFocusModeId = "sleep"
        ),
        AutomationRule(
            id = "auto_morning_730",
            name = "平日早晨 07:30 自動早安與日常桌布",
            enabled = false,
            triggerType = AutomationTriggerType.TIME_OF_DAY,
            hour = 7,
            minute = 30,
            daysOfWeek = setOf(1, 2, 3, 4, 5),
            runShortcutId = "sc_morning_brief"
        )
    )

    fun systemModeMappings(): List<SystemModeMapping> = listOf(
        SystemModeMapping(
            id = "map_pixel_wellbeing_focus",
            label = "Google 數位健康「專注模式」",
            keywordsCsv = "專注模式,Focus mode,工作,Work",
            packageFilterCsv = "com.google.android.apps.wellbeing,android,com.android.systemui",
            targetFocusModeId = "work",
            revertOnEnd = true,
            enabled = true
        ),
        SystemModeMapping(
            id = "map_pixel_bedtime",
            label = "Pixel 原生 / 數位健康「就寢模式」",
            keywordsCsv = "就寢,睡眠,Bedtime,Sleep",
            packageFilterCsv = "com.google.android.apps.wellbeing,android,com.android.systemui",
            targetFocusModeId = "sleep",
            revertOnEnd = true,
            enabled = true
        ),
        SystemModeMapping(
            id = "map_pixel_reading",
            label = "Pixel 系統模式「閱讀 / 沉浸」",
            keywordsCsv = "閱讀,看書,Reading,Immersive",
            packageFilterCsv = "",
            targetFocusModeId = "reading",
            revertOnEnd = true,
            enabled = true
        ),
        SystemModeMapping(
            id = "map_pixel_fitness",
            label = "Pixel 系統模式「運動 / 健身」",
            keywordsCsv = "運動,健身,Workout,Fitness",
            packageFilterCsv = "",
            targetFocusModeId = "fitness",
            revertOnEnd = true,
            enabled = true
        )
    )
}


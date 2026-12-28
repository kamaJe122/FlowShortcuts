package com.flowshortcuts.app.engine

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.flowshortcuts.app.R
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.model.ActionType
import com.flowshortcuts.app.model.ConditionType
import com.flowshortcuts.app.model.DndFilterMode
import com.flowshortcuts.app.model.PresetWallpaperTheme
import com.flowshortcuts.app.model.Shortcut
import com.flowshortcuts.app.model.ShortcutAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume

data class StepExecutionProgress(
    val stepIndex: Int,
    val totalSteps: Int,
    val actionTitle: String,
    val outputMessage: String,
    val completed: Boolean
)

object ShortcutRunner {

    @Volatile
    private var torchEnabledState: Boolean = false

    suspend fun runShortcutById(
        context: Context,
        shortcutId: String,
        source: String,
        allowFocusSwitch: Boolean = true,
        onProgress: (suspend (StepExecutionProgress) -> Unit)? = null
    ): Result<String> {
        val repo = AppRepository.getInstance(context.applicationContext)
        val state = repo.getSnapshot()
        val shortcut = state.shortcuts.firstOrNull { it.id == shortcutId }
            ?: return Result.failure(IllegalArgumentException("找不到捷徑 ID: $shortcutId"))
        return runShortcut(context, shortcut, source, allowFocusSwitch, onProgress)
    }

    suspend fun runShortcut(
        context: Context,
        shortcut: Shortcut,
        source: String,
        allowFocusSwitch: Boolean = true,
        onProgress: (suspend (StepExecutionProgress) -> Unit)? = null
    ): Result<String> {
        val appContext = context.applicationContext
        val repo = AppRepository.getInstance(appContext)
        var lastOutput = ""
        val stepOutputs = mutableListOf<String>()

        if (shortcut.actions.isEmpty()) {
            return Result.success("此捷徑尚無任何動作步驟")
        }

        for ((idx, action) in shortcut.actions.withIndex()) {
            onProgress?.invoke(
                StepExecutionProgress(
                    stepIndex = idx + 1,
                    totalSteps = shortcut.actions.size,
                    actionTitle = action.type.title,
                    outputMessage = "執行中...",
                    completed = false
                )
            )

            val output = runCatching {
                executeSingleAction(
                    context = appContext,
                    action = action,
                    lastOutput = lastOutput,
                    allowFocusSwitch = allowFocusSwitch
                )
            }.getOrElse { err ->
                val failMsg = "步驟 ${idx + 1} (${action.type.title}) 失敗: ${err.message}"
                repo.appendLog(source, "捷徑「${shortcut.name}」中斷", failMsg, success = false)
                return Result.failure(RuntimeException(failMsg, err))
            }

            lastOutput = output
            stepOutputs += "${idx + 1}. ${action.type.title}：$output"

            onProgress?.invoke(
                StepExecutionProgress(
                    stepIndex = idx + 1,
                    totalSteps = shortcut.actions.size,
                    actionTitle = action.type.title,
                    outputMessage = output,
                    completed = true
                )
            )
        }

        val summary = stepOutputs.joinToString(" | ")
        repo.appendLog(
            source = source,
            title = "執行捷徑「${shortcut.name}」(${shortcut.actions.size} 步)",
            detail = summary,
            success = true
        )
        return Result.success(summary)
    }

    private suspend fun executeSingleAction(
        context: Context,
        action: ShortcutAction,
        lastOutput: String,
        allowFocusSwitch: Boolean
    ): String {
        val params = action.params
        return when (action.type) {
            ActionType.SET_FOCUS_MODE -> {
                val focusId = params["focusModeId"] ?: "work"
                if (!allowFocusSwitch) {
                    "已略過巢狀專注切換 ($focusId)"
                } else {
                    FocusModeManager.activateFocusMode(
                        context = context,
                        focusModeId = focusId,
                        source = "捷徑動作",
                        triggerLinkedShortcuts = false
                    ).getOrThrow()
                }
            }

            ActionType.SET_WALLPAPER -> {
                val uri = params["sourceUri"] ?: PresetWallpaperTheme.AURORA_WORK.id
                val target = params["target"] ?: "BOTH"
                WallpaperController.applyDirectWallpaper(context, uri, target).getOrThrow()
            }

            ActionType.SET_DND -> {
                val modeName = params["dndMode"] ?: DndFilterMode.PRIORITY.name
                val dnd = runCatching { DndFilterMode.valueOf(modeName) }
                    .getOrDefault(DndFilterMode.PRIORITY)
                FocusModeManager.applySystemDnd(context, dnd)
            }

            ActionType.SET_VOLUME -> {
                val streamName = params["stream"] ?: "MUSIC"
                val percent = (params["percent"]?.toIntOrNull() ?: 50).coerceIn(0, 100)
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val streamType = when (streamName.uppercase()) {
                    "RING" -> AudioManager.STREAM_RING
                    "ALARM" -> AudioManager.STREAM_ALARM
                    "NOTIFICATION" -> AudioManager.STREAM_NOTIFICATION
                    else -> AudioManager.STREAM_MUSIC
                }
                val maxVol = am.getStreamMaxVolume(streamType)
                val targetVol = ((maxVol * percent) / 100f).toInt().coerceIn(0, maxVol)
                runCatching {
                    am.setStreamVolume(streamType, targetVol, 0)
                    "已將 $streamName 音量設為 $percent%"
                }.getOrElse { "受限於勿擾狀態，無法變更該聲道音量" }
            }

            ActionType.SET_BRIGHTNESS -> {
                val percent = (params["percent"]?.toIntOrNull() ?: 50).coerceIn(1, 100)
                if (!Settings.System.canWrite(context)) {
                    "尚未授予「修改系統設定」權限，已略過亮度調整"
                } else {
                    val value255 = ((percent / 100f) * 255f).toInt().coerceIn(5, 255)
                    Settings.System.putInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                    Settings.System.putInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS,
                        value255
                    )
                    "螢幕亮度已調整為 $percent%"
                }
            }

            ActionType.TOGGLE_FLASHLIGHT -> {
                val mode = params["state"] ?: "TOGGLE"
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val cameraId = cm.cameraIdList.firstOrNull { id ->
                    cm.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return "此裝置無支援閃光燈鏡頭"

                val nextState = when (mode.uppercase()) {
                    "ON" -> true
                    "OFF" -> false
                    else -> !torchEnabledState
                }
                cm.setTorchMode(cameraId, nextState)
                torchEnabledState = nextState
                if (nextState) "手電筒已開啟" else "手電筒已關閉"
            }

            ActionType.VIBRATE -> {
                val pattern = params["pattern"] ?: "SHORT"
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                    vm.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                }
                val effect = when (pattern.uppercase()) {
                    "DOUBLE" -> VibrationEffect.createWaveform(longArrayOf(0, 90, 80, 120), -1)
                    "LONG" -> VibrationEffect.createOneShot(450, VibrationEffect.DEFAULT_AMPLITUDE)
                    else -> VibrationEffect.createOneShot(110, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vibrator.vibrate(effect)
                "已觸發震動 ($pattern)"
            }

            ActionType.OPEN_SYSTEM_SETTINGS -> {
                val panel = params["panel"] ?: "WIFI"
                val actionStr = when (panel.uppercase()) {
                    "BLUETOOTH" -> Settings.ACTION_BLUETOOTH_SETTINGS
                    "DISPLAY" -> Settings.ACTION_DISPLAY_SETTINGS
                    "SOUND" -> Settings.ACTION_SOUND_SETTINGS
                    "DND" -> Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS
                    else -> Settings.ACTION_WIFI_SETTINGS
                }
                val intent = Intent(actionStr).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                runCatching { context.startActivity(intent) }
                "已開啟系統設定 ($panel)"
            }

            ActionType.LAUNCH_APP -> {
                val pkg = params["packageName"].orEmpty().trim()
                val label = params["appName"].takeUnless { it.isNullOrBlank() } ?: pkg
                if (pkg.isEmpty()) error("未指定 App 套件名稱")
                val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
                    ?: error("找不到可啟動的 App: $label")
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                "已啟動 $label"
            }

            ActionType.OPEN_URL -> {
                val rawUrl = interpolateVariables(context, params["url"].orEmpty().trim(), lastOutput)
                val normalized = if (rawUrl.contains("://")) rawUrl else "https://$rawUrl"
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "已開啟連結 $normalized"
            }

            ActionType.HTTP_REQUEST -> {
                val urlStr = interpolateVariables(context, params["url"].orEmpty().trim(), lastOutput)
                val method = (params["method"] ?: "GET").uppercase()
                val body = interpolateVariables(context, params["body"].orEmpty(), lastOutput)
                performHttpRequest(urlStr, method, body)
            }

            ActionType.GET_ROUTE -> GoogleMaps(context).wayText(
                from = interpolateVariables(context, params["origin"].orEmpty(), lastOutput),
                to = interpolateVariables(context, params["destination"].orEmpty(), lastOutput),
                mode = TravelMode.of(params["mode"])
            )

            ActionType.GET_WEATHER -> GoogleMaps(context).weatherText(
                where = interpolateVariables(context, params["place"].orEmpty(), lastOutput),
                time = WeatherTime.of(params["time"])
            )

            ActionType.SHOW_NOTIFICATION -> {
                NotificationChannels.ensureCreated(context)
                val title = interpolateVariables(
                    context,
                    params["title"] ?: "Flow 捷徑通知",
                    lastOutput
                )
                val message = interpolateVariables(
                    context,
                    params["message"] ?: "執行完成",
                    lastOutput
                )
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notif = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_SHORTCUT_OUTPUT)
                    .setSmallIcon(R.drawable.ic_tile_focus)
                    .setContentTitle(title)
                    .setContentText(message)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                    .setAutoCancel(true)
                    .build()
                runCatching {
                    nm.notify((System.currentTimeMillis() % 50000 + 2000).toInt(), notif)
                }
                "已發送通知：$title"
            }

            ActionType.SHOW_TOAST -> {
                val message = interpolateVariables(
                    context,
                    params["message"] ?: "捷徑執行完成",
                    lastOutput
                )
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
                "已顯示提示：$message"
            }

            ActionType.SPEAK_TEXT -> {
                val text = interpolateVariables(
                    context,
                    params["text"] ?: "捷徑已執行",
                    lastOutput.removeSuffix(GoogleMaps.CREDIT) // 來源用看的就好，不用唸
                )
                speakTextOnce(context, text)
            }

            ActionType.SET_CLIPBOARD -> {
                val text = interpolateVariables(context, params["text"].orEmpty(), lastOutput)
                withContext(Dispatchers.Main) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("FlowShortcut", text))
                }
                "已複製至剪貼簿 (${text.take(24)})"
            }

            ActionType.DELAY -> {
                val seconds = (params["seconds"]?.toLongOrNull() ?: 2L).coerceIn(1L, 120L)
                delay(seconds * 1000L)
                "已等待 $seconds 秒"
            }

            ActionType.IF_CONDITION -> {
                val condType = runCatching {
                    ConditionType.valueOf(params["conditionType"] ?: ConditionType.BATTERY_BELOW.name)
                }.getOrDefault(ConditionType.BATTERY_BELOW)
                val condVal = params["conditionValue"].orEmpty().trim()
                val matched = evaluateCondition(context, condType, condVal, lastOutput)

                val branchTypeStr = if (matched) params["thenActionType"] else params["elseActionType"]
                val p1 = if (matched) params["thenParam1"].orEmpty() else params["elseParam1"].orEmpty()
                val p2 = if (matched) params["thenParam2"].orEmpty() else params["elseParam2"].orEmpty()

                if (branchTypeStr.isNullOrBlank() || branchTypeStr == "NONE") {
                    "條件 (${condType.label} = $matched)，分支無後續動作"
                } else {
                    val subType = runCatching { ActionType.valueOf(branchTypeStr) }.getOrNull()
                    if (subType == null || subType == ActionType.IF_CONDITION) {
                        "條件結果：$matched"
                    } else {
                        val subAction = buildBranchSubAction(subType, p1, p2)
                        val subOut = executeSingleAction(context, subAction, lastOutput, allowFocusSwitch)
                        "條件成立=$matched -> $subOut"
                    }
                }
            }
        }
    }

    private fun buildBranchSubAction(type: ActionType, p1: String, p2: String): ShortcutAction {
        val map = when (type) {
            ActionType.SET_FOCUS_MODE -> mapOf("focusModeId" to p1.ifBlank { "work" })
            ActionType.SET_WALLPAPER -> mapOf(
                "sourceUri" to p1.ifBlank { PresetWallpaperTheme.MIDNIGHT_SLEEP.id },
                "target" to p2.ifBlank { "BOTH" }
            )
            ActionType.SET_DND -> mapOf("dndMode" to p1.ifBlank { DndFilterMode.PRIORITY.name })
            ActionType.SET_VOLUME -> mapOf("stream" to "MUSIC", "percent" to p1.ifBlank { "30" })
            ActionType.SET_BRIGHTNESS -> mapOf("percent" to p1.ifBlank { "25" })
            ActionType.TOGGLE_FLASHLIGHT -> mapOf("state" to p1.ifBlank { "TOGGLE" })
            ActionType.SHOW_NOTIFICATION -> mapOf(
                "title" to p1.ifBlank { "條件觸發通知" },
                "message" to p2.ifBlank { "時間 {{time}}" }
            )
            ActionType.SHOW_TOAST -> mapOf("message" to p1.ifBlank { "條件已觸發" })
            ActionType.SPEAK_TEXT -> mapOf("text" to p1.ifBlank { "條件已觸發" })
            ActionType.OPEN_URL -> mapOf("url" to p1)
            ActionType.LAUNCH_APP -> mapOf("packageName" to p1, "appName" to p2)
            else -> mapOf("message" to p1)
        }
        return ShortcutAction(type = type, params = map)
    }

    private suspend fun evaluateCondition(
        context: Context,
        type: ConditionType,
        expected: String,
        lastOutput: String
    ): Boolean {
        return when (type) {
            ConditionType.BATTERY_BELOW -> {
                val threshold = expected.toIntOrNull() ?: 30
                readBatteryPercent(context) < threshold
            }

            ConditionType.BATTERY_ABOVE -> {
                val threshold = expected.toIntOrNull() ?: 80
                readBatteryPercent(context) > threshold
            }

            ConditionType.IS_CHARGING -> isDeviceCharging(context)

            ConditionType.TIME_BETWEEN -> {
                // 格式 HH:mm-HH:mm，支援跨午夜例如 22:00-07:00
                val parts = expected.split("-")
                if (parts.size != 2) return false
                val start = runCatching { LocalTime.parse(parts[0].trim()) }.getOrNull() ?: return false
                val end = runCatching { LocalTime.parse(parts[1].trim()) }.getOrNull() ?: return false
                val now = LocalTime.now()
                if (start <= end) {
                    !now.isBefore(start) && !now.isAfter(end)
                } else {
                    !now.isBefore(start) || !now.isAfter(end)
                }
            }

            ConditionType.ACTIVE_FOCUS_IS -> {
                val activeId = AppRepository.getInstance(context).getSnapshot().activeFocusModeId
                activeId.equals(expected, ignoreCase = true)
            }

            ConditionType.LAST_OUTPUT_CONTAINS -> {
                lastOutput.contains(expected, ignoreCase = true)
            }

            ConditionType.LAST_NUMBER_ABOVE -> {
                val threshold = expected.toDoubleOrNull() ?: return false
                (GoogleMaps.firstNumber(lastOutput) ?: return false) > threshold
            }
        }
    }

    private suspend fun performHttpRequest(
        urlStr: String,
        method: String,
        body: String
    ): String = withContext(Dispatchers.IO) {
        if (urlStr.isBlank()) error("HTTP URL 不可為空白")
        val normalized = if (urlStr.startsWith("http://") || urlStr.startsWith("https://")) {
            urlStr
        } else {
            "https://$urlStr"
        }
        val conn = (URL(normalized).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/json, text/plain, */*")
            if (method == "POST" || method == "PUT") {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if ((method == "POST" || method == "PUT") && body.isNotEmpty()) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body)
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val respText = stream?.bufferedReader()?.use { it.readText() }.orEmpty().take(300)
            "HTTP $code: ${respText.ifBlank { "(無回應內容)" }}"
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun speakTextOnce(context: Context, text: String): String =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                var ttsRef: TextToSpeech? = null
                ttsRef = TextToSpeech(context) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        ttsRef?.language = Locale.TAIWAN
                        ttsRef?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "flow_tts")
                        Handler(Looper.getMainLooper()).postDelayed({
                            ttsRef?.shutdown()
                        }, 8000L)
                        if (cont.isActive) cont.resume("已朗讀：${text.take(28)}")
                    } else {
                        ttsRef?.shutdown()
                        if (cont.isActive) cont.resume("此裝置未安裝中文 TTS 語音引擎")
                    }
                }
                cont.invokeOnCancellation { ttsRef?.shutdown() }
            }
        }

    private suspend fun interpolateVariables(
        context: Context,
        template: String,
        lastOutput: String
    ): String {
        if (!template.contains("{{")) return template
        val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
        val nowDate = LocalDate.now().toString()
        val battery = readBatteryPercent(context).toString()
        val state = AppRepository.getInstance(context).getSnapshot()
        val focusName = state.focusModes.firstOrNull { it.id == state.activeFocusModeId }?.name ?: "日常預設"
        val clip = withContext(Dispatchers.Main) {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            }.getOrDefault("")
        }

        return template
            .replace("{{time}}", nowTime)
            .replace("{{date}}", nowDate)
            .replace("{{battery}}", battery)
            .replace("{{focus_mode}}", focusName)
            .replace("{{clipboard}}", clip)
            .replace("{{last_output}}", lastOutput)
    }

    fun readBatteryPercent(context: Context): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val prop = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (prop in 0..100) return prop
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt() else 100
    }

    fun isDeviceCharging(context: Context): Boolean {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }
}

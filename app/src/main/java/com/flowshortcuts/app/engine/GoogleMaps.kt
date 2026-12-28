package com.flowshortcuts.app.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.roundToInt

/** 交通方式；[key] 是 Google 的名稱 */
enum class TravelMode(val key: String, val label: String) {
    DRIVE("DRIVE", "開車"), SCOOTER("TWO_WHEELER", "機車"), TRANSIT("TRANSIT", "大眾運輸"), WALK("WALK", "走路");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: DRIVE
    }
}

enum class WeatherTime(val label: String) {
    NOW("現在"), TODAY("今天"), TOMORROW("明天");

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: TODAY
    }
}

/**
 * 捷徑動作「查路程」「查天氣」：用使用者自己的金鑰問 Google 地圖，把答案寫成一句話給下一步用。
 * 數字一定寫在最前面，條件判斷「上一步的數字高於」才抓得到。
 */
class GoogleMaps(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("google_maps", Context.MODE_PRIVATE)

    /** 不放進手機的雲端備份 */
    private val keyFile = File(app.noBackupFilesDir, "google_maps_key")

    var key: String
        get() = runCatching { keyFile.readText() }.getOrDefault("")
        set(v) {
            val clean = v.filterNot { it.isWhitespace() }
            if (clean.isEmpty()) keyFile.delete() else keyFile.writeText(clean)
        }
    val isReady get() = key.isNotEmpty()

    /** 今天用這支手機查了幾次 */
    val usage: String
        get() = if (isReady) "今天查了 $askedToday 次（免費金鑰一天 $FREE_PER_DAY 次）" else ""
    private val askedToday
        get() = if (prefs.getLong("day", 0) == LocalDate.now().toEpochDay()) prefs.getInt("count", 0) else 0

    private fun ask(tool: String, question: JSONObject): JSONObject {
        if (!isReady) throw MapsMcp.Failure("還沒有 Google 地圖金鑰，請到「設定與權限」貼上。")
        synchronized(GoogleMaps) {
            prefs.edit().putInt("count", askedToday + 1).putLong("day", LocalDate.now().toEpochDay()).apply()
        }
        return MapsMcp.call(key, tool, question)
    }

    /** 試一次金鑰能不能用（走路不含路況，最便宜）。@throws MapsMcp.Failure */
    fun tryKey() {
        MapsMcp.way(ask("compute_routes", MapsMcp.wayQuestion("台北車站", "台北101", TravelMode.WALK)))
    }

    /** 例：「23 分鐘・9.8 公里（開車到 台中車站）｜Google Maps」。[from] 空的 = 現在位置 */
    suspend fun wayText(from: String, to: String, mode: TravelMode): String = say("路程") {
        if (to.isBlank()) throw MapsMcp.Failure("還沒有填目的地。")
        val q = MapsMcp.wayQuestion(from.ifBlank { here() }, to, mode)
        // 只寫店名沒寫縣市時：從出發的位置附近找，不然先當作台灣的
        val near = q.getJSONObject("origin").optJSONObject("latLng")
        when {
            near != null -> q.put("locationBias", near)
            ZoneId.systemDefault().id == "Asia/Taipei" ->
                q.put("locationBias", JSONObject().put("latitude", 24.15).put("longitude", 120.95))
        }
        val way = MapsMcp.way(ask("compute_routes", q))
            ?: throw MapsMcp.Failure("Google 地圖找不到這條路，請把地址寫完整一點。")
        "${way.minutes} 分鐘・${way.distance}（${mode.label}到 ${to.trim()}）"
    }

    /** 例：「降雨機率 70%・多雲・22～28°C（今天）｜Google Maps」。[where] 空的 = 現在位置 */
    suspend fun weatherText(where: String, time: WeatherTime): String = say("天氣") {
        val day = when (time) {
            WeatherTime.NOW -> null
            WeatherTime.TODAY -> LocalDate.now()
            WeatherTime.TOMORROW -> LocalDate.now().plusDays(1)
        }
        val answer = ask("lookup_weather", MapsMcp.weatherQuestion(where.ifBlank { here() }, day))
        val said = MapsMcp.weather(answer).ifEmpty { throw MapsMcp.Failure("Google 地圖沒有這個地方的天氣。") }
        val place = if (where.isBlank()) "" else where.trim() + " "
        "$said（$place${time.label}）"
    }

    /** 查不到也讓捷徑繼續跑，下一步會收到原因 */
    private suspend fun say(what: String, find: suspend () -> String): String = withContext(Dispatchers.IO) {
        try {
            find() + CREDIT
        } catch (e: MapsMcp.Failure) {
            "$FAILED$what：${e.message}"
        }
    }

    private suspend fun here(): String {
        val at = LocationScheduleEngine.fetchCurrentLocation(app).getOrElse {
            throw MapsMcp.Failure(it.message ?: "抓不到現在的位置。")
        }
        return "${at.latitude},${at.longitude}"
    }

    companion object {
        const val KEY_PAGE = "https://mapsplatform.google.com/maps-demo-key/"
        const val CREDIT = "｜Google Maps"
        const val FAILED = "查不到"

        /** 免費金鑰一天可以查幾次 */
        const val FREE_PER_DAY = 100

        private val NUMBER = Regex("-?\\d+(\\.\\d+)?")

        /** 上一步寫的第一個數字。查失敗的說明不算；不知道降雨機率時，也不能拿溫度來比 */
        fun firstNumber(output: String): Double? =
            if (output.startsWith(FAILED) || output.startsWith(MapsMcp.NO_RAIN)) null
            else NUMBER.find(output)?.value?.toDouble()
    }
}

/** Google 官方的地圖 MCP 伺服器（一次 POST 的 JSON-RPC）：怎麼問、怎麼讀答案 */
object MapsMcp {
    /** 只有測試會改 */
    internal var endpoint = "https://mapstools.googleapis.com/mcp"

    const val NO_RAIN = "降雨機率不明"

    /** 可以直接給使用者看的失敗原因 */
    class Failure(message: String) : Exception(message)

    data class Way(val seconds: Int, val meters: Int) {
        /** 無條件進位的分鐘 */
        val minutes get() = maxOf(1, (seconds + 59) / 60)
        val distance get() = if (meters < 1000) "$meters 公尺" else "${(meters / 100.0).roundToInt() / 10.0} 公里"
    }

    private val POINT = Regex("""\s*(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)\s*""")

    /** 地址、地名或「緯度,經度」 */
    private fun place(text: String): JSONObject = POINT.matchEntire(text)?.let { m ->
        JSONObject().put(
            "latLng",
            JSONObject().put("latitude", m.groupValues[1].toDouble()).put("longitude", m.groupValues[2].toDouble())
        )
    } ?: JSONObject().put("address", text.trim())

    /** 現在出發要多久 */
    fun wayQuestion(from: String, to: String, mode: TravelMode): JSONObject = JSONObject().apply {
        put("origin", place(from))
        put("destination", place(to))
        put("travelMode", mode.key)
        // 有路況可言的才問路況（這種查詢比較貴）
        if (mode == TravelMode.DRIVE || mode == TravelMode.SCOOTER) {
            put("routingPreference", "ROUTING_PREFERENCE_TRAFFIC_AWARE_OPTIMAL")
        }
    }

    /** [day] = null 是現在的天氣 */
    fun weatherQuestion(where: String, day: LocalDate?): JSONObject = JSONObject().apply {
        put("location", place(where))
        if (day != null) {
            put("date", JSONObject().put("year", day.year).put("month", day.monthValue).put("day", day.dayOfMonth))
        }
        put("capabilities", JSONArray().put("WEATHER"))
        put("languageCode", "zh-TW")
    }

    /** 第一條路線；沒有路 = null */
    fun way(answer: JSONObject): Way? {
        val first = answer.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val seconds = first.optString("duration").trim().removeSuffix("s").toDoubleOrNull() ?: return null
        return if (seconds <= 0) null else Way(ceil(seconds).toInt(), first.optInt("distanceMeters"))
    }

    /** 降雨機率、天氣、溫度，有什麼寫什麼；都沒有 = 空字串 */
    fun weather(answer: JSONObject): String {
        val from = listOfNotNull(answer.optJSONObject("weather"), answer)
        fun part(name: String) = from.firstNotNullOfOrNull { it.optJSONObject(name) }
        fun degrees(name: String) = part(name)?.takeIf { it.has("degrees") }?.optDouble("degrees")?.roundToInt()

        // 0% 時 Google 可能省略數字，只留下種類
        val rain = part("precipitation")?.optJSONObject("probability")
            ?.takeIf { it.has("percent") || it.has("type") }?.optInt("percent")
        val sky = part("weatherCondition")?.optJSONObject("description")?.optString("text").orEmpty()
        val low = degrees("minTemperature")
        val high = degrees("maxTemperature")
        val now = degrees("temperature")
        val rest = listOfNotNull(
            sky.ifEmpty { null },
            if (low != null && high != null) "$low～$high°C" else now?.let { "$it°C" },
        )
        if (rain == null && rest.isEmpty()) return ""
        return (listOf(if (rain == null) NO_RAIN else "降雨機率 $rain%") + rest).joinToString("・")
    }

    internal fun unwrap(http: Int, body: String): JSONObject {
        // 也可能包成 event stream
        val text = body.trim().let { if (it.startsWith("{")) it else it.substringAfter("data:", "").trim() }
        try {
            val all = JSONObject(text)
            all.optJSONObject("error")?.let { throw failure(http, it.optString("message")) }
            val result = all.getJSONObject("result")
            val said = result.optJSONArray("content")?.optJSONObject(0)?.optString("text").orEmpty()
            if (result.optBoolean("isError")) throw failure(http, said)
            return result.optJSONObject("structuredContent") ?: JSONObject(said)
        } catch (e: JSONException) {
            throw failure(http, "")
        }
    }

    private fun failure(http: Int, said: String): Failure {
        val s = said.lowercase()
        return Failure(
            when {
                "api key not valid" in s || "api key expired" in s -> "金鑰不對，請重新複製貼上一次。"
                http == 429 || "quota" in s || "resource_exhausted" in s || "rate limit" in s ->
                    "今天的免費次數用完了，明天會恢復。"
                http == 401 || http == 403 || "permission denied" in s || "has not been used" in s || "is disabled" in s ->
                    "這把金鑰不能用在 Google 地圖 MCP。請用 Maps Demo Key，或在 Google Cloud 啟用「Maps Grounding Lite API」。"
                http >= 500 -> "Google 地圖暫時沒有回應，請晚點再試。"
                else -> "Google 說：" + said.ifEmpty { "HTTP $http" }
            }
        )
    }

    /** 要在背景執行緒。@throws Failure */
    fun call(key: String, tool: String, arguments: JSONObject): JSONObject {
        var conn: HttpURLConnection? = null
        try {
            val body = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call")
                .put("params", JSONObject().put("name", tool).put("arguments", arguments)).toString().toByteArray()
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 10_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json, text/event-stream")
                setRequestProperty("X-Goog-Api-Key", key)
                setFixedLengthStreamingMode(body.size)
            }
            conn.outputStream.use { it.write(body) }
            val http = conn.responseCode
            val answer = (if (http < 400) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes().decodeToString() }.orEmpty()
            return unwrap(http, answer)
        } catch (e: IOException) {
            throw Failure("連不到 Google 地圖，請檢查網路。")
        } catch (e: IllegalArgumentException) {
            throw Failure("金鑰裡有不能用的字，請重新複製貼上一次。")
        } finally {
            conn?.disconnect()
        }
    }
}

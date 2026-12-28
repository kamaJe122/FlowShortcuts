package com.flowshortcuts.app

import com.flowshortcuts.app.engine.GoogleMaps
import com.flowshortcuts.app.engine.MapsMcp
import com.flowshortcuts.app.engine.TravelMode
import com.flowshortcuts.app.model.ActionType
import com.flowshortcuts.app.model.ShortcutAction
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.time.LocalDate
import kotlin.concurrent.thread

/** 答案的格式照 Google 官方工具說明 */
class GoogleMapsTest {

    @Test
    fun routeQuestionAndAnswer() {
        val q = MapsMcp.wayQuestion("24.1,120.6", " 台中車站 ", TravelMode.SCOOTER)
        assertEquals(24.1, q.getJSONObject("origin").getJSONObject("latLng").getDouble("latitude"), 0.0)
        assertEquals("台中車站", q.getJSONObject("destination").getString("address"))
        assertEquals("TWO_WHEELER", q.getString("travelMode"))
        assertEquals("ROUTING_PREFERENCE_TRAFFIC_AWARE_OPTIMAL", q.getString("routingPreference"))
        assertFalse(MapsMcp.wayQuestion("a", "b", TravelMode.WALK).has("routingPreference"))

        val way = MapsMcp.way(JSONObject("""{"routes":[{"duration":"1321s","distanceMeters":9840}]}"""))!!
        assertEquals("23 9.8 公里", "${way.minutes} ${way.distance}")
        assertEquals("640 公尺", MapsMcp.Way(60, 640).distance)
        assertNull(MapsMcp.way(JSONObject("{}")))
    }

    @Test
    fun weatherQuestionAndAnswer() {
        val q = MapsMcp.weatherQuestion("台中", LocalDate.of(2027, 1, 2))
        assertEquals("""{"year":2027,"month":1,"day":2}""".let(::JSONObject).toMap(), q.getJSONObject("date").toMap())
        assertEquals("WEATHER", q.getJSONArray("capabilities").getString(0))
        assertFalse(MapsMcp.weatherQuestion("台中", null).has("date"))

        fun said(json: String) = MapsMcp.weather(JSONObject(json))
        val day = """"weatherCondition":{"description":{"text":"多雲"}},"minTemperature":{"degrees":21.6},"maxTemperature":{"degrees":28}"""
        assertEquals("降雨機率 70%・多雲・22～28°C", said("""{"precipitation":{"probability":{"percent":70,"type":"RAIN"}},$day}"""))
        assertEquals("降雨機率 0%・25°C", said("""{"weather":{"precipitation":{"probability":{"type":"RAIN"}},"temperature":{"degrees":25.4}}}"""))
        assertEquals("降雨機率不明・多雲・22～28°C", said("{$day}"))
        assertEquals("", said("{}"))
    }

    @Test
    fun numberConditionReadsOnlyRealAnswers() {
        assertEquals(23.0, GoogleMaps.firstNumber("23 分鐘・9.8 公里（開車到 台中市 1 號）｜Google Maps")!!, 0.0)
        assertEquals(70.0, GoogleMaps.firstNumber("降雨機率 70%・多雲・22～28°C（今天）")!!, 0.0)
        assertNull(GoogleMaps.firstNumber("降雨機率不明・多雲・22～28°C（今天）"))
        assertNull(GoogleMaps.firstNumber("查不到路程：Google 說：HTTP 404"))
        assertNull(GoogleMaps.firstNumber("沒有數字"))
    }

    @Test
    fun knowsWhichStepsReadTheLocation() {
        assertTrue(ShortcutAction(type = ActionType.GET_ROUTE, params = mapOf("origin" to " ")).usesCurrentLocation)
        assertFalse(ShortcutAction(type = ActionType.GET_ROUTE, params = mapOf("origin" to "家")).usesCurrentLocation)
        assertTrue(ShortcutAction(type = ActionType.GET_WEATHER).usesCurrentLocation)
        assertFalse(ShortcutAction(type = ActionType.DELAY).usesCurrentLocation)
    }

    /** 真的走網路，只有 Google 是假的 */
    @Test
    fun callsTheServerAndExplainsFailures() {
        val official = MapsMcp.endpoint
        assertEquals("https://mapstools.googleapis.com/mcp", official)
        val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        var reply = 200 to ""
        var head = ""
        var asked = JSONObject()
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching {
                socket.accept().use { s ->
                    val input = s.getInputStream()
                    val h = StringBuilder()
                    while (!h.endsWith("\r\n\r\n")) h.append(input.read().toChar())
                    head = h.toString()
                    asked = JSONObject(input.readNBytes(Regex("(?i)content-length: (\\d+)").find(h)!!.groupValues[1].toInt()).decodeToString())
                    val body = reply.second.toByteArray()
                    s.getOutputStream().apply {
                        write("HTTP/1.1 ${reply.first} X\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body)
                        flush()
                    }
                }
            }
        }
        fun answer(text: String, isError: Boolean = false) = JSONObject().put("id", 1).put(
            "result",
            JSONObject().put("isError", isError).put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
        ).toString()

        fun why(http: Int, body: String): String {
            reply = http to body
            return runCatching { MapsMcp.call("k", "compute_routes", JSONObject()) }.exceptionOrNull()?.message.orEmpty()
        }
        MapsMcp.endpoint = "http://127.0.0.1:${socket.localPort}/mcp"
        try {
            reply = 200 to "event: message\ndata: " + answer("""{"routes":[]}""")
            assertTrue(MapsMcp.call("my-key", "compute_routes", JSONObject().put("travelMode", "DRIVE")).has("routes"))
            assertTrue(Regex("(?i)x-goog-api-key: my-key\r\n").containsMatchIn(head))
            assertEquals("tools/call", asked.getString("method"))
            assertEquals("compute_routes", asked.getJSONObject("params").getString("name"))
            assertEquals("DRIVE", asked.getJSONObject("params").getJSONObject("arguments").getString("travelMode"))

            assertEquals("金鑰不對，請重新複製貼上一次。", why(200, answer("API key not valid. Please pass a valid API key.", isError = true)))
            assertEquals("今天的免費次數用完了，明天會恢復。", why(429, "{}"))
            assertEquals("Google 地圖暫時沒有回應，請晚點再試。", why(503, "down"))
            socket.close()
            assertEquals("連不到 Google 地圖，請檢查網路。", why(200, ""))
        } finally {
            MapsMcp.endpoint = official
            socket.close()
        }
    }
}

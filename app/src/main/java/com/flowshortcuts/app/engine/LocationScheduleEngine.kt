package com.flowshortcuts.app.engine

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.receiver.ScheduleAlarmReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LiveLocationSnapshot(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val addressLabel: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

data class PlaceCandidate(
    val title: String,
    val address: String,
    val latitude: Double,
    val longitude: Double
)

/**
 * 即時 GPS / Fused 定位與地理圍欄排程引擎：
 * 1. 支援一鍵即時抓取目前所在座標並反向解析地標地址（無須外部付費 API Key）。
 * 2. 支援中文地點搜尋（如「東海高中」、「台北車站」），結合系統 Geocoder 與 OpenStreetMap 雙重備援。
 * 3. 當有啟用中的「定位排程」時，自動向系統 LocationManager 註冊省電位移喚醒廣播，移動跨越範圍自動確認並切換模式。
 */
object LocationScheduleEngine {

    private const val REQ_LOCATION_UPDATES = 7305
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun distanceMetersBetween(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Float {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)
        val sinHalfLat = sin(dLat / 2.0)
        val sinHalfLon = sin(dLon / 2.0)
        val a = (sinHalfLat * sinHalfLat +
            cos(radLat1) * cos(radLat2) * sinHalfLon * sinHalfLon).coerceIn(0.0, 1.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return (EARTH_RADIUS_METERS * c).toFloat()
    }

    /**
     * 立即取得手機目前最新定位座標，並自動儲存至 AppRepository 供畫面即時顯示距離。
     */
    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentLocation(context: Context): Result<LiveLocationSnapshot> =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            if (!SystemPermissionHelper.hasForegroundLocation(appContext)) {
                return@withContext Result.failure(
                    SecurityException("尚未開啟位置權限，請先允許定位存取")
                )
            }

            runCatching {
                val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                val providers = buildList {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
                    ) {
                        add(LocationManager.FUSED_PROVIDER)
                    }
                    if (runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
                        add(LocationManager.GPS_PROVIDER)
                    }
                    if (runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
                        add(LocationManager.NETWORK_PROVIDER)
                    }
                }

                if (providers.isEmpty()) {
                    error("手機系統定位服務 (GPS / 網路定位) 目前為關閉狀態，請先開啟系統定位")
                }

                // 1. 先嘗試主動要求最新即時座標 (7 秒逾時)
                var bestLocation: Location? = null
                for (provider in providers) {
                    val fresh = withTimeoutOrNull(5500L) {
                        requestOneShotLocation(appContext, lm, provider)
                    }
                    if (fresh != null) {
                        bestLocation = fresh
                        break
                    }
                }

                // 2. 若室內訊號較弱逾時，退回系統最近快取中最精準且較新的座標
                if (bestLocation == null) {
                    val cachedCandidates = (providers + listOf(LocationManager.PASSIVE_PROVIDER))
                        .distinct()
                        .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                    bestLocation = cachedCandidates.maxByOrNull { it.time }
                }

                val loc = bestLocation ?: error("暫時無法取得定位訊號，請至窗邊或確認已開啟高精確度定位後再試一次")
                val label = reverseGeocodeLabel(appContext, loc.latitude, loc.longitude)

                AppRepository.getInstance(appContext)
                    .saveLastKnownLocation(loc.latitude, loc.longitude, label)

                LiveLocationSnapshot(
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    accuracyMeters = loc.accuracy,
                    addressLabel = label
                )
            }
        }

    @SuppressLint("MissingPermission")
    private suspend fun requestOneShotLocation(
        context: Context,
        lm: LocationManager,
        provider: String
    ): Location? = suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cancelSignal = CancellationSignal()
            cont.invokeOnCancellation { cancelSignal.cancel() }
            runCatching {
                lm.getCurrentLocation(
                    provider,
                    cancelSignal,
                    context.mainExecutor
                ) { location ->
                    if (cont.isActive) cont.resume(location)
                }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        } else {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    runCatching { lm.removeUpdates(this) }
                    if (cont.isActive) cont.resume(location)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            cont.invokeOnCancellation {
                runCatching { lm.removeUpdates(listener) }
            }
            runCatching {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    /**
     * 依關鍵字搜尋地點座標（例如輸入「東海高中」或完整地址）。
     */
    suspend fun searchPlacesByName(context: Context, query: String): Result<List<PlaceCandidate>> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("請輸入地點名稱或地址"))
            }

            runCatching {
                val results = mutableListOf<PlaceCandidate>()

                // 1. 優先使用 Android 內建 Geocoder (Pixel 內建 Google 圖資服務)
                if (Geocoder.isPresent()) {
                    runCatching {
                        val geocoder = Geocoder(context, Locale.TAIWAN)
                        @Suppress("DEPRECATION")
                        val addresses = geocoder.getFromLocationName(trimmed, 5).orEmpty()
                        addresses.forEach { addr ->
                            val fullLine = (0..addr.maxAddressLineIndex)
                                .mapNotNull { addr.getAddressLine(it) }
                                .joinToString(" ")
                                .ifBlank { addr.featureName ?: trimmed }
                            val title = addr.featureName?.takeIf { it.length >= 2 } ?: trimmed
                            results += PlaceCandidate(
                                title = title,
                                address = fullLine,
                                latitude = addr.latitude,
                                longitude = addr.longitude
                            )
                        }
                    }
                }

                // 2. 若系統 Geocoder 無結果，使用 OpenStreetMap Nominatim 查詢備援
                if (results.isEmpty()) {
                    results += queryNominatimFallback(trimmed)
                }

                results.distinctBy {
                    "${String.format(Locale.US, "%.4f", it.latitude)},${String.format(Locale.US, "%.4f", it.longitude)}"
                }
            }
        }

    private fun queryNominatimFallback(query: String): List<PlaceCandidate> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://nominatim.openstreetmap.org/search?format=json&limit=5&accept-language=zh-TW&q=$encoded"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "FlowShortcuts-Android/1.3 (FocusSchedule)")
        }
        return try {
            if (conn.responseCode !in 200..299) return emptyList()
            val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                    val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                    val display = obj.optString("display_name", query)
                    val shortTitle = display.split(",").firstOrNull()?.trim().orEmpty().ifBlank { query }
                    add(
                        PlaceCandidate(
                            title = shortTitle,
                            address = display,
                            latitude = lat,
                            longitude = lon
                        )
                    )
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    fun reverseGeocodeLabel(context: Context, lat: Double, lon: Double): String {
        if (Geocoder.isPresent()) {
            runCatching {
                val geocoder = Geocoder(context, Locale.TAIWAN)
                @Suppress("DEPRECATION")
                val addr = geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
                if (addr != null) {
                    val area = listOfNotNull(addr.adminArea, addr.locality, addr.thoroughfare, addr.featureName)
                        .distinct()
                        .joinToString("")
                    if (area.isNotBlank()) return area
                    val line = addr.getAddressLine(0)
                    if (!line.isNullOrBlank()) return line
                }
            }
        }
        return String.format(Locale.US, "%.5f, %.5f", lat, lon)
    }

    /**
     * 依據目前是否有啟用中的「定位排程」，自動註冊或取消系統背景位移更新廣播。
     */
    @SuppressLint("MissingPermission")
    suspend fun syncSystemLocationSubscription(context: Context) {
        val appContext = context.applicationContext
        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)

        val pi = PendingIntent.getBroadcast(
            appContext,
            REQ_LOCATION_UPDATES,
            Intent(appContext, ScheduleAlarmReceiver::class.java).apply {
                action = ScheduleAlarmReceiver.ACTION_LOCATION_UPDATED
            },
            flags
        )

        val state = AppRepository.getInstance(appContext).getSnapshot()
        val anyActiveLocationSchedule = state.schedules.any {
            it.enabled && it.usesLocation && it.hasValidCoordinates
        }

        if (!anyActiveLocationSchedule || !SystemPermissionHelper.hasForegroundLocation(appContext)) {
            runCatching { lm.removeUpdates(pi) }
            return
        }

        // 先清除舊訂閱再以省電位移門檻 (每 90 秒且移動 >= 45 公尺) 重新註冊
        runCatching { lm.removeUpdates(pi) }

        val provider = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false) ->
                LocationManager.FUSED_PROVIDER
            runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) ->
                LocationManager.NETWORK_PROVIDER
            runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) ->
                LocationManager.GPS_PROVIDER
            else -> null
        } ?: return

        runCatching {
            lm.requestLocationUpdates(provider, 90_000L, 45f, pi)
        }
    }
}

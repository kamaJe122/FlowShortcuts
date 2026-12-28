package com.flowshortcuts.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flowshortcuts.app.engine.GoogleMaps
import com.flowshortcuts.app.engine.MapsMcp
import com.flowshortcuts.app.engine.SystemPermissionHelper
import com.flowshortcuts.app.engine.TravelMode
import com.flowshortcuts.app.engine.WeatherTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 捷徑步驟「查路程要多久」 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RouteActionEditor(params: Map<String, String>, onUpdateParams: (Map<String, String>) -> Unit) {
    val origin = params["origin"].orEmpty()
    OutlinedTextField(
        value = params["destination"].orEmpty(),
        onValueChange = { onUpdateParams(params + ("destination" to it)) },
        label = { Text("要去哪裡（地址或地名）") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = origin,
        onValueChange = { onUpdateParams(params + ("origin" to it)) },
        label = { Text("從哪裡出發（留空 = 現在位置）") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    val mode = TravelMode.of(params["mode"])
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TravelMode.entries.forEach { m ->
            FilterChip(
                selected = mode == m,
                onClick = { onUpdateParams(params + ("mode" to m.key)) },
                label = { Text(m.label) }
            )
        }
    }
    GoogleMapsNeeds(needsLocation = origin.isBlank(), example = "23 分鐘・9.8 公里")
}

/** 捷徑步驟「查天氣與降雨機率」 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeatherActionEditor(params: Map<String, String>, onUpdateParams: (Map<String, String>) -> Unit) {
    val place = params["place"].orEmpty()
    OutlinedTextField(
        value = place,
        onValueChange = { onUpdateParams(params + ("place" to it)) },
        label = { Text("哪裡的天氣（留空 = 現在位置）") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    val time = WeatherTime.of(params["time"])
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WeatherTime.entries.forEach { t ->
            FilterChip(
                selected = time == t,
                onClick = { onUpdateParams(params + ("time" to t.name)) },
                label = { Text(t.label) }
            )
        }
    }
    GoogleMapsNeeds(needsLocation = place.isBlank(), example = "降雨機率 70%・多雲・22～28°C")
}

private fun Context.findActivity(): Activity? =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

/** 還缺金鑰或位置權限時，直接給按鈕；都有了就說明結果怎麼用 */
@Composable
private fun GoogleMapsNeeds(needsLocation: Boolean, example: String) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(GoogleMaps(context).isReady) }
    var located by remember { mutableStateOf(SystemPermissionHelper.hasForegroundLocation(context)) }
    var askKey by remember { mutableStateOf(false) }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        located = SystemPermissionHelper.hasForegroundLocation(context)
        // 選過「不允許」後手機不會再問，只能到設定頁打開
        val canAskAgain = context.findActivity()
            ?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) ?: true
        if (!located && !canAskAgain) SystemPermissionHelper.openAppDetails(context)
    }
    if (!ready) {
        FilledTonalButton(onClick = { askKey = true }, modifier = Modifier.fillMaxWidth()) {
            Text("🔑 先貼上免費的 Google 地圖金鑰")
        }
    }
    if (needsLocation && !located) {
        FilledTonalButton(
            onClick = {
                askLocation.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("📍 允許使用現在位置") }
    }
    Text(
        text = "下一步用「上步結果」就能通知或唸出來，例如「$example」。資料來自 Google Maps。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (askKey) {
        MapsKeyDialog(onClose = {
            ready = GoogleMaps(context).isReady
            askKey = false
        })
    }
}

/** 「設定與權限」裡的那一張卡 */
@Composable
internal fun GoogleMapsCard() {
    val context = LocalContext.current
    var usage by remember { mutableStateOf(GoogleMaps(context).usage) }
    var askKey by remember { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("🗺️ Google 地圖金鑰", fontWeight = FontWeight.Bold)
            Text(
                text = usage.ifEmpty { "捷徑動作「查路程要多久」「查天氣與降雨機率」要用。用你自己的免費金鑰，不用信用卡。" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = { askKey = true }, modifier = Modifier.fillMaxWidth()) {
                Text(if (usage.isEmpty()) "貼上金鑰" else "更換或移除金鑰")
            }
        }
    }
    if (askKey) {
        MapsKeyDialog(onClose = {
            usage = GoogleMaps(context).usage
            askKey = false
        })
    }
}

@Composable
private fun MapsKeyDialog(onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text("Google 地圖金鑰", fontWeight = FontWeight.Bold) },
    text = { MapsKeyForm() },
    confirmButton = { TextButton(onClick = onClose) { Text("關閉") } }
)

/** 貼上金鑰，試過能不能用 */
@Composable
internal fun MapsKeyForm() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val maps = remember { GoogleMaps(context) }
    var key by remember { mutableStateOf(maps.key) }
    var ready by remember { mutableStateOf(maps.isReady) }
    var said by remember { mutableStateOf(maps.usage) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun save() {
        maps.key = key
        ready = maps.isReady
        failed = false
        if (!ready) {
            said = "已移除金鑰"
            return
        }
        busy = true
        said = "正在測試…"
        scope.launch(Dispatchers.Main) {
            val problem = withContext(Dispatchers.IO) { runCatching { maps.tryKey() }.exceptionOrNull() }
            busy = false
            failed = problem != null
            said = when (problem) {
                null -> "✅ 金鑰可以用\n${maps.usage}"
                is MapsMcp.Failure -> problem.message.orEmpty()
                else -> "測試失敗，請再試一次。"
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("金鑰只存在這支手機，不進雲端備份。跑到這兩種動作時，才會把地點送給 Google。", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(GoogleMaps.KEY_PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure {
                    Toast.makeText(context.applicationContext, "沒有可以開網頁的 App", Toast.LENGTH_LONG).show()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("🌐 取得免費金鑰") }
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            label = { Text("貼上金鑰（Maps Demo Key）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = ::save,
            enabled = !busy && (key.isNotBlank() || ready),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (key.isBlank() && ready) "移除金鑰" else "儲存並測試") }
        if (said.isNotEmpty()) {
            Text(
                text = said,
                style = MaterialTheme.typography.bodySmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

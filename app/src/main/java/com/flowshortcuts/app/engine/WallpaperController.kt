package com.flowshortcuts.app.engine

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import com.flowshortcuts.app.model.FocusMode
import com.flowshortcuts.app.model.PresetWallpaperTheme
import com.flowshortcuts.app.model.WallpaperTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Random
import kotlin.math.max
import kotlin.math.sin

object WallpaperController {

    private const val WALLPAPER_DIR = "wallpapers"

    /**
     * 將使用者從系統相簿挑選的圖片複製至 App 私有目錄，確保背景排程在任何時候都不會因 Content Uri 權限過期而失敗。
     */
    suspend fun importGalleryImage(context: Context, sourceUri: Uri, slotPrefix: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, WALLPAPER_DIR).apply { mkdirs() }
                val destFile = File(dir, "${slotPrefix}_${System.currentTimeMillis()}.jpg")

                // 先讀取圖片尺寸進行安全取樣，避免超大原圖 OOM
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, boundsOpts)
                }

                val maxSide = max(boundsOpts.outWidth, boundsOpts.outHeight)
                var sampleSize = 1
                while (maxSide / sampleSize > 2880) {
                    sampleSize *= 2
                }

                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }

                val rawBitmap = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, decodeOpts)
                } ?: error("無法解碼所選圖片")

                // 讀取 EXIF 旋轉方向
                val rotationDegrees = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    val exif = ExifInterface(input)
                    when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                } ?: 0f

                val finalBitmap = if (rotationDegrees != 0f) {
                    val matrix = Matrix().apply { postRotate(rotationDegrees) }
                    Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true).also {
                        if (it != rawBitmap) rawBitmap.recycle()
                    }
                } else {
                    rawBitmap
                }

                FileOutputStream(destFile).use { out ->
                    finalBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
                finalBitmap.recycle()
                destFile.absolutePath
            }
        }

    /**
     * 依據專注模式的桌布設定套用至主畫面、鎖定畫面或兩者。
     */
    suspend fun applyFocusModeWallpaper(context: Context, mode: FocusMode): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val wm = WallpaperManager.getInstance(context)
                if (!wm.isWallpaperSupported || !wm.isSetWallpaperAllowed) {
                    error("此裝置政策不允許變更系統桌布")
                }

                when (mode.wallpaperTarget) {
                    WallpaperTarget.NONE -> "此專注模式設定為保留目前桌布"

                    WallpaperTarget.BOTH -> {
                        val uri = mode.homeWallpaperUri ?: PresetWallpaperTheme.MINIMAL_DAYLIGHT.id
                        val bmp = loadOrRenderBitmap(context, uri)
                        try {
                            wm.setBitmap(
                                bmp,
                                null,
                                true,
                                WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
                            )
                        } finally {
                            bmp.recycle()
                        }
                        "已同步更換主畫面與鎖定畫面桌布 (${describeSource(uri)})"
                    }

                    WallpaperTarget.HOME_ONLY -> {
                        val uri = mode.homeWallpaperUri ?: PresetWallpaperTheme.MINIMAL_DAYLIGHT.id
                        val bmp = loadOrRenderBitmap(context, uri)
                        try {
                            wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
                        } finally {
                            bmp.recycle()
                        }
                        "已更換主畫面桌布 (${describeSource(uri)})"
                    }

                    WallpaperTarget.LOCK_ONLY -> {
                        val uri = mode.lockWallpaperUri ?: mode.homeWallpaperUri
                            ?: PresetWallpaperTheme.MINIMAL_DAYLIGHT.id
                        val bmp = loadOrRenderBitmap(context, uri)
                        try {
                            wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_LOCK)
                        } finally {
                            bmp.recycle()
                        }
                        "已更換鎖定畫面桌布 (${describeSource(uri)})"
                    }

                    WallpaperTarget.SEPARATE -> {
                        val homeUri = mode.homeWallpaperUri ?: PresetWallpaperTheme.MINIMAL_DAYLIGHT.id
                        val lockUri = mode.lockWallpaperUri ?: PresetWallpaperTheme.MIDNIGHT_SLEEP.id
                        val homeBmp = loadOrRenderBitmap(context, homeUri)
                        try {
                            wm.setBitmap(homeBmp, null, true, WallpaperManager.FLAG_SYSTEM)
                        } finally {
                            homeBmp.recycle()
                        }
                        val lockBmp = loadOrRenderBitmap(context, lockUri)
                        try {
                            wm.setBitmap(lockBmp, null, true, WallpaperManager.FLAG_LOCK)
                        } finally {
                            lockBmp.recycle()
                        }
                        "已分別更換主畫面 (${describeSource(homeUri)}) 與鎖定畫面 (${describeSource(lockUri)})"
                    }
                }
            }
        }

    /**
     * 供「捷徑動作積木：更換桌布」直接呼叫。
     * @param targetCode "BOTH", "HOME", or "LOCK"
     */
    suspend fun applyDirectWallpaper(
        context: Context,
        sourceUri: String,
        targetCode: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val wm = WallpaperManager.getInstance(context)
            val flags = when (targetCode.uppercase()) {
                "HOME" -> WallpaperManager.FLAG_SYSTEM
                "LOCK" -> WallpaperManager.FLAG_LOCK
                else -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
            }
            val bmp = loadOrRenderBitmap(context, sourceUri)
            try {
                wm.setBitmap(bmp, null, true, flags)
            } finally {
                bmp.recycle()
            }
            val targetLabel = when (targetCode.uppercase()) {
                "HOME" -> "主畫面"
                "LOCK" -> "鎖定畫面"
                else -> "主畫面與鎖定畫面"
            }
            "已將 $targetLabel 更換為 ${describeSource(sourceUri)}"
        }
    }

    fun describeSource(uri: String?): String {
        if (uri.isNullOrBlank()) return "未設定"
        PresetWallpaperTheme.fromUri(uri)?.let { return "內建主題・${it.title}" }
        return "自訂相簿桌布 (${File(uri).name})"
    }

    private fun loadOrRenderBitmap(context: Context, sourceUri: String): Bitmap {
        val metrics = context.resources.displayMetrics
        val targetW = metrics.widthPixels.coerceIn(1080, 1600)
        val targetH = metrics.heightPixels.coerceIn(2200, 3200)

        PresetWallpaperTheme.fromUri(sourceUri)?.let { preset ->
            return renderPresetBitmap(preset, targetW, targetH)
        }

        val file = File(sourceUri)
        if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath)?.let { return it }
        }

        if (sourceUri.startsWith("content://") || sourceUri.startsWith("file://")) {
            context.contentResolver.openInputStream(Uri.parse(sourceUri))?.use { stream ->
                BitmapFactory.decodeStream(stream)?.let { return it }
            }
        }

        // 若自訂檔案遺失則優雅退回內建極光桌布
        return renderPresetBitmap(PresetWallpaperTheme.AURORA_WORK, targetW, targetH)
    }

    /**
     * 程序化渲染高質感幾何光影與星芒桌布，不依賴外部圖檔，高解析無壓縮色帶。
     */
    fun renderPresetBitmap(
        theme: PresetWallpaperTheme,
        width: Int = 1080,
        height: Int = 2400
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        val cPrimary = theme.primaryColorHex.toIntColor()
        val cSecondary = theme.secondaryColorHex.toIntColor()
        val cAccent = theme.accentColorHex.toIntColor()

        // 1. 底層斜向平滑漸層
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isDither = true
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(cPrimary, cSecondary, cPrimary),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, basePaint)

        // 2. 雙層柔光極光球 (Bokeh Glow Orbs)
        val orb1Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isDither = true
            shader = RadialGradient(
                w * 0.78f, h * 0.24f, w * 0.85f,
                intArrayOf(withAlpha(cAccent, 125), withAlpha(cSecondary, 45), Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, orb1Paint)

        val orb2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isDither = true
            shader = RadialGradient(
                w * 0.22f, h * 0.76f, w * 0.9f,
                intArrayOf(withAlpha(cAccent, 90), withAlpha(cSecondary, 35), Color.TRANSPARENT),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, orb2Paint)

        // 3. 依不同主題繪製專屬質感細節
        when (theme) {
            PresetWallpaperTheme.MIDNIGHT_SLEEP -> {
                // 繪製柔和星點與月暈，低干擾 OLED 護眼
                val rng = Random(4207L)
                val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                repeat(95) {
                    val sx = rng.nextFloat() * w
                    val sy = rng.nextFloat() * h * 0.75f
                    val radius = (0.8f + rng.nextFloat() * 2.2f) * (w / 1080f)
                    starPaint.alpha = 40 + rng.nextInt(135)
                    canvas.drawCircle(sx, sy, radius, starPaint)
                }
            }

            PresetWallpaperTheme.AURORA_WORK -> {
                // 繪製極簡科技等距細網格與流線波紋
                val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(Color.WHITE, 14)
                    strokeWidth = 1.5f
                }
                val step = w / 9f
                var x = step
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, gridPaint)
                    x += step
                }
                var y = step
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, gridPaint)
                    y += step
                }
                drawFlowingSilkWave(canvas, w, h, cAccent, baseHeightRatio = 0.62f, alpha = 55)
            }

            else -> {
                // 絲綢流體山巒層次曲線
                drawFlowingSilkWave(canvas, w, h, cAccent, baseHeightRatio = 0.56f, alpha = 50)
                drawFlowingSilkWave(canvas, w, h, cSecondary, baseHeightRatio = 0.70f, alpha = 85)
            }
        }

        return bitmap
    }

    private fun drawFlowingSilkWave(
        canvas: Canvas,
        w: Float,
        h: Float,
        tintColor: Int,
        baseHeightRatio: Float,
        alpha: Int
    ) {
        val path = Path()
        val startY = h * baseHeightRatio
        path.moveTo(0f, startY)
        val segments = 32
        for (i in 1..segments) {
            val ratio = i.toFloat() / segments
            val px = w * ratio
            val py = startY + sin(ratio * Math.PI * 2.1 + baseHeightRatio * 4.0).toFloat() * (h * 0.055f)
            path.lineTo(px, py)
        }
        path.lineTo(w, h)
        path.lineTo(0f, h)
        path.close()

        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isDither = true
            shader = LinearGradient(
                0f, startY - h * 0.06f, 0f, h,
                withAlpha(tintColor, alpha),
                withAlpha(Color.BLACK, alpha + 30),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(path, wavePaint)
    }

    private fun Long.toIntColor(): Int = (this or 0xFF000000L).toInt()

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}

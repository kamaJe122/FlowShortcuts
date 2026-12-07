package com.flowshortcuts.app.engine

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.flowshortcuts.app.ShortcutLaunchActivity
import com.flowshortcuts.app.model.FocusMode
import com.flowshortcuts.app.model.Shortcut

object LauncherPinHelper {

    fun pinShortcutToHomeScreen(context: Context, shortcut: Shortcut): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return false
        }
        val iconBmp = renderBadgeIcon(shortcut.colorHex, shortcut.name.take(1))
        val launchIntent = Intent(context, ShortcutLaunchActivity::class.java).apply {
            action = ShortcutLaunchActivity.ACTION_RUN_SHORTCUT
            putExtra(ShortcutLaunchActivity.EXTRA_TARGET_ID, shortcut.id)
        }
        val info = ShortcutInfoCompat.Builder(context, "pin_sc_${shortcut.id}")
            .setShortLabel(shortcut.name.take(12))
            .setLongLabel(shortcut.name)
            .setIcon(IconCompat.createWithBitmap(iconBmp))
            .setIntent(launchIntent)
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }

    fun pinFocusModeToHomeScreen(context: Context, mode: FocusMode): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return false
        }
        val iconBmp = renderBadgeIcon(mode.colorHex, mode.name.take(1))
        val launchIntent = Intent(context, ShortcutLaunchActivity::class.java).apply {
            action = ShortcutLaunchActivity.ACTION_SWITCH_FOCUS
            putExtra(ShortcutLaunchActivity.EXTRA_TARGET_ID, mode.id)
        }
        val info = ShortcutInfoCompat.Builder(context, "pin_focus_${mode.id}")
            .setShortLabel(mode.name.take(12))
            .setLongLabel("切換：${mode.name}")
            .setIcon(IconCompat.createWithBitmap(iconBmp))
            .setIntent(launchIntent)
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }

    private fun renderBadgeIcon(colorHex: Long, glyph: String): Bitmap {
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val base = (colorHex or 0xFF000000L).toInt()
        val darker = Color.rgb(
            (Color.red(base) * 0.65f).toInt(),
            (Color.green(base) * 0.65f).toInt(),
            (Color.blue(base) * 0.65f).toInt()
        )

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                base, darker, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(
            RectF(12f, 12f, size - 12f, size - 12f),
            44f,
            44f,
            bgPaint
        )

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 84f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val textY = size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(glyph.ifBlank { "⚡" }, size / 2f, textY, textPaint)
        return bmp
    }
}

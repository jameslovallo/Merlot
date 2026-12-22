package com.example.engine

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.data.local.GameEntity
import java.io.File

object ShortcutHelper {
    const val ACTION_LAUNCH_GAME = "com.aistudio.merlot.action.LAUNCH_GAME"
    const val EXTRA_GAME_ID = "extra_game_id"

    fun requestGameShortcut(context: Context, game: GameEntity): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return false
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_LAUNCH_GAME
            putExtra(EXTRA_GAME_ID, game.id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val iconBitmap = buildShortcutBitmap(game)
        val shortcut = ShortcutInfoCompat.Builder(context, "merlot_game_${game.id}")
            .setShortLabel(game.title.take(18))
            .setLongLabel("${game.title} (${game.displayWidth}×${game.displayHeight})")
            .setIcon(IconCompat.createWithAdaptiveBitmap(iconBitmap))
            .setIntent(launchIntent)
            .build()

        return ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
    }

    private fun buildShortcutBitmap(game: GameEntity): Bitmap {
        val size = 192
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val posterBitmap = game.posterLocalPath?.let { path ->
            val file = File(path)
            if (file.exists()) {
                runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            } else {
                null
            }
        }

        if (posterBitmap != null) {
            val srcSize = minOf(posterBitmap.width, posterBitmap.height)
            val left = (posterBitmap.width - srcSize) / 2
            val top = ((posterBitmap.height - srcSize) * 0.2f).toInt().coerceAtLeast(0)
            val srcRect = Rect(left, top, left + srcSize, (top + srcSize).coerceAtMost(posterBitmap.height))
            val dstRect = RectF(0f, 0f, size.toFloat(), size.toFloat())
            canvas.drawBitmap(posterBitmap, srcRect, dstRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            posterBitmap.recycle()
        } else {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, size.toFloat(), size.toFloat(),
                    0xFF68142B.toInt(),
                    0xFF14080C.toInt(),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

            val initial = game.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "M"
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFD9E0.toInt()
                textSize = 78f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            val yPos = (canvas.height / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
            canvas.drawText(initial, canvas.width / 2f, yPos, textPaint)
        }

        return output
    }
}

package org.videomator.data.engine.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import org.videomator.domain.model.video.TextOverlay
import java.io.File
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max

/**
 * Renders a [TextOverlay] into a transparent PNG. The PNG is then used as a
 * regular still-image overlay clip, so preview and export need no special
 * text handling.
 */
object TextOverlayRenderer {

    /** Result of [renderToFile]: the PNG path and its pixel size. */
    data class Rendered(val path: String, val width: Int, val height: Int)

    /** Renders [overlay] to a bitmap laid out for [TextOverlay.REFERENCE_WIDTH]. */
    fun render(overlay: TextOverlay): Bitmap {
        val fontPx = overlay.fontSizePx
        val color = overlay.colorArgb.toInt()
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontPx
            this.color = color
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            if (!overlay.background) {
                // Without a bar, a soft shadow keeps the text readable on any video
                val shadow = if (isDark(color)) Color.argb(180, 255, 255, 255) else Color.argb(200, 0, 0, 0)
                setShadowLayer(fontPx * 0.08f, 0f, fontPx * 0.04f, shadow)
            }
        }
        val text = overlay.text.ifBlank { " " }

        // Natural width of the longest line, capped at MAX_LINE_WIDTH (wraps)
        val longest = text.lines().maxOf { paint.measureText(it) }
        val layoutWidth = ceil(longest).toInt().coerceIn(1, TextOverlay.MAX_LINE_WIDTH)
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, layoutWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

        var contentW = 0f
        for (i in 0 until layout.lineCount) contentW = max(contentW, layout.getLineWidth(i))
        val padX = fontPx * 0.45f
        val padY = fontPx * 0.25f
        val width = ceil(contentW + 2 * padX).toInt().coerceAtLeast(2)
        val height = ceil(layout.height + 2 * padY).toInt().coerceAtLeast(2)

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (overlay.background) {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = if (isDark(color)) Color.argb(160, 255, 255, 255) else Color.argb(150, 0, 0, 0)
            }
            val r = fontPx * 0.25f
            canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), r, r, bg)
        }
        canvas.save()
        // The layout is centered inside layoutWidth; shift so the content is centered in the bitmap
        canvas.translate((width - layoutWidth) / 2f, padY)
        layout.draw(canvas)
        canvas.restore()
        return bmp
    }

    /** Renders [overlay] and saves it as a new PNG under the app's import folder. */
    fun renderToFile(context: Context, overlay: TextOverlay): Rendered {
        val dir = File(context.filesDir, "imports").apply { mkdirs() }
        val file = File(dir, "${UUID.randomUUID()}_text.png")
        val bmp = render(overlay)
        try {
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return Rendered(file.absolutePath, bmp.width, bmp.height)
        } finally {
            bmp.recycle()
        }
    }

    private fun isDark(color: Int): Boolean {
        val lum = 0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)
        return lum < 100
    }
}

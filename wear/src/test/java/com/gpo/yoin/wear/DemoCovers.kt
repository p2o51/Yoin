package com.gpo.yoin.wear

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** The demo catalogue's covers (design/hifi/src/base/covers.js), drawn for the screen renders. */
internal class DemoCovers {
    /** Glass Orchard: the 6×6 dots and tiles. */
    val glass: ImageBitmap = draw(0xFF2A0E1D.toInt()) { canvas, size, paint ->
        val rows =
            listOf(
                "rc dc ds Cs dc Os",
                "rc rc rc Cc Oc rc",
                "dc rc ds rs rs ds",
                "dc ds ds ds dc ds",
                "Os ds rc ds ds Os",
                "ds dc Cc ds ds rc"
            )
        val fill =
            mapOf(
                'r' to 0xFFD8404A.toInt(),
                'd' to 0xFF5B1A2D.toInt(),
                'C' to 0xFFF6DCC8.toInt(),
                'O' to 0xFFF0923A.toInt()
            )
        val cell = size / 6.17f
        rows.forEachIndexed { y, row ->
            row.split(' ').forEachIndexed { x, c ->
                paint.color = fill.getValue(c[0])
                val left = size * 0.02f + x * cell
                val top = size * 0.02f + y * cell
                if (c[1] == 'c') {
                    canvas.drawCircle(left + cell * 0.47f, top + cell * 0.47f, cell * 0.46f, paint)
                } else {
                    canvas.drawRect(left, top, left + cell * 0.94f, top + cell * 0.94f, paint)
                }
            }
        }
    }

    /** Northern Field Recordings: a night sky over snow. */
    val north: ImageBitmap = draw(0xFF1B2440.toInt()) { canvas, size, paint ->
        paint.shader = verticalGradient(size, 0xFF1B2440.toInt(), 0xFF3F5079.toInt())
        canvas.drawRect(0f, 0f, size, size, paint)
        paint.shader = null
        paint.color = 0xFFAEBBE0.toInt()
        canvas.drawCircle(size * 0.72f, size * 0.28f, size * 0.09f, paint)
        paint.color = 0xFFE8EDF8.toInt()
        canvas.drawPath(
            Path().apply {
                moveTo(0f, size * 0.78f)
                lineTo(size * 0.35f, size * 0.55f)
                lineTo(size * 0.6f, size * 0.7f)
                lineTo(size, size * 0.5f)
                lineTo(size, size)
                lineTo(0f, size)
                close()
            },
            paint,
        )
    }

    /** 夜航: a boat light on dark green water. */
    val yehang: ImageBitmap = draw(0xFF12302C.toInt()) { canvas, size, paint ->
        paint.shader = verticalGradient(size, 0xFF0E2421.toInt(), 0xFF3F7D74.toInt())
        canvas.drawRect(0f, 0f, size, size, paint)
        paint.shader = null
        paint.color = 0xFF93D3C4.toInt()
        for (i in 0 until 7) {
            val y = size * (0.62f + i * 0.055f)
            canvas.drawRect(size * (0.1f + i * 0.03f), y, size * (0.9f - i * 0.04f), y + size * 0.012f, paint)
        }
        paint.color = 0xFFF3D07C.toInt()
        canvas.drawCircle(size * 0.5f, size * 0.42f, size * 0.05f, paint)
    }

    /** 纸飞机: a paper plane on yellow. */
    val paper: ImageBitmap = draw(0xFFD6A63C.toInt()) { canvas, size, paint ->
        paint.color = 0xFFF8F1DE.toInt()
        canvas.drawPath(
            Path().apply {
                moveTo(size * 0.15f, size * 0.55f)
                lineTo(size * 0.85f, size * 0.25f)
                lineTo(size * 0.55f, size * 0.8f)
                lineTo(size * 0.45f, size * 0.6f)
                close()
            },
            paint,
        )
    }

    private fun verticalGradient(size: Float, top: Int, bottom: Int) =
        LinearGradient(0f, 0f, 0f, size, top, bottom, Shader.TileMode.CLAMP)

    private fun draw(background: Int, art: (Canvas, Float, Paint) -> Unit): ImageBitmap {
        val px = 256
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(background)
        art(canvas, px.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG))
        return bitmap.asImageBitmap()
    }
}

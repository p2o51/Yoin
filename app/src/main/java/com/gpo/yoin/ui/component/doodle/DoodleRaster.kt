package com.gpo.yoin.ui.component.doodle

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.ui.graphics.asAndroidPath
import kotlin.math.roundToInt

/**
 * A doodle, drawn (finished) into one white mask per ink, for surfaces that can't run a Canvas: the home-screen
 * widgets, which tint each mask with their own day / night role. Each mask keeps only the pixels its ink shows on
 * top: a later mark of another ink erases what it covers, so the masks stack in any order the way the doodle
 * draws. [widthPx] wide, at the box's aspect ratio. The same marks, weights and caps as [Doodle].
 */
internal fun doodleInkMasks(marks: List<DoodleMark>, widthPx: Int): List<Pair<DoodleInk, Bitmap>> {
    val heightPx = (widthPx * DoodleViewBoxHeight / DoodleViewBoxWidth).roundToInt().coerceAtLeast(1)
    val unit = widthPx / DoodleViewBoxWidth
    val clear = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    return marks.map { it.ink }.distinct().map { ink ->
        val bitmap = Bitmap.createBitmap(widthPx.coerceAtLeast(1), heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(unit, unit)
        marks.forEach { mark ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                if (mark.ink != ink) xfermode = clear
            }
            val path = mark.path.asAndroidPath()
            when (mark) {
                is DoodleMark.Line, is DoodleMark.Caret -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = if (mark is DoodleMark.Line) mark.width else (mark as DoodleMark.Caret).width
                    paint.strokeCap = Paint.Cap.ROUND
                    paint.strokeJoin = Paint.Join.ROUND
                    canvas.drawPath(path, paint)
                }
                is DoodleMark.Fill -> {
                    paint.style = Paint.Style.FILL
                    val center = mark.path.getBounds().center
                    canvas.save()
                    canvas.rotate(mark.rotationDegrees, center.x, center.y)
                    canvas.drawPath(path, paint)
                    canvas.restore()
                }
            }
        }
        ink to bitmap
    }
}

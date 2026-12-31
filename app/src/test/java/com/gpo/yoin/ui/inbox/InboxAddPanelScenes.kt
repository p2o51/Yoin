@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.shared.tidecode.TideCode
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import com.gpo.yoin.ui.component.drawYoinShareMark
import java.io.ByteArrayInputStream
import java.io.File

/**
 * A still picture in the camera's place: the back of an album, its barcode in sight when it is said to be, or a shared
 * card when a tide code is.
 */
internal object StillFinder {
    val bitmap by lazy { albumBack() }

    /** Where the barcode is in [bitmap]. */
    private val code = RectF(.30f, .60f, .72f, .74f)

    val corners = cornersOf(code)

    private fun cornersOf(box: RectF) =
        listOf(Offset(box.left, box.top), Offset(box.right, box.top), Offset(box.right, box.bottom), Offset(box.left, box.bottom))

    /** The song [sharedCard] is of, by its public number: a traditional song. */
    val cardSong = InboxPictureCode.Tide(TideCodeContent(TideCodeKind.Song, 1_865_243_643))

    private val card by lazy { sharedCard() }

    /** Where the tide code is in [card]. */
    private val cardCode = RectF(.16f, .665f, .56f, .665f + .40f * (900f / 1200f) * (TideCode.HEIGHT / TideCode.V2_WIDTH).toFloat())

    /** The viewfinder with [sees] in sight; a press on the shutter holds the picture, and [took] is told. */
    fun of(took: () -> Unit = {}, sees: () -> InboxPictureCode?) = InboxFinder { state, _, modifier, _, _ ->
        val code = sees()
        val tide = code is InboxPictureCode.Tide
        val scene = if (tide) card else bitmap
        LaunchedEffect(code) {
            state.capture = {
                state.held = scene.asImageBitmap()
                took()
            }
            state.sighting = code?.let { InboxSighting(it, if (tide) cornersOf(cardCode) else corners) }
        }
        Image(scene.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    }

    fun shot(dir: File, origin: InboxOrigin = InboxOrigin.Camera, picture: Bitmap = bitmap, name: String = "shot"): InboxShot {
        val file = File(dir, "$name.png")
        if (!file.exists()) file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return InboxShot(
            image = InboxImages.SharedImage("shot.png", "image/png", file.length()) { ByteArrayInputStream(file.readBytes()) },
            model = Uri.fromFile(file).toString(),
            origin = origin,
        )
    }

    /** A shared lyric card with [cardSong]'s code, on a table. */
    private fun sharedCard(): Bitmap {
        val w = 900
        val h = 1200
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(140, 122, 104), Color.rgb(88, 74, 62), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        paint.color = Color.rgb(172, 191, 255)
        canvas.drawRect(w * .08f, h * .24f, w * .92f, h * .78f, paint)
        paint.color = Color.rgb(16, 54, 130)
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 38f
        canvas.drawText("茉莉花", w * .16f, h * .33f, paint) // i18n-allow: test data
        paint.textSize = 58f
        canvas.drawText("好一朵美丽的茉莉花", w * .16f, h * .46f, paint) // i18n-allow: test data
        canvas.drawText("芬芳美丽满枝桠", w * .16f, h * .54f, paint) // i18n-allow: test data
        val layout = TideCode.encode(cardSong.content.id)
        val scale = w * cardCode.width() / layout.width.toFloat()
        canvas.translate(w * cardCode.left, h * cardCode.top)
        canvas.scale(scale, scale)
        for (dot in layout.dots) canvas.drawCircle(dot.x.toFloat(), dot.y.toFloat(), dot.diameter.toFloat() / 2, paint)
        layout.mark?.let { mark ->
            CanvasDrawScope().draw(
                Density(1f),
                LayoutDirection.Ltr,
                androidx.compose.ui.graphics.Canvas(canvas),
                Size(layout.width.toFloat(), layout.height.toFloat()),
            ) {
                translate(mark.x.toFloat(), mark.y.toFloat()) {
                    drawYoinShareMark(mark.size.toFloat(), androidx.compose.ui.graphics.Color(paint.color))
                }
            }
        }
        return bitmap
    }

    /** A made-up album's back: a track list and a barcode on a warm sleeve, on a table. */
    private fun albumBack(): Bitmap {
        val w = 900
        val h = 1200
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(140, 122, 104), Color.rgb(88, 74, 62), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.rgb(214, 90, 62), Color.rgb(120, 40, 52), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(RectF(w * .08f, h * .12f, w * .92f, h * .80f), 10f, 10f, paint)
        paint.shader = null
        paint.color = Color.rgb(255, 238, 220)
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 40f
        listOf("1  Easy On Your Own?", "2  After The Earthquake", "3  Tom Verlaine", "4  Pressed", "5  Many Mirrors", "6  Pharmacist").forEachIndexed { i, line ->
            canvas.drawText(line, w * .16f, h * (.22f + i * .052f), paint)
        }
        paint.color = Color.WHITE
        canvas.drawRect(w * .28f, h * .585f, w * .74f, h * .755f, paint)
        paint.color = Color.BLACK
        var x = w * code.left
        var i = 0
        while (x < w * code.right) {
            val wide = 3f + (i * 7 % 5) * 2f
            canvas.drawRect(x, h * code.top, x + wide, h * code.bottom, paint)
            x += wide + 3f + (i * 11 % 4) * 2f
            i++
        }
        return bitmap
    }
}

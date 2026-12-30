package com.gpo.yoin.ui.inbox.image

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.data.inbox.image.ImagePlace
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.inbox.InboxImageReading
import java.io.File

/*
 * Pictures for the YOI-97 renders: a Weibo post, a Xiaohongshu note and a record photo, drawn once and saved as
 * the files the Inbox keeps. The screenshots keep their own light colours whatever the theme. [onLine] reports
 * where each named line sits (in the root, px), so the renders' read lines match the picture.
 */

/** The picture of an item with one, in the tests that need no more. */
internal const val OnePicture = "picture"

/** This song, named in [lines] of the picture [id], and [also] there. */
internal fun ImageSongUi.on(lines: List<Int>, also: List<ImagePlace> = emptyList(), id: String = OnePicture): ImageSongUi =
    copy(places = places + (id to listOf(ImagePlace(readTitle, readArtist, lines)) + also))

/** Every picture changed. */
internal fun InboxImageScreenState.pictured(change: (ImagePictureUi) -> ImagePictureUi): InboxImageScreenState = copy(pictures = pictures.map(change))

/** All of it, and each picture, has got this far. */
internal fun InboxImageScreenState.read(reading: InboxImageReading): InboxImageScreenState = pictured { it.copy(reading = reading) }.copy(reading = reading)

private val Ink = Color(0xFF222222)
private val Grey = Color(0xFF939393)

private fun Modifier.line(text: String, onLine: (String, Rect) -> Unit) = onGloballyPositioned { onLine(text, it.boundsInRoot()) }

@Composable
private fun StatusBar(time: String) {
    Row(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(time, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink))
        Spacer(Modifier.weight(1f))
        repeat(3) {
            Box(Modifier.padding(start = 4.dp).size(width = (8 + it * 3).dp, height = 8.dp).background(Ink, RoundedCornerShape(2.dp)))
        }
    }
}

internal const val WeiboBody = "下班路上随机到水野ハル的《また明日の駅で》，前奏一出来直接愣在地铁口。评论区说 ミナトノオト 的《夜明けの自転車》也要补，今晚就循环这两首。"

/** What each line of [WeiboBody] is called, before its words. */
internal const val BodyLine = "body:"

@Composable
internal fun WeiboShot(onLine: (String, Rect) -> Unit, modifier: Modifier = Modifier, body: String = WeiboBody) {
    Column(modifier.fillMaxWidth().background(Color.White)) {
        StatusBar("21:06")
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(YoinSymbols.Back, contentDescription = null, tint = Ink, modifier = Modifier.size(22.dp))
            Spacer(Modifier.weight(1f))
            Text("微博正文", style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink))
            Spacer(Modifier.weight(1f))
            Icon(YoinSymbols.MoreHorizontal, contentDescription = null, tint = Ink, modifier = Modifier.size(22.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFF0F0F0)))
        Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFFFFB26B), Color(0xFFE8656A)))))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    "晚风吹过的耳机",
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFFEB7350)),
                    modifier = Modifier.line("晚风吹过的耳机", onLine),
                )
                Text("12-14 21:02  来自 Pixel 9 Pro", style = TextStyle(fontSize = 11.sp, color = Grey))
            }
        }
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        Text(
            body,
            style = TextStyle(fontSize = 16.sp, lineHeight = 25.sp, color = Ink),
            onTextLayout = { layout = it },
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp).onGloballyPositioned { at ->
                // As a text reader has it: a line for each line of text.
                val l = layout ?: return@onGloballyPositioned
                val origin = at.boundsInRoot().topLeft
                repeat(l.lineCount) { i ->
                    val text = body.substring(l.getLineStart(i), l.getLineEnd(i, visibleEnd = true))
                    onLine(BodyLine + text, Rect(l.getLineLeft(i), l.getLineTop(i) + 8f, l.getLineRight(i), l.getLineBottom(i) - 8f).translate(origin))
                }
            },
        )
        Row(
            Modifier.padding(14.dp).fillMaxWidth().background(Color(0xFFF4F4F4), RoundedCornerShape(4.dp)).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(52.dp).background(Brush.linearGradient(listOf(Color(0xFF7FB6E8), Color(0xFFF3D9A4))), RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(10.dp))
            Column {
                Text("また明日の駅で", style = TextStyle(fontSize = 14.sp, color = Ink), modifier = Modifier.line("card-title", onLine))
                Text("水野ハル", style = TextStyle(fontSize = 12.sp, color = Grey), modifier = Modifier.line("card-artist", onLine))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("转发 128", "评论 46", "赞 2.1万").forEach { Text(it, style = TextStyle(fontSize = 12.sp, color = Grey)) }
        }
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(8.dp).background(Color(0xFFF2F2F2)))
        listOf("小鹿乱撞" to "这首真的是今年听过最多的", "雨天不出门" to "求 ミナトノオト 那首的现场版").forEach { (who, what) ->
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(Color(0xFFD9D4E8)))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(who, style = TextStyle(fontSize = 13.sp, color = Color(0xFF507DAF)))
                    Text(what, style = TextStyle(fontSize = 14.sp, color = Ink))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

internal val XhsSongs = listOf(
    "白瀬ナギ" to "Paper Moonrise",
    "Kohaku" to "踊る影法師",
    "柊そら" to "満ちる潮",
    "小雨書房" to "糸車",
    "Lumen 44" to "片道切符",
)

@Composable
internal fun XhsShot(onLine: (String, Rect) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(Color.White)) {
        StatusBar("23:40")
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(YoinSymbols.Back, contentDescription = null, tint = Ink, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFFB9D7C5)))
            Spacer(Modifier.width(8.dp))
            Text("日文歌搬运工", style = TextStyle(fontSize = 14.sp, color = Ink))
            Spacer(Modifier.weight(1f))
            Text(
                "关注",
                style = TextStyle(fontSize = 13.sp, color = Color(0xFFFF2442), fontWeight = FontWeight.Medium),
                modifier = Modifier.clip(CircleShape).background(Color(0x14FF2442)).padding(horizontal = 14.dp, vertical = 5.dp),
            )
        }
        Column(
            Modifier.fillMaxWidth().background(Color(0xFFF7EEDD)).padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "冬天循环的 5 首日文歌",
                style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3B2F2A)),
                modifier = Modifier.line("heading", onLine),
            )
            Spacer(Modifier.height(4.dp))
            XhsSongs.forEachIndexed { i, (artist, song) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE06C4F)))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(song, style = TextStyle(fontSize = 18.sp, color = Color(0xFF3B2F2A)), modifier = Modifier.line(song, onLine))
                        Text(artist, style = TextStyle(fontSize = 13.sp, color = Color(0xFF8C7B70)), modifier = Modifier.line(artist, onLine))
                    }
                }
            }
        }
        Text(
            "天冷就想听这些，一首比一首暖。#日文歌 #冬日歌单",
            style = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, color = Ink),
            modifier = Modifier.padding(14.dp),
        )
        Text("12-13  东京", style = TextStyle(fontSize = 11.sp, color = Grey), modifier = Modifier.padding(horizontal = 14.dp))
        Spacer(Modifier.height(16.dp))
    }
}

/** A record on a table: a picture with no words (Google Lens is the way in). */
@Composable
internal fun RecordPhoto(seed: Int, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawRect(Brush.linearGradient(listOf(Color(0xFF8A5A3B), Color(0xFF5E3A24), Color(0xFF7B4E31))))
        for (i in 0 until 14) {
            val y = size.height * (i / 14f) + (i % 3) * 3f
            drawLine(Color(0x22000000), Offset(0f, y), Offset(size.width, y + size.height * 0.04f), strokeWidth = 2f)
        }
        val s = size.minDimension * 0.62f
        val cx = size.width * 0.46f
        val cy = size.height * 0.52f
        rotate(-8f, Offset(cx, cy)) {
            drawCircle(Color(0xFF151515), radius = s * 0.47f, center = Offset(cx + s * 0.36f, cy))
            for (r in 1..6) {
                drawCircle(Color(0x33FFFFFF), radius = s * (0.18f + r * 0.045f), center = Offset(cx + s * 0.36f, cy), style = Stroke(1f))
            }
            drawCircle(Color(0xFFE2B33C), radius = s * 0.1f, center = Offset(cx + s * 0.36f, cy))
            val tl = Offset(cx - s / 2f, cy - s / 2f)
            val hue = (seed * 37f) % 360f
            val sky = Color.hsv(hue, 0.35f, 0.95f)
            val sea = Color.hsv((hue + 30f) % 360f, 0.6f, 0.55f)
            drawRect(Brush.verticalGradient(listOf(sky, Color(0xFFF6E7C8)), startY = tl.y, endY = tl.y + s * 0.62f), topLeft = tl, size = Size(s, s * 0.62f))
            drawRect(sea, topLeft = Offset(tl.x, tl.y + s * 0.62f), size = Size(s, s * 0.38f))
            drawCircle(Color(0xFFF2724B), radius = s * 0.16f, center = Offset(tl.x + s * 0.62f, tl.y + s * 0.5f))
            for (k in 0 until 4) {
                val y = tl.y + s * (0.7f + k * 0.07f)
                drawLine(Color(0x66FFFFFF), Offset(tl.x + s * 0.12f, y), Offset(tl.x + s * (0.8f - k * 0.1f), y), strokeWidth = 3f)
            }
        }
        drawRect(Brush.radialGradient(listOf(Color(0x33FFF3D6), Color.Transparent), center = Offset(size.width * 0.2f, size.height * 0.1f), radius = size.maxDimension * 0.8f))
    }
}

/** A picture drawn once and kept as a file, and where each of its lines is (px in it). */
internal class KeptShot(val path: String, val width: Int, val height: Int, val lines: Map<String, Rect>)

/** The pictures a render keeps before its screens, one at a time: [name] drawn and saved in [dir]. */
@Composable
internal fun Shot(name: String, onLine: (String, Rect) -> Unit) {
    // Small enough that a long one fits the lowest window it is drawn in.
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density / 1.6f, 1f)) {
        Box(Modifier.width(360.dp).testTag("picture")) {
            when (name) {
                "weibo" -> WeiboShot(onLine)
                "xhs" -> XhsShot(onLine)
                "many" -> ManyShot(onLine)
                // Its first title breaks over two lines.
                "broken" -> WeiboShot(onLine, body = "昨天下班路上" + WeiboBody.removePrefix("下班路上"))
                "chart" -> ChartShot(onLine)
                "wide" -> WideShot(onLine)
                else -> RecordPhoto(seed = 4, modifier = Modifier.size(360.dp, 420.dp))
            }
        }
    }
}

/** Saves the [Shot] on screen, with the [lines] it reported. */
internal fun ComposeContentTestRule.keepShot(name: String, dir: File, lines: Map<String, Rect>): KeptShot {
    val node = onNodeWithTag("picture")
    val origin = node.fetchSemanticsNode().boundsInRoot
    val bitmap = node.captureToImage().asAndroidBitmap()
    val file = File(dir, "$name.png")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return KeptShot(file.absolutePath, bitmap.width, bitmap.height, lines.mapValues { (_, r) -> r.translate(-origin.left, -origin.top) })
}

/** [shots] one under the other: a scrolling screenshot. */
internal fun stacked(name: String, dir: File, shots: List<KeptShot>): KeptShot {
    val whole = Bitmap.createBitmap(shots.maxOf { it.width }, shots.sumOf { it.height }, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(whole)
    val lines = LinkedHashMap<String, Rect>()
    var top = 0
    shots.forEach { shot ->
        canvas.drawBitmap(android.graphics.BitmapFactory.decodeFile(shot.path), 0f, top.toFloat(), null)
        shot.lines.forEach { (line, at) -> lines[line] = at.translate(0f, top.toFloat()) }
        top += shot.height
    }
    val file = File(dir, "$name.png")
    file.outputStream().use { whole.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return KeptShot(file.absolutePath, whole.width, whole.height, lines)
}

internal val WideSongs = listOf("海と鹿" to "遠雷", "Tidewater" to "Slow Ferry", "こまち座" to "自転車になりたい", "Half Lantern" to "Dawn Bicycle")

/** A window of a desktop player: wider than it is tall. */
@Composable
internal fun WideShot(onLine: (String, Rect) -> Unit) {
    Row(Modifier.fillMaxWidth().height(190.dp).background(Color(0xFF1D2430))) {
        Column(Modifier.width(76.dp).background(Color(0xFF161B25)).padding(8.dp).height(174.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            repeat(6) { Box(Modifier.size(width = (34 + it % 3 * 9).dp, height = 6.dp).background(Color(0xFF39445A), CircleShape)) }
        }
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("最近播放", style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White), modifier = Modifier.line("最近播放", onLine))
            WideSongs.forEachIndexed { i, (artist, song) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(20.dp).background(Color.hsv(i * 80f, .4f, .8f), RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(10.dp))
                    Text(song, style = TextStyle(fontSize = 11.sp, color = Color.White), modifier = Modifier.line(song, onLine))
                    Spacer(Modifier.weight(1f))
                    Text(artist, style = TextStyle(fontSize = 10.sp, color = Grey), modifier = Modifier.line("$song/$artist", onLine))
                }
            }
        }
    }
}

/** A chart as its app lists it: the place, the title and the artist on one line; the fourth title begins with a number. */
internal val ChartSongs = XhsSongs.take(3) + ("NORTH LAMP" to "7 Lanterns") + XhsSongs.drop(3)

@Composable
internal fun ChartShot(onLine: (String, Rect) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color(0xFFEFF4FA)).padding(horizontal = 20.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("本周热歌榜", style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink), modifier = Modifier.line("本周热歌榜", onLine))
        ChartSongs.forEachIndexed { i, (artist, song) ->
            val text = "${i + 1} $song |$artist"
            Text(text, style = TextStyle(fontSize = 19.sp, color = Ink), modifier = Modifier.line(text, onLine))
        }
    }
}

internal val ManySongs = XhsSongs + listOf(
    "ミナトノオト" to "群青の坂",
    "水野ハル" to "Citron",
    "あおいろ" to "向日葵通り",
    "NORTH LAMP" to "なんでもない朝",
    "Grey Heron" to "白い昼",
    "灯台守" to "Postcards",
    "月の裏庭" to "more than rain",
)

/** A long note of an app in its dark theme: twelve songs, one screen and a half of them. */
@Composable
internal fun ManyShot(onLine: (String, Rect) -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF14101C)).padding(horizontal = 24.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        ManySongs.forEach { (artist, song) ->
            Column {
                Text(song, style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF1ECF7)), modifier = Modifier.line(song, onLine))
                Text(artist, style = TextStyle(fontSize = 14.sp, color = Grey), modifier = Modifier.line("$song/$artist", onLine))
            }
        }
    }
}

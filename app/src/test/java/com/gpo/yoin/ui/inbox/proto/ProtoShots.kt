package com.gpo.yoin.ui.inbox.proto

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.symbols.YoinSymbols

/*
 * The fake screenshots. They are pictures someone took on their phone, so they keep their own (light) colours in
 * the dark theme too. [highlight] marks what text recognition read as a song, an artist or an album.
 */

private val Ink = Color(0xFF222222)
private val Grey = Color(0xFF939393)

/** [text] with each of [marks] underlaid by [highlight] (null = plain). */
internal fun marked(text: String, marks: List<String>, highlight: Color?): AnnotatedString = buildAnnotatedString {
    if (highlight == null) {
        append(text)
        return@buildAnnotatedString
    }
    var i = 0
    while (i < text.length) {
        val hit = marks.filter { text.startsWith(it, i) }.maxByOrNull { it.length }
        if (hit != null) {
            withStyle(SpanStyle(background = highlight, fontWeight = FontWeight.SemiBold)) { append(hit) }
            i += hit.length
        } else {
            append(text[i])
            i++
        }
    }
}

@Composable
private fun StatusBar(time: String) {
    Row(
        Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink))
        Spacer(Modifier.weight(1f))
        repeat(3) {
            Box(Modifier.padding(start = 4.dp).size(width = (8 + it * 3).dp, height = 8.dp).background(Ink, RoundedCornerShape(2.dp)))
        }
    }
}

private val weiboMarks = listOf("米津玄師", "さよーならまたいつか！", "YOASOBI", "アイドル")

@Composable
internal fun WeiboShot(highlight: Color?) {
    val body = TextStyle(fontSize = 16.sp, lineHeight = 25.sp, color = Ink)
    Column(Modifier.fillMaxWidth().background(Color.White)) {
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
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFFFFB26B), Color(0xFFE8656A)))),
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text("晚风吹过的耳机", style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFFEB7350)))
                Text("12-14 21:02  来自 Pixel 9 Pro", style = TextStyle(fontSize = 11.sp, color = Grey))
            }
        }
        Text(
            marked(
                "下班路上随机到米津玄師的《さよーならまたいつか！》，前奏一出来直接愣在地铁口。评论区说 YOASOBI 的《アイドル》也要补，今晚就循环这两首。",
                weiboMarks,
                highlight,
            ),
            style = body,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp),
        )
        // The shared-song card a post carries.
        Row(
            Modifier.padding(14.dp).fillMaxWidth().background(Color(0xFFF4F4F4), RoundedCornerShape(4.dp)).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(52.dp).background(
                    Brush.linearGradient(listOf(Color(0xFF7FB6E8), Color(0xFFF3D9A4))),
                    RoundedCornerShape(2.dp),
                ),
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(marked("さよーならまたいつか！", weiboMarks, highlight), style = TextStyle(fontSize = 14.sp, color = Ink))
                Text(marked("米津玄師", weiboMarks, highlight), style = TextStyle(fontSize = 12.sp, color = Grey))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("转发 128", "评论 46", "赞 2.1万").forEach {
                Text(it, style = TextStyle(fontSize = 12.sp, color = Grey))
            }
        }
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(8.dp).background(Color(0xFFF2F2F2)))
        listOf(
            "小鹿乱撞" to "这首真的是今年听过最多的",
            "雨天不出门" to "求 YOASOBI 那首的现场版",
        ).forEach { (who, what) ->
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(Color(0xFFD9D4E8)))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(who, style = TextStyle(fontSize = 13.sp, color = Color(0xFF507DAF)))
                    Text(marked(what, weiboMarks, highlight), style = TextStyle(fontSize = 14.sp, color = Ink))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

private val xhsMarks = listOf("First Love", "踊り子", "満ちてゆく", "糸", "カタオモイ", "宇多田ヒカル", "Vaundy", "藤井風", "中島みゆき", "Aimer")

@Composable
internal fun XhsShot(highlight: Color?) {
    Column(Modifier.fillMaxWidth().background(Color.White)) {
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
        // The note's picture: a cream card with a hand-made list.
        Column(
            Modifier.fillMaxWidth().background(Color(0xFFF7EEDD)).padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("冬天循环的 5 首日文歌", style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3B2F2A)))
            Spacer(Modifier.height(4.dp))
            listOf(
                "宇多田ヒカル" to "First Love",
                "Vaundy" to "踊り子",
                "藤井風" to "満ちてゆく",
                "中島みゆき" to "糸",
                "Aimer" to "カタオモイ",
            ).forEachIndexed { i, (artist, song) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE06C4F)))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(marked(song, xhsMarks, highlight), style = TextStyle(fontSize = 18.sp, color = Color(0xFF3B2F2A)))
                        Text(marked(artist, xhsMarks, highlight), style = TextStyle(fontSize = 13.sp, color = Color(0xFF8C7B70)))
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

/** The theme's highlight for recognised names inside a screenshot. */
@Composable
internal fun ocrHighlight(): Color {
    // The screenshot stays light in the dark theme: mark it with the scheme's darker primary there.
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    return (if (dark) scheme.inversePrimary else scheme.primary).copy(alpha = 0.24f)
}

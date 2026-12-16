package com.gpo.yoin.ui.inbox.proto

/*
 * YOI-97 Inbox redesign prototype (visual only, fake data). Lives in the test source set so none of it ships,
 * and nothing here is wired: no OCR, no ML Kit, no Lens. The "recognised" names are written by hand below.
 */

/** What a magic-search chip found in a screenshot or a piece of text. Tapping one runs a Yoin search. */
internal enum class ChipKind { Song, Artist, Album }

internal data class ProtoChip(val label: String, val kind: ChipKind)

/** The fake screenshots the prototype draws (see ProtoShots.kt). */
internal enum class ShotKind { Weibo, Xhs }

internal sealed interface ProtoItem {
    val id: String

    /** 0 today, 1 yesterday, 2 the day before. */
    val day: Int
    val time: String

    data class Shot(
        override val id: String,
        override val day: Int,
        override val time: String,
        val shot: ShotKind,
        val source: String,
        val chips: List<ProtoChip>,
    ) : ProtoItem

    /** A photo with no readable text (a record sleeve on a table): Lens is the way in. */
    data class Photo(
        override val id: String,
        override val day: Int,
        override val time: String,
        val seed: Int,
    ) : ProtoItem

    data class Link(
        override val id: String,
        override val day: Int,
        override val time: String,
        val domain: String,
        val title: String,
        val chips: List<ProtoChip>,
    ) : ProtoItem

    data class Note(
        override val id: String,
        override val day: Int,
        override val time: String,
        val body: String,
        val chips: List<ProtoChip>,
    ) : ProtoItem

    data class Audio(
        override val id: String,
        override val day: Int,
        override val time: String,
        val name: String,
        val length: String,
        val source: String,
    ) : ProtoItem

    /** Already matched to a song in the listener's account. */
    data class Song(
        override val id: String,
        override val day: Int,
        override val time: String,
        val title: String,
        val artist: String,
        val album: String,
        val seed: Int,
        val from: String,
    ) : ProtoItem
}

internal object ProtoContent {
    val weiboChips = listOf(
        ProtoChip("さよーならまたいつか！", ChipKind.Song),
        ProtoChip("米津玄師", ChipKind.Artist),
        ProtoChip("アイドル", ChipKind.Song),
        ProtoChip("YOASOBI", ChipKind.Artist),
    )

    val xhsChips = listOf(
        ProtoChip("踊り子", ChipKind.Song),
        ProtoChip("満ちてゆく", ChipKind.Song),
        ProtoChip("First Love", ChipKind.Song),
        ProtoChip("糸", ChipKind.Song),
        ProtoChip("カタオモイ", ChipKind.Song),
    )

    val weibo = ProtoItem.Shot("shot1", 0, "21:08", ShotKind.Weibo, "微博截图", weiboChips)
    val xhs = ProtoItem.Shot("shot2", 1, "23:41", ShotKind.Xhs, "小红书截图", xhsChips)
    val photo = ProtoItem.Photo("photo1", 0, "18:20", seed = 6)
    val link = ProtoItem.Link(
        "link1", 0, "12:03", "bilibili.com",
        "【4K 现场】藤井風《死ぬのがいいわ》日本武道馆",
        listOf(ProtoChip("死ぬのがいいわ", ChipKind.Song), ProtoChip("藤井風", ChipKind.Artist)),
    )
    val note = ProtoItem.Note(
        "note1", 1, "20:15",
        "朋友说一定要听：Fishmans 的《ナイトクルージング》，还有落日飞车《My Jinji》",
        listOf(ProtoChip("ナイトクルージング", ChipKind.Song), ProtoChip("Fishmans", ChipKind.Artist), ProtoChip("My Jinji", ChipKind.Song)),
    )
    val audio = ProtoItem.Audio("audio1", 1, "22:47", "livehouse 录的一段.m4a", "0:48", "录音机")
    val song = ProtoItem.Song("song1", 0, "21:09", "夜に駆ける", "YOASOBI", "THE BOOK", seed = 4, from = "从截图里找到")
    val song2 = ProtoItem.Song("song2", 2, "09:30", "旅行的意义", "陈绮贞", "华丽的冒险", seed = 9, from = "QQ 音乐链接")
    val note2 = ProtoItem.Note(
        "note2", 2, "08:12",
        "便利店里放的那首 city pop，女声，副歌有「プラスティック」",
        listOf(ProtoChip("プラスティック・ラブ", ChipKind.Song), ProtoChip("竹内まりや", ChipKind.Artist)),
    )

    /** The pinboard's and the calm grid's order: everything on the first screen of a phone. */
    val wall: List<ProtoItem> = listOf(weibo, note, song, photo, link, audio, xhs, song2, note2)
}

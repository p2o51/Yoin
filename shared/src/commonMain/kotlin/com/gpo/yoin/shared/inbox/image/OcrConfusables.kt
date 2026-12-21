package com.gpo.yoin.shared.inbox.image

/**
 * Characters a text reader takes for one another (the Pixel 11 Pro retest: 潘多拉 read as 藩多粒, 未来 as 末来, 乐正绫
 * as 乐正续, 硬糖 as 便糖). [fold] writes each group as one, so a misread title still comes near its song; only ever
 * for a song to check ([ImageSongJudge.nearlyTheTitle]), never one found for sure.
 */
object OcrConfusables {
    private val GROUPS = listOf(
        "未末", "己已巳", "土士", "人入八", "天夭", "日曰", "戊戍戌", "拨拔", "候侯", "薄簿", "汩汨", "折析", "免兔",
        "刺剌", "晴睛", "杨扬", "绫续", "硬便", "潘藩", "拉粒", "大太犬", "千干于", "体休", "间问", "见贝",
        "仑仓", "仿访", "徒徙", "森淼", "母毋", "玉王", "辨辩", "壁璧", "崇祟",
    )

    private val CANONICAL: Map<Char, Char> = buildMap {
        for (group in GROUPS) for (c in group) if (c !in this) put(c, group.first())
    }

    /**
     * [text] with each confusable character written as its group's first, the more common one (末来 → 未来): the
     * title as it was likely written.
     */
    fun fold(text: String): String = buildString(text.length) { for (c in text) append(CANONICAL[c] ?: c) }
}

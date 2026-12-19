package com.gpo.yoin.shared.data.lyrics

import com.gpo.yoin.shared.data.model.LyricCreditRole

/**
 * The lyric-credits regression corpus (YOI-42): real lyrics from NetEase, QQ and LRCLIB, and lyrics in their
 * shapes, each line marked by hand. `C|` lines are credits or notices that must leave the lyrics, `L|` lines are
 * sung (or spoken, or a marker) and must stay. Blank lines don't count either way (the parser drops them).
 *
 * [LyricCreditsCorpusTest] holds the extractor to every mark (no false positive, no false negative) and to the
 * credits each [Case] expects About to show; [LyricCreditsGolden] writes what it computes for HarmonyOS's Dart
 * port and iOS to replay.
 */
internal object LyricCreditsCorpus {

    class Case(
        val name: String,
        val marked: String,
        /** Names About shows for each headline role; only the roles listed are checked. */
        val headlines: Map<LyricCreditRole, String> = emptyMap(),
        /** The other roles, in file order, as About shows them; null = not checked. */
        val others: List<String>? = null,
        /** The notices, in file order; null = not checked. */
        val notices: List<String>? = null,
    ) {
        private val rows = marked.trimIndent().lines().filter(String::isNotBlank)

        /** The lyrics as the source sends them. */
        val lrc: String = rows.joinToString("\n") { it.substring(2) } + "\n"

        /** The non-blank lines that must be left, in order. */
        val kept: List<String> = rows.filter { it.startsWith("L|") }.map { lineText(it.substring(2)) }

        /** The non-blank lines that must go. */
        val credits: List<String> =
            rows.filter { it.startsWith("C|") }.map { lineText(it.substring(2)) }.filter(String::isNotEmpty)

        init {
            require(rows.all { it.startsWith("C|") || it.startsWith("L|") }) { "unmarked line in $name" }
        }

        private fun lineText(line: String): String =
            if (META.matches(line.trim())) "" else line.replace(STAMP, "").trim()
    }

    private val STAMP = Regex("""^(\[\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?])+""")
    private val META = Regex("""^\[[a-zA-Z]+:[^\]]*]$""")

    val cases: List<Case> = listOf(
        // ── YOI-42: the song in the report ──
        Case(
            "NetEase 2166119486, 焦迈奇 - 在外星人眼中我是他们的人 (fetched 2026-12-04; JSON head lines as LRC)",
            """
            C|[00:00.00]作词: 焦迈奇
            C|[00:00.75]作曲: 焦迈奇
            C|[00:01.50]编曲: 冯翰铭
            C|[00:02.25]制作人: 冯翰铭
            C|[00:03.000] 编曲Music Arranged by：冯翰铭
            C|[00:04.000] 制作人Produced by：冯翰铭
            C|[00:05.549]
            L|[00:21.581] 外星语：
            L|[00:23.475] 什么 什么
            L|[00:24.592] 自由配对的夫妻们
            L|[00:26.829] 搭配着肺片
            L|[00:31.119] 什么 什么
            L|[00:32.302] 你的噬元兽
            L|[00:34.753] 和提问用语同名同姓
            L|[00:38.886] 什么 什么
            L|[00:39.895] 我在你的眼中
            L|[00:41.918] 是漂浮的废铁
            L|[00:46.479] 什么 什么
            L|[00:47.583] 你在我的眼中
            L|[00:49.637] 是紧要的一切
            L|[00:52.619] 国语：
            L|[00:53.920] %!…**${'$'}# …*&%￥&
            L|[00:58.071] 他说他想学会这里的方言
            L|[01:01.902] %!…**${'$'}# …*&%￥&
            L|[01:05.590] 他说他对买卖缺乏些经验
            L|[01:09.398] %!…**${'$'}# …*&%￥&
            L|[01:13.385] 他说他想学会这里的表情
            L|[01:17.222] %!…**${'$'}# …*&%￥&
            L|[01:21.097] 他说我在他们眼中
            L|[01:24.164] 国语/外星语：
            L|[01:24.484] 在外星人眼中我是我是他们的人
            L|[01:28.450] 在外星人眼中你是你是别人的人
            L|[01:32.155] 在地球人眼中我是
            L|[01:34.358] 我是爱好流浪的人
            L|[01:39.772] 在地球人眼中我是我是他们的人
            L|[01:43.670] 在地球人眼中我是我是说谎的人
            L|[01:47.528] 在外星人眼中你是
            L|[01:49.860] 你是没有威胁的人
            L|[01:54.499] 国语：
            L|[01:55.574] 他说他想学会这里的方言
            L|[01:58.316] 他说他对买卖缺乏些经验
            L|[02:03.711] 他说他想学会这里的表情
            L|[02:08.139] 还想学做夫妻肺片
            L|[02:11.055] 什么 什么
            L|[02:12.004] 我在你的眼中
            L|[02:13.978] 是漂浮的废铁
            L|[02:18.552] 什么 什么
            L|[02:19.541] 你在我的眼中
            L|[02:21.660] 是紧要的一切
            L|[02:26.326] %!…**${'$'}# …*&%￥&
            L|[02:29.862] 他说他学不会这里的方言
            L|[02:32.129] 他说他对买卖存在些偏见
            L|[02:33.987] %!…**${'$'}# …*&%￥&
            L|[02:37.760] 他说他学会了这里的表情
            L|[02:39.783] 他说他想学做夫妻肺片
            L|[02:41.615] %!…**${'$'}# …*&%￥&
            L|[02:45.278] 他说他学不会这里的方言
            L|[02:47.282] 他说他对买卖存在些偏见
            L|[02:49.386] %!…**${'$'}# …*&%￥&
            L|[02:52.928] 他说他学会了这里的表情
            L|[02:54.962] 他说他想学做夫妻肺片
            L|[02:57.914] 国语/外星语：
            L|[02:58.531] 在外星人眼中我是我是他们的人
            L|[03:02.470] 在外星人眼中你是你是别人的人
            L|[03:06.096] 在地球人眼中我是
            L|[03:08.529] 我是爱好流浪的人
            L|[03:13.726] 在地球人眼中我是我是他们的人
            L|[03:17.525] 在地球人眼中我是我是说谎的人
            L|[03:21.503] 在外星人眼中你是
            L|[03:23.844] 你是没有威胁的人
            L|[03:28.731] 国语：
            L|[03:29.183] 你像我 我是你
            L|[03:30.065] 我和你 讨论着
            L|[03:31.115] 关于别人看待自己的问题
            L|[03:33.111] 我爱你 你恨我
            L|[03:34.086] 很矛盾 看我们
            L|[03:35.129] 有着地球人的行为和举止
            L|[03:37.158] 想着外星球的问题
            L|[03:44.483] 你像我 我是你
            L|[03:45.687] 我和你 讨论着
            L|[03:46.522] 关于别人看待自己的问题
            L|[03:52.144] 我爱你 你恨我
            L|[03:53.077] 很矛盾 看我们
            L|[03:54.249] 有着地球人的行为和举止
            L|[03:57.648] 想着外星球的问题
            C|[03:59.866]
            C|[04:00.284] 合成器/吉他/音乐编程Synth &Electric Guitars &All Programming by：冯翰铭
            C|[04:00.916] 主唱录音Vocal Recorded by：Aydos@Studio ２１A
            C|[04:01.440] 混音制作/母带工程Mixed &Mastered by：周天澈@Studio ２１A
            C|[04:01.903] OP/SP/出品：北京有此山文化传媒有限公司
            C|[04:02.315] 出品人/总策划：奚韬
            C|[04:02.682] 「版权所有未经许可请勿使用」
            """,
            headlines = mapOf(
                LyricCreditRole.Lyricist to "焦迈奇",
                LyricCreditRole.Composer to "焦迈奇",
                LyricCreditRole.Arranger to "冯翰铭",
                LyricCreditRole.Producer to "冯翰铭",
            ),
            others = listOf("合成器/吉他/音乐编程", "主唱录音", "混音制作/母带工程"),
            notices = listOf("OP/SP/出品：北京有此山文化传媒有限公司", "出品人/总策划：奚韬", "「版权所有未经许可请勿使用」"),
        ),
        // ── YOI-42 follow-up: ILLIT "little monster" (owner's screenshot 2026-12-06: "All Instruments：Jesse Shatkin"
        // stayed as the first lyric line on a build before #478) ──
        Case(
            "QQ 583588931, ILLIT - little monster (bomb) (fetched 2026-12-06; NetEase 2716140709 has the same lines)",
            """
            C|[ti:little monster]
            C|[ar:ILLIT (아일릿)]
            C|[al:bomb]
            C|[by:]
            C|[offset:0]
            C|[00:00.00]little monster - ILLIT (아일릿)
            C|[00:00.35]词：Caroline Ailin/Jesse Shatkin/dyvahh/danke/"hitman" bang/VINCENZO/1월 8일/3! (lalala studio)/Maryjane (lalala studio)/DANA/김보은 (Jamfactory)/이경 (wavecloud)/소도연 (wavecloud)/Vendors (CHILLER)/Vendors (Owl)/조윤경/bay (153/Joombas)/미아 (153/Joombas)/이이진/Ellie Suh (153/Joombas)/윤채 (MUMW)
            C|[00:02.01]曲：Caroline Ailin/Jesse Shatkin/dyvahh/danke/"hitman" bang/VINCENZO/1월 8일/3! (lalala studio)/Maryjane (lalala studio)/DANA/김보은 (Jamfactory)/이경 (wavecloud)/소도연 (wavecloud)/Vendors (CHILLER)/Vendors (Owl)/조윤경/bay (153/Joombas)/미아 (153/Joombas)/이이진/Ellie Suh (153/Joombas)/윤채 (MUMW)
            C|[00:03.68]Produced by：Jesse Shatkin
            C|[00:03.94](Caroline Ailin/Jesse Shatkin/dyvahh/danke/"hitman" bang/VINCENZO/1월 8일/3! (lalala studio)/Maryjane (lalala studio)/DANA/김보은 (Jamfactory)/이경 (wavecloud)/소도연 (wavecloud)/Vendors (CHILLER)/Vendors (Owl)/조윤경/bay (153/Joombas)/미아 (153/Joombas)/이이진/Ellie Suh (153/Joombas)/윤채 (MUMW))
            C|[00:05.61]All Instruments：Jesse Shatkin
            C|[00:05.87]Background Vocal：Sophia Pae
            C|[00:06.14]Vocal Arrangement：신쿵
            C|[00:06.31]Digital Editing：신쿵
            C|[00:06.49]Recording Engineer：이동근 @ HYBE Studio
            C|[00:06.84]Mix Engineer：Josh Gudwin @ Henson Studios, Los Angeles, CA (Assisted by Felix Byrne)
            L|[00:07.89]뭔가 좀 이상해 I don't know what it is
            L|[00:10.83]내 맘속 수백 개의 세포들도 쉴 틈 없이
            L|[00:14.61]쉿 뭔가 우릴 쫓아오고 있어 들리니?
            L|[00:19.06]그냥 둘 순 없는걸
            L|[00:21.42]We're creating a monster
            L|[00:23.97]거대해 못된 stress
            L|[00:25.73]커다란 그릇에 마구 넣어
            L|[00:29.08]Let's eat all the monsters
            L|[00:31.50]전부 집어삼켜
            L|[00:33.32]당장 해치울래 한입 가득
            L|[00:36.81]I don't wanna know
            L|[00:37.54]I don't wanna know
            L|[00:38.22]I don't wanna know
            L|[00:38.93]I don't wanna know
            L|[00:39.63]I don't wanna know
            L|[00:40.35]I don't wanna know
            L|[00:41.48]I don't wanna know
            L|[00:42.24]I don't wanna know
            L|[00:42.97]I don't wanna know
            L|[00:43.65]I don't wanna know
            L|[00:44.36]Anymore
            L|[00:45.38]I don't wanna know
            L|[00:46.02]I don't wanna know
            L|[00:46.69]I don't wanna know
            L|[00:47.40]I don't wanna know
            L|[00:49.07]한입에 다 먹어 버릴 거야
            L|[00:52.79]달콤쌉싸름 처음 맛본 괴물의 맛
            L|[00:56.31]이 슬픔들은 찐득해 달라붙어 막
            L|[00:59.51]자 유인해 오는 길목에 덫을 놓고 let's count
            L|[01:03.78]쉿 지금이야 잡아 꽉
            L|[01:06.44]We're creating a monster
            L|[01:08.99]포획해 못된 stress
            L|[01:10.87]커다란 그릇에 마구 섞어
            L|[01:14.24]Let's eat all the monsters
            L|[01:16.47]전부 집어삼켜
            L|[01:18.33]당장 해치울래 한입 가득
            L|[01:21.89]I don't wanna know
            L|[01:22.55]I don't wanna know
            L|[01:23.21]I don't wanna know
            L|[01:23.89]I don't wanna know
            L|[01:24.66]I don't wanna know
            L|[01:25.33]I don't wanna know
            L|[01:26.56]I don't wanna know
            L|[01:27.25]I don't wanna know
            L|[01:27.94]I don't wanna know
            L|[01:28.66]I don't wanna know
            L|[01:29.38]Anymore
            L|[01:30.40]I don't wanna know
            L|[01:31.02]I don't wanna know
            L|[01:31.71]I don't wanna know
            L|[01:32.43]I don't wanna know
            L|[01:34.08]한입에 다 먹어 버릴 거야
            L|[01:37.83]뭔가 좀 이상해 I don't know what it is
            L|[01:40.79]내 맘속 수백 개의 세포들도 쉴 틈 없이
            L|[01:44.63]자꾸만 괴롭혀 절대 용서 못 해
            L|[01:49.11]가만두지 않겠어
            L|[01:51.34]We're creating a monster
            L|[01:54.05]꿀꺽 삼킬수록
            L|[01:55.92]불안은 사라져 녹아내려
            L|[01:59.25]Let's eat all the monsters
            L|[02:01.40]잔뜩 배부르게 먹고 나면
            L|[02:04.45]곧 지나갈 거야
            L|[02:06.79]I don't wanna know
            L|[02:07.48]I don't wanna know
            L|[02:08.20]I don't wanna know
            L|[02:08.92]I don't wanna know
            L|[02:09.63]I don't wanna know
            L|[02:10.31]I don't wanna know
            L|[02:11.51]I don't wanna know
            L|[02:12.26]I don't wanna know
            L|[02:12.98]I don't wanna know
            L|[02:13.62]I don't wanna know
            L|[02:14.33]Anymore
            L|[02:15.33]I don't wanna know
            L|[02:16.00]I don't wanna know
            L|[02:16.69]I don't wanna know
            L|[02:17.40]I don't wanna know
            L|[02:19.04]한입에 다 먹어 버릴 거야
            """,
            others = listOf(
                "All Instruments",
                "Background Vocal",
                "Vocal Arrangement",
                "Digital Editing",
                "Recording Engineer",
                "Mix Engineer",
            ),
        ),
        Case(
            "All Instruments as the last credit before the lyrics (the head above holds a headline)",
            """
            C|[00:03.68]Produced by：Jesse Shatkin
            C|[00:05.61]All Instruments：Jesse Shatkin
            L|[00:07.89]뭔가 좀 이상해 I don't know what it is
            L|[00:10.83]내 맘속 수백 개의 세포들도 쉴 틈 없이
            """,
            others = listOf("All Instruments"),
        ),
        Case(
            "A lone All Instruments credit naming a person",
            """
            C|[00:05.61]All Instruments：Jesse Shatkin
            L|[00:07.89]뭔가 좀 이상해 I don't know what it is
            L|[00:10.83]내 맘속 수백 개의 세포들도 쉴 틈 없이
            """,
            others = listOf("All Instruments"),
        ),
        Case(
            "Two lone credits: Additional Vocals and a studio engineer",
            """
            C|[00:01.20]Additional Vocals: Sophia Pae, Ellie Suh
            C|[00:01.60]Recording Engineer: 이동근 @ HYBE Studio
            L|[00:09.00]I wake up in the city lights
            L|[00:13.00]Running till the morning comes
            """,
            others = listOf("Additional Vocals", "Recording Engineer"),
        ),
        Case(
            "Guitar & Bass and Strings, unsynced, before an English verse",
            """
            C|Guitar & Bass: John Smith
            C|Strings: Ludwig van Beethoven
            L|Hello darkness, my old friend
            L|I've come to talk with you again
            """,
            others = listOf("Guitar & Bass", "Strings"),
        ),
        Case(
            "Korean and Chinese instrument labels between credits (악기, 乐器)",
            """
            C|[00:00.00]作词：A
            C|[00:00.50]作曲：B
            C|[00:01.00]악기 연주：김철수
            C|[00:01.50]全部乐器：李四
            L|[00:10.00]첫 번째 줄
            L|[00:14.00]두 번째 줄
            """,
            others = listOf("악기 연주", "全部乐器"),
        ),
        // ── YOI-145: bilingual labels (owner's screenshot 2026-12-19: the whole head block, from "歌手Singer：那艺娜"
        // down, stayed in the lyrics view; "歌手Singer" was a label no list knew, so the head run was cut before it) ──
        Case(
            "NetEase 3468802767, 那艺娜 - 三万孤单 (fetched 2026-12-19)",
            """
            C|[00:00.000] 歌手Singer : 那艺娜
            C|[00:00.930] 词 Lyricist : 潇然
            C|[00:01.860] 曲Composer : 潇然
            C|[00:02.790] 编曲Arranger : 颖琴思
            C|[00:03.720] 吉他Guitar : Tina
            C|[00:04.650] 贝斯Bass : Tina
            C|[00:05.580] 制作人Producer : 潇然
            C|[00:06.510] 和声编写Vocal Arrangement : Lin/小手鹅_
            C|[00:07.440] 和声 Backing vocals : 小手鹅_/Lin/姜冉
            C|[00:08.370] 录音棚 Recording Studio : 31 Studio
            C|[00:09.300] 人声录音Recording Engineer : 落灀@31 Studio
            C|[00:10.230] 音频编辑Audio Editor : 落灀@31 Studio
            C|[00:11.160] 混音师 Mixing Engineer : 姜冉
            C|[00:12.090] 母带处理Mastering Engineer : 姜冉
            C|[00:13.020] 艺人宣发Artist Promotion : 明大侠jomin
            C|[00:13.950] 出品人 : 张兵
            L|[00:14.880]山不转水转
            L|[00:17.959]岁月轮换
            L|[00:20.157]谁能来给我补偿
            L|[00:24.889]迷茫的人生
            L|[00:27.188]越睡越晚
            L|[00:29.179]习惯了胡思乱想
            L|[00:34.115]红尘悠悠啊
            L|[00:36.543]潇洒太难
            L|[00:38.679]缘来一半就了断
            L|[00:43.633]如果孟婆汤
            L|[00:45.823]能让我忘
            L|[00:47.972]请给我来三碗
            L|[00:51.802]越长大越孤单
            L|[00:54.026]越没有知心的伴
            L|[00:56.389]一个人 也算是地久天长
            L|[01:00.961]越长大越孤单
            L|[01:03.224]越活久越是坦荡
            L|[01:05.470]再没有人能让我心伤
            L|[01:19.772]山不转水转
            L|[01:21.990]岁月轮换
            L|[01:24.257]谁能来给我补偿
            L|[01:28.957]迷茫的人生
            L|[01:31.198]越睡越晚
            L|[01:33.162]习惯了胡思乱想
            L|[01:38.458]红尘悠悠啊
            L|[01:40.556]潇洒太难
            L|[01:42.695]缘来一半就了断
            L|[01:47.592]如果孟婆汤
            L|[01:49.873]能让我忘
            L|[01:51.986]请给我来三碗
            L|[01:55.838]越长大越孤单
            L|[01:57.793]越没有知心的伴
            L|[02:00.361]一个人也算是地久天长
            L|[02:04.961]越长大越孤单
            L|[02:07.289]越活久越是坦荡
            L|[02:09.473]再没有人能让我心伤
            L|[02:15.646]我自己也可以爱
            L|[02:16.829]谁说老了不可爱
            L|[02:18.685]我的人生每个阶段
            L|[02:20.225]像星星闪耀着光彩
            L|[02:23.259]我曾经怕孤单
            L|[02:25.549]怕没有知心的伴
            L|[02:27.837]怕一生 无聊的像梦一场
            L|[02:32.480]可如今越孤单
            L|[02:34.660]越是自由越勇敢
            L|[02:36.914]再没有人能把我阻挡
            """,
            headlines = mapOf(
                LyricCreditRole.Lyricist to "潇然",
                LyricCreditRole.Composer to "潇然",
                LyricCreditRole.Arranger to "颖琴思",
                LyricCreditRole.Producer to "潇然",
            ),
            others = listOf(
                "歌手",
                "吉他",
                "贝斯",
                "和声编写",
                "和声",
                "录音棚",
                "人声录音",
                "音频编辑",
                "混音师",
                "母带处理",
                "艺人宣发",
            ),
            notices = listOf("出品人：张兵"),
        ),
        // ── Credits that must go ──
        Case(
            "NetEase head with notices (陈奕迅 - 孤勇者)",
            """
            C|[00:00.000] 作词 : 唐恬
            C|[00:00.463] 作曲 : 钱雷
            C|[00:00.926] 编曲 : 钱雷
            C|[00:01.389] 制作人 : 钱雷
            C|[00:01.852] 吉他 : 高飞
            C|[00:03.704] 混音 : 周天澈
            C|[00:04.630]词版权管理方：北京梦织音传媒有限公司
            C|[00:05.000]联合出品：拳头游戏/腾讯游戏/腾讯视频
            L|[00:22.290]都 是勇敢的
            L|[00:36.960]都 不必隐藏
            """,
            headlines = mapOf(LyricCreditRole.Lyricist to "唐恬", LyricCreditRole.Producer to "钱雷"),
            others = listOf("吉他", "混音"),
        ),
        Case(
            "QQ title line with a colon, then short credits",
            """
            C|[ti:孤勇者]
            C|[00:00.00]孤勇者 (《英雄联盟：双城之战》动画剧集中文主题曲) - 陈奕迅 (Eason Chan)
            C|[00:00.52]词：唐恬
            C|[00:01.04]曲：钱雷
            C|[00:01.56]编曲：钱雷
            C|[00:02.08]制作人：钱雷
            C|[00:02.60]Bass：韦伟
            C|[00:03.12]鼓：郝稷伦
            L|[00:22.29]都 是勇敢的
            L|[00:25.10]你额头的伤口 你的 不同 你犯的错
            """,
            headlines = mapOf(LyricCreditRole.Composer to "钱雷"),
            others = listOf("Bass", "鼓"),
        ),
        Case(
            "Composite headline roles: one line for lyricist and composer",
            """
            C|[00:00.000] 词/曲：李荣浩
            C|[00:01.000] 编曲/制作人：李荣浩
            C|[00:02.000] 吉他：李荣浩
            L|[00:20.000] 窗外的麻雀
            L|[00:24.000] 在电线杆上多嘴
            """,
            headlines = mapOf(
                LyricCreditRole.Lyricist to "李荣浩",
                LyricCreditRole.Composer to "李荣浩",
                LyricCreditRole.Arranger to "李荣浩",
                LyricCreditRole.Producer to "李荣浩",
            ),
            others = listOf("吉他"),
        ),
        Case(
            "Japanese composite roles joined by ・ (YOASOBI shape)",
            """
            C|[00:00.00]作詞・作曲・編曲：Ayase
            C|[00:00.50]Vocal：ikura
            C|[00:01.00]Guitar：AssH
            C|[00:01.50]Mixing Engineer：Masahito Komori
            L|[00:02.10]沈むように溶けてゆくように
            L|[00:05.70]二人だけの空が広がる夜に
            """,
            headlines = mapOf(
                LyricCreditRole.Lyricist to "Ayase",
                LyricCreditRole.Composer to "Ayase",
                LyricCreditRole.Arranger to "Ayase",
            ),
            others = listOf("Vocal", "Guitar", "Mixing Engineer"),
        ),
        Case(
            "Bilingual NetEase indie credits with long labels, head and tail",
            """
            C|[00:00.000] 作词 Lyricist : 巫堵
            C|[00:01.000] 作曲 Composer : 巫堵
            C|[00:02.000] 编曲 Arrangement : 草东没有派对
            C|[00:03.000] 制作人 Producer : 草东没有派对
            L|[00:21.300] 我们都是这样长大的
            L|[00:26.800] 在没有人的地方说话
            L|[03:40.100] 没有人的地方
            C|[03:52.000] 人声录音/人声编辑 Vocal Recording & Editing : 陈以霖@白金录音室
            C|[03:53.000] 混音/母带后期处理 Mixing & Mastering Engineer : 陈以霖
            C|[03:54.000] 录音室 Recording Studio : 白金录音室 Platinum Studio
            C|[03:55.000] 视觉设计 Visual Design : 某某工作室
            """,
            headlines = mapOf(LyricCreditRole.Arranger to "草东没有派对"),
            others = listOf("人声录音/人声编辑", "混音/母带后期处理", "录音室", "视觉设计"),
        ),
        Case(
            "Tail with OP / SP / company / thanks and a long copyright notice",
            """
            C|[00:00.000] 作词 : 陈粒
            C|[00:01.000] 作曲 : 陈粒
            L|[00:15.000] 你是我未曾拥有无法捕捉的亲昵
            L|[00:20.000] 我却有你不知道的贪心
            C|[04:10.000] 和声编写/和声：陈粒
            C|[04:10.500] 弦乐编写：钱雷
            C|[04:11.000] 弦乐：国际首席爱乐乐团
            C|[04:11.500] 制作公司：北京某某文化传媒有限公司
            C|[04:12.000] OP：北京某某文化传媒有限公司
            C|[04:12.500] SP：某某音乐版权代理（北京）有限公司
            C|[04:13.000] 特别鸣谢：所有人
            C|[04:13.500] 未经著作权人书面许可，不得以任何方式（包括翻录、翻唱等）改编或使用本作品中的任何部分
            """,
            others = listOf("和声编写/和声", "弦乐编写", "弦乐", "制作公司", "OP", "SP", "特别鸣谢"),
        ),
        Case(
            "Only a copyright notice at the tail, no other credits",
            """
            L|[00:12.000] 当你老了 头发白了
            L|[00:18.000] 睡意昏沉
            L|[03:30.000] 当你老了
            C|[03:40.000] 版权所有 未经许可 请勿翻唱
            """,
            notices = listOf("版权所有 未经许可 请勿翻唱"),
        ),
        Case(
            "English credits without a colon (LRCLIB / Apple shape)",
            """
            C|[00:00.00]Written by: Taylor Swift/Max Martin/Shellback
            L|[00:08.50]I stay out too late
            L|[00:10.80]Got nothing in my brain
            L|[03:20.00]Shake it off, shake it off
            C|[03:31.00]Produced by Max Martin and Shellback
            C|[03:32.00]Mixed by Serban Ghenea
            C|[03:33.00]Mastered by Tom Coyne at Sterling Sound
            """,
            headlines = mapOf(LyricCreditRole.Lyricist to "Taylor Swift/Max Martin/Shellback"),
        ),
        Case(
            "Korean roles (NetEase K-pop shape)",
            """
            C|[00:00.00]작사 : 김이나
            C|[00:00.50]작곡 : 이민수
            C|[00:01.00]편곡 : 이민수
            C|[00:01.50]Prod. by : 이민수
            L|[00:15.20]나는요 오빠가 좋은걸
            L|[00:19.00]어떡해
            """,
            headlines = mapOf(LyricCreditRole.Lyricist to "김이나", LyricCreditRole.Arranger to "이민수"),
        ),
        Case(
            "An unlisted role between listed ones",
            """
            C|[00:00.000] 作词 : 程璧
            C|[00:01.000] 作曲 : 程璧
            C|[00:02.000] 口哨 : 程璧
            C|[00:03.000] 混音 : 李游
            L|[00:18.000] 我想和你虚度时光
            L|[00:24.000] 比如低头看鱼
            """,
            others = listOf("口哨", "混音"),
        ),
        Case(
            "An unlisted role at the edge, held by its studio and the credits' timing",
            """
            C|[00:00.000] 作词 : 毛不易
            C|[00:01.000] 作曲 : 毛不易
            L|[00:16.000] 像我这样优秀的人
            L|[00:21.000] 本该灿烂过一生
            L|[03:50.000] 像我这样孤单的人
            C|[04:00.200] 杜比全景声 Dolby Atmos：周天澈@Studio21A
            C|[04:00.700] 混音：周天澈@Studio21A
            C|[04:01.200] 母带：周天澈@Studio21A
            """,
            others = listOf("杜比全景声", "混音", "母带"),
        ),
        Case(
            "Three instrument credits and no headline role",
            """
            C|[00:00.00]吉他：张三
            C|[00:00.50]贝斯：李四
            C|[00:01.00]鼓：王五
            L|[00:12.00]第一句
            L|[00:16.00]第二句
            """,
            others = listOf("吉他", "贝斯", "鼓"),
        ),
        Case(
            "Multi-line credit: a parenthesised line continues the one above",
            """
            C|[00:00.00]作词：A
            C|[00:00.50]作曲：B
            C|[00:01.00]弦乐：国际首席爱乐乐团
            C|[00:01.50](第一小提琴：李朋/庞阔/张浩/杨爽/刘潇/高言)
            L|[00:20.00]One
            L|[00:24.00]Two
            """,
        ),
        Case(
            "Queen tail: free-form studio lines and an ISRC",
            """
            C|[00:00.000] 作词 : Freddie Mercury
            L|[00:00.136]Is this the real life
            L|[05:42.946]Anyway the wind blows
            C|[05:48.500]Lead & Backing Vocals : Freddie Mercury
            C|[05:50.500]Drums, Timpani & Gong : Roger Taylor
            C|[05:51.500]Recorded at Rockfield Studio, Roundhouse
            C|[05:52.000]ISRC TW-A45-99-62502
            """,
        ),
        Case(
            "Vsinger bilingual credits, some after the intro",
            """
            C|[00:00.00] 作词 : 唯Tu
            C|[00:01.00] 作曲 : 芹菜猪肉大馄饨
            L|[00:03.32] 回忆像是阴霾中的烟火
            L|[00:07.80] 凝住眼泪才能看清轮廓
            C|[00:29.79] 编曲 Arrange: HYPER SLASH超级斩
            C|[00:31.12] 调声 Tuning: 流绪
            C|[00:32.47] 吉他 Guitar: 文件夹
            L|[00:45.78] 我像个贝壳一样怕触碰
            L|[00:50.46] 小心翼翼地将心珍藏着
            """,
        ),
        Case(
            "Unsynced plain text with credits (LRCLIB plainLyrics)",
            """
            C|Lyrics by: Alice
            C|Music by: Bob
            C|Strings Arranged by: Carol
            L|First line
            L|Second line
            """,
            headlines = mapOf(LyricCreditRole.Lyricist to "Alice", LyricCreditRole.Composer to "Bob"),
            others = listOf("Strings Arranged by"),
        ),
        Case(
            "Chinese hip-hop head with an unlisted Beatmaker role and markers below",
            """
            C|[00:00.000] 作词 : GAI
            C|[00:01.000] 作曲 : GAI
            C|[00:02.000] Beatmaker : Mr.Wang
            C|[00:03.000] 混音 : 赵靖
            L|[00:10.500] Hook：
            L|[00:11.000] 天干物燥 小心火烛
            L|[00:15.000] GAI：重庆的雾
            """,
            others = listOf("Beatmaker", "混音"),
        ),
        Case(
            "NetEase user cover: original singer, cover and mix, no headline role",
            """
            C|[00:00.00]原唱：周杰伦
            C|[00:00.80]翻唱：某某
            C|[00:01.60]后期：某某
            L|[00:18.00]故事的小黄花
            L|[00:21.00]从出生那年就飘着
            """,
            others = listOf("原唱", "翻唱", "后期"),
        ),
        Case(
            "One line naming lyricist, composer and singer",
            """
            C|[00:00.00]作词/作曲/演唱：张三
            C|[00:01.00]编曲：李四
            L|[00:15.00]第一句歌词
            L|[00:19.00]第二句歌词
            """,
            headlines = mapOf(LyricCreditRole.Lyricist to "张三", LyricCreditRole.Composer to "张三"),
            others = listOf("演唱"),
        ),
        Case(
            "Tail with planning, marketing and release roles",
            """
            C|[00:00.000] 作词 : 尧十三
            C|[00:01.000] 作曲 : 尧十三
            L|[00:20.000] 他们说你也爱过我
            L|[00:25.000] 我只是笑着
            C|[04:30.000] 制作统筹：王某
            C|[04:30.500] 项目监制：李某
            C|[04:31.000] 营销推广：某某文化
            C|[04:31.500] 发行：某某唱片
            """,
            others = listOf("制作统筹", "营销推广"),
            notices = listOf("项目监制：李某", "发行：某某唱片"),
        ),
        Case(
            "Japanese anime song: 歌 credits the singer",
            """
            C|[00:00.00]作詞：松井洋平
            C|[00:00.50]作曲：TAKU INOUE
            C|[00:01.00]編曲：TAKU INOUE
            C|[00:01.50]歌：星街すいせい
            L|[00:12.00]ねえ 君はどこへ行くの
            L|[00:16.00]この星の果てまで
            """,
            others = listOf("歌"),
        ),
        Case(
            "A spoken line at the very end stays",
            """
            C|[00:00.00]作词：A
            C|[00:00.50]作曲：B
            L|[00:15.00]我们都在路上
            L|[03:40.00]我们终会相遇
            L|[03:50.00]谢谢你：我的朋友
            """,
        ),
        Case(
            "English spoken openers and closers with colons",
            """
            L|[00:01.00]Ladies and gentlemen: welcome to the show
            L|[00:05.00]Tonight we dance
            L|[03:20.00]Tonight we sing
            L|[03:30.00]Thank you: goodnight
            """,
        ),
        // ── Lines that must stay ──
        Case(
            "Dialogue right after the credits",
            """
            C|[00:00.000] 作词 : 刘弢
            C|[00:00.239] 作曲 : 杨绍昆
            L|[00:00.479]天笑：好好好
            L|[00:03.739]龙宝：哦.....欸？哪首
            L|[00:06.499]小马/雀阳：一个短篇
            """,
        ),
        Case(
            "Sung colons, Chorus and Rap markers, no credits",
            """
            L|[00:10.00]她说：别走
            L|[00:13.00]我说：好
            L|[00:16.00]Chorus: 一起唱
            L|[01:00.00]作词：你的名字在信封上
            L|[02:40.00]Rap: 最后一段
            L|[02:48.00]谢谢收听
            """,
        ),
        Case(
            "Duet markers with the sung line after the colon",
            """
            C|[00:00.00]作词：林夕
            C|[00:00.50]作曲：陈小霞
            L|[00:01.00]男：你说你爱我
            L|[00:05.00]女：我说我爱你
            L|[00:09.00]合：一起走
            L|[00:13.00]男：再见
            L|[00:16.00]女：再见
            """,
            headlines = mapOf(LyricCreditRole.Lyricist to "林夕"),
        ),
        Case(
            "A singer's name holding a role character (胡) is a marker, not a credit",
            """
            C|[00:00.00]作词：王雅君
            C|[00:00.50]作曲：胡海泉
            L|[00:01.00]胡夏：
            L|[00:15.00]那些年错过的大雨
            L|[00:20.00]胡夏：那些年错过的爱情
            """,
        ),
        Case(
            "Section headers in an English song (LRCLIB plain text)",
            """
            L|Intro: Yeah, yeah
            L|Verse 1:
            L|I walked across an empty land
            L|Chorus:
            L|Oh simple thing, where have you gone
            L|Bridge: and if you have a minute why don't we go
            """,
        ),
        Case(
            "A sung line with a time of day and colon at the start",
            """
            L|[00:10.00]凌晨3:00 我还没睡
            L|[00:15.00]窗外的风在吹
            L|[00:20.00]我想你
            """,
        ),
        Case(
            "A sung line opening with a role word at the tail",
            """
            C|[00:00.00]作词：A
            C|[00:00.50]作曲：B
            L|[00:10.00]I'm so confused tonight
            L|[03:00.00]Mixed up: I'm so mixed up
            """,
        ),
        Case(
            "Spoken teacher line at the head (two-character label ending in 师)",
            """
            L|[00:00.50]老师：同学们好
            L|[00:03.00]同学们：老师好
            L|[00:08.00]那年夏天的课堂
            """,
        ),
        Case(
            "A credit and one sung line stay (fewer than two would be left)",
            """
            L|[00:00.00]作曲：某人
            L|[00:05.00]窗外的麻雀在电线杆上多嘴
            """,
        ),
        Case(
            "A sung opener with a role word and capitalised lyric words is not a lone credit",
            """
            L|[00:00.50]Lead: Follow Me Down
            L|[00:04.00]Into the river where we drown
            L|[00:08.00]Hold my hand
            """,
        ),
        Case(
            "A sung opener with a role word and lower-case words is not a lone credit",
            """
            L|[00:00.50]Strings: pulling at my heart
            L|[00:04.00]Every time you go
            L|[00:08.00]Every time you go
            """,
        ),
        Case(
            "A lone English role with a one-word name stays (no person evidence)",
            """
            L|[00:00.50]Voice: Everybody
            L|[00:04.00]Sing it loud tonight
            L|[00:08.00]Sing it loud
            """,
        ),
        Case(
            "One instrument credit alone does not make a block",
            """
            L|[00:00.00]吉他：某人
            L|[00:05.00]第一句
            L|[00:10.00]第二句
            """,
        ),
        Case(
            "A title line at the tail is sung",
            """
            C|[00:00.00]作词：A
            C|[00:00.50]作曲：B
            L|[00:10.00]First
            L|[00:15.00]Love Story - Taylor Swift
            """,
        ),
        Case(
            "A short Chinese word before an English word that is no role stays sung (YOI-145)",
            """
            L|[00:00.50]宝贝Baby：别哭
            L|[00:04.00]吉他Guitar 弹起那首歌
            L|[00:08.00]我们一起走
            """,
        ),
        Case(
            "A glossed role in a sung line between the lyrics stays (YOI-145)",
            """
            C|[00:00.00]作词：A
            C|[00:00.50]作曲：B
            L|[00:10.00]夜深了
            L|[00:14.00]听那Guitar：轻轻地响
            L|[00:18.00]我想你
            """,
        ),
    )
}

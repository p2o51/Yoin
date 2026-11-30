# Yoin on Wear OS（手表）

> P0 + P1，2026-11-30。方案见 owner 选定的 A′（`proposals-1128/5-wear-a-prime`）：手表首页只放一样东西，记忆往下滑；不做歌词；点分数章进入打分，表冠 0.1 一档；表冠默认调音量；P1 只遥控手机上的 Yoin，手表本机播放 Subsonic / 下载是 P2 / P3。

## 现在有什么（P1，伴随）

2026-11-30 第二轮（owner 看了自己 Pixel Watch 上的 Spotify 后改的）：首页是**上下滑的三页**，照 Spotify 手表 App 的结构——最上面是这首歌（笔记 + 评分），中间是播放控制（打开就在这一页），最下面是资料库（账号切换 + 最近播放 + Memories）。三页的位置固定，不管有没有在放，滑到哪儿都是同一页。

| 页 / 屏 | 内容 | 代码 |
|---|---|---|
| ↑ 歌曲页 | 歌名；分数章（12 边饼干，点它进入打分）；这首歌最新一条笔记（写在第几秒 + 正文，最多 3 行，「手机上还有 n 条」）；底部「说一句」用系统听写记一条，锚在开口那一秒，和手机的笔记一样存进 `song_notes` | `wear/…/ui/song/SongPage.kt` |
| ● 播放页（默认） | 像 Spotify：封面铺满整屏（压暗、Android 12+ 轻微模糊），上面歌名歌手，中间上一首 / 大的白色播放暂停 / 下一首，下面输出设备键（点它看音量）和心形，外圈进度。表冠 = 手机的媒体音量 | `ui/nowplaying/NowPlayingPage.kt` |
| ● 播放页 · 继续播放 | 手机上没有加载歌时：最近一张专辑 / 歌单的封面铺满，一个大播放键（在手机上从第一首放），下面是名字 | `ui/home/HomePages.kt` `ContinuePage` |
| ↓ 资料库页 | 「资料库」；正在用的账号（服务标志 + 账号名，点开换账号）；「最近播放」8 项；「Memories」6 条（衬线标题、歌手 · 分数 · 多久没听）。点任一项在手机上放。表冠滚动列表，到顶再往回转回到播放页 | `ui/library/LibraryPage.kt` |
| 账号 | 手机上的 Yoin 账号列表（和手机首页的账号卡同一份），正在用的亮着打勾；点别的先问「切换到 X？手机上的播放会停止。」，确认后走手机首页账号卡同一条路径（`ProfileManager.switchFromHome`），手机切好再回来 | `ui/library/ProfilesScreen.kt` |
| 打分 | 整屏只剩分数，表冠 0.1 一档，0.0 再往下 = 未评分（清除）；未评分时第一下落在 5.0；「完成」或 3 秒不动保存，右滑返回不保存 | `ui/rating/RatingScreen.kt`，规则在 `:shared` `WearRatingSteps` |
| 卡片（Tile） | 「继续播放」：正在放的歌名或要继续的专辑名 + 打开。只有文字，没有暂停键（卡片可能 20 秒才刷新） | `wear/…/tile/ContinueTileService.kt` |
| 断开 / 没装 | 手机不在：显示上次的内容，按键变灰，顶上一行「手机未连接」；打分、收藏、笔记照样能做，连上后送到手机。手机没装 Yoin：「请在手机上安装 Yoin」 | `PhoneStatus`、`StatusChip` |

**Memories 为什么放进资料库，而不是单独几页**：它们是「可以点着放的东西」，和最近播放是一类；首页保持三页（歌 / 播放 / 资料库），上下滑的次数固定，不会因为 Memories 多少而变长。A′ 的「记忆往下滑才出现」仍然成立——在最下面一页。

**账号切换的设计**：资料库页最上面那颗账号键就是开关（服务标志：Subsonic 是云、Spotify / Apple Music 用手机设置页同一套标志，`ui/components/ServiceMarks.kt` 是手机那份的拷贝）。只有一个账号时它不能点。切换会停止手机上的播放，所以一定先确认。

每一页按各自封面的种子色配色（手机算好种子，手表用 `:shared` 的 MCU `SchemeExpressive`，`Platform.WATCH`，深色），换歌时颜色用弹簧过渡。41 mm（192 dp）的表把 227 dp 的布局整体等比缩小（`ScaledToLargeRound`）。

## 架构

```
手机 app/…/wear/                                   手表 :wear
WearBridge ── DataClient 数据项（手表留着最后一份）──▶ PhoneLink.items() ─▶ WearViewModel ─▶ 各屏
  /yoin/now-playing  （JSON + 封面 asset）                                 └▶ Tile（WearDataListenerService 通知刷新）
  /yoin/library      （JSON + cover_0…7：最近播放，第一项是继续播放）
  /yoin/memories     （JSON + cover_0…5）
  /yoin/profiles     （JSON：账号列表）
WearListenerService ◀── MessageClient 请求 /yoin/command ── PhoneLink.send()（播放暂停、切歌、音量、开始播放、切账号、刷新）
                    ◀── DataClient 收件箱 /yoin/inbox/<id> ── PhoneLink.write()（打分、收藏、笔记；手机处理完删掉＝回执）
```

- **协议在 `:shared`**（`com.gpo.yoin.shared.wear`）：路径、`@Serializable` 数据（`WearNowPlaying`、`WearContinue`、`WearMemories`、`WearCommand`、`WearCommandResult`、`WearWrite`）和纯规则（`WearRatingSteps`、`WearClock`、`WearVolume`、`WearAge`）。手表依赖 `:shared`，这也是 A′ 的 P0「把 Subsonic 客户端抽成手表能用的模块」：`:shared` 里已有 Ktor `SubsonicClient`，P2 直接用。
- **只在有手表时工作**：`WearBridge` 先问 `CapabilityClient` 有没有装了 Yoin 的手表（`yoin_wear_app`，`res/values/wear.xml`）；没有手表、或手机没有 Wear OS 服务，就什么都不做。
- **不轮询、不按秒推**：正在播放只在换歌、播放 / 暂停、评分、收藏、输出设备变化、或进度跳了（拖动、重播）时发一次（`WearSnapshots.shouldPublish`）。手表自己按时间推算进度（`WearClock`），播放页在前台时一秒走一格，离开前台就停。连续变化合并成一次（250 ms）。封面每首只解码、取色、编码一次（256 px JPEG）。
- **命令走 `PlaybackManager`**（`WearCommandHandler`），和手机播放页的按钮同一套调用：Navidrome、Yoin 里的 Apple Music（MusicKit）、从 Yoin 发起的 Spotify 都一样。命令是「即时」的：手机不在就直接提示，不排队。
- **打分 / 收藏 / 笔记走仓库原来的路径**（`WearInbox`）：`YoinRepository.setRating` / `clearRating`（本地优先、云同步、Subsonic 回写）、`setFavorite` 和 `addNote`（带 `positionMs`；那首歌已经不在放时，按手表送来的歌名歌手存在原来那首上）。正在播放里带这首歌最新 3 条笔记的纯文本（`NoteMarkup.plainText`）和总条数。所以手表上打的分和手机上打的一样记录，包括从 Yoin 放的 Spotify 歌。只在同一个账号（profileId）下生效；手机上那首歌如果有更新的分（时间比手表那次晚），以手机为准。收藏只在服务支持收藏时出现（Apple Music 没有心形）。
- **开始播放**（继续播放、资料库和 Memories 的播放）复用 Play 微件的 `EntityPlayback`（从 `WidgetPlayActivity` 抽出来的）。
- **切账号**走手机首页账号卡的 `switchFromHome`（`ProfileManager.switchTo` 会先停掉播放），成功才回答 ok。账号列表用设置 / 首页同一个 `profileCardsFlow`。

## 已知限制 / 需要真表验证

- **从后台开始播放**：手机上 Yoin 不在前台、也没在放时，「继续播放」要从后台启动前台服务；Spotify 的 App Remote 还需要一个 Yoin 的 Activity。被系统拒绝时手表提示「请在手机上打开 Yoin」。正在放的时候暂停、切歌、调音量不受影响（播放服务已经在前台）。要在真机上确认哪些情况会被拒。
- **表冠手感**：`CrownSteps` 把表圈的一格当一步，连续表冠每 0.5 个滚动单位一步，只在模拟器上调过。真 Pixel Watch 的表冠要再调。
- **音量**：调的是手机的媒体音量（`STREAM_MUSIC`）。投到 Cast / Spotify Connect 设备时那边的音量不归手表管（P1 不做）。手机上按音量键，手表要等下一次发布或下一次转表冠才更新。
- **息屏（ambient）**：没有专门的息屏样式（P4）。息屏时进度不走。
- **`LevelIndicator`** 画在屏幕左侧（Wear Material 3 组件自己的位置），A′ 图 4 画在右侧。
- **图标**：用 Yoin Symbols（`includeBuild ../yoin-symbols`）。字体打包 Google Sans Flex；记忆标题用系统衬线体。

## 请在 Pixel Watch 上测（owner 的表）

装法：手机装这个分支的调试版 `app`，手表 `adb install wear-debug.apk`（同一个调试签名）。然后逐项看：

1. **三页滑动**：打开落在播放页；上滑到歌曲页、下滑到资料库页；资料库列表能上下滚，滚到顶再往下拉回到播放页，不卡、不误翻页。
2. **表冠**：播放页转表冠调手机音量——一格的手感、方向、跟手程度（`CrownSteps.CROWN_UNITS_PER_STEP` 只在模拟器上调过）；音量数字和手机实际音量一致。资料库页转表冠滚列表；歌曲页 / 继续播放页转表冠翻页。
3. **打分**：歌曲页点分数章 → 表冠 0.1 一档是否太快 / 太慢、每格的震动；停 3 秒自动保存；手机正在播放页的评分条马上变；Spotify 歌也试一次。
4. **说一句**：点「说一句」→ 系统听写（中文）→ 说完回到歌曲页显示「笔记已保存」；手机上这首歌的笔记里出现这条，时间点是开口那一秒。手机断开时说一条，连上后能到手机。
5. **播放控制**：暂停 / 继续 / 上一首 / 下一首的延迟；心形；手机锁屏、Yoin 在后台时都试。Spotify 和 Apple Music 各试一次。
6. **继续播放（关键）**：手机上 Yoin 被划掉 / 很久没开时，在手表点继续播放或资料库里的一项——能不能直接放？不能的话是否提示「请在手机上打开 Yoin」。
7. **切账号**：资料库 → 账号 → 选另一个 → 确认 → 手机上真的切过去（首页账号也变），手表上的最近播放 / Memories 随之更新；切到 Spotify 账号也试。
8. **封面铺满**：深色 / 很亮 / 很花的封面上，白色按键和文字是否都看得清；41 mm 小表上布局（整体等比缩小）是否还好点。
9. **断开**：关掉手机蓝牙 → 手表显示「手机未连接」、按键变灰，打分和收藏仍能做；重新连上后数据补上。
10. **耗电**：放一小时，看手表和手机的耗电（手表只在前台每秒走一次进度，手机只在变化时发）。
11. **卡片**：加「继续播放」卡片，换歌后多久更新。

## 以后（P2 / P3 / P4）

- P2 手表本机串流：从手机传 Subsonic 令牌 + 盐登录（明文密码不出手机）、Media3 ExoPlayer + MediaSessionService、`setSuppressPlaybackOnUnsuitableOutput`、申请 Wi‑Fi、播放记录回传；「继续播放」的「在手表上 / 在手机上」选择。
- P3 下载：DownloadManager、Opus 转码、WorkManager（Wi‑Fi + 充电）、存储上限、手机专辑页「下载到手表」。
- P4 发布：息屏样式、表盘组件（complication）、卡片预览图和卡片里的封面、两种表盘尺寸的专门布局、Wear 审核材料（`standalone=false` 已声明）、Tips、`design/hifi` 原型、版本号方案（现在是 `1_000_000 + 手机版本号`）。
- 资料库里的搜索（Spotify 手表有）、歌单 / 专辑的下一层（点进去看曲目）没做，现在点一项就是从第一首放。
- 没有做的小项：手表上「打开手机上的 Yoin」（`RemoteActivityHelper`，需要一个可浏览的深链接）、手机没装 Yoin 时跳 Play 商店。

## 构建与测试

- `./gradlew :wear:assembleDebug`（调试版和手机同一个调试签名，数据通道才能通）。
- 屏幕渲染：`./gradlew :wear:testDebugUnitTest --tests '*WearScreenshotTest*' -PyoinWearShotsDir=<目录>`（Robolectric，454×454 和 192 dp 小表，中英文）。
- 规则测试：`:shared:testAndroidHostTest`（`WearProtocolTest`）、`:app:testDebugUnitTest --tests 'com.gpo.yoin.wear.*'`（`WearSnapshotsTest`、`WearInboxTest`）、`:wear:testDebugUnitTest`（`CrownStepsTest`、`RatingScreenTest`）。
- 文案（`wear/src/main/res/values*/strings.xml`）是 Claude 暂拟，待 Rebecca / Argon 定稿。

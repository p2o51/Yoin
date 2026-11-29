# Yoin on Wear OS（手表）

> P0 + P1，2026-11-30。方案见 owner 选定的 A′（`proposals-1128/5-wear-a-prime`）：手表首页只放一样东西，记忆往下滑；不做歌词；点分数章进入打分，表冠 0.1 一档；表冠默认调音量；P1 只遥控手机上的 Yoin，手表本机播放 Subsonic / 下载是 P2 / P3。

## 现在有什么（P1，伴随）

| 屏 | 内容 | 代码 |
|---|---|---|
| 首页 · 继续播放 | 手机上的 Yoin 没有加载歌时：最近播放的专辑 / 歌单（Play 微件的第一项），大封面 + 底部「播放」键，在手机上从第一首开始放 | `wear/…/ui/home/HomePages.kt` `ContinuePage` |
| 首页 · 正在播放 | 手机上有歌时首页就是播放页：输出设备、歌名歌手、上一首 / 播放暂停 / 下一首、分数章 + 心形、外圈进度 | `ui/nowplaying/NowPlayingPage.kt` |
| 音量 | 在播放页转表冠 = 调手机的媒体音量；转动时页面退后，中间显示百分比和输出设备，边缘是 `LevelIndicator` | 同上 `VolumeOverlay` |
| 打分 | 点分数章进入：整屏只剩分数（12 边饼干形，和手机微件的徽章同一个 `MaterialShapes.Cookie12Sided`），表冠 0.1 一档，0.0 再往下是「未评分」（清除）；从未评分转第一下落在 5.0；点「完成」或停 3 秒保存，右滑返回不保存 | `ui/rating/RatingScreen.kt`，规则在 `:shared` `WearRatingSteps` |
| Memories | 首页往下滑，一页一条（Memory 微件同一份数据，最多 6 条）：封面、标题（衬线）、歌手 · 分数 · 多久没听、「播放」 | `HomePages.kt` `MemoryPage` |
| 卡片（Tile） | 「继续播放」：正在放的歌名或要继续的专辑名 + 打开。只有文字；没有暂停键（卡片可能 20 秒才刷新） | `wear/…/tile/ContinueTileService.kt` |
| 断开 / 没装 | 手机不在：显示上次的内容，按键变灰，顶上一行「手机未连接」；打分和收藏照样能做，连上后送到手机。手机没装 Yoin：「请在手机上安装 Yoin」 | `PhoneStatus`、`StatusChip` |

每一页按各自封面的种子色配色（手机算好种子，手表用 `:shared` 的 MCU `SchemeExpressive`，`Platform.WATCH`，深色），换歌时颜色用弹簧过渡。41 mm（192 dp）的表把 227 dp 的布局整体等比缩小（`ScaledToLargeRound`）。

## 架构

```
手机 app/…/wear/                                   手表 :wear
WearBridge ── DataClient 数据项（手表留着最后一份）──▶ PhoneLink.items() ─▶ WearViewModel ─▶ 各屏
  /yoin/now-playing  （JSON + 封面 asset）                                 └▶ Tile（WearDataListenerService 通知刷新）
  /yoin/continue     （JSON + 封面）
  /yoin/memories     （JSON + cover_0…5）
WearListenerService ◀── MessageClient 请求 /yoin/command ── PhoneLink.send()（播放暂停、切歌、音量、开始播放、刷新）
                    ◀── DataClient 收件箱 /yoin/inbox/<id> ── PhoneLink.write()（打分、收藏；手机处理完删掉＝回执）
```

- **协议在 `:shared`**（`com.gpo.yoin.shared.wear`）：路径、`@Serializable` 数据（`WearNowPlaying`、`WearContinue`、`WearMemories`、`WearCommand`、`WearCommandResult`、`WearWrite`）和纯规则（`WearRatingSteps`、`WearClock`、`WearVolume`、`WearAge`）。手表依赖 `:shared`，这也是 A′ 的 P0「把 Subsonic 客户端抽成手表能用的模块」：`:shared` 里已有 Ktor `SubsonicClient`，P2 直接用。
- **只在有手表时工作**：`WearBridge` 先问 `CapabilityClient` 有没有装了 Yoin 的手表（`yoin_wear_app`，`res/values/wear.xml`）；没有手表、或手机没有 Wear OS 服务，就什么都不做。
- **不轮询、不按秒推**：正在播放只在换歌、播放 / 暂停、评分、收藏、输出设备变化、或进度跳了（拖动、重播）时发一次（`WearSnapshots.shouldPublish`）。手表自己按时间推算进度（`WearClock`），播放页在前台时一秒走一格，离开前台就停。连续变化合并成一次（250 ms）。封面每首只解码、取色、编码一次（256 px JPEG）。
- **命令走 `PlaybackManager`**（`WearCommandHandler`），和手机播放页的按钮同一套调用：Navidrome、Yoin 里的 Apple Music（MusicKit）、从 Yoin 发起的 Spotify 都一样。命令是「即时」的：手机不在就直接提示，不排队。
- **打分 / 收藏走仓库原来的路径**（`WearInbox`）：`YoinRepository.setRating` / `clearRating`（本地优先、云同步、Subsonic 回写）和 `setFavorite`。所以手表上打的分和手机上打的一样记录，包括从 Yoin 放的 Spotify 歌。只在同一个账号（profileId）下生效；手机上那首歌如果有更新的分（时间比手表那次晚），以手机为准。收藏只在服务支持收藏时出现（Apple Music 没有心形）。
- **开始播放**（继续播放、记忆的播放）复用 Play 微件的 `EntityPlayback`（从 `WidgetPlayActivity` 抽出来的）。

## 已知限制 / 需要真表验证

- **从后台开始播放**：手机上 Yoin 不在前台、也没在放时，「继续播放」要从后台启动前台服务；Spotify 的 App Remote 还需要一个 Yoin 的 Activity。被系统拒绝时手表提示「请在手机上打开 Yoin」。正在放的时候暂停、切歌、调音量不受影响（播放服务已经在前台）。要在真机上确认哪些情况会被拒。
- **表冠手感**：`CrownSteps` 把表圈的一格当一步，连续表冠每 0.5 个滚动单位一步，只在模拟器上调过。真 Pixel Watch 的表冠要再调。
- **音量**：调的是手机的媒体音量（`STREAM_MUSIC`）。投到 Cast / Spotify Connect 设备时那边的音量不归手表管（P1 不做）。手机上按音量键，手表要等下一次发布或下一次转表冠才更新。
- **息屏（ambient）**：没有专门的息屏样式（P4）。息屏时进度不走。
- **`LevelIndicator`** 画在屏幕左侧（Wear Material 3 组件自己的位置），A′ 图 4 画在右侧。
- **图标**：用 Yoin Symbols（`includeBuild ../yoin-symbols`）。字体打包 Google Sans Flex；记忆标题用系统衬线体。

## 以后（P2 / P3 / P4）

- P2 手表本机串流：从手机传 Subsonic 令牌 + 盐登录（明文密码不出手机）、Media3 ExoPlayer + MediaSessionService、`setSuppressPlaybackOnUnsuitableOutput`、申请 Wi‑Fi、播放记录回传；「继续播放」的「在手表上 / 在手机上」选择。
- P3 下载：DownloadManager、Opus 转码、WorkManager（Wi‑Fi + 充电）、存储上限、手机专辑页「下载到手表」。
- P4 发布：息屏样式、表盘组件（complication）、卡片预览图和卡片里的封面、两种表盘尺寸的专门布局、Wear 审核材料（`standalone=false` 已声明）、Tips、`design/hifi` 原型、版本号方案（现在是 `1_000_000 + 手机版本号`）。
- 没有做的小项：手表上「打开手机上的 Yoin」（`RemoteActivityHelper`，需要一个可浏览的深链接）、手机没装 Yoin 时跳 Play 商店。

## 构建与测试

- `./gradlew :wear:assembleDebug`（调试版和手机同一个调试签名，数据通道才能通）。
- 屏幕渲染：`./gradlew :wear:testDebugUnitTest --tests '*WearScreenshotTest*' -PyoinWearShotsDir=<目录>`（Robolectric，454×454 和 192 dp 小表，中英文）。
- 规则测试：`:shared:testAndroidHostTest`（`WearProtocolTest`）、`:app:testDebugUnitTest --tests 'com.gpo.yoin.wear.*'`（`WearSnapshotsTest`、`WearInboxTest`）、`:wear:testDebugUnitTest`（`CrownStepsTest`、`RatingScreenTest`）。
- 文案（`wear/src/main/res/values*/strings.xml`）是 Claude 暂拟，待 Rebecca / Argon 定稿。

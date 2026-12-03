# Yoin on Wear OS（手表）

> P0 + P1 + P2，2026-11-30；资料库的下一层（点进专辑 / 歌单看歌曲）2026-12-01。方案见 owner 选定的 A′（`proposals-1128/5-wear-a-prime`）：手表首页只放一样东西，记忆往下滑；不做歌词；点分数章进入打分，表冠 0.1 一档；表冠默认调音量；P1 遥控手机上的 Yoin；**P2 让 Navidrome / Subsonic 账号直接在手表上串流**（见下面「P2」一节）；下载是 P3。

## 现在有什么（P1，伴随）

2026-11-30 第二轮（owner 看了自己 Pixel Watch 上的 Spotify 后改的）：首页是**上下滑的三页**，照 Spotify 手表 App 的结构——最上面是这首歌（笔记 + 评分），中间是播放控制（打开就在这一页），最下面是资料库（账号切换 + 最近播放 + Memories）。三页的位置固定，不管有没有在放，滑到哪儿都是同一页。

| 页 / 屏 | 内容 | 代码 |
|---|---|---|
| ↑ 歌曲页 | 歌名；分数章（12 边饼干，点它进入打分）；这首歌最新一条笔记（写在第几秒 + 正文，最多 3 行，「手机上还有 n 条」）；底部「说一句」用系统听写记一条，锚在开口那一秒，和手机的笔记一样存进 `song_notes` | `wear/…/ui/song/SongPage.kt` |
| ● 播放页（默认） | 像 Spotify：封面铺满整屏（压暗、Android 12+ 轻微模糊），上面歌名歌手，中间上一首 / 大的白色播放暂停 / 下一首，下面输出设备键（点它看音量）和心形，外圈进度；表盘顶上原来的时钟换成这首歌的进度「1:23 / 4:56」（已播放 / 总长，不知道总长时只有已播放），和外圈同一个时钟走（2026-12-03 owner 要求；别的页和继续播放仍是时钟）。表冠 = 手机的媒体音量 | `ui/nowplaying/NowPlayingPage.kt`、`PlaybackClock.kt` |
| ● 播放页 · 继续播放 | 手机上没有加载歌时：最近一张专辑 / 歌单的封面铺满，一个大播放键（在手机上从第一首放），下面是名字 | `ui/home/HomePages.kt` `ContinuePage` |
| ↓ 资料库页 | 「资料库」；正在用的账号（服务标志 + 账号名，点开换账号）；「最近播放」8 项；「Memories」6 条（衬线标题、歌手 · 分数 · 多久没听）。点任一项打开它的曲目列表（下一行）。表冠滚动列表，到顶再往回转回到播放页 | `ui/library/LibraryPage.kt` |
| 曲目列表（2026-12-01） | 封面、标题、歌手；「播放」和「随机播放」；然后每首歌：编号（专辑用曲目号，歌单用位置）、歌名（含不雅内容的后面跟「E」）、时长（歌单还有歌手），手机上打过分的带分数章；正在放的那首亮着。点一首就从这首开始放，队列是整张专辑 / 整个歌单。表冠滚动；右滑回到资料库页，停在原来的位置。详见下面「专辑 / 歌单的曲目」 | `ui/library/TrackListScreen.kt` |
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
  /yoin/profiles     （JSON：账号列表；P2 加 watchPlayable + loginStamp）
WearListenerService ◀── MessageClient 请求 /yoin/command ── PhoneLink.send()（播放暂停、切歌、音量、开始播放、切账号、刷新、P2 的 DescribeTrack）
                    ◀── MessageClient 请求 /yoin/login ──── PhoneLink.requestLogin()（P2：令牌 + 盐，只在回答里）
                    ◀── MessageClient 请求 /yoin/tracks ─── PhoneLink.requestTracks()（专辑 / 歌单的曲目，WearTrackLists）
                    ◀── DataClient 收件箱 /yoin/inbox/<id> ── PhoneLink.write()（打分、收藏、笔记、P2 的 Played；手机处理完删掉＝回执）

手表 P2：WearViewModel ─▶ WatchPlayback（MediaController）─▶ WatchPlayerService（ExoPlayer + MediaSession）
           │                                                   └ ResolvingDataSource：yoin-stream:// → 签名的 stream.view
           ├ StreamCatalog（:shared SubsonicClient，令牌）── getAlbum / getPlaylist / getCoverArt ─▶ Navidrome
           └ WatchLogins（Keystore AES-GCM，noBackupFilesDir）
```

- **协议在 `:shared`**（`com.gpo.yoin.shared.wear`）：路径、`@Serializable` 数据（`WearNowPlaying`、`WearContinue`、`WearMemories`、`WearCommand`、`WearCommandResult`、`WearWrite`，P2 的 `WearLoginRequest` / `WearLoginGrant` / `WearSubsonicLogin` / `WearTrackInfo`，曲目列表的 `WearTracksRequest` / `WearTracksAnswer` / `WearTrackList` / `WearTrackRow`）和纯规则（`WearRatingSteps`、`WearClock`、`WearVolume`、`WearAge`，P2 的 `WearLoginRules`、`WearPlayRules`、`WearPlayLog`，曲目列表的 `WearTrackListRules`；播放计数规则 `ScrobbleRule` / `ScrobbleTracker` 在 `com.gpo.yoin.shared.scrobble`，手机和手表共用）。手表依赖 `:shared`，这也是 A′ 的 P0「把 Subsonic 客户端抽成手表能用的模块」：`:shared` 里已有 Ktor `SubsonicClient`，P2 直接用。
- **只在有手表时工作**：`WearBridge` 先问 `CapabilityClient` 有没有装了 Yoin 的手表（`yoin_wear_app`，`res/values/wear.xml`）；没有手表、或手机没有 Wear OS 服务，就什么都不做。
- **不轮询、不按秒推**：正在播放只在换歌、播放 / 暂停、评分、收藏、输出设备变化、或进度跳了（拖动、重播）时发一次（`WearSnapshots.shouldPublish`）。手表自己按时间推算进度（`WearClock`），播放页在前台时一秒走一格（对齐到这首歌的整秒），离开前台就停。外圈直接给 Wear 的 `CircularProgressIndicator` 当前值，由它自己缓动每一格；换歌或拖动（离预计位置超过 2 秒，`PlaybackProgress.jumps`）时换一个新的指示器，直接停在新位置，不扫过去。不要在外面再套一层动画（`animateFloatAsState`）：值每帧都变，指示器的缓动每帧被打断、从头开始，外圈几乎不动、只能慢慢爬（真表上：换歌后像「播了一半」，拖到 90% 先停在 10% 再慢慢到 75%）。快照上的时间是手机的钟；手表每次命令的往返顺带读一次手机的钟（`WearCommandResult.phoneTimeMs`，NTP 的算法，`PhoneClock`），两边差出 1 秒以上时把快照换到手表的钟上再推算，两个钟对不上也不会让进度整体偏掉。连续变化合并成一次（250 ms）。封面每首只解码、取色、编码一次（256 px JPEG）。
- **命令走 `PlaybackManager`**（`WearCommandHandler`），和手机播放页的按钮同一套调用：Navidrome、Yoin 里的 Apple Music（MusicKit）、从 Yoin 发起的 Spotify 都一样。命令是「即时」的：手机不在就直接提示，不排队。
- **打分 / 收藏 / 笔记走仓库原来的路径**（`WearInbox`）：`YoinRepository.setRating` / `clearRating`（本地优先、云同步、Subsonic 回写）、`setFavorite` 和 `addNote`（带 `positionMs`；那首歌已经不在放时，按手表送来的歌名歌手存在原来那首上）。正在播放里带这首歌最新 3 条笔记的纯文本（`NoteMarkup.plainText`）和总条数。所以手表上打的分和手机上打的一样记录，包括从 Yoin 放的 Spotify 歌。只在同一个账号（profileId）下生效；手机上那首歌如果有更新的分（时间比手表那次晚），以手机为准。收藏只在服务支持收藏时出现（Apple Music 没有心形）。
- **开始播放**（继续播放、曲目列表里的一首 / 播放 / 随机播放）复用 Play 微件的 `EntityPlayback`（从 `WidgetPlayActivity` 抽出来的）：`WearCommand.Start` 的 `startTrackId` 从那首开始（算用户点了这首），`shuffle` 和手机专辑页的随机播放一样由 Yoin 打乱。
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

## 表盘上的 Yoin 入口（2026-12-03）

owner 在 Pixel Watch 5 上报：手机放 Yoin 时，点手表上的媒体播放入口（表盘底部那颗 / 系统的媒体胶囊）打开的是**系统的媒体控制**（Google 的 Media Controls），不是 Yoin。目标：像 Spotify 手表 App 一样，点进来就是 Yoin 自己的播放页。

### 官方文档怎么说（查于 2026-12-03）

- **Wear OS 7.1 之前做不到**。[Wear OS 7.1](https://developer.android.com/training/wearables/versions/7-1)（API 37.2，2026-12-02 发布）原文：「Previously, phone media sessions bridged to a paired watch were accessible only to system apps. Starting in Wear OS 7.1, the system makes bridged phone media sessions available directly to your media app, as long as it's installed on the watch.」也就是说 7.1 以前，手机的媒体会话桥接到手表后只有系统应用（Media Controls）能拿到，系统的媒体胶囊只会开它。没有 manifest 声明或别的办法能改。
- **Wear OS 7.1 起有正式做法**：同一个包名 + 同一个签名（Yoin 已经是），手表 App 声明一个 `com.google.wear.services.media.action.REMOTE_MEDIA_ACTIVITY` + `DEFAULT` 的导出 Activity。原文：「When a matching bridged session is active, system surfaces such as ongoing activities launch this activity instead of the default system media controls.」我们把它加在 `WearActivity` 上，打开直接到播放页。手表 App 也能用 `MediaSessionManager.getActiveSessionsForPackage()` 查到自己包名下的桥接会话（`PLAYBACK_TYPE_REMOTE`；API 37 起查自己的包不需要 `MEDIA_CONTENT_CONTROL`）。
- **7.1 以前的推荐做法：自己发 Ongoing Activity**。[Ongoing Activity](https://developer.android.com/training/wearables/notifications/ongoing-activity)：ongoing 通知 + `OngoingActivity`（静态图标、`touchIntent`、`Status`），表盘上出现可点的图标、启动器「最近」里有一行。同一页也说「If media content is playing on a handheld device and not on a Wear OS device, don't post a media notification on the Wear OS device.」——所以我们发的是普通 ongoing 通知（`CATEGORY_TRANSPORT`），**不是** MediaStyle 媒体通知，也不建 MediaSession。媒体类的说明是「Ends immediately after the user pauses the session」。
- **自动打开（auto-launch）**：官方开发文档里没有找到「自动打开媒体控制」这个设置的说明，也没有 App 能关掉它的 API；7.1 的原文只说「system surfaces such as ongoing activities」会改开我们的 Activity，没有明说自动打开也会。第三方报道（Wareable 的 Wear OS 7 汇总）说 Wear OS 7 可以按 App 开关自动打开；Spotify 社区版主给的绕法也是「turn off auto launch media controls」。设置的具体位置请在真表上确认（手表「设置」里的媒体 / 应用相关项，或 Media Controls 自己的设置）。

### 做了什么

| 情况 | 手表上 | 代码 |
|---|---|---|
| Wear OS 7.1+，手机 Yoin 的会话桥接到了手表 | 系统自己的媒体胶囊（以及别的系统入口）打开 `WearActivity`，落在播放页；我们**不再**发自己的入口，免得两个 | `AndroidManifest.xml`（`REMOTE_MEDIA_ACTIVITY`）、`PhoneChip.systemOpensYoin` |
| 7.1 以前（或 7.1 上没有 Yoin 的桥接会话，例如 Yoin 在手机上代放 Spotify 时会话是 Spotify 的） | 手机上 Yoin 在放 → 手表发一个 Yoin 的 Ongoing Activity：表盘上的 Yoin 图标（`ic_stat_yoin`，手机通知小图标的拷贝），「最近」里是歌名；点它打开 `WearActivity` 的播放页（`ACTION_OPEN_PLAYER`，已在其他页时退回首页再翻到播放页） | `wear/…/ongoing/PhoneChip.kt` |
| 手机暂停 | 入口改成「手机上已暂停」，留 2 分钟（还能点进去继续放），然后系统自动撤掉（`setTimeoutAfter`） | `PhoneChipRules.PAUSE_GRACE_MS` |
| 手机停了 / 没有歌 / 数据项删了 | 立刻撤掉 | `PhoneChipRules.decide` |
| 手机断开（`yoin_phone_app` 能力不可达） | 立刻撤掉；连回来时读一次手表上存的正在播放，还在放就再发 | `WearDataListenerService.onCapabilityChanged` |
| 手机悄悄没了（进程被杀、没来得及发暂停） | 每次发都带超时：这首剩下的时间 + 2 分钟（不知道时长的 30 分钟），手机每次换歌 / 拖动 / 暂停都会重发、重新计时 | `PhoneChipRules.playingTimeoutMs` |
| 手表自己在放（P2） | 手表 Media3 的媒体通知就是入口（系统据此生成 Ongoing Activity），手机那个撤掉、不再发 | `WatchPlayerService.playingNow` |

- **谁来驱动**：`WearDataListenerService`（manifest 声明，App 没开也会被唤醒）收到 `/yoin/now-playing` 变化就调 `PhoneChip.onPhoneNowPlaying`；不需要前台服务。7.1+ 上手机刚开始放时，数据项可能比会话桥接先到，所以先等最多 2 秒看系统有没有桥接到 Yoin 的会话，再决定发不发。
- **规则是纯函数**（`PhoneChipRules`），单元测试 `PhoneChipRulesTest`。通知渠道 `phone_playing`（低重要性、静音、只在本机）。

### 通知权限

入口是一条通知，API 33+ 要 `POST_NOTIFICATIONS`（manifest 里本来就有，之前只给 Media3 的媒体通知用，那个不需要用户授权）。**第一次在手机放着歌的时候打开手表 Yoin**，弹一次系统的授权框（只问这一次，记在 `phone_chip` 偏好里）；同意后马上发入口；拒绝就没有入口，别的都不变（以后可以在手表的应用设置里打开通知）。7.1+ 上系统已经会打开 Yoin 时不问。App 开着、手机开始放时也会顺手刷新一次入口。

### 请在 Pixel Watch 上测（表盘入口）

先看手表系统版本（设置 → 系统 → 关于）：Wear OS 7.1（API 37.2）走系统那一路，更早走我们自己的入口。

1. **7.1 以前**：手机放 Yoin、手表 Yoin 关着 → 表盘底部出现 Yoin 图标吗？和系统媒体控制的图标是两个都在，还是表盘只显示其中一个（`CATEGORY_TRANSPORT` 的优先级）？点 Yoin 图标 → 是否直接到 Yoin 播放页；在曲目列表 / 资料库页时点，是否回到播放页。
2. 启动器「最近」里 Yoin 那一行显示歌名吗；Yoin 图标在表盘上是否清楚（`ic_stat_yoin` 是 24 dp 的实心剪影）。
3. 手机暂停 → 显示「手机上已暂停」，约 2 分钟后消失；暂停后 2 分钟内点进去能继续放。手机停止 / 关蓝牙 → 立刻消失；蓝牙连回来、手机还在放 → 再出现。
4. 手表上直接放（P2）时只有一个入口（手表自己的媒体入口），不出现「手机上」那个。
5. **授权**：清除手表 Yoin 数据后，手机放歌时打开手表 Yoin → 弹一次通知授权；拒绝后不再弹、也没有入口。
6. **7.1**：系统媒体胶囊是否直接打开 Yoin 播放页（不是 Media Controls）；有没有多出一个我们的入口；自动打开（如果开着）打开的是谁。
7. 系统的「自动打开媒体控制」：找到它在哪里、能不能按 App 关，补到上面。

## P2：在手表上直接播放 Navidrome / Subsonic（2026-11-30）

### 能做什么、不能做什么

- **只有 Subsonic / Navidrome 账号能在手表上放。** Apple Music 不行（没有 Wear 版 Apple Music，MusicKit 的 Android 登录要手机上的 Apple Music App，也不能下载），Spotify 也一样——这两个服务仍然是 P1 的「遥控手机」。
- 手机上正在用的账号是 Subsonic 时，播放页和资料库多了一个「在哪里播放」的选择：**「在手机上播放」/「在手表上播放」**。

| 位置 | 内容 | 代码 |
|---|---|---|
| ● 播放页 · 位置键 | 原来的输出设备键变成一颗带字的胶囊：图标是声音去哪（手机的输出 / 手表上的耳机 / 手表扬声器），字是「手机」或「手表」。点开「在哪里播放」 | `NowPlayingPage.kt` `PlaceKey` |
| 在哪里播放 | 两行：在手机上播放（第二行：正在这里播放 / 手机未连接）、在手表上播放（第二行：耳机名 / 未连接耳机 / 手表没有网络 / 先连上手机登录一次），正在用的亮着打勾。**选另一边时如果正在放，就把这首歌搬过去**（同一首、同一秒）；没在放就只是决定下一次从哪里开始。在手表上放时多一行「耳机与扬声器」（系统的输出切换器） | `ui/place/PlaceScreens.kt` `PlaceScreen` |
| ● 播放页 · 继续播放 | 标题下面一个「手机 \| 手表」开关，大播放键按它放 | `HomePages.kt` `ContinuePage` |
| ↓ 资料库页 | 账号键下面同一个「手机 \| 手表」开关；最近播放和 Memories 点一项打开曲目列表，在那里点歌就在选中的地方放（在手表上放时手表直接向服务器要专辑 / 歌单的曲目）。开始后自动回到播放页 | `LibraryPage.kt`、`HomeScreen.kt` |
| 连接耳机 | 在手表上开始而手表没连蓝牙耳机：不报错，弹这一屏——「连接耳机」（系统输出切换器，Wear OS 5 以下是蓝牙设置）、「在手机上播放」、最后才是「用手表扬声器」。耳机一连上歌就自己开始，这一屏自己关掉 | `PlaceScreens.kt` `HeadsetScreen` |
| 在手表上放时 | 播放页、歌曲页显示手表自己的歌：封面从服务器拿，分数、心形、笔记问手机（`DescribeTrack`）；表冠调**手表**的媒体音量；上一首 / 下一首 / 暂停直接控制手表的播放器，手机不在也能用 | `WearViewModel.watchCard` |
| 没有网络 | 播放页标题位置换成「没有网络」（缓冲里的还会接着放完）；没网时点在手表上开始会提示「手表没有网络」；「手机 \| 手表」开关里「手表」变灰 | `ProblemChip`、`WatchNetwork.online` |

### 默认在哪里放：手机

A′ 里「首页『接着听』默认在手表上放」这一项 owner 没有勾，所以：

- **每次打开手表 App，默认都是「手机」。** 这是 P1 的行为，手机在身边时也是最常见的情况（手机外放 / 手机连着耳机）。
- **手表一下就能切过去**：继续播放和资料库页上就是一个两格开关，点「手表」再点播放；播放页的位置键两下就到。
- **手表上正在放（包括暂停着）的时候，默认跟着手表**——你已经在手表上听了，下一次开始也在手表上。手表上的播放结束或搬回手机后，又回到「手机」。
- 这个选择**不存盘**（只在这次打开里有效），所以不会因为某次在手表上听过，下次「继续播放」就悄悄改在手表上放。规则在 `:shared` `WearPlayRules.place`，有测试。

### 登录：令牌 + 盐，密码不出手机

1. 第一次在手表上放（或在「在哪里播放」里选手表）时，手表用 MessageClient 请求 `/yoin/login`（`WearLoginRequest(profileId)`）。
2. 手机（`WearLoginGrants`）读出这个 Subsonic 账号的凭据，**为这一次授权现生成 16 位盐**，算 `t = md5(密码 + 盐)`，回答 `WearSubsonicLogin(服务器, 用户名, t, s, stamp)`。明文密码不离开手机；Spotify / Apple Music 账号直接拒绝。
3. 授权只走**消息请求的回答**，不放进 Data Layer 数据项（数据项会存在 Play 服务里、还可能走云同步）。Data Layer 只在同一包名 + 同一签名的 App 之间通，传输本身是加密的。
4. 手表把它存在 `noBackupFilesDir/watch_logins.sealed`：AES-256-GCM，密钥在手表的 **Android Keystore** 里生成、不可导出（和手机的 `AndroidKeyStoreCredentialsCipher` 同一做法）；不进备份，不跟着换机。`WearSubsonicLogin.toString()` 不打印令牌和盐。
5. **请求里的 URL 不带令牌**：播放器里的歌是 `yoin-stream://<账号>/<歌>`、封面是 `yoin-cover://…`，只有在真正加载时由 `ResolvingDataSource` 换成签名的 Subsonic URL；报错和统计里报的仍是不带令牌的地址；系统媒体控件和别的控制器拿到的媒体项里也没有令牌。（Subsonic 的令牌本身就在查询参数里，所以服务器如果是 http，局域网上能看到——手机也一样，手表和手机一样允许 http，因为自建服务器常常是 http。）
6. **撤销**：手机发布的账号列表里每个可在手表播放的 Subsonic 账号带一个 `loginStamp`（服务器 + 用户名的短哈希，不含任何密码派生的东西）。账号在手机上删掉、或改成别的服务器 / 用户，手表收到新列表就忘掉授权、停掉正在放的这个账号（App 开着时在 `WearViewModel`，没开时在 `WearDataListenerService`）。改了密码：服务器会拒绝旧令牌，手表 ping 一下确认是登录失效，就忘掉并向手机重新要一次。

### 播放：Media3 + 不用手表扬声器

- `stream/WatchPlayerService`：Media3 ExoPlayer + `MediaSessionService`，所以系统的媒体控制、正在播放的小圆点、耳机上的按键都能控制它。
- **`setSuppressPlaybackOnUnsuitableOutput(true)`**：没连耳机时播放器不出声、等着（Google 的 Wear 媒体规范：除非用户自己选，不要用手表扬声器）；App 这时弹「连接耳机」。Wear OS 5+ 的输出切换器里本来就有「手表扬声器」，用户在那里选了，Media3 1.11 会照这个选择放（模拟器上验证过）；没有切换器的旧系统用「用手表扬声器」（重建一个不压制的播放器，同一队列同一位置）。
- 转码：每首歌请求 `maxBitRate=128`（`WearPlayRules.STREAM_MAX_BITRATE_KBPS`），手机的蓝牙代理和 LTE 都吃得下。
- **网络**：放歌时向系统要 Wi‑Fi / LTE（`WatchNetwork.HighBandwidth`，`requestNetwork` + `bindProcessToNetwork`）；要不到就走默认网络（手机的蓝牙代理也能放 128 kbps）。停下来一分钟后放掉这个请求。
- **缓冲**：最少 60 秒、最多 180 秒（`DefaultLoadControl`）——音频很小，一次多拉几分钟，无线可以在中间睡下去。
- 歌单 / 专辑在 `StreamCatalog` 里用 `:shared` 的 Ktor `SubsonicClient`（令牌构造）向服务器要。

### 分数、心形、笔记、播放记录：都回到手机

- 在手表上放的歌打分、点心形、说一句，和 P1 一样写进收件箱（DataItem，**手机不在就留在手表上，连上后送到**，手机处理完删掉）。手机按原来的路径记：本地评分、云同步、Subsonic 回写。
- **播放记录**：手表用和手机同一条规则数（`ScrobbleRule` / `ScrobbleTracker` 移到了 `:shared`，`WearPlayLog`）——每次播放只写**一条** `WearChange.Played`：听够了（歌长一半或 4 分钟）是 `counted=true`，没听够就切走是只进历史的一条。手机收到后：写进播放历史（日期是在手表上开始的时间）、Activities（专辑 / 歌单，所以手表资料库的「最近播放」会出现它），`counted` 的再交给手机自己的 scrobble 队列（`ScrobbleReporter.submitPlayedElsewhere`，离线排队、按时间补发）。**只有手机告诉服务器**，所以不会算两次；同一条收两遍，历史按（歌、时间）去重，scrobble 队列本来就去掉完全相同的一条。
- 从手机搬到手表的那首歌（`continued`）、从手表搬回手机的那首（`handOff`）的历史行留给手机那边写，手表只在它在手表上听够时报一次计数。

### 模拟器上端到端（无手机配对）

模拟器没法和手机配对（要 Play 商店的 Wear OS App 和登录），所以**调试版**带一个测试入口 `wear/src/debug/…/DebugStreamReceiver`（只有 adb / 系统能发，`DUMP` 权限；发布版没有）：它代替手机把「授权」存进手表，并在手表本地发布账号列表和最近播放。服务器用 `scripts/wear/mock_subsonic.py`（生成几段测试音，检查令牌认证，日志里遮掉 u / t / s）。

```
python3 scripts/wear/mock_subsonic.py --port 4533 --password <一次性测试密码> --media /tmp/mock-media --log /tmp/mock.log
adb -s emulator-5560 install -r wear/build/outputs/apk/debug/wear-debug.apk
adb -s emulator-5560 shell am start -n com.gpo.yoin/.wear.WearActivity
adb -s emulator-5560 shell am broadcast -a com.gpo.yoin.wear.debug.STREAM_LOGIN -n com.gpo.yoin/.wear.debug.DebugStreamReceiver \
  --es server http://10.0.2.2:4533 --es user test --es token <md5(密码+盐)> --es salt <盐> \
  --esa albums 'al-1|Mock Album|Mock Artist,pl-1|Mock Playlist|test|playlist'
# 收件箱里等手机的东西：--ez inbox true；模拟手机删掉账号：--ez revoke true
```

2026-11-30 在 Wear OS 6.1 模拟器（Large Round）上跑通：继续播放默认「手机」→ 切「手表」→ 播放：手表向模拟服务器要专辑、封面、三首歌的流（都带 `maxBitRate=128`、令牌认证）→ 没耳机，弹「连接耳机」→ 打开系统输出切换器 → 选手表扬声器 → 开始播放；下一首；「在哪里播放」；断网时开始 → 「手表没有网络」，放着时断网 → 「没有网络」；三首都听够后收件箱里各有一条 `Played(counted=true)`（带专辑 / 歌单上下文）、一条心形；发布空账号列表 → 授权文件被删、播放停止、「手机 \| 手表」开关消失。截图和服务器日志在本次 PR 的产出物里。

**只在单元测试里验证的**：手机发授权（`WearLoginGrantsTest`）和手表请求授权的真实 Data Layer 往返、手机收件箱处理 `Played`（`WearInboxTest`，写历史和 scrobble 的那几行没有设备上验证）、`DescribeTrack`、手机 ↔ 手表搬歌、「用手表扬声器」按键（模拟器上系统切换器先被选了扬声器，之后不再压制）。

### 请在 Pixel Watch 上测（P2）

装法同上（手机装这个分支的调试版 `app`，手表装 `wear-debug.apk`）。手机上 Yoin 用 Navidrome 账号：

1. **登录**：手表上第一次选「手表」并播放——几秒内开始请求服务器（手机要连着）；之后关掉手机蓝牙，手表照样能放（已存授权）。
2. **没耳机**：不连耳机点播放 → 「连接耳机」→ 系统输出切换器 → 连上 Pixel Buds，歌自己开始、这一屏关掉。「用手表扬声器」那一项在真表上能不能让它出声。
3. **网络**：手机在身边（蓝牙代理）放一首，看会不会卡；关掉手机蓝牙，Wi‑Fi / LTE 接上后是否继续；完全断网的提示。Navidrome 的「正在播放」里看不到手表（手表不发 now playing，只在手机上补计数）。
4. **耗电**：手表上连续放 30 分钟，看手表电量和 Wi‑Fi / LTE 是否在停下后一分钟放掉。
5. **搬歌**：手机放着 → 位置键 → 在手表上播放：同一首、同一秒在手表上接着放，手机暂停。反过来手表 → 手机：手机从这首歌、这一秒开始（从后台开始可能被拒，会提示「请在手机上打开 Yoin」）。
6. **回传**：在手表上放的歌打分、心形、说一句，手机上马上（或连上后）出现；手机的播放历史 / Activities 里出现手表放过的专辑，Navidrome 的播放次数只加一次。
7. **撤销**：手机设置里删掉这个 Navidrome 账号（或换成别的服务器）→ 手表马上停、开关消失；再加回来要重新授权。
8. **系统媒体控制**：手表放着时退出 Yoin，系统的媒体控制 / 表冠音量 / 耳机按键能控制。
9. **41 mm 小表**：「在哪里播放」「连接耳机」「继续播放」的开关是否都完整可点。

### 请在 Pixel Watch 上测（曲目列表，2026-12-01）

1. **打开**：资料库页点最近播放里的一张专辑、一个歌单、一条 Memories → 封面和标题马上出现，曲目几秒内出现；编号、时长、「E」、分数章和手机上的专辑页一致。
2. **点歌（手机）**：点第 3 首 → 手机从第 3 首开始放这张专辑 / 歌单，手表回到播放页；「播放」从第一首；「随机播放」是打乱的。Navidrome、Apple Music、Spotify 各试一次（Spotify / Apple Music 的长歌单：读取要多久，300 首以上时最后一行「手机上还有 n 首」）。
3. **点歌（手表）**：Navidrome 账号，资料库开关选「手表」→ 打开专辑 → 点第 2 首 → 手表从第 2 首放（没耳机时先弹「连接耳机」）；关掉手机蓝牙再打开一张专辑，列表照样出来（没有分数章）。
4. **返回**：资料库往下滚到 Memories → 点开一项 → 右滑返回 → 停在原来的位置，不跳到播放页（手表正在放时也一样）。
5. **表冠**：曲目列表里转表冠滚动，手感和资料库页一样；转到顶不会翻到别的页。
6. **断开**：关掉手机蓝牙后打开一个没看过的专辑 → 「等待连接手机」→ 打开蓝牙，列表自己出来。5 分钟内再打开同一个 → 不转圈直接出来。
7. **41 mm 小表**：表头、「播放 / 随机播放」、两行歌名和分数章是否都放得下。

### P2 没做的 / 留给 P3

- **下载**是 P3。架构已经留好：媒体项的地址是稳定的 `yoin-stream://<账号>/<歌>`，P3 的 `DownloadManager` / `CacheDataSource` 可以直接用它做键；`StreamResolver` 是唯一把它换成服务器地址的地方。
- 手表不发 Navidrome 的「正在播放」（`reportPlayback` / `scrobble submission=false`），只在手机上补计数。
- 手表上点的心形在手机收到前，换歌再回来会显示服务器原来的状态（`DescribeTrack` 要手机在）。
- 一首没听够就被系统杀掉进程的播放不会记入历史（只进历史的那条在「换歌 / 停止」时才写）。
- 「手表」的图标暂用耳机 / 扬声器（Yoin Symbols 里还没有手表；要的话先在 `yoin-symbols` 加 `watch`）。
- 卡片（Tile）仍只显示手机的继续播放。
- Tips：手表的提示和 P1 一样留到 P4，文案由 Argon 写。

## 专辑 / 歌单的曲目（2026-12-01）

owner 在 Notion 勾的下一步：「先补资料库里点进专辑 / 歌单看歌曲」。资料库页的最近播放和 Memories 不再一点就从第一首放，而是先打开曲目列表，在那里挑一首。

### 屏幕

- `TransformingLazyColumn`（Wear Material 3），表冠滚动（列表自己的旋转输入）。最上面是封面（72 dp）、标题、歌手 / 歌单作者，马上就有（来自资料库页那一项）；下面「播放」（从第一首）和「随机播放」；账号能在手表上放时多一个小胶囊「在手机上播放 / 在手表上播放」，告诉你点下去在哪里放（在资料库页的开关里选）。
- 每首：编号（专辑用曲目号、没有就用位置；歌单用位置，`WearTrackListRules.number`）、歌名（两行）+「E」、时长（`3:07` / `1:02:03`；歌单前面加歌手），手机上打过分的在右边带分数章（和歌曲页同一个 12 边饼干）。正在放的那首用主色。
- 点一首 → 从这首开始放，队列是整张专辑 / 整个歌单；「随机播放」由放的那一边打乱（手机上和专辑页的随机播放同一条 `PlaybackManager.play(shuffled = true)`）。开始后回到首页的播放页（像 Spotify 手表）。开始中的那一行写「正在开始…」，其他行变灰。
- **右滑返回**回到资料库页，停在原来的滚动位置：首页的翻页状态和资料库列表的状态提到了 `YoinWearApp`（导航之上），返回时手表正在放也不会自动跳到播放页（`HomeScreen` 只在「刚开始在手表上放」那一刻跳）。
- 资料库里的项不再因为手机没连就变灰（打开列表不是开始播放）；列表自己说在等什么。
- 41 mm 小表照旧整体等比缩小（`ScaledToLargeRound`）。

### 数据从哪里来

- **在手机上放（默认，也是 Apple Music / Spotify 账号的唯一方式）**：手表用 MessageClient 请求 `/yoin/tracks`（`WearTracksRequest(profileId, entity, id)`），手机（`WearTrackLists`）用手机专辑 / 歌单页同一条 `YoinRepository.getAlbum` / `getPlaylist`（带它的详情缓存）读，加上本地评分（`getRatings`），回答 `WearTracksAnswer(WearTrackList)`。只回答正在用的账号（别的账号的 id 对当前服务没意义 → `NO_ACCOUNT`）。
- **一条消息装得下**：Data Layer 的消息上限 100 KB，所以 `WearTrackListRules.fit` 最多放 300 首、编码后不超过 90 000 字节（保留前面的，`total` 仍是总数），列表最后写「手机上还有 n 首」。点这 300 首以外的歌不可能，但「播放」「随机播放」在手机上用的是整个歌单。
- **在手表上放（P2，Subsonic）**：直接用 P2 的 `StreamCatalog.queue` 向服务器要（不需要手机）；手机在的话同时要一份手机的列表，只取它的分数和「E」并到服务器的列表上（`WearTrackListRules.withPhone`，按 id 对）。从列表开始在手表上放时用的就是这份服务器列表（不再请求一次）。服务器这时读不到（手表没网）但手机给了列表，就显示手机的那份（点歌会提示「手表没有网络」）。
- **缓存**：手表内存里留最近 8 个列表 5 分钟（`TrackListCache`，`WearTrackListRules.FRESH_MS`），5 分钟内再打开直接显示，过期的先显示旧的、同时重新读。不存盘。
- **状态**：读取中（转圈，表头和按钮已经在）；没有歌 / 已经不在了（「这里没有歌曲」）；手机没连（「等待连接手机」，连上后自己加载，不用点）；手机上换了别的账号；在手表上放时手表没网 / 需要手机登录一次 / 登录失效；其他失败给「重试」。刷新失败时已经显示的列表留着。

### 端到端 vs 只在测试里

- 单元测试：`:shared` `WearTrackListTest`（线上 JSON 的金标准、旧版本互读、装进一条消息、编号、时长、新鲜度、合并分数）、`:app` `WearTrackListsTest`（手机怎么把 Track 和评分变成行）、`:wear` `TrackListCacheTest`、`TrackListScreenTest`（点歌 / 播放 / 随机播放的回调、重试、手机没连不给重试、**从曲目列表返回资料库页时翻页和滚动位置不变**——用和 `YoinWearApp` 同样的结构）、`WearBrowseScreenshotTest`（渲染）。
- 模拟器（无手机）上能端到端跑的是**在手表上放**这一支（调试版的 `DebugStreamReceiver` + `scripts/wear/mock_subsonic.py`）；手机这一支（`/yoin/tracks` 往返、Apple Music / Spotify 列表、从某首开始在手机上放）只在单元测试里，要真表 + 手机验证。

  2026-12-01 在 Wear OS 6.1 模拟器（Large Round）上跑通：资料库点专辑（「手机」）→「等待连接手机」，表冠滚动，右滑回到资料库原位置；切「手表」→ 再点专辑 → 手表向模拟服务器要一次 `getAlbum`，列出三首 → 点第 2 首 → 「连接耳机」→ 用手表扬声器 → 播放页放 Mock Tone B（流从 tr-2 开始，没有再请求一次 `getAlbum`）；手表放着时打开歌单，正在放的那首亮着，右滑回到资料库原位置、不跳播放页；5 分钟内再打开同一个歌单不再请求服务器；随机播放开始播放（打乱只在单元逻辑里确认，三首的模拟歌单看不出来）。

## 以后（P3 / P4）

- P3 下载：DownloadManager、Opus 转码、WorkManager（Wi‑Fi + 充电）、存储上限、手机专辑页「下载到手表」。
- P4 发布：息屏样式、表盘组件（complication）、卡片预览图和卡片里的封面、两种表盘尺寸的专门布局、Wear 审核材料（`standalone=false` 已声明）、Tips、`design/hifi` 原型、版本号方案（现在是 `1_000_000 + 手机版本号`）。
- 资料库里的搜索（Spotify 手表有）没做。
- 没有做的小项：手表上「打开手机上的 Yoin」（`RemoteActivityHelper`，需要一个可浏览的深链接）、手机没装 Yoin 时跳 Play 商店。

## 构建与测试

- `./gradlew :wear:assembleDebug`（调试版和手机同一个调试签名，数据通道才能通）。
- 屏幕渲染：`./gradlew :wear:testDebugUnitTest --tests '*WearScreenshotTest*' -PyoinWearShotsDir=<目录>`（Robolectric，454×454 和 192 dp 小表，中英文）。
- P2 的新状态：`--tests '*WearP2ScreenshotTest*'`（写到 `<目录>/p2/`：在哪里播放、在手表上放、连接耳机、没有网络、继续播放 / 资料库的开关、歌曲页；深色 / 浅色封面 × 454 px / 192 dp × 中英文。Wear 没有浅色主题，「浅色」是亮封面和它的种子色）。
- 曲目列表：`--tests '*WearBrowseScreenshotTest*'`（写到 `<目录>/browse/`：专辑 / 歌单 / 滚到歌曲 / 「手机上还有」/ 读取中 / 没有歌 / 等手机 / 失败 / 在手表上开始中 / 在手机上放的胶囊；454 px / 192 dp × 中英文）。
- 规则测试：`:shared:testAndroidHostTest`（`WearProtocolTest`、`WearTrackListTest`、`WearStreamRulesTest`：Subsonic 文档里的令牌向量、stamp 和线上 JSON 的金标准、撤销、默认位置、播放计数）、`:app:testDebugUnitTest --tests 'com.gpo.yoin.wear.*'`（`WearSnapshotsTest`、`WearInboxTest`、`WearLoginGrantsTest`、`WearTrackListsTest`）、`:wear:testDebugUnitTest`（`PhoneChipRulesTest`（表盘入口什么时候发 / 撤、超时）、`CrownStepsTest`、`RatingScreenTest`、`TrackListScreenTest`、`TrackListCacheTest`、`WatchLoginsTest`、`StreamCatalogTest`——MockWebServer 上的令牌请求、`yoin-stream://` 解析）。
- 文案（`wear/src/main/res/values*/strings.xml`）是 Claude 暂拟，待 Rebecca / Argon 定稿。

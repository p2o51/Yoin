<div align="center">

<img src="docs/media/yoin-mark.svg" alt="Yoin" width="84" height="84">

# Yoin

**音犹未尽。**

本地优先、多音源的原生音乐客户端，覆盖 Android、iOS、iPadOS、macOS、Windows、Wear OS 与鸿蒙，通过 Kotlin Multiplatform 跨端共享色彩、布局与核心领域逻辑。

[![CI](https://github.com/p2o51/Yoin/actions/workflows/ci.yml/badge.svg)](https://github.com/p2o51/Yoin/actions/workflows/ci.yml)
![Platforms](https://img.shields.io/badge/platforms-Android%20%C2%B7%20iOS%20%C2%B7%20iPadOS%20%C2%B7%20macOS%20%C2%B7%20Windows%20%C2%B7%20Wear%20OS%20%C2%B7%20HarmonyOS-1e293b)
![Stack](https://img.shields.io/badge/core-Kotlin%202.4%20%C2%B7%20Swift%206%20%C2%B7%20KMP%20%C2%B7%20Flutter-6d28d9)
![Tests](https://img.shields.io/badge/tests-14%2C800%2B%20automated-0f766e)
[![License](https://img.shields.io/badge/license-Apache--2.0-334155)](LICENSE)

[English](README.md) · [中文官网](https://yoin.gojyuplus.com/zh/) · [使用文档](https://yoin.gojyuplus.com/zh/docs.html) · [系统架构](#系统架构) · [工程亮点](#工程亮点) · [测试与跨端一致性](#测试与跨端一致性) · [构建指南](#构建指南) · [设计与工程手记](https://yoin.gojyuplus.com/zh/#notes)

</div>

---

Yoin 是 Spotoolfy 的原生重写续作，以 Material 3 Expressive 为灵感设计，适配手机、折叠屏、平板、手表与桌面大屏。在自建服务器（Subsonic / OpenSubsonic）、Spotify 与 Apple Music 之间自由切换，并把每首歌带给你的感受留在本地。

## 平台与模块总览

| 模块 | 平台与状态 | 技术栈 | 职责 |
| :--- | :--- | :--- | :--- |
| [`:app`](app/) | **Android** `0.6.5` · [Google Play 封闭测试](https://yoin.gojyuplus.com/zh/) | Kotlin 2.4.21、Jetpack Compose、Material 3 Expressive、Nav 3、Media3、Room (v46)、Glance | 适配手机、折叠屏、平板与桌面 / ChromeOS（`minSdk 26`，`compileSdk 37`） |
| [`:shared`](shared/) | **跨平台 KMP 共享核心** | Kotlin Multiplatform（`YoinShared.xcframework`、`jvm()`）、Ktor、`kotlinx.serialization` | 单一事实源：MCU `SPEC_2025` 动态色彩、[`YoinTokens`](shared/src/commonMain/kotlin/com/gpo/yoin/shared/)、布局与手势算法、笔记解析/编辑、备份迁移、音乐链接与制作人员解析 |
| [`iosApp/`](iosApp/) | **iOS、iPadOS 与 macOS** `0.6.5` · TestFlight | Swift 6.0（严格并发）、SwiftUI、iOS 26 Liquid Glass、MusicKit、CloudKit、WidgetKit、ActivityKit | iPhone 与 iPad 原生应用（Apple 芯片 Mac 以「专为 iPad 设计」运行），静态链接 `YoinShared.xcframework` |
| [`desktopApp/`](desktopApp/) | **macOS 与 Windows 桌面版** · 开发中（`0.8.0`） | Compose Multiplatform 桌面版 + Material 3（JDK 21 / JBR）、通过 `jvm()` 使用 `:shared`、macOS 走 Swift 播放库（`mac/YoinMacPlayer`）、Windows 走 `libVLC` JNA + SMTC | 原生桌面客户端，支持 Navidrome / Subsonic、Apple Music（macOS）与 Spotify Connect，Google Drive 云同步与 Android 互通（[`docs/windows.md`](docs/windows.md)） |
| [`:wear`](wear/) | **Wear OS** · 手表配套端 | Compose for Wear OS | 手表播控与浏览配套端，与 `:app` 共用 `applicationId` |
| [`harmony/`](harmony/) | **鸿蒙** · 开发中 | Flutter for OpenHarmony（`3.41.10-ohos`，Dart `3.11.5`）、ArkTS（`AVSession`、桌面卡片） | 适配鸿蒙手机、折叠屏与二合一 PC（DevEco API 26） |
| [`:sing-model-pack`](sing-model-pack/) | **按需下发的端侧 ML 模块** | LiteRT `2.4.0`（Play AI Pack / Apple ODR） | 本地人声分离，支持 Tensor TPU、GPU 与 CPU（基础安装包 `0 MB` 增量） |
| [`yoin-symbols`](https://github.com/p2o51/yoin-symbols) | **独立图标仓库** | 173 个圆润线条图标（统一 `1.5` 线宽） | 一套源文件同步产出 Jetpack Compose、Android View、iOS SF Symbol 模板、Flutter、Figma 与 SVG |

## 系统架构

- **音源抽象与能力隔离（[`MusicSource.kt`](app/src/main/java/com/gpo/yoin/data/source/MusicSource.kt)）**：自建服务器（Subsonic / OpenSubsonic）、Spotify 与 Apple Music 统一实现中立的 `MusicSource` 接口并映射为统一领域模型；各音源声明自身支持的 `Capability` 能力集，界面据此自动适配，避免音源分支逻辑渗入页面层。
- **手动惰性依赖注入（[`AppContainer.kt`](app/src/main/java/com/gpo/yoin/AppContainer.kt)）**：依赖图拆分为四个惰性子图——[`StorageGraph`](app/src/main/java/com/gpo/yoin/di/StorageGraph.kt)、[`NetworkGraph`](app/src/main/java/com/gpo/yoin/di/NetworkGraph.kt)、[`PlaybackGraph`](app/src/main/java/com/gpo/yoin/di/PlaybackGraph.kt) 与 [`FeatureGraph`](app/src/main/java/com/gpo/yoin/di/FeatureGraph.kt)，保持冷启动轻量，并支持切换账号时在运行时热替换音源实例。
- **本地优先存储与严格迁移（[`YoinDatabase.kt`](app/src/main/java/com/gpo/yoin/data/local/YoinDatabase.kt)、[`YoinDatabaseMigrations.kt`](app/src/main/java/com/gpo/yoin/data/local/YoinDatabaseMigrations.kt)）**：评分、笔记、播放记录与收件箱全部落在本地 Room 数据库（**v46** 结构，含 **45 个顺序迁移**、**40 张表**与导出 schema；音源凭证与 AI 密钥单独保存在 AndroidKeyStore 加密或 `noBackupFilesDir` 文件中）。不设 Yoin 自有后端，跨设备同步完全走用户自己的 Google Drive（`appDataFolder`）或 Apple 私有 iCloud（CloudKit）。
- **跨端共享核心（[`shared/`](shared/src/commonMain/kotlin/com/gpo/yoin/shared/)）**：色彩量化、Material Color Utilities（`SPEC_2025` Expressive 色彩角色）、`YoinTokens` 设计令牌、正在播放页高度预算、快速滚动条数学模型、剪贴簿倾角、笔记标记与编辑器状态机、备份导入与音乐链接解析全部收口在 `:shared`，由 Android、`:desktopApp`（`jvm()`）消费，Apple 端以 `YoinShared.xcframework` 静态链接。

```mermaid
flowchart TD
    UI["原生界面层<br/>Compose (Android / Wear / Mac / Windows) · SwiftUI (iOS / iPadOS) · Flutter (鸿蒙)"]
    UI --> VM["状态与 ViewModels"]
    VM --> Shared["YoinShared (KMP)<br/>MCU · Palette · YoinTokens · 布局算法 · 笔记 · 备份 · 链接"]
    VM --> Repo["Repository 与四组惰性 DI 子图<br/>Storage · Network · Playback · Feature"]
    Repo --> PM["ProfileManager（运行时切换音源）<br/>MusicSource + Capability"]
    PM --> Sub["自建服务器（Subsonic / OpenSubsonic）"]
    PM --> Spo["Spotify（Web API + App Remote / Connect）"]
    PM --> App["Apple Music（MusicKit）"]
    Repo --> Local[("本地优先存储<br/>Room v46（45 个顺序迁移）· Keychain · DPAPI<br/>同步：Google Drive appDataFolder / CloudKit")]
    VM --> Play["播放内核与端侧推理"]
    Play --> Stream["Media3 · AVPlayer · libVLC · OHOS AVPlayer"]
    Play --> Remote["Spotify App Remote · Apple MusicKit"]
    Play --> Sing["LiteRT 2.4.0 本机人声分离（TPU / GPU / CPU）"]
```

## 工程亮点

- **从不离开的导航栏**：Yoin 里所有页面都在运动之中，唯独底部的浮动栏始终停在原处——在手机上是底栏，在平板上居中收拢，在宽屏打开详情页时横跨双栏。三个按钮的宽度由同一个纯函数算出，任何一帧都不会漏出缝隙。
  [`YoinButtonGroup.kt`](app/src/main/java/com/gpo/yoin/ui/component/YoinButtonGroup.kt) ·
  [`FloatingBottomBar.kt`](app/src/main/java/com/gpo/yoin/ui/component/FloatingBottomBar.kt) ·
  [`WindowAdaptiveRuntime.kt`](app/src/main/java/com/gpo/yoin/ui/experience/WindowAdaptiveRuntime.kt)
- **按 AOSP 原生参数还原的预测性返回手势**：双栏之外，详情页是独立的 Activity。我们把 AOSP 跨 Activity 返回动画的曲线与常量原样搬进 Compose，页面跟随手指收拢退回，而底栏纹丝不动。
  [`BackMotionTokens.kt`](app/src/main/java/com/gpo/yoin/ui/navigation/back/BackMotionTokens.kt) ·
  [`DetailPredictiveBackCollapse.kt`](app/src/main/java/com/gpo/yoin/ui/detail/DetailPredictiveBackCollapse.kt) ·
  [`DetailBackEntering.kt`](app/src/main/java/com/gpo/yoin/ui/navigation/back/DetailBackEntering.kt)
- **被遮挡窗口的帧时钟门控（CPU ~80% → ~20%）**：通过 Perfetto 抓迹定位到详情页背后的主窗口仍在逐帧重绘；暂停被遮挡窗口的帧时钟后，Pixel Tablet 上展开歌词时的 CPU 占用从约 80% 降至约 20%。
  [`CoveredWindowAnimationGate.kt`](app/src/main/java/com/gpo/yoin/ui/experience/CoveredWindowAnimationGate.kt) ·
  commit [`ec1dc15f`](https://github.com/p2o51/Yoin/commit/ec1dc15f03526272141c228a46c0ef02995f195f)
- **靠金标准夹具锁死多端一致性**：1,152 项 MCU 色彩金标准用例与 23 份跨平台 JSON 基准夹具（覆盖布局预算、笔记解析、`@` 提及排序、备份导入、歌词制作人员、音乐链接与分享卡片）在 JVM、iOS 模拟器与鸿蒙 Dart 端同步回放校验，确保三套原生界面背后的行为逐位一致。
  [`shared/src/commonTest/resources/golden/`](shared/src/commonTest/resources/golden/)
- **端侧模型按需分发，不增加基础包体积**：跟唱人声分离在 Android 走 Play AI Pack（`:sing-model-pack`），在 iOS 走 Apple On-Demand Resources（`sing_model_v1`），基于 LiteRT `2.4.0` 运行于 Tensor TPU、GPU 或 CPU；端侧歌词要点与问候在 Android 调用 ML Kit GenAI Prompt（Gemini Nano），在 iOS 调用 Apple Intelligence / Foundation Models。

### 设计与工程手记

- [**关于 499 首歌的“关于”测试**](https://yoin.gojyuplus.com/zh/blog-499.html) — 横跨九类曲风与三个年代的 499 首歌实测，对比主流外接搜索与模型在歌曲幕后班底检索上的准确率、克制程度与响应速度。
- [**从不离开的导航栏**](https://yoin.gojyuplus.com/zh/blog-bar.html) — 如何让同一条浮动导航栏跨越多个窗口与断点，在预测性返回中纹丝不动。
- [**预先收藏：Yoin**](https://yoin.gojyuplus.com/zh/blog-presave.html) — Spotoolfy 之后是 Yoin：它从哪儿来，里面都有什么。

## 测试与跨端一致性

| 测试套件 | 覆盖范围 | 用例数 | 运行方式 / CI |
| :--- | :--- | ---: | :--- |
| **Android JVM 与 Robolectric**（`:app`） | 领域逻辑、45 个 Room 迁移、Compose 组件与状态机 | 7,100+ | `./gradlew :app:testDebugUnitTest`（GitHub Actions `unit-tests`） |
| **Android 仪器测试**（`:app`） | 真机 / 模拟器数据库与集成校验 | 57 | `./gradlew :app:connectedDebugAndroidTest` |
| **KMP 共享层**（`:shared`） | 1,152 项 MCU 色彩校验、Ktor/LRC、23 份 JSON 夹具回放 | 820+ | `./gradlew :shared:allTests`（JVM + iOS 模拟器） |
| **桌面端**（`:desktopApp`） | 布局规则、存储/同步、Swift/`libVLC` 与 Spotify Connect 播控及 UI 测试 | — | `./gradlew :desktopApp:test`（GitHub Actions `desktop` 与 `desktop-windows`） |
| **iOS / iPadOS**（`iosApp/YoinTests`） | Swift 6 严格并发逻辑、同步、笔记、聚焦、收件箱与夹具回放 | 2,170+ | `xcodebuild test -scheme Yoin` |
| **鸿蒙**（`harmony/test`） | `:shared` 算法与协议的 Dart 移植、组件与夹具回放 | 4,660+ | `flutter test` |
| **Wear OS**（`:wear`） | 手表端状态与同步单测 | 36 | `./gradlew :wear:testDebugUnitTest` |

每次 Pull Request 都会触发 7 项 GitHub Actions 流水线（[`.github/workflows/ci.yml`](.github/workflows/ci.yml)）：`ktlint`、`unit-tests`、`android-lint`、`build`、`musickit`、`desktop` 与汇总检查 `ci`（另有 [`.github/workflows/desktop-windows.yml`](.github/workflows/desktop-windows.yml) 运行 Windows `libVLC` 冒烟测试并产出 MSI）。

## 核心体验

### 为听过的音乐留下痕迹

记录你对一段配乐、一句歌词或一次编曲的感受，甚至记录应援词。当评分与笔记慢慢积累，常听的专辑会生成专属的 **Memories**。

- **快速评分（精确到 `0.1`）**：轻轻滑动封面旁的评分条，记录曲目与专辑评分。
- **时间戳笔记与剪贴簿**：笔记锚定在进度条对应的那一秒，支持用 `@` 提及歌曲、专辑或艺人，并在每张专辑的**剪贴簿**里汇聚所有笔记与幕后背景。
- **专辑 Memories 与全部 Memories**：常听并记录的专辑会生成带唱片刻纹徽记与听歌日记的 Memories；在首页下拉或打开**全部 Memories**，即可翻看全部听歌轨迹。
- **聚焦模式**：轻点封面进入全屏聚焦界面，封面色彩化作背景水墨缓慢流动，歌词逐行浮现，适配手机与平板横竖屏。
- **收件箱**：在资料库顶部随手存下想听的专辑，支持扫描唱片条形码或输入条码查找，并支持归档与撤销。
- **克制的音乐工具**：逐行同步歌词与翻译、通过自备 AI 与搜索密钥查看歌曲与专辑「关于」，以及查看并可选同步 NeoDB 评分分布与乐评（「别人怎么说」）。

### 让所有音乐存放在一处

同时接入多个自建服务器、Spotify 与 Apple Music 账号，不用反复退出登录，在同一套界面里随时切换。

- **自建服务器**：直连 Navidrome、Gonic 等 OpenSubsonic 服务，支持原始音质、音量平衡（ReplayGain）与离线下载。
- **Spotify**：读取个人资料库与首页「为你推荐」电台，通过 Spotify 应用或 Spotify Connect 远程播放与控场；Android 首页顶部还会在 Spotify 播放时浮出曲目胶囊，一点切换。
- **Apple Music**：浏览个人资料库与完整曲库，通过 Apple MusicKit 原生播放。
- **快速切换与桌面操控**：长按顶栏头像并滑动切换账号，或点按首页「在你的其他资料里」直接切换并播放；在平板、Mac、Windows、鸿蒙 PC 与 ChromeOS 上支持键盘快捷键与指针悬停。
- **本地优先与跨设备同步**：没有广告，不设 Yoin 账号。评分、笔记与播放记录保存在本机；音源凭证与第三方 AI 密钥加密保存在本机（Android 上不进入系统备份，Apple 端存入 Keychain，鸿蒙存入系统密钥资产库）。评分、笔记与歌单备份可通过你自己的 Google Drive（`appDataFolder` 隐藏空间）或 Apple 端私有 iCloud（CloudKit）同步。

## 技术栈

<details>
<summary><strong>展开查看各平台完整技术栈与依赖版本</strong></summary>

### 跨平台共享层（`:shared` → `YoinShared.xcframework`）
- **设计令牌与核心算法**：Material Color Utilities（`SPEC_2025` Expressive 动态色彩角色）、`androidx.palette` 色彩量化移植、`YoinTokens`（布局、字阶、动效与玻璃质感）、正在播放页高度预算、专辑光谱、快速滚动条数学模型、剪贴簿 FNV-1a 倾角、笔记标记与编辑器、备份导入规则、音乐链接解析、歌词制作人员解析
- **网络与序列化**：Ktor `3.4.3`（Android 走 `OkHttp`，iOS 走 `Darwin` / `NSURLSession`）、`kotlinx.serialization` `1.12.0`、`kotlinx.coroutines` `1.10.2`

### Android（`app/`，版本号见 [`gradle/libs.versions.toml`](gradle/libs.versions.toml)）
- **基础环境**：Kotlin `2.4.21`、AGP `9.2.1`、`minSdk 26`、`targetSdk 36`、`compileSdk 37`
- **界面与动效**：Jetpack Compose（BOM `2026.11.01`）、Material 3 `1.5.0`（Expressive APIs）、Material 3 Adaptive `1.3.0`、`androidx.window` `1.5.1`、Navigation 3 `1.1.2`、Glance `1.2.0`
- **播放与端侧 ML**：Media3 `1.11.1`（`MediaSession` + Cast）、Spotify App Remote、Apple MusicKit、LiteRT `2.4.0`（Tensor TPU / GPU / CPU）、ML Kit GenAI Prompt `1.0.0-beta5`（Gemini Nano）
- **存储、网络与测试**：Room `2.8.5`（schema v46）、AndroidKeyStore AES-GCM 与 `noBackupFilesDir`（账号凭证、NeoDB 与在线 AI 密钥）、Google Drive `appDataFolder`、Retrofit `3.0.0`、OkHttp `5.5.1`、Coil `3.4.0`、JUnit 4、Robolectric `4.17`、Turbine `1.2.1`、MockK `1.14.11`

### iOS、iPadOS 与 macOS（`iosApp/`，配置见 [`iosApp/project.yml`](iosApp/project.yml)）
- **基础与界面**：Swift `6.0`（严格并发检查）、SwiftUI、iOS `26`（Liquid Glass 与自定义 Metal 着色器）、iPad 双栏自适应布局、XcodeGen
- **播放内核**：`AVPlayer` + `MPNowPlayingInfoCenter` / `MPRemoteCommandCenter`、`MusicKit` for Swift、`SpotifyiOS` `5.0.1` App Remote + Web API
- **存储、同步与端侧 AI**：Keychain、`GoogleSignIn` `9.2.0`（`drive.appdata`）、Apple iCloud（CloudKit 私有库，支持四步校验迁移）、Apple Intelligence / Foundation Models、WidgetKit 与 ActivityKit（`YoinWidgets`）、分享扩展（`YoinShare`）

### macOS 与 Windows 桌面版（`desktopApp/`，开发中）

- **界面与运行时**：Compose Multiplatform 桌面版 + Material 3，运行在 JDK 21（JetBrains Runtime）上，通过 `jvm()` 目标使用 `:shared`
- **播放与系统集成**：macOS 走 Swift 播放库（`mac/YoinMacPlayer`：MusicKit、`AVQueuePlayer`、正在播放与媒体键）经 JNA 调用；Windows 走 `libVLC 3.0.24` JNA 绑定（`LibVlcJna.kt`）与系统媒体控制 SMTC（[`docs/windows.md`](docs/windows.md)）；Spotify 以 Connect 遥控方式播放（`SpotifyConnectPlayer`）
- **存储与同步**：macOS 密钥存 Keychain、Windows 走 DPAPI 加密文件，本地原子写入 JSON 存储，通过 Google Drive `appDataFolder` 与 Android 互通同步

### 鸿蒙（`harmony/`）
- **界面与运行时**：Flutter for OpenHarmony（`3.41.10-ohos`，Dart `3.11.5`）、DevEco Studio API 26
- **原生模块**：ArkTS 编写的音频播放、`AVSession` 播控、后台任务与桌面卡片

</details>

## 构建指南

### Android（`:app`）

需要 JDK 17+（可使用 Android Studio 自带的 JBR）与 Android SDK API 37（`compileSdk`），并准备两项外部依赖：

1. **Apple MusicKit for Android**：从 Apple Developer 下载 `musickitauth-release-1.1.2.aar` 与 `mediaplayback-release-1.1.1.aar` 放入 `app/libs/`（详见 [`app/libs/README-apple-music.md`](app/libs/README-apple-music.md)）。
2. **Yoin Symbols**：将 [p2o51/yoin-symbols](https://github.com/p2o51/yoin-symbols) 克隆至同级目录（`../yoin-symbols`），或在构建时传入 `-PyoinSymbolsDir=<路径>`。

```bash
./gradlew assembleDebug   # 构建 debug APK
./gradlew test            # 运行单元测试（:app、:shared、:wear）
./gradlew ktlintCheck     # 代码格式检查
```

<details>
<summary><strong>iOS（<code>iosApp/</code>）与鸿蒙（<code>harmony/</code>）构建步骤</strong></summary>

- **iOS / iPadOS**：需要 Xcode 26+ 与 `xcodegen`。Xcode Scheme 的前置脚本会自动将 `:shared` 编译为 `YoinShared.xcframework`：
  ```bash
  cd iosApp && xcodegen generate && xcodebuild -project Yoin.xcodeproj -scheme Yoin build
  ```
- **鸿蒙**：需要 DevEco Studio 26.0.0+（API 26）与 Flutter for OpenHarmony，详见 [`harmony/README.md`](harmony/README.md)。

</details>

各音源与在线 AI 的配置步骤见[使用文档](https://yoin.gojyuplus.com/zh/docs.html)。PR 与发布流程见 [`CONTRIBUTING.md`](CONTRIBUTING.md) 与 [`docs/ci-cd.md`](docs/ci-cd.md)。

## 开源协议

[Apache-2.0](LICENSE)。第三方开源库声明见 [`NOTICE`](NOTICE)。

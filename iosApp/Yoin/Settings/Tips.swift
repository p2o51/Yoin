import Foundation
import UIKit

// Tips (Android ui/home/HomeBubbleSay.kt `HomeBubbleTip`, ui/tips/TipReadStore.kt): short lines about what
// the app hides, shown on Settings › About › Tips and brought up one at a time by Home's bubble. Pure and
// unit-tested (TipsTests).
//
// Copy rule (owner): none of it is written here. Every line below is Android's own string (strings.xml,
// values and values-zh-rCN), except `downloads`, whose iOS wording Argon wrote (.argon/ios-tips), because
// downloads are managed elsewhere here (the Subsonic account's page, not Settings › Storage). iOS ships English
// only for now: `title` / `text` are what shows; the Chinese sits beside it for the String Catalog work.

/// One tip. [id] is Android's enum name (the read store's key); [updated] is the day what it shows last
/// changed, "yyyy-MM-dd": a tip read before that day is unread again.
struct Tip: Identifiable, Hashable, Sendable {
    let id: String
    /// A YoinIcon name.
    let icon: String
    let updated: String
    let title: String
    var text: String
    let titleZhHans: String
    var textZhHans: String
    /// About keys of a hardware keyboard (YoinCommands): an iPad's and a Mac's only (Android's minSdk, by device).
    var keyboard = false
    /// The line on a device whose Home never lays out in two columns (an iPhone), when it differs: [text] /
    /// [textZhHans] without what only two columns do (owner default 2026-11-26, parity p4 B3).
    var oneColumnText: String? = nil
    var oneColumnTextZhHans: String? = nil

    /// What shows: the Chinese when the app runs in Chinese (its UI language, not just the region).
    var shownTitle: String { Tips.showsChinese ? titleZhHans : title }
    var shownText: String { Tips.showsChinese ? textZhHans : text }
}

enum Tips {
    /// The tips, in the order the bubble goes through them. Left out (iOS has no such thing): Android's
    /// ScrollEdge ("Settings › Motion › Scroll edge", the top wave line), ScreenCorners (the system draws
    /// them) and SettingsRegrouped (iOS never shipped the old Settings). Not yet, each waits for its feature:
    /// AiServices (the AI services page) and Labs' 11-12 day (Gemini Nano diagnostics, which iOS has no
    /// counterpart for).
    /// The tips this device shows: all but the keyboard's on an iPhone, which has no menu of shortcuts to
    /// list (UIKit's main menu is the iPad's and the Mac's; the iPad app on a Mac is an iPad here), and on an
    /// iPhone the one-column lines.
    static let all: [Tip] = available(catalog, keyboard: largeScreen, twoColumn: largeScreen)

    /// An iPad or a Mac: a keyboard's shortcut menu, and a Home that lays out in two columns when its window is
    /// wide enough (the shared `homeTwoColumn` tier, ≥ 840 × 480). An iPhone's never is: on its side it is
    /// under 480 tall.
    static let largeScreen: Bool = MainActor.assumeIsolated { UIDevice.current.userInterfaceIdiom != .phone }

    /// [tips] on a device with a keyboard's shortcut menu ([keyboard]) or without, and whose Home can lay out in
    /// two columns ([twoColumn]) or never does (the tips' one-column lines). Pure (TipsTests).
    static func available(_ tips: [Tip], keyboard: Bool, twoColumn: Bool) -> [Tip] {
        let kept = keyboard ? tips : tips.filter { !$0.keyboard }
        guard !twoColumn else { return kept }
        return kept.map { tip in
            var t = tip
            if let line = tip.oneColumnText { t.text = line }
            if let line = tip.oneColumnTextZhHans { t.textZhHans = line }
            return t
        }
    }

    /// Every tip, in the order the bubble goes through them.
    static let catalog: [Tip] = [
        // The Library redo and Magic sharing (Android #448, copy finalized in bd3287c0b): each acts its steps out
        // with a caption per step (MagicSharingDemo.steps, LibraryCollectionDemo.steps).
        Tip(id: "MagicSharing", icon: "share", updated: "2026-12-03",
            title: "Magic sharing",
            text: "Hold Share to send a link for your friend's music app — and open links they send you right in Yoin",
            titleZhHans: "魔法分享",
            textZhHans: "长按「分享」，发给朋友他们常用应用的链接；朋友发来的链接也能直接回 Yoin 打开"),
        Tip(id: "LibraryCollection", icon: "library", updated: "2026-12-03",
            title: "One Library",
            text: "Playlists, artists, and albums live in one grid — filter with chips or switch to a list from the sort row",
            titleZhHans: "资料库合为一处",
            textZhHans: "播放列表、艺术家和专辑排在同一个网格里，点标签筛选，在排序栏右侧随时切回列表"),
        Tip(id: "SearchByLink", icon: "search", updated: "2026-11-29",
            title: "Search by link",
            text: "Paste a music link into search and press enter to turn it into the song and artist",
            titleZhHans: "粘贴链接直接搜",
            textZhHans: "在搜索框粘贴音乐链接按回车，会自动换成歌名和艺人来搜"),
        Tip(id: "OpenInYoin", icon: "link", updated: "2026-11-29",
            title: "Open in Yoin",
            text: "Share a link from another music app or copy it to open or search it in Yoin",
            titleZhHans: "在 Yoin 中打开",
            textZhHans: "从其他音乐应用分享链接，或复制链接回 Yoin，可直接打开或搜索"),
        // Album links (Android AlbumLinks, PR #389; iOS #404: AlbumLink.swift's ▾ 链接到…). Android's lines as given.
        Tip(id: "AlbumLinks", icon: "link", updated: "2026-11-29",
            title: "Link duplicate albums",
            text: "Use Link to… in the album menu to share notes and ratings across releases of the same album",
            titleZhHans: "链接同名专辑",
            textZhHans: "在专辑菜单里点「链接到…」，把不同版本的同一张专辑连起来共享笔记与评分"),
        Tip(id: "ShareCards", icon: "share", updated: "2026-11-29",
            title: "Share as cards",
            text: "Share lyrics, About, or notes with multiple layouts and color themes",
            titleZhHans: "把歌词、关于和笔记做成图片",
            textZhHans: "从歌词、关于或笔记发起分享，可切换多种版式与配色导出图片"),
        Tip(id: "LongPressNote", icon: "edit_note", updated: "2026-11-29",
            title: "Edit a song note",
            text: "Long-press a note in Now Playing to edit it, align its timestamp, or share it",
            titleZhHans: "长按笔记编辑",
            textZhHans: "在正在播放的笔记页长按一条笔记，可直接编辑、对齐当前时间或分享"),
        Tip(id: "AlbumArtistLink", icon: "artist", updated: "2026-11-29",
            title: "Jump to an artist",
            text: "Tap the artist name on an album page to open their page",
            titleZhHans: "轻点艺人名直达主页",
            textZhHans: "在专辑页封面下方轻点艺人名，可直接进入艺人主页"),
        Tip(id: "SingMode", icon: "mic", updated: "2026-11-29",
            title: "Sing mode",
            text: "Tap the microphone in lyrics to turn down vocals and sing along",
            titleZhHans: "唱歌模式",
            textZhHans: "在正在播放的歌词栏点麦克风，可调低人声跟着唱"),
        Tip(id: "AlbumAbout", icon: "sparkle", updated: "2026-11-29",
            title: "Album About",
            text: "Read production credits and background notes in the album Scrapbook, or ask follow-up questions",
            titleZhHans: "专辑「关于」",
            textZhHans: "在专辑剪贴簿查看制作署名与背景介绍，也可以就这张专辑继续提问"),
        Tip(id: "LibraryKindFilter", icon: "album", updated: "2026-11-29",
            title: "Filter by release type",
            text: "Filter your Library by Albums, Singles & EPs, or Compilations",
            titleZhHans: "按类型筛选专辑",
            textZhHans: "在资料库专辑页顶部，可按专辑、单曲与 EP 或合辑筛选"),
        // Clearing a rating (Android ClearRating, PR #395; RatingClear.swift): hold the Now Playing rating bar and
        // drop it on the clear button the heart turns into. Rebecca's final lines.
        Tip(id: "ClearRating", icon: "delete", updated: "2026-11-29",
            title: "Clear a rating",
            text: "Hold the rating bar and drag onto the clear button below to remove it",
            titleZhHans: "清除评分",
            textZhHans: "按住评分条，拖到下方清除图标上，松手即可清除评分"),
        // Apple Music song names (Settings › Apple Music account › Song names).
        Tip(id: "AppleMusicSongNames", icon: "translate", updated: "2026-11-23",
            title: "Apple Music song names",
            text: "In your Apple Music account settings, show each song in its original language or pick another storefront region",
            titleZhHans: "Apple Music 歌曲名",
            textZhHans: "在 Apple Music 账号设置里，可按歌曲原地区显示原名，或切换其他商店地区"),
        Tip(id: "NoteMentions", icon: "at", updated: "2026-11-23",
            title: "Mention in notes",
            text: "Type @ in a note or review to mention a song, album, or artist",
            titleZhHans: "在笔记里 @ 提及",
            textZhHans: "写笔记或乐评时输入 @，提及歌曲、专辑或艺术家"),
        // Album notes (Android AlbumStickies, notes phase 1b): a tap on the scrapbook's bare paper writes a
        // sticky; Android's lines.
        Tip(id: "AlbumStickies", icon: "note", updated: "2026-11-23",
            title: "Album notes",
            text: "Tap an empty spot in an album's Scrapbook to stick notes onto the whole album",
            titleZhHans: "专辑笔记",
            textZhHans: "轻点专辑剪贴簿的空白处，可以给整张专辑贴上多张笔记"),
        Tip(id: "MentionedIn", icon: "link", updated: "2026-11-23",
            title: "Mentioned in",
            text: "Scroll to the bottom of an album's Scrapbook to see every note and review that mentions it",
            titleZhHans: "被提及",
            textZhHans: "翻到专辑剪贴簿最下方，可以看到哪些笔记和乐评提到过它"),
        Tip(id: "MemorySearch", icon: "search", updated: "2026-11-20",
            title: "Search your Memories",
            text: "Library search finds your notes and Memories too",
            titleZhHans: "搜索 Memories",
            textZhHans: "在资料库搜索，也能找到你的笔记和 Memories"),
        // iCloud (CloudKit) sync location (Settings › Cloud sync › Sync location, Apple platforms only).
        Tip(id: "ICloudSync", icon: "cloud", updated: "2026-11-23",
            title: "iCloud sync",
            text: "Choose iCloud under Sync location in Settings › Cloud sync to sync across your Apple devices",
            titleZhHans: "iCloud 云同步",
            textZhHans: "在设置 › 云同步的同步位置里，可以切换用 iCloud 在 Apple 设备间同步"),
        // Keyboard shortcuts (Android KeyboardShortcuts, first in its list): the iPad's and the Mac's wired keys
        // in YoinCommands (Space, ←/→ seek ±5s, ⌘←/⌘→ skip, ⌘R repeat, ⌥⌘U queue, ⌥⌘F focus cover, ⌘L lyrics,
        // ⌘⇧P Now Playing, ⌘F search, Esc / ⌘[ back). iPad round 2 (2026-11-27): ⌘F became Search (the demo's
        // keycap with it), cover focus ⌥⌘F; Gemini's lines (.argon/ipad-round2-keyboard-tip).
        Tip(id: "KeyboardShortcuts", icon: "keyboard", updated: "2026-11-27",
            title: "Keyboard shortcuts",
            text: "Use Space to play or pause, ←/→ to skip 5s, ⌘←/⌘→ to change tracks, ⌘R for repeat, ⌥⌘U for queue, ⌥⌘F for cover focus, ⌘L for lyrics, ⌘⇧P for Now Playing, ⌘F to search, and Esc or ⌘[ to go back; hold ⌘ on iPad or check Controls and Go in the menu bar on Mac",
            titleZhHans: "键盘快捷键",
            textZhHans: "用空格播放或暂停、←/→ 快退快进 5 秒、⌘←/⌘→ 切歌、⌘R 切循环、⌥⌘U 开队列、⌥⌘F 专注封面、⌘L 切歌词、⌘⇧P 开正在播放、⌘F 搜索、Esc 或 ⌘[ 返回；iPad 上按住 ⌘ 或在 Mac 菜单栏「控制」与「前往」查看全部快捷键",
            keyboard: true),
        // Library's pull to refresh (Android LibraryRefresh; LibraryView `.refreshable`); Android's line, which Gemini
        // kept for iOS (.argon/ios-tips-1115).
        Tip(id: "LibraryRefresh", icon: "refresh", updated: "2026-11-15",
            title: "Refresh Library",
            text: "Pull down at the top of Library to refresh the current view",
            titleZhHans: "刷新资料库",
            textZhHans: "在资料库顶部往下拉，刷新正在看的内容"),
        // All Memories (Home grid + page, Android #186 / #178 / #202): keep English "Memories" in Chinese copy.
        Tip(id: "MemoryLedger", icon: "edit_note", updated: "2026-11-12",
            title: "All Memories",
            text: "Tap All Memories on Home, tap a square on the grid to see just that time, and scroll down as the squares fly into a pixel bar at the top; switch between Timeline, Cards, and a sortable List below on the right, with Timeline and Cards in 2–3 columns on large screens",
            titleZhHans: "全部 Memories",
            textZhHans: "点首页的「全部 Memories」，在日历格点一格只看那段时间，往下滚格子会飞到顶栏拼成像素条；下方右侧可切换时间线、卡片或可排序的列表，大屏上时间线和卡片排成 2–3 列"),
        // Online AI (Settings › Smart assist › Online AI; Android's line since Smart assist, 2026-12-02).
        Tip(id: "AiServices", icon: "sparkle", updated: "2026-11-18",
            title: "Online AI",
            text: "Choose Gemini, DeepSeek, Qwen, or a Custom service in Settings › Smart assist › Online AI, switch between Good and Best, or tap Try a song to test it out",
            titleZhHans: "在线 AI",
            textZhHans: "在设置 › 智慧辅助 › 在线 AI 中选择 Gemini、DeepSeek、千问或自定义服务，切换「好」与「最佳」档位，或点「拿一首歌试试」当场测试"),
        // Cloud sync (Settings > Cloud sync, Google Drive).
        Tip(id: "CloudSync", icon: "cloud", updated: "2026-11-18",
            title: "Cloud sync",
            text: "Turn on Cloud sync in Settings to back up and sync your notes, ratings, and lyric translations across devices via Google Drive",
            titleZhHans: "云同步",
            textZhHans: "在设置 › 云同步开启 Google 云端硬盘同步，把笔记、评分和译文同步到其他设备"),
        // Home's Spotify pill (HomeSpotifyElsewhere.swift; Android PR #197, owner 2026-11-10); Argon's wording.
        // No swap symbol in YoinSymbols yet: the music note.
        Tip(id: "SpotifyElsewhere", icon: "music_note", updated: "2026-11-10",
            title: "Switch to Spotify",
            text: "While in another account, if Spotify is playing or paused on a song, tap the pill at the top of Home to switch to that Spotify account",
            titleZhHans: "切换到 Spotify",
            textZhHans: "在其他账号下，已登录的 Spotify 有歌正在播放或暂停时，点首页顶部的胶囊即可切换至该 Spotify 账号"),
        // Handoff of the playing song (App/PlayingHandoff.swift; Android's ContinueOn).
        Tip(id: "ContinueOn", icon: "devices", updated: "2026-11-13",
            title: "Continue on another device",
            text: "With Handoff on for the same Apple ID, tap Yoin at the bottom of the App Switcher on iPhone or in the Dock on iPad and Mac to pick up where your other device left off",
            titleZhHans: "在另一台设备上接着听",
            textZhHans: "登录同一 Apple ID 并开启「接力」后，在 iPhone 的 App 切换器底部或 iPad、Mac 的程序坞点 Yoin，从另一台设备放到的位置接着播"),
        // Lyric Cards with Apple Intelligence (Android #180; v4 tap-to-play).
        Tip(id: "LyricHighlight", icon: "lyrics", updated: "2026-11-24",
            title: "Lyric Cards",
            text: "On devices with Apple Intelligence, tap a lyric card on Home to play, or swipe for more; lines shared or saved in Lyrics also show up",
            titleZhHans: "歌词卡片",
            textZhHans: "支持 Apple 智能的设备上，轻点首页歌词卡片即可播放，左右滑动翻看；歌词里分享或保存的句子也会加入"),
        // The Memories deck deals every account's memories (Android #178); keep English "Memories".
        Tip(id: "MemoriesAllAccounts", icon: "edit_note", updated: "2026-11-13",
            title: "Memories across accounts",
            text: "Memories includes all your accounts, and switches to that account first when you play or go to the album",
            titleZhHans: "各账号的 Memories",
            textZhHans: "Memories 会显示你所有账号的记录，播放或去专辑时会先切到对应的账号"),
        // Yoin's Devices sheet for a Spotify song (Android SpotifySpeakers, #176; iOS SpotifyDevicesSheet /
        // SpotifyDeviceMemory). Gemini's iOS line (.argon/ios-tips-1115, 2026-11-15): Android's said More devices
        // switches to Sonos, which on iOS opens the Spotify app.
        Tip(id: "SpotifySpeakers", icon: "speaker", updated: "2026-11-15",
            title: "Spotify speakers",
            text: "In Now Playing > Devices, switch Spotify to a speaker and keep controlling it in Yoin; tap refresh to update, and recently used speakers stay in the list",
            titleZhHans: "Spotify 音箱",
            textZhHans: "正在播放 > 设备里把 Spotify 切到音箱上，继续在 Yoin 里控制；点刷新可更新，最近用过的音箱会留在列表里"),
        // Experimental features (Settings IA v4; since 2026-12-02 spread over Settings › Smart assist's pages, the path
        // as Android's line has it).
        Tip(id: "Labs", icon: "sparkle", updated: "2026-11-24",
            title: "Experimental features",
            text: "Experimental features are now in Settings › Smart assist, including Apple Intelligence and Lyric Cards",
            titleZhHans: "实验功能",
            textZhHans: "实验功能现在收进了 设置 › 智慧辅助，包括 Apple 智能与歌词卡片"),
        // Volume leveling (Android #139); Argon's iOS wording (the Subsonic account's page).
        Tip(id: "VolumeLeveling", icon: "equalizer", updated: "2026-11-10",
            title: "Volume leveling",
            text: "In Settings › your Subsonic account › Volume leveling, turn on ReplayGain by track or by album to keep volume consistent",
            titleZhHans: "音量平衡",
            textZhHans: "设置 › 点开 Subsonic 账号 › 音量平衡，可按曲目或按专辑开启 ReplayGain，让歌曲音量一致"),
        // Home screen widgets (Widgets/, parity A-F10); Argon's wording (.argon/ios-widgets-tip), the widget
        // names as the gallery shows them; the Chinese in Apple's terms, 主屏幕 and 小组件 (Carbon,
        // .argon/ios-widgets-tip-apple, 2026-11-13; a wording change, so the day stays).
        Tip(id: "HomeScreenWidgets", icon: "library", updated: "2026-11-07",
            title: "Add Home Screen widgets",
            text: "Long-press an empty area on the Home Screen and tap Edit to add the Play and Memory widgets",
            titleZhHans: "添加主屏幕小组件",
            textZhHans: "长按主屏幕空白处，轻点左上角「编辑」，添加「播放」和「Memories」小组件"),
        // Android #162 (owner's wording, 2026-11-06). No person symbol in YoinSymbols yet: the artist one.
        Tip(id: "AccountQuickSwitch", icon: "artist", updated: "2026-11-06",
            title: "Switch accounts",
            text: "Long-press the avatar and slide to switch accounts",
            titleZhHans: "切换账号",
            textZhHans: "长按头像并滑动以切换账号"),
        Tip(id: "MiniPlayerMenu", icon: "play_filled", updated: "2026-11-04",
            title: "Mini player options",
            text: "Long-press the mini player in the bar to open Song options",
            titleZhHans: "迷你播放器菜单",
            textZhHans: "长按底栏的迷你播放器，直接打开当前歌曲菜单"),
        Tip(id: "FocusCover", icon: "unfold_more", updated: "2026-11-03",
            title: "Tap cover to Focus",
            text: "Tap the cover in Now Playing to enter Focus, and tap again to return",
            titleZhHans: "轻点封面聚焦",
            textZhHans: "正在播放里轻点封面进入聚焦，再点一下回到原样"),
        // Carbon's iOS line (.argon/ios-download-live-activity/brief.md).
        Tip(id: "Downloads", icon: "download", updated: "2026-11-15",
            title: "Offline downloads",
            text: "On Subsonic accounts, download from song, album, or playlist menus; see progress on the Lock Screen and in the Dynamic Island, and manage in Settings › Subsonic account › Downloads",
            titleZhHans: "离线下载",
            textZhHans: "Subsonic 账号下，在歌曲、专辑或歌单菜单里点「下载」，锁定屏幕和灵动岛会显示进度，管理在设置 › Subsonic 账号 › 下载"),
        // Home edit v2 and two columns (Android #292, updated 2026-11-23; iOS parity p4 B1 / B2): Android's lines.
        // An iPhone never lays Home out in two columns, so it gets them without the large screens' clause, and
        // its demo leaves out the drop beside (EditHomeDemo).
        Tip(id: "EditHome", icon: "drag_handle", updated: "2026-11-23",
            title: "Rearrange Home",
            text: "While editing Home, pinch to collapse into a list, long-press to drag, or drop beside a section on large screens.",
            titleZhHans: "重新排版首页",
            textZhHans: "编辑首页时双指捏合收成列表，长按直接拖动排序，大屏上拖到旁边即可并排",
            oneColumnText: "While editing Home, pinch to collapse into a list or long-press to drag.",
            oneColumnTextZhHans: "编辑首页时双指捏合收成列表，长按直接拖动排序"),
        Tip(id: "PullForMemories", icon: "chevron_down", updated: "2026-10-17",
            title: "Memories",
            text: "Pull down on Home to open Memories",
            titleZhHans: "Memories",
            textZhHans: "首页往下拉，打开 Memories"),
        Tip(id: "CoverMenu", icon: "album", updated: "2026-11-04",
            title: "Song options",
            text: "Long-press the cover in Now Playing for Song options and quick actions",
            titleZhHans: "歌曲菜单",
            textZhHans: "正在播放里长按封面，打开歌曲菜单与快捷操作"),
        // Android moved it to 11-07 when Library's song rows got the sheet (c1c717d25, 803294971), and to 12-03
        // when the sheet got its notes & rating row (#450, shown on the demo sheet). iOS's Library and search rows
        // already open it on a long-press (LibraryView, SearchView `.trackRow`), and its pages leave search first
        // (TrackMenuSheet.leaveOverlays). Android's line as given.
        Tip(id: "SongMenu", icon: "queue", updated: "2026-12-03",
            title: "Song quick actions",
            text: "Long-press a song in an album, playlist, or Library to play next, queue, favorite, or share",
            titleZhHans: "长按歌曲操作",
            textZhHans: "长按专辑、歌单或资料库里的歌，下一首播放、加入队列、收藏或分享"),
        Tip(id: "PlayModes", icon: "shuffle", updated: "2026-10-21",
            title: "Shuffle and repeat",
            text: "Tap to switch shuffle and repeat; long-press to split them and toggle repeat off",
            titleZhHans: "随机与循环",
            textZhHans: "点按切换随机与循环；长按拆成两个按钮，单独开关循环"),
        Tip(id: "NoteMoments", icon: "edit_note", updated: "2026-10-17",
            title: "Notes pin the second",
            text: "Notes written in Now Playing stay pinned to that exact second",
            titleZhHans: "笔记记住那一秒",
            textZhHans: "在正在播放写的笔记，会钉在那一秒"),
        Tip(id: "LibrarySearch", icon: "search", updated: "2026-10-17",
            title: "Quick search",
            text: "Long-press Library in the bar to search right away",
            titleZhHans: "快速搜索",
            textZhHans: "长按底栏的资料库，直接搜索"),
        Tip(id: "KeepScreenOn", icon: "light_mode", updated: "2026-10-17",
            title: "Keep screen on",
            text: "Keep screen on is in the cover's long-press menu",
            titleZhHans: "屏幕常亮",
            textZhHans: "屏幕常亮在封面的长按菜单里"),
        Tip(id: "Name", icon: "sparkle", updated: "2026-10-17",
            title: "Behind the name",
            text: "Yoin comes from the Japanese word \"余韻\" — a lingering resonance",
            titleZhHans: "名字的由来",
            textZhHans: "Yoin 的名字来自日语「余韻」：余音不散"),
    ]

    static func tip(_ id: String) -> Tip? { all.first { $0.id == id } }

    /// Android `tip_updated`: "Updated Nov 4, 2026" (zh-Hans "更新于 %1$s").
    static func updatedLine(_ tip: Tip) -> String {
        String(localized: "Updated \(dayText(tip.updated))")
    }

    /// The app shows its Chinese strings (the localization iOS picked for it).
    static var showsChinese: Bool { Bundle.main.preferredLocalizations.first?.hasPrefix("zh") == true }

    /// "yyyy-MM-dd" as "Nov 4, 2026" (the day, not an instant: no time zone moves it).
    static func dayText(_ day: String, locale: Locale = .current) -> String {
        let parts = day.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3, (1...12).contains(parts[1]) else { return day }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        guard let date = calendar.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2])) else { return day }
        // The reader's own date order and month names ("Nov 4, 2026", "2026年11月4日").
        var style = Date.FormatStyle(date: .abbreviated, time: .omitted, locale: locale, calendar: calendar)
        style.timeZone = calendar.timeZone
        return date.formatted(style)
    }

    /// Settings' Tips row: Android `settings_tips_read_count` / `settings_tips_all_read`.
    static func readSummary(read: Int, total: Int) -> String {
        read >= total ? String(localized: "All read") : String(localized: "\(read) of \(total) read")
    }

    /// Root Settings' Help and feedback row: Android `settings_help_tips_read_count` / `settings_help_tips_all_read`.
    static func helpSummary(read: Int, total: Int) -> String {
        read >= total ? String(localized: "All tips read") : String(localized: "\(read) of \(total) tips read")
    }

    /// The tips still unread, in the bubble's order.
    static func unread(_ read: Set<String>, in tips: [Tip] = all) -> [Tip] {
        tips.filter { !read.contains($0.id) }
    }

    /// After [current] is read, the next unread tip after it (wrapping); nil once every other tip is read
    /// (Android `nextUnreadTip`): the tip page's Next goes there, and reads Done when there is none.
    static func nextUnread(after current: String, read: Set<String>, in tips: [Tip] = all) -> Tip? {
        guard let start = tips.firstIndex(where: { $0.id == current }) else { return unread(read, in: tips).first }
        return (1..<tips.count).lazy.map { tips[(start + $0) % tips.count] }.first { !read.contains($0.id) }
    }

    /// The tip page's place in the list: Android `tip_position`, "3 / 19".
    static func positionLine(index: Int, total: Int) -> String {
        String(localized: "\(index + 1) / \(total)")
    }

    // MARK: Read store encoding

    /// A read tip is kept as "Id@2026-11-04": its id and the `updated` day the user read. A tip updated
    /// since counts as unread again; one renamed or removed simply drops out (TipReadStore.kt).
    static func encodeRead(_ read: Set<String>, in tips: [Tip] = all) -> [String] {
        tips.filter { read.contains($0.id) }.map { "\($0.id)@\($0.updated)" }
    }

    static func decodeRead(_ saved: [String], in tips: [Tip] = all) -> Set<String> {
        let saved = Set(saved)
        return Set(tips.filter { saved.contains("\($0.id)@\($0.updated)") }.map(\.id))
    }
}

/// Which tips the user has marked read: Home's bubble only brings up the unread ones, and goes quiet once
/// all are read. Kept on this device (UserDefaults), beside the bubble's other memory.
@MainActor
@Observable
final class TipReadStore {
    static let shared = TipReadStore(defaults: .standard)

    private static let key = "tipRead"
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private let tips: [Tip]
    /// Ids of the tips read at their current `updated` day.
    private(set) var read: Set<String>

    init(defaults: UserDefaults, tips: [Tip] = Tips.all) {
        self.defaults = defaults
        self.tips = tips
        read = Tips.decodeRead(defaults.stringArray(forKey: Self.key) ?? [], in: tips)
    }

    func isRead(_ tip: Tip) -> Bool { read.contains(tip.id) }

    func setRead(_ tip: Tip, _ isRead: Bool) {
        if isRead { read.insert(tip.id) } else { read.remove(tip.id) }
        persist()
    }

    func setAllUnread() {
        read = []
        persist()
    }

    /// The tips still unread, in the bubble's order.
    var unread: [Tip] { Tips.unread(read, in: tips) }

    private func persist() {
        defaults.set(Tips.encodeRead(read, in: tips), forKey: Self.key)
    }
}

// MARK: - What the bubble says

/// What Home's bubble says (Android `BubbleSay`): a Memory, or a tip.
enum BubbleSay: Hashable, Sendable {
    /// Memories (a latest one, or kept notes only).
    case memory
    case tip(Tip)
}

enum BubbleSayPlan {
    /// What the idle bubble says on one of its turns (Android `idleBubbleSay`): Memories and tips take turns
    /// while there are memories to recall ([sayMemory]); with none, tips only. [tipTurn] steps through the
    /// [unread] tips in order, so every one comes round before one repeats. With every tip read it is
    /// memories only; with neither, nothing (nil).
    static func idle(hasMemory: Bool, sayMemory: Bool, tipTurn: Int, unread: [Tip]) -> BubbleSay? {
        if hasMemory && (sayMemory || unread.isEmpty) { return .memory }
        guard !unread.isEmpty else { return nil }
        let n = unread.count
        return .tip(unread[((tipTurn % n) + n) % n])
    }

    /// Whether turn number [turn] (0, 1, 2…) is Memories' (even turns), else a tip's.
    static func isMemoryTurn(_ turn: Int) -> Bool { turn % 2 == 0 }
}

import SwiftUI
import YoinShared

/*
 * Magic links & sharing (Android TipMagicSharingScene.kt, #438), both ways, on the app's own parts: an album page's
 * song sheet (TrackMenuBody), the Share elsewhere panel (ShareElsewherePanel over a made-up search: the song.link
 * banner, a tile per app), a tile's re-pick (ShareRepickContent), Settings › Smart assist › Magic links & sharing
 * (MagicLinksPageBody) and Open in Yoin's card. Nothing searches, shares, or reaches the listener's settings: the
 * answers are made up, the friends' apps the demo's own.
 */

/// 1. Hold a song → its sheet; hold Share → the panel rises.
/// 2. The panel: song.link's one link on top, the apps' tiles below.
/// 3. A tile's Share (that app's link to the share sheet).
/// 4. A tile's Search → its re-pick; another result goes on the tile.
/// 5. Settings: QQ Music and NetEase picked as the friends' apps; the panel again, those two first.
/// 6. A friend's link copied: the clipboard card over Library, Open in Yoin, the album's page.
struct MagicSharingDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var step = 0
    @State private var sheet = false
    @State private var panel = false
    @State private var repick: OpenInLink.Service?
    /// The service the re-pick sheet shows, kept while it goes down.
    @State private var repickShown: OpenInLink.Service = .spotify
    @State private var picks: [OpenInLink.Service: ShareCandidate] = [:]
    @State private var friends: [OpenInLink.Service] = []
    @State private var settings = false
    @State private var settingsScroll = ScrollPosition()
    @State private var incoming = false
    @State private var card = false
    @State private var opened = false

    /// The six steps' captions: Android's tip_magic_sharing_step_1…6 (values, values-zh-rCN).
    static let steps: [DemoStepLine] = [
        DemoStepLine(text: "Hold Share in a song's menu",
                     textZhHans: "在歌曲菜单里长按「分享」"),
        DemoStepLine(text: "One universal link on top, one tile per app below",
                     textZhHans: "上方是通用链接，下方按各平台分开展示"),
        DemoStepLine(text: "Tap Share on a tile to send that app's link",
                     textZhHans: "点卡片上的分享，直接发这个平台的链接"),
        DemoStepLine(text: "Tap Search to pick another match on that app",
                     textZhHans: "没配准时点搜索，手动换一个版本"),
        DemoStepLine(text: "Pin friends' apps in Smart assist › Magic links & sharing",
                     textZhHans: "在智慧辅助 › 魔法链接与魔法分享置顶朋友常用应用"),
        DemoStepLine(text: "Copy a friend's link to open it right in Yoin",
                     textZhHans: "复制朋友发来的链接，回 Yoin 直接打开"),
    ]

    /// The album row the demo holds (Salt and Glass on Paper Moons).
    static let sharedRow = 2
    private let album = TipDemo.albumPage
    private var state: ShareElsewhereState { MagicSharingSearch.state(friends: friends, picks: picks) }
    private var anySheet: Bool { sheet || panel || repick != nil }

    private func animate(_ change: () -> Void) { withAnimation(Yoin.spatial, change) }

    var body: some View {
        DemoSteps(step: step, lines: Self.steps, scheme: scheme) {
            DemoPhone(playing: playing, scheme: scheme, script: { finger in
                step = 0
                sheet = false
                panel = false
                repick = nil
                picks = [:]
                friends = []
                settings = false
                settingsScroll = ScrollPosition()
                incoming = false
                card = false
                opened = false
                try await DemoTiming.delay(700)
                // 1. Hold a song, then hold Share in its sheet.
                try await finger.moveTo("row\(Self.sharedRow)", fx: 0.45)
                try await finger.hold { animate { sheet = true } }
                try await DemoTiming.delay(900)
                try await finger.moveTo("trackMenuQuick.share")
                try await finger.hold { openPanel() }
                try await finger.lift()
                // 2. The panel: song.link on top, a tile per app.
                step = 1
                try await DemoTiming.delay(2_200)
                // 3. A tile's Share sends that app's own link.
                step = 2
                try await finger.moveTo("shareTile.AppleMusic", fx: 1, fy: 0,
                                        dx: -MagicSharingSearch.tileButtonCentre, dy: MagicSharingSearch.tileButtonCentre)
                try await DemoTiming.delay(250)
                try await finger.tap {}
                try await DemoTiming.delay(1_300)
                // 4. A tile's Search: its results, another one picked.
                step = 3
                try await finger.moveTo("shareTile.Spotify", fx: 1, fy: 0,
                                        dx: -(MagicSharingSearch.tileButtonCentre + MagicSharingSearch.tileButtonPitch),
                                        dy: MagicSharingSearch.tileButtonCentre)
                try await DemoTiming.delay(250)
                try await finger.tap { openRepick(.spotify) }
                try await DemoTiming.delay(1_200)
                try await finger.moveTo("repickRow1", fx: 0.85)
                try await DemoTiming.delay(250)
                try await finger.tap {
                    if let other = MagicSharingSearch.candidates(.spotify).dropFirst().first { pick(.spotify, other) }
                }
                try await finger.lift()
                try await DemoTiming.delay(1_700)
                // 5. Friends' apps in Settings, then the panel with them first.
                step = 4
                animate {
                    panel = false
                    settings = true
                }
                try await DemoTiming.delay(900)
                if let row = finger.targets.rect("friendApp-AppleMusic") {
                    withAnimation(DemoTiming.tween(900)) {
                        settingsScroll.scrollTo(y: max(0, row.minY - MagicSharingSearch.friendsGroupTop))
                    }
                }
                try await DemoTiming.delay(1_200)
                try await finger.moveTo("friendApp-QQMusic", fx: 0.85)
                try await DemoTiming.delay(200)
                try await finger.tap { toggleFriend(.qqMusic) }
                try await DemoTiming.delay(450)
                try await finger.moveTo("friendApp-NetEaseMusic", fx: 0.85)
                try await DemoTiming.delay(200)
                try await finger.tap { toggleFriend(.netEaseMusic) }
                try await finger.lift()
                try await DemoTiming.delay(1_000)
                animate {
                    settings = false
                    panel = true
                }
                try await DemoTiming.delay(2_200)
                // 6. A friend's link, copied: the card, then the album in Yoin.
                step = 5
                animate {
                    panel = false
                    incoming = true
                }
                try await DemoTiming.delay(700)
                animate { card = true }
                try await DemoTiming.delay(1_300)
                try await finger.moveTo("openInAccept")
                try await DemoTiming.delay(300)
                try await finger.tap { DemoOpenInScene.open(card: $card, opened: $opened) }
                try await finger.lift()
                try await DemoTiming.delay(2_600)
            }) {
                screen
            }
        }
    }

    private var screen: some View {
        GeometryReader { geo in
            ZStack(alignment: .bottom) {
                let lab = GlassLab.shared
                DemoAlbumPage(album: album) { _ in animate { sheet = true } }
                    .scaleEffect(anySheet ? 1 - lab.extra("sheetRecedeScale") : 1)
                    .blur(radius: anySheet ? lab.extra("sheetRecedeBlur") : 0)
                    .overlay {
                        Color.black.opacity(anySheet ? max(lab.extra("sheetRecedeDim"), DemoSheetMetrics.scrim) : 0)
                            .allowsHitTesting(false)
                    }
                if anySheet {
                    Color.clear
                        .contentShape(.rect)
                        .onTapGesture { dismissTop() }
                        .transition(.identity)
                }
                if sheet {
                    DemoSongSheet(track: PlaylistEntry(album: album, track: album.tracks[Self.sharedRow]), scheme: scheme,
                                  onShareHold: { openPanel() }, onDismiss: { animate { sheet = false } })
                        .transition(.move(edge: .bottom))
                        .zIndex(1)
                }
                if panel {
                    DemoSystemSheet(scheme: scheme, heightShare: MagicSharingSearch.panelHeight) {
                        ShareElsewherePanel(state: state, scheme: scheme, actions: ShareElsewhereActions(
                            onRepick: { openRepick($0) }))
                    }
                    .overlay {
                        // The re-pick sheet comes up over the panel, which dims under it.
                        Color.black.opacity(repick == nil ? 0 : DemoSheetMetrics.scrim * 2).allowsHitTesting(false)
                    }
                    .transition(.move(edge: .bottom))
                    .zIndex(2)
                }
                if repick != nil {
                    DemoSystemSheet(scheme: scheme, heightShare: MagicSharingSearch.repickHeight) {
                        ShareRepickContent(service: repickShown, state: state, scheme: scheme, onSearch: { _ in },
                                           onPick: { pick(repickShown, $0) }, onRetry: {})
                    }
                    .transition(.move(edge: .bottom))
                    .zIndex(3)
                }
                if settings {
                    SettingsPage(title: String(localized: "Magic links & sharing"), demoScheme: scheme) { app, row in
                        MagicLinksPageBody(app: app, row: row, clipboard: .constant(true),
                                           serviceEnabled: { _ in .constant(true) }, friends: friends,
                                           onToggleFriend: { toggleFriend($0) })
                    }
                    .scrollPosition($settingsScroll)
                    // Under the status bar's room, as the page scrolls in the app (its top edge blur is the app's).
                    .padding(.top, DemoPhoneMetrics.statusBar)
                    .background(scheme.surfaceContainer)
                    .transition(.offset(x: geo.size.width / 3).combined(with: .opacity))
                    .zIndex(4)
                }
                if incoming {
                    DemoOpenInScene(scheme: scheme, card: $card, opened: $opened)
                        .transition(.opacity)
                        .zIndex(5)
                }
            }
        }
    }

    private func openPanel() {
        animate {
            sheet = false
            panel = true
        }
    }

    private func openRepick(_ service: OpenInLink.Service) {
        repickShown = service
        animate { repick = service }
    }

    private func pick(_ service: OpenInLink.Service, _ candidate: ShareCandidate) {
        animate {
            picks[service] = candidate
            repick = nil
        }
    }

    private func toggleFriend(_ service: OpenInLink.Service) {
        withAnimation(Yoin.effects) {
            friends = friends.contains(service) ? friends.filter { $0 != service } : friends + [service]
        }
    }

    /// A tap above the sheets sends the top one down.
    private func dismissTop() {
        animate {
            if repick != nil { repick = nil } else if panel { panel = false } else { sheet = false }
        }
    }
}

/// What the panel found for the demo's song (Android DemoShareSearch: Salt and Glass, The Lanterns, on a Subsonic
/// server): every app answered, song.link's page ready. Candidates go through ShareElsewhereMatcher as real results
/// do, so the badges and order are the app's. Pure (TipDemoTests).
enum MagicSharingSearch {
    static let isrc = "QZDEM2400302"
    /// The panel's detent (the app's `.fraction(0.9)`) and the re-pick sheet's (`.medium`).
    static let panelHeight: CGFloat = 0.9
    static let repickHeight: CGFloat = 0.5
    /// A tile's Share button centre, in from its top-right corner both ways (inset + half a button), and the pitch to
    /// Search (ShareTile: 16 inset, 44 buttons 6 apart).
    static let tileButtonCentre: CGFloat = ShareTile.inset + ShareTile.button / 2
    static let tileButtonPitch: CGFloat = ShareTile.button + 6
    /// Where the friends' apps group comes to rest on the settings page, from its top (its title in view).
    static let friendsGroupTop: CGFloat = 150

    static var subject: ShareSubject {
        let album = TipDemo.albumPage
        let track = album.tracks[MagicSharingDemo.sharedRow]
        return ShareSubject(kind: .track, title: track.title, artist: album.artist, album: album.title,
                            durationSec: track.durationSec, isrc: isrc, coverUrl: URL(string: "tip:1"),
                            sourceName: "music.home")
    }

    private static func candidate(_ service: OpenInLink.Service, album: Int, isrc: String? = nil, plus: Int = 0,
                                  via: Bool = false) -> ShareCandidate {
        let s = subject
        return ShareCandidate(service: service, kind: .track, title: s.title, artist: s.artist,
                              url: "https://example.invalid/\(service.storageName)/\(album)", album: TipDemo.albums[album].title,
                              durationSec: (s.durationSec ?? 0) + plus, isrc: isrc, artworkUrl: "tip:\(album)",
                              viaAggregate: via)
    }

    /// Each app's answers, ranked.
    static func candidates(_ service: OpenInLink.Service) -> [ShareCandidate] {
        let found: [ShareCandidate] = switch service {
        case .appleMusic: [candidate(.appleMusic, album: 1, isrc: isrc)]
        case .spotify: [candidate(.spotify, album: 1, isrc: isrc), candidate(.spotify, album: 5, plus: 2)]
        case .qqMusic: [candidate(.qqMusic, album: 1), candidate(.qqMusic, album: 5)]
        case .netEaseMusic: [candidate(.netEaseMusic, album: 1)]
        case .deezer: [candidate(.deezer, album: 1, isrc: isrc)]
        case .tidal: [candidate(.tidal, album: 1, via: true)]
        case .amazonMusic: [candidate(.amazonMusic, album: 1, via: true)]
        default: []
        }
        return ShareElsewhereMatcher.rank(subject, found)
    }

    /// The panel with [friends] first, as the session builds it, showing [picks] where the listener re-picked.
    static func state(friends: [OpenInLink.Service], picks: [OpenInLink.Service: ShareCandidate] = [:]) -> ShareElsewhereState {
        let s = subject
        let services = ShareElsewhereServices.forSubject(s, enabled: Set(OpenInLink.Service.allCases), friends: friends)
        return ShareElsewhereState(
            subject: s,
            query: s.defaultQuery,
            slots: services.map { service in
                let found = candidates(service)
                return ServiceSlot(service: service, result: found.isEmpty
                    ? .searchOnWeb(ShareElsewhereServices.webSearchUrl(service, query: s.defaultQuery, storefront: "us"))
                    : .found(found))
            },
            aggregate: .ready(url: "https://song.link/demo", serviceCount: 14),
            picks: picks,
            friends: Set(friends),
            // The apps with no search of their own (song.link's link, or "Search on …"): last, as the session lays them.
            unsearchable: Set(services.filter { service in candidates(service).allSatisfy(\.viaAggregate) }))
    }
}

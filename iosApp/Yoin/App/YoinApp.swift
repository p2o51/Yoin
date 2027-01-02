import SwiftUI

@main
struct YoinApp: App {
    /// Background download events (Data/Cache/BackgroundTransfers.swift).
    @UIApplicationDelegateAdaptor(YoinAppDelegate.self) private var appDelegate

    init() {
        // Preload persisted cover colors off the main thread before Home lays out Frame 1 (YOI-74).
        CoverColorDiskStore.shared.startLoading()
        LaunchSplash.shared.beginIfEligible()
        YoinFont.selfCheck()
        PlayTrace.observeApp()
        // A widget's play / pause / next may wake Yoin in the background (no window): it reaches the player here.
        WidgetRequests.playback = { action in await AppModel.shared.performWidget(action) }
    }

    var body: some Scene {
        WindowGroup {
            RootBaselineStop { RootView().modifier(QAWindowFrame()) }
                // On a Mac the window stops at the smallest size the phone shell is laid out for.
                .background(WindowFloorInstaller())
        }
        .commands { YoinCommands(model: AppModel.shared) }
    }
}

struct RootView: View {
    // Created once. A `@State` initial value is re-evaluated every time
    // RootView is re-created, and each throwaway AppModel signed in and built
    // its own player (hundreds per launch).
    @State private var model = AppModel.shared
    /// Static window safe-area insets (keyboard ignored) passed to `LabRecedeModifier` via
    /// environment so `LabRecedeModifier.body` never touches `UIWindow.safeAreaInsets` directly —
    /// on iOS 26.5, reading `UIWindow.safeAreaInsets` inside a modifier wrapping `NavigationStack`
    /// creates a UIKit-Observation `AttributeGraph` cycle that stalls every push (YOI-224).
    @State private var windowSafeInsets = EdgeInsets()
    @Environment(\.horizontalSizeClass) private var hsc

    var body: some View {
        Group {
            if LaunchConfig.baseScreen == "type" {
                TypeSpecimenView()
            } else if LaunchConfig.baseScreen.hasPrefix("emblem-award") {
                EmblemAwardLab()
            } else if DoodleGallery.requested {
                DoodleGallery()
            } else if hsc == .regular {
                PadShell()
            } else {
                PhoneShell()
            }
        }
        .keepsShellEnvironment()
        // Covered by the landing: out of VoiceOver's reach until it hands off.
        .accessibilityHidden(model.landing != nil || model.friendsPrompt != nil)
        // Song sheet, Add to playlist, playlist dialogs, confirmations (Library/TrackMenuSheet.swift).
        .playlistActionsHost()
        .albumLinkHost()
        // Open in Yoin: the clipboard card over the bar, the share extension's hand-off, the clipboard check
        // on each return to the front (OpenIn/).
        .modifier(OpenInHost(model: model))
        .environment(model)
        .environment(\.glassFlavor, model.glassFlavor)
        .environment(\.windowSafeAreaInsets, windowSafeInsets)
        .background(WindowSafeInsetsObserver { insets in
            if insets != windowSafeInsets { windowSafeInsets = insets }
        })
        .tint(model.accent)
        // What a playlist with no artwork is drawn in (Theme/LetterCover.swift).
        .onChange(of: model.accent, initial: true) { _, accent in
            withAnimation(Yoin.effects) { LetterTheme.shared.set(seed: accent) }
        }
        // No .fontDesign here: on iOS 27 a design in the environment replaces a
        // custom font with the system face of that design, so every Google Sans
        // Flex text in the app drew in SF on the iPhone (the iOS 26 simulator
        // ignored it). Text without its own font (sheets, menus, fields) is
        // Google Sans Flex too.
        .font(.gsf(17))
        .onChange(of: hsc, initial: true) { _, new in model.isPad = new == .regular }
        // Cloud sync (Data/Sync): Google's sign-in redirect, and the start (no network unless sync is on).
        .onOpenURL { url in
            // A home screen widget's tap (Widgets/WidgetSnapshot.swift: WidgetLink).
            if let link = WidgetLink(url: url) { return model.handleWidget(link) }
            // The Spotify app hands back here after waking (App Remote's token).
            if SpotifyRemote.shared.handle(url) { return }
            // An audio file opened into Yoin (Files' Share › Yoin; Inbox phase 2): copied into the Inbox, plays at once.
            if url.isFileURL, InboxAudioFiles.format(name: url.lastPathComponent) != nil {
                Task { await InboxAudioFiles.shared.receive(url) }
                return
            }
            // A Spotoolfy export opened into Yoin: the welcome guide takes it (Android's share receiver).
            if url.isFileURL { SpotoolfyInbox.shared.receive(url, landingOpen: model.landing != nil); return }
            _ = CloudSync.handle(url: url)
        }
        // Handoff from another of the listener's Apple devices: the song it was playing (App/PlayingHandoff.swift).
        .onContinueUserActivity(HandoffPlaying.activityType) { activity in
            guard let h = HandoffPlaying(userInfo: activity.userInfo) else { return }
            Task { await model.continueHandoff(h) }
        }
        .task {
            let profiles = model.profiles
            CloudSync.shared.start { profiles.syncAccounts }
            // 转移 Memories: one that was cut off goes on; only with Yoin in front, as it asks the services.
            MemoryTransfers.shared.restoreInFront()
            // Playlist cloud backups follow their playlists on each return to the app (Data/Backup).
            PlaylistBackups.shared.start(library: model.store)
            // Home screen widgets: a new snapshot whenever what they show changes.
            WidgetPublisher.shared.start(model)
            // Handoff: the loaded song, offered to the listener's other Apple devices.
            PlayingHandoff.shared.start(model)
            // A playlist restore's Live Activity left under way by an earlier launch: nothing carries it on.
            RestoreLiveActivity.endLeftovers()
            // Offline downloads' Live Activity follows them from here (Data/Cache/DownloadLiveActivity.swift).
            DownloadLiveActivity.shared.start()
            // Animation QA (`-qaHitches`, `-qaCycle`): runs on both iPhone and iPad.
            QAProbe.start(model)
            #if DEBUG
            RestoreLiveActivity.startQADemo()
            DownloadLiveActivity.startQADemo()
            #endif
        }
        .preferredColorScheme(GlassLab.shared.colorScheme)
        .overlay {
            if GlassLab.shared.panelOpen {
                GlassLabPanel()
                    .environment(model)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(Yoin.spatial, value: GlassLab.shared.panelOpen)
        // The header avatar's hold: the other accounts, over everything but the landing (Home/AccountQuickSwitch.swift).
        .overlay { AccountFanLayer().environment(model).environment(\.glassFlavor, model.glassFlavor) }
        // The header avatar's short tap: the account card (Home/AccountSwitcherCard.swift).
        .overlay { AccountSwitcherLayer().environment(model).font(.gsf(17)) }
        // Library's floating button grown into its panel: adding to the Inbox, a new playlist (Library/AddPanel/).
        .overlay { AddPanelLayer().environment(model).font(.gsf(17)) }
        .background(GlassLabGestureInstaller())
        // Where a touch went down: the song sheet pops over from it on iPad (Theme/AnchoredPopover.swift).
        .background(LastTouchInstaller())
        .background(SlowMotionInstaller())
        .background(LyricsPrefetchHost(model: model))
        // The one-time 新功能 page after the update: above the shell, under the landing (Android FriendsAppsPromptHost).
        .modifier(FriendsAppsPromptHost(model: model))
        // The first-run landing / Welcome guide: above the shell (bar included), like Android's
        // LandingHost. Mounted and removed without a transition; it fades itself in and out.
        .overlay {
            if let landing = model.landing {
                LandingView(session: landing)
                    .id(landing.id)
                    .environment(model)
                    .environment(\.glassFlavor, model.glassFlavor)
                    .font(.gsf(17))
                    .transition(.identity)
            }
        }
        .background(LaunchSplashCoverObserver(model: model))
        // Cold-start splash hand-off (YOI-74): renders LaunchScreen.storyboard pixel-for-pixel on Frame 1,
        // holds until Home's feed is ready beneath, then flies the mark into Home's header.
        .overlay { LaunchSplashOverlay() }
        #if DEBUG
        .modifier(SpotoolfyRecapDemoHost())
        .environment(model)
        #if !targetEnvironment(simulator)
        .overlay(alignment: .top) {
            if LaunchConfig.silentAudio, UserDefaults.standard.string(forKey: "screen") == nil {
                Text("SILENT QA (-silentAudio)")
                    .font(.gsf(11, .bold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .background(.red.opacity(0.88), in: .capsule)
                    .padding(.top, 4)
                    .allowsHitTesting(false)
                    .accessibilityHidden(true)
            }
        }
        #endif
        #endif
    }
}

/// Isolates `LaunchSplash.onHomeCovered()` observation from `RootView.body` and short-circuits
/// once the cold-start splash has left `.waiting`, so Search or Now Playing open/close never
/// re-evaluates `RootView.body`.
private struct LaunchSplashCoverObserver: View {
    let model: AppModel

    var body: some View {
        if LaunchSplash.shared.coversHome {
            LaunchSplashCoverWatcher(model: model)
        }
    }
}

private struct LaunchSplashCoverWatcher: View {
    let model: AppModel

    private var homeCovered: Bool {
        model.landing != nil || model.friendsPrompt != nil || model.section != .home
            || !model.path.isEmpty || model.npExpanded || model.searchActive
    }

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .onChange(of: homeCovered, initial: true) { _, covered in
                if covered { LaunchSplash.shared.onHomeCovered() }
            }
    }
}

/// Lyrics ahead of Now Playing, open or closed (`np-gaps-1116 #3`, shell-scoped prefetch):
/// fetches the playing song's lyrics at once (and retries on play resume / backoff), plus the
/// next one or two songs' lyrics (Yoin queue or Spotify's `me/player/queue`), one after another after a 2 s
/// settle, with 15 s / 30 s retry backoff; a new song or queue re-plans and cancels what it no longer wants
/// (Android LyricsLoadCoordinator, YOI-48; rules in `LyricsPrefetch`).
private struct LyricsPrefetchHost: View {
    let model: AppModel

    private struct CurrentKey: Equatable {
        var trackKey: String?
        /// Lyrics are looked up by title and artist: again when the artist is known (`SongDetailsFill`).
        var hasArtist: Bool
        var hasApple: Bool
        var hasSpotify: Bool
        var hasServer: Bool
    }

    private var currentKey: CurrentKey {
        CurrentKey(
            trackKey: model.player.currentTrack.map(NowPlayingData.key),
            hasArtist: model.player.currentTrack.map { !$0.artist.isUnsaid } ?? false,
            hasApple: model.store.apple != nil,
            hasSpotify: model.store.spotify != nil,
            hasServer: model.session.client != nil || model.store.plex != nil
        )
    }

    var body: some View {
        Color.clear
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .task(id: currentKey) {
                guard let t = model.player.currentTrack else { return }
                #if DEBUG
                // `-lyricsCreditsDemo`: `prepare()` puts the demo lyrics in an empty slot; leave it empty.
                if UserDefaults.standard.bool(forKey: "lyricsCreditsDemo") { return }
                #endif
                await NowPlayingData.shared.prefetchWithRetry(
                    t, client: model.session.client, apple: model.store.apple, spotify: model.store.spotify
                )
            }
            .onChange(of: model.player.isPlaying) { _, playing in
                guard playing, let t = model.player.currentTrack else { return }
                #if DEBUG
                if UserDefaults.standard.bool(forKey: "lyricsCreditsDemo") { return }
                #endif
                Task {
                    await NowPlayingData.shared.retryPendingIfNeeded(
                        t, client: model.session.client, apple: model.store.apple, spotify: model.store.spotify
                    )
                }
            }
            .task(id: NowPlayingData.nextPrefetchKey(model)) {
                #if DEBUG
                if UserDefaults.standard.bool(forKey: "lyricsCreditsDemo") { return }
                #endif
                await NowPlayingData.shared.prefetchUpcoming(model: model)
            }
    }
}

/// Captures `UIWindow.safeAreaInsets` from UIKit lifecycle callbacks (`didMoveToWindow` /
/// `safeAreaInsetsDidChange`) — never inside a SwiftUI `View.body` and never affected by
/// software keyboard height — so `LabRecedeModifier` receives static hardware safe-area insets
/// via environment without creating an iOS 26.5 UIKit-Observation AttributeGraph cycle (YOI-224).
private struct WindowSafeInsetsObserver: UIViewRepresentable {
    var onChange: (EdgeInsets) -> Void

    func makeUIView(context: Context) -> ObserverView {
        let v = ObserverView()
        v.isUserInteractionEnabled = false
        v.onChange = onChange
        return v
    }

    func updateUIView(_ uiView: ObserverView, context: Context) {
        uiView.onChange = onChange
    }

    final class ObserverView: UIView {
        var onChange: ((EdgeInsets) -> Void)?
        private var last = EdgeInsets()

        override func didMoveToWindow() {
            super.didMoveToWindow()
            report()
        }

        override func safeAreaInsetsDidChange() {
            super.safeAreaInsetsDidChange()
            report()
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            report()
        }

        private func report() {
            guard let w = window else { return }
            let raw = w.safeAreaInsets
            let next = EdgeInsets(top: raw.top, leading: raw.left, bottom: raw.bottom, trailing: raw.right)
            guard next != last else { return }
            last = next
            DispatchQueue.main.async { [weak self] in
                self?.onChange?(next)
            }
        }
    }
}

/// `-animationSpeed` (debug): slows the window's layer tree too, so Core
/// Animation and the glass's own transitions run at the springs' speed.
private struct SlowMotionInstaller: UIViewRepresentable {
    func makeUIView(context: Context) -> UIView {
        let v = UIView()
        if LaunchConfig.animationSpeed != 1 {
            DispatchQueue.main.async { v.window?.layer.speed = Float(LaunchConfig.animationSpeed) }
        }
        return v
    }

    func updateUIView(_ uiView: UIView, context: Context) {}
}

/// QA stand-in for a narrow iPad window (Split View, Stage Manager), which the simulator can't be put into
/// from the command line: `-padWindowWidth 683 -padWindowClass regular` lays the app out in a window that
/// wide (leading edge, the rest of the screen dimmed) with that horizontal size class, so the same layout
/// code runs as in a real window that size. `-padWindowHeight 480` makes it that tall as well (top edge):
/// a short window, such as the Mac's smallest (WindowFloor). Debug builds only; nothing without the argument.
struct QAWindowFrame: ViewModifier {
    func body(content: Content) -> some View {
        #if DEBUG
        let d = UserDefaults.standard
        let width = d.double(forKey: "padWindowWidth")
        if width > 0 {
            let compact = d.string(forKey: "padWindowClass") == "compact"
            let height = d.double(forKey: "padWindowHeight")
            HStack(spacing: 0) {
                content
                    .environment(\.horizontalSizeClass, compact ? .compact : .regular)
                    .frame(width: width, height: height > 0 ? height : nil)
                    .clipShape(.rect(cornerRadius: 18, style: .continuous))
                    .frame(maxHeight: .infinity, alignment: .top)
                Color.black.opacity(0.85).frame(width: 10)
                Color.gray.opacity(0.35)
            }
            .background(Color.black.ignoresSafeArea())
        } else {
            content
        }
        #else
        content
        #endif
    }
}

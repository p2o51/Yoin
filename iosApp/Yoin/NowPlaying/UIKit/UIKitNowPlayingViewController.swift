import AVKit
import Observation
import SwiftUI
import UIKit
import YoinShared

/// Native UIKit Now Playing + Focus view controller (#yoin:#84).
///
/// Architecture ("UIKit skeleton + SwiftUI leaves"):
/// - UIKit owns all gesture arbitration (`UIGestureRecognizerDelegate`), interruptible spring physics
///   (`UIViewPropertyAnimator`), 120 Hz wavy progress (`CADisplayLink` → `CAShapeLayer`), cover/aurora
///   compositing, vertical rating bar, and left-aligned lyrics scroll + dynamic fade mask.
/// - SwiftUI leaves (`NowPlayingAboutView`, `NowPlayingNotePage`, `QueueSheet`, `SpotifyDevicesSheet`)
///   are hosted via `UIHostingController` so every existing Yoin feature works inside the experiment.
@MainActor
final class UIKitNowPlayingViewController: UIViewController, UIGestureRecognizerDelegate, UIScrollViewDelegate {
    private let model: AppModel
    private let isPanel: Bool
    private let onRequestDismiss: () -> Void
    private let onRequestExpandToFull: (() -> Void)?

    // MARK: - Views

    private let cardContainer = UIView()
    private let auroraView = UIKitAuroraBackdropView()
    private let contentRoot = UIView()

    // Top bar
    private let topBar = UIView()
    private let dismissButton = UIButton(type: .system)
    private let expandButton = UIButton(type: .system)
    private let eyebrowLabel = UILabel()
    private let albumTitleButton = UIButton(type: .system)
    private let topQueueButton = UIButton(type: .system)
    private let topWriteButton = UIButton(type: .system)
    private let topDevicesButton = UIButton(type: .system)

    // Cover + Rating
    private let coverShadowContainer = UIView()
    private let coverImageView = UIImageView()
    private let coverPlaceholderLayer = CAGradientLayer()
    private let ratingBar = UIKitRatingBarView()

    // Detail tabs + Horizontal Pager
    private let tabsContainer = UIView()
    private var tabButtons: [UIButton] = []
    private let pagerScrollView = UIScrollView()
    private let lyricsView = UIKitLyricsView()
    private var aboutHost: UIHostingController<AnyView>?
    private var noteHost: UIHostingController<AnyView>?

    // Transport (Yoin signature two-row controls; compact 1-row only on h < 480 && w >= 560)
    private let controlsContainer = UIView()
    private let playPauseButton = UIButton(type: .system)
    private let nextButton = UIButton(type: .system)
    private let prevButton = UIButton(type: .system)
    private let modeButton = UIButton(type: .system)
    private let scrubber = UIKitWavyScrubberView()

    // Bottom-left Hero (Artist + 2-line Title)
    private let heroContainer = UIView()
    private let artistLabel = UILabel()
    private let titleLabel = UILabel()

    // Bottom Pills (single-column rest mode)
    private let pillsContainer = UIView()
    private let queuePill = UIButton(type: .system)
    private let devicesPill = UIButton(type: .system)
    private let writePill = UIButton(type: .system)

    // Hidden AirPlay picker for native iOS audio routing (never Chromecast)
    private let airPlayContainer = AirPlayRouteContainerView(frame: CGRect(x: -100, y: -100, width: 44, height: 44))

    // MARK: - State

    private var isFocus = false
    private var isMountedState = true
    private var activeTab = 0
    private var idleState = UIKitFocusIdleState()
    nonisolated(unsafe) private var idleTimer: Timer?
    private var noteSort: NotesStore.SortMode = .timeline
    private var lastLoadedCoverKey: String?
    private var lastPreparedTrackKey: String?
    private var currentScheme: CoverScheme?
    private var currentDark = true
    private var hasRenderableLyrics = false
    private var hasSyncedLyrics = false
    private var loadedLyrics: NowPlayingData.LoadedLyrics?

    private var isObserving = false
    nonisolated(unsafe) private var positionLink: CADisplayLink?
    private var focusAnimator: UIViewPropertyAnimator?
    private var dismissAnimator: UIViewPropertyAnimator?
    private var isDismissDragging = false
    private var lastDismissTranslation: CGFloat = 0

    private lazy var dismissPanGesture: UIPanGestureRecognizer = {
        let g = UIPanGestureRecognizer(target: self, action: #selector(handleDismissPan(_:)))
        g.delegate = self
        g.maximumNumberOfTouches = 1
        return g
    }()

    private lazy var coverTapGesture: UITapGestureRecognizer = {
        let g = UITapGestureRecognizer(target: self, action: #selector(handleCoverTap))
        g.delegate = self
        return g
    }()

    /// Captures the first tap while Focus is idle so controls wake without exiting Focus or hitting buttons.
    private lazy var focusWakeTapGesture: UITapGestureRecognizer = {
        let g = UITapGestureRecognizer(target: self, action: #selector(handleFocusWakeTap))
        g.delegate = self
        g.cancelsTouchesInView = true
        return g
    }()

    private let tapImpact = UIImpactFeedbackGenerator(style: .light)

    // MARK: - Init

    init(
        model: AppModel,
        isPanel: Bool = false,
        onRequestDismiss: @escaping () -> Void,
        onRequestExpandToFull: (() -> Void)? = nil
    ) {
        self.model = model
        self.isPanel = isPanel
        self.onRequestDismiss = onRequestDismiss
        self.onRequestExpandToFull = onRequestExpandToFull
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    deinit {
        idleTimer?.invalidate()
        positionLink?.invalidate()
    }

    /// Called by `UIKitNowPlayingHost` when the resident overlay mounts or unmounts.
    /// Keeps CPU and timers at zero while hidden, and snaps presentation cleanly on frame 1 when opened.
    func setMounted(_ mounted: Bool) {
        guard mounted != isMountedState else {
            if mounted { syncPresentationTransform() }
            return
        }
        isMountedState = mounted
        if mounted {
            if isViewLoaded {
                startObserving()
                startPositionLink()
                refreshAll(animated: false)
                syncPresentationTransform()
                rescheduleIdleTimer()
            }
        } else {
            isObserving = false
            stopPositionLink()
            idleTimer?.invalidate()
            idleTimer = nil
            focusAnimator?.stopAnimation(true)
            focusAnimator = nil
            dismissAnimator?.stopAnimation(true)
            dismissAnimator = nil
            isDismissDragging = false
            if isFocus && !UIKitNowPlayingLab.launchFocus {
                isFocus = false
                idleState.update(isFocus: false, hasSyncedLyrics: hasSyncedLyrics, isPlaying: false)
            }
        }
    }

    // MARK: - Lifecycle

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear
        view.accessibilityIdentifier = isPanel ? "uikit.nowplaying.panel" : "uikit.nowplaying.root"

        if !isPanel && UIKitNowPlayingLab.launchFocus {
            isFocus = true
        }

        setupHierarchy()
        setupControls()
        setupHostedPages()
        setupGestures()
        registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (self: Self, _) in
            self.refreshAll(animated: true)
        }
        refreshAll(animated: false)
        syncPresentationTransform()
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        if isMountedState || isPanel {
            startObserving()
            startPositionLink()
            rescheduleIdleTimer()
            syncPresentationTransform()
        }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        isObserving = false
        stopPositionLink()
        idleTimer?.invalidate()
        idleTimer = nil
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        if !isDismissDragging {
            cardContainer.bounds = CGRect(origin: .zero, size: view.bounds.size)
            cardContainer.center = CGPoint(x: view.bounds.midX, y: view.bounds.midY)
            auroraView.frame = cardContainer.bounds
            contentRoot.frame = cardContainer.bounds
            syncPresentationTransform()
        }
        applyLayout(animated: false)
    }

    // MARK: - Setup

    private func setupHierarchy() {
        cardContainer.clipsToBounds = true
        cardContainer.layer.cornerCurve = .continuous
        view.addSubview(cardContainer)

        cardContainer.addSubview(auroraView)
        cardContainer.addSubview(contentRoot)

        // Hidden AirPlay route picker
        contentRoot.addSubview(airPlayContainer)

        // Top bar
        contentRoot.addSubview(topBar)
        topBar.addSubview(dismissButton)
        topBar.addSubview(expandButton)
        topBar.addSubview(eyebrowLabel)
        topBar.addSubview(albumTitleButton)
        topBar.addSubview(topQueueButton)
        topBar.addSubview(topDevicesButton)
        topBar.addSubview(topWriteButton)

        // Cover
        coverShadowContainer.layer.shadowColor = UIColor.black.cgColor
        coverShadowContainer.layer.shadowOpacity = 0.28
        coverShadowContainer.layer.shadowRadius = 22
        coverShadowContainer.layer.shadowOffset = CGSize(width: 0, height: 10)
        coverShadowContainer.isUserInteractionEnabled = true
        contentRoot.addSubview(coverShadowContainer)

        coverImageView.contentMode = .scaleAspectFill
        coverImageView.clipsToBounds = true
        coverImageView.layer.cornerRadius = 22
        coverImageView.layer.cornerCurve = .continuous
        coverPlaceholderLayer.startPoint = CGPoint(x: 0, y: 0)
        coverPlaceholderLayer.endPoint = CGPoint(x: 1, y: 1)
        coverImageView.layer.insertSublayer(coverPlaceholderLayer, at: 0)
        coverShadowContainer.addSubview(coverImageView)

        // Rating bar
        contentRoot.addSubview(ratingBar)

        // Tabs + Horizontal Pager
        contentRoot.addSubview(tabsContainer)
        pagerScrollView.isPagingEnabled = true
        pagerScrollView.showsHorizontalScrollIndicator = false
        pagerScrollView.bounces = true
        pagerScrollView.delegate = self
        pagerScrollView.backgroundColor = .clear
        contentRoot.addSubview(pagerScrollView)
        pagerScrollView.addSubview(lyricsView)

        // Controls
        contentRoot.addSubview(controlsContainer)
        controlsContainer.addSubview(playPauseButton)
        controlsContainer.addSubview(nextButton)
        controlsContainer.addSubview(prevButton)
        controlsContainer.addSubview(modeButton)
        controlsContainer.addSubview(scrubber)

        // Hero
        contentRoot.addSubview(heroContainer)
        artistLabel.numberOfLines = 1
        artistLabel.lineBreakMode = .byTruncatingTail
        heroContainer.addSubview(artistLabel)

        titleLabel.numberOfLines = 2
        titleLabel.lineBreakMode = .byTruncatingTail
        heroContainer.addSubview(titleLabel)

        // Pills
        contentRoot.addSubview(pillsContainer)
        pillsContainer.addSubview(queuePill)
        pillsContainer.addSubview(devicesPill)
        pillsContainer.addSubview(writePill)
    }

    private func setupControls() {
        let chevronCfg = UIImage.SymbolConfiguration(pointSize: 20, weight: .semibold)
        dismissButton.setImage(UIImage(systemName: isPanel ? "sidebar.right" : "chevron.down", withConfiguration: chevronCfg), for: .normal)
        dismissButton.addTarget(self, action: #selector(handleDismissTap), for: .touchUpInside)
        dismissButton.accessibilityLabel = String(localized: "Dismiss Now Playing")

        let expandCfg = UIImage.SymbolConfiguration(pointSize: 17, weight: .semibold)
        expandButton.setImage(UIImage(systemName: "arrow.up.left.and.arrow.down.right", withConfiguration: expandCfg), for: .normal)
        expandButton.addTarget(self, action: #selector(handleExpandTap), for: .touchUpInside)
        expandButton.accessibilityLabel = String(localized: "Expand Now Playing")
        expandButton.isHidden = !isPanel

        eyebrowLabel.text = String(localized: "PLAYING FROM ALBUM").uppercased()
        eyebrowLabel.font = YoinFont.uiFont(size: 10.5, .init(weight: 600))
        eyebrowLabel.alpha = 0.62

        albumTitleButton.contentHorizontalAlignment = .leading
        albumTitleButton.titleLabel?.font = YoinFont.uiFont(size: 13.5, .init(weight: 600))
        albumTitleButton.titleLabel?.lineBreakMode = .byTruncatingTail
        albumTitleButton.addTarget(self, action: #selector(handleAlbumTap), for: .touchUpInside)

        let iconCfg = UIImage.SymbolConfiguration(pointSize: 18, weight: .medium)
        topQueueButton.setImage(UIImage(systemName: "list.bullet", withConfiguration: iconCfg), for: .normal)
        topQueueButton.addTarget(self, action: #selector(handleQueueTap), for: .touchUpInside)
        topDevicesButton.setImage(UIImage(systemName: "airplayaudio", withConfiguration: iconCfg), for: .normal)
        topDevicesButton.addTarget(self, action: #selector(handleDevicesTap), for: .touchUpInside)
        topWriteButton.setImage(UIImage(systemName: "square.and.pencil", withConfiguration: iconCfg), for: .normal)
        topWriteButton.addTarget(self, action: #selector(handleWriteTap), for: .touchUpInside)

        // Detail tabs (Lyrics / About / Note)
        tabButtons = NowPlayingDetailPage.allCases.enumerated().map { idx, page in
            let btn = UIButton(type: .system)
            btn.tag = idx
            btn.setTitle(page.title, for: .normal)
            btn.contentHorizontalAlignment = .leading
            btn.addTarget(self, action: #selector(handleTabTap(_:)), for: .touchUpInside)
            tabsContainer.addSubview(btn)
            return btn
        }

        // Transport buttons
        playPauseButton.titleLabel?.font = YoinFont.uiFont(size: 16, .init(weight: 700, round: 50))
        playPauseButton.addTarget(self, action: #selector(handlePlayPause), for: .touchUpInside)
        playPauseButton.accessibilityIdentifier = "uikit.np.playPause"

        let nextCfg = UIImage.SymbolConfiguration(pointSize: 20, weight: .bold)
        nextButton.setImage(UIImage(systemName: "forward.end.fill", withConfiguration: nextCfg), for: .normal)
        nextButton.addTarget(self, action: #selector(handleNext), for: .touchUpInside)

        let prevCfg = UIImage.SymbolConfiguration(pointSize: 18, weight: .bold)
        prevButton.setImage(UIImage(systemName: "backward.end.fill", withConfiguration: prevCfg), for: .normal)
        prevButton.addTarget(self, action: #selector(handlePrev), for: .touchUpInside)

        modeButton.addTarget(self, action: #selector(handleCycleMode), for: .touchUpInside)

        // Scrubber callbacks
        scrubber.onSeek = { [weak self] sec in
            guard let self else { return }
            self.noteUserActivity()
            self.model.player.seek(to: sec)
        }
        scrubber.onScrubStateChange = { [weak self] _ in
            self?.noteUserActivity()
        }

        // Rating callbacks
        ratingBar.onDragRating = { [weak self] val in
            guard let self, let track = self.model.player.currentTrack else { return }
            NowPlayingData.shared.dragRating(val, track)
        }
        ratingBar.onCommitRating = { [weak self] in
            guard let self, let track = self.model.player.currentTrack else { return }
            NowPlayingData.shared.commitRating(track, client: self.model.store.client)
        }
        ratingBar.onClearRating = { [weak self] in
            guard let self, let track = self.model.player.currentTrack else { return }
            NowPlayingData.shared.clearRating(track, client: self.model.store.client)
        }
        ratingBar.onToggleHeart = { [weak self] in
            guard let self, let track = self.model.player.currentTrack else { return }
            NowPlayingData.shared.toggleFavorite(
                track,
                client: self.model.store.client,
                apple: self.model.store.appleMusic
            )
        }

        // Lyrics callbacks
        lyricsView.onSelectLine = { [weak self] idx in
            guard let self, let loaded = self.loadedLyrics, loaded.synced,
                  idx >= 0, idx < loaded.lyrics.lines.count else { return }
            let ms = loaded.lyrics.lines[idx].timeMs
            self.tapImpact.impactOccurred(intensity: 0.5)
            self.model.player.seek(to: Double(ms) / 1000.0)
        }
        lyricsView.onUserInteraction = { [weak self] in
            self?.noteUserActivity()
        }

        // Bottom pills
        configurePill(queuePill, title: String(localized: "Queue"), symbol: "list.bullet", action: #selector(handleQueueTap))
        configurePill(devicesPill, title: String(localized: "Devices"), symbol: "airplayaudio", action: #selector(handleDevicesTap))
        configurePill(writePill, title: String(localized: "Write a note"), symbol: "square.and.pencil", action: #selector(handleWriteTap))
    }

    private func configurePill(_ button: UIButton, title: String, symbol: String, action: Selector) {
        var config = UIButton.Configuration.filled()
        config.title = title
        config.image = UIImage(systemName: symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 13, weight: .semibold))
        config.imagePadding = 6
        config.cornerStyle = .capsule
        config.contentInsets = NSDirectionalEdgeInsets(top: 0, leading: 12, bottom: 0, trailing: 14)
        config.titleTextAttributesTransformer = UIConfigurationTextAttributesTransformer { incoming in
            var out = incoming
            out.font = YoinFont.uiFont(size: 13, .init(weight: 600))
            return out
        }
        button.configuration = config
        button.addTarget(self, action: action, for: .touchUpInside)
    }

    private func setupHostedPages() {
        // Hybrid SwiftUI leaves inside UIKit's native paging scroll view:
        // keeps 100% of Yoin's About (Gemini + credits) and Note timeline features working.
        let empty = AnyView(Color.clear)
        let about = UIHostingController(rootView: empty)
        about.view.backgroundColor = .clear
        addChild(about)
        pagerScrollView.addSubview(about.view)
        about.didMove(toParent: self)
        aboutHost = about

        let note = UIHostingController(rootView: empty)
        note.view.backgroundColor = .clear
        addChild(note)
        pagerScrollView.addSubview(note.view)
        note.didMove(toParent: self)
        noteHost = note
    }

    private func setupGestures() {
        view.addGestureRecognizer(dismissPanGesture)
        coverShadowContainer.addGestureRecognizer(coverTapGesture)
        view.addGestureRecognizer(focusWakeTapGesture)
        // Explicit gesture arbitration: vertical dismiss yields to rating drag & scrubber drag.
        dismissPanGesture.require(toFail: ratingBar.panGesture)
    }

    // MARK: - Observation & 120 Hz Position Link

    private func startObserving() {
        guard !isObserving else { return }
        isObserving = true
        observeLoop()
    }

    private func observeLoop() {
        guard isObserving else { return }
        withObservationTracking {
            _ = self.model.playback
            _ = self.model.player.currentTrack
            _ = self.model.player.isPlaying
            _ = self.model.player.shownShuffle
            _ = self.model.player.shownRepeatMode
            if let track = self.model.player.currentTrack {
                _ = NowPlayingData.shared.lyricsState(track)
                _ = NowPlayingData.shared.aboutState(track)
                _ = NowPlayingData.shared.rating(track)
                _ = NowPlayingData.shared.isFavorite(track)
                _ = NowPlayingData.shared.isHeartKnown(track)
                _ = NotesStore.shared.notes(provider: track.provider, trackId: track.id)
            }
            if let ref = self.model.playback.album.palette.cover {
                _ = CoverArtwork.shared.image(ref)
                _ = CoverArtwork.shared.colors(ref)
            }
        } onChange: { [weak self] in
            Task { @MainActor [weak self] in
                guard let self, self.isObserving else { return }
                self.refreshAll(animated: true)
                self.observeLoop()
            }
        }
    }

    private func startPositionLink() {
        guard positionLink == nil else { return }
        let link = CADisplayLink(target: self, selector: #selector(positionTick))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        link.add(to: .main, forMode: .common)
        positionLink = link
    }

    private func stopPositionLink() {
        positionLink?.invalidate()
        positionLink = nil
    }

    /// Drives the card's 120 Hz open/close transform straight from `model.np.progress`
    /// without triggering SwiftUI body re-evaluation.
    private func syncPresentationTransform() {
        guard !isPanel else {
            cardContainer.transform = .identity
            cardContainer.alpha = 1
            cardContainer.layer.cornerRadius = 0
            return
        }
        guard !isDismissDragging, dismissAnimator == nil else { return }
        let q = model.np.progress
        let travel = max(model.np.dismissDistance, view.bounds.height * 0.85, 300)
        let rise = NowPlayingPresentation.rise(q)
        let y = (1 - rise) * travel
        let clampedQ = min(max(q, 0), 1)
        let scale: CGFloat = y > 0 ? max(0.92, 1 - (1 - clampedQ) * 0.06) : 1
        cardContainer.transform = CGAffineTransform(translationX: 0, y: y).scaledBy(x: scale, y: scale)
        cardContainer.layer.cornerRadius = y > 1 ? min(44, (1 - clampedQ) * 140) : 0
        cardContainer.alpha = q >= 0.99 ? 1 : min(1, max(0, q * 4.0))
    }

    @objc private func positionTick() {
        syncPresentationTransform()

        let pos: Double
        let dur: Double
        if let track = model.player.currentTrack {
            pos = model.player.progress.positionSec
            dur = max(model.player.progress.durationSec, track.durationSec, 1)
        } else {
            let m = model.mockPlayback
            pos = Double(m.positionSec)
            dur = Double(max(m.track.durationSec, 1))
        }
        let playing = model.player.currentTrack != nil ? model.player.isPlaying : model.playback.isPlaying
        scrubber.update(positionSec: pos, durationSec: dur, isPlaying: playing)

        if hasSyncedLyrics, let loaded = loadedLyrics {
            let idx = loaded.activeIndex(positionSec: pos)
            lyricsView.setActiveIndex(idx, animated: true)
        }
    }

    // MARK: - Refresh Data & Colors

    private func refreshAll(animated: Bool) {
        let snap = model.playback
        let dark = traitCollection.userInterfaceStyle != .light
        let scheme = CoverScheme(album: snap.album, dark: dark)
        currentScheme = scheme
        currentDark = dark

        // Prepare per-song lyrics & metadata when track changes.
        if let track = model.player.currentTrack {
            let key = NowPlayingData.key(track)
            if lastPreparedTrackKey != key {
                lastPreparedTrackKey = key
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    await NowPlayingData.shared.prepare(
                        track,
                        client: self.model.store.client,
                        apple: self.model.store.appleMusic,
                        spotify: self.model.store.spotify
                    )
                }
            }
        }

        // Cover image + fallback gradient
        let pal = snap.album.palette
        coverPlaceholderLayer.colors = [UIColor(pal.a).cgColor, UIColor(pal.b).cgColor, UIColor(pal.c).cgColor]
        if let ref = pal.cover {
            if let img = CoverArtwork.shared.image(ref) {
                coverImageView.image = img
            } else {
                if lastLoadedCoverKey != ref.key {
                    coverImageView.image = nil
                    lastLoadedCoverKey = ref.key
                    Task { @MainActor in
                        await CoverArtwork.shared.load(ref)
                    }
                }
            }
        } else {
            coverImageView.image = nil
            lastLoadedCoverKey = nil
        }

        // Titles
        albumTitleButton.setTitle(snap.album.title, for: .normal)
        let cjkTitle = YoinCJKScript.detect(for: snap.track.title)
        let cjkArtist = YoinCJKScript.detect(for: snap.album.artist)
        artistLabel.text = snap.album.artist
        artistLabel.font = YoinFont.uiFont(size: 14, .init(weight: 500), script: cjkArtist)
        titleLabel.text = snap.track.title

        // Play/Pause & Mode
        let playing = model.player.currentTrack != nil ? model.player.isPlaying : snap.isPlaying
        playPauseButton.setTitle(playing ? String(localized: "PAUSE") : String(localized: "PLAY"), for: .normal)
        updateModeButtonAppearance()

        // Rating + Heart
        if let track = model.player.currentTrack {
            ratingBar.update(
                rating: NowPlayingData.shared.rating(track),
                isFavorite: NowPlayingData.shared.isFavorite(track),
                heartKnown: NowPlayingData.shared.isHeartKnown(track),
                animated: animated
            )
        } else {
            ratingBar.update(rating: snap.track.rating, isFavorite: snap.track.starred, heartKnown: true, animated: animated)
        }

        // Lyrics + Instrumental placeholder filter
        updateLyricsState(track: model.player.currentTrack, playing: playing)

        // Colors
        applyColors(scheme: scheme, dark: dark, animated: animated)

        // Update hosted SwiftUI About & Note pages
        refreshHostedPages(scheme: scheme, track: model.player.currentTrack)

        // Devices button visibility (AirPlay on Apple/Subsonic, SpotifyDevicesSheet on Spotify; never Chromecast)
        let isSpotify = model.player.currentTrack?.provider == SpotifyMapping.provider && model.store.spotify != nil
        let devSymbol = isSpotify ? "hifispeaker.2" : "airplayaudio"
        let devCfg = UIImage.SymbolConfiguration(pointSize: 13, weight: .semibold)
        var pillCfg = devicesPill.configuration
        pillCfg?.image = UIImage(systemName: devSymbol, withConfiguration: devCfg)
        devicesPill.configuration = pillCfg
        topDevicesButton.setImage(UIImage(systemName: devSymbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 18, weight: .medium)), for: .normal)

        // Re-apply layout if lyrics presence changed (e.g., instrumental Focus poster vs lyrics Focus)
        let titleMetrics = UIKitNowPlayingLayout.solve(
            containerSize: cardContainer.bounds.size,
            safeArea: view.safeAreaInsets,
            hasLyrics: hasRenderableLyrics
        )
        titleLabel.font = YoinFont.uiFont(size: titleMetrics.titleFontSize, .init(weight: 460), script: cjkTitle)
        applyLayout(animated: animated)
        positionTick()
    }

    private func updateLyricsState(track: PlayableTrack?, playing: Bool) {
        let wasRenderable = hasRenderableLyrics
        if let track {
            switch NowPlayingData.shared.lyricsState(track) {
            case .loading:
                loadedLyrics = nil
                hasRenderableLyrics = false
                hasSyncedLyrics = false
                lyricsView.setLines([], emptyMessage: String(localized: "Loading lyrics…"))
            case .none:
                loadedLyrics = nil
                hasRenderableLyrics = false
                hasSyncedLyrics = false
                lyricsView.setLines([], emptyMessage: String(localized: "No lyrics"))
            case .lines(let loaded):
                if UIKitLyricsFilter.hasRenderableLyrics(loaded.lines) {
                    loadedLyrics = loaded
                    hasRenderableLyrics = true
                    hasSyncedLyrics = loaded.synced
                    lyricsView.setLines(loaded.lines, emptyMessage: nil)
                } else {
                    // Instrumental placeholder ("纯音乐，请欣赏" / credit-only): treat as no lyrics.
                    loadedLyrics = nil
                    hasRenderableLyrics = false
                    hasSyncedLyrics = false
                    lyricsView.setLines([], emptyMessage: String(localized: "No lyrics"))
                }
            }
        } else {
            let demoLines = [
                model.playback.lyricLine,
                model.playback.nextLyricLine,
            ].filter { !$0.isEmpty }
            loadedLyrics = nil
            hasRenderableLyrics = UIKitLyricsFilter.hasRenderableLyrics(demoLines)
            hasSyncedLyrics = false
            lyricsView.setLines(hasRenderableLyrics ? demoLines : [], emptyMessage: String(localized: "No lyrics"))
        }

        idleState.update(isFocus: isFocus, hasSyncedLyrics: hasSyncedLyrics, isPlaying: playing)
        rescheduleIdleTimer()
        if wasRenderable != hasRenderableLyrics && isFocus {
            applyLayout(animated: true)
        }
    }

    private func refreshHostedPages(scheme: CoverScheme, track: PlayableTrack?) {
        let aboutState: NowPlayingData.AboutState = track.map { NowPlayingData.shared.aboutState($0) } ?? .loading
        let credits: SongCredits? = track.flatMap { NowPlayingData.shared.lyricCredits($0) }
        aboutHost?.rootView = AnyView(
            NowPlayingAboutView(state: aboutState, expanded: true, scheme: scheme, bottomPadding: 24, credits: credits)
                .environment(model)
        )

        let notes: [SongNote] = track.map { NotesStore.shared.notes(provider: $0.provider, trackId: $0.id) } ?? []
        let sortBinding = Binding<NotesStore.SortMode>(
            get: { [weak self] in self?.noteSort ?? .timeline },
            set: { [weak self] newVal in
                self?.noteSort = newVal
                if let s = self?.currentScheme {
                    self?.refreshHostedPages(scheme: s, track: self?.model.player.currentTrack)
                }
            }
        )
        noteHost?.rootView = AnyView(
            NowPlayingNotePage(
                notes: notes,
                sort: sortBinding,
                scheme: scheme,
                draftAnchorMs: nil,
                writing: false,
                playheadMs: { [weak self] in
                    Int64(((self?.model.player.progress.positionSec ?? 0) * 1000).rounded())
                },
                onSeek: { [weak self] ms in
                    self?.model.player.seek(to: Double(ms) / 1000.0)
                },
                onDelete: { id in NotesStore.shared.delete(id: id) },
                onRestore: { note in NotesStore.shared.restore(note) },
                onRealign: { id, ms in _ = NotesStore.shared.realign(id: id, positionMs: ms) }
            )
            .environment(model)
        )
    }

    private func applyColors(scheme: CoverScheme, dark: Bool, animated: Bool) {
        auroraView.apply(scheme: scheme, dark: dark, focus: isFocus, animated: animated)

        let onSurface = UIColor(scheme.onSurface)
        let primary = UIColor(scheme.primary)
        let onPrimary = UIColor(scheme.onPrimary)
        let secondary = UIColor(scheme.secondary)
        let onSecondary = UIColor(scheme.onSecondary)
        let pc = UIColor(scheme.primaryContainer)
        let onPC = UIColor(scheme.onPrimaryContainer)
        let tc = UIColor(scheme.tertiaryContainer)
        let onTC = UIColor(scheme.onTertiaryContainer)
        let surfHigh = UIColor(scheme.surfaceContainerHighest).withAlphaComponent(0.75)

        dismissButton.tintColor = onSurface
        expandButton.tintColor = onSurface
        eyebrowLabel.textColor = onSurface
        albumTitleButton.setTitleColor(onSurface, for: .normal)
        topQueueButton.tintColor = onSurface
        topDevicesButton.tintColor = onSurface
        topWriteButton.tintColor = onSurface

        artistLabel.textColor = onSurface.withAlphaComponent(0.80)
        titleLabel.textColor = onSurface

        playPauseButton.backgroundColor = pc
        playPauseButton.setTitleColor(onPC, for: .normal)
        nextButton.backgroundColor = primary
        nextButton.tintColor = onPrimary
        prevButton.backgroundColor = secondary
        prevButton.tintColor = onSecondary
        modeButton.backgroundColor = tc
        modeButton.tintColor = onTC

        scrubber.applyColors(
            played: dark ? pc : primary,
            track: onSurface.withAlphaComponent(0.22),
            label: onSurface
        )
        ratingBar.applyColors(
            track: surfHigh,
            fill: pc,
            onFill: onPC,
            heart: onSurface,
            heartActive: pc
        )
        lyricsView.applyColors(
            active: dark ? pc : primary,
            dim: onSurface.withAlphaComponent(0.45)
        )

        for pill in [queuePill, devicesPill, writePill] {
            var cfg = pill.configuration
            cfg?.baseBackgroundColor = pc.withAlphaComponent(0.92)
            cfg?.baseForegroundColor = onPC
            pill.configuration = cfg
        }

        updateTabHighlight(progress: CGFloat(activeTab))
    }

    private func updateModeButtonAppearance() {
        let shuffle = model.player.shownShuffle
        let rep = model.player.shownRepeatMode
        let symbol: String
        if shuffle {
            symbol = "shuffle"
        } else if rep == .one {
            symbol = "repeat.1"
        } else {
            symbol = "repeat"
        }
        let cfg = UIImage.SymbolConfiguration(pointSize: 18, weight: .semibold)
        modeButton.setImage(UIImage(systemName: symbol, withConfiguration: cfg), for: .normal)
        modeButton.alpha = (!shuffle && rep == .off) ? 0.55 : 1.0
    }

    // MARK: - 0.6.4 Layout Engine

    private func applyLayout(animated: Bool) {
        let bounds = cardContainer.bounds
        guard bounds.width > 10, bounds.height > 10 else { return }

        let safe = view.safeAreaInsets
        let m = UIKitNowPlayingLayout.solve(
            containerSize: bounds.size,
            safeArea: safe,
            hasLyrics: hasRenderableLyrics
        )
        let focus = isFocus
        let idle = focus && idleState.isIdle && hasSyncedLyrics
        let noLyricsFocus = focus && !hasRenderableLyrics

        let applyFrames = { [self] in
            let safeTop = safe.top
            let safeBottom = max(safe.bottom, 16)
            let cx = m.contentFrame.minX
            let cw = m.contentFrame.width
            let pad = m.horizontalMargin

            // Top bar
            let topBarY = safeTop + 2
            topBar.frame = CGRect(x: cx + pad - 10, y: topBarY, width: cw - 2 * pad + 20, height: 48)
            dismissButton.frame = CGRect(x: 0, y: 2, width: 44, height: 44)
            let showTopIcons = m.form != .singleColumn
            let rightIconsWidth: CGFloat = showTopIcons ? 132 : (isPanel ? 44 : 0)
            let textX: CGFloat = 46
            let textW = max(60, topBar.bounds.width - textX - rightIconsWidth - 8)
            eyebrowLabel.frame = CGRect(x: textX, y: 7, width: textW, height: 14)
            albumTitleButton.frame = CGRect(x: textX, y: 21, width: textW, height: 20)

            expandButton.isHidden = !isPanel || showTopIcons
            if !expandButton.isHidden {
                expandButton.frame = CGRect(x: topBar.bounds.width - 44, y: 2, width: 44, height: 44)
            }
            topQueueButton.isHidden = !showTopIcons
            topDevicesButton.isHidden = !showTopIcons
            topWriteButton.isHidden = !showTopIcons
            if showTopIcons {
                let rw = topBar.bounds.width
                topWriteButton.frame = CGRect(x: rw - 44, y: 2, width: 44, height: 44)
                topDevicesButton.frame = CGRect(x: rw - 88, y: 2, width: 44, height: 44)
                topQueueButton.frame = CGRect(x: rw - 132, y: 2, width: 44, height: 44)
            }
            topBar.alpha = focus ? 0 : 1
            topBar.isUserInteractionEnabled = !focus

            // Title alignment: left-aligned everywhere EXCEPT no-lyrics Focus centered poster.
            let centerHero = noLyricsFocus && m.form == .singleColumn
            artistLabel.textAlignment = centerHero ? .center : .left
            titleLabel.textAlignment = centerHero ? .center : .left

            let s = m.controlSize
            let row2H: CGFloat = 44
            let timeRowH: CGFloat = 18
            let twoRowH = s + 10 + row2H + timeRowH

            switch m.form {
            case .singleColumn:
                let colX = cx + pad
                let colW = m.leftColumnWidth
                let coverSide = focus ? m.focusCoverSize : m.restCoverSize

                if noLyricsFocus {
                    // Centered large poster + persistent two-row controls (no idle fade).
                    let titleFit = titleLabel.sizeThatFits(CGSize(width: colW, height: 110))
                    let heroH = 18 + 4 + ceil(titleFit.height)
                    let groupH = coverSide + 24 + heroH + 24 + twoRowH
                    let startY = safeTop + max(24, (bounds.height - safeTop - safeBottom - groupH) * 0.48)

                    coverShadowContainer.frame = CGRect(x: colX + (colW - coverSide) * 0.5, y: startY, width: coverSide, height: coverSide)
                    heroContainer.frame = CGRect(x: colX, y: coverShadowContainer.frame.maxY + 24, width: colW, height: heroH)
                    artistLabel.frame = CGRect(x: 0, y: 0, width: colW, height: 18)
                    titleLabel.frame = CGRect(x: 0, y: 22, width: colW, height: ceil(titleFit.height))

                    controlsContainer.frame = CGRect(x: colX, y: heroContainer.frame.maxY + 24, width: colW, height: twoRowH)
                    layoutTwoRowControls(width: colW, buttonSize: s)

                    ratingBar.frame = CGRect(x: coverShadowContainer.frame.maxX + 12, y: startY, width: UIKitNowPlayingLayout.ratingColumnWidth, height: coverSide)
                    ratingBar.alpha = 0
                    ratingBar.transform = CGAffineTransform(scaleX: 0.92, y: 0.92)
                    tabsContainer.alpha = 0
                    pagerScrollView.alpha = 0
                    pillsContainer.alpha = 0
                    controlsContainer.alpha = 1
                } else {
                    // Rest or Synced-Lyrics Focus (Left-aligned Yoin DNA)
                    let coverY = focus ? (safeTop + 16) : (topBar.frame.maxY + 6)
                    let coverX = focus ? (colX + (colW - coverSide) * 0.5) : colX
                    coverShadowContainer.frame = CGRect(x: coverX, y: coverY, width: coverSide, height: coverSide)

                    ratingBar.frame = CGRect(
                        x: colX + coverSide + UIKitNowPlayingLayout.ratingGap,
                        y: coverY,
                        width: UIKitNowPlayingLayout.ratingColumnWidth,
                        height: coverSide
                    )
                    ratingBar.alpha = focus ? 0 : 1
                    ratingBar.transform = focus ? CGAffineTransform(scaleX: 0.9, y: 0.9) : .identity

                    // Bottom pills (rest only)
                    let pillsH: CGFloat = 34
                    let pillsY = bounds.height - safeBottom - pillsH
                    pillsContainer.frame = CGRect(x: colX, y: pillsY, width: colW, height: pillsH)
                    layoutPills()
                    pillsContainer.alpha = focus ? 0 : 1
                    pillsContainer.isUserInteractionEnabled = !focus

                    // Bottom-left Hero (anchored stably so idle fade never moves title!)
                    let titleFit = titleLabel.sizeThatFits(CGSize(width: colW, height: 96))
                    let heroH = 18 + 3 + ceil(titleFit.height)
                    let heroY = focus ? (bounds.height - safeBottom - heroH - 4) : (pillsY - 14 - heroH)
                    heroContainer.frame = CGRect(x: colX, y: heroY, width: colW, height: heroH)
                    artistLabel.frame = CGRect(x: 0, y: 0, width: colW, height: 18)
                    titleLabel.frame = CGRect(x: 0, y: 21, width: colW, height: ceil(titleFit.height))

                    // Two-row controls: above hero in rest; floating cleanly above hero in Focus
                    let controlsY = heroY - 14 - twoRowH
                    controlsContainer.frame = CGRect(x: colX, y: controlsY, width: colW, height: twoRowH)
                    layoutTwoRowControls(width: colW, buttonSize: s)
                    controlsContainer.alpha = idle ? 0 : 1
                    controlsContainer.isUserInteractionEnabled = !idle

                    // Tabs (rest only)
                    let tabsY = coverShadowContainer.frame.maxY + 14
                    tabsContainer.frame = CGRect(x: colX, y: tabsY, width: colW, height: 26)
                    layoutTabButtons()
                    tabsContainer.alpha = focus ? 0 : 1
                    tabsContainer.isUserInteractionEnabled = !focus

                    // Pager / Lyrics:
                    // In Focus, lyrics span all the way down to above Hero; when controls are visible,
                    // UIKitLyricsView's dynamic bottom fade mask fades lyrics smoothly above the controls,
                    // and opens downward when controls fade on idle!
                    let pagerTop = focus ? (coverShadowContainer.frame.maxY + 14) : (tabsY + 30)
                    let pagerBottom = focus ? (heroY - 8) : (controlsY - 10)
                    let pagerH = max(44, pagerBottom - pagerTop)
                    pagerScrollView.frame = CGRect(x: colX, y: pagerTop, width: colW, height: pagerH)
                    pagerScrollView.isScrollEnabled = !focus
                    layoutPagerPages(width: colW, height: pagerH)
                    pagerScrollView.alpha = 1

                    let floatClearance: CGFloat = (focus && !idle) ? (twoRowH + 20) : 28
                    lyricsView.setTypography(
                        fontSize: focus ? m.focusLyricFontSize : m.restLyricFontSize,
                        bottomControlClearance: floatClearance,
                        animated: animated
                    )
                }

            case .compactLandscape:
                let leftX = cx + pad
                let leftW = m.leftColumnWidth
                let rightX = leftX + leftW + m.columnGap
                let rightW = m.rightColumnWidth
                let coverSide = focus ? m.focusCoverSize : m.restCoverSize
                let topY = safeTop + 8

                coverShadowContainer.frame = CGRect(x: leftX, y: topY, width: coverSide, height: coverSide)
                ratingBar.frame = CGRect(
                    x: leftX + coverSide + UIKitNowPlayingLayout.ratingGap,
                    y: topY,
                    width: UIKitNowPlayingLayout.ratingColumnWidth,
                    height: coverSide
                )
                ratingBar.alpha = focus ? 0 : 1

                let compactCtrlH = s + 24 // wave + 1-row buttons
                let controlsY = bounds.height - safeBottom - compactCtrlH
                controlsContainer.frame = CGRect(x: leftX, y: controlsY, width: leftW, height: compactCtrlH)
                layoutCompactLandscapeControls(width: leftW, buttonSize: s)
                controlsContainer.alpha = idle ? 0 : 1
                controlsContainer.isUserInteractionEnabled = !idle

                // Clear 2-line title + artist between cover and controls (fixes 1-line truncation!)
                let heroTop = coverShadowContainer.frame.maxY + 8
                let heroAvail = max(38, controlsY - 8 - heroTop)
                heroContainer.frame = CGRect(x: leftX, y: heroTop, width: leftW, height: heroAvail)
                artistLabel.frame = CGRect(x: 0, y: 0, width: leftW, height: 15)
                titleLabel.frame = CGRect(x: 0, y: 17, width: leftW, height: max(20, heroAvail - 17))

                pillsContainer.alpha = 0
                pillsContainer.isUserInteractionEnabled = false

                // Right column: tabs + lyrics
                let tabsY = topY
                tabsContainer.frame = CGRect(x: rightX, y: tabsY, width: rightW, height: 24)
                layoutTabButtons()
                tabsContainer.alpha = focus ? 0 : 1
                tabsContainer.isUserInteractionEnabled = !focus

                let pagerTop = focus ? topY : (tabsY + 28)
                let pagerH = max(80, bounds.height - safeBottom - pagerTop)
                pagerScrollView.frame = CGRect(x: rightX, y: pagerTop, width: rightW, height: pagerH)
                pagerScrollView.isScrollEnabled = !focus
                layoutPagerPages(width: rightW, height: pagerH)
                pagerScrollView.alpha = noLyricsFocus ? 0 : 1
                lyricsView.setTypography(
                    fontSize: focus ? m.focusLyricFontSize : m.restLyricFontSize,
                    bottomControlClearance: 24,
                    animated: animated
                )

            case .twoColumn:
                let leftX = cx + pad
                let leftW = m.leftColumnWidth
                let rightX = leftX + leftW + m.columnGap
                let rightW = m.rightColumnWidth
                let coverSide = focus ? m.focusCoverSize : m.restCoverSize

                pillsContainer.alpha = 0
                pillsContainer.isUserInteractionEnabled = false

                if noLyricsFocus {
                    // Wide instrumental Focus: cover on left, title + persistent two-row controls on right, pair centered!
                    let pairRightW = min(420, rightW)
                    let totalW = coverSide + m.columnGap + pairRightW
                    let startX = cx + (cw - totalW) * 0.5
                    let startY = safeTop + (bounds.height - safeTop - safeBottom - coverSide) * 0.5
                    coverShadowContainer.frame = CGRect(x: startX, y: startY, width: coverSide, height: coverSide)
                    ratingBar.alpha = 0
                    tabsContainer.alpha = 0
                    pagerScrollView.alpha = 0

                    let titleFit = titleLabel.sizeThatFits(CGSize(width: pairRightW, height: 110))
                    let heroH = 18 + 4 + ceil(titleFit.height)
                    let blockH = heroH + 24 + twoRowH
                    let blockY = startY + (coverSide - blockH) * 0.5
                    let rx = startX + coverSide + m.columnGap

                    heroContainer.frame = CGRect(x: rx, y: blockY, width: pairRightW, height: heroH)
                    artistLabel.frame = CGRect(x: 0, y: 0, width: pairRightW, height: 18)
                    titleLabel.frame = CGRect(x: 0, y: 22, width: pairRightW, height: ceil(titleFit.height))

                    controlsContainer.frame = CGRect(x: rx, y: heroContainer.frame.maxY + 24, width: pairRightW, height: twoRowH)
                    layoutTwoRowControls(width: pairRightW, buttonSize: s)
                    controlsContainer.alpha = 1
                    controlsContainer.isUserInteractionEnabled = true
                } else {
                    // Two-column Rest & Focus (Fold 8 inner, Pixel Fold inner, Tablet 2/3, Tablet/iPad landscape, Desktop)
                    let titleFit = titleLabel.sizeThatFits(CGSize(width: leftW, height: 100))
                    let heroH = 18 + 4 + ceil(titleFit.height)
                    let baseTop = focus ? (safeTop + 20) : (topBar.frame.maxY + 10)
                    let availH = bounds.height - baseTop - safeBottom

                    // Vertically compact & centered poster block on tall wide monitors so idle fade leaves zero 300pt void!
                    let controlsGap: CGFloat = 18
                    let heroGap: CGFloat = min(28, max(16, (availH - coverSide - controlsGap - twoRowH - heroH) * 0.45))
                    let totalBlockH = coverSide + controlsGap + twoRowH + heroGap + heroH
                    let blockTop = focus
                        ? (baseTop + max(0, (availH - totalBlockH) * 0.5))
                        : baseTop

                    coverShadowContainer.frame = CGRect(x: leftX, y: blockTop, width: coverSide, height: coverSide)
                    ratingBar.frame = CGRect(
                        x: leftX + coverSide + UIKitNowPlayingLayout.ratingGap,
                        y: blockTop,
                        width: UIKitNowPlayingLayout.ratingColumnWidth,
                        height: coverSide
                    )
                    ratingBar.alpha = focus ? 0 : 1
                    ratingBar.transform = focus ? CGAffineTransform(scaleX: 0.9, y: 0.9) : .identity

                    let controlsY = coverShadowContainer.frame.maxY + controlsGap
                    controlsContainer.frame = CGRect(x: leftX, y: controlsY, width: leftW, height: twoRowH)
                    layoutTwoRowControls(width: leftW, buttonSize: s)
                    controlsContainer.alpha = idle ? 0 : 1
                    controlsContainer.isUserInteractionEnabled = !idle

                    let heroY = focus
                        ? (controlsContainer.frame.maxY + heroGap)
                        : max(controlsContainer.frame.maxY + 16, bounds.height - safeBottom - heroH)
                    heroContainer.frame = CGRect(x: leftX, y: heroY, width: leftW, height: heroH)
                    artistLabel.frame = CGRect(x: 0, y: 0, width: leftW, height: 18)
                    titleLabel.frame = CGRect(x: 0, y: 22, width: leftW, height: ceil(titleFit.height))

                    // Right column: tabs + full-height left-aligned lyrics
                    let tabsY = topBar.frame.maxY + 6
                    tabsContainer.frame = CGRect(x: rightX, y: tabsY, width: rightW, height: 28)
                    layoutTabButtons()
                    tabsContainer.alpha = focus ? 0 : 1
                    tabsContainer.isUserInteractionEnabled = !focus

                    let pagerTop = focus ? safeTop : (tabsY + 34)
                    let pagerH = max(120, bounds.height - safeBottom - pagerTop)
                    pagerScrollView.frame = CGRect(x: rightX, y: pagerTop, width: rightW, height: pagerH)
                    pagerScrollView.isScrollEnabled = !focus
                    layoutPagerPages(width: rightW, height: pagerH)
                    pagerScrollView.alpha = 1

                    lyricsView.setTypography(
                        fontSize: focus ? m.focusLyricFontSize : m.restLyricFontSize,
                        bottomControlClearance: 28,
                        animated: animated
                    )
                }
            }

            coverImageView.frame = coverShadowContainer.bounds
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            coverPlaceholderLayer.frame = coverImageView.bounds
            CATransaction.commit()
        }

        if animated {
            focusAnimator?.stopAnimation(true)
            let anim = UIViewPropertyAnimator(
                duration: 0.44,
                timingParameters: UISpringTimingParameters(dampingRatio: 0.86, initialVelocity: .zero)
            )
            anim.addAnimations(applyFrames)
            anim.startAnimation()
            focusAnimator = anim
        } else {
            applyFrames()
        }
    }

    private func layoutTwoRowControls(width: CGFloat, buttonSize s: CGFloat) {
        let pauseW = min(round(s * 2.05), max(s * 1.6, width - s * 2 - 24))
        playPauseButton.frame = CGRect(x: 0, y: 0, width: pauseW, height: s)
        playPauseButton.layer.cornerRadius = s * 0.5
        nextButton.frame = CGRect(x: pauseW + 10, y: 0, width: s, height: s)
        nextButton.layer.cornerRadius = s * 0.5
        modeButton.frame = CGRect(x: width - s, y: 0, width: s, height: s)
        modeButton.layer.cornerRadius = s * 0.5

        let row2Y = s + 10
        let prevS: CGFloat = 44
        prevButton.frame = CGRect(x: 0, y: row2Y, width: prevS, height: prevS)
        prevButton.layer.cornerRadius = prevS * 0.5

        scrubber.showsTimeLabels = true
        scrubber.frame = CGRect(x: prevS + 12, y: row2Y + 8, width: max(60, width - prevS - 12), height: 48)
    }

    private func layoutCompactLandscapeControls(width: CGFloat, buttonSize s: CGFloat) {
        scrubber.showsTimeLabels = false
        scrubber.frame = CGRect(x: 0, y: 0, width: width, height: 22)

        let rowY: CGFloat = 24
        let gap: CGFloat = 8
        let pauseW = max(s * 1.6, min(s * 2.0, width - s * 3 - gap * 3))
        prevButton.frame = CGRect(x: 0, y: rowY, width: s, height: s)
        prevButton.layer.cornerRadius = s * 0.5
        playPauseButton.frame = CGRect(x: s + gap, y: rowY, width: pauseW, height: s)
        playPauseButton.layer.cornerRadius = s * 0.5
        nextButton.frame = CGRect(x: playPauseButton.frame.maxX + gap, y: rowY, width: s, height: s)
        nextButton.layer.cornerRadius = s * 0.5
        modeButton.frame = CGRect(x: width - s, y: rowY, width: s, height: s)
        modeButton.layer.cornerRadius = s * 0.5
    }

    private func layoutTabButtons() {
        var x: CGFloat = 0
        for btn in tabButtons {
            let sz = btn.sizeThatFits(CGSize(width: 140, height: 26))
            btn.frame = CGRect(x: x, y: 0, width: ceil(sz.width) + 4, height: 26)
            x += ceil(sz.width) + 18
        }
    }

    private func layoutPagerPages(width: CGFloat, height: CGFloat) {
        let count = CGFloat(NowPlayingDetailPage.allCases.count)
        pagerScrollView.contentSize = CGSize(width: width * count, height: height)
        lyricsView.frame = CGRect(x: 0, y: 0, width: width, height: height)
        aboutHost?.view.frame = CGRect(x: width, y: 0, width: width, height: height)
        noteHost?.view.frame = CGRect(x: width * 2, y: 0, width: width, height: height)
        if !pagerScrollView.isDragging && !pagerScrollView.isDecelerating {
            pagerScrollView.contentOffset = CGPoint(x: CGFloat(activeTab) * width, y: 0)
        }
    }

    private func layoutPills() {
        var x: CGFloat = 0
        let h: CGFloat = 34
        for pill in [queuePill, devicesPill, writePill] where !pill.isHidden {
            let sz = pill.sizeThatFits(CGSize(width: 180, height: h))
            pill.frame = CGRect(x: x, y: 0, width: ceil(sz.width), height: h)
            x += ceil(sz.width) + 8
        }
    }

    private func updateTabHighlight(progress: CGFloat) {
        let onColor = currentScheme.map { UIColor($0.onSurface) } ?? .white
        for (idx, btn) in tabButtons.enumerated() {
            let sel = NowPlayingPager.selection(of: idx, at: progress)
            let weight = 450 + sel * 250
            btn.titleLabel?.font = YoinFont.uiFont(size: 14, .init(weight: weight))
            btn.setTitleColor(onColor.withAlphaComponent(0.52 + 0.48 * sel), for: .normal)
        }
    }

    // MARK: - Focus & Idle Timer

    private func setFocus(_ focus: Bool) {
        guard focus != isFocus else { return }
        tapImpact.impactOccurred(intensity: 0.55)
        isFocus = focus
        if focus && activeTab != 0 {
            activeTab = 0
            pagerScrollView.setContentOffset(.zero, animated: true)
            updateTabHighlight(progress: 0)
        }
        let playing = model.player.currentTrack != nil ? model.player.isPlaying : model.playback.isPlaying
        idleState.update(isFocus: focus, hasSyncedLyrics: hasSyncedLyrics, isPlaying: playing)
        rescheduleIdleTimer()
        if let scheme = currentScheme {
            auroraView.apply(scheme: scheme, dark: currentDark, focus: focus, animated: true)
        }
        applyLayout(animated: true)
    }

    private func noteUserActivity() {
        if idleState.wakeOnUserInteraction() {
            applyLayout(animated: true)
        }
        rescheduleIdleTimer()
    }

    private func rescheduleIdleTimer() {
        idleTimer?.invalidate()
        idleTimer = nil
        guard idleState.shouldScheduleTimer else { return }
        idleTimer = Timer.scheduledTimer(withTimeInterval: UIKitFocusIdleState.idleDuration, repeats: false) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.idleState.timerFired()
                self.applyLayout(animated: true)
            }
        }
    }

    // MARK: - Actions

    @objc private func handleDismissTap() {
        if isFocus {
            setFocus(false)
            return
        }
        onRequestDismiss()
    }

    @objc private func handleExpandTap() {
        onRequestExpandToFull?()
    }

    @objc private func handleCoverTap() {
        if isPanel {
            onRequestExpandToFull?()
            return
        }
        if idleState.wakeOnUserInteraction() {
            applyLayout(animated: true)
            rescheduleIdleTimer()
            return
        }
        setFocus(!isFocus)
    }

    @objc private func handleFocusWakeTap() {
        if idleState.wakeOnUserInteraction() {
            applyLayout(animated: true)
            rescheduleIdleTimer()
        }
    }

    @objc private func handleAlbumTap() {
        let album = model.playback.album
        guard !album.id.rawId.hasPrefix("song:") else { return }
        onRequestDismiss()
        model.open(album)
    }

    @objc private func handleTabTap(_ sender: UIButton) {
        activeTab = sender.tag
        let targetX = CGFloat(activeTab) * pagerScrollView.bounds.width
        pagerScrollView.setContentOffset(CGPoint(x: targetX, y: 0), animated: true)
        updateTabHighlight(progress: CGFloat(activeTab))
    }

    @objc private func handlePlayPause() {
        tapImpact.impactOccurred(intensity: 0.65)
        noteUserActivity()
        model.player.togglePlayPause()
    }

    @objc private func handleNext() {
        tapImpact.impactOccurred(intensity: 0.55)
        noteUserActivity()
        model.player.next()
    }

    @objc private func handlePrev() {
        tapImpact.impactOccurred(intensity: 0.55)
        noteUserActivity()
        model.player.previous()
    }

    @objc private func handleCycleMode() {
        tapImpact.impactOccurred(intensity: 0.5)
        noteUserActivity()
        model.player.cycleShownPlayMode()
    }

    @objc private func handleQueueTap() {
        let host = UIHostingController(rootView: QueueSheet().environment(model))
        host.modalPresentationStyle = .pageSheet
        if let sheet = host.sheetPresentationController {
            sheet.detents = [.medium(), .large()]
            sheet.prefersGrabberVisible = true
        }
        present(host, animated: true)
    }

    @objc private func handleDevicesTap() {
        if model.player.currentTrack?.provider == SpotifyMapping.provider, let spotify = model.store.spotify, let scheme = currentScheme {
            let host = UIHostingController(
                rootView: SpotifyDevicesSheet(
                    spotify: spotify,
                    scope: model.store.spotifyAccount?.scope,
                    scheme: scheme
                ).environment(model)
            )
            host.modalPresentationStyle = .pageSheet
            if let sheet = host.sheetPresentationController {
                sheet.detents = [.medium(), .large()]
                sheet.prefersGrabberVisible = true
            }
            present(host, animated: true)
        } else {
            if let control = AirPlayRouteTrigger.firstControl(in: airPlayContainer.picker) {
                control.sendActions(for: .touchUpInside)
                control.sendActions(for: .primaryActionTriggered)
            }
        }
    }

    @objc private func handleWriteTap() {
        let snap = model.playback
        let posSec = model.player.progress.positionSec
        let stamp = UIKitWavyScrubberView.formatTime(posSec)
        let alert = UIAlertController(
            title: String(localized: "Write a note"),
            message: "\(snap.track.title) (\(stamp))",
            preferredStyle: .alert
        )
        alert.addTextField { tf in
            tf.placeholder = String(localized: "What stood out at this moment?")
        }
        alert.addAction(UIAlertAction(title: String(localized: "Cancel"), style: .cancel))
        alert.addAction(UIAlertAction(title: String(localized: "Save"), style: .default) { [weak self] _ in
            guard let self, let words = alert.textFields?.first?.text else { return }
            let provider = self.model.player.currentTrack?.provider ?? snap.album.id.provider
            let trackId = self.model.player.currentTrack?.id ?? snap.track.id.rawId
            _ = NotesStore.shared.add(
                provider: provider,
                trackId: trackId,
                content: words,
                positionMs: Int64((posSec * 1000).rounded()),
                title: snap.track.title,
                artist: snap.album.artist
            )
            self.activeTab = 2
            self.pagerScrollView.setContentOffset(CGPoint(x: self.pagerScrollView.bounds.width * 2, y: 0), animated: true)
            self.updateTabHighlight(progress: 2)
        })
        present(alert, animated: true)
    }

    // MARK: - Interactive 1:1 Vertical Dismiss Pan

    @objc private func handleDismissPan(_ g: UIPanGestureRecognizer) {
        guard !isPanel else { return }
        let ty = g.translation(in: view).y
        let vy = g.velocity(in: view).y
        let h = max(view.bounds.height, 400)

        switch g.state {
        case .began:
            dismissAnimator?.stopAnimation(true)
            dismissAnimator = nil
            isDismissDragging = true
            lastDismissTranslation = 0

        case .changed:
            let effectiveY: CGFloat
            if ty >= 0 {
                effectiveY = ty
            } else {
                // Gentle rubber-band when dragging upward past rest.
                effectiveY = -pow(abs(ty), 0.68)
            }
            lastDismissTranslation = effectiveY
            let scale = effectiveY > 0 ? max(0.92, 1 - (effectiveY / h) * 0.08) : 1
            cardContainer.transform = CGAffineTransform(translationX: 0, y: effectiveY).scaledBy(x: scale, y: scale)
            cardContainer.layer.cornerRadius = effectiveY > 0 ? min(44, (effectiveY / 80) * 44) : 0
            if !isFocus {
                model.np.dragChanged(effectiveY)
            }

        case .ended, .cancelled:
            isDismissDragging = false
            let predicted = ty + vy * 0.22
            let shouldDismiss = g.state == .ended && ((ty > 130 && vy > -200) || predicted > 320)
            if shouldDismiss {
                if isFocus {
                    // First pull down in Focus exits Focus cleanly instead of dropping the whole sheet!
                    snapCardBack(velocityY: vy)
                    setFocus(false)
                } else {
                    let closed = model.np.dragEnded(ty, velocity: vy, predicted: predicted)
                    if closed {
                        onRequestDismiss()
                    } else {
                        snapCardBack(velocityY: vy)
                    }
                }
            } else {
                if !isFocus && model.np.dragging {
                    _ = model.np.dragEnded(0, velocity: min(vy, 0), predicted: 0)
                }
                snapCardBack(velocityY: vy)
            }

        default:
            break
        }
    }

    private func snapCardBack(velocityY: CGFloat) {
        let dist = max(1, abs(lastDismissTranslation))
        let v = min(max(-velocityY / dist, -10), 10)
        let anim = UIViewPropertyAnimator(
            duration: 0.40,
            timingParameters: UISpringTimingParameters(dampingRatio: 0.84, initialVelocity: CGVector(dx: 0, dy: v))
        )
        anim.addAnimations {
            self.cardContainer.transform = .identity
            self.cardContainer.layer.cornerRadius = 0
        }
        anim.addCompletion { [weak self] _ in
            self?.dismissAnimator = nil
        }
        anim.startAnimation()
        dismissAnimator = anim
    }

    // MARK: - UIScrollViewDelegate (Horizontal Pager)

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        guard scrollView === pagerScrollView, scrollView.bounds.width > 1 else { return }
        let pageProgress = scrollView.contentOffset.x / scrollView.bounds.width
        updateTabHighlight(progress: pageProgress)
    }

    func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
        guard scrollView === pagerScrollView, scrollView.bounds.width > 1 else { return }
        activeTab = NowPlayingPager.shownTab(position: scrollView.contentOffset.x / scrollView.bounds.width)
        updateTabHighlight(progress: CGFloat(activeTab))
    }

    // MARK: - Explicit UIGestureRecognizerDelegate Arbitration

    func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        if gestureRecognizer === focusWakeTapGesture {
            // ONLY active while Focus controls are hidden by idle! First tap wakes & swallows.
            return isFocus && idleState.isIdle && hasSyncedLyrics
        }
        if gestureRecognizer === dismissPanGesture {
            let loc = dismissPanGesture.location(in: view)
            if ratingBar.alpha > 0.1, ratingBar.convert(ratingBar.bounds, to: view).insetBy(dx: -10, dy: -6).contains(loc) {
                return false
            }
            if scrubber.isScrubbing || scrubber.convert(scrubber.bounds, to: view).insetBy(dx: -8, dy: -12).contains(loc) {
                return false
            }
            let v = dismissPanGesture.velocity(in: view)
            guard abs(v.y) > abs(v.x) * 1.25 else { return false }
            // When dragging inside lyrics, allow dismiss only when lyrics are scrolled to top and dragging down.
            if activeTab == 0, pagerScrollView.convert(pagerScrollView.bounds, to: view).contains(loc) {
                return v.y > 0 && lyricsView.isAtTop
            }
            return v.y > 0 || isDismissDragging
        }
        return true
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
        // Never allow dismiss pan to run simultaneously with horizontal pager or rating bar!
        if gestureRecognizer === dismissPanGesture {
            return false
        }
        return false
    }
}

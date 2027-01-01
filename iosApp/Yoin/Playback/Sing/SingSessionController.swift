import Foundation
import Observation

/// Main-actor observable Sing session mounted on `AppModel.shared.sing`.
///
/// Coordinates:
/// - Track eligibility (`supportsSing`: Subsonic, Plex and local; hidden on Spotify, Apple Music, podcasts)
/// - Cached Lyra `/api/v1/capabilities` probe (5 min TTL) + automatic fallback to on-device `SingCoreMLSeparator`
/// - Zero-popup preparing state (quiet button spinner while original stereo track keeps playing uninterrupted)
/// - Pre-buffered handover via `AVAudioOutput.enterSingMode` → ~0.95s ease-out vocal glide synced with capsule expansion
/// - Smooth ~0.75s ease-in-out vocal rise back to 1.0 before restoring the original stereo stream on exit
/// - Track-change carryover when Sing is already on
@MainActor
@Observable
final class SingSessionController {
    enum Phase: Equatable, Sendable {
        case off
        case preparing
        case active
        case unavailable
        case failed
    }

    private(set) var isEnabled: Bool = false
    private(set) var phase: Phase = .off
    var sliderPosition: Float = SingGainCurve.defaultSlider
    /// Incremented when Sing is enabled from the Cover Long-Press menu so `NowPlayingView` expands to Full-Screen Lyrics.
    private(set) var pendingExpandToLyricsTick: Int = 0
    /// Incremented whenever Sing preparation fails so the button shows a brief non-modal error cue.
    private(set) var failureTick: Int = 0

    var isActive: Bool { phase == .active }
    var isPreparing: Bool { phase == .preparing }

    @ObservationIgnored private var activeTrackKey: String?
    @ObservationIgnored private var prepareTask: Task<Void, Never>?
    /// The output was given this song's stream (`enterSingMode`).
    @ObservationIgnored private var handedOver = false
    @ObservationIgnored private var capabilitiesCache: [String: (enabled: Bool, checkedAt: Date)] = [:]
    @ObservationIgnored private let localSeparator: SingStreamProvider
    @ObservationIgnored private let urlSession: URLSession

    /// Bound by `AppModel` so tests can substitute fake outputs/accounts without touching UIKit.
    @ObservationIgnored var avOutputProvider: () -> AVAudioOutput? = { nil }
    @ObservationIgnored var serverAccountProvider: () -> ServerSession.Account? = { nil }
    @ObservationIgnored var localAudioURLProvider: (PlayableTrack) -> URL? = { track in
        if track.streamURL.isFileURL { return track.streamURL }
        if let offline = OfflineDownloads.shared.localFile(for: track.streamURL) {
            return offline
        }
        return track.streamURL
    }

    init(
        localSeparator: SingStreamProvider = SingCoreMLSeparator(),
        urlSession: URLSession = .shared
    ) {
        self.localSeparator = localSeparator
        self.urlSession = urlSession
    }

    /// True ONLY for self-hosted Subsonic/Lyra, Plex or local tracks. Commercial DRM sources (Spotify, Apple Music) return false.
    func supportsSing(_ track: PlayableTrack?) -> Bool {
        guard let track else { return false }
        return Self.supportsProvider(track.provider)
    }

    static func supportsProvider(_ provider: String) -> Bool {
        provider != SpotifyMapping.provider && provider != AppleMusicMapping.provider
    }

    func toggle(track: PlayableTrack?, openLyrics: Bool = false) {
        if isEnabled {
            exit()
        } else {
            enter(track: track, openLyrics: openLyrics)
        }
    }

    func enter(track: PlayableTrack?, openLyrics: Bool = false) {
        guard let track, supportsSing(track) else {
            phase = .off
            isEnabled = false
            return
        }
        isEnabled = true
        if openLyrics {
            pendingExpandToLyricsTick += 1
        }
        startPreparing(for: track)
    }

    func exit() {
        prepareTask?.cancel()
        prepareTask = nil
        activeTrackKey = nil
        let wasEnabled = isEnabled
        isEnabled = false
        phase = .off
        // Exiting at 100% (right/up overpull dismiss back to original vocals) resets the remembered level
        // back to the default sweet spot (~12% gain) so re-entering Sing audibly lowers vocals again.
        if SingGainCurve.isAtMaximum(sliderPosition) {
            sliderPosition = SingGainCurve.defaultSlider
        }
        guard wasEnabled else { return }
        avOutputProvider()?.exitSingMode()
    }

    #if DEBUG
    /// Screenshots (`-singDemo on|toggle`): Sing's controls as if a song were being sung, no audio involved.
    /// `on`: active from launch; `toggle`: off for 2.5 s, active for 4 s, then off again (the bar's morph both ways).
    func runDemoIfRequested() {
        guard let mode = UserDefaults.standard.string(forKey: "singDemo") else { return }
        if mode == "on" {
            demoActivate()
            return
        }
        Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(2.5))
            self?.demoActivate()
            try? await Task.sleep(for: .seconds(4))
            self?.exit()
        }
    }

    func demoActivate() {
        isEnabled = true
        phase = .active
    }
    #endif

    func setSliderPosition(_ position: Float) {
        let clamped = max(0, min(1, position))
        sliderPosition = clamped
        if isActive {
            avOutputProvider()?.setSingVocalSlider(clamped)
        }
    }

    /// Carry Sing over on track change: new song plays normally until its quad stream is buffered, then glides in.
    func onTrackChanged(_ track: PlayableTrack?) {
        let nextKey = track.map { "\($0.provider):\($0.id)" }
        if nextKey == activeTrackKey {
            // The same song loaded again (repeat one, Retry, picked anew) plays its own stream: Sing goes back in.
            if isEnabled, handedOver, let track, avOutputProvider()?.lacksSing == true { startPreparing(for: track) }
            return
        }
        guard isEnabled else {
            activeTrackKey = nextKey
            return
        }
        guard let track else {
            prepareTask?.cancel()
            prepareTask = nil
            activeTrackKey = nil
            phase = .off
            return
        }
        guard supportsSing(track) else {
            // Commercial DRM song in mixed queue: keep user intent quiet, stay off on this track.
            prepareTask?.cancel()
            prepareTask = nil
            activeTrackKey = nextKey
            phase = .unavailable
            return
        }
        startPreparing(for: track)
    }

    private func startPreparing(for track: PlayableTrack) {
        prepareTask?.cancel()
        let trackKey = "\(track.provider):\(track.id)"
        activeTrackKey = trackKey
        handedOver = false
        phase = .preparing
        if track.provider == PlexSource.provider { return startPreparingPlex(track, trackKey) }

        let localURL = localAudioURLProvider(track)
        let account = serverAccountProvider()
        let songId = Self.rawSubsonicSongId(from: track)

        prepareTask = Task { @MainActor [weak self] in
            guard let self else { return }
            let coordinator: SingCoordinator
            let origin: SingCoordinator.TrackOrigin

            if let account, let baseURL = URL(string: account.baseUrl) {
                let lyraSingReady = await self.probeLyraSingEnabled(account: account, baseURL: baseURL)
                let config = LyraSingServerConfig(
                    baseURL: baseURL,
                    username: account.username,
                    password: account.password
                )
                let remote = LyraSingRemoteClient(config: config, session: self.urlSession)
                coordinator = SingCoordinator(remoteProvider: remote, localProvider: self.localSeparator)
                origin = .lyra(songId: songId, localAudioURL: localURL, serverOnline: lyraSingReady)
            } else {
                coordinator = SingCoordinator(remoteProvider: nil, localProvider: self.localSeparator)
                origin = .navidrome(songId: songId, localAudioURL: localURL)
            }

            for await state in coordinator.prepare(origin: origin) {
                guard !Task.isCancelled, self.isEnabled, self.activeTrackKey == trackKey else { return }
                if self.follow(state, trackKey: trackKey, songId: songId) { return }
            }
        }
    }

    /// A Plex song is separated on this device from what the player has (`PlexSingReader`); no Lyra server is asked.
    private func startPreparingPlex(_ track: PlayableTrack, _ trackKey: String) {
        guard let av = avOutputProvider() else { return failQuietly() }
        let url = track.streamURL
        let reader = PlexSingReader(streams: av.plexStreams) { [weak av] in av?.plexSong(url) }
        let coordinator = SingCoordinator(remoteProvider: nil, localProvider: localSeparator)
        prepareTask = Task { @MainActor [weak self] in
            var next = await reader.awaitDelivery()
            if next == nil, !Task.isCancelled {
                PlayTrace.log("Sing: the player hasn't opened the Plex song")
                self?.failQuietly()
            }
            while let delivery = next {
                next = nil
                for await state in coordinator.prepare(origin: .plex(stemId: delivery.stemId, reading: { try await reader.read(delivery) })) {
                    guard let self, !Task.isCancelled, isEnabled, activeTrackKey == trackKey else { return }
                    // Another song plays, though the screen hasn't said so yet (`onTrackChanged`).
                    if case .ready = state, !reader.isPlaying { return }
                    if case .failed = state, let now = reader.delivery, now != delivery {
                        // The player has turned to the server's mp3 meanwhile: so does Sing.
                        next = now
                        break
                    }
                    if follow(state, trackKey: trackKey, songId: "a Plex song") { return }
                }
            }
        }
    }

    /// True once [state] is the last there is to do.
    private func follow(_ state: SingState, trackKey: String, songId: String) -> Bool {
        switch state {
        case .preparing, .downloadingModel:
            phase = .preparing
            return false
        case .idle:
            return false
        case .ready(let source):
            guard let av = avOutputProvider() else {
                // Preview / headless test fallback: transition directly to active.
                phase = .active
                return true
            }
            // Keep phase == .preparing (button quietly spinning) until pre-buffer handover completes!
            handedOver = true
            av.enterSingMode(
                source: source,
                sliderPosition: sliderPosition,
                onHandoverReady: { [weak self] in
                    guard let self, self.isEnabled, self.activeTrackKey == trackKey else { return }
                    self.phase = .active
                },
                onFailure: { [weak self] in
                    guard let self, self.activeTrackKey == trackKey else { return }
                    self.failQuietly()
                }
            )
        case .unavailable:
            PlayTrace.log("Sing unavailable for \(songId)")
            failQuietly()
        case .needsModelDownload:
            PlayTrace.log("Sing needs model download for \(songId)")
            failQuietly()
        case .failed(let reason):
            PlayTrace.log("Sing failed for \(songId): \(String(describing: reason))")
            failQuietly()
        }
        return true
    }

    private func failQuietly() {
        prepareTask?.cancel()
        prepareTask = nil
        activeTrackKey = nil
        isEnabled = false
        phase = .off
        failureTick += 1
    }

    private static func rawSubsonicSongId(from track: PlayableTrack) -> String {
        if let queryId = AVAudioOutput.songId(track.streamURL), !queryId.isEmpty {
            return queryId
        }
        return track.id
    }

    private func probeLyraSingEnabled(account: ServerSession.Account, baseURL: URL) async -> Bool {
        let key = "\(account.baseUrl)|\(account.username)"
        let now = Date()
        if let cached = capabilitiesCache[key], now.timeIntervalSince(cached.checkedAt) < 300 {
            return cached.enabled
        }
        guard var comps = URLComponents(url: baseURL.appendingPathComponent("api/v1/capabilities"), resolvingAgainstBaseURL: false) else {
            return false
        }
        let cfg = LyraSingServerConfig(baseURL: baseURL, username: account.username, password: account.password)
        comps.queryItems = cfg.authQueryItems()
        guard let url = comps.url else { return false }

        var req = URLRequest(url: url)
        req.timeoutInterval = 4
        do {
            let (data, resp) = try await urlSession.data(for: req)
            guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode),
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                capabilitiesCache[key] = (false, now)
                return false
            }
            let enabled: Bool
            if let singObj = json["sing"] as? [String: Any], let flag = singObj["enabled"] as? Bool {
                enabled = flag
            } else if let flag = json["sing"] as? Bool {
                enabled = flag
            } else if let caps = json["capabilities"] as? [String: Any],
                      let singObj = caps["sing"] as? [String: Any],
                      let flag = singObj["enabled"] as? Bool {
                enabled = flag
            } else {
                enabled = false
            }
            capabilitiesCache[key] = (enabled, now)
            return enabled
        } catch {
            return false
        }
    }
}

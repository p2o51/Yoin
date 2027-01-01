import AVFoundation
import os

/// [AudioOutput] on an AVQueuePlayer: the current item plus one preloaded
/// next item, so the hand-over at a song's end needs no new request.
@MainActor
final class AVAudioOutput: AudioOutput {
    weak var events: AudioOutputEvents?

    private var player = AVQueuePlayer()
    private var current: AVPlayerItem?
    private var next: AVPlayerItem?
    private var nextURL: URL?
    private let singMixer = SingQuadDownmixer(initialGain: 1.0)
    private var singActive = false
    /// Non-nil while `current` is playing a 4-channel Quad AAC Sing stream (`I + g*V`).
    /// Kept loaded at `g = 1.0` after exiting Sing so exit has zero audio gap and re-entry is instant.
    private var singLoadedSource: SingQuadSource?
    private var singOriginalURL: URL?
    private var singPrebufferTask: Task<Void, Never>?
    private var singExitTask: Task<Void, Never>?
    private var singStandbyPlayer: AVPlayer?
    /// The Plex song the quad stream took over from: how the player had it.
    private var singPlex: PlexSongItem?
    /// Where the listener went while the quad stream was taking over.
    private var singSought: Double?
    /// Each item's stream URL (a cached asset's own URL is the cache's, not the stream's).
    private var itemURLs: [ObjectIdentifier: URL] = [:]
    private var timeObserver: Any?
    private var observations: [NSKeyValueObservation] = []
    private var itemObservations: [NSKeyValueObservation] = []
    private var endObservers: [NSObjectProtocol] = []
    private var nextObservation: NSKeyValueObservation?
    private var replayGainObserver: NSObjectProtocol?
    /// Where Plex songs come from. An mp3 the server makes on the way can't be sought in: a seek opens it anew there
    /// (`reopen`), and the clock counts from where it begins (`PlexSongItem.baseSec`).
    var plexStreams: PlexSongStreams = .shared
    /// The sound is wanted: an item opened anew goes on by itself.
    private var wantsPlay = false
    /// Where a Plex song was last opened anew for a failure: it must play on before it is helped again.
    private var helpedAt: Double?
    static let log = Logger(subsystem: "com.gpo.yoin", category: "player")

    /// A stream URL as it may be logged (Android PlayTrace.describe): the scheme, the endpoint and the
    /// song / delivery parameters, never the server's address, the credentials (`u`, `t`, `s`, `p`,
    /// `apiKey`) or anything unknown. The exported log goes to whoever the listener sends it to.
    nonisolated static func describe(_ url: URL) -> String {
        let safe: Set<String> = ["id", "maxBitRate", "format", "timeOffset", "estimateContentLength"]
        guard let c = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return "<url>" }
        let items = (c.queryItems ?? []).filter { safe.contains($0.name) }
            .map { "\($0.name)=\($0.value ?? "")" }.joined(separator: "&")
        let endpoint = c.path.split(separator: "/").last.map(String.init) ?? ""
        return "\(c.scheme ?? "")://…/\(endpoint)" + (items.isEmpty ? "" : "?" + items)
    }

    init() {
        configurePlayer(player)
        attachPlayerObservers(to: player)
        // Volume leveling changed: the song playing and the one preloaded follow at once (Android #139).
        replayGainObserver = NotificationCenter.default.addObserver(forName: ReplayGainSettings.changed, object: nil,
                                                                    queue: .main) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                let activeItems = [self.singLoadedSource != nil ? nil : self.current, self.next].compactMap { $0 }
                for item in activeItems { self.applyGain(item) }
            }
        }
    }

    private func configurePlayer(_ p: AVQueuePlayer) {
        p.actionAtItemEnd = .advance
        p.automaticallyWaitsToMinimizeStalling = true
        // `-silentAudio YES`: play muted (silent QA runs; the clock still advances).
        p.isMuted = LaunchConfig.silentAudio
    }

    private func detachPlayerObservers(from p: AVQueuePlayer) {
        if let obs = timeObserver {
            p.removeTimeObserver(obs)
            timeObserver = nil
        }
        observations.removeAll()
    }

    private func attachPlayerObservers(to p: AVQueuePlayer) {
        // ≤ 4 Hz: the progress UI and the scrobble clock are all that read it.
        timeObserver = p.addPeriodicTimeObserver(
            forInterval: CMTime(value: 1, timescale: 4), queue: .main
        ) { [weak self] time in
            MainActor.assumeIsolated {
                guard let self, self.player === p, self.player.currentItem != nil else { return }
                self.events?.outputTimeDidChange(self.songTime(time))
            }
        }
        observations = [
            p.observe(\.timeControlStatus, options: [.new]) { [weak self] player, _ in
                let waiting = player.timeControlStatus == .waitingToPlayAtSpecifiedRate
                Task { @MainActor in
                    guard let self, self.player === player else { return }
                    self.events?.outputIsBufferingDidChange(waiting)
                }
            },
            p.observe(\.currentItem, options: [.new]) { [weak self] player, _ in
                Task { @MainActor in
                    guard let self, self.player === player else { return }
                    self.currentItemDidChange()
                }
            },
        ]
    }

    /// The song id a stream URL names (Subsonic `id`); nil for other services.
    nonisolated static func songId(_ url: URL) -> String? {
        URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "id" }?.value
    }

    /// ReplayGain as the item's audio mix (per item, so the preloaded next song has its own). Unity: no mix.
    private func applyGain(_ item: AVPlayerItem) {
        // Spatial audio for 5.1 / 7.1 files only; stereo songs are never changed (Android #139).
        item.allowedAudioSpatializationFormats = ReplayGainSettings.shared.spatializeMultichannel ? .multichannel : []
        guard let url = itemURLs[ObjectIdentifier(item)] ?? (item.asset as? AVURLAsset)?.url else { return }
        let gain = ReplayGainSettings.shared.applied(songId: Self.songId(url))
        guard gain.linear < 0.999 else { item.audioMix = nil; return }
        let asset = item.asset
        Task { @MainActor [weak item] in
            guard let tracks = try? await asset.loadTracks(withMediaType: .audio), let track = tracks.first,
                  let item else { return }
            let params = AVMutableAudioMixInputParameters(track: track)
            params.setVolume(Float(gain.linear), at: .zero)
            let mix = AVMutableAudioMix()
            mix.inputParameters = [params]
            item.audioMix = mix
            PlayTrace.log(String(format: "AV gain %.1f dB%@", gain.db, gain.peakLimited ? " (peak)" : ""))
        }
    }

    var currentTimeSec: Double { songTime(player.currentTime()) }

    /// Where the current song is when the player's own clock says [time].
    private func songTime(_ time: CMTime) -> Double {
        let sec = time.seconds.isFinite ? time.seconds : 0
        let told = sec + (current?.plex?.baseSec ?? 0)
        guard let beginning, beginning.item === current else { return told }
        return max(told, beginning.sec)
    }

    /// The song on its way to where it was asked to begin. The player's clock may still say 0, and whoever asked then
    /// (Sing taking over, a pause) would go on from the song's very start.
    private var beginning: (item: AVPlayerItem, sec: Double)?

    /// [item] plays from [sec] on, sought before it has made a sound.
    private func begin(_ item: AVPlayerItem, at sec: Double) {
        beginning = (item, sec)
        item.seek(to: CMTime(seconds: sec, preferredTimescale: 600)) { [weak self, weak item] finished in
            Task { @MainActor in
                guard let self, finished, let item, self.beginning?.item === item else { return }
                self.beginning = nil
            }
        }
    }

    /// The same counted from the song's beginning, where the engine keeps the stream's place in it (a transcode opened
    /// anew at `timeOffset`): what Sing's file, the whole song, is sought by.
    private func wholeSongTime(_ time: CMTime) -> Double {
        max(0, songTime(time) + (events?.outputStreamStartSec() ?? 0))
    }

    func load(_ url: URL, next nextURL: URL?, startSec: Double) {
        PlayTrace.log("AV load \(Self.describe(url))")
        leaveSing(for: url)
        replaceItems(url, next: nextURL, startSec: startSec)
    }

    func reopen(_ url: URL, next nextURL: URL?, at sec: Double) {
        // Sing's file, taking over right now, goes to that place too instead of being dropped.
        guard singPrebufferTask != nil else { return load(url, next: nextURL, startSec: 0) }
        PlayTrace.log("AV reopen \(Self.describe(url)) at \(Int(sec)), Sing on its way")
        singSought = sec
        replaceItems(url, next: nextURL, startSec: 0)
    }

    private func replaceItems(_ url: URL, next nextURL: URL?, startSec: Double) {
        helpedAt = nil
        beginning = nil
        player.removeAllItems()
        let item = makeItem(url, startSec: startSec)
        current = item
        // A Plex song begins there by itself.
        if startSec > 0, item.plex == nil { begin(item, at: startSec) }
        player.insert(item, after: nil)
        observeCurrent(item)
        next = nil
        self.nextURL = nil
        preload(nextURL)
        // Never the URLs themselves: a Subsonic stream URL carries u/t/s, enough to sign in as the user.
        Self.log.info("load \(Self.describe(url), privacy: .public) next=\(nextURL.map(Self.describe) ?? "-", privacy: .public)")
    }

    func preload(_ url: URL?) {
        if let next, let plex = next.plex, plex.url == url, plex.pin == plexStreams.pin(plex.song) { return }
        if let next { player.remove(next) }
        next = nil
        nextURL = url
        guard let url, let current else { return }
        let item = makeItem(url)
        if player.canInsert(item, after: current) {
            player.insert(item, after: current)
            next = item
            watchPreloaded(item)
        }
    }

    func play() { PlayTrace.log("AV play"); wantsPlay = true; player.play() }
    func pause() { PlayTrace.log("AV pause"); wantsPlay = false; player.pause() }

    func seek(to sec: Double) {
        singSought = sec
        if let plex = current?.plex, plex.state != .file { return reopen(plex, at: sec) }
        // Sought before it began: it begins there instead.
        if let item = beginning?.item { beginning = item === current ? (item, sec) : nil }
        player.seek(to: CMTime(seconds: sec, preferredTimescale: 600),
                    toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] finished in
            Task { @MainActor in
                guard let self else { return }
                if finished { self.beginning = nil }
                self.events?.outputTimeDidChange(self.currentTimeSec)
            }
        }
    }

    func stop() {
        PlayTrace.log("AV stop")
        leaveSing(for: nil)
        wantsPlay = false
        player.pause()
        player.removeAllItems()
        current = nil
        next = nil
        nextURL = nil
        beginning = nil
        itemObservations = []
        nextObservation = nil
    }

    // MARK: - Sing 4-channel quad playback

    /// A song is loaded, and Sing's stream neither plays in its place nor is about to: a load dropped it.
    var lacksSing: Bool { current != nil && !singActive && singPrebufferTask == nil }

    /// Another song, or none, plays from here on; or the same one from its own stream again.
    private func leaveSing(for url: URL?) {
        cancelSingTransitions()
        singActive = false
        singLoadedSource = nil
        singOriginalURL = url
        singPlex = nil
        singMixer.setVocalGain(1.0, rampSeconds: 0)
    }

    /// The Plex song at [url] as the player has it, also while Sing's stream plays in its place; nil when another plays.
    func plexSong(_ url: URL) -> PlexSongItem? {
        guard let item = current?.plex ?? singPlex, let song = PlexUrls.song(of: url), item.song == song else { return nil }
        return item
    }

    private func cancelSingTransitions() {
        singPrebufferTask?.cancel()
        singPrebufferTask = nil
        singExitTask?.cancel()
        singExitTask = nil
        singStandbyPlayer?.pause()
        singStandbyPlayer?.replaceCurrentItem(with: nil)
        singStandbyPlayer = nil
    }

    private static func bufferedAheadSeconds(for item: AVPlayerItem, at positionSec: Double) -> Double {
        let ranges = item.loadedTimeRanges.map(\.timeRangeValue)
        var maxEnd = positionSec
        for range in ranges {
            let start = range.start.seconds
            let end = (range.start + range.duration).seconds
            if start.isFinite, end.isFinite, start <= positionSec + 0.5, end > maxEnd {
                maxEnd = end
            }
        }
        return max(0, maxEnd - positionSec)
    }

    /// Pre-buffers a 4-channel Quad AAC Sing stream (`[I_L, I_R, V_L, V_R]`) on a muted incoming player
    /// while the original stereo track keeps playing uninterrupted, crossfades seamlessly at `g = 1.0`
    /// (zero silence gap, zero lyric time jump), invokes `onHandoverReady`, and smoothly glides vocals
    /// down along `.easeOutCubic` over `~0.95 s`.
    func enterSingMode(
        source: SingQuadSource,
        sliderPosition: Float = SingGainCurve.defaultSlider,
        onHandoverReady: (@MainActor () -> Void)? = nil,
        onFailure: (@MainActor () -> Void)? = nil
    ) {
        cancelSingTransitions()
        if singOriginalURL == nil, let cur = current {
            singOriginalURL = itemURLs[ObjectIdentifier(cur)] ?? (cur.asset as? AVURLAsset)?.url
        }

        // Fast path: this track's quad.m4a is already the live item (e.g. re-entering Sing on the same song).
        // Zero player swap, zero gap — just glide vocals down smoothly!
        if singLoadedSource == source, current != nil {
            singActive = true
            onHandoverReady?()
            singMixer.setSliderPosition(
                sliderPosition,
                rampSeconds: SingGainCurve.cutInRampSeconds,
                curve: .easeOutCubic
            )
            PlayTrace.log("AV Sing re-engaged seamlessly (slider=\(Int((sliderPosition * 100).rounded()))%)")
            return
        }

        let asset = AVURLAsset(url: source.url)
        let isLocal = source.url.isFileURL

        singPrebufferTask = Task { @MainActor [weak self] in
            guard let self else { return }
            var adoptedIncoming = false
            defer {
                if !Task.isCancelled { self.singPrebufferTask = nil }
                if !adoptedIncoming {
                    self.singStandbyPlayer?.pause()
                    self.singStandbyPlayer?.replaceCurrentItem(with: nil)
                }
                self.singStandbyPlayer = nil
            }

            let tracks = try? await asset.loadTracks(withMediaType: .audio)
            guard !Task.isCancelled else { return }
            guard let track = tracks?.first else {
                PlayTrace.log("AV Sing track load failed")
                onFailure?()
                return
            }

            // Lock mixer at unity (1.0 = exact original stereo mix) BEFORE creating the tap/item so cut-in is inaudible.
            self.singMixer.setVocalGain(1.0, rampSeconds: 0)
            guard let mix = SingQuadAudioTap.makeAudioMix(for: track, mixer: self.singMixer) else {
                PlayTrace.log("AV Sing tap attach failed")
                onFailure?()
                return
            }

            let liveItem = AVPlayerItem(asset: asset)
            liveItem.preferredForwardBufferDuration = 30
            // Quad Sing channels are [I_L, I_R, V_L, V_R], never spatialized surround.
            liveItem.allowedAudioSpatializationFormats = []
            liveItem.audioMix = mix

            let incoming = AVQueuePlayer(playerItem: liveItem)
            self.configurePlayer(incoming)
            incoming.automaticallyWaitsToMinimizeStalling = false
            incoming.volume = 0
            self.singStandbyPlayer = incoming

            // Wait for the incoming item to become ready (and buffered ahead for remote HTTP streams)
            // while the original stereo track keeps playing uninterrupted.
            let deadline = ProcessInfo.processInfo.systemUptime + 8.0
            while !Task.isCancelled {
                if liveItem.status == .failed {
                    PlayTrace.log("AV Sing prebuffer failed: \(liveItem.error?.localizedDescription ?? "unknown")")
                    onFailure?()
                    return
                }
                if liveItem.status == .readyToPlay {
                    if isLocal {
                        break
                    }
                    let ahead = Self.bufferedAheadSeconds(for: liveItem, at: self.wholeSongTime(self.player.currentTime()))
                    if liveItem.isPlaybackLikelyToKeepUp || ahead >= 2.0 {
                        break
                    }
                }
                if ProcessInfo.processInfo.systemUptime >= deadline {
                    if liveItem.status == .readyToPlay { break }
                    PlayTrace.log("AV Sing prebuffer timed out")
                    onFailure?()
                    return
                }
                try? await Task.sleep(for: .milliseconds(25))
            }
            guard !Task.isCancelled else { return }

            let wasPlaying = self.player.rate > 0
            let wantedPlay = self.wantsPlay
            self.singSought = nil

            if wasPlaying {
                // Schedule `incoming` on the shared host clock (`setRate(_:time:atHostTime:)`) after seeking
                // + prerolling a ~0.45 s lead ahead of `oldPlayer`, so CoreAudio launches `incoming` in
                // sub-millisecond phase lock with `oldPlayer` (zero stutter, zero double-echo, zero lyric jump).
                let oldPlayer = self.player
                var synced = false
                for _ in 0..<2 {
                    let leadSec: Double = 0.45
                    self.singSought = nil
                    // The song's own time: an mp3's clock may count from the middle of the song.
                    let targetSec = self.wholeSongTime(oldPlayer.currentTime()) + leadSec
                    let targetTime = CMTime(seconds: targetSec, preferredTimescale: 600)
                    await incoming.seek(to: targetTime, toleranceBefore: .zero, toleranceAfter: .zero)
                    guard !Task.isCancelled else { return }
                    _ = await incoming.preroll(atRate: 1.0)
                    guard !Task.isCancelled else { return }

                    let nowHost = CMClockGetTime(CMClockGetHostTimeClock())
                    let waitSec = targetTime.seconds - self.wholeSongTime(oldPlayer.currentTime())
                    if waitSec >= 0.05 && waitSec <= 1.2 {
                        let launchHost = CMTimeAdd(
                            nowHost,
                            CMTime(seconds: waitSec, preferredTimescale: 1_000_000_000)
                        )
                        incoming.setRate(1.0, time: targetTime, atHostTime: launchHost)
                        let sleepMs = max(0, Int((waitSec * 1000.0).rounded()))
                        if sleepMs > 0 {
                            try? await Task.sleep(for: .milliseconds(sleepMs))
                        }
                        // Sought meanwhile: once more, from there.
                        if self.singSought == nil {
                            synced = true
                            break
                        }
                        incoming.pause()
                    }
                }
                guard !Task.isCancelled else { return }
                if !synced {
                    let pos = self.singSought ?? self.wholeSongTime(oldPlayer.currentTime())
                    self.singSought = nil
                    await incoming.seek(
                        to: CMTime(seconds: pos, preferredTimescale: 600),
                        toleranceBefore: .zero,
                        toleranceAfter: .zero
                    )
                    guard !Task.isCancelled else { return }
                    incoming.play()
                }

                // Crisp 60 ms micro-crossfade at unity vocal gain (1.0) while both players are phase-locked.
                let steps = 6
                for step in 1...steps {
                    guard !Task.isCancelled else {
                        oldPlayer.volume = 1
                        return
                    }
                    let t = Float(step) / Float(steps)
                    incoming.volume = t
                    oldPlayer.volume = 1 - t
                    try? await Task.sleep(for: .milliseconds(10))
                }
                incoming.volume = 1
                oldPlayer.volume = 0
            } else {
                let initialPos = self.wholeSongTime(self.player.currentTime())
                if initialPos > 0 {
                    await incoming.seek(
                        to: CMTime(seconds: initialPos, preferredTimescale: 600),
                        toleranceBefore: .zero,
                        toleranceAfter: .zero
                    )
                }
                guard !Task.isCancelled else { return }
                incoming.volume = 1
            }
            guard !Task.isCancelled else { return }

            // Atomically adopt `incoming` as `self.player` now that its clock matches the live playhead
            // (so `timeObserver` never emits 0.0 and lyrics never jump).
            let oldPlayer = self.player
            adoptedIncoming = true
            self.singStandbyPlayer = nil
            self.detachPlayerObservers(from: oldPlayer)
            oldPlayer.pause()
            oldPlayer.removeAllItems()
            self.singPlex = self.current?.plex
            self.singPlex?.close()

            incoming.automaticallyWaitsToMinimizeStalling = true
            self.player = incoming
            self.current = liveItem
            self.singLoadedSource = source
            self.singActive = true
            self.events?.outputDidTakeWholeSong()
            self.attachPlayerObservers(to: incoming)
            self.observeCurrent(liveItem)
            let nextURL = self.nextURL
            self.next = nil
            self.nextURL = nil
            self.preload(nextURL)
            // What the listener did in the meantime.
            if let sec = self.singSought { self.seek(to: sec) }
            if self.wantsPlay != wantedPlay { self.wantsPlay ? incoming.play() : incoming.pause() }

            // Expand UI capsule and glide vocals smoothly from 1.0 → target over ~0.95 s.
            onHandoverReady?()
            self.singMixer.setSliderPosition(
                sliderPosition,
                rampSeconds: SingGainCurve.cutInRampSeconds,
                curve: .easeOutCubic
            )
            PlayTrace.log("AV Sing active (slider=\(Int((sliderPosition * 100).rounded()))%)")
        }
    }

    /// Adjusts real-time vocal level (`0.0 ... 1.0`) with a click-free 20 ms linear gain ramp.
    func setSingVocalSlider(_ position: Float) {
        guard singActive else { return }
        singMixer.setSliderPosition(position, rampSeconds: SingGainCurve.smoothingWindowSeconds, curve: .linear)
    }

    /// Smoothly raises vocals back to `1.0` (`~0.75 s`, `.easeInOut`) without tearing down the live
    /// quad stream (`I + 1.0 * V == original stereo`), eliminating exit silence gaps, premature ramp
    /// cutoff, and lyric jumps. Normal stereo resumes automatically on the next track.
    func exitSingMode(originalURL: URL? = nil, completion: (@MainActor () -> Void)? = nil) {
        _ = originalURL
        singPrebufferTask?.cancel()
        singPrebufferTask = nil
        singExitTask?.cancel()
        singExitTask = nil
        singStandbyPlayer?.pause()
        singStandbyPlayer?.replaceCurrentItem(with: nil)
        singStandbyPlayer = nil

        guard singActive else {
            completion?()
            return
        }

        singActive = false
        singMixer.setVocalGain(1.0, rampSeconds: SingGainCurve.cutOutRampSeconds, curve: .easeInOut)
        PlayTrace.log("AV Sing exiting smoothly (gliding vocals back to 1.0)")
        completion?()
    }

    // MARK: -

    private func makeItem(_ url: URL, startSec: Double = 0, pin: PlexSongStreams.Pin? = nil) -> AVPlayerItem {
        // A Subsonic stream reads through the disk cache (Data/Cache): stored
        // as it plays, played offline once held.
        let plex = PlexSongItem(url: url, startSec: startSec, pin: pin, streams: plexStreams)
        let item = AVPlayerItem(asset: plex?.makeAsset() ?? CachedAudio.asset(for: url))
        if let plex { follow(plex, item) }
        // Buffer ahead a little so the preloaded item is ready at the hand-over.
        item.preferredForwardBufferDuration = 30
        itemURLs[ObjectIdentifier(item)] = url
        if itemURLs.count > 8 { itemURLs = itemURLs.filter { [current, next].compactMap { $0 }.map(ObjectIdentifier.init).contains($0.key) } }
        applyGain(item)
        return item
    }

    /// Status, duration and end-of-item for whichever item is current.
    private func observeCurrent(_ item: AVPlayerItem) {
        let id = ObjectIdentifier(item)
        itemObservations = [
            item.observe(\.status, options: [.new]) { [weak self] item, _ in
                let failed = item.status == .failed
                let error = item.error
                Task { @MainActor in
                    guard let self, failed, self.isCurrent(id) else { return }
                    self.tell(error, String(localized: "unknown error"), of: item)
                }
            },
            item.observe(\.duration, options: [.new]) { [weak self] item, _ in
                let sec = item.duration.seconds
                Task { @MainActor in
                    // The length of a Plex mp3 is the server's to say.
                    guard let self, self.isCurrent(id), sec.isFinite, (self.current?.plex ?? self.singPlex)?.state ?? .file == .file
                    else { return }
                    self.events?.outputDurationDidChange(sec)
                }
            },
        ]
        for o in endObservers { NotificationCenter.default.removeObserver(o) }
        endObservers = [
            NotificationCenter.default.addObserver(
                forName: AVPlayerItem.failedToPlayToEndTimeNotification, object: item, queue: .main
            ) { [weak self, weak item] note in
                let error = note.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error
                MainActor.assumeIsolated {
                    guard let self, let item, self.isCurrent(id) else { return }
                    self.tell(error, String(localized: "playback stopped"), of: item)
                }
            },
        ]
    }

    private func isCurrent(_ id: ObjectIdentifier) -> Bool {
        current.map(ObjectIdentifier.init) == id
    }

    /// AVQueuePlayer moved on by itself: to the preloaded item, or past the last one.
    private func currentItemDidChange() {
        let now = player.currentItem
        guard now !== current else { return }
        // The player goes past an item that failed on its own; what comes of that is the engine's to say (`report`).
        if let current, current.status == .failed { return }
        if let now, now === next {
            leaveSing(for: itemURLs[ObjectIdentifier(now)] ?? (now.asset as? AVURLAsset)?.url)
            current = now
            next = nil
            nextURL = nil
            nextObservation = nil
            helpedAt = nil
            observeCurrent(now)
            Self.log.info("advanced to preloaded item")
            events?.outputDidAdvanceToPreloaded()
        } else if now == nil, current != nil, let url = nextURL {
            // It couldn't be preloaded: it gets its chance now, and its failure is heard of.
            leaveSing(for: url)
            let item = makeItem(url)
            current = item
            nextURL = nil
            helpedAt = nil
            player.insert(item, after: nil)
            observeCurrent(item)
            events?.outputDidAdvanceToPreloaded()
        } else if now == nil, current != nil {
            leaveSing(for: nil)
            current = nil
            itemObservations = []
            Self.log.info("reached end of queue")
            events?.outputDidReachEnd()
        }
    }

    // MARK: - Plex

    private func follow(_ plex: PlexSongItem, _ item: AVPlayerItem) {
        item.plex = plex
        plex.onOpened = { [weak self, weak item] plex in
            guard let self, let item else { return }
            if plex.state == .file, plex.startSec > 0 { begin(item, at: plex.startSec) }
            if item === current, let sec = plex.durationSec { events?.outputDurationDidChange(sec) }
        }
        plex.onEndKnown = { [weak item] sec in
            item?.forwardPlaybackEndTime = CMTime(seconds: sec, preferredTimescale: 44_100)
        }
    }

    /// The song playing now from [sec] on, as another stream; what comes after it stays preloaded.
    private func reopen(_ plex: PlexSongItem, at sec: Double, pin: PlexSongStreams.Pin? = nil) {
        guard let old = current else { return }
        PlayTrace.log("AV reopen \(Self.describe(plex.url)) at \(Int(sec))")
        let item = makeItem(plex.url, startSec: sec, pin: pin ?? plex.pin)
        current = item
        if player.currentItem === old, old.status != .failed, player.canInsert(item, after: old) {
            player.insert(item, after: old)
            player.advanceToNextItem()
        } else {
            player.removeAllItems()
            player.insert(item, after: nil)
            if let next, player.canInsert(next, after: item) { player.insert(next, after: item) }
        }
        plex.close()
        observeCurrent(item)
        if wantsPlay { player.play() }
        events?.outputTimeDidChange(sec)
    }

    /// Passes the current item's failure on to the engine.
    private func tell(_ error: Error?, _ otherwise: String, of item: AVPlayerItem) {
        guard let (message, network) = report(error, otherwise) else { return }
        Self.log.error("item failed: \(PlayTrace.maskHosts(message), privacy: .public) network=\(network)")
        // A transcode opened partway in is AVFoundation's to fetch, and it doesn't say what the server said.
        guard let url = (item.asset as? AVURLAsset)?.url, url.scheme?.hasPrefix("http") == true else {
            events?.outputDidFail(message, network: network)
            return
        }
        Task { @MainActor in
            let refusal = await CachedAudio.refusal(of: url)
            guard self.current === item else { return }
            self.events?.outputDidFail(refusal?.localizedDescription ?? message,
                                       network: refusal.map(PlaybackFailureKind.isNetwork) ?? network)
        }
    }

    /// What the engine is told of the current item's failure; nil when a Plex song goes on by another stream instead.
    private func report(_ played: Error?, _ otherwise: String) -> (message: String, network: Bool)? {
        // What the server said, over what AVFoundation makes of it.
        let error = current.flatMap { CachedAudio.failure(of: $0.asset) } ?? played
        guard let plex = current?.plex else {
            return (error?.localizedDescription ?? otherwise, PlaybackFailureKind.isNetwork(error))
        }
        // The song's own record of it comes a little after its bytes stop.
        let refused = plex.error ?? error as? PlexError
        let at = currentTimeSec
        if helpedAt.map({ at > $0 + 1 }) ?? true {
            // The server sends it another way now, or AVFoundation can't read the file as it is.
            if plex.mustReopen || (plex.state == .file && refused == nil && !PlaybackFailureKind.isNetwork(error)) {
                helpedAt = at
                reopen(plex, at: at, pin: plex.mustReopen ? nil : plexStreams.pin(plex.song, converted: true))
                return nil
            }
        }
        return (refused?.localizedDescription ?? error?.localizedDescription ?? otherwise, PlaybackFailureKind.isNetwork(refused ?? error))
    }

    /// AVQueuePlayer drops an item that failed before its turn, and the queue would end there: it is tried again then.
    private func watchPreloaded(_ item: AVPlayerItem) {
        nextObservation = item.observe(\.status, options: [.new]) { [weak self] item, _ in
            guard item.status == .failed else { return }
            Task { @MainActor in
                guard let self, self.next === item else { return }
                self.player.remove(item)
                self.next = nil
            }
        }
    }
}

extension AVPlayerItem {
    private nonisolated(unsafe) static var plexKey: UInt8 = 0

    /// The Plex song it plays; nil for every other source.
    @MainActor
    fileprivate(set) var plex: PlexSongItem? {
        get { objc_getAssociatedObject(self, &Self.plexKey) as? PlexSongItem }
        set { objc_setAssociatedObject(self, &Self.plexKey, newValue, .OBJC_ASSOCIATION_RETAIN_NONATOMIC) }
    }
}

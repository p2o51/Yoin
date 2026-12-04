import AVFoundation
import Foundation

/// URL streams (Subsonic / Navidrome, any HTTP or file URL) on an AVQueuePlayer. FLAC, ALAC, AAC,
/// MP3 and WAV decode natively. The next [lookahead] items are kept enqueued so AVQueuePlayer
/// preloads them and moves on without a gap ("gapless-ish": no sample-accurate trimming of encoder
/// padding). Everything runs on the main actor.
@MainActor
final class AVEngine {
    static let shared = AVEngine()

    private let player = AVQueuePlayer()
    private let lookahead = 2
    private var urls: [URL] = []
    private var generation: Int64 = 0
    private var active = false
    private var endedEmitted = false
    /// Segment index of each enqueued item.
    private var indexOf: [ObjectIdentifier: Int] = [:]
    private var itemObservers: [ObjectIdentifier: NSKeyValueObservation] = [:]
    private var highestQueued = -1
    private var playerObservers: [NSKeyValueObservation] = []
    private var lastEmitted = ""
    private lazy var ticker = MainTicker(interval: 0.5) { [weak self] in self?.tick(force: false) }

    private init() {
        player.actionAtItemEnd = .advance
        player.automaticallyWaitsToMinimizeStalling = true
        playerObservers.append(player.observe(\.currentItem, options: [.new]) { [weak self] _, _ in
            onMain { self?.currentItemChanged() }
        })
        playerObservers.append(player.observe(\.timeControlStatus, options: [.new]) { [weak self] _, _ in
            onMain { self?.tick(force: true) }
        })
        NotificationCenter.default.addObserver(
            forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main
        ) { [weak self] note in
            let item = note.object as? AVPlayerItem
            MainActor.assumeIsolated { self?.itemEnded(item) }
        }
        NotificationCenter.default.addObserver(
            forName: AVPlayerItem.failedToPlayToEndTimeNotification, object: nil, queue: .main
        ) { [weak self] note in
            let item = note.object as? AVPlayerItem
            let err = note.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error
            MainActor.assumeIsolated { self?.itemFailed(item, err) }
        }
    }

    func setQueue(_ items: [String], start: Int, positionMs: Int64, autoplay: Bool, generation gen: Int64) {
        generation = gen
        let parsed = items.map { URL(string: $0) }
        if let bad = parsed.firstIndex(where: { $0 == nil }) {
            emit(.error, ["\(Engine.av.rawValue)", "\(gen)", "\(bad)", "not a URL"])
        }
        urls = parsed.map { $0 ?? URL(string: "about:blank")! }
        rebuild(from: max(0, min(start, urls.count - 1)), positionMs: positionMs, autoplay: autoplay)
    }

    private func rebuild(from start: Int, positionMs: Int64, autoplay: Bool) {
        player.pause()
        player.removeAllItems()
        indexOf.removeAll()
        itemObservers.removeAll()
        highestQueued = start - 1
        endedEmitted = false
        lastEmitted = ""
        active = !urls.isEmpty
        guard active else { return }
        fill(current: start)
        if positionMs > 0 {
            player.currentItem?.seek(
                to: CMTime(value: positionMs, timescale: 1000),
                toleranceBefore: .zero, toleranceAfter: .zero, completionHandler: nil
            )
        }
        if autoplay { player.play() }
        ticker.start()
        tick(force: true)
    }

    /// Enqueues items up to [current] + lookahead.
    private func fill(current: Int) {
        let last = min(urls.count - 1, current + lookahead)
        guard highestQueued < last else { return }
        for i in (highestQueued + 1)...last {
            let item = AVPlayerItem(asset: AVURLAsset(url: urls[i]))
            let key = ObjectIdentifier(item)
            indexOf[key] = i
            let gen = generation
            itemObservers[key] = item.observe(\.status, options: [.new]) { [weak self] item, _ in
                guard item.status == .failed else { return }
                let message = item.error.map { describe($0) } ?? "item failed"
                onMain {
                    guard let self, self.generation == gen else { return }
                    emit(.error, ["\(Engine.av.rawValue)", "\(gen)", "\(i)", message])
                }
            }
            player.insert(item, after: nil)
        }
        highestQueued = last
    }

    private func currentIndex() -> Int {
        guard let item = player.currentItem else { return -1 }
        return indexOf[ObjectIdentifier(item)] ?? -1
    }

    private func currentItemChanged() {
        guard active else { return }
        let i = currentIndex()
        if i >= 0 { fill(current: i) }
        tick(force: true)
    }

    private func itemEnded(_ item: AVPlayerItem?) {
        guard active, let item, let i = indexOf[ObjectIdentifier(item)] else { return }
        if i == urls.count - 1, !endedEmitted {
            endedEmitted = true
            tick(force: true)
            emit(.ended, ["\(Engine.av.rawValue)", "\(generation)"])
        }
    }

    private func itemFailed(_ item: AVPlayerItem?, _ error: Error?) {
        guard active, let item, let i = indexOf[ObjectIdentifier(item)] else { return }
        emit(.error, ["\(Engine.av.rawValue)", "\(generation)", "\(i)", error.map { describe($0) } ?? "playback failed"])
    }

    func play() {
        guard active else { return }
        if endedEmitted || player.currentItem == nil {
            // Finished: start the segment again from its last item.
            rebuild(from: max(0, urls.count - 1), positionMs: 0, autoplay: true)
            return
        }
        player.play()
    }

    func pause() {
        player.pause()
        tick(force: true)
    }

    func stop() {
        active = false
        player.pause()
        player.removeAllItems()
        indexOf.removeAll()
        itemObservers.removeAll()
        urls = []
        ticker.stop()
    }

    func skip(to index: Int) {
        guard active, urls.indices.contains(index) else { return }
        let cur = currentIndex()
        if index == cur + 1, player.items().count > 1 {
            player.advanceToNextItem()
            player.play()
        } else {
            rebuild(from: index, positionMs: 0, autoplay: true)
        }
    }

    func seek(toMs positionMs: Int64) {
        guard active, player.currentItem != nil else { return }
        player.seek(
            to: CMTime(value: max(0, positionMs), timescale: 1000),
            toleranceBefore: .zero, toleranceAfter: .zero
        ) { [weak self] _ in
            onMain { self?.tick(force: true) }
        }
    }

    /// Keeps the current item and removes the ones queued after it: it becomes the segment's last, so its
    /// end sends `ended`.
    func endAfterCurrent() {
        guard active, let current = player.currentItem else { return }
        let cur = currentIndex()
        guard cur >= 0 else { return }
        for item in player.items() where item !== current {
            player.remove(item)
            let key = ObjectIdentifier(item)
            indexOf[key] = nil
            itemObservers[key] = nil
        }
        urls = Array(urls.prefix(cur + 1))
        highestQueued = cur
    }

    func setVolume(_ v: Float) {
        player.volume = max(0, min(1, v))
    }

    private func tick(force: Bool) {
        guard active else { return }
        let playing = player.timeControlStatus != .paused
        let index = currentIndex()
        let pos = player.currentItem != nil ? ms(player.currentTime().seconds) : 0
        var dur: Int64 = -1
        if let d = player.currentItem?.duration, d.isNumeric { dur = ms(d.seconds) }
        let id = index >= 0 ? urls[index].absoluteString : ""
        let key = "\(playing)|\(index)|\(dur)"
        // Position flows every tick while playing; otherwise only on a change.
        guard force || playing || key != lastEmitted else { return }
        lastEmitted = key
        emit(.state, [
            "\(Engine.av.rawValue)", "\(generation)", playing ? "1" : "0",
            "\(index)", "\(max(0, pos))", "\(dur)", redactQuery(id),
        ])
    }

    /// Subsonic stream URLs carry auth params; the JVM only needs the path to tell items apart.
    private func redactQuery(_ url: String) -> String {
        url.split(separator: "?", maxSplits: 1).first.map(String.init) ?? url
    }
}

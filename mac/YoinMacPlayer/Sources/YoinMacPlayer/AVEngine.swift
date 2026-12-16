import AVFoundation
import Foundation

/// URL streams (Subsonic / Navidrome, any HTTP or file URL) on an AVQueuePlayer. FLAC, ALAC, AAC,
/// MP3 and WAV decode natively. The next [lookahead] items are kept enqueued so AVQueuePlayer
/// preloads them and moves on without a gap ("gapless-ish": no sample-accurate trimming of encoder
/// padding). Everything runs on the main actor.
///
/// Queue edits (insert / remove / move, always after the current item) change the segment's URL list, then
/// re-line the enqueued items after the current one: the ones still in place stay (with what they preloaded), the
/// rest are removed and the window is filled again — the current item is never touched.
///
/// Repeat one ([setRepeatOne]) keeps a second item for the same song enqueued right after the current one, so
/// AVQueuePlayer preloads it and moves onto it without a gap; when it becomes current the engine sends `looped`
/// and enqueues the next copy. Turning repeat one on or off mid-song only changes what is enqueued after it.
@MainActor
final class AVEngine {
    static let shared = AVEngine()

    /// A separate player for checks (AVEngineCheck): the app uses [shared].
    static func forTesting() -> AVEngine { AVEngine() }

    let player = AVQueuePlayer()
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
    /// Repeat one: the current song is enqueued again after itself ([loopCopies]) instead of what follows.
    private(set) var repeatOne = false
    /// Items made to play the current song again (repeat one), by identity.
    private var loopCopies: Set<ObjectIdentifier> = []
    /// Times the current song started over by itself under repeat one (for checks; each one sends `looped`).
    private(set) var loops = 0
    /// Volume leveling: each song's ReplayGain as its item's audio mix (ReplayGain.swift).
    let replayGain = ReplayGainTable()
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
        defer { debugQueue("set queue from \(start)") }
        if let bad = parsed.firstIndex(where: { $0 == nil }) {
            emit(.error, ["\(Engine.av.rawValue)", "\(gen)", "\(bad)", "not a URL"])
        }
        urls = parsed.map { $0 ?? URL(string: "about:blank")! }
        // A new queue starts without repeat one; the JVM turns it on again after loading a repeat-one segment.
        repeatOne = false
        rebuild(from: max(0, min(start, urls.count - 1)), positionMs: positionMs, autoplay: autoplay)
    }

    private func rebuild(from start: Int, positionMs: Int64, autoplay: Bool) {
        player.pause()
        player.removeAllItems()
        indexOf.removeAll()
        itemObservers.removeAll()
        loopCopies.removeAll()
        highestQueued = start - 1
        endedEmitted = false
        lastEmitted = ""
        active = !urls.isEmpty
        guard active else { return }
        fill(current: start)
        if repeatOne { resyncTail() }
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
            player.insert(makeItem(i), after: nil)
        }
        highestQueued = last
    }

    /// A player item for segment index [i], indexed and watched for failure.
    private func makeItem(_ i: Int) -> AVPlayerItem {
        let item = AVPlayerItem(asset: AVURLAsset(url: urls[i]))
        replayGain.apply(to: item, url: urls[i])
        let key = ObjectIdentifier(item)
        indexOf[key] = i
        let gen = generation
        itemObservers[key] = item.observe(\.status, options: [.new]) { [weak self] item, _ in
            guard item.status == .failed else { return }
            let message = itemErrorMessage(item.error)
            onMain {
                // The item's index now (queue edits move it).
                guard let self, self.generation == gen, let at = self.indexOf[key] else { return }
                emit(.error, ["\(Engine.av.rawValue)", "\(gen)", "\(at)", message])
            }
        }
        return item
    }

    private func currentIndex() -> Int {
        guard let item = player.currentItem else { return -1 }
        return indexOf[ObjectIdentifier(item)] ?? -1
    }

    private func currentItemChanged() {
        guard active else { return }
        let i = currentIndex()
        if let item = player.currentItem, loopCopies.remove(ObjectIdentifier(item)) != nil {
            // Repeat one: the copy of the song took over from it without a gap.
            loops += 1
            emit(.looped, ["\(Engine.av.rawValue)", "\(generation)"])
        }
        if i >= 0 { if repeatOne { resyncTail() } else { fill(current: i) } }
        debugQueue("now at \(i)")
        tick(force: true)
    }

    private func itemEnded(_ item: AVPlayerItem?) {
        guard active, let item, let i = indexOf[ObjectIdentifier(item)] else { return }
        // Repeat one with its copy enqueued: AVQueuePlayer moves onto it, nothing ends.
        if repeatOne, player.items().contains(where: { loopCopies.contains(ObjectIdentifier($0)) }) { return }
        if i == urls.count - 1, !endedEmitted {
            endedEmitted = true
            tick(force: true)
            emit(.ended, ["\(Engine.av.rawValue)", "\(generation)"])
        }
    }

    private func itemFailed(_ item: AVPlayerItem?, _ error: Error?) {
        guard active, let item, let i = indexOf[ObjectIdentifier(item)] else { return }
        emit(.error, ["\(Engine.av.rawValue)", "\(generation)", "\(i)", itemErrorMessage(error)])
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
        repeatOne = false
        player.pause()
        player.removeAllItems()
        indexOf.removeAll()
        itemObservers.removeAll()
        loopCopies.removeAll()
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
        repeatOne = false
        for item in player.items() where item !== current {
            player.remove(item)
            let key = ObjectIdentifier(item)
            indexOf[key] = nil
            itemObservers[key] = nil
            loopCopies.remove(key)
        }
        urls = Array(urls.prefix(cur + 1))
        highestQueued = cur
    }

    // MARK: Queue edits

    /// Inserts [items] so the first is segment index [index] (after the current item).
    func insert(_ items: [String], at index: Int) {
        guard active, !items.isEmpty else { return }
        let at = max(0, min(index, urls.count))
        let parsed = items.map { URL(string: $0) ?? URL(string: "about:blank")! }
        urls.insert(contentsOf: parsed, at: at)
        remap { $0 >= at ? $0 + parsed.count : $0 }
        endedEmitted = false
        resyncTail()
        debugQueue("insert at \(at)")
    }

    /// Removes [count] items from segment index [index]; the current item stays.
    func remove(at index: Int, count: Int) {
        guard active, count > 0, index >= 0, index < urls.count else { return }
        let end = min(urls.count, index + count)
        let cur = currentIndex()
        if cur >= index && cur < end { return }
        urls.removeSubrange(index..<end)
        let n = end - index
        remap { i in i < index ? i : (i >= end ? i - n : nil) }
        resyncTail()
        debugQueue("remove \(index)+\(n)")
    }

    /// Replaces the segment from [index] on (after the current item) with [items] in one step — a play-mode change's
    /// new order. The items already enqueued for the start of it stay while their URLs match (an unchanged next song
    /// keeps what it preloaded, so its hand-over stays gapless); the rest leave and the window is filled again.
    func replace(from index: Int, with items: [String]) {
        guard active else { return }
        let cur = currentIndex()
        guard cur >= 0 else { return }
        let at = max(cur + 1, min(index, urls.count))
        let parsed = items.map { URL(string: $0) ?? URL(string: "about:blank")! }
        var keep = 0
        while at + keep < urls.count, keep < parsed.count, urls[at + keep] == parsed[keep] { keep += 1 }
        urls.replaceSubrange(at..<urls.count, with: parsed)
        remap { i in i < at + keep ? i : nil }
        endedEmitted = false
        resyncTail()
        debugQueue("replace from \(at) (kept \(keep))")
    }

    /// Repeat one on or off mid-song (a play-mode change): on, the song is enqueued again right after itself and
    /// AVQueuePlayer plays into it without a gap; off, that copy leaves and the segment's next items are enqueued. The
    /// current item is never touched.
    func setRepeatOne(_ on: Bool) {
        guard active, on != repeatOne else { repeatOne = on; return }
        repeatOne = on
        endedEmitted = false
        resyncTail()
        debugQueue("repeat one \(on ? "on" : "off")")
    }

    /// Moves segment item [from] so it ends at [to] (both after the current item).
    func move(from: Int, to: Int) {
        guard active, urls.indices.contains(from), urls.indices.contains(to), from != to else { return }
        let cur = currentIndex()
        guard from != cur, to != cur else { return }
        urls.insert(urls.remove(at: from), at: to)
        remap { i in
            if i == from { return to }
            if from < to, i > from, i <= to { return i - 1 }
            if to < from, i >= to, i < from { return i + 1 }
            return i
        }
        resyncTail()
        debugQueue("move \(from)→\(to)")
    }

    /// YOIN_AV_DEBUG=1: after each edit, the segment's song ids (the `id` parameter only — URLs carry auth) and the
    /// segment indexes AVQueuePlayer holds, current first.
    private func debugQueue(_ what: String) {
        guard ProcessInfo.processInfo.environment["YOIN_AV_DEBUG"] != nil else { return }
        let songIds = urls.map { u in
            URLComponents(url: u, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "id" }?.value ?? u.lastPathComponent
        }
        say("av \(what): segment \(songIds) enqueued \(enqueuedIndices)")
    }

    /// The segment's URLs (for checks).
    var segmentURLs: [String] { urls.map(\.absoluteString) }

    /// Segment indexes of what AVQueuePlayer holds, current first (for checks).
    var enqueuedIndices: [Int] { player.items().map { indexOf[ObjectIdentifier($0)] ?? -1 } }

    /// New segment indexes for the enqueued items (nil: the item left the queue).
    private func remap(_ f: (Int) -> Int?) {
        for (key, i) in indexOf {
            if let n = f(i) { indexOf[key] = n } else { indexOf[key] = -1 }
        }
    }

    /// Lines AVQueuePlayer's items after the current one up with the segment again: the next [lookahead] indexes in
    /// order, keeping each item already enqueued for its index (and what it preloaded), making the missing ones and
    /// removing the rest. The current item is left alone.
    private func resyncTail() {
        guard let current = player.currentItem, let cur = indexOf[ObjectIdentifier(current)], cur >= 0 else { return }
        var queued = Array(player.items().drop(while: { $0 !== current }).dropFirst())
        func drop(_ item: AVPlayerItem) {
            let key = ObjectIdentifier(item)
            player.remove(item)
            indexOf[key] = nil
            itemObservers[key] = nil
            loopCopies.remove(key)
        }
        if repeatOne {
            // One copy of the song right after it (kept with what it preloaded); nothing else.
            let copy = queued.first.flatMap { loopCopies.contains(ObjectIdentifier($0)) ? $0 : nil }
            queued.filter { $0 !== copy }.forEach(drop)
            if copy == nil {
                let item = makeItem(cur)
                loopCopies.insert(ObjectIdentifier(item))
                player.insert(item, after: current)
            }
            indexOf = indexOf.filter { $0.value >= 0 }
            highestQueued = cur
            return
        }
        let last = min(urls.count - 1, cur + lookahead)
        let window = (cur + 1)...max(cur + 1, last)
        var after: AVPlayerItem = current
        if last >= cur + 1 {
            for d in (cur + 1)...last {
                // Items that no longer belong ahead of [d] go.
                while let first = queued.first {
                    let i = indexOf[ObjectIdentifier(first)] ?? -1
                    if i == d || (i > d && window.contains(i)) { break }
                    drop(first)
                    queued.removeFirst()
                }
                if let first = queued.first, indexOf[ObjectIdentifier(first)] == d {
                    after = first
                    queued.removeFirst()
                } else {
                    let item = makeItem(d)
                    player.insert(item, after: after)
                    after = item
                }
            }
        }
        queued.forEach(drop)
        indexOf = indexOf.filter { $0.value >= 0 }
        highestQueued = max(cur, last)
    }

    /// New ReplayGain table ("id\tlinear" lines): the items enqueued now (the one playing included) follow at once, as
    /// on Android and iOS.
    func setGains(_ lines: [String]) {
        replayGain.replace(lines)
        for item in player.items() {
            guard let i = indexOf[ObjectIdentifier(item)], urls.indices.contains(i) else { continue }
            replayGain.apply(to: item, url: urls[i])
        }
    }

    /// Sing on: every item enqueued now (the one playing included) and every item made from now on carries the live tap
    /// (SingLiveTap). Off: items made from now on don't; the ones that have it keep it, passing the audio through
    /// untouched, so turning Sing off never reconfigures the playing item.
    func setSingArmed(_ on: Bool) {
        let was = SingTapControl.shared.armed
        SingTapControl.shared.armed = on
        guard on, !was else { return }
        for item in player.items() {
            guard let i = indexOf[ObjectIdentifier(item)], urls.indices.contains(i) else { continue }
            replayGain.apply(to: item, url: urls[i])
        }
    }

    /// The playing item's tap, if it has one (the status line, checks).
    var currentSingTap: SingTapContext? { player.currentItem.flatMap(SingLiveTap.context(of:)) }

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

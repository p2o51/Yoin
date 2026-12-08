import Foundation
import os

/// The rules of Android's `LyricsLoadCoordinator` (YOI-48) that iOS's lyrics loader (`NowPlayingData`, the
/// app-wide memory every Now Playing and Focus read) and its shell-scoped prefetch (`LyricsPrefetchHost`)
/// follow, kept pure so they are tested on their own:
/// - the next `maxPrefetch` queue items are fetched one after another, after a `settle` pause (skipping through
///   a queue or reshuffling it fetches nothing);
/// - a new plan (the song or the queue ahead changed) cancels the prefetches it no longer wants, unless the
///   playing song or another screen joined them;
/// - a song whose prefetch found nothing isn't prefetched again for `missRetry`;
/// - memory keeps the `memoryKept` most recently used songs' lyrics (the playing song and the wanted ones are
///   never dropped); the lyrics-user store on disk (Android's Room `lyrics_cache`) stays underneath.
enum LyricsPrefetch {
    /// How many upcoming queue items are prefetched (Android `MAX_PREFETCH`).
    static let maxPrefetch = 2
    /// Songs whose lyrics stay in memory (Android `MEMORY_KEPT`).
    static let memoryKept = 8
    /// The pause before prefetching (Android `PREFETCH_SETTLE_MS`).
    static let settle: Duration = .seconds(2)
    /// A prefetch that came back empty isn't asked again for this long (Android `MISS_RETRY_MS`).
    static let missRetry: TimeInterval = 10 * 60

    /// Debug-level lines under the `YoinLyrics` category (Android's debug-only `YoinLyrics` tag):
    /// `lyrics prefetch start/done/skip/cancel` and `lyrics shown … fromCache`.
    static let log = Logger(subsystem: "com.gpo.yoin", category: "YoinLyrics")

    /// The queue positions whose lyrics are worth fetching before they play, in play order: the song
    /// auto-advance plays next, then the one after it (wrapping under repeat-all). Nothing under repeat-one or
    /// while Spotify plays its own song (Spotify, not the parked queue, decides what follows; the host reads
    /// Spotify's queue for that case). iOS's queue is already in play order (shuffled when shuffle is on).
    static func candidateIndices(count: Int, currentIndex: Int?, repeatMode: RepeatMode, external: Bool,
                                 limit: Int = maxPrefetch) -> [Int] {
        guard !external, repeatMode != .one, let current = currentIndex, current < count, count > 1 else { return [] }
        var out: [Int] = []
        var i = current
        while out.count < limit {
            i += 1
            if i >= count {
                guard repeatMode == .all else { break }
                i = 0
            }
            if i == current { break }
            out.append(i)
        }
        return out
    }

    /// The songs (keys) a plan prefetches: distinct, never the playing one, at most `limit`, in order.
    static func wanted(_ keys: [String], current: String?, limit: Int = maxPrefetch) -> [String] {
        var seen = Set<String>()
        return Array(keys.filter { $0 != current && seen.insert($0).inserted }.prefix(limit))
    }

    /// Whether a song whose last prefetch found nothing at `missedAt` may be prefetched again.
    static func mayPrefetchAfterMiss(missedAt: Date?, now: Date) -> Bool {
        guard let missedAt else { return true }
        return now.timeIntervalSince(missedAt) >= missRetry
    }

    /// The prefetches a new plan cancels: running ones it no longer wants, unless they are the playing song's
    /// or someone else (the playing song's own load, another screen) joined them.
    static func cancellations(running: Set<String>, wanted: Set<String>, current: String?,
                              joined: Set<String>) -> Set<String> {
        running.filter { !wanted.contains($0) && $0 != current && !joined.contains($0) }
    }

    /// The keys to drop from memory, oldest first, so at most `kept` remain; `protected` ones (the playing song,
    /// the wanted ones, loads still running) stay whatever their age. `order` is least recently used first.
    static func evictions(order: [String], protected: Set<String>, kept: Int = memoryKept) -> [String] {
        var excess = order.count - kept
        guard excess > 0 else { return [] }
        var out: [String] = []
        for key in order where excess > 0 && !protected.contains(key) {
            out.append(key)
            excess -= 1
        }
        return out
    }

    /// `order` with `key` moved to its end (most recently used).
    static func touching(_ order: [String], _ key: String) -> [String] {
        order.filter { $0 != key } + [key]
    }
}

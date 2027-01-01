import Foundation

/// What the engine needs from an audio renderer. `AVAudioOutput` is the real
/// one (AVQueuePlayer); tests drive a fake so queue logic runs without audio.
///
/// The output holds at most two items: the current one and a preloaded next
/// one. When the current item ends and a next one is loaded the output moves
/// to it by itself (gapless-ish) and reports `didAdvanceToPreloaded`; with no
/// next item it reports `didReachEnd`.
@MainActor
protocol AudioOutput: AnyObject {
    var events: AudioOutputEvents? { get set }
    /// Replaces everything: [current] starts loading at [startSec], [next] is preloaded.
    func load(_ current: URL, next: URL?, startSec: Double)
    /// The song playing now from [sec] on, as another stream ([current], a transcode opened there): a seek, no new
    /// start. Its clock counts from its own beginning.
    func reopen(_ current: URL, next: URL?, at sec: Double)
    /// Swaps only the preloaded next item (nil drops it).
    func preload(_ next: URL?)
    func play()
    func pause()
    func seek(to sec: Double)
    /// Drops every item.
    func stop()
    var currentTimeSec: Double { get }
    /// Next / previous on a song the output plays that isn't the engine's (see
    /// `outputExternalTrackDidChange`): the player that owns it skips.
    func skipExternal(forward: Bool)
    /// Shuffle or repeat changed in the engine (an output whose player keeps its own modes, Spotify
    /// playing an album or playlist as itself, follows them).
    func playModesDidChange(shuffle: Bool, repeatMode: RepeatMode)
    /// Said right before each load: why it happens. Spotify only opens the Spotify app for the
    /// listener's (audit 11-15 #8), and keeps a speaker it plays on for all but a new queue (#21).
    func nextLoad(_ kind: OutputLoadKind)
}

/// Why the engine loads a song.
enum OutputLoadKind: Equatable, Sendable {
    /// A queue started from a page (play(queue:)).
    case newQueue
    /// The listener moved within the queue: Next, Previous, a row, Retry, Play after the end.
    case listener
    /// The engine moved on by itself: a song's end, a skip after an error.
    case auto

    var byListener: Bool { self != .auto }
}

extension AudioOutput {
    func reopen(_ current: URL, next: URL?, at sec: Double) { load(current, next: next, startSec: 0) }
    func skipExternal(forward: Bool) {}
    func playModesDidChange(shuffle: Bool, repeatMode: RepeatMode) {}
    func nextLoad(_ kind: OutputLoadKind) {}
}

/// Callbacks from an [AudioOutput], all on the main actor.
@MainActor
protocol AudioOutputEvents: AnyObject {
    /// ≤ 4 Hz while playing, plus once after every seek.
    func outputTimeDidChange(_ sec: Double)
    func outputDurationDidChange(_ sec: Double)
    func outputIsBufferingDidChange(_ buffering: Bool)
    /// The current item finished and the preloaded next one took over.
    func outputDidAdvanceToPreloaded()
    /// The current item finished with nothing preloaded.
    func outputDidReachEnd()
    /// The current item could not be loaded or stopped with an error. [network]: the connection or the
    /// server failed (not the song), so the next song would fail the same way.
    func outputDidFail(_ message: String, network: Bool)
    /// Paused or played from outside the app's own controls (the lock
    /// screen of a player that owns its remote commands, e.g. MusicKit).
    func outputPlayingDidChangeExternally(_ playing: Bool)
    /// Shuffle or repeat changed in the player that owns the sound (the Spotify app); nil: unchanged.
    func outputPlayModesDidChangeExternally(shuffle: Bool?, repeatMode: RepeatMode?)
    /// The player that owns the sound plays a song that isn't the engine's (picked in Spotify, here or
    /// on the device Yoin drives): shown as now playing while the engine's queue stays parked; nil when
    /// the engine's own song is back. [positionSec] and [playing] are that song's.
    func outputExternalTrackDidChange(_ track: PlayableTrack?, positionSec: Double, playing: Bool)
    /// The songs auto-advance plays after the current one, in order (wrapping on repeat all, the current
    /// song again on repeat one), at most [limit]: what a player that carries on by itself is handed.
    func outputUpcoming(limit: Int) -> [URL]
    /// The player that owns the sound moved on by itself past what the engine knows (Spotify ran
    /// through its list while iOS suspended Yoin): the engine takes [url] as current, nothing loaded.
    /// false: not in the queue.
    func outputDidJump(to url: URL) -> Bool
    /// The queue as the output may compare it: stream URLs in play order, whether the listener
    /// queued any of them, and the play modes.
    func outputQueueSnapshot() -> OutputQueueSnapshot
    /// The output found the current song playing after it reported a failure for it (Spotify played
    /// the start after all): the failure is cleared and the engine follows the output's state.
    func outputDidRecover(playing: Bool)
    /// The current song finished and the output carries on with nothing: the engine starts its next
    /// itself (or ends, when the queue has none). Not "the whole queue ran out" (outputDidReachEnd).
    func outputCurrentDidFinish()
    /// Where in its song the stream the output was given begins (a transcode opened at `timeOffset`).
    func outputStreamStartSec() -> Double
    /// The output plays the whole song from its own file now (Sing), whatever stream it was given: its clock is the
    /// song's, and it is sought in like any file.
    func outputDidTakeWholeSong()
}

struct OutputQueueSnapshot: Equatable {
    var urls: [URL] = []
    var userQueued = false
    var shuffle = false
    var repeatMode: RepeatMode = .all
    /// Where the current song is in [urls] (a song can be in a playlist twice).
    var currentIndex: Int?
}

extension AudioOutputEvents {
    func outputPlayModesDidChangeExternally(shuffle: Bool?, repeatMode: RepeatMode?) {}
    func outputExternalTrackDidChange(_ track: PlayableTrack?, positionSec: Double, playing: Bool) {}
    func outputUpcoming(limit: Int) -> [URL] { [] }
    func outputDidJump(to url: URL) -> Bool { false }
    func outputQueueSnapshot() -> OutputQueueSnapshot { OutputQueueSnapshot() }
    func outputDidRecover(playing: Bool) {}
    func outputCurrentDidFinish() { outputDidReachEnd() }
    func outputStreamStartSec() -> Double { 0 }
    func outputDidTakeWholeSong() {}

    /// A failure of the song itself.
    func outputDidFail(_ message: String) { outputDidFail(message, network: false) }
}

/// Errors that mean "can't reach the server", not "this song is broken": offline, timeouts, DNS, TLS,
/// lost connections, and the server refusing the sign-in (401 / 403). The engine holds playback on such a failure; any
/// other is this song's own, and the next one plays.
enum PlaybackFailureKind {
    static func isNetwork(_ error: Error?) -> Bool {
        guard let error else { return false }
        if let cache = error as? AudioCacheError, case .http(let status) = cache { return status == 401 || status == 403 }
        if let plex = error as? PlexError {
            return switch plex.kind {
            case .unauthorized, .unreachable, .noSecureConnection: true
            // One song the server stumbles over isn't the server's end.
            case .http: plex.isTransient && plex.httpStatus != 500
            default: plex.isTransient
            }
        }
        let ns = error as NSError
        if ns.domain == NSURLErrorDomain {
            return [NSURLErrorNotConnectedToInternet, NSURLErrorTimedOut, NSURLErrorCannotFindHost,
                    NSURLErrorCannotConnectToHost, NSURLErrorNetworkConnectionLost, NSURLErrorDNSLookupFailed,
                    NSURLErrorInternationalRoamingOff, NSURLErrorDataNotAllowed, NSURLErrorSecureConnectionFailed,
                    NSURLErrorUserAuthenticationRequired].contains(ns.code)
        }
        if let underlying = ns.userInfo[NSUnderlyingErrorKey] as? Error { return isNetwork(underlying) }
        return false
    }
}

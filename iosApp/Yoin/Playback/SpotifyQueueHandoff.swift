import Foundation

/// How this iPhone's Spotify is moved from one song playing alone onto the album or playlist the listener
/// started in Yoin (YOI-156). A wake (`authorizeAndPlayURI`) takes one uri and no index, and a play(uri)
/// is one song too: after it Spotify goes on through that song's album or its own recommendations. Once
/// App Remote is connected, `playItem:skipToTrackIndex:` starts the album or playlist at the song.
///
/// The decisions only; SpotifyAudioOutput carries them out, unless `SpotifyAudioOutput.contextStartEnabled`
/// is turned off.
enum SpotifyHandoff {
    /// The album or playlist to play, from which of its items.
    struct Move: Equatable, Sendable {
        var uri: String
        var index: Int
        /// The queue is that album or playlist in its order, so Spotify runs it by itself. False: Yoin's
        /// queue differs (shuffled, edited, or songs Yoin queued are still in Spotify's queue); Yoin goes on
        /// handing its next song near each song's end, and the album or playlist is only what Spotify falls
        /// back on when Yoin can't.
        var exact: Bool
    }

    /// Where [item] is in [plan]. The song's own place in the queue tells two copies of it apart; a queue
    /// that no longer follows the plan takes the first copy. Nil: the plan doesn't have the song.
    static func move(plan: SpotifyContextPlan, item: SpotifyAudioOutput.Item, snapshot: OutputQueueSnapshot,
                     queuedInSpotify: Bool) -> Move? {
        let follows = plan.follows(snapshot) && !snapshot.shuffle
        let own = follows ? snapshot.currentIndex.flatMap { plan.trackIds.indices.contains($0) && plan.trackIds[$0] == item.trackId ? $0 : nil } : nil
        guard let at = own ?? plan.trackIds.firstIndex(of: item.trackId), plan.indices.indices.contains(at) else { return nil }
        return Move(uri: plan.uri, index: plan.indices[at], exact: follows && !queuedInSpotify)
    }

    enum Step: Equatable {
        case go(Move)
        /// Not at this song (the log says why); the next song's start asks again.
        case hold(String)
        /// Nothing to do.
        case none
    }

    /// Whether the song now playing is moved onto [move]. Only near its start: the move starts the song over
    /// and seeks back, a short gap that later on would cut into it.
    static func step(_ move: Move?, contextActive: Bool, under: String?, refused: Bool, handedNext: Bool,
                     positionSec: Double) -> Step {
        guard let move, !contextActive else { return .none }
        if !move.exact, under == move.uri { return .none }
        if refused { return .hold("Spotify didn't take this album or playlist before") }
        // The next is in Spotify's queue already: it would play from there and again from the playlist.
        if handedNext { return .hold("the next song is already in Spotify's queue") }
        if positionSec > earlySec { return .hold("the song is \(Int(positionSec)) s in; at the next song's start") }
        return .go(move)
    }

    /// How far into a song it may still be moved (the whole of [wakeWindowSec], and the start itself).
    static let earlySec: Double = 30
    /// Under this the moved song just plays from its start; past it the song goes back to where it was.
    static let seekMinSec: Double = 2
    /// How long a context start may take to be seen playing the song; past it the song is played alone.
    static let settleSec: Double = 3
    /// A state without a context, or still on another song, is waited on this long after Spotify's answer.
    static let doubtSec: Double = 1.2
    static let checkGapMs = 150
    /// The checks before a move (the account, the device, Spotify's own queue) are waited on this long.
    static let askSec: Double = 1

    /// What Spotify plays after a context start.
    enum Landing: Equatable {
        case landed
        /// The song plays, but not from the album or playlist.
        case alone
        /// Another song plays (a changed playlist, a free account).
        case elsewhere(String)
        /// Spotify said no, or nothing within [settleSec].
        case refused(String)
        /// It said yes, but the song isn't playing after [settleSec].
        case stalled
        /// A newer start or a pause got in before anything was sent.
        case dropped
    }

    /// One state read after Spotify took the context start, [sinceAnswerSec] later; nil: read again.
    /// [isSong]: the state is on the song wanted. [paused]: it is paused though the listener wants it playing.
    static func landing(isSong: Bool, uri: String, paused: Bool, contextURI: String?, wanted: String,
                        sinceAnswerSec: Double) -> Landing? {
        guard !uri.isEmpty else { return nil }
        guard isSong else { return sinceAnswerSec >= doubtSec ? .elsewhere(uri) : nil }
        guard !paused else { return nil }
        if let contextURI { return isContext(contextURI, wanted) ? .landed : nil }
        return sinceAnswerSec >= doubtSec ? .landed : nil
    }

    /// `spotify:playlist:<id>`, or the older `spotify:user:<name>:playlist:<id>`.
    static func isContext(_ uri: String?, _ wanted: String) -> Bool {
        guard let uri else { return false }
        return uri.split(separator: ":").suffix(2) == wanted.split(separator: ":").suffix(2)
    }

    /// Spotify already plays the queue's next songs by itself (an album's song started alone goes on through
    /// its album): nothing to move. [upcoming] empty: the last song.
    static func alreadyFollows(spotifys: [String], upcoming: [String]) -> Bool {
        let n = min(3, spotifys.count, upcoming.count)
        return upcoming.isEmpty || (n > 0 && spotifys.prefix(n) == upcoming.prefix(n))
    }

    // MARK: The listener staying in Spotify after the jump

    /// How long Yoin asks iOS to keep it running after it opened Spotify (iOS gives about 30 s).
    static let wakeWindowSec: Double = 25
    /// How long the handback has before Yoin connects by itself from the background.
    static let handbackSec: Double = 3
}

/// The first answer of [ask], or nil past [sec] (App Remote may never answer a request whose connection went).
@MainActor
func answer<T: Sendable>(within sec: Double, _ ask: (@escaping @MainActor (T?) -> Void) -> Void) async -> T? {
    await withCheckedContinuation { (cont: CheckedContinuation<T?, Never>) in
        var waiting: CheckedContinuation<T?, Never>? = cont
        let end: @MainActor (T?) -> Void = { value in
            waiting?.resume(returning: value)
            waiting = nil
        }
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(sec))
            end(nil)
        }
        ask(end)
    }
}

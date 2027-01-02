import Foundation

/// What a song in the queue can lack when whoever queued it knew only its id and name (an Inbox entry, an old answer
/// kept without its cover). The names of these are all a log line may say: never a title or an id.
enum SongDetail: String, CaseIterable, Sendable {
    case title, artist, album, cover, length
}

extension PlayableTrack {
    /// The details this song lacks. An Inbox entry's own audio is what its file says, no service knows more of it.
    var missingDetails: [SongDetail] {
        guard !isTemporary else { return [] }
        return SongDetail.allCases.filter {
            switch $0 {
            case .title: title.isUnsaid
            case .artist: artist.isUnsaid
            case .album: album.isUnsaid
            case .cover: coverURL == nil
            case .length: durationSec <= 0
            }
        }
    }

    /// This song with what it lacks taken from [known], the same song as its service tells it. What is there stays, and
    /// so do the id and the stream: the sound goes on.
    func filled(from known: PlayableTrack) -> PlayableTrack {
        var t = self
        if t.title.isUnsaid { t.title = known.title }
        if t.artist.isUnsaid { t.artist = known.artist }
        if t.album.isUnsaid { t.album = known.album }
        if (t.albumId ?? "").isEmpty { t.albumId = known.albumId }
        if t.coverURL == nil { t.coverURL = known.coverURL }
        if t.durationSec <= 0 { t.durationSec = known.durationSec }
        t.contentRating = t.contentRating ?? known.contentRating
        return t
    }
}

extension String {
    /// Nothing but white space: a name nobody gave.
    var isUnsaid: Bool { allSatisfy(\.isWhitespace) }
}

/// Asks the account in use for what queued songs lack (51, 2027-01-02: every song played from the Inbox showed a stand-in
/// cover and no artist, whatever played). The song starts first and is never held up; the answer fills the queue, Now
/// Playing, the lock screen and the rows kept of the play. A song is asked about once a launch; one that couldn't be asked
/// about (no network) is asked about again at the next start or when the network is back.
@MainActor
final class SongDetailsFill {
    /// Songs asked about at a time: Apple Music answers a hundred in one request, the others one in each.
    nonisolated static func batch(_ provider: String) -> Int { provider == AppleMusicMapping.provider ? 100 : 3 }

    private let player: PlayerEngine
    private let store: LibraryStore
    private var asked: Set<String> = []
    private var asking: Set<String> = []

    init(player: PlayerEngine, store: LibraryStore) {
        self.player = player
        self.store = store
    }

    /// The songs of [queue] to ask [provider] about: the one playing first, then those that follow it.
    nonisolated static func wanted(_ queue: [PlayableTrack], current: Int?, provider: String,
                                   except: Set<String>) -> [String] {
        let from = min(max(current ?? 0, 0), queue.count)
        let limit = batch(provider)
        var seen = except, out: [String] = []
        for t in queue[from...] + queue[..<from] where t.provider == provider && !t.missingDetails.isEmpty {
            if seen.insert(t.id).inserted { out.append(t.id) }
            if out.count == limit { break }
        }
        return out
    }

    /// Looks up what the queue lacks now; the task is done when the answer is in (tests).
    @discardableResult
    func run() -> Task<Void, Never>? {
        guard store.isReal else { return nil }
        let provider = store.provider, scope = store.historyScope, account = store.generation
        let key = { (id: String) in "\(scope)|\(provider)|\(id)" }
        let queue = player.queue.map(\.track)
        let lacking = Self.wanted(queue, current: player.currentIndex, provider: provider,
                                  except: Set(queue.map(\.id).filter { asked.contains(key($0)) || asking.contains(key($0)) }))
        guard !lacking.isEmpty else { return nil }
        if let now = player.currentItem?.track, now.id == lacking.first {
            PlayTrace.log("song without \(now.missingDetails.map(\.rawValue).joined(separator: ", ")) (\(provider)): looked up")
        }
        asking.formUnion(lacking.map(key))
        return Task { [weak self] in
            guard let self else { return }
            let answer = await store.songDetails(lacking)
            asking.subtract(lacking.map(key))
            guard account == store.generation else { return }
            asked.formUnion(answer.asked.map(key))
            guard !answer.known.isEmpty else { return }
            let nameless = player.currentItem?.track.artist.isUnsaid == true
            store.fillRecords(answer.known, scope: scope, provider: provider)
            player.fill(provider: provider, with: answer.known)
            // Lyrics are looked up by title and artist: found to have none while the artist wasn't known, they weren't.
            if nameless, let now = player.currentItem?.track, !now.artist.isUnsaid { NowPlayingData.shared.named(now) }
        }
    }
}

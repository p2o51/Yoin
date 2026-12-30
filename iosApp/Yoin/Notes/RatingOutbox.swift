import Foundation

/// Subsonic and Plex ratings the server hasn't taken yet (Android `local_ratings.needsSync`): a song is marked
/// here when it is rated, before its push, and leaves only once the server took its newest value, so a
/// rating given offline or while the server was down goes out again later, to the account it was given
/// under. Kept apart from the rating rows (`LocalRatings`), which cloud sync carries: "not on this
/// account's server yet" is this device's business, not another device's.
///
/// Only the song is kept, never a value: what goes out is read from `LocalRatings` right before each
/// send, so it is always the newest rating (Android `syncPendingRatings` reads each row again).
@MainActor
final class RatingOutbox {
    static let shared = RatingOutbox(fileURL: RatingOutbox.defaultURL)

    /// One song whose rating its account's server is still owed.
    struct Entry: Codable, Hashable, Sendable {
        /// `AccountScope` of the account the rating was given under.
        var scope: String
        var songId: String
    }

    /// What a push sends next, read right before each send.
    typealias Next = NextValue<Int32>

    enum NextValue<Value> {
        /// Subsonic: this many stars (0 removes the server's rating). Plex: this score (nil removes it).
        case send(Value)
        /// Nothing to send any more (the row is gone): the entry leaves.
        case drop
        /// Not now (another account is in use): the entry stays for its own account.
        case hold
    }

    enum Outcome: Equatable {
        /// The server has the newest value, or there was nothing to send.
        case sent
        /// A push of this song was already out; it sends this newest value too.
        case handedOff
        /// The send failed or was held: the entry stays.
        case kept
    }

    private let fileURL: URL?
    private(set) var pending: [Entry]
    /// Songs whose push is out, and those rated again meanwhile: one push per song at a time, and the
    /// newest value always last, so a quick 2★ then 5★ can't leave 2★ on the server (Codex review #19).
    private var sending: Set<Entry> = []
    private var ratedAgain: Set<Entry> = []

    init(fileURL: URL?) {
        self.fileURL = fileURL
        pending = fileURL.flatMap { try? Data(contentsOf: $0) }
            .flatMap { try? JSONDecoder().decode([Entry].self, from: $0) } ?? []
    }

    static var defaultURL: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return base.appendingPathComponent("Yoin", isDirectory: true).appendingPathComponent("pending-ratings.json")
    }

    /// The song was rated: its server is owed the value until a push lands.
    func mark(_ entry: Entry) {
        if sending.contains(entry) { ratedAgain.insert(entry) }
        guard !pending.contains(entry) else { return }
        pending.append(entry)
        persist()
    }

    /// The account's songs still owed, oldest first, without those whose push is out.
    func waiting(for scope: String) -> [Entry] {
        pending.filter { $0.scope == scope && !sending.contains($0) }
    }

    func isPending(_ entry: Entry) -> Bool { pending.contains(entry) }

    /// The account was removed: the songs its server was still owed go with it, rather than wait for an
    /// account that is gone (I10; 51, 2026-11-15). Its rating rows stay, as on Android.
    func forget(scope: String) {
        let before = pending.count
        pending.removeAll { $0.scope == scope }
        ratedAgain = ratedAgain.filter { $0.scope != scope }
        if pending.count != before { persist() }
    }

    /// Sends [entry]'s newest value until the server has it. A rating given while the send was out is
    /// sent after it; a failure keeps the entry for the next try (the account again, or the network).
    func push(_ entry: Entry, next: () -> Next, send: (Int32) async throws -> Void) async -> Outcome {
        await pushNewest(entry, next: next, send: send)
    }

    private func pushNewest<Value>(_ entry: Entry, next: () -> NextValue<Value>, send: (Value) async throws -> Void) async -> Outcome {
        guard sending.insert(entry).inserted else {
            ratedAgain.insert(entry)
            return .handedOff
        }
        defer { sending.remove(entry) }
        while true {
            ratedAgain.remove(entry)
            switch next() {
            case .hold:
                return .kept
            case .drop:
                remove(entry)
                return .sent
            case .send(let value):
                do {
                    try await send(value)
                } catch {
                    return .kept
                }
                guard ratedAgain.contains(entry) else {
                    remove(entry)
                    return .sent
                }
            }
        }
    }

    /// What a Subsonic push of [entry] sends next: the account's newest rating as 0–5 stars (a cleared
    /// rating sends 0, which removes the server's), only while that account is in use ([activeScope]).
    static func next(_ entry: Entry, ratings: LocalRatings, activeScope: String?) -> Next {
        guard entry.scope == activeScope else { return .hold }
        guard let row = ratings.row(scope: entry.scope, provider: AccountScope.subsonicProvider, songId: entry.songId)
        else { return .drop }
        return .send(RatingScale.serverRating(local: row.rating ?? 0))
    }

    /// What a Plex push of [entry] sends next: the newest score as it is (nil: cleared), only while that account is in use.
    static func nextScore(_ entry: Entry, ratings: LocalRatings, activeScope: String?) -> NextValue<Double?> {
        guard entry.scope == activeScope else { return .hold }
        guard let row = ratings.row(scope: entry.scope, provider: PlexSource.provider, songId: entry.songId) else { return .drop }
        return .send(row.rating)
    }

    /// Sends one Plex rating. One for a song that is gone, another server's or not allowed is dropped: sent again it
    /// would only be refused again.
    func pushPlex(_ entry: Entry, ratings: LocalRatings, activeScope: () -> String?, source: PlexSource) async -> Outcome {
        await pushNewest(entry, next: { Self.nextScore(entry, ratings: ratings, activeScope: activeScope()) }, send: { score in
            do {
                try await source.rate(entry.songId, score)
            } catch let error as PlexError where error.isAboutTheItem {}
        })
    }

    private func remove(_ entry: Entry) {
        guard let i = pending.firstIndex(of: entry) else { return }
        pending.remove(at: i)
        persist()
    }

    private func persist() {
        guard let fileURL else { return }
        do {
            try FileManager.default.createDirectory(at: fileURL.deletingLastPathComponent(), withIntermediateDirectories: true)
            if pending.isEmpty {
                try? FileManager.default.removeItem(at: fileURL)
            } else {
                try JSONEncoder().encode(pending).write(to: fileURL, options: .atomic)
            }
        } catch {
            // Losing the list beats crashing; the songs in memory still go out this run.
        }
    }
}

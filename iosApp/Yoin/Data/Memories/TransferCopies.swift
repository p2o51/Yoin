import Foundation
import YoinShared

/*
 * After a transfer a memory is there twice: in the account it was written in, and as its copy in the other one.
 * Where the accounts are shown together, the copy stands for both (YOI-248; :shared `MemoryCopies` says which two
 * are one); an account looked at alone shows all of its own. This file hands those rules the iOS ledger.
 */
struct TransferCopies: Sendable {
    /// The memories whose copy stands for them (`LedgerEntry.id`, "album-note:<id>" for an album note).
    private(set) var originals: Set<String> = []
    private var entries: [MemoryLedgerEntry] = []
    private var pairs: [MemoryCopyPair] = []

    static let none = TransferCopies()

    /// Every account's entries and album notes. [album]: what is known of an album only a note names.
    init(entries: [LedgerEntry], albumNotes: [AlbumNote], album: (LedgerAccount, String) -> LedgerAlbum? = { _, _ in nil }) {
        let accounts = Set(entries.map(\.account))
        let all = entries.map(Self.entry) + albumNotes.compactMap { n -> MemoryLedgerEntry? in
            let account = LedgerAccount(provider: n.provider, scope: n.scope)
            guard accounts.contains(account) else { return nil }
            return Self.entry(n, album: album(account, n.albumId)
                ?? LedgerAlbum(account: account, albumId: n.albumId, name: n.albumName, artist: n.artist, coverKey: nil))
        }
        guard accounts.count > 1 else { return }
        let rules = MemoryCopies.shared
        pairs = rules.pairs(entries: all, directions: rules.directions(entries: all))
        guard !pairs.isEmpty else { return }
        self.entries = all
        originals = Set(pairs.map(\.original))
    }

    private init() {}

    /// Of the albums [shown] as one card each (`LedgerAlbum.key`), those whose every memory is on another account's
    /// card too. An album of [active] always stays.
    func albumsLeftOut(shown: [LedgerAlbum], active: LedgerAccount?) -> Set<String> {
        guard !pairs.isEmpty else { return [] }
        let keys = Dictionary(shown.map { (Self.album($0).key, $0.key) }, uniquingKeysWith: { a, _ in a })
        let out = MemoryCopies.shared.albumsLeftOut(entries: entries, pairs: pairs, shown: Set(keys.keys), activeProfileId: active?.key)
        return Set(out.compactMap { keys[$0] })
    }

    // MARK: As :shared reads it (an account is named by its ledger key)

    static func album(_ a: LedgerAlbum) -> MemoryLedgerAlbum {
        MemoryLedgerAlbum(profileId: a.account.key, provider: a.account.provider, albumId: a.albumId, name: a.name, artist: a.artist,
                          coverKey: a.coverKey)
    }

    static func entry(_ e: LedgerEntry) -> MemoryLedgerEntry {
        let kind: MemoryLedgerKind = switch e.kind {
        case .songNote: .songnote
        case .review: .review
        case .title: .title
        case .albumRating: .albumrating
        case .trackRating: .trackrating
        }
        return MemoryLedgerEntry(id: e.id, kind: kind, at: e.at, profileId: e.account.key, album: e.album.map(album), text: e.text,
                                 trackTitle: e.trackTitle, songId: e.songId, songProvider: e.songId == nil ? nil : e.account.provider,
                                 positionMs: nil, score: e.score.map { KotlinFloat(value: Float($0)) },
                                 editedAt: e.editedAt.map { KotlinLong(value: $0) })
    }

    static func entry(_ n: AlbumNote, album named: LedgerAlbum) -> MemoryLedgerEntry {
        MemoryLedgerEntry(id: "album-note:\(n.id)", kind: .albumnote, at: n.createdAt, profileId: named.account.key, album: album(named),
                          text: n.content, trackTitle: nil, songId: nil, songProvider: nil, positionMs: nil, score: nil,
                          editedAt: KotlinLong(value: n.updatedAt))
    }
}

extension MemoryLedgerEntry: @retroactive @unchecked Sendable {}
extension MemoryCopyPair: @retroactive @unchecked Sendable {}

// MARK: Mentioned in

extension NoteBacklinks {
    /// A writing and its copy in another account that both mention an item are one clipping: the side of the account
    /// in use stays, else the copy.
    static func withoutCopies(_ links: [NoteBacklink], among writings: [BacklinkWriting]) -> [NoteBacklink] {
        guard links.contains(where: { $0.elsewhere != nil }) else { return links }
        let memories = writings.map(memory)
        let rules = MemoryCopies.shared
        let pairs = rules.pairs(entries: memories, directions: rules.directions(entries: memories))
        guard !pairs.isEmpty else { return links }
        let here = Set(memories.filter { $0.profileId == Self.here }.map(\.id))
        let out = rules.leftOut(shown: Set(links.map { memoryId($0.source, $0.elsewhere) }), pairs: pairs) { KotlinBoolean(bool: here.contains($0)) }
        return links.filter { !out.contains(memoryId($0.source, $0.elsewhere)) }
    }

    /// Stands for the account in use, whose writings name none.
    private static let here = ""

    private static func memoryId(_ source: BacklinkSource, _ elsewhere: BacklinkElsewhere?) -> String {
        switch source {
        case .songNote(let id, _, _, _, _, _, _): "song-note:\(id)"
        case .albumNote(let id, _, _, _): "album-note:\(id)"
        case .review(let albumId, _, _): "review:\(elsewhere?.owner.profileId ?? here)|\(albumId)"
        }
    }

    private static func memory(_ w: BacklinkWriting) -> MemoryLedgerEntry {
        let profileId = w.elsewhere?.owner.profileId ?? here
        func album(_ id: String, _ name: String?, _ artist: String?) -> MemoryLedgerAlbum {
            MemoryLedgerAlbum(profileId: profileId, provider: w.elsewhere?.owner.provider ?? here, albumId: id, name: name ?? "",
                              artist: artist ?? "", coverKey: nil)
        }
        let (kind, on): (MemoryLedgerKind, MemoryLedgerAlbum?) = switch w.source {
        // Its album doesn't matter here: the clipping shows either way.
        case .songNote: (.songnote, nil)
        case .albumNote(_, let id, let name, let artist): (.albumnote, album(id, name, artist))
        case .review(let id, let name, let artist): (.review, album(id, name, artist))
        }
        return MemoryLedgerEntry(id: memoryId(w.source, w.elsewhere), kind: kind, at: w.at, profileId: profileId, album: on, text: w.text,
                                 trackTitle: nil, songId: nil, songProvider: nil, positionMs: nil, score: nil,
                                 editedAt: w.editedAt.map { KotlinLong(value: $0) })
    }
}

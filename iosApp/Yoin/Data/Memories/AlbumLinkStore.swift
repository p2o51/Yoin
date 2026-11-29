import Foundation
import Observation
import YoinShared

extension AlbumLinkEdge: @retroactive @unchecked Sendable {}
extension AlbumRef: @retroactive @unchecked Sendable {}

/// One pair of album ids the listener linked as one release (Android `data/local/AlbumLink`, Room `album_links`,
/// v39; album links, owner 2026-11-29). Ids in stored order (`albumIdA` < `albumIdB`), both in `provider`;
/// `state` is "linked" / "removed" / "dismissed", kept as the text it was written or received as (a newer client's
/// state is carried, never rewritten). Never deleted: an unlink is `removed`, 不是同一张 is `dismissed`.
struct AlbumLinkRecord: Codable, Hashable, Sendable {
    var provider: String
    var albumIdA: String
    var albumIdB: String
    var state: String
    /// Epoch ms: the pair's last-writer-wins clock (synced as is).
    var updatedAt: Int64
    /// The account it belongs to (`AccountScope.scope(for:)`); nil for one-account providers (Apple Music).
    var scope: String? = nil

    /// The pair as the shared rules read it; nil in a state this build doesn't know.
    var edge: AlbumLinkEdge? {
        guard let s = YoinAlbumLinks.shared.stateFromWire(wire: state), albumIdA < albumIdB else { return nil }
        return AlbumLinkEdge(provider: provider, albumIdA: albumIdA, albumIdB: albumIdB, state: s, updatedAt: updatedAt)
    }
}

/// Album links on this device, every account's, as one JSON file in Application Support (`Yoin/album_links.json`),
/// read once and rewritten whole (atomically) on every change, like the album notes. The three writes (link,
/// 取消链接, 不是同一张) go through the shared rules (`YoinAlbumLinks`) and only ever touch these pairs: the records
/// a link joins are never rewritten. Synced as `album_link` (the shared `AlbumLinkSyncAdapter`, through
/// SyncDomainBridge), so a pair round-trips with Android.
@MainActor
@Observable
final class AlbumLinkStore {
    static let shared = AlbumLinkStore(fileURL: AlbumLinkStore.defaultURL)

    @ObservationIgnored private var stored: [AlbumLinkRecord] = []
    /// Moves on every change: readers (the album page, Memories, the ledger) observe it.
    private(set) var revision = 0
    @ObservationIgnored private let fileURL: URL
    @ObservationIgnored private let now: () -> Date
    @ObservationIgnored private let scopes: AccountScope

    init(fileURL: URL, now: @escaping () -> Date = Date.init, scopes: AccountScope = .shared) {
        self.fileURL = fileURL
        self.now = now
        self.scopes = scopes
        if let data = try? Data(contentsOf: fileURL),
           let saved = try? JSONDecoder().decode([AlbumLinkRecord].self, from: data) {
            stored = saved
        }
    }

    static var defaultURL: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return base.appendingPathComponent("Yoin", isDirectory: true).appendingPathComponent("album_links.json")
    }

    /// A pair linked, unlinked or answered by the listener: Data/Sync debounces an upload.
    @ObservationIgnored static var onLocalChange: (@MainActor () -> Void)?

    private var nowMs: Int64 { Int64((now().timeIntervalSince1970 * 1000).rounded()) }

    private func visible(_ r: AlbumLinkRecord) -> Bool { scopes.isVisible(provider: r.provider, scope: r.scope) }

    // MARK: Reads

    /// The account in use's pairs in [provider], every known state (unknown states left out).
    func edges(provider: String) -> [AlbumLinkEdge] {
        _ = revision
        return stored.filter { $0.provider == provider && visible($0) }.compactMap(\.edge)
    }

    /// The albums [albumId] is linked to in the account in use (raw ids, sorted), empty when it is in no group.
    func linkedTo(provider: String, albumId: String) -> [String] {
        YoinAlbumLinks.shared.linkedTo(edges: edges(provider: provider),
                                       album: AlbumRef(provider: provider, albumId: albumId)).map(\.albumId)
    }

    func isLinked(provider: String, albumId: String) -> Bool { !linkedTo(provider: provider, albumId: albumId).isEmpty }

    /// Album raw id → its group's canonical raw id, for the account in use's [provider] (unlinked albums absent).
    func canonicalIds(provider: String) -> [String: String] {
        let map = YoinAlbumLinks.shared.canonicalMap(edges: edges(provider: provider))
        var out: [String: String] = [:]
        for (album, canonical) in map { out[album.albumId] = canonical.albumId }
        return out
    }

    /// Every account's pairs (the ledger counts a linked album once in whichever account it is).
    var everyAccount: [AlbumLinkRecord] {
        _ = revision
        return stored
    }

    // MARK: Writes (the listener's)

    /// Link [albumId] and [other] (the hint's 链接起来, a pick in 链接到…). False when nothing was written.
    @discardableResult
    func link(provider: String, albumId: String, other: String) -> Bool {
        guard let e = YoinAlbumLinks.shared.link(provider: provider, x: albumId, y: other, at: nowMs) else { return false }
        return write([e])
    }

    /// The hint answered 不是同一张 for [albumId] and [other]: never suggested again.
    @discardableResult
    func dismiss(provider: String, albumId: String, other: String) -> Bool {
        guard let e = YoinAlbumLinks.shared.dismiss(provider: provider, x: albumId, y: other, at: nowMs) else { return false }
        return write([e])
    }

    /// 取消链接: every live link touching [albumId] becomes removed (the album leaves its group).
    @discardableResult
    func unlink(provider: String, albumId: String) -> Bool {
        let writes = YoinAlbumLinks.shared.unlink(edges: edges(provider: provider),
                                                  album: AlbumRef(provider: provider, albumId: albumId), at: nowMs)
        guard !writes.isEmpty else { return false }
        return write(writes)
    }

    private func write(_ edges: [AlbumLinkEdge]) -> Bool {
        var next = stored
        for e in edges {
            let record = AlbumLinkRecord(provider: e.provider, albumIdA: e.albumIdA, albumIdB: e.albumIdB,
                                         state: e.state.wire, updatedAt: e.updatedAt, scope: scopes.scope(for: e.provider))
            upsert(record, into: &next)
        }
        return commit(next, local: true)
    }

    private func upsert(_ r: AlbumLinkRecord, into list: inout [AlbumLinkRecord]) {
        if let i = list.firstIndex(where: { $0.provider == r.provider && $0.albumIdA == r.albumIdA
            && $0.albumIdB == r.albumIdB && $0.scope == r.scope }) {
            list[i] = r
        } else {
            list.append(r)
        }
    }

    // MARK: Cloud sync (SyncDomainBridge; it reads as the row's account)

    /// The account in use's pairs in [provider], every state as stored (a newer client's too).
    func syncRows(provider: String) -> [AlbumLinkRecord] {
        _ = revision
        return stored.filter { $0.provider == provider && visible($0) }
    }

    func syncRow(provider: String, albumIdA: String, albumIdB: String) -> AlbumLinkRecord? {
        _ = revision
        return stored.first { $0.provider == provider && $0.albumIdA == albumIdA && $0.albumIdB == albumIdB && visible($0) }
    }

    /// Writes a pair another device wrote, as it is (its state and time), under the account in use. False, and
    /// nothing changed, when it couldn't reach the disk.
    @discardableResult
    func syncPut(_ record: AlbumLinkRecord) -> Bool {
        var r = record
        r.scope = scopes.scope(for: r.provider)
        var next = stored
        upsert(r, into: &next)
        return commit(next, local: false)
    }

    // MARK: Disk

    private func commit(_ next: [AlbumLinkRecord], local: Bool) -> Bool {
        guard Self.write(next, to: fileURL) else { return false }
        stored = next
        revision &+= 1
        if local { Self.onLocalChange?() }
        return true
    }

    nonisolated private static func write(_ records: [AlbumLinkRecord], to url: URL) -> Bool {
        do {
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try JSONEncoder().encode(records).write(to: url, options: .atomic)
            return true
        } catch {
            return false
        }
    }
}

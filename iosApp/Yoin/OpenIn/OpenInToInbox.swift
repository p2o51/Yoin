import Foundation
import Observation

/// The Open in Yoin card's 加入收件箱 (Android data/inbox/OpenInInbox.kt, docs/open-in-yoin.md): a song or album
/// link, copied or shared into Yoin, kept in the Inbox instead of opened. The card then reads 已在收件箱 with an Undo
/// for as long as it stays up. (Not to be confused with `OpenInInbox`, the share extension's hand-off.)
@MainActor
@Observable
final class OpenInToInbox {
    static let shared = OpenInToInbox()

    /// The card the last add came from, and what to undo.
    struct Added: Equatable {
        var serial: Int
        var title: String
        var artist: String
        var result: InboxAddResult
    }

    private(set) var added: Added?

    /// Whether [prompt] can be kept: a song or album whose title is known.
    func canAdd(_ prompt: OpenInPrompt) -> Bool { Self.draft(prompt, serviceName: "") != nil }

    func add(_ prompt: OpenInPrompt, serviceName: String) {
        guard let draft = Self.draft(prompt, serviceName: serviceName) else { return }
        let result = InboxCoordinator.shared.add(draft)
        added = Added(serial: prompt.serial, title: draft.title, artist: draft.artist, result: result)
    }

    func undo(_ serial: Int) {
        guard let added, added.serial == serial else { return }
        self.added = nil
        InboxCoordinator.shared.undo(added.result)
    }

    /// The link as an Inbox entry (Android `draftOf`), or nil for a playlist, an artist or a link whose title isn't
    /// read yet.
    nonisolated static func draft(_ prompt: OpenInPrompt, serviceName: String) -> InboxDraft? {
        guard let meta = prompt.metadata,
              let title = meta.title?.trimmingCharacters(in: .whitespacesAndNewlines), !title.isEmpty else { return nil }
        let kind: InboxKind
        switch prompt.link?.kind {
        case .track: kind = .song
        case .album: kind = .album
        default: return nil
        }
        return InboxDraft(kind: kind, title: title,
                          artist: meta.artist?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "",
                          album: kind == .song ? meta.album : nil,
                          artworkUrl: meta.artworkUrl?.absoluteString, isrc: meta.isrc, durationSec: meta.durationSec,
                          origin: prompt.fromShare ? .shared : .link,
                          originService: serviceName.isEmpty ? nil : serviceName)
    }
}

import Foundation
import Observation

/// The Open in Yoin card's 加入收件箱 (Android data/inbox/OpenInInbox.kt, docs/open-in-yoin.md): the card's link, copied
/// or shared into Yoin, kept in the Inbox instead of opened. The card then reads 已在收件箱 with an Undo for as long as
/// it stays up. A song or album is added as what the card read ([draft]). A playlist or an artist is kept as sharing or
/// pasting its link does (`ShareToInbox.keep`): the same entry, kept before its title is read, its songs read after.
/// (Not to be confused with `OpenInInbox`, the share extension's hand-off.)
@MainActor
@Observable
final class OpenInToInbox {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    static let shared = OpenInToInbox(share: .shared)

    /// The card the last add came from, and what to undo. [title] is empty while a kept link hasn't been read.
    struct Added: Equatable {
        var serial: Int
        var title: String
        var artist: String
        var result: InboxAddResult
    }

    private(set) var added: Added?
    @ObservationIgnored private let share: ShareToInbox

    init(share: ShareToInbox) { self.share = share }

    /// Whether [prompt] can be kept: a playlist or an artist at once, a song or album once its title is known.
    func canAdd(_ prompt: OpenInPrompt) -> Bool { Self.keepsLink(prompt) || Self.draft(prompt, serviceName: "") != nil }

    func add(_ prompt: OpenInPrompt, serviceName: String) {
        guard added?.serial != prompt.serial else { return }
        if Self.keepsLink(prompt) { return addLink(prompt) }
        guard let draft = Self.draft(prompt, serviceName: serviceName) else { return }
        let result = share.coordinator.add(draft)
        added = Added(serial: prompt.serial, title: draft.title, artist: draft.artist, result: result)
    }

    private func addLink(_ prompt: OpenInPrompt) {
        guard let url = prompt.link?.canonicalUrl else { return }
        let kept = share.keep(url)
        guard let result = kept.result else { return }
        added = receipt(prompt, result)
        guard let reading = kept.reading else { return }
        // The receipt follows the read; one undone, or another card's, is left alone.
        Task {
            guard await reading.value != nil, added?.serial == prompt.serial, added?.result == result else { return }
            added = receipt(prompt, share.undoAfterRead(result))
        }
    }

    /// Named as the Inbox names it; until that is read, as the card does.
    private func receipt(_ prompt: OpenInPrompt, _ result: InboxAddResult) -> Added {
        let entry = share.coordinator.store.entry(result.entryId).flatMap { $0.pending ? nil : $0 }
        func trimmed(_ text: String?) -> String { text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "" }
        return Added(serial: prompt.serial, title: entry?.title ?? trimmed(prompt.metadata?.title),
                     artist: entry?.artist ?? trimmed(prompt.metadata?.artist), result: result)
    }

    func undo(_ serial: Int) {
        guard let added, added.serial == serial else { return }
        self.added = nil
        share.coordinator.undo(added.result)
    }

    /// Whether [prompt]'s link is kept as a link, not as what it names. A short link not followed yet is neither.
    nonisolated static func keepsLink(_ prompt: OpenInPrompt) -> Bool {
        switch prompt.link?.kind {
        case .playlist, .artist: true
        case .track, .album, .shortLink, nil: false
        }
    }

    /// The song or album as an Inbox entry (Android `draftOf`); nil for any other link, or one whose title isn't read
    /// yet.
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

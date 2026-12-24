import SwiftUI
import YoinShared

/// What a search chip lists, and the [query] it answers (Android LibrarySearchRows, #714). The rows the last query
/// found stay until the one typed now has its answer, so a letter more doesn't empty the page.
@MainActor
struct SearchRows {
    var query = ""
    /// The service's rows; nil: it hasn't answered [query] (or failed).
    var hits: LibraryStore.SearchHits?
    /// The notes and memories that go with them.
    var memories: SearchMemories

    /// All and the service's types. [hits] stay while they, or the memories that came with them, hold something;
    /// with nothing to keep, the notes and memories show ahead of the service. [scope]: where the chip looks now
    /// (another scope's rows never stand in for it). [memories] is the last ledger answer, [kept] the one that
    /// went with [hits] once a newer query has been read.
    static func service(typed: String, scope: LibraryStore.SearchScope, hits: LibraryStore.SearchHits?,
                        memories: SearchMemories, kept: SearchMemories?) -> SearchRows {
        guard !typed.isEmpty else { return SearchRows(memories: SearchMemories()) }
        if let hits, hits.scope == scope {
            let own = memories.query == hits.query ? memories : kept.flatMap { $0.query == hits.query ? $0 : nil }
            if hits.query == typed || !hits.isEmpty || own?.isEmpty == false {
                return SearchRows(query: hits.query, hits: hits, memories: own ?? SearchMemories())
            }
        }
        return SearchRows(query: memories.query, hits: nil, memories: memories)
    }

    /// The Memories chip: from this device, so its rows change as soon as the ledger has been read, found or not.
    static func memories(typed: String, scope: LibraryStore.SearchScope, hits: LibraryStore.SearchHits?,
                         memories: SearchMemories, kept: SearchMemories?) -> SearchRows {
        guard !typed.isEmpty else { return SearchRows(memories: SearchMemories()) }
        let hits = hits?.scope == scope ? hits : nil
        // Typed back to the query the service's rows still answer.
        if memories.query != typed, let hits, hits.query == typed, let kept, kept.query == typed {
            return SearchRows(query: typed, hits: hits, memories: kept)
        }
        return SearchRows(query: memories.query, hits: hits?.query == memories.query ? hits : nil, memories: memories)
    }
}

extension LibraryStore.SearchHits {
    var isEmpty: Bool { artists.isEmpty && albums.isEmpty && songs.isEmpty && playlists.isEmpty }

    /// The rows as the search page draws them.
    var resultSet: SearchResultSet {
        SearchResultSet(artists: artists.map {
                            SearchView.ArtistHit(id: $0.id, name: $0.title, serverId: $0.id.rawId, palette: $0.palette,
                                                 seed: 0, albumCount: $0.count)
                        },
                        albums: albums, playlists: playlists, tracks: songs.map { ($0.album, $0.track) })
    }
}

/// The ids of a list's rows, each once: a song that comes twice is its second.
func searchRowKeys(_ ids: [MediaId]) -> [String] {
    var seen: [MediaId: Int] = [:]
    return ids.map { id in
        let n = seen[id, default: 0]
        seen[id] = n + 1
        return "\(id.provider)|\(id.rawId)|\(n)"
    }
}

/// The service's failure over the rows found on this device, with the way to ask it again (Android
/// SearchFailureLine). The page has a `RetryRow` with the doodle instead when there is nothing else on it.
struct SearchFailureLine: View {
    var message: String
    var scheme: CoverScheme
    var action: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Text(verbatim: message)
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button(action: action) {
                Text("Retry")
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(scheme.primary)
                    .padding(.horizontal, 12)
                    .frame(minHeight: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(PressScale())
            .pointerHighlight()
        }
        // The button's words end on the rows' edge.
        .padding(.trailing, -12)
    }
}

/// The ✕ at the end of a search field with text in it, the same in every one of them: the main search, Share
/// elsewhere, a restore, the Inbox, a screenshot's songs, an album's other versions.
struct ClearSearchButton: View {
    @Binding var text: String
    var color: Color = Yoin.inkVariant
    /// After the field is empty (the keyboard stays where it was).
    var onClear: () -> Void = {}

    var body: some View {
        if !text.isEmpty {
            Button {
                text = ""
                onClear()
            } label: {
                YoinIcon("close", size: 16).foregroundStyle(color)
                    .frame(width: 32, height: 32)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain).pointerHighlight()
            .accessibilityLabel("Clear search")
            .transition(.opacity.animation(Yoin.effects))
        }
    }
}

/// The end of a search field with text in it: ✕, and before it the small loader while the search runs (Android
/// SearchFieldEnd). The loader's place is kept, so the words don't move as it comes and goes.
struct SearchFieldEnd: View {
    @Binding var text: String
    var searching: Bool
    static let loader: CGFloat = 18

    var body: some View {
        if !text.isEmpty {
            HStack(spacing: 6) {
                ZStack {
                    if searching {
                        AboutMorphIndicator(color: Yoin.inkVariant, size: Self.loader)
                            .transition(.opacity.animation(Yoin.effects))
                            .accessibilityHidden(true)
                    }
                }
                .frame(width: Self.loader, height: Self.loader)
                ClearSearchButton(text: $text)
            }
            .transition(.opacity.animation(Yoin.effects))
        }
    }
}

import SwiftUI
import YoinShared

/*
 * Inbox phase 1 (#yoin:#120, Android ui/inbox/InboxTextList.kt): a song list pasted as plain text — a friend's
 * recommendations, a setlist, a post's track list — split into songs by the shared rules
 * (`:shared` YoinTextSongListParser, no model, no network), then confirmed on a page: its name, every song with a tick
 * and a swap (title ⇄ artist, for lines that didn't say which is which), 全部互换, and 存入收件箱. Kept, it is one
 * playlist entry (origin `.text`) the Inbox matches in each account like a shared NetEase / QQ Music playlist.
 */

/// The confirm page's words (Android strings_inbox.xml's inbox_text_list_*, EN and zh-Hans).
enum InboxTextListCopy {
    static var title: String { String(localized: "inbox.text_list.title", defaultValue: "Make a playlist from text") }
    static var name: String { String(localized: "inbox.text_list.name", defaultValue: "Playlist name") }
    static func defaultName(_ date: String) -> String {
        String(format: NSLocalizedString("inbox.text_list.default_name %@", value: "Pasted list (%@)", comment: ""), date)
    }
    static func picked(_ n: Int, _ total: Int) -> String {
        String(format: NSLocalizedString("inbox.text_list.picked %1$lld %2$lld", value: "%1$lld of %2$lld songs",
                                         comment: ""), n, total)
    }
    static var swapAll: String { String(localized: "inbox.text_list.swap_all", defaultValue: "Swap all titles and artists") }
    static var swap: String { String(localized: "inbox.text_list.swap", defaultValue: "Swap title and artist") }
    static var noArtist: String { String(localized: "inbox.text_list.no_artist", defaultValue: "No artist") }
    static func artistsTwo(_ a: String, _ b: String) -> String {
        String(format: NSLocalizedString("inbox.text_list.artists_two %1$@ %2$@", value: "%1$@ and %2$@", comment: ""), a, b)
    }
    static func artistsMore(_ a: String, _ b: String) -> String {
        String(format: NSLocalizedString("inbox.text_list.artists_more %1$@ %2$@", value: "%1$@, %2$@ and others",
                                         comment: ""), a, b)
    }
    static func save(_ n: Int) -> String {
        String.localizedStringWithFormat(NSLocalizedString("inbox.text_list.save %lld", value: "Keep %lld songs in Inbox",
                                                           comment: ""), n)
    }
}

/// One song on the confirm page (Android InboxTextSongUi): ticked to begin with.
struct InboxTextSong: Hashable, Sendable {
    var title: String
    var artist: String?
    var picked = true

    /// The same song with title and artist the other way round; one with no artist stays.
    func swapped() -> InboxTextSong {
        guard let artist else { return self }
        return InboxTextSong(title: artist, artist: title, picked: picked)
    }
}

/// A song list split from pasted text, before it is kept (Android InboxTextListDraft): [name] the heading the text had
/// (nil: the page offers "Pasted list (date)").
struct InboxTextListDraft: Hashable, Sendable {
    var name: String?
    var songs: [InboxTextSong]

    var picked: Int { songs.filter(\.picked).count }

    /// [text] as a song list for the confirm page, by the shared rules; nil when it doesn't read as one (Android
    /// `textListDraft`: fewer than two songs, or no artists and no numbering).
    static func parse(_ text: String) -> InboxTextListDraft? {
        let list = YoinTextSongListParser.shared.parse(text: text)
        guard list.isList else { return nil }
        return InboxTextListDraft(name: list.title, songs: list.songs.map { InboxTextSong(title: $0.title, artist: $0.artist) })
    }

    mutating func toggle(_ index: Int) {
        guard songs.indices.contains(index) else { return }
        songs[index].picked.toggle()
    }

    mutating func swap(_ index: Int) {
        guard songs.indices.contains(index) else { return }
        songs[index] = songs[index].swapped()
    }

    /// 全部互换: every song that has both.
    mutating func swapAll() { songs = songs.map { $0.swapped() } }

    /// The ticked songs as kept.
    var tracks: [InboxPlaylistTrack] {
        songs.filter(\.picked).map { InboxPlaylistTrack(title: $0.title, artists: $0.artist.map { [$0] } ?? []) }
    }

    /// The row's second line (Android `textListArtistLine`): the first two artists of the ticked songs, "and others"
    /// past them; empty with none.
    var artistLine: String {
        var seen = Set<String>()
        let distinct = songs.filter(\.picked).compactMap(\.artist)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && seen.insert($0.lowercased()).inserted }
        switch distinct.count {
        case 0: return ""
        case 1: return distinct[0]
        case 2: return InboxTextListCopy.artistsTwo(distinct[0], distinct[1])
        default: return InboxTextListCopy.artistsMore(distinct[0], distinct[1])
        }
    }

    /// The name the page falls back on: "Pasted list (Dec 12, 2026)" / 「文本歌单（2026年12月12日）」.
    static func fallbackName(_ date: Date = Date()) -> String {
        InboxTextListCopy.defaultName(date.formatted(date: .abbreviated, time: .omitted))
    }
}

/// The confirm page (Android InboxTextListContent), in the "+" sheet.
struct InboxTextListView: View {
    @Binding var draft: InboxTextListDraft
    var scheme: CoverScheme
    /// Keep the ticked songs: the list's name (typed, or the fallback) and its row's artist line.
    var onSave: (_ name: String, _ artistLine: String) -> Void

    @State private var name = ""
    @FocusState private var nameFocused: Bool
    private let fallback = InboxTextListDraft.fallbackName()

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(InboxTextListCopy.title)
                .yoinRole(Tokens.type.titleLarge)
                .foregroundStyle(scheme.onSurface)
                .padding(.horizontal, 24)
                .padding(.top, 24)
                .padding(.bottom, 16)
            VStack(alignment: .leading, spacing: 4) {
                Text(InboxTextListCopy.name)
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .padding(.leading, 16)
                TextField(fallback, text: $name)
                    .font(.gsf(16))
                    .foregroundStyle(scheme.onSurface)
                    .focused($nameFocused)
                    .submitLabel(.done)
                    .padding(.horizontal, 16)
                    .frame(height: 52)
                    .background(scheme.surfaceContainerHighest, in: .capsule)
            }
            .padding(.horizontal, 16)
            HStack {
                Text(InboxTextListCopy.picked(draft.picked, draft.songs.count))
                    .yoinRole(Tokens.type.labelLarge)
                    .monospacedDigit()
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .contentTransition(.numericText())
                Spacer(minLength: 8)
                if draft.songs.contains(where: { $0.artist != nil }) {
                    Button(InboxTextListCopy.swapAll) { withAnimation(Yoin.effects) { draft.swapAll() } }
                        .font(.gsf(14, .medium))
                        .foregroundStyle(scheme.primary)
                        .padding(.vertical, 8)
                }
            }
            .padding(.leading, 24)
            .padding(.trailing, 16)
            .padding(.top, 12)
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(Array(draft.songs.enumerated()), id: \.offset) { index, song in
                        row(song, index: index)
                    }
                }
                .padding(.bottom, 8)
            }
            .scrollDismissesKeyboard(.immediately)
            Button {
                let typed = name.trimmingCharacters(in: .whitespacesAndNewlines)
                onSave(typed.isEmpty ? fallback : typed, draft.artistLine)
            } label: {
                Text(InboxTextListCopy.save(draft.picked))
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(scheme.onPrimary)
                    .frame(maxWidth: .infinity)
                    .frame(height: 52)
                    .background(scheme.primary, in: .capsule)
            }
            .buttonStyle(PressScale())
            .disabled(draft.picked == 0)
            .opacity(draft.picked == 0 ? 0.38 : 1)
            .padding(.horizontal, 24)
            .padding(.top, 8)
            .padding(.bottom, 16)
        }
        .onAppear { if name.isEmpty { name = draft.name ?? "" } }
    }

    private func row(_ song: InboxTextSong, index: Int) -> some View {
        HStack(spacing: 4) {
            Button { withAnimation(Yoin.effects) { draft.toggle(index) } } label: {
                HStack(spacing: 12) {
                    ZStack {
                        if song.picked {
                            YoinIcon("check_circle", size: 24).foregroundStyle(scheme.primary)
                        } else {
                            Circle().strokeBorder(scheme.outline, lineWidth: 2).frame(width: 20, height: 20)
                        }
                    }
                    .frame(width: 24, height: 24)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(song.title)
                            .yoinRole(Tokens.type.bodyLarge)
                            .foregroundStyle(scheme.onSurface.opacity(song.picked ? 1 : 0.5))
                            .lineLimit(2)
                        Text(song.artist ?? InboxTextListCopy.noArtist)
                            .yoinRole(Tokens.type.bodyMedium)
                            .foregroundStyle(scheme.onSurfaceVariant.opacity(song.picked ? 1 : 0.5))
                            .lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.vertical, 8)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(song.picked ? .isSelected : [])
            if song.artist != nil {
                Button { withAnimation(Yoin.effects) { draft.swap(index) } } label: {
                    YoinIcon("unfold_more", size: 20)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(width: 44, height: 44)
                        .contentShape(.rect)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(InboxTextListCopy.swap)
            }
        }
        .padding(.leading, 24)
        .padding(.trailing, 12)
    }
}

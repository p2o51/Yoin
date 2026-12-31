import SwiftUI
import YoinShared

/*
 * A text split into songs, line by line, and put right by hand (Android ui/inbox/InboxTextList.kt); the rules are
 * `:shared`'s (YoinCopiedTextReader, docs/copied-text.md: no model, no network). Two ways lead here: pasted text that is a
 * song list (Inbox phase 1, #yoin:#120: it gets a name and is kept as one playlist entry, origin `.text`, the Inbox
 * matches in each account like a shared NetEase / QQ Music playlist), and the sign of a text that came back to an opened
 * picture (YOI-243: its songs are on the list already, and follow what is changed here).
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
    static var edit: String { String(localized: "inbox.text_list.edit", defaultValue: "Adjust this line") }
    static var cut: String { String(localized: "inbox.text_list.cut", defaultValue: "Split line before") }
    static var join: String { String(localized: "inbox.text_list.join", defaultValue: "Merge with next line") }
    static func rule(_ rule: CopiedText.Rule) -> String {
        switch rule {
        case .auto: String(localized: "inbox.text_list.rule_auto", defaultValue: "Auto")
        case .titleFirst: String(localized: "inbox.text_list.rule_title", defaultValue: "Title first")
        case .artistFirst: String(localized: "inbox.text_list.rule_artist", defaultValue: "Artist first")
        case .wholeLine: String(localized: "inbox.text_list.rule_line", defaultValue: "Title only")
        }
    }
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

/// A text split into songs, on the page where that can be put right (Android InboxTextListDraft): [text] with its lines as
/// they are read now, and [name], the heading it had (nil: the page offers "Pasted list (date)"). [id]: it is on an opened
/// picture's list already (`InboxCopied`), which has no name; else it is kept as one playlist.
struct InboxTextListDraft: Hashable, Sendable, Identifiable {
    var name: String?
    var text: CopiedText
    var id: String?

    /// The songs taken.
    var songs: [CopiedLine] { text.lines.filter(\.isSong) }
    var picked: Int { text.picked }

    /// [text] as a song list for the confirm page, by the shared rules; nil when it doesn't read as one (Android
    /// `textListDraft`: fewer than two songs, or no artists and no numbering).
    static func parse(_ text: String) -> InboxTextListDraft? {
        let list = YoinCopiedTextReader.shared.split(text: text, rule: .auto_)
        guard list.isList else { return nil }
        return InboxTextListDraft(name: list.title, text: CopiedText(text, list))
    }

    /// The songs taken, as a playlist entry keeps them.
    var tracks: [InboxPlaylistTrack] {
        songs.map { InboxPlaylistTrack(title: $0.title ?? "", artists: $0.artist.map { [$0] } ?? []) }
    }

    /// The row's second line (Android `textListArtistLine`): the first two artists of the songs taken, "and others" past
    /// them; empty with none.
    var artistLine: String {
        var seen = Set<String>()
        let distinct = songs.compactMap(\.artist)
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

/// The page (Android InboxTextListContent): in the "+" panel, or over an opened picture.
struct InboxTextListView: View {
    @Binding var draft: InboxTextListDraft
    var scheme: CoverScheme
    /// Keep the songs taken: the list's name (typed, or the fallback) and its row's artist line.
    var onSave: (_ name: String, _ artistLine: String) -> Void

    @State private var name = ""
    /// The line that is open, by its place.
    @State private var open: Int?
    @FocusState private var nameFocused: Bool
    private let fallback = InboxTextListDraft.fallbackName()

    /// `-inboxTextLine <n>`: that line is open when the page comes up (screenshots).
    private static var opened: Int? {
        #if DEBUG
        UserDefaults.standard.object(forKey: "inboxTextLine").flatMap { Int("\($0)") }
        #else
        nil
        #endif
    }

    private struct Line: Identifiable {
        var id: String
        var at: Int
        var line: CopiedLine
    }

    /// Each by what it says, so that one keeps its row while others are joined or cut.
    private var lines: [Line] {
        var seen: [String: Int] = [:]
        return draft.text.lines.enumerated().map { at, line in
            let n = seen[line.text, default: 0]
            seen[line.text] = n + 1
            return Line(id: "\(line.text)#\(n)", at: at, line: line)
        }
    }

    var body: some View {
        let onPicture = draft.id != nil
        VStack(alignment: .leading, spacing: 0) {
            Text(onPicture ? InboxImageCopy.text : InboxTextListCopy.title)
                .yoinRole(Tokens.type.titleLarge)
                .foregroundStyle(scheme.onSurface)
                .accessibilityAddTraits(.isHeader)
                .padding(.horizontal, 24)
                .padding(.top, 24)
                .padding(.bottom, 16)
            if !onPicture { nameField }
            SegmentChipRow(groups: [CopiedText.Rule.allCases], selected: [draft.text.rule], label: InboxTextListCopy.rule,
                           onTap: { rule in change(draft.text.by(rule), closes: true) }, scheme: scheme, style: .current, overContent: false)
                .padding(.top, onPicture ? 0 : 12)
            count
                .padding(.leading, 24)
                .padding(.trailing, 16)
                .padding(.top, 4)
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(lines) { one in
                        TextLineRow(line: one.line, open: open == one.at, last: one.at == draft.text.lines.count - 1, scheme: scheme,
                                    onOpen: { withAnimation(Yoin.spatial) { open = open == one.at ? nil : one.at } },
                                    onToggle: { change(draft.text.toggled(one.at)) },
                                    onSwap: { change(draft.text.swapped(one.at)) },
                                    onJoin: { change(draft.text.joined(one.at)) },
                                    onCut: { change(draft.text.cut(one.at, from: $0), closes: true) })
                            .transition(.opacity)
                    }
                }
                .padding(.bottom, 8)
            }
            .scrollDismissesKeyboard(.immediately)
            save(onPicture)
        }
        .onAppear {
            if name.isEmpty { name = draft.name ?? "" }
            if open == nil { open = Self.opened }
        }
    }

    private func change(_ text: CopiedText, closes: Bool = false) {
        withAnimation(Yoin.spatial) {
            if closes { open = nil }
            draft.text = text
        }
    }

    private var nameField: some View {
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
    }

    /// How many are taken, and the key that turns them all round: under it where the type is large.
    private var count: some View {
        let picked = Text(InboxTextListCopy.picked(draft.picked, draft.text.lines.count { $0.title != nil }))
            .yoinRole(Tokens.type.labelLarge)
            .monospacedDigit()
            .foregroundStyle(scheme.onSurfaceVariant)
            .contentTransition(.numericText())
        let all = Button(InboxTextListCopy.swapAll) { change(draft.text.swapped()) }
            .font(.gsf(14, .medium))
            .foregroundStyle(scheme.primary)
            .frame(minHeight: 44)
        let turns = draft.text.lines.contains { $0.artist != nil }
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: 8) {
                picked
                Spacer(minLength: 8)
                if turns { all.lineLimit(1) }
            }
            VStack(alignment: .leading, spacing: 0) {
                picked
                if turns { all }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(minHeight: 44)
    }

    private func save(_ onPicture: Bool) -> some View {
        // On a picture none is an answer too: the text goes.
        let off = !onPicture && draft.picked == 0
        return Button {
            let typed = name.trimmingCharacters(in: .whitespacesAndNewlines)
            onSave(typed.isEmpty ? fallback : typed, draft.artistLine)
        } label: {
            Text(!onPicture ? InboxTextListCopy.save(draft.picked) : draft.picked == 0 ? InboxImageCopy.done : InboxImageCopy.doneWith(draft.picked))
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(scheme.onPrimary)
                .frame(maxWidth: .infinity)
                .frame(minHeight: 52)
                .background(scheme.primary, in: .capsule)
        }
        .buttonStyle(PressScale())
        .disabled(off)
        .opacity(off ? 0.38 : 1)
        .accessibilityIdentifier("inboxTextSave")
        .padding(.horizontal, 24)
        .padding(.top, 8)
        .padding(.bottom, 16)
    }
}

/// One line as it was copied, over what it was taken for. A tap opens it: it can go with the next one, or be cut in two at
/// one of its words.
private struct TextLineRow: View {
    var line: CopiedLine
    var open: Bool
    var last: Bool
    var scheme: CoverScheme
    var onOpen: () -> Void
    var onToggle: () -> Void
    var onSwap: () -> Void
    var onJoin: () -> Void
    var onCut: (Int) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 4) {
                CookieTick(checked: line.isSong, label: line.title ?? line.text, scheme: scheme) { _ in onToggle() }
                Button(action: onOpen) {
                    said
                        .frame(maxWidth: .infinity, minHeight: 32, alignment: .leading)
                        .padding(.horizontal, 4)
                        .padding(.vertical, 8)
                        .contentShape(.rect(cornerRadius: 16))
                }
                .buttonStyle(.plain)
                .pointerHighlight()
                .accessibilityHint(InboxTextListCopy.edit)
                if line.artist != nil {
                    Button(action: onSwap) {
                        YoinIcon("unfold_more", size: 20)
                            .foregroundStyle(scheme.onSurfaceVariant)
                            .frame(width: 44, height: 44)
                            .contentShape(.rect)
                    }
                    .buttonStyle(PressScale())
                    .pointerHighlight()
                    .accessibilityLabel(InboxTextListCopy.swap)
                }
            }
            .padding(.leading, 12)
            .padding(.trailing, 12)
            if open { LineTools(line: line, last: last, scheme: scheme, onJoin: onJoin, onCut: onCut).transition(.opacity) }
        }
        .clipped()
    }

    @ViewBuilder private var said: some View {
        let faded = line.isSong ? 1 : 0.5
        VStack(alignment: .leading, spacing: 0) {
            if line.title == nil || line.text.trimmingCharacters(in: .whitespacesAndNewlines) != line.title {
                Text(line.text)
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .lineLimit(open ? 6 : 2)
            }
            if let title = line.title {
                Text(title)
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(scheme.onSurface.opacity(faded))
                    .lineLimit(2)
                Text(line.artist ?? InboxTextListCopy.noArtist)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant.opacity(faded))
                    .lineLimit(1)
            }
        }
        .multilineTextAlignment(.leading)
        .animation(Yoin.effects, value: line.isSong)
    }
}

/// An open line's: the words it can be cut before, and the way to join the next one to it.
private struct LineTools: View {
    var line: CopiedLine
    var last: Bool
    var scheme: CoverScheme
    var onJoin: () -> Void
    var onCut: (Int) -> Void

    var body: some View {
        let words = YoinInboxPictures.shared.words(text: line.text, characters: false)
        VStack(alignment: .leading, spacing: 8) {
            if words.count > 1 {
                Text(InboxTextListCopy.cut).yoinRole(Tokens.type.labelLarge).foregroundStyle(scheme.onSurfaceVariant)
                SyncMetaFlow(spacing: 4, lineSpacing: 4) {
                    ForEach(words.dropFirst(), id: \.start) { word in
                        Button { onCut(Int(word.start)) } label: {
                            Text(word.text)
                                .yoinRole(Tokens.type.bodyMedium)
                                .foregroundStyle(scheme.onSurface)
                                .lineLimit(1)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 8)
                                .background(scheme.surfaceContainerHighest, in: .rect(cornerRadius: 12, style: .continuous))
                                .frame(maxWidth: 240, minHeight: 44)
                                .contentShape(.rect)
                        }
                        .buttonStyle(PressScale())
                        .pointerHighlight()
                        .accessibilityLabel("\(InboxTextListCopy.cut) \(word.text)")
                    }
                }
            }
            if !last {
                Button(InboxTextListCopy.join, action: onJoin)
                    .font(.gsf(14, .medium))
                    .foregroundStyle(scheme.primary)
                    .frame(minHeight: 44)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        // Under the line's own words.
        .padding(.leading, 68)
        .padding(.trailing, 24)
        .padding(.bottom, 12)
    }
}

import SwiftUI

/*
 * Library search's pieces that another surface searching the library draws the same way (YOI-94: the note
 * editor's @ picker is Library search as a picker): the search field, and the faces of the Artists and Albums
 * grid cells. SearchView wraps them in its own buttons, menus and morphs; the picker in a pick.
 */

/// Library search's field (Android SearchBarDefaults.InputField): the magnifier, the field, and ✕ once there is
/// text, on the search glass. Library's header pill has the same metrics (icon 24, 12 gap, 16 type, 56 tall,
/// 16 in), so the two read as one field. [overlay] lies over the field's text (Search's link rewrite).
struct SearchFieldPill<Overlay: View>: View {
    var placeholder: String
    @Binding var text: String
    var focus: FocusState<Bool>.Binding
    var scheme: CoverScheme
    /// The typed text is hidden (Search's rewrite draws it instead).
    var textHidden = false
    var onSubmit: () -> Void = {}
    @ViewBuilder var overlay: () -> Overlay

    var body: some View {
        HStack(spacing: 12) {
            YoinIcon("search", size: 24).foregroundStyle(Yoin.inkVariant)
            ZStack(alignment: .leading) {
                TextField(placeholder, text: $text)
                    .font(.gsf(16))
                    .focused(focus)
                    .submitLabel(.search)
                    .opacity(textHidden ? 0 : 1)
                    .onSubmit(onSubmit)
                overlay()
            }
            // Android InputField trailingIcon: Close (clear) once
            // there is text, nothing before. No mic: Android has
            // no voice search.
            if !text.isEmpty {
                Button { text = "" } label: {
                    YoinIcon("close", size: 16).foregroundStyle(Yoin.inkVariant)
                        .frame(width: 32, height: 32)
                        .contentShape(.circle)
                }
                .buttonStyle(.plain).pointerHighlight()
                .accessibilityLabel("Clear search")
                .transition(.opacity.animation(Yoin.effects))
            }
        }
        .padding(.horizontal, 16)
        .frame(height: SearchView.fieldHeight)
        .labSearchGlass(scheme: scheme, in: .capsule)
    }
}

extension SearchFieldPill where Overlay == EmptyView {
    init(placeholder: String, text: Binding<String>, focus: FocusState<Bool>.Binding, scheme: CoverScheme,
         onSubmit: @escaping () -> Void = {}) {
        self.init(placeholder: placeholder, text: text, focus: focus, scheme: scheme, onSubmit: onSubmit) { EmptyView() }
    }
}

/// An Artists grid cell (Library's ArtistGridItem): the circle, its name, its line under it.
struct SearchArtistCellFace: View {
    var name: String
    var palette: CoverPalette
    var seed: Int
    var subtitle: String
    var cell: CGFloat
    var scheme: CoverScheme

    var body: some View {
        VStack(alignment: .center, spacing: 0) {
            EntityBackdrop(entity: .artist, palette: palette, seed: seed, size: cell, stroke: scheme.primary)
            Spacer().frame(height: Tokens.library.COVER_TO_TITLE.cg)
            Text(name).lineLimit(1).yoinRole(Tokens.type.titleSmall).foregroundStyle(scheme.onSurface)
            Text(subtitle).lineLimit(1).yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(scheme.onSurfaceVariant)
        }
        .frame(width: cell, alignment: .center)
    }
}

/// An Albums grid cell (Library's AlbumCard): cover, 5, titleSmall, bodySmall (12); an artist's centred.
struct SearchAlbumCellFace: View {
    var album: Album
    var isArtist = false
    /// The second line (the artist; an artist's album count).
    var subtitle: String
    var cell: CGFloat
    var scheme: CoverScheme

    var body: some View {
        VStack(alignment: isArtist ? .center : .leading, spacing: 0) {
            EntityBackdrop(entity: isArtist ? .artist : .album, palette: album.palette, seed: album.seed, size: cell,
                           stroke: scheme.primary)
            Spacer().frame(height: Tokens.library.COVER_TO_TITLE.cg)
            Text(isArtist ? album.artist : album.title)
                .lineLimit(1)
                .yoinRole(Tokens.type.titleSmall)
                .foregroundStyle(scheme.onSurface)
            Text(subtitle)
                .lineLimit(1)
                .yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(scheme.onSurfaceVariant)
        }
        .frame(width: cell, alignment: isArtist ? .center : .leading)
    }
}

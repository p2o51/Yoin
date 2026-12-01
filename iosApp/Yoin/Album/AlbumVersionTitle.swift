import SwiftUI

/// An album's version ("Deluxe", "全景声") as a small tonal tag after its name (on tiles and rows a plain
/// [ReleaseLabel], `plainTag`), wherever the name is shown (Android AlbumVersionTitle, #154; 51 2026-11-06:
/// not only the album page). The value is the server's, never translated; the
/// name drops the " (version)" the server appended, so it isn't said twice.
struct AlbumVersionTitle<Title: View>: View {
    var album: Album
    var scheme: CoverScheme
    var spacing: CGFloat = 6
    /// Over the album page's white header twin.
    var onBar = false
    /// The title's point size, for the Explicit "E" after the name (and its tag) when the release is marked
    /// explicit (Android PR #343; on iOS the E follows the title everywhere, option B). Nil: no E here.
    var explicitSize: CGFloat? = nil
    /// A tile's or a row's version: plain, fainter, smaller text ([ReleaseLabel], owner 2026-11-29) instead of
    /// the tonal chip, which stays on the album page's header.
    var plainTag = false
    /// The name as the caller draws it (font, color, line limit).
    @ViewBuilder var title: (String) -> Title

    var body: some View {
        if let size = explicitSize, album.isExplicit {
            ExplicitTitle(text: album.title, explicit: true, fontSize: size,
                          color: onBar ? Color.white : scheme.onSurfaceVariant) { nameAndTag }
        } else {
            nameAndTag
        }
    }

    @ViewBuilder private var nameAndTag: some View {
        if let tag = album.versionTag {
            // The tag only where the name and the whole tag fit; on a narrow card the name alone
            // (a squeezed "H…" tag says nothing).
            ViewThatFits(in: .horizontal) {
                if plainTag, let label = ReleaseMarks.joinLabels([tag]) {
                    // Set on the name's baseline, like a suffix; the row's baseline stays the name's.
                    HStack(alignment: .firstTextBaseline, spacing: spacing) {
                        title(album.titleWithoutVersion).fixedSize(horizontal: true, vertical: false)
                        ReleaseLabel(text: label, scheme: scheme).fixedSize()
                    }
                } else {
                    HStack(spacing: spacing) {
                        title(album.titleWithoutVersion).fixedSize(horizontal: true, vertical: false)
                        AlbumVersionTag(version: tag, scheme: scheme, onBar: onBar).fixedSize()
                            // The row's first baseline is the name's, not the smaller centred tag's (the E after
                            // the row stands on it): the tag reports one far below, the stack takes the topmost.
                            .alignmentGuide(.firstTextBaseline) { $0.height + 10_000 }
                    }
                }
                title(album.titleWithoutVersion)
            }
        } else {
            title(album.title)
        }
    }
}

/// The version as a small tonal block, like the format tags (Android AlbumVersionTag).
struct AlbumVersionTag: View {
    var version: String
    var scheme: CoverScheme
    /// Over the album page's spectrum bar: white on a white wash.
    var onBar = false

    var body: some View {
        Text(version)
            .lineLimit(1)
            .truncationMode(.tail)
            .yoinRole(Tokens.type.labelSmall)
            .foregroundStyle(onBar ? Color.white : scheme.onSecondaryContainer)
            .padding(.horizontal, 6)
            .padding(.vertical, 1)
            .background(onBar ? Color.white.opacity(0.18) : scheme.secondaryContainer,
                        in: .rect(cornerRadius: 6))
    }
}

/// A release's labels on a tile or a row (owner 2026-11-29): the kind (EP / Single) and the version as plain text,
/// no chip, so they don't read as the same kind of badge as the solid E. 10 pt Google Sans Flex Medium, no
/// tracking, 14 line, onSurfaceVariant at :shared's row alpha; several are one string ("EP · 全景声",
/// `ReleaseMarks.joinLabels`). The album page's header keeps `AlbumVersionTag`.
struct ReleaseLabel: View {
    var text: String
    var scheme: CoverScheme

    var body: some View {
        Self.styled(text)
            .lineLimit(1)
            .truncationMode(.tail)
            .tracking(0)
            .frame(minHeight: ReleaseMarks.labelLineHeight)
            .foregroundStyle(scheme.onSurfaceVariant.opacity(ReleaseMarks.rowLabelAlpha))
    }

    /// [text] on one baseline: Latin at the label size, CJK a size down and lifted, the "·" lifted (owner 2026-11-30:
    /// "EP · 全景声" read as two sizes on two lines).
    static func styled(_ text: String) -> Text {
        let size = ReleaseMarks.labelTextSize
        let cjk = size * ReleaseMarks.labelCjkScale
        return ReleaseMarks.labelRuns(text).reduce(Text(verbatim: "")) { line, run in
            switch run {
            case .latin(let s): line + Text(verbatim: s).font(.gsf(size, .medium))
            case .cjk(let s):
                line + Text(verbatim: s).font(.gsf(cjk, .medium)).baselineOffset(cjk * ReleaseMarks.labelCjkRiseEm)
            case .dot(let s):
                line + Text(verbatim: s).font(.gsf(size, .medium)).baselineOffset(size * ReleaseMarks.labelDotRiseEm)
            }
        }
    }
}

import SwiftUI

/// What a pull to one side means: its mark and colours before the line and past it, and its words before and after
/// letting go. One look for every sideways pull in the app (Android SwipePill.kt).
struct SwipePillLook {
    var icon: String
    /// Past the line: the done mark ([solidAdded] draws the Library's own, filled).
    var armedIcon: String
    var solidAdded = false
    var label: String
    var doneLabel: String
    var container: Color
    var onContainer: Color
    var armedContainer: Color
    var onArmedContainer: Color

    static func addToLibrary(_ s: CoverScheme) -> SwipePillLook {
        SwipePillLook(icon: "library_add", armedIcon: "library_added", solidAdded: true,
                      label: InboxCopy.addToLibrary, doneLabel: InboxCopy.addedToLibrary,
                      container: s.secondaryContainer, onContainer: s.onSecondaryContainer,
                      armedContainer: s.primary, onArmedContainer: s.onPrimary)
    }

    static func checkSongs(_ s: CoverScheme) -> SwipePillLook {
        SwipePillLook(icon: "playlist", armedIcon: "playlist", label: InboxPlaylistCopy.check, doneLabel: InboxPlaylistCopy.check,
                      container: s.secondaryContainer, onContainer: s.onSecondaryContainer,
                      armedContainer: s.primary, onArmedContainer: s.onPrimary)
    }

    static func archive(_ s: CoverScheme) -> SwipePillLook {
        SwipePillLook(icon: "folder", armedIcon: "check", label: InboxCopy.archive, doneLabel: InboxCopy.archived,
                      container: s.tertiaryContainer, onContainer: s.onTertiaryContainer,
                      armedContainer: s.tertiary, onArmedContainer: s.onTertiary)
    }
}

/// The pill's mark: it turns into the done one as the pull crosses the line.
struct SwipePillIcon: View {
    var look: SwipePillLook
    var armed: Bool

    var body: some View {
        ZStack {
            if armed {
                YoinIcon(look.armedIcon, size: 24)
                    .foregroundStyle(look.onArmedContainer)
                    .overlay { if look.solidAdded { Self.plate(look.onArmedContainer, tick: look.armedContainer) } }
                    .transition(.scale(scale: 0.4).combined(with: .opacity))
            } else {
                YoinIcon(look.icon, size: 24)
                    .foregroundStyle(look.onContainer)
                    .transition(.asymmetric(insertion: .scale(scale: 0.4).combined(with: .opacity), removal: .opacity))
            }
        }
        .frame(width: 24, height: 24)
        .animation(Yoin.spatialFast, value: armed)
    }

    /// `library_added` with its front plate filled and the tick in the pill's own colour (the family has no filled
    /// one): laid over the outline on the symbol's own 24 by 24 grid, as Android draws it.
    private static func plate(_ ink: Color, tick: Color) -> some View {
        Canvas { context, size in
            let unit = size.width / 24
            context.fill(Path(roundedRect: CGRect(x: 7.75 * unit, y: 3.75 * unit, width: 12.5 * unit, height: 12.5 * unit),
                              cornerRadius: 3.9 * unit), with: .color(ink))
            var mark = Path()
            mark.move(to: CGPoint(x: 10.95 * unit, y: 10.1 * unit))
            mark.addLine(to: CGPoint(x: 13.15 * unit, y: 12.3 * unit))
            mark.addLine(to: CGPoint(x: 17.2 * unit, y: 8.25 * unit))
            context.stroke(mark, with: .color(tick), style: StrokeStyle(lineWidth: 1.8 * unit, lineCap: .round, lineJoin: .round))
        }
    }
}

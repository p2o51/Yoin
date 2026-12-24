import SwiftUI

/*
 * Two-column Focus without lyrics (Android FocusSoloLayout, 51): the cover as high as the window, flush against its right
 * side; everything set in type in one column on the left. iPads have no camera cutout, so the cover never goes left.
 */

/// The `cover` (x y w h, points) and the text column beside it.
struct FocusSoloLayout: Equatable {
    var cover: [Float]
    var columnX: Float
    var columnWidth: Float
}

/// Between the column and the cover's dissolving side (points).
private let focusSoloGap: Float = 24
/// How far that side's ink runs on past it, a share of the cover: a column with room to spare ends before it.
private let focusSoloDissolve: Float = 0.13
private let focusSoloColumnMax: Float = 440
/// The least the column keeps (points): the keys and the wave with its times beside it.
let focusSoloColumnMin: Float = 300
/// The About facts' room (points) over the artist in two columns without lyrics: two rows.
let focusSoloAboutHeight: Float = 58

/// `textLeft` in from the window's edge. A window too narrow for both keeps the column's `columnMin` and gives the cover
/// less than its height: still in the corner, its foot in the ink.
func focusSoloLayout(_ width: Float, _ height: Float, textLeft: Float,
                     columnMin: Float = focusSoloColumnMin) -> FocusSoloLayout {
    let room = width - textLeft - focusSoloGap
    let side = max(min(height, room - columnMin), 0)
    let column = min(max(room - side * (1 + focusSoloDissolve), columnMin), focusSoloColumnMax)
    return FocusSoloLayout(cover: [width - side, 0, side, side], columnX: textLeft, columnWidth: column)
}

/// The dissolving edges of that cover: the one toward the text, and the foot of one that is less than the window's height.
func focusSoloEdges(short: Bool) -> [Float] { [1, 0, 0, short ? 1 : 0] }

/// How much of the keys shows with the transport this far `away` (Android focusKeysAlpha): they come in once the lyrics
/// have begun to make room, and are gone before those take it back, so a line and a key are never drawn over each other.
func focusKeysAlpha(_ away: Double) -> Double { min(max((1 - away - 0.3) / 0.7, 0), 1) }

/// Entering, the keys are gone before the first line gathers under them, on the stage's own progress `e`.
func focusKeysCap(_ e: Float) -> Float { 1 - Float(sstep(0, 0.28, Double(e))) }

/// The transport over Focus's lyrics stepping away. The stage's clock moves it (`FocusInkHost.keysShown`) together with
/// the lines that make room for it: as a SwiftUI animation of its own the glass keys flickered, drawn at the end of the
/// fade and on its way in turn. The keys take touches only while most of them shows.
struct FocusKeysFade: ViewModifier {
    var host: FocusInkHost

    func body(content: Content) -> some View {
        content
            .opacity(focusKeysAlpha(1 - host.keysShown))
            .allowsHitTesting(host.keysShown > 0.5)
    }
}

import SwiftUI

/*
 * The spine laid flat (Android NowPlayingSpineTicker.kt, #486; owner 2026-12-06, YOI-5:
 * 「这个只有一行显示的应该是和书脊一样的啊…就是那个轮播的」): the spine's facts on one line, one at a time.
 * Same facts in the same order (`NowPlayingSpine.items`: the lyrics' credits, else the cached About credits, then a
 * Subsonic server's facts), the same 9 s dwell and one-line landing, the label quiet and the value in the line's
 * ink; a long value ends in an ellipsis (the line is wide, it doesn't pan). A tap opens About.
 *
 * iPad: the two-column player (option A) keeps About and Note as tabs over the right column, so there is no
 * one-line About / Notes shelf to replace (Android's sits between the cover and the controls). The ticker takes
 * that place in the left column instead — under the title, over the transport — only where the height leaves a
 * line's room beside the block at rest (the cover never shrinks for it), and steps away in focus. No facts (only
 * the album · artist · title fallback): no ticker.
 */
enum SpineTicker {
    /// The ticker's row: one labelLarge line in a 44 pt tap target.
    static let height: CGFloat = 44

    /// The spine's facts the ticker shows: its labelled lines (the album · artist · title fallback isn't a fact).
    static func items(_ spine: [SpineItem]) -> [SpineItem] { spine.filter { !$0.label.isEmpty } }

    /// The fact shown at step [raw] over [size] facts: the step's own, unless the spine beside the cover shows that
    /// one now ([spineCurrent]), then the one after it (Android `tickerIndex`).
    static func index(raw: Int, size: Int, spineCurrent: Int?) -> Int {
        guard size > 0 else { return 0 }
        let i = ((raw % size) + size) % size
        if let s = spineCurrent, size > 1, i == ((s % size) + size) % size { return (i + 1) % size }
        return i
    }

    /// How long a fact holds, in seconds: the spine's dwell, twice that with Reduce Motion (and no landing). Beside
    /// the spine the first holds half as long, so the two never turn at once (Android `tickerDwellMs`).
    static func dwell(reduced: Bool, first: Bool, besideSpine: Bool) -> Double {
        let d = reduced ? NowPlayingSpine.dwell * 2 : NowPlayingSpine.dwell
        return first && besideSpine ? d / 2 : d
    }

    /// Whether the two columns' left block has a line's room for the ticker: the row's height less the block at rest
    /// (cover, title, transport and their gaps), with the title still under the cover.
    static func fits(rowHeight: CGFloat, block: CGFloat, titleInBar: Bool) -> Bool {
        !titleInBar && rowHeight - block >= height
    }
}

/// The spine's [items] on one line, one at a time; [songKey] restarts it at the first. [besideSpine]: the spine
/// shows next to the cover too ([spineCurrent] its fact now): the ticker starts one ahead, half a dwell out of step,
/// and never shows the spine's fact. A tap, or VoiceOver's action, calls [onOpen].
struct NowPlayingSpineTickerView: View {
    var items: [SpineItem]
    var songKey: String
    var ink: Color
    var besideSpine = false
    var spineCurrent: Int? = nil
    var onOpen: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var raw = 0

    private struct Frame: Hashable {
        var songKey: String
        var index: Int
    }

    private var start: Int { besideSpine && items.count > 2 ? 1 : 0 }

    var body: some View {
        let count = items.count
        let shown = SpineTicker.index(raw: raw, size: count, spineCurrent: spineCurrent)
        let frame = Frame(songKey: songKey, index: shown)
        Button(action: onOpen) {
            ZStack(alignment: .leading) {
                if count > 0 {
                    line(items[shown])
                        .id(frame)
                        // Android oneLineLyricLanding, as the spine: the next fact grows from 94 % at its start and
                        // rises a sixth of the line; the old one settles back and fades. Reduce Motion: a cut.
                        .transition(reduceMotion ? .identity : .asymmetric(
                            insertion: .scale(scale: 0.94, anchor: .leading)
                                .combined(with: .offset(y: OneLineLyricLine.rise))
                                .combined(with: .opacity.animation(Yoin.effects)),
                            removal: .scale(scale: 0.94, anchor: .leading)
                                .combined(with: .opacity.animation(Yoin.spatialFast))))
                }
            }
            .frame(maxWidth: .infinity, minHeight: SpineTicker.height, alignment: .leading)
            .contentShape(.rect)
            .animation(reduceMotion ? nil : Yoin.spatial, value: frame)
        }
        .buttonStyle(PressScale())
        .task(id: [songKey, String(raw), String(count), String(reduceMotion), String(besideSpine)]) {
            guard count > 1 else { return }
            let wait = SpineTicker.dwell(reduced: reduceMotion, first: raw == start, besideSpine: besideSpine)
            try? await Task.sleep(for: .seconds(wait / LaunchConfig.animationSpeed))
            guard !Task.isCancelled else { return }
            raw += 1
        }
        .onChange(of: songKey, initial: true) { raw = start }
        // VoiceOver reads the fact on screen and offers one action: open About.
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(count > 0 ? [items[shown].label, items[shown].value].filter { !$0.isEmpty }
            .joined(separator: ", ") : "")
        .accessibilityAddTraits(.isButton)
        .accessibilityAction(named: String(localized: "np.ticker.openAbout", defaultValue: "Open About"), onOpen)
    }

    /// One fact, set as the spine sets it: the label quiet (60 %, regular), two spaces, the value in the line's ink.
    private func line(_ item: SpineItem) -> some View {
        let role = Tokens.type.labelLarge
        var value = AttributedString(item.value)
        value.foregroundColor = ink
        var label = AttributedString(item.label + "  ")
        label.foregroundColor = ink.opacity(0.6)
        label.font = .gsf(role.size.cg, .regular)
        return Text(label + value).font(.gsf(role.size.cg, Font.Weight(gsf: role.weight)))
            .tracking(role.letterSpacing.cg)
            .lineLimit(1)
            .truncationMode(.tail)
    }
}

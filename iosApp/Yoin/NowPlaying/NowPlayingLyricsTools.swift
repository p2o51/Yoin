import CoreHaptics
import SwiftUI
import UIKit

// The expanded Lyrics page's tools, ported from Android:
// - LyricsActionBar.kt: four keys — Search, Translate, Select (✓), Recenter —
//   8 pt apart, the pressed one widening into its neighbours (M3 Expressive
//   ButtonGroup press, ExpandedRatio 0.15). Here each key is the NP pills'
//   primary-tinted Liquid Glass (Glass Lab "npPills"), all four in one
//   GlassEffectContainer.
// - LyricsSelectionBar: select mode's keys in the same slot — Done (✕,
//   emphasized), Copy, Share as image, Edit lyrics.
// - LyricsFullscreenPane.kt: the expanded list (follows the playhead until
//   the user scrolls; tap a line to seek; in select mode, tap to pick).
// - LyricsSheets.kt: the lyrics search and the LRC editor.

/// One lyric key (Android `LyricsActionIcon`).
struct LyricKey: Identifiable {
    var id: String { icon }
    var icon: String
    var label: String
    var enabled = true
    /// The key that leaves a mode reads stronger than the actions beside it.
    var emphasized = false
    /// Translate while its own translation runs: lit, pulsing, taps ignored.
    var busy = false
    var action: () -> Void
}

/// Android `LyricsKeyRow`: 52 pt keys, 8 pt apart, press widening.
struct LyricKeyRow: View {
    var keys: [LyricKey]
    var scheme: CoverScheme
    var size: CGFloat = 52
    /// Each key's width on a tight row (shared `lyricsKeyFit`: never under 44); nil: square keys.
    var keyWidth: CGFloat? = nil
    var spacing: CGFloat = Self.gap
    @State private var pressed: Int?
    @Environment(\.colorScheme) private var colorScheme

    static let gap: CGFloat = 8

    var body: some View {
        let widths = LyricsRules.keyWidths(count: keys.count, key: keyWidth ?? size) { $0 == pressed ? 1 : 0 }
        GlassEffectContainer(spacing: 0) {
            HStack(spacing: spacing) {
                ForEach(Array(keys.enumerated()), id: \.element.id) { i, key in
                    keyButton(key, index: i, width: widths[i])
                }
            }
        }
        .animation(Yoin.spatialFast, value: pressed)
    }

    private func keyButton(_ key: LyricKey, index: Int, width: CGFloat) -> some View {
        let lab = GlassLab.shared
        let shape = RoundedRectangle(cornerRadius: size * 0.31, style: .continuous)
        // The pills' ink: neutral glass uses onSurface; opaque / dense accent surfaces
        // (including dark + Solid Surfaces and World's dense accent) use onPrimary so
        // dark-mode Tone 80 primary fills never get white ink; thin dark glass keeps white.
        let neutral = lab.oneAccentPerLayer ? !key.emphasized : lab.neutralTint("npPills")
        let surfaceId = lab.oneAccentPerLayer ? "npFloating" : "npPills"
        let accentStrength: Double = lab.oneAccentPerLayer ? (key.emphasized ? 1.2 : 0.6) : (key.emphasized ? 1.5 : 1)
        let ink: Color = neutral
            ? scheme.onSurface
            : (lab.usesAccentOnColor(surfaceId, dark: colorScheme == .dark, strength: accentStrength)
                ? scheme.onPrimary : Color.white)
        let live = key.enabled || key.busy
        return Button {
            if key.enabled, !key.busy { key.action() }
        } label: {
            YoinIcon(key.icon, size: 24)
                .symbolEffect(.pulse, options: .repeating, isActive: key.busy)
                .foregroundStyle(ink.opacity(live ? 1 : 0.38))
                .labContrast(key.emphasized ? "transportPrimary" : "npPills")
                .frame(width: width, height: size)
                .contentShape(shape)
                .modifier(LyricKeyGlass(emphasized: key.emphasized, scheme: scheme, shape: shape))
                .animation(Yoin.effects, value: live)
        }
        .buttonStyle(LyricKeyPress(index: index, pressed: $pressed))
        .disabled(!key.enabled && !key.busy)
        .accessibilityLabel(key.label)
    }
}

enum LyricKeyStyle {
    @MainActor
    static func ink(emphasized: Bool, scheme: CoverScheme, colorScheme: ColorScheme) -> Color {
        let lab = GlassLab.shared
        let neutral = lab.oneAccentPerLayer ? !emphasized : lab.neutralTint("npPills")
        let surfaceId = lab.oneAccentPerLayer ? "npFloating" : "npPills"
        let accentStrength: Double = lab.oneAccentPerLayer ? (emphasized ? 1.2 : 0.6) : (emphasized ? 1.5 : 1)
        return neutral
            ? scheme.onSurface
            : (lab.usesAccentOnColor(surfaceId, dark: colorScheme == .dark, strength: accentStrength)
                ? scheme.onPrimary : Color.white)
    }
}

struct LyricKeyGlass<S: Shape>: ViewModifier {
    var emphasized: Bool
    var scheme: CoverScheme
    var shape: S
    @Environment(\.colorScheme) private var colorScheme

    func body(content: Content) -> some View {
        if GlassLab.shared.oneAccentPerLayer {
            content.npPillGlass("npFloating", tint: emphasized ? scheme.primary : scheme.surfaceContainerHighest,
                                strength: emphasized ? 1.2 : 0.6, in: shape)
        } else if emphasized {
            // Android: primary (the others primaryContainer) — here a denser primary tint.
            content.npPillGlass(tint: scheme.primary, strength: 1.5, in: shape)
        } else {
            content.labGlass("npPills", scheme: scheme, brand: .brand(dark: colorScheme == .dark),
                             auto: scheme.primary, in: shape)
        }
    }
}

/// Reports the held key to the row (its width springs open) and scales a touch.
private struct LyricKeyPress: ButtonStyle {
    var index: Int
    @Binding var pressed: Int?

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .onChange(of: configuration.isPressed) { _, down in
                if down { pressed = index } else if pressed == index { pressed = nil }
            }
            .pointerHighlight()
    }
}

// MARK: - Expanded lyrics list (Android LyricsFullscreenPane)

/// Leaf observer that reads the 4 Hz playback position and only writes `active`
/// when the active lyric line index actually changes, isolating `ExpandedLyricsList`
/// from 4×/sec full-list rebuilds.
private struct ActiveLyricLineWatcher: View {
    @Environment(AppModel.self) private var model
    /// YOI-70: a progress-bar drag's time, while one runs.
    @Environment(NowPlayingScrubPreview.self) private var scrubPreview: NowPlayingScrubPreview?
    var loaded: NowPlayingData.LoadedLyrics
    @Binding var active: Int
    /// YOI-144: while the progress bar is dragged, the finger's share of the active line (nil otherwise).
    @Binding var scrub: CGFloat?

    /// The time the lyrics show: the song's, or the finger's while the progress bar is dragged.
    @MainActor static func shownSec(_ model: AppModel, _ scrubPreview: NowPlayingScrubPreview?) -> Double {
        let live = model.player.currentTrack != nil
            ? model.player.progress.positionSec
            : Double(model.mockPlayback.positionSec)
        return scrubPreview?.shownSec(live) ?? live
    }

    var body: some View {
        let sec = Self.shownSec(model, scrubPreview)
        let index = loaded.activeIndex(positionSec: sec)
        let fraction = scrubPreview?.holdsTime == true ? loaded.scrubFraction(active: index, positionSec: sec) : nil
        Color.clear
            .allowsHitTesting(false)
            .onChange(of: index, initial: true) { _, now in
                if now != active { active = now }
            }
            .onChange(of: fraction, initial: true) { _, now in
                if now != scrub { scrub = now }
            }
    }
}

/// One row of the expanded lyrics list (Android `LyricsListRow`, YOI-48). Its `id` is the row's ScrollView id
/// and depends only on what the row is, never on the playhead, so a row keeps its id (and its place) for the
/// song's whole life: through loading, the lyrics arriving and the lines lighting up.
enum LyricsListRow: Hashable {
    /// The song's title card (title + artist): item 0 whenever the page has one.
    case header
    /// The loading indicator, or the no-lyrics sheet, under the title card.
    case status
    case line(Int)
    /// The room under the last line.
    case tail

    /// The header is -1 (a tap on it seeks to the start, `lyricLineTapped(-1)`); line i is i.
    var id: Int {
        switch self {
        case .header: -1
        case .status: -2
        case .line(let i): i
        case .tail: -3
        }
    }

    /// The list's rows in order (Android `lyricsListRows`): the title card (when the page has one), then the
    /// lines — or, until there are any, the status row — then the tail. iOS's expanded list has no up-next
    /// block (the outro lives in the resting lyric window), so Android's `UpNext*` rows have no counterpart.
    static func rows(hasHeader: Bool, lineCount: Int) -> [LyricsListRow] {
        var rows: [LyricsListRow] = hasHeader ? [.header] : []
        if lineCount == 0 && hasHeader { rows.append(.status) }
        rows += (0..<max(lineCount, 0)).map(LyricsListRow.line)
        rows.append(.tail)
        return rows
    }
}

struct ExpandedLyricsList: View {
    var lines: [String]
    var times: [Int64]
    var translations: [String?]
    /// Nil while the song's lyrics load, or when it has none (`status` says which).
    var loaded: NowPlayingData.LoadedLyrics?
    /// The song's title card (Android YOI-48): faint (`titleCardAlpha`), never lit, always the first row.
    /// Nil: no card.
    var title: String? = nil
    var artist: String? = nil
    /// What the status row under the card shows while there are no lines.
    var status: Status? = nil
    /// The page's height: the status row takes `statusShare` of it, arriving lines rise a twelfth of it.
    var pageHeight: CGFloat = 0
    /// Follows the playhead (Android `autoScrollEnabled && !selecting`).
    var follow: Bool
    var recenterTick: Int
    var selecting: Bool
    var selected: Set<Int>
    var limitNudge: Bool
    var scheme: CoverScheme
    var onUserScroll: () -> Void
    var onTap: (Int) -> Void
    /// Two-column focus (Android LyricsFullscreenPane halftoneFocus): every
    /// line prints through fine dots; the current line is solid, the next
    /// two stay readable.
    var halftone: Bool = false
    /// The lines' size and their translations' (the phone's 24 / 16; iPad's two columns scale with the column,
    /// `DualPaneBudget.lyricType`: 37 / 23 on a 13" landscape window, 33 / 20 on an 11").
    var lineSize: CGFloat = 24
    var translationSize: CGFloat = 16
    /// The soft edges the list fades into (and the seat keeps the sung line between).
    var edges: Edges = .standard
    /// Room under the last line (the phone's 96); the two columns leave enough for the last line to reach
    /// the seat, as Apple Music's lyrics do, instead of the list ending in a band at the column's foot.
    var tailRoom: CGFloat = 96
    /// Two columns (Android LyricsFullscreenPane): the seat is read again from
    /// the window once it holds still after a resize — focus folds the tools
    /// away and the page grows — and the line glides to it.
    var reseatOnResize: Bool = false
    /// Each new current line (two-column focus's edge band swells with it).
    var onActiveLine: ((Int) -> Void)? = nil

    /// Android LyricsRowInset: rows reach this far past the page edge.
    static let rowInset: CGFloat = 12

    enum Status: Equatable {
        case loading
        case missing
    }
    /// Android TitleCardAlpha: about a line two away from the focus, so it labels the page without reading as
    /// a lyric.
    static let titleCardAlpha: Double = 0.5
    /// Android LyricsStatusRowFraction: the loading / no-lyrics row's share of the page under the card.
    static let statusShare: CGFloat = 0.75
    /// Android LyricsArrivalRiseDivisor: arriving lines rise from this fraction of the page below their place.
    static let arrivalRiseDivisor: CGFloat = 12

    /// The list's top and bottom fades.
    struct Edges: Equatable {
        var top: CGFloat
        var bottom: CGFloat
        /// The window's top fade (the mask) and bottom fade (LyricsEdgeFade).
        static let standard = Edges(top: fadeTop, bottom: fadeBottom)
    }
    /// The two columns' list runs the column's full height (from under the tabs to the tools), so it fades
    /// over a reading line at each end instead of the phone's thin 16 at the top.
    static let wideEdges = Edges(top: 48, bottom: 96)

    /// A row's vertical padding: the phone's 6 at 24, growing with the type so larger lines keep their air.
    static func rowPadding(lineSize: CGFloat) -> CGFloat { max(6, (lineSize / 4).rounded()) }

    @Environment(AppModel.self) private var model
    @Environment(NowPlayingScrubPreview.self) private var scrubPreview: NowPlayingScrubPreview?

    var synced: Bool { loaded?.synced ?? false }
    /// The playhead's active line (-1 = before the first line, or unsynced).
    /// Updated by `ActiveLyricLineWatcher` only when the line index actually changes so
    /// the 4 Hz playback position tick never rebuilds the entire lyric list 4×/sec.
    @State private var active: Int = -1
    /// YOI-144: a progress-bar drag's share of the active line (`ActiveLyricLineWatcher`); nil without a drag.
    @State private var scrub: CGFloat?
    @State private var cachedLyricScript: YoinCJKScript? = nil
    @State private var cachedTranslationScript: YoinCJKScript? = nil
    /// The lines' arrival under a card that holds still (Android linesArrivalAlpha / RisePx): 0 while the
    /// song's lyrics load, springing to 1 as they arrive.
    @State private var arrival: CGFloat = 1

    /// Where the list is right now (a box, so scrolling doesn't re-render the rows).
    @State private var offset = OffsetBox()
    /// The list's live geometry, kept off the render path: the offset, the window's height and
    /// each row's frame in the content (the seat is computed from them, as Android's
    /// lyricsFocusScrollOffsetPx is from the list's layout info).
    final class OffsetBox {
        var y: CGFloat = 0
        var viewport: CGFloat = 0
        var contentHeight: CGFloat = 0
        var rows: [Int: CGRect] = [:]
        /// The window's top on the screen (global), for the screen seat.
        var windowTop: CGFloat = 0
        /// The window top when the line was last seated (`1pt` guard for tool-row collapse below).
        var seatWindowTop: CGFloat?
        /// Last settled fraction inside the clean band, used to debounce <=16pt shifts.
        var settledSeatFraction: CGFloat?
        /// The seat waiting out its frame: cancelled by the reader's scroll and by any newer seat.
        var seating: Task<Void, Never>?
        /// YOI-144: the list hasn't been seated since it appeared. The first seat lands in place, without
        /// animation, once the active row and the window have been measured (the page opens with the line
        /// already at its seat): seating it on a spring from the top — or from where an unmeasured list fell —
        /// showed other lines first and then jumped to the current one.
        var firstSeatPending = true
    }
    /// The window's top fade (the mask) and bottom fade (LyricsEdgeFade).
    nonisolated static let fadeTop: CGFloat = 16
    nonisolated static let fadeBottom: CGFloat = 64
    nonisolated static let contentSpace = "expandedLyricsContent"
    /// Scrolled through its binding: a ScrollViewReader scroll asked for after the user's own
    /// scroll was dropped (the key greyed out, the list stayed put).
    @State private var position = ScrollPosition(idType: Int.self)

    var body: some View {
        let lyricScript = cachedLyricScript ?? YoinCJKScript.detect(forLines: lines)
        let translationScript = cachedTranslationScript ?? YoinCJKScript.detect(forLines: translations.compactMap { $0 })
        VStack(alignment: .leading, spacing: 0) {
            if selecting {
                // Select mode's caption, in its own band above the list.
                Text(LyricsRules.selectionLabel(selected.count, limitNudge: limitNudge))
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(limitNudge ? scheme.primary : scheme.onSurfaceVariant)
                    .contentTransition(.opacity)
                    .padding(.horizontal, Self.rowInset)
                    .padding(.vertical, 8)
                    .transition(.opacity)
            }
                ScrollView(.vertical, showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 4) {
                        ForEach(LyricsListRow.rows(hasHeader: title != nil, lineCount: lines.count), id: \.self) { r in
                            switch r {
                            case .header:
                                titleCard
                                    .id(r.id)
                                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(Self.contentSpace)) } action: { offset.rows[r.id] = $0 }
                            case .status:
                                statusRow
                            case .line(let i):
                                row(i, lyricScript: lyricScript, translationScript: translationScript).id(i)
                                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(Self.contentSpace)) } action: {
                                        offset.rows[i] = $0
                                        if i == active { seatFirstIfReady() }
                                    }
                                    // The lines arriving under the card that stays put.
                                    .animation(Yoin.effects) { $0.opacity(arrival) }
                                    .animation(Yoin.spatial) { $0.offset(y: (1 - arrival) * pageHeight / Self.arrivalRiseDivisor) }
                            case .tail:
                                Color.clear.frame(height: tailRoom)
                            }
                        }
                    }
                    .scrollTargetLayout()
                    .padding(.top, 48)
                    .padding(.bottom, 48)
                    // The scroll content's own space: a row's minY here is its content offset.
                    .coordinateSpace(.named(Self.contentSpace))
                }
                .scrollPosition($position)
                .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY } action: {
                    offset.windowTop = $0
                    seatFirstIfReady()
                }
                .onScrollGeometryChange(for: ScrollGeometry.self) { $0 } action: { _, g in
                    let resized = offset.viewport > 0 && abs(offset.viewport - g.containerSize.height) > 1
                    offset.y = g.contentOffset.y
                    offset.viewport = g.containerSize.height
                    offset.contentHeight = g.contentSize.height
                    seatFirstIfReady()
                    if resized && reseatOnResize { reseatWhenSettled() }
                }
                // A quick flick can go from tracking straight to decelerating, never reporting
                // .interacting: the list left the line while still "following", so Recenter
                // stayed greyed out and could not bring it back.
                .onScrollPhaseChange { _, phase in
                    if phase == .interacting || phase == .decelerating {
                        // The reader has the list: a seat still waiting doesn't pull it back (Codex M03).
                        offset.seating?.cancel()
                        onUserScroll()
                    }
                }
                .mask(NowPlayingAboutView.fade(top: edges.top, bottom: edges.bottom))
                .background {
                    if let loaded { ActiveLyricLineWatcher(loaded: loaded, active: $active, scrub: $scrub) }
                }
                .onAppear {
                    // A list opened while its song's lyrics load waits for them (they rise in under the card).
                    if lines.isEmpty { arrival = 0 }
                    cachedLyricScript = YoinCJKScript.detect(forLines: lines)
                    cachedTranslationScript = YoinCJKScript.detect(forLines: translations.compactMap { $0 })
                    // The playhead's line now, not on the watcher's first tick: the list opens on it (YOI-144).
                    if let loaded {
                        active = loaded.activeIndex(positionSec: ActiveLyricLineWatcher.shownSec(model, scrubPreview))
                    }
                    offset.firstSeatPending = true
                    seatFirstIfReady()
                }
                .onChange(of: lines) { _, newLines in
                    // Loading → lyrics arriving: the rows were laid out at 0 a frame ago; now they rise and fade
                    // into place (a lyrics swap on a loaded song stays in place).
                    arrival = newLines.isEmpty ? 0 : 1
                    cachedLyricScript = YoinCJKScript.detect(forLines: newLines)
                    offset.rows.removeAll(keepingCapacity: true)
                    seat(animated: false)
                }
                .onChange(of: translations) { _, newTranslations in
                    cachedTranslationScript = YoinCJKScript.detect(forLines: newTranslations.compactMap { $0 })
                    reseatForTranslations()
                }
                .onChange(of: active) { _, line in
                    if scrub != nil { seatScrub() } else { seat(animated: true) }
                    onActiveLine?(line)
                }
                // YOI-144: a progress-bar drag moves the list with the finger; letting go springs the line home.
                .onChange(of: scrub) { _, now in
                    if now != nil { seatScrub() } else { seat(animated: true) }
                }
                // Recenter (and a tapped line) also catches a list still coasting from a fling.
                .onChange(of: recenterTick) { seat(animated: true, halt: true) }
                .onChange(of: follow) { seat(animated: true, halt: true) }
        }
        .padding(.horizontal, -Self.rowInset)
        .animation(Yoin.effects, value: selecting)
        .animation(Yoin.effects, value: limitNudge)
    }

    /// The active row's centre in the middle of the window's clean band, between the two edge
    /// fades (Android LyricsFocusFraction 0.5 / lyricsFocusScrollOffsetPx); a row taller than the
    /// band starts at its top. An id-anchored scroll left the line near the top of the window.
    /// [halt]: a list still coasting from a fling kept its momentum and threw the animated
    /// scroll away, so Recenter did nothing and, following again, stayed greyed out. Pinning
    /// the offset where it is first stops the coast (Android: stopScroll, then animate).
    private func seat(animated: Bool, halt: Bool = false) {
        // Not yet seated since it appeared: that first seat lands in place once the rows are measured.
        if offset.firstSeatPending { return seatFirstIfReady() }
        offset.seating?.cancel()
        offset.seating = nil
        guard follow, active >= firstSeat, active < lines.count else { return }
        let target = active
        let currentShare = Self.screenSeatFraction(windowTop: offset.windowTop, window: offset.viewport,
                                                   screen: Self.screenHeight, stepped: false, edges: edges)
        offset.settledSeatFraction = currentShare
        offset.seatWindowTop = offset.windowTop
        guard animated else {
            if let y = seatY(target, seatShare: currentShare) { position.scrollTo(y: y) }
            else { position.scrollTo(id: target, anchor: .center) }
            return
        }
        if halt { position.scrollTo(y: offset.y) }
        offset.seating = Task { @MainActor in
            // A frame for the row to take its active style (its height is the seat's input).
            try? await Task.sleep(for: .milliseconds(34))
            guard !Task.isCancelled else { return }
            let nextShare = Self.screenSeatFraction(windowTop: offset.windowTop, window: offset.viewport,
                                                    screen: Self.screenHeight, stepped: false, edges: edges)
            offset.settledSeatFraction = nextShare
            offset.seatWindowTop = offset.windowTop
            withAnimation(Yoin.spatial) {
                if let y = seatY(target, seatShare: nextShare) { position.scrollTo(y: y) }
                else { position.scrollTo(id: target, anchor: .center) }
            }
        }
    }

    /// YOI-144: the list's first seat since it appeared, in place (no animation, whatever transaction the page
    /// opened in), as soon as the active row and the window are measured. Before a line (or not following): the
    /// list rests at its top, as laid out.
    private func seatFirstIfReady() {
        guard offset.firstSeatPending else { return }
        guard follow, active >= firstSeat, active < lines.count else {
            // Nothing to seat yet (the intro, lyrics loading): the next line to light springs in as usual.
            if offset.viewport > 0 { offset.firstSeatPending = false }
            return
        }
        guard offset.viewport > 0, offset.rows[active] != nil else { return }
        let share = Self.screenSeatFraction(windowTop: offset.windowTop, window: offset.viewport,
                                            screen: Self.screenHeight, stepped: false, edges: edges)
        guard let y = seatY(active, seatShare: share) else { return }
        offset.firstSeatPending = false
        offset.seating?.cancel()
        offset.seating = nil
        offset.settledSeatFraction = share
        offset.seatWindowTop = offset.windowTop
        var t = Transaction()
        t.disablesAnimations = true
        withTransaction(t) { position.scrollTo(y: y) }
    }

    /// YOI-144: the list under a progress-bar drag, between the active line's seat and the next one's by the
    /// finger's share of the line, in place (each drag tick moves it; nothing springs).
    private func seatScrub() {
        guard !offset.firstSeatPending else { return seatFirstIfReady() }
        offset.seating?.cancel()
        offset.seating = nil
        guard follow, active >= firstSeat, active < lines.count else { return }
        let share = offset.settledSeatFraction
            ?? Self.screenSeatFraction(windowTop: offset.windowTop, window: offset.viewport,
                                       screen: Self.screenHeight, stepped: false, edges: edges)
        guard let from = seatY(active, seatShare: share) else { return }
        let to = active + 1 < lines.count ? seatY(active + 1, seatShare: share) : nil
        let y = LyricScrubFollow.between(from, to, fraction: scrub)
        var t = Transaction()
        t.disablesAnimations = true
        withTransaction(t) { position.scrollTo(y: y) }
    }

    /// Android LyricsSeatSettleMs: a window that moves every frame (a stage
    /// reshape) is read once it has held still this long.
    static let seatSettle: Duration = .milliseconds(250)

    /// A settled window whose screen seat is within 16pt of where the row already sits adopts the row's place.
    static let seatSlop: CGFloat = 16

    /// Android `lyricsSettledSeat`: adopts `next` unless the active line already sits within `slop`
    /// of it inside the clean band — keeping minor tool-row / expand-estimate deltas from gliding the line.
    static func lyricsSettledSeat(actual: CGFloat?, next: CGFloat, band: CGFloat, slop: CGFloat = seatSlop) -> CGFloat {
        guard let actual, band > 0, abs(next - actual) * band <= slop else { return next }
        return actual
    }

    /// Android's re-seat after the window's geometry changes: wait for it to
    /// hold still, then glide the line to the seat the new window gives unless already within `16pt`
    /// or kept in the clear band under the same top edge (Android `20e845a18` + `bfb1c2226`).
    private func reseatWhenSettled() {
        guard follow, active >= firstSeat, active < lines.count else { return }
        offset.seating?.cancel()
        offset.seating = Task { @MainActor in
            try? await Task.sleep(for: Self.seatSettle)
            guard !Task.isCancelled, follow else { return }
            let band = offset.viewport - edges.top - edges.bottom
            let row = offset.rows[active]
            let rowStillClear = row.map {
                let topInViewport = $0.minY - offset.y
                let bottomInViewport = topInViewport + $0.height
                return topInViewport >= edges.top && bottomInViewport <= offset.viewport - edges.bottom
            } ?? false
            if rowStillClear, let prevTop = offset.seatWindowTop, abs(offset.windowTop - prevTop) < 1 {
                return
            }
            let next = Self.screenSeatFraction(windowTop: offset.windowTop, window: offset.viewport,
                                               screen: Self.screenHeight, stepped: false, edges: edges)
            let actual: CGFloat? = if let row, band > 0, offset.settledSeatFraction != nil {
                (row.minY - offset.y + row.height / 2 - edges.top) / band
            } else {
                nil
            }
            let share = Self.lyricsSettledSeat(actual: actual, next: next, band: band)
            offset.settledSeatFraction = share
            offset.seatWindowTop = offset.windowTop
            if let actual, share == actual { return }
            guard let y = seatY(active, seatShare: share) else { return }
            withAnimation(Yoin.standardDefaultSpatial) { position.scrollTo(y: y) }
        }
    }

    /// Where on the SCREEN the sung line sits, wherever the lyric page is laid out (51 2026-11-08:
    /// 「不管在什么地方播放，歌词高亮都应该在屏幕中间靠上的位置」; Android LyricsScreenSeat, #185).
    static let screenSeat: CGFloat = 0.4
    /// The seat never climbs above this share of the clean band, so sung lines still show above it.
    static let seatMinFraction: CGFloat = 0.2

    /// The share of the clean band (between the fades) that puts the row's centre at [screenSeat]
    /// of a [screen]-tall window, for a lyric window [window] tall whose top is [windowTop] below the
    /// screen's top. Held between [seatMinFraction] and the band's middle; stepped to 2 % when `stepped`
    /// is true (Android lyricsScreenSeatFraction).
    static func screenSeatFraction(windowTop: CGFloat, window: CGFloat, screen: CGFloat,
                                   stepped: Bool = true, edges: Edges = .standard) -> CGFloat {
        let band = window - edges.top - edges.bottom
        guard band > 0, screen > 0 else { return 0.5 }
        let raw = (screen * screenSeat - windowTop - edges.top) / band
        let held = min(max(raw, seatMinFraction), 0.5)
        return stepped ? (held * 50).rounded() / 50 : held
    }

    /// The height of the window the app is drawn in (a split iPad window, not the whole screen).
    static var screenHeight: CGFloat {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = scenes.flatMap(\.windows).first { $0.isKeyWindow } ?? scenes.first?.windows.first
        return window?.bounds.height ?? 0
    }

    /// Captures the reader's visual reading anchor before a layout shift (e.g. toggling translations while
    /// manual-browsing): the first row whose bottom extends past the top fade and its visual Y in the viewport.
    struct ViewportAnchor: Equatable, Sendable {
        let row: Int
        let visualTop: CGFloat
    }

    static func viewportAnchor(rows: [Int: CGRect], contentOffsetY: CGFloat, fadeTop: CGFloat = fadeTop) -> ViewportAnchor? {
        let cutoff = contentOffsetY + fadeTop
        let visible = rows
            .filter { $0.value.maxY > cutoff }
            .min { $0.value.minY < $1.value.minY }
        guard let (id, rect) = visible else { return nil }
        return ViewportAnchor(row: id, visualTop: rect.minY - contentOffsetY)
    }

    /// Pure target content offset for seating row `i` at `seatShare` inside the clean band between edge fades.
    static func seatOffset(for i: Int, rows: [Int: CGRect], viewport: CGFloat, contentHeight: CGFloat,
                           seatShare: CGFloat, edges: Edges = .standard) -> CGFloat? {
        guard let row = rows[i], viewport > 0 else { return nil }
        let bandTop = edges.top
        let bandBottom = max(bandTop, viewport - edges.bottom)
        let rowTop = row.height >= bandBottom - bandTop
            ? bandTop
            : min(max(bandTop + (bandBottom - bandTop) * seatShare - row.height / 2, bandTop), bandBottom - row.height)
        let maxY = max(0, contentHeight - viewport)
        return min(max(row.minY - rowTop, 0), maxY)
    }

    /// Target content offset after row heights change due to toggling translations:
    /// - Following (`follow == true`): re-seats the active line in the clean band so expanding lines above never push it off-screen.
    /// - Manual browse (`follow == false`): keeps `anchor` at its pre-toggle visual position in the viewport.
    static func translationReseatOffset(
        follow: Bool,
        active: Int,
        firstSeat: Int,
        lineCount: Int,
        anchor: ViewportAnchor?,
        rows: [Int: CGRect],
        viewport: CGFloat,
        contentHeight: CGFloat,
        seatShare: CGFloat,
        edges: Edges = .standard
    ) -> CGFloat? {
        guard viewport > 0 else { return nil }
        if follow {
            guard active >= firstSeat, active < lineCount else { return nil }
            return seatOffset(for: active, rows: rows, viewport: viewport, contentHeight: contentHeight, seatShare: seatShare,
                              edges: edges)
        }
        guard let anchor, let row = rows[anchor.row] else { return nil }
        let maxY = max(0, contentHeight - viewport)
        return min(max(row.minY - anchor.visualTop, 0), maxY)
    }

    /// Re-seats after translations toggle on/off so expanding or collapsing lines above the active row
    /// never pushes the highlighted line out of view (while `lyricsFollow` stays true and Recenter stays disabled).
    private func reseatForTranslations() {
        let anchor = Self.viewportAnchor(rows: offset.rows, contentOffsetY: offset.y, fadeTop: edges.top)
        let target = active
        let keepFollowing = follow
        offset.seating?.cancel()
        offset.seating = Task { @MainActor in
            // Wait ~3 frames for VStack + onGeometryChange / onScrollGeometryChange to report post-toggle frames.
            try? await Task.sleep(for: .milliseconds(50))
            guard !Task.isCancelled else { return }
            let nextShare = Self.screenSeatFraction(windowTop: offset.windowTop, window: offset.viewport,
                                                    screen: Self.screenHeight, stepped: false, edges: edges)
            if let y = Self.translationReseatOffset(
                follow: keepFollowing,
                active: target,
                firstSeat: firstSeat,
                lineCount: lines.count,
                anchor: anchor,
                rows: offset.rows,
                viewport: offset.viewport,
                contentHeight: offset.contentHeight,
                seatShare: nextShare,
                edges: edges
            ) {
                if keepFollowing {
                    offset.settledSeatFraction = nextShare
                    offset.seatWindowTop = offset.windowTop
                    withAnimation(Yoin.spatial) { position.scrollTo(y: y) }
                } else {
                    position.scrollTo(y: y)
                }
            } else if keepFollowing, target >= firstSeat, target < lines.count {
                withAnimation(Yoin.spatial) { position.scrollTo(id: target, anchor: .center) }
            }
        }
    }

    /// The content offset that seats row [i]; nil before it has been laid out.
    private func seatY(_ i: Int, seatShare: CGFloat? = nil) -> CGFloat? {
        let share = seatShare ?? Self.screenSeatFraction(windowTop: offset.windowTop, window: offset.viewport,
                                                         screen: Self.screenHeight, edges: edges)
        return Self.seatOffset(for: i, rows: offset.rows, viewport: offset.viewport,
                               contentHeight: offset.contentHeight, seatShare: share, edges: edges)
    }

    /// The first row the list seats: line 0. The title card (row -1) is never seated or lit; during the intro
    /// (no line yet) the list rests at its top, the card in view (Android YOI-48, reversing 2026-11-27's
    /// "drop the title card": without it the song change jumped the lines up by its height).
    private var firstSeat: Int { 0 }

    /// Android LyricRow with `titleCard = true`: the title in the lines' type, the artist in the translations'
    /// under it, one faint strength wherever the focus is, never lit. A tap on a timed song seeks to its start.
    private var titleCard: some View {
        let title = title ?? ""
        let artist = artist ?? ""
        let script = YoinCJKScript.detect(forLines: [title, artist])
        let tappable = synced && !selecting
        return VStack(alignment: .leading, spacing: 0) {
            Text(title.isEmpty ? " " : title)
                .font(.gsf(lineSize, .medium, script: script))
                .tracking(0)
                .lineSpacing(4)
            if !artist.isEmpty {
                Text(artist)
                    .font(.gsf(translationSize, .regular, script: script))
                    .tracking(0)
                    .opacity(0.7)
                    .padding(.top, 4)
            }
        }
        .foregroundStyle(scheme.onSurfaceVariant)
        .scaleEffect(0.96, anchor: .leading)
        .modifier(LyricHalftone(radius: halftone && !selecting ? LyricHalftone.restLarge : LyricHalftone.solid,
                                space: Self.contentSpace))
        .opacity(Self.titleCardAlpha)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, Self.rowInset)
        .padding(.vertical, Self.rowPadding(lineSize: lineSize))
        .hoverLayer(in: RoundedRectangle(cornerRadius: 16, style: .continuous), ink: scheme.onSurface, enabled: tappable)
        .contentShape(.rect)
        .onTapGesture { if tappable { onTap(-1) } }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
        .accessibilityIdentifier("np.lyricsTitleCard")
    }

    /// Android's status row under the title card: the loading indicator (after a beat), or the blank lyric sheet
    /// and its pencil over "No lyrics available".
    @ViewBuilder
    private var statusRow: some View {
        Group {
            switch status {
            case .missing:
                EmptyDoodleColumn(doodle: .lyricsMissing, scheme: scheme, reserve: 64) {
                    Text(String(localized: "No lyrics available"))
                        .yoinRole(Tokens.type.titleMedium)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                }
                .padding(.horizontal, 24)
            case .loading, nil:
                DelayedSpinner(tint: scheme.primary)
                    .accessibilityLabel("Loading lyrics")
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: max(pageHeight * Self.statusShare, 120))
        .transition(.opacity)
    }

    @ViewBuilder
    private func row(_ i: Int, lyricScript: YoinCJKScript, translationScript: YoinCJKScript) -> some View {
        let picked = selecting && selected.contains(i)
        let isActive = !selecting && i == active
        let playingInSelect = selecting && i == active
        let emphasized = isActive || picked
        let distance = active >= 0 ? abs(i - active) : 1
        let full = selected.count >= LyricsRules.maxSelectedLines
        let alpha: Double = emphasized ? 1
            : selecting ? (full && !picked ? 0.42 : 0.7)
            : distance <= 1 ? 0.62 : distance == 2 ? 0.5 : 0.4
        let ink = picked ? scheme.onPrimaryContainer
            : (isActive || playingInSelect) ? scheme.primary : scheme.onSurfaceVariant
        let runTop = !(picked && selected.contains(i - 1))
        let runBottom = !(picked && selected.contains(i + 1))
        let translation = i < translations.count ? translations[i] : nil
        let text = lines[i]
        let dots = halftone && !selecting ? LyricHalftone.radius(line: i, active: active) : LyricHalftone.solid
        // Scope animations to colour, opacity, scale and selection fill only — never `.font`.
        // An unscoped `.animation(..., value: isActive)` on the row animates the swap between
        // static and variable CTFonts and drops CJK glyph runs mid-transition on iOS.
        VStack(alignment: .leading, spacing: 0) {
            Text(text.isEmpty ? " " : text)
                .font(emphasized ? YoinFont.rounded(lineSize, semibold: true, script: lyricScript)
                      : .gsf(lineSize, .medium, script: lyricScript))
                .tracking(0)
                .lineSpacing(4)
                .contentTransition(.identity)
                .animation(Yoin.effects) { $0.foregroundStyle(ink) }
            if let translation, !translation.isEmpty {
                Text(translation)
                    .font(.gsf(translationSize, emphasized ? .medium : .regular, script: translationScript))
                    .tracking(0)
                    .contentTransition(.identity)
                    .animation(Yoin.effects) { $0.foregroundStyle(ink.opacity(emphasized ? 0.82 : 0.7)) }
                    .padding(.top, 4)
                    .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .animation(Yoin.spatial) { $0.scaleEffect(emphasized ? 1 : 0.96, anchor: .leading) }
        // Focus's halftone (Android lyricHalftone): solid → this line's dots.
        .modifier(LyricHalftone(radius: dots, space: Self.contentSpace))
        .animation(Yoin.effects, value: dots)
        .animation(Yoin.effects) { $0.opacity(alpha) }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, Self.rowInset)
        .padding(.vertical, Self.rowPadding(lineSize: lineSize))
        .background {
            UnevenRoundedRectangle(topLeadingRadius: runTop ? 16 : 4, bottomLeadingRadius: runBottom ? 16 : 4,
                                   bottomTrailingRadius: runBottom ? 16 : 4, topTrailingRadius: runTop ? 16 : 4,
                                   style: .continuous)
                .fill(scheme.primaryContainer.opacity(picked ? 1 : 0))
                .animation(Yoin.effects, value: picked)
        }
        // A pointer over a line (it seeks, or picks in Select): the hovered state layer, off on a picked line.
        .hoverLayer(in: RoundedRectangle(cornerRadius: 16, style: .continuous), ink: scheme.onSurface, enabled: !picked)
        .contentShape(.rect)
        .onTapGesture { onTap(i) }
        .animation(Yoin.spatial, value: translation)
        .accessibilityAddTraits(selecting ? .isButton : [])
        .accessibilityAddTraits(picked ? .isSelected : [])
    }
}

// MARK: - Lyrics search (Android LyricsSearchSheet)

struct LyricsSearchSheet: View {
    var scheme: CoverScheme
    var onSelect: (LyricsActions.Candidate) -> Void
    var onClose: () -> Void
    @State private var text = ""
    @FocusState private var focused: Bool
    private var actions: LyricsActions { .shared }

    var body: some View {
        let s = actions.search
        VStack(spacing: 0) {
            HStack(spacing: 4) {
                Button(action: onClose) {
                    YoinIcon("back", size: 24).frame(width: 44, height: 44).contentShape(.circle)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel("Close lyrics search")
                TextField("", text: $text, prompt: Text("Song or artist").foregroundStyle(scheme.onSurfaceVariant))
                    .font(.gsf(16))
                    .tracking(0)
                    .foregroundStyle(scheme.onSurface)
                    .tint(scheme.primary)
                    .focused($focused)
                    .submitLabel(.search)
                    .onSubmit { actions.runSearch(text) }
                    .autocorrectionDisabled()
                if s.loading {
                    ProgressView().controlSize(.small).tint(scheme.primary).frame(width: 44, height: 44)
                } else if !text.isEmpty {
                    Button { text = "" } label: {
                        YoinIcon("close", size: 20).frame(width: 44, height: 44).contentShape(.circle)
                    }
                    .buttonStyle(PressScale())
                    .accessibilityLabel("Clear")
                }
            }
            .foregroundStyle(scheme.onSurfaceVariant)
            .padding(.horizontal, 6)
            .frame(height: 56)
            .labSearchGlass(scheme: scheme, in: Capsule())
            .padding(.horizontal, 16)
            .padding(.top, 16)

            ScrollView {
                LazyVStack(alignment: .leading, spacing: 4) {
                    if let e = s.errorMessage {
                        Text(e).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.error)
                            .padding(.horizontal, 8).padding(.vertical, 4)
                    }
                    // Android LyricsSearchSheet: a section per provider, in the registry's order.
                    if s.loading && s.sections.isEmpty {
                        status(String(localized: "Searching..."), loading: true)
                    } else if s.sections.isEmpty {
                        status(s.query.isEmpty ? "" : String(localized: "No results"))
                    }
                    ForEach(s.sections) { section in
                        Text(section.label)
                            .font(.gsf(12, .semibold)).tracking(0.1)
                            .foregroundStyle(scheme.primary)
                            .padding(8)
                            .padding(.top, 8)
                        if let e = section.error {
                            status(e, error: true)
                        } else if section.candidates.isEmpty {
                            status(String(localized: "No results"))
                        } else {
                            ForEach(section.candidates) { r in
                                resultRow(r, applying: s.applyingId == r.id, enabled: s.applyingId == nil)
                            }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
            }
        }
        .background(scheme.surfaceContainerHigh.ignoresSafeArea())
        .onAppear {
            text = actions.search.query
            focused = false
        }
        .onChange(of: text) { _, t in actions.search.query = t }
    }

    private func status(_ text: String, loading: Bool = false, error: Bool = false) -> some View {
        HStack(spacing: 10) {
            if loading { ProgressView().controlSize(.small).tint(scheme.primary) }
            Text(text).yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(error ? scheme.error : scheme.onSurfaceVariant)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 10)
    }

    private func resultRow(_ r: LyricsActions.Candidate, applying: Bool, enabled: Bool) -> some View {
        Button { onSelect(r) } label: {
            HStack {
                VStack(alignment: .leading, spacing: 0) {
                    Text(r.title).yoinRole(Tokens.type.bodyLarge).foregroundStyle(scheme.onSurface).lineLimit(1)
                    Text(r.artist).yoinRole(Tokens.type.bodyMedium).foregroundStyle(scheme.onSurfaceVariant).lineLimit(1)
                }
                Spacer(minLength: 8)
                if applying {
                    ProgressView().controlSize(.small).tint(scheme.primary)
                } else {
                    YoinIcon("chevron_right", size: 24).foregroundStyle(scheme.onSurfaceVariant)
                }
            }
            .padding(.horizontal, 8)
            .padding(.vertical, 10)
            .contentShape(RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(PressScale())
        .disabled(!enabled)
    }
}

// MARK: - LRC editor (Android LyricsApplyDialog)

struct LyricsEditSheet: View {
    var scheme: CoverScheme
    var initialText: String
    var onApply: (String) -> Void
    var onCancel: () -> Void
    @State private var draft = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Button("Cancel", action: onCancel)
                    .font(.gsf(14, .medium)).foregroundStyle(scheme.primary)
                Spacer()
                Text("Apply lyrics").yoinRole(Tokens.type.titleMedium).foregroundStyle(scheme.onSurface)
                Spacer()
                Button("Apply") { onApply(draft) }
                    .font(.gsf(14, .medium)).foregroundStyle(scheme.primary)
                    .disabled(draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .frame(height: 44)
            TextEditor(text: $draft)
                .font(.gsf(14).monospacedDigit())
                .scrollContentBackground(.hidden)
                .foregroundStyle(scheme.onSurface)
                .tint(scheme.primary)
                .overlay(alignment: .topLeading) {
                    if draft.isEmpty {
                        Text("Lyrics").font(.gsf(14)).foregroundStyle(scheme.onSurfaceVariant)
                            .padding(.top, 8).padding(.leading, 5).allowsHitTesting(false)
                    }
                }
        }
        .padding(16)
        .background(scheme.surfaceContainerHigh.ignoresSafeArea())
        .onAppear { draft = initialText }
    }
}

/// Android LyricHalftone.kt: in focus a lyric line is printed through a grid
/// of dots `cell` apart, `radius` across; at `solid` and above the 4 pt cell is
/// covered and no mask runs. Uses the DotDissolve shader (the same dot mask).
nonisolated struct LyricHalftone: ViewModifier, Animatable {
    var radius: CGFloat
    /// The list's content coordinate space: the grid's shared origin.
    var space: String? = nil

    /// LyricDotsCell / LyricDotsSolid.
    static let cell: CGFloat = 4
    static let solid: CGFloat = 3
    /// LyricDotsRestLarge: tablets (medium width and height) — the two-column player.
    static let restLarge: CGFloat = 1.8
    /// LyricDotsReadable: the next LyricDotsReadableLines after the current one
    /// (owner 2026-11-05) and the LyricDotsReadableLinesAbove just sung (owner
    /// 2026-11-14, 「上面一行应该是清楚一点比较好」).
    static let readable: CGFloat = 2.2
    static let readableLines = 2
    static let readableLinesAbove = 1

    /// Android isReadableLyricLine: whether [line] prints readable while
    /// [active] is sung. The current line itself is solid, and nothing is
    /// readable while no line is current.
    static func isReadable(line: Int, active: Int) -> Bool {
        guard active >= 0, line != active else { return false }
        let gap = line - active
        return gap > 0 ? gap <= readableLines : -gap <= readableLinesAbove
    }

    /// A line's dots in two-column focus: the current line solid, the next
    /// two and the one just sung readable, the rest at the tablet rest.
    static func radius(line: Int, active: Int) -> CGFloat {
        if line == active { return solid }
        if isReadable(line: line, active: active) { return readable }
        return restLarge
    }

    var animatableData: CGFloat {
        get { radius }
        set { radius = newValue }
    }

    func body(content: Content) -> some View {
        let r = radius, on = radius < Self.solid - 0.01, space = self.space
        content
            .padding(2)
            // One grid for the whole list: each line's dots are phased from
            // its place in the list's content space (Android tiles the dots
            // with the content, so they ride along as it scrolls).
            .visualEffect { view, proxy in
                let o = space.map { proxy.frame(in: .named($0)).origin } ?? .zero
                return view.colorEffect(ShaderLibrary.yoinDotGrid(.float(Self.cell), .float(r),
                                                                  .float2(Float(o.x), Float(o.y))),
                                        isEnabled: on)
            }
            .padding(-2)
    }
}

// MARK: - CoreHaptics Plucked String

/// Sensory feedback helpers for Now Playing (`CoreHaptics` plucked-string on translation toggle + safe fallback).
@MainActor
enum YoinHaptics {
    private static var engine: CHHapticEngine?

    /// Plays a plucked attack + decaying rings via `CoreHaptics`, falling back to soft impact feedback
    /// when hardware haptics aren't supported (e.g. Simulator / Mac).
    static func performPluck(opening: Bool) {
        let strength: Float = opening ? 1.0 : 0.8
        if CHHapticEngine.capabilitiesForHardware().supportsHaptics {
            do {
                let activeEngine: CHHapticEngine
                if let existing = engine {
                    activeEngine = existing
                } else {
                    let created = try CHHapticEngine()
                    created.stoppedHandler = { _ in
                        Task { @MainActor in YoinHaptics.engine = nil }
                    }
                    created.resetHandler = {
                        Task { @MainActor in
                            try? YoinHaptics.engine?.start()
                        }
                    }
                    engine = created
                    activeEngine = created
                }
                try activeEngine.start()
                let pattern = try CHHapticPattern(events: pluckEvents(strength: strength), parameters: [])
                let player = try activeEngine.makePlayer(with: pattern)
                try player.start(atTime: CHHapticTimeImmediate)
                return
            } catch {
                engine = nil
            }
        }
        UIImpactFeedbackGenerator(style: .soft).impactOccurred(intensity: CGFloat(0.7 * strength))
    }

    /// Multi-transient attack + decaying low ticks mirroring Android `composePluck`.
    nonisolated static func pluckEvents(strength: Float) -> [CHHapticEvent] {
        let specs: [(intensity: Float, sharpness: Float, relativeTime: TimeInterval)] = [
            (0.42 * strength, 0.75, 0.0),
            (0.30 * strength, 0.35, 0.022),
            (0.18 * strength, 0.30, 0.044),
            (0.09 * strength, 0.25, 0.078),
        ]
        return specs.map { spec in
            CHHapticEvent(
                eventType: .hapticTransient,
                parameters: [
                    CHHapticEventParameter(parameterID: .hapticIntensity, value: spec.intensity),
                    CHHapticEventParameter(parameterID: .hapticSharpness, value: spec.sharpness),
                ],
                relativeTime: spec.relativeTime
            )
        }
    }
}

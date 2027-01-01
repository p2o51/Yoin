import SwiftUI

/// The compact lyric window's lines, anchored so the active line's box sits
/// at `anchor`. Equatable on what it draws, so the 4 Hz position ticks of a
/// surrounding `PlaybackPosition` only re-render it when the line changes.
///
/// Lines wrap (Android LyricLineItem has no line limit): each row's height
/// is measured, and the list scrolls by the measured rows above the active
/// one. `wraps == false` keeps the one-line modes (short screens' one-line
/// row, focus) on one line. `solo`: focus's preview — the same list with
/// only the active line shown, so compact ⇄ focus moves ONE line from its
/// list anchor to the preview's, never two copies cross-fading.
struct LyricLinesView: View, Equatable {
    /// The window between the cover and the keys keeps its height at every text size: its words stop growing where
    /// the line being sung, wrapped once, still stands clear of the keys. The opened page's grow as the system says.
    static let textLimit: CGFloat = 1.4

    var lines: [String]
    /// -1 = no line is active yet (before the first timestamp).
    var active: Int
    var anchor: CGFloat
    var primary: Color
    var onSurfaceVariant: Color
    var wraps = true
    var solo = false
    /// The song's outro (UpNextTiming), quantized: nil before its window.
    var outro: Outro? = nil
    /// YOI-144: while the progress bar is dragged, how far the finger's time is through the active line toward the
    /// next one (0–1, `LyricScrubFollow.fraction`); nil otherwise. The list then follows the finger directly,
    /// gliding between lines with it, instead of springing a line at a time (each drag tick restarted the spring).
    var scrub: CGFloat? = nil

    /// Android LyricsDisplay's outro: the last line held wide (`stretch`,
    /// focus only), the next song's title and first line rising faintly under
    /// it (`reveal`), and at the hand-over that line taking the stage.
    struct Outro: Equatable {
        var stretch: CGFloat
        var reveal: CGFloat
        var handingOver: Bool
        var next: UpNextTiming.Next?
    }

    var body: some View {
        LyricLinesBody(lines: lines, active: active, anchor: anchor, primary: primary,
                       onSurfaceVariant: onSurfaceVariant, wraps: wraps, solo: solo, outro: outro, scrub: scrub)
    }
}

/// LyricLinesView's rows and their measured heights.
private struct LyricLinesBody: View {
    var lines: [String]
    var active: Int
    var anchor: CGFloat
    var primary: Color
    var onSurfaceVariant: Color
    var wraps: Bool
    var solo: Bool
    var outro: LyricLinesView.Outro?
    var scrub: CGFloat?

    @Environment(\.npMorph) private var npMorph
    @State private var heights: [Int: CGFloat] = [:]
    @State private var labelHeight: CGFloat = 0
    /// The list's scroll, driven on its own (see the offset below); nil until first laid out.
    @State private var scrollY: CGFloat?
    /// Android UpNextRise / UpNextLabelGap.
    private static let rise: CGFloat = 24
    private static let labelGap: CGFloat = 20

    /// Before measuring: a one-line inactive row (bodyMedium line + pads).
    private static let nominalRow = Tokens.type.bodyMedium.lineHeight.cg + 8
    private static let spacing: CGFloat = 2

    var body: some View {
        let shown = max(active, 0)
        let next = outro?.next
        let handing = outro?.handingOver == true && next != nil
        // The hand-over parks the next song's line where its own list opens
        // (its first line at the anchor), so the song change swaps in place.
        let aboveCount = handing ? lines.count : min(shown, lines.count)
        let above = (0..<aboveCount).reduce(CGFloat(0)) { $0 + (heights[$1] ?? Self.nominalRow) + Self.spacing }
            + (handing ? labelHeight + Self.spacing : 0)
        // A drag on the progress bar: the list glides with the finger through the active row toward the next
        // (the next row reaches the anchor exactly as it lights up, so the switch itself never moves it).
        let following = scrub != nil && !handing && active >= 0 && active < lines.count
        let lead = following ? LyricScrubFollow.lead(scrub, row: (heights[active] ?? Self.nominalRow) + Self.spacing) : 0
        let target = anchor - 4 - above - lead
        // While the finger drives the list, the rows light up at once: springs restarted on every drag tick left
        // several half-faded lines stacked over each other (YOI-144).
        let effects: Animation? = following ? nil : Yoin.effects
        let spatial: Animation? = following ? nil : Yoin.spatial
        // The next song waits out the first half of the window, then surfaces
        // faintly (FastOutSlowIn); at the hand-over it comes to full strength.
        let ease = Self.fastOutSlowIn(min(max(((outro?.reveal ?? 0) - 0.5) / 0.5, 0), 1))
        let nextAlpha = next == nil ? 0 : handing ? 1 : UpNextTiming.revealAlpha * ease
        let nextRise = handing ? 0 : (1 - ease) * Self.rise
        let block: Double = handing ? 0 : 1
        let lyricScript = YoinCJKScript.detect(forLines: lines)
        let nextScript = next.map { YoinCJKScript.detect(forLines: [$0.title, $0.firstLine]) } ?? .appDefault
        VStack(alignment: .leading, spacing: Self.spacing) {
            ForEach(Array(lines.enumerated()), id: \.offset) { i, line in
                let d = abs(i - shown)
                let isActive = i == active && !handing
                // I-2: the last line held wide from its left edge, at draw
                // time (it never re-wraps), in focus only.
                let held = solo && isActive && i == lines.count - 1 ? (outro?.stretch ?? 0) : 0
                // LyricLineItem: active bodyLarge (16/24) rounded SemiBold
                // in primary, else bodyMedium (14/20) onSurfaceVariant;
                // each line in its role's line box, 4 above and below.
                Text(line)
                    .font(isActive
                          ? YoinFont.rounded(YoinFont.rowSize(16, limit: LyricLinesView.textLimit), semibold: true, script: lyricScript)
                          : .gsf(YoinFont.rowSize(14, limit: LyricLinesView.textLimit), script: lyricScript))
                    .tracking(0)
                    .contentTransition(.identity)
                    .lineLimit(wraps ? nil : 1)
                    .lineSpacing(YoinType.lineSpacing(size: isActive ? 16 : 14,
                                                      lineHeight: isActive ? Tokens.type.bodyLarge.lineHeight.cg
                                                          : Tokens.type.bodyMedium.lineHeight.cg))
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(minHeight: isActive ? Tokens.type.bodyLarge.lineHeight.cg : Tokens.type.bodyMedium.lineHeight.cg)
                    .padding(.vertical, 4)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { heights[i] = $0 }
                    // Android: color and alpha on the effects spring, the
                    // scale (the line landing) on the spatial one.
                    .animation(effects) {
                        $0.foregroundStyle(isActive ? primary : onSurfaceVariant)
                            .opacity(solo && !isActive ? 0
                                     : isActive ? 1 : (d <= 1 ? 0.55 : d == 2 ? 0.40 : 0.28))
                    }
                    .animation(spatial) { $0.scaleEffect(isActive ? 1 : 0.94, anchor: .leading) }
                    .animation(held > 0 ? Yoin.slowSpatial : Yoin.spatial) {
                        $0.scaleEffect(x: 1 + UpNextTiming.lastLineStretchMax * held, y: 1, anchor: .leading)
                    }
                    .animation(Yoin.slowEffects) { $0.opacity(block) }
            }
            if let next {
                // "Up next · title", then the next song's first line as its own
                // list shows it before it starts (an inactive line).
                Text("Up next \u{00B7} \(next.title)")
                    .yoinRole(Tokens.type.labelMedium, limit: LyricLinesView.textLimit)
                    .foregroundStyle(onSurfaceVariant)
                    .lineLimit(1)
                    .padding(.top, Self.labelGap)
                    .padding(.bottom, 2)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { labelHeight = $0 }
                    .animation(Yoin.slowEffects) { $0.opacity(nextAlpha * block) }
                    .animation(Yoin.slowSpatial) { $0.offset(y: nextRise) }
                Text(next.firstLine)
                    .font(.gsf(YoinFont.rowSize(14, limit: LyricLinesView.textLimit), script: nextScript))
                    .tracking(0)
                    .contentTransition(.identity)
                    .lineLimit(wraps ? nil : 1)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(minHeight: Tokens.type.bodyMedium.lineHeight.cg)
                    .padding(.vertical, 4)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .foregroundStyle(onSurfaceVariant)
                    .scaleEffect(0.94, anchor: .leading)
                    // Where the next list opens it: the first line at 0.55.
                    .animation(Yoin.slowEffects) { $0.opacity(nextAlpha * 0.55) }
                    .animation(Yoin.slowSpatial) { $0.offset(y: nextRise) }
            }
        }
        // Every row at its full height: the window offers the list less height
        // than it needs, and the stack squeezed each row's min-height frame
        // below its wrapped text, which then drew over the next row.
        .fixedSize(horizontal: false, vertical: true)
        // Scroll so the active line's box (with its 4 pt pad) sits at
        // `anchor`. Only the scroll animates (Android: the list reflows at
        // once, the scroll springs): a value-keyed animation here also sprang
        // the rows themselves, so a line that wraps as it lights up overlapped
        // the next one until the spring settled. A row measured a frame late
        // (a wrap) still glides, as the offset follows it.
        // No overshoot (Android animateScrollToItem): a bouncing list swung the
        // lines past their places and back on every advance.
        //
        // The offset is its own state, moved in its own transaction: the
        // body-scoped `.animation(_:body:)` never animated it (measured on the
        // simulator: the list jumped ~34 pt in one frame), and a value-keyed
        // animation on the list also sprang the rows (ghosted letters).
        //
        // A progress-bar drag (`scrub`) moves it with the finger, never on a spring; letting go springs it from
        // there to the line's own seat.
        .offset(y: scrollY ?? target)
        .onAppear { scrollY = target }
        .onChange(of: target) { _, target in
            guard scrollY != nil else { scrollY = target; return }
            // When waking from resident-closed or prewarming at the pill, seat the active line immediately.
            let waking = npMorph?.mounted == false || npMorph?.warming == true
                || (npMorph?.inFlight == true && (npMorph?.progress ?? 1) < 0.05)
            if waking || following {
                var t = Transaction()
                t.disablesAnimations = true
                withTransaction(t) { scrollY = target }
                return
            }
            withAnimation(handing ? Yoin.slowSpatial : Self.scroll) { scrollY = target }
        }
    }

    /// The list's glide to the next line: the spatial spring's pace, critically damped.
    @MainActor static var scroll: Animation {
        .spring(response: 0.42, dampingFraction: 1).speed(LaunchConfig.animationSpeed)
    }

    /// Material FastOutSlowIn (cubic 0.4, 0, 0.2, 1).
    static func fastOutSlowIn(_ x: CGFloat) -> CGFloat {
        var lo: CGFloat = 0, hi: CGFloat = 1
        for _ in 0..<20 {
            let t = (lo + hi) / 2
            let bx = 3 * (1 - t) * (1 - t) * t * 0.4 + 3 * (1 - t) * t * t * 0.2 + t * t * t
            if bx < x { lo = t } else { hi = t }
        }
        let t = (lo + hi) / 2
        return 3 * (1 - t) * t * t * 1 + t * t * t
    }
}

/// YOI-144: how the lyrics follow a progress-bar drag. The finger's time moves continuously, so the lists move
/// with it between lines (by the share of the active line's span it has covered) instead of stepping a line at a
/// time on a spring that every drag tick restarted.
enum LyricScrubFollow {
    /// How far `positionMs` is through line `active` toward the next timed line (0–1). Nil before the first line,
    /// past the last one's start (nothing to glide toward), or for untimed lyrics.
    static func fraction(times: [Int64], active: Int, positionMs: Int64) -> CGFloat? {
        guard active >= 0, active + 1 < times.count else { return nil }
        let start = times[active], end = times[active + 1]
        guard end > start else { return 0 }
        return CGFloat(min(max(Double(positionMs - start) / Double(end - start), 0), 1))
    }

    /// The scroll's lead past the active row: `fraction` of the row's step (its height plus the spacing).
    static func lead(_ fraction: CGFloat?, row: CGFloat) -> CGFloat {
        guard let fraction else { return 0 }
        return min(max(fraction, 0), 1) * max(row, 0)
    }

    /// The scroll between two seats (the active line's and the next one's) at `fraction`.
    static func between(_ from: CGFloat, _ to: CGFloat?, fraction: CGFloat?) -> CGFloat {
        guard let to, let fraction else { return from }
        return from + (to - from) * min(max(fraction, 0), 1)
    }
}

/// Unsynced lyrics: every line, plain, scrollable by hand (Android hands
/// the scroll to the user when there are no timestamps).
struct UnsyncedLyricsView: View {
    var lines: [String]
    var onSurfaceVariant: Color

    var body: some View {
        let lyricScript = YoinCJKScript.detect(forLines: lines)
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 2) {
                ForEach(Array(lines.enumerated()), id: \.offset) { _, line in
                    Text(line.isEmpty ? " " : line)
                        .font(.gsf(YoinFont.rowSize(14, limit: LyricLinesView.textLimit), script: lyricScript))
                        .tracking(0)
                        .foregroundStyle(onSurfaceVariant)
                        .padding(.vertical, 4)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .padding(.vertical, 12)
        }
    }
}

/// Android `NoteCompactPane`: the song's notes read like lyrics — plain
/// timeline-ordered lines, a moment stamp column, the line the playhead is
/// inside lit up and held ~22 % from the top. No cards, no controls.
struct NoteLinesView: View, Equatable {
    var notes: [SongNote]
    var activeId: String?
    var primary: Color
    var onSurfaceVariant: Color
    @Environment(\.npMorph) private var npMorph

    nonisolated static func == (a: NoteLinesView, b: NoteLinesView) -> Bool {
        a.notes == b.notes && a.activeId == b.activeId && a.primary == b.primary && a.onSurfaceVariant == b.onSurfaceVariant
    }

    /// Android `NoteStampColumnWidth`.
    static let stampColumn: CGFloat = 40
    /// "12:34" still stands on one line in the column.
    static let stampLimit: CGFloat = 1.25

    private var activeIndex: Int? { activeId.flatMap { id in notes.firstIndex { $0.id == id } } }

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.vertical, showsIndicators: false) {
                VStack(alignment: .leading, spacing: 2) {
                    ForEach(notes) { note in
                        line(note, distance: activeIndex.flatMap { a in notes.firstIndex(of: note).map { abs($0 - a) } })
                            .id(note.id)
                    }
                }
                .padding(.vertical, 12)
            }
            .scrollDisabled(true)
            .onAppear { anchor(proxy, animated: false) }
            .onChange(of: activeId) { anchor(proxy, animated: true) }
            .onChange(of: notes.count) { anchor(proxy, animated: true) }
        }
    }

    private func anchor(_ proxy: ScrollViewProxy, animated: Bool) {
        guard let id = activeId ?? notes.last?.id else { return }
        let target = UnitPoint(x: 0, y: 0.22)
        let waking = npMorph?.mounted == false || npMorph?.warming == true
            || (npMorph?.inFlight == true && (npMorph?.progress ?? 1) < 0.05)
        if animated && !waking {
            withAnimation(Yoin.spatial) { proxy.scrollTo(id, anchor: target) }
        } else {
            proxy.scrollTo(id, anchor: target)
        }
    }

    /// Android `NoteLine` at Glance emphasis.
    private func line(_ note: SongNote, distance: Int?) -> some View {
        let isActive = note.id == activeId
        return HStack(alignment: .firstTextBaseline, spacing: 0) {
            Group {
                if let ms = note.positionMs {
                    // labelSmall (11/16), tabular; SemiBold when current.
                    Text(NotesStore.formatPosition(ms))
                        .font(.gsf(YoinFont.rowSize(11, limit: Self.stampLimit), isActive ? .semibold : .medium))
                        .tracking(0.1)
                        .monospacedDigit()
                        .foregroundStyle(isActive ? primary : onSurfaceVariant)
                } else {
                    // No moment: a quiet hollow dot.
                    Circle().strokeBorder(onSurfaceVariant, lineWidth: 1.5)
                        .frame(width: 6, height: 6)
                        .padding(.leading, 2)
                }
            }
            .frame(width: Self.stampColumn, alignment: .leading)
            // Glance: bodyMedium Medium, the current line bodyLarge Bold. The stored markup drawn; the
            // window takes no touches, so mentions are styled, not links.
            NoteMarkupText(text: note.content, size: YoinFont.rowSize(isActive ? 16 : 14, limit: LyricLinesView.textLimit), weight: isActive ? .bold : .medium,
                           mentionColor: primary, glyphColor: primary, links: false)
                .tracking(0)
                .foregroundStyle(isActive ? primary : onSurfaceVariant)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.vertical, 4)
        .opacity(Self.alpha(isActive: isActive, distance: distance))
        .scaleEffect(isActive ? 1 : 0.94, anchor: .leading)
        .animation(Yoin.effects, value: isActive)
    }

    /// Android `noteLineAlpha` (Glance).
    static func alpha(isActive: Bool, distance: Int?) -> Double {
        if isActive { return 1 }
        guard let distance else { return 0.28 }
        return distance <= 1 ? 0.55 : distance == 2 ? 0.40 : 0.28
    }
}

/// Android `NoteWriteBar`, open: the moment the note is filed at in a stamp,
/// the words in a plain field (no box around them), Save underneath. Tapping
/// the stamp moves the moment to now.
struct NoteComposer: View {
    var scheme: CoverScheme
    @Binding var text: String
    var anchorMs: Int64?
    var focus: Binding<Bool>
    var onRealign: () -> Void
    var onSave: () -> Void
    /// Editing a saved note: Cancel beside Save leaves it as it was.
    var onCancel: (() -> Void)? = nil
    /// A note opened for editing and not yet changed: Share as image in the card's top-right corner (owner
    /// 2026-11-25; not in the formatting row, whose tools keep their room).
    var onShare: (() -> Void)? = nil
    /// The words' editor: @ mentions, the formatting row (Android NoteEditorState).
    @State private var editor = NoteEditorModel(source: AccountMentionRows())

    private var canSave: Bool { !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 10) {
                Button(action: onRealign) {
                    Text(anchorMs.map(NotesStore.formatPosition) ?? "0:00")
                        .yoinRole(Tokens.type.labelLarge, limit: 1.4)
                        .monospacedDigit()
                        .foregroundStyle(scheme.primary)
                        .padding(.horizontal, 12)
                        .frame(height: 36)
                        .background(scheme.primary.opacity(0.12), in: Capsule())
                        .contentShape(.capsule)
                }
                .buttonStyle(.plain).pointerHighlight()
                .accessibilityLabel("Moment")
                .demoTarget("composerStamp")
                NoteMarkupEditor(model: editor, text: $text,
                                 prompt: Text("Write a note").foregroundStyle(scheme.onSurfaceVariant.opacity(0.8)),
                                 size: 16, textColor: scheme.onSurface, mentionColor: scheme.primary,
                                 tint: scheme.primary, scheme: scheme, lines: 2...6, focused: focus)
                .accessibilityLabel(Text("Note"))
                // First line centered on the 36 pt stamp (bodyLarge 24 pt line).
                .padding(.top, 6)
                if let onShare {
                    Button(action: onShare) {
                        YoinIcon("share", size: 20)
                            .foregroundStyle(scheme.onSurfaceVariant)
                            .frame(width: 36, height: 36)
                            .contentShape(.circle)
                    }
                    .buttonStyle(PressScale())
                    .accessibilityLabel(Text("Share as image"))
                    .accessibilityIdentifier("noteShare")
                    .transition(.opacity.combined(with: .scale(scale: 0.8, anchor: .trailing)))
                }
            }
            .animation(Yoin.effects, value: onShare != nil)
            HStack(spacing: 4) {
                NoteFormatRow(model: editor, scheme: scheme)
                Spacer(minLength: 0)
                if let onCancel {
                    Button(action: onCancel) {
                        Text("Cancel")
                            .yoinRole(Tokens.type.labelLarge, limit: 1.4)
                            .foregroundStyle(scheme.primary)
                            .padding(.horizontal, 12)
                            .frame(height: 36)
                            .contentShape(.capsule)
                    }
                    .buttonStyle(PressScale())
                    .transition(.opacity)
                }
                Button(action: onSave) {
                    Text("Save")
                        .yoinRole(Tokens.type.labelLarge, limit: 1.4)
                        .foregroundStyle(canSave ? scheme.onPrimary : scheme.onSurfaceVariant.opacity(0.5))
                        .padding(.horizontal, 16)
                        .frame(height: 36)
                        .background(canSave ? scheme.primary : scheme.surfaceContainerHighest, in: Capsule())
                        .contentShape(.capsule)
                }
                .buttonStyle(PressScale())
                .disabled(!canSave)
                .animation(Yoin.effects, value: canSave)
                .demoTarget("composerSave")
            }
            .padding(.leading, 4)
        }
        .padding(.leading, 10)
        .padding(.trailing, 14)
        .padding(.vertical, 10)
        .background(scheme.surfaceContainerHigh.opacity(0.92),
                    in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("np.noteComposer")
    }
}

/// The lyric stream's direction on a song change (Android
/// LyricsTrackTransition's `forward`): decided when the song key changes,
/// from the queue index the outgoing song had. A reference, so the leaving
/// song's transition (built on its last render) reads the new direction.
final class LyricsDirection {
    private(set) var forward = true
    /// The song change swaps in place (no slide): the outro already parked
    /// the next song's first line where its list opens, or the previous
    /// change's slide is still running (two Next taps in quick succession: a
    /// second slide drew the middle song's lines over the other two).
    private(set) var inPlace = false
    /// The in-place swap is a rapid second change (not the outro's): the
    /// leaving list goes at once instead of riding out the skip's animation.
    private(set) var rapid = false
    /// Set by the outro once it has handed over to this song.
    var inPlaceNext: String?
    private var key: String?
    private var index: Int?
    private var changedAt: CFTimeInterval = -.infinity

    /// About the spatial spring's settle: a change within it lands as a cut.
    nonisolated static let rapidWindow: CFTimeInterval = 0.45

    func update(key: String, index: Int?, now: CFTimeInterval = CACurrentMediaTime()) {
        guard key != self.key else { return }
        if let index, let last = self.index { forward = index >= last }
        let changed = self.key != nil
        let handedOver = changed && key == inPlaceNext
        rapid = changed && !handedOver && now - changedAt < Self.rapidWindow
        inPlace = handedOver || rapid
        inPlaceNext = nil
        if changed { changedAt = now }
        self.key = key
        self.index = index
    }
}

/// The song-change slide: in from a quarter below, out a quarter above
/// (mirrored stepping back), fading on the same spring.
struct LyricsTrackSlide: Transition {
    let direction: LyricsDirection
    let distance: CGFloat

    func body(content: Content, phase: TransitionPhase) -> some View {
        let sign: CGFloat = direction.forward ? 1 : -1
        let moves = !direction.inPlace
        // The outro's swap keeps both lists opaque (two identical frames); a rapid
        // second change drops the leaving list at once.
        let leaves = moves || direction.rapid
        content
            .offset(y: !moves ? 0 : phase == .willAppear ? sign * distance : phase == .didDisappear ? -sign * distance : 0)
            .opacity(phase.isIdentity ? 1 : phase == .didDisappear ? (leaves ? 0 : 1) : (moves ? 0 : 1))
    }
}

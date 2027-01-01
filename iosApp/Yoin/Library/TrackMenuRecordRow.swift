import SwiftUI
import UIKit

/*
 * The song sheet's record row (Android ui/detail/TrackMenu.kt `TrackMenuRecordRow`, owner 2026-12-03 c.png): the
 * song's notes and About counts inside a thin rating bar, its score at the bar's end, and the note button to its
 * Scrapbook. Replaces the sheet's "View in Scrapbook" row.
 */

/// What the record row reads (Android `TrackMenuRecordCounts`): non-blank notes, About entries (questions and the
/// listener's own), the score.
struct TrackMenuRecordCounts: Equatable {
    var notes = 0
    var about = 0
    var rating: Double?

    /// [entry]'s notes on the account in use, its About entries (questions asked and the listener's own; the AI's
    /// credits and paragraph are not counted) and its score: its own, else the first of [linked]'s (the same song on
    /// the copies its album is linked to, raw ids in its provider, as Now Playing reads it).
    @MainActor
    static func read(_ entry: PlaylistEntry, linked: [String] = [], notes: NotesStore = .shared,
                     abouts: SongAboutStore = .shared, ratings: LocalRatings = .shared) -> TrackMenuRecordCounts {
        let id = entry.track.id
        let noteCount = notes.notes(provider: id.provider, trackId: id.rawId).count(where: { $0.content.nonBlank != nil })
        let filed = abouts.filed(title: entry.track.title, artist: entry.track.artist ?? entry.album.artist,
                                 album: entry.album.title)
        let aboutCount = abouts.entries(SongAboutStore.key(title: filed.title, artist: filed.artist, album: filed.album))
            .count(where: { $0.kind != SongAboutStore.Kind.canonical && !$0.isBlank })
        let own = ratings.rating(provider: id.provider, songId: id.rawId)
        let score = own ?? linked.lazy.compactMap { ratings.rating(provider: id.provider, songId: $0) }.first
        return TrackMenuRecordCounts(notes: noteCount, about: aboutCount, rating: score)
    }

    /// "4 notes, 2 About" ("4 条笔记，2 条关于"): a part that is 0 is left out, and with both 0 there are no words.
    /// [bundle]: the strings' language (tests pass an .lproj).
    static func line(notes: Int, about: Int, bundle: Bundle = .main) -> String? {
        // Through the bundle's own table, with its language's plural rules (an .lproj passed by a test is that
        // language whatever the device's is).
        let language = bundle.bundleURL.pathExtension == "lproj"
            ? bundle.bundleURL.deletingPathExtension().lastPathComponent
            : (bundle.preferredLocalizations.first ?? "en")
        let locale = Locale(identifier: language)
        func plural(_ key: String, _ count: Int) -> String {
            String(format: bundle.localizedString(forKey: key + " %lld", value: nil, table: nil), locale: locale, count)
        }
        var parts: [String] = []
        if notes > 0 { parts.append(plural("track_menu_record_notes", notes)) }
        if about > 0 { parts.append(plural("track_menu_record_about", about)) }
        switch parts.count {
        case 0: return nil
        case 1: return parts[0]
        default:
            let both = bundle.localizedString(forKey: "track_menu_record_both %@ %@", value: nil, table: nil)
            return String(format: both, parts[0], parts[1])
        }
    }

    #if DEBUG
    /// `-songMenuRecordDemo notes,about,score` (score `none`: unrated), with mock content: the sheet's record row in
    /// that state (screenshots).
    static var demo: TrackMenuRecordCounts? {
        guard let raw = UserDefaults.standard.string(forKey: "songMenuRecordDemo") else { return nil }
        let parts = raw.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
        guard parts.count == 3, let n = Int(parts[0]), let a = Int(parts[1]) else { return nil }
        return TrackMenuRecordCounts(notes: n, about: a, rating: Double(parts[2]))
    }
    #endif
}

/// The record row's content (Android `TrackMenuRecord`): the song ([songId]), its counts and score, what a committed
/// score writes, and the way to its Scrapbook (nil: there is none, and no button).
struct TrackMenuRecord {
    var songId: String
    var notes: Int
    var about: Int
    var rating: Double?
    var onRatingCommit: (Double) -> Void
    var onRatingClear: (() -> Void)? = nil
    var onOpenScrapbook: (() -> Void)? = nil
    /// Off on the Tips demo phone (as Now Playing's RatingBar).
    var haptics = true
}

/// The row above the sheet's buttons (owner 2026-12-03, c.png): Now Playing's rating bar lying down and thinner, the
/// counts inside its start and the score inside its end, both split along the fill's edge as Now Playing's number
/// is (onSurfaceVariant over the track, onPrimary over the fill), so they read on a cover's colours too; unrated, an
/// empty track and no number. It rates as Now Playing's does, draft then commit: a tap or a sideways drag past
/// touch slop (a vertical swipe still scrolls or drags the sheet), written once as the finger lifts. At its end,
/// the note button to the song's Scrapbook.
struct TrackMenuRecordRow: View {
    var record: TrackMenuRecord
    var scheme: CoverScheme

    @Environment(\.colorScheme) private var colorScheme
    @State private var draft: Double?
    @State private var cleared = false
    @State private var held = false

    /// The bar across, and the note button: Now Playing's bar (48), smaller (Android TrackMenuRecordHeight).
    static let height: CGFloat = 40

    private var shown: Double? {
        if let draft { return draft }
        return cleared ? nil : record.rating
    }

    var body: some View {
        HStack(spacing: 8) {
            TrackMenuRecordBar(
                rating: shown,
                startLabel: TrackMenuRecordCounts.line(notes: record.notes, about: record.about),
                scheme: scheme,
                gestureKey: record.songId,
                haptics: record.haptics,
                onChange: { value in
                    draft = value
                    cleared = false
                },
                onActive: { active in
                    held = active
                    if !active, let draft { record.onRatingCommit(draft) }
                },
                onClear: record.onRatingClear.map { clear in
                    {
                        draft = nil
                        cleared = true
                        clear()
                    }
                }
            )
            .demoTarget("menuRecord")
            if let open = record.onOpenScrapbook {
                Button(action: open) {
                    YoinIcon("note", size: 24)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(width: Self.height, height: Self.height)
                        .background(SheetSurface.rowFill(scheme, dark: colorScheme == .dark), in: .circle)
                        .contentShape(.circle)
                }
                .buttonStyle(PressScale())
                .pointerHighlight()
                .accessibilityLabel(Text("View in Scrapbook"))
            }
        }
        // The stored score moved (the commit landed, or a write elsewhere): it is what the bar shows again.
        .onChange(of: record.rating) {
            guard !held else { return }
            draft = nil
            cleared = false
        }
        .onChange(of: record.songId) {
            draft = nil
            cleared = false
            held = false
        }
    }
}

/// The record row's bar: Now Playing's rating bar lying down ([TrackMenuRecordRow.height] across), filled from the
/// leading edge to rating / 10 on the spatial spring, 0.1 a step. Unlike Now Playing's it waits: a tap rates, a drag
/// along it rates once past touch slop, and a vertical swipe goes to the sheet. [onActive] is true while a finger
/// sets it and false as it lifts (where the caller commits). [startLabel] sits at its start and the number at its
/// end, each drawn twice and split along the fill's edge.
struct TrackMenuRecordBar: View {
    var rating: Double?
    var startLabel: String?
    var scheme: CoverScheme
    /// The song the bar rates: a press belongs to the song it went down on.
    var gestureKey: String = ""
    var haptics = true
    var onChange: (Double) -> Void
    var onActive: (Bool) -> Void
    /// VoiceOver's "Clear rating" while the bar holds a score. nil: no clear.
    var onClear: (() -> Void)? = nil

    @Environment(\.layoutDirection) private var layoutDirection
    @State private var width: CGFloat = 0
    @State private var down = false
    @State private var downKey: String?
    @State private var downValue: Double?
    /// The last 0.1 step this press set (the first sets the baseline silently; each one after ticks).
    @State private var lastStep: Double?
    /// The number as it was last shown, so an unrated bar fades it out instead of dropping it.
    @State private var lastLabel = ""
    @State private var stepTicks = 0
    @State private var commits = 0

    /// The bar keeps its height at every text size, so its words stop growing where they fill it.
    static let textLimit: CGFloat = 1.4
    /// The start words' room from the leading edge, and where they stop short of the number (Android
    /// ColumnBarLabelLayer `atStart`: 16 in, 64 reserved at the end).
    static let startPadding: CGFloat = 16
    static let startEndReserve: CGFloat = 64
    /// The score's room from the bar's end: inside the 20 end cap's straight part (Android
    /// TrackMenuRecordScoreEndPadding).
    static let scoreEndPadding: CGFloat = 16

    /// 0…1 of the bar at [x] (points from its left edge) to a 0.1-step score.
    static func value(atX x: CGFloat, width: CGFloat, rtl: Bool) -> Double {
        guard width > 0 else { return 0 }
        let along = rtl ? width - x : x
        let raw = Double(along / width) * 10
        return (min(10, max(0, raw)) * 10).rounded() / 10
    }

    private var rtl: Bool { layoutDirection == .rightToLeft }
    private var fraction: CGFloat { CGFloat(min(max((rating ?? 0) / 10, 0), 1)) }
    /// A bar too short for its number to sit clear of the fill shows it only while a finger sets it.
    private var numberShown: Bool {
        rating != nil && (width <= 1 || NPChrome.ratingLabelFits(length: width, vertical: false) || down)
    }

    var body: some View {
        let label = RatingBar.label(rating) ?? lastLabel
        ZStack {
            Capsule().fill(scheme.surfaceVariant)
            RecordFillShape(fraction: fraction, rtl: rtl).fill(scheme.primary)
            labels(label, ink: scheme.onSurfaceVariant)
            labels(label, ink: scheme.onPrimary)
                .mask { RecordFillShape(fraction: fraction, rtl: rtl) }
                .accessibilityHidden(true)
        }
        .frame(height: TrackMenuRecordRow.height)
        .frame(maxWidth: .infinity)
        // The fill's capsule is trimmed by the track where it is shorter than the bar is thick.
        .clipShape(.capsule)
        .animation(down ? Yoin.spatialFast : Yoin.spatial, value: fraction)
        .contentShape(.capsule)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .onChange(of: RatingBar.label(rating), initial: true) { _, new in
            if let new { lastLabel = new }
        }
        // Lifted before any drag: a tap, which still rates.
        .onTapGesture(coordinateSpace: .local) { point in
            begin()
            apply(point.x)
            end()
        }
        .gesture(SidewaysPan(
            began: { x in
                begin()
                apply(x)
            },
            changed: { x in
                guard downKey == gestureKey else { return }
                apply(x)
            },
            ended: { end() }
        ))
        .sensoryFeedback(.selection, trigger: stepTicks)
        .sensoryFeedback(.success, trigger: commits)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("Rating"))
        .accessibilityValue([RatingBar.label(rating) ?? String(localized: "Not rated"), startLabel]
            .compactMap { $0 }.joined(separator: ", "))
        .accessibilityActions {
            // A tap or a drag sets a score; VoiceOver gets the way back to unrated as an action.
            if let onClear, rating != nil {
                Button(String(localized: "Clear rating"), action: onClear)
            }
        }
    }

    /// The words at the start and the number at the end, in one ink, laid over the whole bar so both copies share
    /// the bar's coordinates.
    private func labels(_ number: String, ink: Color) -> some View {
        ZStack {
            if let startLabel {
                Text(startLabel)
                    .yoinRole(Tokens.type.labelLarge, limit: Self.textLimit)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .padding(.leading, Self.startPadding)
                    .padding(.trailing, Self.startEndReserve)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            Text(number)
                .yoinRole(Tokens.type.titleMedium, limit: Self.textLimit)
                .monospacedDigit()
                .lineLimit(1)
                .fixedSize()
                .frame(minWidth: 36, alignment: .trailing)
                .padding(.trailing, Self.scoreEndPadding)
                .frame(maxWidth: .infinity, alignment: .trailing)
                .opacity(numberShown ? 1 : 0)
                .animation(Yoin.effects, value: numberShown)
        }
        .foregroundStyle(ink)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func begin() {
        down = true
        downKey = gestureKey
        downValue = rating
        lastStep = nil
        onActive(true)
    }

    private func apply(_ x: CGFloat) {
        let value = Self.value(atX: x, width: width, rtl: rtl)
        if haptics, let lastStep, lastStep != value { stepTicks &+= 1 }
        lastStep = value
        onChange(value)
    }

    private func end() {
        guard down else { return }
        let own = downKey == gestureKey
        down = false
        downKey = nil
        guard own else { return }
        if haptics, lastStep != nil, lastStep != downValue { commits &+= 1 }
        onActive(false)
    }
}

/// The bar's fill: a capsule of its own from the leading edge at [fraction] of the bar. Shorter than the bar is
/// thick it gets rounder, and the track's clip trims it (Android `columnBarFillOutline`).
private struct RecordFillShape: Shape {
    var fraction: CGFloat
    var rtl: Bool

    var animatableData: CGFloat {
        get { fraction }
        set { fraction = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let f = min(max(fraction, 0), 1)
        guard f > 0.0001, rect.width > 0 else { return Path() }
        let w = rect.width * f
        let x = rtl ? rect.maxX - w : rect.minX
        return Capsule().path(in: CGRect(x: x, y: rect.minY, width: w, height: rect.height))
    }
}

/// A drag along the bar (Android RatingSlider `claimOnDown = false`): it begins only when the first movement past
/// slop runs sideways, so a vertical swipe fails it at once and stays the sheet's (its scroll, its drag down). Once
/// begun, the sheet's pans wait for it. Reports the finger's x in the bar's own space.
private struct SidewaysPan: UIGestureRecognizerRepresentable {
    var began: (CGFloat) -> Void
    var changed: (CGFloat) -> Void
    var ended: () -> Void

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
            guard let pan = g as? UIPanGestureRecognizer else { return false }
            let t = pan.translation(in: pan.view)
            let v = pan.velocity(in: pan.view)
            // The first movement decides; a barely-moved touch goes by its velocity.
            let d = hypot(t.x, t.y) >= 4 ? t : v
            return abs(d.x) > abs(d.y)
        }

        /// The sheet's scroll and its drag down wait for this pan to fail (it fails at once on a vertical swipe).
        func gestureRecognizer(_ g: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool {
            other is UIPanGestureRecognizer && other !== g
        }
    }

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        pan.maximumNumberOfTouches = 1
        pan.delegate = context.coordinator
        return pan
    }

    func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        let x = context.converter.localLocation.x
        switch pan.state {
        case .began: began(x)
        case .changed: changed(x)
        case .ended, .cancelled, .failed: ended()
        default: break
        }
    }
}

import SwiftUI
import UIKit
import YoinShared

// Home edit mode's compact list (owner 2026-11-22; Android HomeEditList): a two-finger pinch in folds the
// feed into one strip per section, a pinch out unfolds it, and the header's switch does either with one
// hand. The fold is a morph, not a crossfade (owner 2026-11-27, Android homeListMorph): each block's plate
// shrinks into its strip from where the block is on screen, top to bottom one after another, while the
// block's cards sink and fade under it and the strip's covers and title come up inside; the way back runs the
// same path in reverse, on the slow spatial spring. Reduce Motion keeps the plain fade. The strips are
// reordered by dragging, as the feed's blocks are (HomeDragController), and a finger near the top or bottom
// scrolls the list. Hide works on each strip; the hidden ones and Reset follow under
// the strips, as in the feed.

/// Numbers of the list (Android HomeEditListTokens).
enum HomeEditListTokens {
    static let rowHeight: CGFloat = 64
    static let rowGap: CGFloat = 8
    static let headerHeight: CGFloat = 48
    static let hideButton: CGFloat = 32
    static let handleTouch: CGFloat = 40
    /// Cover edge = strip height − 24, held in 24…36; each cover after the first overlaps by 30 %.
    static var coverSize: CGFloat { min(max(rowHeight - 24, 24), 36) }
    static let coverOverlap: CGFloat = 0.3
}

/// Feed ⇄ list (Android HomeEditListMode): [progress] follows the pinch (shared `homeListPinchProgress`:
/// in to 55 % of the starting span collapses fully, out to 1.8× expands fully), then springs to where the
/// pinch lands ([on]; letting go 35 % of the way or further finishes it, `homeListSettlesOn`). A tick as the
/// pinch crosses the point where letting go would land. Reduce Motion: the list only fades.
@MainActor
@Observable
final class HomeEditListMode {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    /// 0: the feed; 1: the list over it.
    private(set) var progress: CGFloat = 0
    /// Where the list is going: shown (a pinch in landed) or not. Presses go to the list while on.
    private(set) var on = false
    /// Bumped as each strip is first laid out: the fold's plates need the strip's place, which comes a frame
    /// after the list does (HomeEditController.stripPlate reads it so a pinch held still still draws them).
    var stripsLaidOut = 0

    /// The list is drawn: on, or on its way in or out.
    var shown: Bool { on || progress > 0.001 }

    /// Edit mode allows the change now (no block lifted or dragged). Set by the controller.
    @ObservationIgnored var canChange: () -> Bool = { true }

    @ObservationIgnored private let spring = SpringRunner()
    @ObservationIgnored private var pinching = false
    @ObservationIgnored private var pinchFrom = false
    @ObservationIgnored private var armed = false

    /// Two fingers went down in edit mode.
    func pinchStart() {
        guard canChange() else { return }
        spring.stop()
        pinching = true
        pinchFrom = on
        armed = false
    }

    /// The fingers are at [scale] of their starting span: the list follows them.
    func pinchBy(_ scale: CGFloat) {
        guard pinching else { return }
        let p = CGFloat(YoinHomeLayout.shared.listPinchProgress(fromOn: pinchFrom, scale: Float(scale)))
        let lands = YoinHomeLayout.shared.listSettlesOn(fromOn: pinchFrom, progress: Float(p)) != pinchFrom
        if lands != armed {
            armed = lands
            UISelectionFeedbackGenerator().selectionChanged()
        }
        progress = p
    }

    /// A finger lifted: the list lands where the pinch left it.
    func pinchEnd() {
        guard pinching else { return }
        pinching = false
        set(YoinHomeLayout.shared.listSettlesOn(fromOn: pinchFrom, progress: Float(progress)))
    }

    /// Springs to the list ([value]) or the feed.
    func set(_ value: Bool) {
        on = value
        let to: CGFloat = value ? 1 : 0
        if UIAccessibility.isReduceMotionEnabled {
            withAnimation(Yoin.effects) { progress = to }
            return
        }
        // The slow spatial spring (owner 2026-11-27, 「更重、更有表现力」); its overshoot rides into the strips' plates.
        spring.run(from: progress, to: to, velocity: 0, spring: .yoin(Tokens.motion.expressiveSlowSpatial)) { [weak self] in
            self?.progress = $0
        }
    }

    /// The header's switch: list ⇄ full layout, staying in edit mode. Ignored mid-pinch or mid-drag.
    func toggle() {
        guard !pinching, canChange() else { return }
        UISelectionFeedbackGenerator().selectionChanged()
        set(!on)
    }

    /// Edit mode is ending: back to the feed alongside it.
    func close() {
        pinching = false
        if on || progress > 0 { set(false) }
    }

    /// Back to the feed now.
    func snapOff() {
        pinching = false
        on = false
        spring.stop()
        progress = 0
    }
}

/// The compact list over the feed while it is shown: the page's own wash fading in over the feed, a row
/// with the switch back to the full layout, one strip per section, then the tray and Reset. Presses reach
/// it through its own edit recognizer (HomeEditTouchView, `inList`), so a strip lifts and drags as a block
/// does and the list scrolls at its ends.
struct HomeEditList: View {
    @Environment(\.homeScheme) private var scheme
    var edit: HomeEditController
    /// The page's wash (its gradient stops).
    var background: [Color]
    var margin: CGFloat
    /// Up to three covers for [section]'s strip.
    var covers: (HomeSection) -> [CoverPalette]

    var body: some View {
        let s = scheme!
        let p = min(max(edit.list.progress, 0), 1)
        let reduced = UIAccessibility.isReduceMotionEnabled
        let order = edit.listOrder
        ZStack(alignment: .top) {
            LinearGradient(colors: background, startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()
                .opacity(Double(p))
            ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: HomeEditListTokens.rowGap) {
                    // Where the feed's header was: "Edit Home", then the switch back, Undo or Add, and Done.
                    HStack(spacing: 2) {
                        Text("Edit Home")
                            .font(YoinFont.rounded(28, relativeTo: .largeTitle, display: true))
                            .foregroundStyle(s.onSurface)
                            .lineLimit(1)
                        Spacer(minLength: 0)
                        HomeEditActions(edit: edit, scheme: s)
                            .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(HomeEditController.listSpace)) } action: {
                                edit.reportExcluded("list.actions", frame: $0, inList: true)
                            }
                    }
                    .frame(minHeight: HomeEditListTokens.headerHeight)
                    .padding(.top, 36)
                    .padding(.bottom, 8)
                    ForEach(Array(order.enumerated()), id: \.element) { i, section in
                        HomeEditListStrip(edit: edit, section: section, index: i, count: order.count, covers: covers(section))
                    }
                    HomeEditTray(edit: edit, inList: true)
                        .padding(.top, 8)
                }
                .padding(.horizontal, margin)
                .coordinateSpace(.named(HomeEditController.listSpace))
                .background(HomeEditTouchView(edit: edit, inList: true))
            }
            .onChange(of: edit.trayRequest) {
                guard edit.list.on else { return }
                withAnimation(Yoin.spatial) { proxy.scrollTo(HomeEditTray.id, anchor: UnitPoint(x: 0.5, y: 0.1)) }
            }
            }
            .contentMargins(.bottom, 24, for: .scrollContent)
            .accessibilityIdentifier("home.edit.list")
            // Reduce Motion: the list only fades. Otherwise each strip morphs out of its block (HomeStripFold);
            // the header and the tray come in quickly around them.
            .opacity(Double(reduced ? p : smoothstep(0, HomeListMorph.plateIn * 1.5, p)))
        }
        .allowsHitTesting(edit.list.on)
    }
}

/// One section as a strip (Android HomeEditListStrip): its covers, its title, Hide and the drag handle. It
/// follows the finger in its layer while dragged and lifts as the feed's blocks do (scale, shadow, plate
/// tint); one VoiceOver element with the block's position and Move up / Move down / Hide.
struct HomeEditListStrip: View {
    @Environment(\.homeScheme) private var scheme
    var edit: HomeEditController
    var section: HomeSection
    var index: Int
    var count: Int
    var covers: [CoverPalette]

    var body: some View {
        let s = scheme!
        let onTop = edit.drag.drawsOnTop(section)
        let lifted = edit.drag.liftSection == section
        let lift = lifted ? min(max(edit.drag.lift, 0), 1.2) : 0
        let tint = lifted ? min(max(edit.drag.liftTint, 0), 1) : 0
        let size = HomeEditListTokens.coverSize
        HStack(spacing: 12) {
            if !covers.isEmpty {
                HStack(spacing: -size * HomeEditListTokens.coverOverlap) {
                    ForEach(Array(covers.prefix(3).enumerated()), id: \.offset) { i, pal in
                        CoverArt(palette: pal, cornerRadius: Tokens.shape.THUMB.cg)
                            .frame(width: size, height: size)
                            .zIndex(Double(3 - i))
                    }
                }
            }
            Text(section.title)
                .homeType(Tokens.type.titleMedium, .semibold)
                .foregroundStyle(s.onSurface)
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button { edit.hide(section) } label: {
                YoinIcon("visibility_off", size: 18)
                    .foregroundStyle(s.onSurface)
                    .frame(width: HomeEditListTokens.hideButton, height: HomeEditListTokens.hideButton)
                    .background(s.surfaceContainerHighest, in: .circle)
                    .frame(width: 44, height: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(PressScale())
            .disabled(!edit.isEditing || edit.drag.isCarrying)
            .modifier(EditFrameReport(space: HomeEditController.listSpace) { edit.reportExcluded("hide.\(section.id)", frame: $0, inList: true, owner: $1) })
            YoinIcon("drag_handle", size: 24)
                .foregroundStyle(s.onSurfaceVariant)
                .frame(width: HomeEditListTokens.handleTouch, height: HomeEditListTokens.handleTouch)
                .contentShape(.rect)
                .modifier(EditFrameReport(space: HomeEditController.listSpace) { edit.reportHandle(section, frame: $0, inList: true, owner: $1) })
        }
        .padding(.leading, 16)
        .padding(.trailing, 4)
        .frame(height: HomeEditListTokens.rowHeight)
        // The plate: at rest the strip's own; through the fold, the block's plate shrinking into it.
        .modifier(HomeStripFold(edit: edit, section: section,
                                plate: s.surfaceContainerHigh.mix(with: s.surfaceContainerHighest, by: Double(tint), in: .perceptual),
                                lift: lift))
        .scaleEffect(1 + HomeEditMotionTokens.liftScale * lift)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(section.title)
        .accessibilityValue(HomeEditAccessibility.position(index + 1, of: count, rows: nil))
        .accessibilityIdentifier("home.edit.strip.\(section.id)")
        .accessibilityActions {
            if index > 0 { Button(String(localized: "Move up")) { edit.move(section, to: index - 1) } }
            if index < count - 1 { Button(String(localized: "Move down")) { edit.move(section, to: index + 1) } }
            Button(String(localized: "Hide")) { edit.hide(section) }
        }
        .modifier(HomeDragFollow(drag: edit.drag, section: section, inList: true) {
            HomeDropSlot(drag: edit.drag, section: section, inList: true, scheme: s)
        })
        .modifier(EditFrameReport(space: HomeEditController.listSpace) { edit.report(section, frame: $0, inList: true, owner: $1) })
        // The carried strip over every row; through the fold, the strips still on their way over the ones landed.
        .modifier(HomeStripFoldZ(edit: edit, section: section, onTop: onTop))
        .transaction { if onTop { $0.animation = nil } }
        .transition(.opacity.combined(with: .scale(scale: 0.96)))
    }
}

// MARK: - The fold's morph (Android homeListMorph, stripMorph, feedFold)

/// Numbers and pure rules of the feed ⇄ list morph (Android HomeEditListTokens.Morph*).
enum HomeListMorph {
    /// A block at the bottom of the screen starts this far into the progress after one at the top (lanes in
    /// between, in proportion), so the blocks fold one after another.
    static let spread: CGFloat = 0.32
    /// A block's cards are gone by this much of its own morph…
    static let feedOut: CGFloat = 0.5
    /// …and sink to this scale on the way.
    static let feedScale: CGFloat = 0.94
    /// The strip's plate is fully there by this much of its morph…
    static let plateIn: CGFloat = 0.22
    /// …its covers, title and buttons come in from this much…
    static let contentIn: CGFloat = 0.45
    /// …growing from this scale.
    static let contentScale: CGFloat = 0.9
    /// The spring's overshoot past the list carries on into the strips' plates, this many times over.
    static let overshootGain: CGFloat = 3
    /// A strip whose block is off screen rises from this many strip heights below its place.
    static let offscreenRise: CGFloat = 0.75
    /// The feed block's plate outset (HomeBlockChrome: 8 / 6) and corner.
    static let plateOutsetH: CGFloat = 8
    static let plateOutsetV: CGFloat = 6
    /// The cards' corner and the outset: one even gap round it (YOI-181).
    static let plateRadius: CGFloat = Tokens.shape.CARD.cg + plateOutsetH

    /// One block's own fold at the list's [progress] (0 feed … 1 list; the spring may overshoot either end), the
    /// block at [lane] (0 the top of the scroll area … 1 its bottom): it starts `spread` × lane in and runs the
    /// rest of the way in step with the others. 0 = the block, 1 = the strip; past 1 only while the spring
    /// overshoots the list. Pure.
    static func morph(progress: CGFloat, lane: CGFloat) -> CGFloat {
        let delay = min(max(lane, 0), 1) * spread
        let own = min(max((progress - delay) / (1 - spread), 0), 1)
        return own + max(progress - 1, 0) * overshootGain
    }

    /// Where [top] (viewport) falls down the scroll area: 0 its top … 1 its bottom. Pure.
    static func lane(top: CGFloat, area: (top: CGFloat, bottom: CGFloat)) -> CGFloat {
        let height = area.bottom - area.top
        return height <= 0 ? 0 : min(max((top - area.top) / height, 0), 1)
    }

    /// A strip's plate between its block (e 0) and itself (e 1), in the strip's own points.
    struct Plate: Equatable {
        var e: CGFloat
        var rect: CGRect
    }

    /// The plate of a strip laid out at [own] (viewport) at fold [e], its block at [band] (viewport; nil: off
    /// screen, [below] or above what the feed shows): from the block's plate (grown by the outsets) to the strip's
    /// own bounds. A block off screen: the strip comes from below (or above) the view. Pure.
    static func plate(e: CGFloat, own: CGRect, band: CGRect?, below: Bool) -> Plate {
        let w = own.width, h = own.height
        let from: CGRect
        if let b = band {
            from = CGRect(x: b.minX - own.minX - plateOutsetH, y: b.minY - own.minY - plateOutsetV,
                          width: b.width + 2 * plateOutsetH, height: b.height + 2 * plateOutsetV)
        } else {
            let rise = h * offscreenRise
            from = CGRect(x: -plateOutsetH, y: below ? rise : -rise - h, width: w + 2 * plateOutsetH, height: h)
        }
        let left = lerpf(from.minX, 0, e), top = lerpf(from.minY, 0, e)
        let right = lerpf(from.maxX, w, e), bottom = lerpf(from.maxY, h, e)
        return Plate(e: e, rect: CGRect(x: left, y: top, width: max(0, right - left), height: max(0, bottom - top)))
    }
}

extension HomeEditController {
    /// [s]'s block (the feed) or strip (the list) as laid out, in its scroll view's viewport (y = 0 at its top).
    func viewportFrame(_ s: HomeSection, inList: Bool) -> CGRect? {
        guard let f = laidOutFrame(s, inList: inList), let host = inList ? drag.listHost : drag.feedHost else { return nil }
        return f.offsetBy(dx: 0, dy: -host.viewportTop)
    }

    /// A feed block's own fold (0 the block … 1 gone into its strip) while the list comes or goes; 0 while the
    /// list is off or under Reduce Motion.
    func feedFold(_ s: HomeSection) -> CGFloat {
        guard list.shown, !UIAccessibility.isReduceMotionEnabled else { return 0 }
        let p = list.progress
        guard let area = drag.feedHost?.scrollArea, let f = viewportFrame(s, inList: false) else { return min(max(p, 0), 1) }
        return min(max(HomeListMorph.morph(progress: p, lane: HomeListMorph.lane(top: f.minY, area: area)), 0), 1)
    }

    /// [s]'s strip plate at this frame of the fold (nil at rest: the strip's own bounds).
    func stripPlate(_ s: HomeSection) -> HomeListMorph.Plate? {
        _ = list.stripsLaidOut
        guard list.shown, list.progress != 1, !UIAccessibility.isReduceMotionEnabled,
              let own = viewportFrame(s, inList: true) else { return nil }
        let area: (top: CGFloat, bottom: CGFloat) = drag.feedHost?.scrollArea ?? (top: 0, bottom: own.maxY)
        var band: CGRect?
        var below = true
        if let f = viewportFrame(s, inList: false) {
            if f.maxY > area.top && f.minY < area.bottom { band = f } else { below = f.minY >= area.bottom }
        }
        let lane = band.map { HomeListMorph.lane(top: $0.minY, area: area) } ?? (below ? 1 : 0)
        return HomeListMorph.plate(e: HomeListMorph.morph(progress: list.progress, lane: lane), own: own, band: band, below: below)
    }
}

/// A feed block through the fold: its cards sink (to 0.94) and fade under the strip folding out of its plate.
/// Reads the list's progress here alone, so a frame of the fold re-renders this layer, not the section.
struct HomeFeedFold: ViewModifier {
    var edit: HomeEditController
    var section: HomeSection

    func body(content: Content) -> some View {
        let fold = edit.feedFold(section)
        content
            .scaleEffect(lerpf(1, HomeListMorph.feedScale, fold))
            .opacity(Double(1 - smoothstep(0, HomeListMorph.feedOut, fold)))
    }
}

/// A strip's plate and content through the fold: the plate from the block's plate to the strip's own, fading in
/// over its first 22 %; the covers, title and buttons riding in the plate's middle, coming up (from 0.9) after
/// 45 %. At rest: the strip's own plate. Reduce Motion: the strip as it is (the list fades).
struct HomeStripFold: ViewModifier {
    var edit: HomeEditController
    var section: HomeSection
    var plate: Color
    var lift: CGFloat

    func body(content: Content) -> some View {
        let m = edit.stripPlate(section)
        let e = m?.e ?? 1
        let height = m.map { edit.viewportFrame(section, inList: true)?.height ?? $0.rect.height } ?? 0
        content
            .scaleEffect(m == nil ? 1 : lerpf(HomeListMorph.contentScale, 1, min(e, 1)))
            .offset(y: m.map { $0.rect.midY - height / 2 } ?? 0)
            .opacity(m == nil ? 1 : Double(smoothstep(HomeListMorph.contentIn, 1, e)))
            .background(alignment: .topLeading) {
                if let m {
                    RoundedRectangle(cornerRadius: HomeListMorph.plateRadius, style: .continuous)
                        .fill(plate)
                        .frame(width: m.rect.width, height: m.rect.height)
                        .offset(x: m.rect.minX, y: m.rect.minY)
                        .opacity(Double(smoothstep(0, HomeListMorph.plateIn, m.e)))
                } else {
                    RoundedRectangle(cornerRadius: HomeListMorph.plateRadius, style: .continuous)
                        .fill(plate)
                        // No lift shadow (YOI-97): the lifted plate's tint says it is carried.
                }
            }
    }
}

/// The strips' draw order: the carried one over every row; through the fold, the one still furthest from its
/// place on top, so a strip travelling up from a block lower on the page passes over the ones already landed.
struct HomeStripFoldZ: ViewModifier {
    var edit: HomeEditController
    var section: HomeSection
    var onTop: Bool

    func body(content: Content) -> some View {
        let z: Double = onTop ? 2 : edit.stripPlate(section).map { Double(min(max(1 - $0.e, 0), 0.99)) } ?? 0
        content.zIndex(z)
    }
}

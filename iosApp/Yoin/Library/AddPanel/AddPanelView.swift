import SwiftUI
import UIKit

/*
 * Library's floating button, which is the whole add panel (Android ui/addpanel/AddPanelHost.kt, Inbox v3): the Inbox's +
 * and the playlists' 新建. It grows into the panel in place, its lower trailing corner staying where it is, and shrinks
 * back into itself; no system sheet. The panel is drawn over the whole app (`AddPanelLayer`, one overlay in the root).
 *
 * Back, on iOS: a pull from the leading edge (it follows the finger and springs back when let go early), the ✕, a tap
 * outside, a pull down, Esc, and VoiceOver's escape.
 */

/// The panel's colours, off the page's scheme.
struct AddPanelColors {
    var scheme: CoverScheme
    var dark: Bool
    var button: Color
    var onButton: Color
    var ground: Color
    var onGround: Color
    /// The field's well.
    var well: Color
    /// 音频's quieter colour.
    var quiet: Color
    var wash: Color

    init(scheme s: CoverScheme, dark: Bool) {
        scheme = s
        self.dark = dark
        button = s.primaryContainer
        onButton = s.onPrimaryContainer
        ground = s.surfaceContainerHigh
        onGround = s.onSurface
        well = dark ? s.surfaceContainerHigh.mix(with: s.surface, by: 0.7) : s.surfaceContainerLowest
        quiet = s.surfaceContainerHigh.mix(with: s.primaryContainer, by: dark ? 0.16 : 0.5)
        wash = s.surfaceContainerLow
    }

    /// [a] turned into [b] by [t].
    static func lerp(_ a: Color, _ b: Color, _ t: CGFloat) -> Color {
        t <= 0 ? a : t >= 1 ? b : a.mix(with: b, by: Double(t))
    }
}

private struct AddPanelColorsKey: EnvironmentKey {
    static var defaultValue: AddPanelColors { AddPanelColors(scheme: .brand(dark: false), dark: false) }
}

extension EnvironmentValues {
    var addColors: AddPanelColors {
        get { self[AddPanelColorsKey.self] }
        set { self[AddPanelColorsKey.self] = newValue }
    }
}

/// Reports a press as it goes down and up; the label draws it.
struct AddPressStyle: ButtonStyle {
    var onPress: (Bool) -> Void = { _ in }

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .contentShape(.rect)
            .onChange(of: configuration.isPressed) { _, on in onPress(on) }
    }
}

enum AddHaptics {
    @MainActor static func tick() { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
    @MainActor static func confirm() { UINotificationFeedbackGenerator().notificationOccurred(.success) }
}

// MARK: - The page's button

/// The button: [label] names it, a tap is [onClick]. While [open] the panel grown out of it shows [panel], and the button
/// itself waits underneath, unseen, until the panel is back in it. [hidden]: away for now (something else has its place).
struct AddPanelButton: View {
    var open: Bool
    var label: String
    var scheme: CoverScheme
    var hidden = false
    var onClick: () -> Void
    var panel: (AddPanelState) -> AnyView

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var state: AddPanelState?

    var body: some View {
        // Its size is there before its state is (a view's state isn't made in its initialiser).
        Color.clear
            .frame(width: AddPanelMetrics.button, height: AddPanelMetrics.button)
            .overlay { if let state { face(state) } }
            .onGeometryChange(for: Place.self) { [direction] in Place(frame: $0.frame(in: .global), direction: direction) } action: { place($0) }
            .onAppear {
                if state == nil { state = AddPanelState(away: hidden) }
                state?.reduced = reduceMotion
                follow(open)
            }
            .onChange(of: reduceMotion) { _, on in state?.reduced = on }
            .onChange(of: open) { _, on in follow(on) }
            .onChange(of: hidden) { _, on in
                state?.setAway(on)
                follow(open)
            }
            .onDisappear { if let state { AddPanelHost.shared.hide(state) } }
    }

    private struct Place: Equatable {
        var frame: CGRect
        var direction: LayoutDirection
    }

    private func place(_ p: Place) {
        if state == nil { state = AddPanelState(away: hidden) }
        let size = AddPanelMetrics.button
        let rect = AddRect(p.frame.minX, p.frame.minY, size, size, AddPanelMetrics.buttonCorner)
        let width = state?.space?.width ?? LastWindow.width
        let rtl = p.direction == .rightToLeft
        state?.setButton(rtl ? rect.mirrored(width) : rect, mirrored: rtl)
    }

    private func follow(_ on: Bool) {
        guard on, !hidden, let state, !state.shown else { return }
        state.content = panel
        AddPanelHost.shared.show(state)
    }

    private func face(_ state: AddPanelState) -> some View {
        let colors = AddPanelColors(scheme: scheme, dark: colorScheme == .dark)
        let now = state.now
        let away = state.shown || hidden
        let gone = addUnit(now.away)
        // Under Reduce Motion the panel fades where the button is: they cross, so the corner is never empty.
        let alpha: CGFloat = !state.shown ? 1 - gone : state.reduced ? 1 - addUnit(now.veil) : 0
        let press = now.moment.buttonPressed
        return Button(action: onClick) {
            YoinIcon("add", size: 28)
                .foregroundStyle(colors.onButton)
                .frame(width: AddPanelMetrics.button, height: AddPanelMetrics.button)
                .background(colors.button, in: AddCorners(AddPanelMetrics.buttonCorner + 8 * press))
        }
        .buttonStyle(AddPressStyle { state.pressButton($0) })
        .scaleEffect((1 - 0.07 * press) * (1 - (state.reduced ? 0 : 0.6) * gone))
        .opacity(alpha)
        .allowsHitTesting(!away)
        .accessibilityLabel(label)
        .accessibilityIdentifier("add-panel-button")
        .accessibilityHidden(away)
        .pointerHighlight()
    }
}

/// The key window, for what is asked before a layer has been laid out.
@MainActor
enum LastWindow {
    static var window: UIWindow? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.first { $0.activationState == .foregroundActive }?.keyWindow ?? scenes.lazy.compactMap(\.keyWindow).first
    }

    static var width: CGFloat { window?.bounds.width ?? 0 }
}

// MARK: - The layer over the app

/// Where an open panel is drawn, over everything of the app's (one overlay in the root).
struct AddPanelLayer: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        if let panel = AddPanelHost.shared.panel {
            let dark = colorScheme == .dark
            let scheme: CoverScheme = model.isIdle ? .brand(dark: dark) : CoverScheme(album: model.playback.album, dark: dark)
            panel.content(panel)
                .id(ObjectIdentifier(panel))
                .environment(\.addColors, AddPanelColors(scheme: scheme, dark: dark))
                // The window's size and its safe edges.
                .background {
                    GeometryReader { outer in
                        Color.clear
                            .overlay {
                                Color.clear
                                    .padding(outer.safeAreaInsets)
                            }
                            .onGeometryChange(for: Room.self) { Room(size: $0.size, insets: $0.safeAreaInsets) } action: { room in
                                Self.fit(panel, room)
                            }
                    }
                }
                .ignoresSafeArea()
        }
    }

    private struct Room: Equatable {
        var size: CGSize
        var insets: EdgeInsets
    }

    private static func fit(_ panel: AddPanelState, _ room: Room) {
        let safe = LastWindow.window?.safeAreaInsets ?? .zero
        panel.setSpace(width: room.size.width, height: room.size.height, top: max(room.insets.top, safe.top),
                       start: panel.mirrored ? safe.right : safe.left)
    }
}

// MARK: - The panel

/// A key's face: what it is and what it does.
struct AddKeyFace {
    var icon: AddIcon
    var name: String
    var onClick: () -> Void
}

/// The panel grown out of its button (Android AddPanelFrame). [spec] says what it holds. The slots are its pieces: [bar] in
/// the bar's place (the frame gives it its colour and corners), [stage] in the grown key at the stage's full size, [rows]
/// and [note] over the bar, [page] a page of its own, [cover] the new list's, [behind] between the app and the panel,
/// [front] over it all. [onClose]: ✕, a tap outside, a pull down, back, Esc; [onBack] instead of it where back only goes a
/// step back.
struct AddPanelFrame: View {
    var state: AddPanelState
    var title: String
    var spec: AddPanelSpec
    var onClose: () -> Void
    var onBack: (() -> Void)?
    var onClosed: () -> Void = {}
    var faces: [AddKeyFace?] = [nil, nil, nil, nil]
    /// The panel's own colour once it isn't the theme's (a found song's).
    var ground: Color?
    /// The stage's own colour as the key grows into it; nil keeps the key's.
    var stageColor: Color?
    /// The stage content's height where it is taller than the stage (the photo keeps its size as rows come under it).
    var stageHeight: CGFloat?
    var bar: AnyView = AnyView(EmptyView())
    var stage: AnyView?
    var rows: AnyView?
    var note: AnyView?
    var page: AnyView?
    var cover: AnyView?
    var behind: AnyView?
    var front: AnyView?

    @Environment(\.layoutDirection) private var direction
    @Environment(\.addColors) private var colors
    @AccessibilityFocusState private var focused: Bool

    private var closeLabel: String { String(localized: "inbox.add.close") }
    private var open: Bool { spec.open }
    private var groundColor: Color { ground ?? colors.ground }

    private func close() {
        guard open else { return }
        AddHaptics.tick()
        onClose()
    }

    private func back() { if let onBack { onBack() } else { close() } }

    var body: some View {
        ZStack(alignment: .topLeading) {
            AddScrim(state: state, open: open, label: closeLabel, close: close)
            if let behind { inside(behind) }
            panel
            if let front { inside(front) }
            if open { AddBackEdge(state: state, stepsBack: onBack != nil, back: back) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .modifier(AddVeil(state: state))
        .environment(\.layoutDirection, .leftToRight)
        .background {
            // A hardware keyboard's Esc.
            if open { Button("", action: back).keyboardShortcut(.cancelAction).opacity(0).accessibilityHidden(true) }
        }
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityAction(.escape) { back() }
        .onAppear {
            state.onClosed = finished
            state.apply(spec)
            focused = true
        }
        .onChange(of: spec) { _, next in
            state.onClosed = finished
            state.apply(next)
        }
    }

    private func finished() {
        onClosed()
        AddPanelHost.shared.hide(state)
    }

    private func inside(_ view: some View) -> some View { view.environment(\.layoutDirection, direction) }

    private var panel: some View {
        ZStack(alignment: .topLeading) {
            AddGround(state: state, color: groundColor)
            ForEach(AddKey.allCases, id: \.self) { key in
                if let face = faces[key.rawValue] {
                    AddKeyView(state: state, key: key, face: face, enabled: open && spec.layout.stage == .menu,
                               stageColor: stageColor, direction: direction)
                }
            }
            if let stage {
                AddPlaced(state: state, rect: \.grown) {
                    AddStageBox(state: state, height: stageHeight) { inside(stage) }
                }
            }
            if let page {
                AddPlaced(state: state, rect: \.page) {
                    AddPageBox(state: state) { inside(page) }
                }
            }
            if let rows {
                AddPlaced(state: state, rect: \.rows) {
                    AddFaded(state: state, alpha: { addRamp(0.35, 0.85, $0.moment.open) * (1 - addRamp(0, 0.35, $0.moment.shrunk)) }) {
                        inside(rows)
                    }
                }
                .accessibilityHidden(spec.layout.stage == .print)
            }
            if let note {
                AddPlaced(state: state, rect: \.note) {
                    AddFaded(state: state, alpha: { addRamp(0.35, 0.85, $0.moment.open) }) { inside(note) }
                }
            }
            if let cover { AddCoverBox(state: state) { inside(cover) } }
            AddPlaced(state: state, rect: \.bar) {
                AddBar(state: state, ground: groundColor) { inside(bar) }
            }
            AddCloseKey(state: state, label: closeLabel, open: open, close: close)
                .accessibilityFocused($focused)
        }
        .modifier(AddCut(state: state))
        .modifier(AddPull(state: state, enabled: open && spec.layout.stage != .print, close: close))
        .accessibilityElement(children: .contain)
        .accessibilityLabel(title)
    }
}

/// Under Reduce Motion the whole panel fades.
private struct AddVeil: ViewModifier {
    var state: AddPanelState
    func body(content: Content) -> some View { content.opacity(state.reduced ? addUnit(state.now.veil) : 1) }
}

/// The page fades back; a tap on it closes the panel. It covers the page for VoiceOver as well.
private struct AddScrim: View {
    var state: AddPanelState
    var open: Bool
    var label: String
    var close: () -> Void
    @Environment(\.addColors) private var colors

    var body: some View {
        let now = state.now
        Rectangle().fill(colors.wash.opacity(addUnit(0.7 * now.wash * addUnit(now.moment.open))))
            .contentShape(.rect)
            .onTapGesture(perform: close)
            // Until the panel is its button again, a touch doesn't fall through to the page.
            .accessibilityHidden(true)
            .accessibilityIdentifier("add-panel-scrim")
    }
}

/// The panel's own colour under everything.
private struct AddGround: View {
    var state: AddPanelState
    var color: Color
    @Environment(\.addColors) private var colors

    var body: some View { AddPanelColors.lerp(colors.button, color, state.now.tone) }
}

/// Everything of the panel's, cut to its edge this frame.
private struct AddCut: ViewModifier {
    var state: AddPanelState

    func body(content: Content) -> some View {
        let at = state.frame.map { state.facing($0.ground) } ?? AddRect(0, 0, 0, 0)
        content.clipShape(AddCutShape(rect: at)).contentShape(AddCutShape(rect: at))
    }
}

private struct AddCutShape: Shape {
    var rect: AddRect
    var layoutDirectionBehavior: LayoutDirectionBehavior { .fixed }
    func path(in _: CGRect) -> Path { rect.shape.path(in: rect.cgRect) }
}

/// [content] at [rect] this frame, exactly its size and cut to its corners; unseen when there is none.
struct AddPlaced<Content: View>: View {
    var state: AddPanelState
    var rect: (AddFrame) -> AddRect?
    @ViewBuilder var content: Content

    var body: some View {
        let at = state.frame.flatMap(rect).map(state.facing) ?? AddRect(0, 0, 0, 0)
        let there = at.w >= 0.5 && at.h >= 0.5
        content
            .frame(width: max(at.w, 0.5), height: max(at.h, 0.5))
            .clipShape(at.shape)
            .contentShape(at.shape)
            .opacity(there ? 1 : 0)
            .position(x: at.midX, y: at.midY)
            .allowsHitTesting(there)
    }
}

struct AddFaded<Content: View>: View {
    var state: AddPanelState
    var alpha: (AddNow) -> CGFloat
    @ViewBuilder var content: Content
    var body: some View { content.opacity(alpha(state.now)) }
}

/// The stage at its full size in the key grown into it.
private struct AddStageBox<Content: View>: View {
    var state: AddPanelState
    var height: CGFloat?
    @ViewBuilder var content: Content

    var body: some View {
        let size = state.stageSize
        Color.clear.overlay { content.frame(width: size.width, height: max(height ?? size.height, 0)) }
    }
}

private struct AddPageBox<Content: View>: View {
    var state: AddPanelState
    @ViewBuilder var content: Content
    @Environment(\.addColors) private var colors

    var body: some View {
        let size = state.stageSize, page = state.now.moment.page
        colors.well.opacity(addRamp(0, 0.1, page))
            .overlay { content.frame(width: size.width, height: size.height).opacity(addRamp(0.35, 0.9, page)) }
    }
}

/// The new list's cover, at its own size however large it is drawn.
private struct AddCoverBox<Content: View>: View {
    var state: AddPanelState
    @ViewBuilder var content: Content

    var body: some View {
        let at = state.frame.map { state.facing($0.cover) } ?? AddRect(0, 0, 0, 0)
        content
            .frame(width: AddPanelMetrics.newCover, height: AddPanelMetrics.newCover)
            .scaleEffect(max(at.w, 0.01) / AddPanelMetrics.newCover)
            .opacity(state.now.moment.naming < 0.01 ? 0 : 1)
            .position(x: at.midX, y: at.midY)
            .allowsHitTesting(false)
    }
}

/// The bar's colour: the button's, the field's well, the ground as it hushes, the shutter's, and the ground between 保存
/// and the arrow.
private struct AddBar<Content: View>: View {
    var state: AddPanelState
    var ground: Color
    @ViewBuilder var content: Content
    @Environment(\.addColors) private var colors

    var body: some View {
        let now = state.now, m = now.moment
        let under = AddPanelColors.lerp(colors.button, ground, now.tone)
        var c = AddPanelColors.lerp(colors.button, colors.well, m.open * now.tone)
        let _ = (c = AddPanelColors.lerp(c, under, m.hush * 2))
        let _ = (c = AddPanelColors.lerp(c, colors.button, m.shutter))
        let _ = (c = AddPanelColors.lerp(c, under, now.split * 4))
        content.frame(maxWidth: .infinity, maxHeight: .infinity).background(c)
    }
}

/// One of the ways in: its icon and its name on its part of the panel.
private struct AddKeyView: View {
    var state: AddPanelState
    var key: AddKey
    var face: AddKeyFace
    var enabled: Bool
    var stageColor: Color?
    var direction: LayoutDirection
    @Environment(\.addColors) private var colors
    @ScaledMetric(relativeTo: .body) private var line: CGFloat = 20

    var body: some View {
        let i = key.rawValue
        let now = state.now, m = now.moment
        // Lying in the button's corner while the panel holds only rows, or behind what another one has grown into.
        let own = m.grow[i]
        let others = m.grow.enumerated().filter { $0.offset != i }.map(\.element).max() ?? 0
        let alpha = max(addRamp(0, 0.3, m.menu), addRamp(0, 0.1, own)) * (1 - addRamp(0.7, 0.98, others - own))
        let quiet = key == .audio
        let rest = quiet ? AddPanelColors.lerp(colors.button, colors.quiet, m.open * m.menu) : colors.button
        let fill = stageColor.map { AddPanelColors.lerp(rest, $0, own) } ?? rest
        if let place = state.places?.keys[i] {
            AddPlaced(state: state, rect: { $0.keys[i] }) {
                Button {
                    state.tap {
                        AddHaptics.tick()
                        face.onClick()
                    }
                } label: {
                    fill.overlay {
                        words(CGSize(width: place.w, height: place.h), quiet: quiet)
                            .frame(width: place.w, height: place.h)
                            .scaleEffect(addMix(0.3, 1, m.open * m.menu))
                            .opacity(addUnit(state.frame?.names[i] ?? 0))
                            .environment(\.layoutDirection, direction)
                    }
                }
                .buttonStyle(AddPressStyle { state.press(key, $0) })
            }
            .opacity(alpha)
            .allowsHitTesting(enabled)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(face.name)
            .accessibilityAddTraits(.isButton)
            .accessibilityAction(.default) { face.onClick() }
            .accessibilityIdentifier("add-key-\(key)")
            .accessibilityHidden(!enabled)
        }
    }

    @ViewBuilder
    private func words(_ at: CGSize, quiet: Bool) -> some View {
        let icon: CGFloat = quiet ? 28 : 32
        let tint = quiet ? colors.onGround : colors.onButton
        let name = Text(face.name)
            .yoinRole(Tokens.type.titleSmall, weight: .medium)
            .multilineTextAlignment(.center)
            .lineLimit(2)
            .minimumScaleFactor(0.7)
        Group {
            if at.height >= icon + 8 + line + 16 {
                VStack(spacing: 8) {
                    AddIconView(face.icon, size: icon)
                    name
                }
                .padding(.horizontal, 8)
            } else if at.width > 150 {
                // Low: beside each other where there is width, the icon alone where there isn't.
                HStack(spacing: 12) {
                    AddIconView(face.icon, size: icon)
                    name
                }
                .padding(.horizontal, 12)
            } else {
                AddIconView(face.icon, size: icon)
            }
        }
        .foregroundStyle(tint)
    }
}

/// The plus, turned into the panel's ✕.
private struct AddCloseKey: View {
    var state: AddPanelState
    var label: String
    var open: Bool
    var close: () -> Void
    @Environment(\.addColors) private var colors

    var body: some View {
        let now = state.now, m = now.moment
        AddPlaced(state: state, rect: \.close) {
            Button { state.tap(close) } label: {
                Color.clear.overlay {
                    YoinIcon("add", size: 28)
                        .foregroundStyle(AddPanelColors.lerp(colors.onButton, colors.onGround, now.tone))
                        .rotationEffect(.degrees(45 * m.open))
                        .scaleEffect(1 - 0.1 * m.buttonPressed * addUnit(m.open))
                }
            }
            .buttonStyle(AddPressStyle { state.pressButton($0) })
            .accessibilityLabel(label)
            .accessibilityIdentifier("add-panel-close")
        }
        .allowsHitTesting(open)
    }
}

/// Pulled down, the panel follows the finger and closes.
private struct AddPull: ViewModifier {
    var state: AddPanelState
    var enabled: Bool
    var close: () -> Void
    @State private var pulling = false

    func body(content: Content) -> some View {
        content.simultaneousGesture(
            DragGesture(minimumDistance: 12, coordinateSpace: .global)
                .onChanged { g in
                    if !pulling {
                        // Its own direction only, and not a finger on a list of its own.
                        guard abs(g.translation.height) > abs(g.translation.width), !AddPanelScrolling.shared.holds(g.startLocation) else { return }
                        pulling = true
                    }
                    let by = g.translation.height
                    state.pull(by > 0 ? max(by - 12, 0) : min(by + 12, 0))
                }
                .onEnded { g in
                    guard pulling else { return }
                    pulling = false
                    if state.letGo(speed: g.velocity.height) { close() }
                },
            isEnabled: enabled
        )
    }
}

/// Where the panel holds something that scrolls by itself: a finger there moves that.
@MainActor
final class AddPanelScrolling {
    static let shared = AddPanelScrolling()
    private var areas: [String: CGRect] = [:]
    func set(_ key: String, _ rect: CGRect?) { areas[key] = rect }
    func holds(_ point: CGPoint) -> Bool { areas.values.contains { $0.contains(point) } }
}

extension View {
    /// This scrolls by itself while [on]: the panel isn't pulled from it.
    func addPanelScrolls(_ key: String, _ on: Bool = true) -> some View {
        onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { AddPanelScrolling.shared.set(key, on ? $0 : nil) }
            .onChange(of: on) { _, on in if !on { AddPanelScrolling.shared.set(key, nil) } }
            .onDisappear { AddPanelScrolling.shared.set(key, nil) }
    }
}

/// The back gesture: a pull in from the leading edge draws the panel in with the finger; let go far or fast enough it
/// goes back, else it springs out again.
private struct AddBackEdge: View {
    var state: AddPanelState
    var stepsBack: Bool
    var back: () -> Void
    static let width: CGFloat = 22

    var body: some View {
        let rtl = state.mirrored
        Color.clear
            .frame(width: Self.width)
            .frame(maxHeight: .infinity)
            .contentShape(.rect)
            .gesture(
                DragGesture(minimumDistance: 4, coordinateSpace: .global)
                    .onChanged { g in state.back(Self.progress(rtl ? -g.translation.width : g.translation.width), stepsBack: stepsBack) }
                    .onEnded { g in
                        let x = rtl ? -g.translation.width : g.translation.width
                        let v = rtl ? -g.velocity.width : g.velocity.width
                        if x > 100 || (x > 24 && v > 500) { back() } else { state.backCancelled() }
                    }
            )
            .frame(maxWidth: .infinity, alignment: rtl ? .trailing : .leading)
            .accessibilityHidden(true)
    }

    /// The gesture's own easing: quick at first, never quite there.
    static func progress(_ x: CGFloat) -> CGFloat { x <= 0 ? 0 : 1 - exp(-x / 140) }
}

import SwiftUI

/// 选词 (51's call, 2026-12-16; Android WordPicker): a wide pill that grows, in place, into the word picker. Open: the
/// picture's words as tiles (`:shared`'s word breaker; 逐字 makes every character one), tap to pick, slide across to
/// pick the run; the words picked joined in an editable field; then 「Google 搜索」 (a web search, out of the app) or
/// 「Yoin 搜索」 (the top songs, shown right here).
struct InboxWordPicker: View {
    @Bindable var page: InboxImagePageModel
    var scheme: CoverScheme
    /// The pill in the primary colour: no model read the names, or none was found (picking words leads).
    var primary: Bool
    var onGoogle: (String) -> Void
    var onCopy: (String) -> Void

    static let pillHeight: CGFloat = 56

    @FocusState private var fieldFocused: Bool

    var body: some View {
        let open = page.words != nil
        let fill = open ? scheme.surfaceContainerLow : (primary ? scheme.primary : scheme.secondaryContainer)
        let shape = RoundedRectangle(cornerRadius: open ? 24 : Self.pillHeight / 2, style: .continuous)
        VStack(alignment: .leading, spacing: 0) {
            if let words = page.words {
                opened(words)
                    .transition(.opacity)
            } else {
                Button { page.openWords() } label: {
                    HStack(spacing: 10) {
                        YoinIcon("article", size: 20)
                        Text(InboxImageCopy.toolsWords).yoinRole(Tokens.type.titleMedium)
                        Spacer(minLength: 0)
                    }
                    .foregroundStyle(primary ? scheme.onPrimary : scheme.onSecondaryContainer)
                    .padding(.horizontal, 22)
                    .frame(height: Self.pillHeight)
                    .contentShape(shape)
                }
                .buttonStyle(PressScale())
                .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(fill, in: shape)
        .clipShape(shape)
        .animation(Yoin.spatial, value: open)
        .sensoryFeedback(.selection, trigger: page.words?.picked)
    }

    private func opened(_ words: ImageWordsUI) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 10) {
                YoinIcon("article", size: 20).foregroundStyle(scheme.primary)
                Text(InboxImageCopy.toolsWords)
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(scheme.onSurface)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Button { page.setCharacters(!words.characters) } label: {
                    Text(InboxImageCopy.characters)
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(words.characters ? scheme.onPrimary : scheme.onSurfaceVariant)
                        .padding(.horizontal, 14)
                        .frame(height: 34)
                        .background(words.characters ? scheme.primary : scheme.surfaceContainerHigh, in: .capsule)
                        .frame(minHeight: 44)
                        .contentShape(.capsule)
                }
                .buttonStyle(PressScale())
                .accessibilityAddTraits(words.characters ? .isSelected : [])
                Button { page.closeWords() } label: {
                    YoinIcon("close", size: 22).foregroundStyle(scheme.onSurfaceVariant).frame(width: 44, height: 44)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(InboxImageCopy.pickClose)
            }
            .padding(.trailing, -8)
            Text(words.tiles.isEmpty ? InboxImageCopy.pickEmpty : InboxImageCopy.pickHint)
                .yoinRole(Tokens.type.labelMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
                .padding(.bottom, 8)
            InboxTilePool(words: words, scheme: scheme, onToggle: { page.toggle($0) },
                          onRange: { from, to, adding, base in page.pickRange(from: from, to: to, adding: adding, base: base) })
                .frame(maxHeight: 300)
                .fixedSize(horizontal: false, vertical: true)
            InboxLightField(text: Binding(get: { page.words?.query ?? "" }, set: { page.setWordsQuery($0) }),
                            placeholder: InboxImageCopy.pickField, scheme: scheme, focused: $fieldFocused, send: false) {
                page.runSearch(page.words?.query, fromWords: true)
            }
            .padding(.top, 10)
            // The picked words' own actions on one line, the two searches on the next, each half the width.
            HStack(spacing: 8) {
                let all = !words.tiles.isEmpty && words.picked.count == words.tiles.count
                InboxSmallAction(label: all ? InboxImageCopy.pickNone : InboxImageCopy.pickAll, scheme: scheme) { page.pickAll() }
                if !words.query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    InboxSmallAction(label: InboxImageCopy.pickCopy, scheme: scheme) { onCopy(words.query) }
                }
            }
            .padding(.top, 8)
            let ready = !words.query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            HStack(spacing: 8) {
                searchButton(InboxImageCopy.googleSearch, primary: false, enabled: ready) {
                    onGoogle(words.query.trimmingCharacters(in: .whitespacesAndNewlines))
                }
                searchButton(InboxImageCopy.yoinSearch, primary: true, enabled: ready) {
                    fieldFocused = false
                    page.runSearch(words.query, fromWords: true)
                }
            }
            .padding(.top, 8)
            if page.searchFromWords {
                InboxImageResults(search: page.search, page: page, scheme: scheme, onPick: nil)
                    .padding(.top, 6)
            }
        }
        .padding(.horizontal, 16)
        .padding(.top, 6)
        .padding(.bottom, 14)
    }

    private func searchButton(_ label: String, primary: Bool, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .yoinRole(Tokens.type.labelLarge)
                .lineLimit(1)
                .foregroundStyle(!enabled ? scheme.onSurface.opacity(0.38) : primary ? scheme.onPrimary : scheme.onSecondaryContainer)
                .frame(maxWidth: .infinity)
                .frame(height: 48)
                .background(!enabled ? scheme.surfaceContainerHighest : primary ? scheme.primary : scheme.secondaryContainer,
                            in: .capsule)
                .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
        .disabled(!enabled)
    }
}

/// The tiles, flowing in rows; a tap picks one, a sideways slide picks the run it crosses (a slide that begins on a
/// picked tile lets the run go). A vertical drag stays the page's scroll.
struct InboxTilePool: View {
    var words: ImageWordsUI
    var scheme: CoverScheme
    var onToggle: (Int) -> Void
    var onRange: (_ from: Int, _ to: Int, _ adding: Bool, _ base: Set<Int>) -> Void

    @State private var frames: [Int: CGRect] = [:]
    @State private var slide: (from: Int, adding: Bool, base: Set<Int>, last: Int)?
    @State private var contentHeight: CGFloat = 0

    private var overflows: Bool { contentHeight > 300 }

    var body: some View {
        ScrollView {
            InboxFlow(spacing: 6, lineSpacing: 6) {
                ForEach(words.tiles) { tile in
                    let picked = words.picked.contains(tile.index)
                    Button { onToggle(tile.index) } label: {
                        Text(tile.text)
                            .yoinRole(Tokens.type.bodyLarge)
                            .foregroundStyle(picked ? scheme.onPrimary : scheme.onSurface)
                            .padding(.horizontal, 12)
                            .frame(minHeight: 40)
                            .background(picked ? scheme.primary : scheme.surfaceContainerHigh, in: .rect(cornerRadius: 10))
                            .contentShape(.rect)
                    }
                    .buttonStyle(PressScale())
                    .accessibilityAddTraits(picked ? .isSelected : [])
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .named("tiles")) } action: { frames[tile.index] = $0 }
                }
            }
            .padding(.top, 4)
            .padding(.bottom, overflows ? 16 : 4)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { contentHeight = $0 }
            .coordinateSpace(.named("tiles"))
            .gesture(InboxTileSlide(changed: slid, ended: { slide = nil }))
        }
        .scrollIndicators(overflows ? .visible : .automatic)
        .scrollBounceBehavior(.basedOnSize)
        .overlay(alignment: .bottom) {
            if overflows {
                LinearGradient(colors: [scheme.surfaceContainerLow.opacity(0), scheme.surfaceContainerLow],
                               startPoint: .top, endPoint: .bottom)
                    .frame(height: 22)
                    .allowsHitTesting(false)
            }
        }
        .onChange(of: words.tiles) { _, _ in
            frames = [:]
            slide = nil
        }
        .animation(Yoin.effects, value: words.picked)
    }

    private func tile(at point: CGPoint) -> Int? { frames.first { $0.value.insetBy(dx: -3, dy: -3).contains(point) }?.key }

    private func slid(_ point: CGPoint) {
        guard let at = tile(at: point) else { return }
        if let s = slide {
            guard at != s.last else { return }
            slide?.last = at
            onRange(s.from, at, s.adding, s.base)
        } else {
            let adding = !words.picked.contains(at)
            slide = (at, adding, words.picked, at)
            onRange(at, at, adding, words.picked)
        }
    }
}

/// A sideways slide over the tiles: begins only when the first movement runs sideways (a vertical one stays the
/// scroll's); reports where the finger is in the pool's own space.
private struct InboxTileSlide: UIGestureRecognizerRepresentable {
    var changed: (CGPoint) -> Void
    var ended: () -> Void

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
            guard let pan = g as? UIPanGestureRecognizer else { return false }
            let v = pan.velocity(in: pan.view)
            return abs(v.x) > abs(v.y) * 1.2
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
        switch pan.state {
        case .began, .changed: changed(context.converter.localLocation)
        case .ended, .cancelled, .failed: ended()
        default: break
        }
    }
}

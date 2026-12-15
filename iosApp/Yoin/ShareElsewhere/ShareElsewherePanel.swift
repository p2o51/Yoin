import SwiftUI
import UIKit

/*
 * Long-press Share's panel (docs/share-elsewhere.md; Android ui/shareelsewhere): the app-tiles direction the owner
 * chose (2026-12-02, direction C in its compact first form). From the top: a short title, the pinned reference (a tap
 * turns it into the search field), song.link's banner, then two columns of tiles (more on wide windows), one per
 * service: the services that found something, the ones still searching, the failed and the empty. Services Yoin
 * can't search are rows below; nothing found anywhere is one short line with "Share title and artist only".
 *
 * A tile: its mark top-left with its two icon buttons on the mark's centre line top-right (Search outlined: re-pick;
 * Share filled: sends what the tile shows), its name, then the match (a small cover beside its title and length) at
 * the bottom and "N more" under it (its line kept even when empty). One 16 pt inset; tiles in a row take the taller
 * one's height, so the matches line up. Holding a tile: Copy link / Open in browser.
 */

/// What the panel's controls do; the presenter wires them to the share sheet, the pasteboard and the browser.
struct ShareElsewhereActions {
    var onShare: (ShareCandidate) -> Void = { _ in }
    var onShareAggregate: (String) -> Void = { _ in }
    var onCopy: (String) -> Void = { _ in }
    var onOpen: (String) -> Void = { _ in }
    var onRetry: (OpenInLink.Service) -> Void = { _ in }
    var onSearch: (String) -> Void = { _ in }
    var onShareTextOnly: () -> Void = {}
    /// A tile's Search: open the re-pick for that service.
    var onRepick: (OpenInLink.Service) -> Void = { _ in }
}

/// The panel's numbers (Android ShareElsewhereTiles / Parts).
enum ShareTile {
    static let inset: CGFloat = 16
    static let gap: CGFloat = 10
    static let radius: CGFloat = 24
    static let minWidth: CGFloat = 168
    static let badge: CGFloat = 40
    static let button: CGFloat = 44
    static let cover: CGFloat = 40
    static let coverGap: CGFloat = 10
    static let moreHeight: CGFloat = 18
    static let sourceCover: CGFloat = 48
    static let staggerStep = 0.045
    static let maxStaggerSteps = 8
    static let staggerRise: CGFloat = 18

    /// Two columns on a phone, more where a 168 pt tile fits.
    static func columns(width: CGFloat) -> Int {
        max(2, Int((width - 32 + gap) / (minWidth + gap)))
    }
}

struct ShareElsewherePanel: View {
    var state: ShareElsewhereState
    var scheme: CoverScheme
    var actions: ShareElsewhereActions
    var initiallyEditing = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("shareElsewhere.title", tableName: nil, comment: "Android share_elsewhere_title")
                .yoinRole(Tokens.type.titleMedium, weight: .semibold)
                .foregroundStyle(scheme.onSurface)
                .accessibilityAddTraits(.isHeader)
                .padding(.horizontal, 24)
                .padding(.top, 24)
                .padding(.bottom, 8)
            ShareSourceReference(subject: state.subject, query: state.query, scheme: scheme,
                                 onSearch: actions.onSearch, initiallyEditing: initiallyEditing)
                .padding(.horizontal, 16)
            ShareTilesLayout(state: state, scheme: scheme, actions: actions)
        }
    }
}

// MARK: - Tiles

struct ShareTilesLayout: View {
    var state: ShareElsewhereState
    var scheme: CoverScheme
    var actions: ShareElsewhereActions

    var body: some View {
        // Nothing anywhere: no grid of empty tiles, one nothing-found line instead.
        let slots = state.nothingFound ? [] : state.cards
        GeometryReader { geo in
            let columns = ShareTile.columns(width: geo.size.width)
            ScrollView {
                VStack(spacing: ShareTile.gap) {
                    var order = 0
                    if let card = state.aggregateCard {
                        AggregateBanner(url: card.url, serviceCount: card.serviceCount, scheme: scheme, actions: actions)
                            .staggerIn(next(&order))
                            .padding(.bottom, 4)
                    }
                    ForEach(Array(rows(slots, columns).enumerated()), id: \.offset) { r, row in
                        HStack(alignment: .top, spacing: ShareTile.gap) {
                            ForEach(Array(row.enumerated()), id: \.element.service) { c, slot in
                                ServiceTile(slot: slot, state: state, scheme: scheme, actions: actions)
                                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                                    .staggerIn((state.aggregateCard == nil ? 0 : 1) + r * columns + c)
                                    .demoTarget("shareTile.\(slot.service.storageName)")
                            }
                            ForEach(0..<(columns - row.count), id: \.self) { _ in Color.clear.frame(maxWidth: .infinity) }
                        }
                        // Every tile in a row takes the tallest one's height.
                        .fixedSize(horizontal: false, vertical: true)
                    }
                    if state.nothingFound { ShareNothingFound(state: state, scheme: scheme, actions: actions) }
                    if !state.webOnly.isEmpty {
                        ShareWebSearchGroup(slots: state.webOnly, scheme: scheme, actions: actions).padding(.top, 8)
                    }
                    if state.phase == .done && state.cards.contains(where: { $0.result.candidates != nil }) {
                        Text("shareElsewhere.holdHint", comment: "Android share_elsewhere_hold_hint")
                            .yoinRole(Tokens.type.labelMedium)
                            .foregroundStyle(scheme.onSurfaceVariant.opacity(0.7))
                            .multilineTextAlignment(.center)
                            .frame(maxWidth: .infinity)
                            .padding(.top, 4)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 24)
                .animation(Yoin.spatial, value: state.cards.map(\.service))
            }
            .scrollBounceBehavior(.basedOnSize)
        }
    }

    private func next(_ order: inout Int) -> Int {
        defer { order += 1 }
        return order
    }

    private func rows(_ slots: [ServiceSlot], _ columns: Int) -> [[ServiceSlot]] {
        stride(from: 0, to: slots.count, by: columns).map { Array(slots[$0..<min($0 + columns, slots.count)]) }
    }
}

/// song.link's page for every app, across the top: the pick for a group chat. View (outlined) and Share (filled).
private struct AggregateBanner: View {
    var url: String
    var serviceCount: Int?
    var scheme: CoverScheme
    var actions: ShareElsewhereActions

    private var host: String {
        let s = url.hasPrefix("https://") ? String(url.dropFirst(8)) : url
        return String(s.split(separator: "/", maxSplits: 1).first ?? Substring(s))
    }

    var body: some View {
        Button { actions.onShareAggregate(url) } label: {
            HStack(spacing: 12) {
                YoinIcon("link", size: 20)
                    .frame(width: ShareTile.badge, height: ShareTile.badge)
                    .background(scheme.onSecondaryContainer.opacity(0.10), in: .circle)
                VStack(alignment: .leading, spacing: 0) {
                    // Never cut: two lines if it needs them.
                    Text("shareElsewhere.aggregateTitle", comment: "Android share_elsewhere_aggregate_title")
                        .yoinRole(Tokens.type.titleMedium, weight: .semibold)
                        .lineLimit(2)
                    Text("shareElsewhere.aggregateBody", comment: "Android share_elsewhere_aggregate_body")
                        .yoinRole(Tokens.type.bodySmall)
                        .foregroundStyle(scheme.onSecondaryContainer.opacity(0.8))
                        .lineLimit(2)
                    HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.GROUP_GAP.cg) {
                        Text(verbatim: host).opacity(Tokens.metaLine.MUTED_ALPHA)
                        if let serviceCount {
                            HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.INNER_GAP.cg) {
                                Text(verbatim: "\(serviceCount)").monospacedDigit().fontWeight(.medium)
                                Text("shareElsewhere.aggregateUnit", comment: "Android share_elsewhere_aggregate_unit")
                                    .opacity(Tokens.metaLine.MUTED_ALPHA)
                            }
                        }
                    }
                    .yoinRole(Tokens.type.labelSmall)
                    .lineLimit(1)
                    .padding(.top, 2)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                ShareIconPair(scheme: scheme,
                              secondary: ("launch", String(localized: "shareElsewhere.view", defaultValue: "View")),
                              onSecondary: { actions.onOpen(url) },
                              primary: ("share", ShareElsewhereCopy.shareOn("song.link")),
                              onPrimary: { actions.onShareAggregate(url) })
            }
            .foregroundStyle(scheme.onSecondaryContainer)
            .padding(ShareTile.inset)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(scheme.secondaryContainer, in: .rect(cornerRadius: ShareTile.radius, style: .continuous))
            .contentShape(.rect(cornerRadius: ShareTile.radius, style: .continuous))
        }
        .buttonStyle(PressScale())
        .shareTargetMenu(url: url, actions: actions)
        .accessibilityHint(Text("shareElsewhere.aggregateBody", comment: "Android share_elsewhere_aggregate_body"))
    }
}

private struct ServiceTile: View {
    var slot: ServiceSlot
    var state: ShareElsewhereState
    var scheme: CoverScheme
    var actions: ShareElsewhereActions
    @Environment(\.colorScheme) private var colorScheme

    private var name: String { ShareElsewhereCopy.serviceName(slot.service) }
    private var searchLabel: String { String(localized: "shareElsewhere.search", defaultValue: "Search") }

    var body: some View {
        switch slot.result {
        case .found(let candidates):
            if let shown = state.shown(slot.service) { found(shown, more: candidates.count - 1) } else { skeleton }
        case .failed(let reason):
            frame(wash: false) {
                top {
                    ShareIconPair(scheme: scheme, secondary: ("search", searchLabel), onSecondary: { actions.onRepick(slot.service) },
                                  primary: ("replay", String(localized: "shareElsewhere.retry", defaultValue: "Retry")),
                                  onPrimary: { actions.onRetry(slot.service) }, primaryTonal: true)
                }
                nameLine
                Spacer(minLength: 12)
                note(reason == .rateLimited ? String(localized: "shareElsewhere.rateLimited", defaultValue: "Busy, try again")
                                            : String(localized: "shareElsewhere.failed", defaultValue: "Couldn't load"))
            }
        case .empty:
            frame(wash: false) {
                top {
                    ShareIconPair(scheme: scheme, secondary: ("search", searchLabel), onSecondary: { actions.onRepick(slot.service) },
                                  primary: nil, onPrimary: {})
                }
                nameLine
                Spacer(minLength: 12)
                note(String(localized: "shareElsewhere.noResults", defaultValue: "No results"))
            }
        default:
            skeleton
        }
    }

    private func found(_ shown: ShareCandidate, more: Int) -> some View {
        Button { actions.onShare(shown) } label: {
            frame(wash: true) {
                top {
                    ShareIconPair(scheme: scheme, secondary: ("search", searchLabel), onSecondary: { actions.onRepick(slot.service) },
                                  primary: ("share", ShareElsewhereCopy.shareOn(name)),
                                  onPrimary: { actions.onShare(shown) })
                }
                nameLine
                Spacer(minLength: 12)
                ShareTileMatch(candidate: shown, subject: state.subject, scheme: scheme)
                // Always this one line's room, so the matches of a row sit at one height.
                ZStack(alignment: .leading) {
                    if more > 0 {
                        Button { actions.onRepick(slot.service) } label: {
                            Text(ShareElsewhereCopy.more(more))
                                .yoinRole(Tokens.type.labelMedium)
                                .foregroundStyle(scheme.primary)
                                .lineLimit(1)
                        }
                        .buttonStyle(.plain).pointerHighlight()
                    }
                }
                .frame(height: ShareTile.moreHeight, alignment: .leading)
                .padding(.top, 8)
            }
        }
        .buttonStyle(PressScale())
        .shareTargetMenu(url: shown.url, actions: actions)
        .accessibilityElement(children: .contain)
        .transition(.opacity)
    }

    private var skeleton: some View {
        frame(wash: false) {
            top { EmptyView() }
            nameLine
            Spacer(minLength: 12)
            ShareSkeleton { alpha in
                HStack(spacing: ShareTile.coverGap) {
                    ShareSkeletonBlock(width: ShareTile.cover, height: ShareTile.cover, alpha: alpha, scheme: scheme,
                                  radius: Tokens.shape.THUMB.cg)
                    VStack(alignment: .leading, spacing: 6) {
                        ShareSkeletonBlock(width: 84, height: 12, alpha: alpha, scheme: scheme)
                        ShareSkeletonBlock(width: 48, height: 10, alpha: alpha, scheme: scheme)
                    }
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: name))
    }

    /// The tile's surface (a faint wash of the service's colour once it has a match) and its one inset.
    private func frame<C: View>(wash: Bool, @ViewBuilder _ content: () -> C) -> some View {
        let surface = scheme.surfaceContainerHigh
        let fill = wash ? surface.mix(with: ShareElsewhereCopy.ink(slot.service, scheme: scheme, dark: colorScheme == .dark),
                                      by: 0.10, in: .perceptual) : surface
        return VStack(alignment: .leading, spacing: 0, content: content)
            .padding(ShareTile.inset)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(fill, in: .rect(cornerRadius: ShareTile.radius, style: .continuous))
            .contentShape(.rect(cornerRadius: ShareTile.radius, style: .continuous))
            .animation(Yoin.effects, value: wash)
    }

    /// Row 1: the service's mark, and the tile's icon buttons on its centre line.
    private func top<B: View>(@ViewBuilder _ buttons: () -> B) -> some View {
        HStack(spacing: 0) {
            ShareServiceBadge(service: slot.service, scheme: scheme, size: ShareTile.badge)
            Spacer(minLength: 0)
            buttons()
        }
        .frame(height: ShareTile.button)
    }

    private var nameLine: some View {
        Text(verbatim: name)
            .yoinRole(Tokens.type.titleSmall, weight: .semibold)
            .foregroundStyle(scheme.onSurface)
            .lineLimit(1)
            .padding(.top, 8)
    }

    private func note(_ text: String) -> some View {
        Text(verbatim: text)
            .yoinRole(Tokens.type.bodyMedium)
            .foregroundStyle(scheme.onSurfaceVariant)
            .lineLimit(2)
    }
}

/// The match: a small cover beside its title (up to two lines) and its meta line (length, Same recording / Other
/// version).
private struct ShareTileMatch: View {
    var candidate: ShareCandidate
    var subject: ShareSubject
    var scheme: CoverScheme

    var body: some View {
        HStack(alignment: .top, spacing: ShareTile.coverGap) {
            ShareCandidateArt(candidate: candidate, size: ShareTile.cover, scheme: scheme)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: candidate.title)
                    .font(.gsf(Tokens.type.bodyMedium.size.cg, .medium))
                    .foregroundStyle(scheme.onSurface)
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
                ShareFlow(spacing: 6, lineSpacing: 2) {
                    ForEach(Array(facts.enumerated()), id: \.offset) { _, f in
                        Text(verbatim: f.text)
                            .yoinRole(Tokens.type.bodySmall)
                            .monospacedDigit()
                            .foregroundStyle(f.off ? scheme.tertiary : scheme.onSurfaceVariant)
                            .lineLimit(1)
                    }
                    if candidate.match == .sameRecording {
                        ShareSameRecordingBadge(scheme: scheme, withIcon: false)
                    } else if candidate.otherVersion {
                        ShareOtherVersionLabel(scheme: scheme)
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private var facts: [(text: String, off: Bool)] {
        switch candidate.kind {
        case .track:
            guard let d = candidate.durationSec, d > 0 else { return [] }
            return [(ShareElsewhereCopy.duration(d), candidate.otherVersion || ShareElsewhereMatcher.durationOff(subject, candidate))]
        case .album:
            return [candidate.year.map { ("\($0)", false) }, candidate.trackCount.map { (ShareElsewhereCopy.tracks($0), false) }]
                .compactMap { $0 }
        case .artist:
            return candidate.artist.map { [($0, false)] } ?? []
        }
    }
}

// MARK: - Shared parts

/// The service's logo (or monogram) on a faint wash of its colour: the one place its brand shows.
struct ShareServiceBadge: View {
    var service: OpenInLink.Service
    var scheme: CoverScheme
    var size: CGFloat = 28
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let ink = ShareElsewhereCopy.ink(service, scheme: scheme, dark: colorScheme == .dark)
        ServiceLogo(service: service, size: size * 0.55, ink: ink)
            .frame(width: size, height: size)
            .background(ink.opacity(0.16), in: .circle)
            .accessibilityHidden(true)
    }
}

/// "Same recording": the only emphasised badge, for an ISRC match.
struct ShareSameRecordingBadge: View {
    var scheme: CoverScheme
    var withIcon = true

    var body: some View {
        HStack(spacing: 3) {
            if withIcon { YoinIcon("check", size: 12) }
            Text("shareElsewhere.sameRecording", comment: "Android share_elsewhere_same_recording")
                .font(.gsf(Tokens.type.labelSmall.size.cg, .semibold))
                .lineLimit(1)
        }
        .foregroundStyle(scheme.onPrimaryContainer)
        .padding(.leading, withIcon ? 6 : 8)
        .padding(.trailing, 8)
        .padding(.vertical, 2)
        .background(scheme.primaryContainer, in: .capsule)
    }
}

/// "Other version": plain text in the muted accent (tertiary), like an off length: a note, not a badge.
struct ShareOtherVersionLabel: View {
    var scheme: CoverScheme

    var body: some View {
        Text("shareElsewhere.otherVersion", comment: "Android share_elsewhere_other_version")
            .font(.gsf(Tokens.type.labelSmall.size.cg, .semibold))
            .foregroundStyle(scheme.tertiary)
            .lineLimit(1)
    }
}

/// A candidate's (or the subject's) cover; an artist's is round. `mock:<n>` draws a demo album's cover, `tip:<n>` one
/// of the tip page's made-up albums (TipDemo).
struct ShareCandidateArt: View {
    var url: String?
    var kind: ShareKind
    var size: CGFloat
    var scheme: CoverScheme

    init(candidate: ShareCandidate, size: CGFloat, scheme: CoverScheme) {
        url = candidate.artworkUrl
        kind = candidate.kind
        self.size = size
        self.scheme = scheme
    }

    init(url: String?, kind: ShareKind, size: CGFloat, scheme: CoverScheme) {
        self.url = url
        self.kind = kind
        self.size = size
        self.scheme = scheme
    }

    var body: some View {
        let shape = kind == .artist ? AnyShape(.circle) : AnyShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
        ZStack {
            shape.fill(scheme.surfaceContainerHighest)
            YoinIcon(kind == .artist ? "artist" : kind == .album ? "album" : "music_note", size: size * 0.5)
                .foregroundStyle(scheme.onSurfaceVariant)
            if let url, url.hasPrefix("mock:"), let n = Int(url.dropFirst(5)) {
                let albums = MockLibrary.allAlbums
                let a = albums[n % albums.count]
                CoverArt(palette: a.palette, cornerRadius: 0, seed: a.seed)
            } else if let url, url.hasPrefix("tip:"), let n = Int(url.dropFirst(4)) {
                let a = TipDemo.albums[n % TipDemo.albums.count]
                CoverArt(palette: a.palette, cornerRadius: 0, seed: a.seed)
            } else if let url, let u = URL(string: url), u.scheme?.hasPrefix("http") == true {
                RemoteCover(ref: CoverRef(url: u), placeholder: .clear)
            }
        }
        .frame(width: size, height: size)
        .clipShape(shape)
        .accessibilityHidden(true)
    }
}

/// The tile's two icon buttons: the secondary (outlined: Search, or View) and the primary (filled: Share; tonal Retry
/// on a failed tile), 44 pt each, touch target included, so the right one's edge is the inset.
struct ShareIconPair: View {
    var scheme: CoverScheme
    var secondary: (icon: String, label: String)?
    var onSecondary: () -> Void
    var primary: (icon: String, label: String)?
    var onPrimary: () -> Void
    var primaryTonal = false

    var body: some View {
        HStack(spacing: 6) {
            if let secondary {
                Button(action: onSecondary) {
                    YoinIcon(secondary.icon, size: 19)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(width: ShareTile.button, height: ShareTile.button)
                        .overlay(Circle().strokeBorder(scheme.outline.opacity(0.5), lineWidth: 1))
                        .contentShape(.circle)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(Text(verbatim: secondary.label))
            }
            if let primary {
                Button(action: onPrimary) {
                    YoinIcon(primary.icon, size: 19)
                        .foregroundStyle(primaryTonal ? scheme.onSecondaryContainer : scheme.onPrimary)
                        .frame(width: ShareTile.button, height: ShareTile.button)
                        .background(primaryTonal ? scheme.secondaryContainer : scheme.primary, in: .circle)
                        .contentShape(.circle)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(Text(verbatim: primary.label))
            }
        }
    }
}

/// The skeleton's breathing alpha (0.45 ↔ 0.9 over 0.9 s), still under Reduce Motion.
struct ShareSkeleton<Content: View>: View {
    @ViewBuilder var content: (Double) -> Content
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var bright = false

    var body: some View {
        content(reduceMotion ? 0.65 : (bright ? 0.9 : 0.45))
            .onAppear {
                guard !reduceMotion else { return }
                withAnimation(.easeInOut(duration: 0.9).repeatForever(autoreverses: true)) { bright = true }
            }
    }
}

struct ShareSkeletonBlock: View {
    var width: CGFloat?
    var height: CGFloat
    var alpha: Double
    var scheme: CoverScheme
    var radius: CGFloat = 6

    var body: some View {
        RoundedRectangle(cornerRadius: radius, style: .continuous)
            .fill(scheme.onSurface.opacity(0.10))
            .frame(width: width, height: height)
            .frame(maxWidth: width == nil ? .infinity : nil, alignment: .leading)
            .opacity(alpha)
    }
}

/// Wraps its items onto as many lines as they need (Compose's FlowRow), each line's items centred on it.
struct ShareFlow: Layout {
    var spacing: CGFloat
    var lineSpacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let lines = arrange(width: proposal.width ?? .infinity, subviews)
        let width = lines.map { $0.width }.max() ?? 0
        let height = lines.map(\.height).reduce(0, +) + CGFloat(max(lines.count - 1, 0)) * lineSpacing
        return CGSize(width: proposal.width.map { min($0, width) } ?? width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for line in arrange(width: bounds.width, subviews) {
            var x = bounds.minX
            for i in line.items {
                let size = subviews[i].sizeThatFits(.unspecified)
                subviews[i].place(at: CGPoint(x: x, y: y + (line.height - size.height) / 2), proposal: .unspecified)
                x += size.width + spacing
            }
            y += line.height + lineSpacing
        }
    }

    private struct Line { var items: [Int] = []; var width: CGFloat = 0; var height: CGFloat = 0 }

    private func arrange(width: CGFloat, _ subviews: Subviews) -> [Line] {
        var lines: [Line] = []
        var line = Line()
        for (i, view) in subviews.enumerated() {
            let size = view.sizeThatFits(.unspecified)
            let next = line.items.isEmpty ? size.width : line.width + spacing + size.width
            if !line.items.isEmpty && next > width {
                lines.append(line)
                line = Line()
            }
            line.width = line.items.isEmpty ? size.width : line.width + spacing + size.width
            line.height = max(line.height, size.height)
            line.items.append(i)
        }
        if !line.items.isEmpty { lines.append(line) }
        return lines
    }
}

extension View {
    /// Copy link and Open in browser behind a hold (the system's context menu; VoiceOver lists them as actions).
    func shareTargetMenu(url: String, actions: ShareElsewhereActions) -> some View {
        contextMenu {
            Button { actions.onCopy(url) } label: {
                Label { Text("shareElsewhere.copyLink", comment: "Android share_elsewhere_copy_link") } icon: { Image("yoin.copy") }
            }
            Button { actions.onOpen(url) } label: {
                Label { Text("shareElsewhere.openWeb", comment: "Android share_elsewhere_open_web") } icon: { Image("yoin.launch") }
            }
        }
    }

    /// Rises into place as the panel opens ([order] × 45 ms, at most 8 steps); a tile that arrives later rises on its
    /// own as it appears. Spatial spring for the travel, effects spring for the fade; Reduce Motion: the fade alone.
    func staggerIn(_ order: Int) -> some View { modifier(StaggerIn(order: order)) }
}

private struct StaggerIn: ViewModifier {
    var order: Int
    @State private var shown = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.shareStaggerEnabled) private var enabled

    func body(content: Content) -> some View {
        let visible = shown || !enabled
        content
            .opacity(visible ? 1 : 0)
            .offset(y: visible || reduceMotion ? 0 : ShareTile.staggerRise)
            .onAppear {
                guard enabled, !shown else { return }
                let delay = Double(min(order, ShareTile.maxStaggerSteps)) * ShareTile.staggerStep
                withAnimation(Yoin.effects.delay(delay)) { shown = true }
            }
            .animation(Yoin.spatial.delay(Double(min(order, ShareTile.maxStaggerSteps)) * ShareTile.staggerStep), value: shown)
    }
}

private struct ShareStaggerKey: EnvironmentKey {
    static let defaultValue = true
}

extension EnvironmentValues {
    /// Off for still screenshots and the Tips demo: everything in place at once.
    var shareStaggerEnabled: Bool {
        get { self[ShareStaggerKey.self] }
        set { self[ShareStaggerKey.self] = newValue }
    }
}

// MARK: - The reference

/// The item being shared, pinned at the top as the ruler every candidate is read against: its cover, title, artist /
/// album and length. Quieter than the candidates (smaller cover, no container). A tap turns its lines into the search
/// field (no keyboard until then, no extra control on the panel).
struct ShareSourceReference: View {
    var subject: ShareSubject
    var query: String
    var scheme: CoverScheme
    var onSearch: (String) -> Void
    var initiallyEditing = false

    @State private var editing: Bool?
    @State private var text = ""
    @FocusState private var focused: Bool

    private var isEditing: Bool { editing ?? initiallyEditing }

    var body: some View {
        HStack(spacing: 14) {
            ShareCandidateArt(url: subject.coverUrl?.absoluteString, kind: subject.kind, size: ShareTile.sourceCover, scheme: scheme)
            VStack(alignment: .leading, spacing: 0) {
                if let source = subject.sourceName {
                    Text("shareElsewhere.sourceOn \(source)", comment: "Android share_elsewhere_source_on")
                        .yoinRole(Tokens.type.labelMedium)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .lineLimit(1)
                }
                if isEditing {
                    TextField(String(localized: "shareElsewhere.searchHint", defaultValue: "Song, album or artist"), text: $text)
                        .font(.gsf(Tokens.type.bodyLarge.size.cg, .semibold))
                        .foregroundStyle(scheme.onSurface)
                        .tint(scheme.primary)
                        .submitLabel(.search)
                        .focused($focused)
                        .onSubmit {
                            editing = false
                            onSearch(text)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 8)
                        .background(scheme.surfaceContainerHighest, in: .rect(cornerRadius: 10, style: .continuous))
                        .padding(.top, 2)
                        .onAppear {
                            text = query
                            focused = true
                        }
                } else {
                    // The song being shared scrolls rather than ending in "…" (YOI-71, Android SourceReference).
                    MarqueeText.card(subject.title, role: Tokens.type.bodyLarge, weight: .semibold,
                                     color: scheme.onSurface)
                    HStack(alignment: .firstTextBaseline, spacing: 12) {
                        HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.GROUP_GAP.cg) {
                            ForEach(Array(groups.enumerated()), id: \.offset) { _, g in
                                Text(verbatim: g.text).opacity(g.muted ? Tokens.metaLine.MUTED_ALPHA : 1)
                            }
                        }
                        .lineLimit(1)
                        .layoutPriority(-1)
                        if subject.kind == .track, let d = subject.durationSec, d > 0 {
                            Text(verbatim: ShareElsewhereCopy.duration(d)).fontWeight(.medium).monospacedDigit()
                        }
                    }
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(scheme.onSurfaceVariant)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 6)
        .contentShape(.rect(cornerRadius: 20, style: .continuous))
        .onTapGesture {
            guard !isEditing else { return }
            editing = true
        }
        .accessibilityElement(children: isEditing ? .contain : .combine)
        .accessibilityAction(named: Text("shareElsewhere.editSearch", comment: "Android share_elsewhere_edit_search")) { editing = true }
        .sensoryFeedback(.selection, trigger: editing)
    }

    private var groups: [(text: String, muted: Bool)] {
        var g: [(String, Bool)] = []
        if subject.kind != .artist, let a = subject.artist, !a.trimmingCharacters(in: .whitespaces).isEmpty { g.append((a, false)) }
        if let a = subject.album, !a.trimmingCharacters(in: .whitespaces).isEmpty { g.append((a, true)) }
        if let y = subject.year, y > 0 { g.append(("\(y)", true)) }
        if let n = subject.trackCount { g.append((ShareElsewhereCopy.tracks(n), true)) }
        return g
    }
}

// MARK: - Rows under the tiles

/// Services Yoin can't search: one quiet group of "Search on …" rows that open the service's own search.
struct ShareWebSearchGroup: View {
    var slots: [ServiceSlot]
    var scheme: CoverScheme
    var actions: ShareElsewhereActions

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("shareElsewhere.searchInApps", comment: "Android share_elsewhere_search_in_apps")
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(scheme.onSurfaceVariant)
                .padding(.leading, 4)
                .accessibilityAddTraits(.isHeader)
            VStack(spacing: 2) {
                ForEach(Array(slots.enumerated()), id: \.element.service) { i, slot in
                    if case .searchOnWeb(let url) = slot.result {
                        Button { actions.onOpen(url) } label: {
                            HStack(spacing: 12) {
                                ShareServiceBadge(service: slot.service, scheme: scheme, size: 26)
                                Text("shareElsewhere.searchOn \(ShareElsewhereCopy.serviceName(slot.service))",
                                     comment: "Android share_elsewhere_search_on")
                                    .yoinRole(Tokens.type.bodyMedium)
                                    .foregroundStyle(scheme.onSurface)
                                    .lineLimit(1)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                YoinIcon("launch", size: 18).foregroundStyle(scheme.onSurfaceVariant)
                            }
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .background(scheme.surfaceContainer, in: SheetSurface.segment(i, slots.count))
                            .contentShape(SheetSurface.segment(i, slots.count))
                        }
                        .buttonStyle(PressScale())
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Nothing anywhere: a short line, the text-only share, and where to change the words.
struct ShareNothingFound: View {
    var state: ShareElsewhereState
    var scheme: CoverScheme
    var actions: ShareElsewhereActions

    var body: some View {
        VStack(spacing: 12) {
            Text(ShareElsewhereCopy.nothing(state.subject.kind))
                .yoinRole(Tokens.type.titleMedium)
                .foregroundStyle(scheme.onSurface)
            Button(action: actions.onShareTextOnly) {
                HStack(spacing: 8) {
                    YoinIcon("share", size: 18)
                    Text("shareElsewhere.shareText", comment: "Android share_elsewhere_share_text")
                        .yoinRole(Tokens.type.labelLarge, weight: .medium)
                }
                .foregroundStyle(scheme.onSecondaryContainer)
                .padding(.horizontal, 24)
                .frame(height: 40)
                .background(scheme.secondaryContainer, in: .capsule)
            }
            .buttonStyle(PressScale())
            Text("shareElsewhere.editHint", comment: "Android share_elsewhere_edit_hint")
                .yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(scheme.onSurfaceVariant)
                .multilineTextAlignment(.center)
            if !state.empty.isEmpty {
                HStack(alignment: .firstTextBaseline, spacing: 12) {
                    Text("shareElsewhere.noResults", comment: "Android share_elsewhere_no_results")
                    Text(verbatim: state.empty.map(ShareElsewhereCopy.serviceName).joined(separator: "  "))
                        .opacity(Tokens.metaLine.MUTED_ALPHA)
                        .lineLimit(2)
                }
                .yoinRole(Tokens.type.labelMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
                .padding(.top, 8)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 28)
    }
}

// MARK: - Copy

/// The panel's words (Android strings_share_elsewhere.xml, en + zh-Hans in Localizable.xcstrings).
enum ShareElsewhereCopy {
    /// A tile is narrow: "NetEase Cloud Music" would be cut, so the panel says "NetEase Music".
    static func serviceName(_ service: OpenInLink.Service) -> String {
        service == .netEaseMusic ? String(localized: "shareElsewhere.neteaseShort", defaultValue: "NetEase Music")
                                 : service.displayName
    }

    static func more(_ n: Int) -> String { String(localized: "shareElsewhere.more \(n)") }

    static func tracks(_ n: Int) -> String { String(localized: "shareElsewhere.tracks \(n)") }

    /// "Share Deezer link": the tile's Share, as VoiceOver reads it.
    static func shareOn(_ name: String) -> String { String(localized: "shareElsewhere.shareOn \(name)") }

    static func nothing(_ kind: ShareKind) -> String {
        switch kind {
        case .track: String(localized: "shareElsewhere.nothingTrack", defaultValue: "No matching songs")
        case .album: String(localized: "shareElsewhere.nothingAlbum", defaultValue: "No matching albums")
        case .artist: String(localized: "shareElsewhere.nothingArtist", defaultValue: "No matching artists")
        }
    }

    /// m:ss, or h:mm:ss past an hour.
    static func duration(_ seconds: Int) -> String {
        let h = seconds / 3600, m = (seconds % 3600) / 60, s = seconds % 60
        return h > 0 ? String(format: "%d:%02d:%02d", h, m, s) : String(format: "%d:%02d", m, s)
    }

    /// The badge's ink: the service's brand colour, readable on the surface (ServiceLogos.ink).
    static func ink(_ service: OpenInLink.Service, scheme: CoverScheme, dark: Bool) -> Color {
        ServiceLogos.ink(service, onSurface: scheme.onSurface, dark: dark)
    }
}

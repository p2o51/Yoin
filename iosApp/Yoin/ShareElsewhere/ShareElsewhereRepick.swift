import SwiftUI

/// A tile's Search: re-pick that service's link. The field holds the words the service was searched with (the title
/// and artist to begin with); a search runs on that service alone; a tap on a result puts it on the tile, whose Share
/// then sends it.
struct ShareRepickSheet: View {
    var service: OpenInLink.Service
    var session: ShareElsewhereSession
    var scheme: CoverScheme
    var onPicked: () -> Void

    var body: some View {
        ShareRepickContent(service: service, state: session.state, scheme: scheme,
                           onSearch: { session.searchService(service, query: $0) },
                           onPick: { candidate in
                               session.pick(service, candidate)
                               onPicked()
                           },
                           onRetry: { session.retry(service) })
    }
}

/// The re-pick sheet's content on a panel's [state] (Android `RepickContent`), its search, pick and retry told: the
/// session's in the app, the tip page's demo phone's own there.
struct ShareRepickContent: View {
    var service: OpenInLink.Service
    var state: ShareElsewhereState
    var scheme: CoverScheme
    var onSearch: (String) -> Void
    var onPick: (ShareCandidate) -> Void
    var onRetry: () -> Void
    @State private var query: String?
    @State private var tapped = 0

    var body: some View {
        // The next search's rows, its placeholder and what it says fade over each other.
        ZStack(alignment: .topLeading) { results }
            .animation(Yoin.effects, value: state.slot(service)?.result)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .sheetHead {
                VStack(alignment: .leading, spacing: 0) {
                    HStack(spacing: 12) {
                        ShareServiceBadge(service: service, scheme: scheme, size: 28)
                        Text("shareElsewhere.repickTitle \(ShareElsewhereCopy.serviceName(service))",
                             comment: "Android share_elsewhere_repick_title")
                            .yoinRole(Tokens.type.titleMedium, weight: .semibold)
                            .foregroundStyle(scheme.onSurface)
                            .accessibilityAddTraits(.isHeader)
                    }
                    .padding(.horizontal, 24)
                    .padding(.top, 24)
                    .padding(.bottom, 12)
                    field.padding(.horizontal, 16)
                }
            }
            .sensoryFeedback(.selection, trigger: tapped)
    }

    private var field: some View {
        let binding = Binding(get: { query ?? state.queryFor(service) }, set: { query = $0 })
        return HStack(spacing: 0) {
            TextField(String(localized: "shareElsewhere.searchHint", defaultValue: "Song, album or artist"), text: binding)
                .font(.gsf(Tokens.type.bodyLarge.size.cg))
                .foregroundStyle(scheme.onSurface)
                .tint(scheme.primary)
                .submitLabel(.search)
                .onSubmit(search)
            ClearSearchButton(text: binding, color: scheme.onSurfaceVariant)
                .padding(.trailing, 4)
            Button(action: search) {
                YoinIcon("search", size: 20)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 40, height: 40)
                    .background(scheme.secondaryContainer, in: .circle)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(Text("shareElsewhere.search", comment: "Android share_elsewhere_search"))
        }
        .padding(.leading, 18)
        .padding(.trailing, 6)
        .frame(height: 52)
        .background(scheme.surfaceContainerHighest, in: .capsule)
    }

    private func search() {
        onSearch(query ?? state.queryFor(service))
    }

    @ViewBuilder
    private var results: some View {
        switch state.slot(service)?.result {
        case .found(let candidates):
            ScrollView {
                VStack(spacing: 2) {
                    ForEach(Array(candidates.enumerated()), id: \.element.url) { i, c in
                        PickRow(candidate: c, subject: state.subject, scheme: scheme,
                                shape: SheetSurface.segment(i, candidates.count),
                                selected: c.url == state.shown(service)?.url) {
                            tapped += 1
                            onPick(c)
                        }
                        .demoTarget("repickRow\(i)")
                    }
                }
                .padding(16)
            }
            .scrollBounceBehavior(.basedOnSize)
            .transition(.opacity)
        case .failed(let reason):
            HStack {
                Text(reason == .rateLimited ? String(localized: "shareElsewhere.rateLimited", defaultValue: "Busy, try again")
                                            : String(localized: "shareElsewhere.failed", defaultValue: "Couldn't load"))
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Button { onRetry() } label: {
                    Text("shareElsewhere.retry", comment: "Android share_elsewhere_retry")
                        .yoinRole(Tokens.type.labelLarge, weight: .medium)
                        .foregroundStyle(scheme.primary)
                        .padding(.horizontal, 12)
                        .frame(height: 40)
                }
                .buttonStyle(PressScale())
            }
            .padding(.leading, 24)
            .padding(.trailing, 16)
            .padding(.top, 20)
            .transition(.opacity)
        case .loading:
            ShareSkeleton { alpha in
                VStack(spacing: 2) {
                    ForEach(0..<3, id: \.self) { i in
                        HStack(spacing: 14) {
                            ShareSkeletonBlock(width: 44, height: 44, alpha: alpha, scheme: scheme, radius: Tokens.shape.THUMB.cg)
                            VStack(alignment: .leading, spacing: 6) {
                                ShareSkeletonBlock(width: 140, height: 14, alpha: alpha, scheme: scheme)
                                ShareSkeletonBlock(width: 96, height: 10, alpha: alpha, scheme: scheme)
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(12)
                        .background(scheme.surfaceContainerHigh, in: SheetSurface.segment(i, 3))
                    }
                }
            }
            .padding(16)
            .transition(.opacity)
        default:
            Text("shareElsewhere.noResults", comment: "Android share_elsewhere_no_results")
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
                .padding(.horizontal, 24)
                .padding(.top, 20)
                .transition(.opacity)
        }
    }
}

/// A candidate in the re-pick list: its cover, title, and facts (Android `PickRow`).
private struct PickRow: View {
    var candidate: ShareCandidate
    var subject: ShareSubject
    var scheme: CoverScheme
    var shape: UnevenRoundedRectangle
    var selected: Bool
    var onPick: () -> Void

    var body: some View {
        Button(action: onPick) {
            HStack(spacing: 14) {
                ShareCandidateArt(candidate: candidate, size: 44, scheme: scheme)
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: candidate.title)
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(scheme.onSurface)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                    CandidateMeta(candidate: candidate, subject: subject, scheme: scheme)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if selected {
                    YoinIcon("check", size: 20).foregroundStyle(scheme.primary)
                } else {
                    Text("shareElsewhere.use", comment: "Android share_elsewhere_use")
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(scheme.primary)
                        .padding(.horizontal, 8)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(selected ? scheme.secondaryContainer : scheme.surfaceContainerHigh, in: shape)
            .contentShape(shape)
        }
        .buttonStyle(PressScale())
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// A candidate's verification line: the badge when it is the same recording, then its quiet facts (artist, album,
/// year / tracks), and its length in tabular figures at the end, in the tertiary colour when it is off the reference's
/// by more than a few seconds (Android `CandidateMeta`).
private struct CandidateMeta: View {
    var candidate: ShareCandidate
    var subject: ShareSubject
    var scheme: CoverScheme

    var body: some View {
        HStack(alignment: .center, spacing: 0) {
            if candidate.match == .sameRecording {
                ShareSameRecordingBadge(scheme: scheme).padding(.trailing, 8)
            } else if candidate.otherVersion {
                ShareOtherVersionLabel(scheme: scheme).padding(.trailing, 10)
            }
            HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.GROUP_GAP.cg) {
                ForEach(Array(groups.enumerated()), id: \.offset) { _, g in
                    Text(verbatim: g.text).opacity(g.muted ? Tokens.metaLine.MUTED_ALPHA : 1)
                }
            }
            .yoinRole(Tokens.type.bodySmall)
            .foregroundStyle(scheme.onSurfaceVariant)
            .lineLimit(1)
            .layoutPriority(-1)
            if let d = candidate.durationSec, d > 0 {
                let off = candidate.otherVersion || ShareElsewhereMatcher.durationOff(subject, candidate)
                Text(verbatim: ShareElsewhereCopy.duration(d))
                    .font(.gsf(Tokens.type.bodySmall.size.cg, .medium))
                    .monospacedDigit()
                    .foregroundStyle(off ? scheme.tertiary : scheme.onSurfaceVariant)
                    .lineLimit(1)
                    .padding(.leading, 12)
            }
        }
    }

    private var groups: [(text: String, muted: Bool)] {
        var g: [(String, Bool)] = []
        if candidate.kind != .artist, let a = candidate.artist, !a.isEmpty { g.append((a, false)) }
        if let a = candidate.album, !a.isEmpty { g.append((a, true)) }
        if let y = candidate.year { g.append(("\(y)", true)) }
        if let n = candidate.trackCount { g.append((ShareElsewhereCopy.tracks(n), true)) }
        if candidate.viaAggregate && candidate.match != .sameRecording {
            g.append((String(localized: "shareElsewhere.viaAggregate", defaultValue: "Paired by song.link"), true))
        }
        return g
    }
}

import SwiftUI

/*
 * Now Playing while an Inbox entry's own audio plays (Inbox phase 2, the temporary source; Android
 * NowPlayingTemporary.kt): a small badge at the top says where it is from ("收件箱  Navidrome 分享"); the heart is
 * 收进资料库 (it isn't in a library yet, so there is nothing to like), opening where it can go; the rating and the notes
 * are locked with a light hint until it is kept. A version from one of the listener's accounts plays exactly as ever.
 */

/// The temporary track playing: the Inbox entry it plays from, and where its audio came from ("Navidrome 分享").
struct NowPlayingTemporaryUI: Hashable, Identifiable {
    var entryId: String
    var from: String?
    var id: String { entryId }

    init?(_ track: PlayableTrack?) {
        guard let track, let entryId = InboxTemporaryTracks.entryId(of: track) else { return nil }
        self.entryId = entryId
        from = track.inboxFrom
    }
}

/// 收进资料库's sheet (Android TemporaryKeepUi): the accounts that found it, or none yet ([searching] while they are
/// still being looked in).
struct TemporaryKeepUI: Hashable {
    struct Destination: Hashable, Identifiable {
        var profileId: String
        var name: String
        var provider: String
        var title: String
        var inLibrary: Bool
        var id: String { profileId }
    }

    var entryId: String
    var destinations: [Destination]
    var searching: Bool

    /// Where [entryId] can be kept (Android InboxTemporaryKeep): the accounts its entry was found in, the one in use
    /// first.
    @MainActor
    static func of(_ entryId: String, store: InboxStore = .shared, coordinator: InboxCoordinator = .shared) -> TemporaryKeepUI {
        let accounts = coordinator.accounts()
        let matches = store.matches(entryId)
        let entry = store.entry(entryId)
        let destinations: [Destination] = entry == nil ? [] : accounts.compactMap { account in
            guard let found = matches[account.id]?.found else { return nil }
            let title = [found.title, found.detail].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: "  ")
            return Destination(profileId: account.id, name: account.name, provider: account.provider, title: title,
                               inLibrary: found.inLibrary)
        }
        let stillLooking = entry.map { e in
            e.kind.matchable && (accounts.contains { matches[$0.id] == nil }
                || coordinator.searching.contains { $0.entryId == entryId })
        } ?? false
        return TemporaryKeepUI(entryId: entryId, destinations: destinations, searching: stillLooking)
    }

    /// Keeps it in [profileId]'s library, as the Inbox's 加入资料库, and says so.
    @MainActor
    static func keep(_ entryId: String, profileId: String, name: String?) async {
        let result = await InboxCoordinator.shared.addToLibrary(entryId, profileId: profileId)
        switch result {
        case .success: PlaylistActions.shared.show(name.map(InboxOriginalCopy.npKept) ?? InboxCopy.addedToLibrary)
        case .failure: PlaylistActions.shared.show(InboxOriginalCopy.npKeepFailed)
        }
    }
}

/// The small badge at the top: 收件箱, then where its audio came from.
struct TemporaryBadge: View {
    var temporary: NowPlayingTemporaryUI
    var scheme: CoverScheme

    var body: some View {
        HStack(spacing: 6) {
            YoinIcon("folder", size: 14)
            Text(InboxOriginalCopy.npInbox).yoinRole(Tokens.type.labelMedium).lineLimit(1)
            if let from = temporary.from {
                Text(from)
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(scheme.onSecondaryContainer.opacity(0.72))
                    .lineLimit(1)
            }
        }
        .foregroundStyle(scheme.onSecondaryContainer)
        .padding(.leading, 8)
        .padding(.trailing, 10)
        .padding(.vertical, 4)
        .background(scheme.secondaryContainer, in: .capsule)
        .accessibilityElement(children: .combine)
    }
}

/// The rating bar, locked: a faint track with a lock; a tap says it can be rated once kept.
struct LockedRatingBar: View {
    var scheme: CoverScheme
    var onHint: () -> Void

    var body: some View {
        Button(action: onHint) {
            ZStack {
                Capsule()
                    .fill(scheme.surfaceContainerHighest.opacity(0.6))
                    .padding(.horizontal, 14)
                    .padding(.vertical, 4)
                YoinIcon("lock", size: 18).foregroundStyle(scheme.onSurfaceVariant.opacity(0.6))
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(InboxOriginalCopy.npLocked)
    }
}

/// 收进资料库, where the heart is: it opens where the song can be kept.
struct KeepInLibraryButton: View {
    var scheme: CoverScheme
    var size: CGFloat
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            YoinIcon("library_add", size: 22)
                .foregroundStyle(scheme.onTertiaryContainer)
                .frame(width: size, height: size)
                .background(scheme.tertiaryContainer, in: .circle)
                .contentShape(.circle)
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(InboxOriginalCopy.npKeep)
    }
}

/// The notes page, locked: a lock and the light hint, nothing to write in.
struct LockedNotePane: View {
    var scheme: CoverScheme

    var body: some View {
        VStack(spacing: 12) {
            YoinIcon("lock", size: 28).foregroundStyle(scheme.onSurfaceVariant.opacity(0.6))
            Text(InboxOriginalCopy.npLocked)
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
                .multilineTextAlignment(.center)
                .frame(maxWidth: 280)
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

/// 收进哪个资料库 (Android TemporaryKeepSheet): the accounts that found it (加入, or 已在资料库), else why it can't be
/// kept yet. Follows the Inbox live (a search landing fills it in).
struct TemporaryKeepSheet: View {
    var entryId: String
    var scheme: CoverScheme
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// The heights the sheet can rest at and the one it is at. A new height is picked, not swapped in: the system
    /// glides the sheet to a height picked and cuts to one that replaces another.
    @State private var detents: Set<PresentationDetent>
    @State private var detent: PresentationDetent

    init(entryId: String, scheme: CoverScheme) {
        self.entryId = entryId
        self.scheme = scheme
        let first = Self.fit(TemporaryKeepUI.of(entryId))
        _detents = State(initialValue: [first, .medium])
        _detent = State(initialValue: first)
    }

    private static func fit(_ keep: TemporaryKeepUI) -> PresentationDetent {
        .height(keep.destinations.isEmpty ? 180 : CGFloat(120 + 60 * keep.destinations.count))
    }

    var body: some View {
        let keep = TemporaryKeepUI.of(entryId)
        VStack(alignment: .leading, spacing: 0) {
            Text(InboxOriginalCopy.npKeepTitle)
                .yoinRole(Tokens.type.titleMedium)
                .foregroundStyle(scheme.onSurface)
                .padding(.horizontal, 24)
                .padding(.top, 24)
                .padding(.bottom, 8)
            if keep.destinations.isEmpty {
                Text(keep.searching ? InboxOriginalCopy.npKeepSearching : InboxOriginalCopy.npKeepNone)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 24)
                    .padding(.vertical, 12)
                    .transition(.opacity)
            }
            ForEach(keep.destinations) { destination in
                HStack(spacing: 16) {
                    YoinIcon(InboxCovers.glyph(destination.provider), size: 20).foregroundStyle(scheme.onSurfaceVariant)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(destination.name).yoinRole(Tokens.type.labelLarge).foregroundStyle(scheme.onSurface).lineLimit(1)
                        Text(destination.title).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
                            .lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    if destination.inLibrary {
                        Text(InboxOriginalCopy.npKeepInLibrary)
                            .yoinRole(Tokens.type.labelMedium)
                            .foregroundStyle(scheme.primary)
                    } else {
                        Button {
                            dismiss()
                            Task { await TemporaryKeepUI.keep(entryId, profileId: destination.profileId, name: destination.name) }
                        } label: {
                            HStack(spacing: 4) {
                                YoinIcon("library_add", size: 16)
                                Text(InboxOriginalCopy.npKeepAdd).yoinRole(Tokens.type.labelLarge)
                            }
                            .foregroundStyle(scheme.onSecondaryContainer)
                            .padding(.leading, 10)
                            .padding(.trailing, 12)
                            .padding(.vertical, 6)
                            .background(scheme.secondaryContainer, in: .capsule)
                        }
                        .buttonStyle(PressScale())
                        .sensoryFeedback(.success, trigger: destination.inLibrary)
                    }
                }
                .frame(minHeight: 60)
                .padding(.horizontal, 24)
                .transition(.opacity)
            }
            Spacer(minLength: 16)
        }
        // An account found while the sheet is open fades in over the line that said it was being looked for.
        .animation(reduceMotion ? Yoin.effects : Yoin.spatial, value: keep)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(scheme.surfaceContainerLow.ignoresSafeArea())
        .presentationDetents(detents, selection: $detent)
        .task(id: Self.fit(keep)) {
            let fit = Self.fit(keep)
            guard !detents.contains(fit) else { return }
            detents.insert(fit)
            if detent != .medium { detent = fit }
            // The old height goes once the sheet has left it.
            try? await Task.sleep(for: .milliseconds(600))
            if !Task.isCancelled { detents = [fit, .medium] }
        }
        .presentationDragIndicator(.visible)
        .task { InboxCoordinator.shared.matchMissing(entryId) }
    }
}

import SwiftUI

/*
 * Inbox phase 2 (Android ui/inbox/InboxOriginalPanel.kt): the row of an entry that carries audio of its own (a
 * Navidrome share, a file shared in), one card grammar for every source. Closed, the cover plays and its third line
 * says where the audio is from; opened, the original comes first (▶ 播原件, and for a file 改名), then the libraries it
 * can go to (only real ones: an account that found it; a tap plays that version), then 归档 and 打开原链接.
 */

/// What a row does with an entry's own audio and the versions its accounts found (Android InboxOriginalActions):
/// the cover's ▶, 播原件, a destination's row, 改名, 下载到手机文件 and 打开原链接. No-ops by default (previews, tests).
struct InboxOriginalActions {
    var play: @MainActor (_ rowId: String) -> Void = { _ in }
    var playOriginal: @MainActor (_ rowId: String) -> Void = { _ in }
    var playOn: @MainActor (_ rowId: String, _ profileId: String) -> Void = { _, _ in }
    var rename: @MainActor (_ rowId: String, _ title: String, _ artist: String) -> Void = { _, _, _ in }
    var download: @MainActor (_ rowId: String) -> Void = { _ in }
    var openLink: @MainActor (_ rowId: String) -> Void = { _ in }
}

/// The playing or paused mark over a row's cover while it is what plays.
struct InboxCoverPlayMark: View {
    var state: InboxPlayState
    var scheme: CoverScheme

    var body: some View {
        if state != .idle {
            YoinIcon(state == .playing ? "pause_filled" : "play_filled", size: 18)
                .foregroundStyle(scheme.inverseOnSurface)
                .frame(width: 32, height: 32)
                .background(scheme.scrim.opacity(0.55), in: .circle)
                .transition(.opacity.combined(with: .scale(scale: 0.8)))
                .accessibilityHidden(true)
        }
    }
}

/// The opened row of an entry with its own audio (Android InboxOriginalPanel): the original's capsule, the libraries it
/// can go to, and the bottom row.
struct InboxOriginalPanel: View {
    var row: InboxRowUI
    var original: InboxOriginalUI
    var scheme: CoverScheme
    var onPlayOriginal: () -> Void
    var onRename: (_ title: String, _ artist: String) -> Void
    var onDownload: () -> Void
    var onPlayOn: (_ profileId: String) -> Void
    var onAdd: (InboxAccountUI) -> Void
    var onPlayPlaylist: (_ profileId: String) -> Void
    var onArchive: () -> Void
    var onOpenLink: (() -> Void)?
    var onOpenTracks: (() -> Void)?

    @State private var renaming = false
    @State private var newTitle = ""
    @State private var newArtist = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            capsule
            destinations
            HStack(spacing: 0) {
                bottomButton(InboxCopy.archive, icon: "folder", action: onArchive)
                if let onOpenLink { bottomButton(InboxOriginalCopy.openLink, icon: "launch", action: onOpenLink) }
            }
            .padding(.leading, 4)
        }
        .padding(.vertical, 6)
        .background(scheme.surfaceContainerHigh, in: .rect(cornerRadius: 16, style: .continuous))
        // The row's full width, not under its words only (YOI-97: it read as a sliver).
        .padding(.leading, 16)
        .padding(.trailing, 16)
        .padding(.bottom, 8)
        .alert(InboxOriginalCopy.renameTitle, isPresented: $renaming) {
            TextField(InboxOriginalCopy.renameSong, text: $newTitle)
            TextField(InboxOriginalCopy.renameArtist, text: $newArtist)
            Button(InboxOriginalCopy.renameCancel, role: .cancel) {}
            Button(InboxOriginalCopy.renameSave) {
                let title = newTitle.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !title.isEmpty else { return }
                onRename(title, newArtist.trimmingCharacters(in: .whitespacesAndNewlines))
            }
        }
    }

    private var share: Bool { original.type == .navidromeShare }

    /// The original, first: where it is from, ▶ 播原件, and 改名 (a file) or 下载到手机文件 / 仅此分享可播 (a share).
    private var capsule: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                YoinIcon(original.icon, size: 18)
                VStack(alignment: .leading, spacing: 1) {
                    Text(share ? InboxOriginalCopy.shareFrom : original.sourceLabel)
                        .yoinRole(Tokens.type.labelLarge)
                        .fontWeight(.semibold)
                        .lineLimit(1)
                    HStack(spacing: 8) {
                        ForEach(secondLine, id: \.self) { part in
                            Text(part)
                                .yoinRole(Tokens.type.bodySmall)
                                .foregroundStyle(scheme.onSecondaryContainer.opacity(0.78))
                                .lineLimit(1)
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            // Wraps on a narrow column: 播原件, 歌曲 and 下载到手机文件 side by side don't always fit.
            SyncMetaFlow(spacing: 4, lineSpacing: 2) { capsuleButtons }
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .foregroundStyle(scheme.onSecondaryContainer)
        .padding(.leading, 14)
        .padding(.trailing, 8)
        .padding(.top, 12)
        .padding(.bottom, 8)
        .background(scheme.secondaryContainer, in: .rect(cornerRadius: 16, style: .continuous))
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
    }

    private var secondLine: [String] {
        let second: String? = if share && original.expired {
            InboxOriginalCopy.expired
        } else if share {
            InboxOriginalCopy.shareDirect
        } else {
            original.format
        }
        return [share ? original.from : nil, second].compactMap { $0 }
    }

    @ViewBuilder
    private var capsuleButtons: some View {
        // Filled: the capsule is the tonal colour already.
        Button(action: onPlayOriginal) {
            HStack(spacing: 6) {
                YoinIcon("play_filled", size: 16)
                Text(InboxOriginalCopy.playOriginal).yoinRole(Tokens.type.labelLarge).lineLimit(1)
            }
            .foregroundStyle(scheme.onPrimary)
            .padding(.horizontal, 14)
            .frame(height: 36)
            .background(scheme.primary, in: .capsule)
            .opacity(original.playable ? 1 : 0.38)
        }
        .buttonStyle(PressScale())
        .disabled(!original.playable)
        if let onOpenTracks {
            capsuleText(InboxOriginalCopy.openTracks, icon: "playlist", action: onOpenTracks)
        }
        if !share {
            capsuleText(InboxOriginalCopy.rename, icon: "edit") {
                newTitle = row.entry.title
                newArtist = row.entry.artist
                renaming = true
            }
        } else if original.downloadable && !original.expired {
            capsuleText(InboxOriginalCopy.download, icon: "download", action: onDownload)
        } else if !original.expired && !row.hasDestination {
            // Only when no account has it: with a library to keep it in, a missing download says nothing.
            Text(InboxOriginalCopy.shareOnly)
                .yoinRole(Tokens.type.labelMedium)
                .foregroundStyle(scheme.onSecondaryContainer.opacity(0.72))
                .lineLimit(1)
                .padding(.leading, 12)
        }
    }

    private func capsuleText(_ label: String, icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                YoinIcon(icon, size: 16)
                Text(label).yoinRole(Tokens.type.labelLarge).lineLimit(1)
            }
            .foregroundStyle(scheme.primary)
            .padding(.horizontal, 12)
            .frame(height: 40)
            .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
    }

    /// 收到我的资料库: only accounts that found it (a tap plays that version, 加入 adds it), or a line saying the accounts
    /// are still being looked in, or don't have it.
    @ViewBuilder
    private var destinations: some View {
        let found = row.accounts.filter(\.isFound)
        let foundPlaylists = row.playlistAccounts.filter { $0.foundCount > 0 }
        Text(InboxOriginalCopy.destinations)
            .yoinRole(Tokens.type.labelMedium)
            .foregroundStyle(scheme.onSurfaceVariant)
            .padding(.leading, 14)
            .padding(.top, 10)
            .padding(.bottom, 2)
        ForEach(found) { account in
            if case let .found(title, detail, year, count, inLibrary) = account.state {
                destinationRow(name: account.name, provider: account.provider,
                               detail: InboxRowUI.foundLine(title: title, detail: detail, year: year, trackCount: count),
                               inLibrary: inLibrary, onPlay: { onPlayOn(account.profileId) },
                               onAdd: { onAdd(account) })
            }
        }
        ForEach(foundPlaylists) { account in
            destinationRow(name: account.name, provider: account.provider,
                           detail: InboxPlaylistCopy.foundCount(account.foundCount, account.totalCount),
                           inLibrary: false, onPlay: { onPlayPlaylist(account.profileId) }, onAdd: nil)
        }
        if found.isEmpty && foundPlaylists.isEmpty {
            let searching = row.accounts.contains { $0.state == .searching }
                || row.playlistAccounts.contains { $0.isMatching || $0.isQueued }
            Text(searching ? InboxOriginalCopy.destinationsSearching : InboxOriginalCopy.destinationsNone)
                .yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(scheme.onSurfaceVariant.opacity(0.72))
                .padding(.leading, 14)
                .padding(.top, 6)
                .padding(.bottom, 8)
        }
    }

    private func destinationRow(name: String, provider: String, detail: String?, inLibrary: Bool,
                                onPlay: @escaping () -> Void, onAdd: (() -> Void)?) -> some View {
        HStack(spacing: 12) {
            YoinIcon(InboxCovers.glyph(provider), size: 18).foregroundStyle(scheme.onSurfaceVariant)
            VStack(alignment: .leading, spacing: 0) {
                Text(name).yoinRole(Tokens.type.labelLarge).foregroundStyle(scheme.onSurface).lineLimit(1)
                if let detail, !detail.isEmpty {
                    Text(detail).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant).lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            YoinIcon("play_filled", size: 18)
                .foregroundStyle(scheme.onSurfaceVariant)
                .padding(.horizontal, 8)
                .accessibilityLabel(InboxOriginalCopy.playOn(name))
            if inLibrary {
                HStack(spacing: 4) {
                    YoinIcon("library_added", size: 16)
                    Text(InboxCopy.inLibrary).yoinRole(Tokens.type.labelMedium)
                }
                .foregroundStyle(scheme.primary)
                .padding(.trailing, 10)
            } else if let onAdd {
                Button(action: onAdd) {
                    HStack(spacing: 4) {
                        YoinIcon("library_add", size: 16)
                        Text(InboxCopy.matchAdd).yoinRole(Tokens.type.labelLarge)
                    }
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .padding(.leading, 10)
                    .padding(.trailing, 12)
                    .padding(.vertical, 6)
                    .background(scheme.secondaryContainer, in: .capsule)
                }
                .buttonStyle(PressScale())
                .padding(.trailing, 4)
            }
        }
        .frame(minHeight: 52)
        .padding(.leading, 14)
        .padding(.trailing, 6)
        .contentShape(.rect)
        .onTapGesture(perform: onPlay)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction(named: InboxOriginalCopy.playOn(name), onPlay)
        .accessibilityAction(named: InboxCopy.matchAdd) { onAdd?() }
    }

    private func bottomButton(_ label: String, icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 8) {
                YoinIcon(icon, size: 18)
                Text(label).yoinRole(Tokens.type.labelLarge)
            }
            .foregroundStyle(scheme.primary)
            .padding(.horizontal, 12)
            .frame(height: 40)
            .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
    }
}

/// The share's songs on its songs page, played from the share (Android InboxPlaylistOriginalGroup): 播原件 and each
/// song from where it sits.
struct InboxPlaylistOriginalGroup: View {
    var original: InboxOriginalUI
    var tracks: [InboxPlaylistTrack]
    var scheme: CoverScheme
    var onPlay: (_ index: Int) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Text(original.sourceLabel)
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(scheme.onSurfaceVariant)
                Text(original.stateLabel)
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(original.expired ? scheme.error : scheme.primary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Button { onPlay(0) } label: {
                    HStack(spacing: 6) {
                        YoinIcon("play_filled", size: 18)
                        Text(InboxOriginalCopy.playOriginal).yoinRole(Tokens.type.labelLarge)
                    }
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .padding(.horizontal, 16)
                    .frame(height: 40)
                    .background(scheme.secondaryContainer, in: .capsule)
                    .opacity(original.playable ? 1 : 0.38)
                }
                .buttonStyle(PressScale())
                .disabled(!original.playable)
            }
            .padding(.leading, 4)
            VStack(spacing: 0) {
                ForEach(Array(tracks.enumerated()), id: \.offset) { index, track in
                    Button { onPlay(index) } label: {
                        HStack(spacing: 0) {
                            Text("\(index + 1)")
                                .yoinRole(Tokens.type.labelMedium)
                                .monospacedDigit()
                                .foregroundStyle(scheme.onSurfaceVariant)
                                .frame(width: 28, alignment: .leading)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(track.title).yoinRole(Tokens.type.bodyLarge).foregroundStyle(scheme.onSurface)
                                    .lineLimit(1)
                                if !track.artist.isEmpty {
                                    Text(track.artist).yoinRole(Tokens.type.bodySmall)
                                        .foregroundStyle(scheme.onSurfaceVariant).lineLimit(1)
                                }
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .disabled(!original.playable)
                }
            }
            .background(scheme.surfaceContainerHigh, in: .rect(cornerRadius: 16, style: .continuous))
        }
    }
}

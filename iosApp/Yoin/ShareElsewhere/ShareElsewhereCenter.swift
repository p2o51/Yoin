import SwiftUI
import UIKit
import Observation

/// Long-press Share (docs/share-elsewhere.md; Android `ShareElsewhere.open` and ShareElsewhereActivity): opens the
/// panel over whatever is on screen, as a sheet of its own so it outlives the song sheet that opened it. Plain Share
/// stays as it was. Not offered for playlists (a private list has no counterpart elsewhere) or for the lyric / note
/// image shares (their Share makes a picture).
@MainActor
@Observable
final class ShareElsewhereCenter {
    static let shared = ShareElsewhereCenter()

    struct Presentation: Identifiable {
        let id = UUID()
        let session: ShareElsewhereSession
        /// The Tips / QA demo: a tile's re-pick already open, the reference already a field.
        var repick: OpenInLink.Service? = nil
        var editing = false
    }

    var presented: Presentation?
    /// Waits for the song sheet to finish leaving (its onDismiss flushes it), as Add to playlist does.
    @ObservationIgnored private var pending: (ShareSubject, (() async -> String?)?)?
    /// One song.link client for the process: a 401 retires its API for every later panel.
    @ObservationIgnored let aggregate: AggregateLinkClient = OdesliHttpClient()

    /// Opens the panel for [subject] now. [isrc]: the song's ISRC looked up as the panel opens (a song's ISRC is
    /// read on demand on iOS), so the same recording earns its badge.
    func open(_ subject: ShareSubject, model: AppModel, isrc: (() async -> String?)? = nil) {
        guard !subject.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        presented?.session.close()
        let friends = FriendsAppsStore.shared.friendsApps
        let enabled = Set(OpenInLink.Service.allCases.filter { OpenInSettings.shared.isServiceEnabled($0) })
        let searcher = NetworkShareElsewhereSearcher(lookup: model.openIn.lookup, activeSpotify: { [weak model] in
            guard let store = model?.store, store.provider == SpotifyMapping.provider else { return nil }
            return store.spotify
        })
        let session = ShareElsewhereSession(subject: subject,
                                            services: ShareElsewhereServices.forSubject(subject, enabled: enabled, friends: friends),
                                            searcher: searcher, aggregate: aggregate,
                                            region: ShareElsewhereServices.region,
                                            storefront: ShareElsewhereServices.storefront,
                                            friends: Set(friends), isrcLookup: isrc)
        session.start()
        presented = Presentation(session: session)
    }

    /// Opens the panel once the sheet on screen has gone ([flushPending] from its onDismiss).
    func openAfterDismiss(_ subject: ShareSubject, isrc: (() async -> String?)? = nil) {
        pending = (subject, isrc)
    }

    var hasPending: Bool { pending != nil }

    func flushPending(_ model: AppModel) {
        guard let (subject, isrc) = pending else { return }
        pending = nil
        open(subject, model: model, isrc: isrc)
    }

    func close() {
        presented?.session.close()
        presented = nil
    }
}

// MARK: - Subjects

extension ShareSubject {
    /// A song as the panel's subject: its cover as shown, [webLink] its Spotify / Apple Music page when it has one
    /// (Android `ShareElsewhere.trackSubject`).
    @MainActor
    static func track(_ entry: PlaylistEntry, webLink: URL?, model: AppModel) -> ShareSubject {
        let provider = entry.track.id.provider
        return ShareSubject(kind: .track, title: entry.track.title,
                            artist: entry.track.artist ?? (entry.album.artist.isEmpty ? nil : entry.album.artist),
                            album: entry.album.title.isEmpty ? nil : entry.album.title,
                            durationSec: entry.track.durationSec > 0 ? entry.track.durationSec : nil,
                            year: entry.album.year > 0 ? entry.album.year : nil,
                            coverUrl: entry.album.coverURL,
                            sourceName: sourceName(provider, model: model),
                            sourceService: sourceService(provider), sourceUrl: webLink?.absoluteString)
    }

    /// An album page as the subject (Android `ShareElsewhere.albumSubject`).
    @MainActor
    static func album(_ album: Album, webLink: URL?, model: AppModel) -> ShareSubject {
        let provider = album.id.provider
        return ShareSubject(kind: .album, title: album.title, artist: album.artist.isEmpty ? nil : album.artist,
                            trackCount: album.trackCount > 0 ? album.trackCount : nil,
                            year: album.year > 0 ? album.year : nil, coverUrl: album.coverURL,
                            sourceName: sourceName(provider, model: model),
                            sourceService: sourceService(provider), sourceUrl: webLink?.absoluteString)
    }

    /// An artist page as the subject (Android `ShareElsewhere.artistSubject`).
    @MainActor
    static func artist(name: String, id: MediaId, cover: URL?, webLink: URL?, model: AppModel) -> ShareSubject {
        ShareSubject(kind: .artist, title: name, coverUrl: cover, sourceName: sourceName(id.provider, model: model),
                     sourceService: sourceService(id.provider), sourceUrl: webLink?.absoluteString)
    }

    private static func sourceService(_ provider: String) -> OpenInLink.Service? {
        switch provider {
        case SpotifyMapping.provider: .spotify
        case AppleMusicMapping.provider: .appleMusic
        default: nil
        }
    }

    /// "Spotify" / "Apple Music", or the server's own name for a Subsonic library.
    @MainActor
    private static func sourceName(_ provider: String, model: AppModel) -> String? {
        switch provider {
        case SpotifyMapping.provider: Profile.Service.spotify.name
        case AppleMusicMapping.provider: Profile.Service.appleMusic.name
        default:
            model.profiles.profiles.first { $0.id == model.profiles.activeId }.map { $0.host ?? $0.title }
        }
    }
}

// MARK: - Host

/// Presents the panel from the root (RootView's PlaylistActionsHost hosts it beside the song sheet).
struct ShareElsewhereHost: ViewModifier {
    @Environment(AppModel.self) private var model

    func body(content: Content) -> some View {
        @Bindable var center = ShareElsewhereCenter.shared
        content
            .sheet(item: $center.presented, onDismiss: { ShareElsewhereCenter.shared.close() }) { p in
                ShareElsewhereSheet(presentation: p)
                    .environment(model)
                    .presentationDetents([.fraction(0.9), .large])
                    .presentationDragIndicator(.visible)
                    .reportsSheetRise()
                    .ySolidSheet()
            }
    }
}

extension View {
    func shareElsewhereHost() -> some View { modifier(ShareElsewhereHost()) }
}

/// The sheet: the panel on the session's state, the re-pick sheet over it, and the "Link copied" note.
struct ShareElsewhereSheet: View {
    var presentation: ShareElsewhereCenter.Presentation
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.openURL) private var openURL
    @State private var repick: RepickTarget?
    @State private var copied = 0
    @State private var copiedVisible = false

    struct RepickTarget: Identifiable { var service: OpenInLink.Service; var id: OpenInLink.Service { service } }

    private var session: ShareElsewhereSession { presentation.session }

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    var body: some View {
        ShareElsewherePanel(state: session.state, scheme: scheme, actions: actions, initiallyEditing: presentation.editing)
            .overlay(alignment: .bottom) {
                if copiedVisible {
                    Text("shareElsewhere.copied", comment: "Android share_elsewhere_copied")
                        .yoinRole(Tokens.type.labelLarge)
                        .padding(.horizontal, 20)
                        .padding(.vertical, 14)
                        .yGlassEffect(.regular, in: .capsule)
                        .padding(.bottom, 24)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .sensoryFeedback(.success, trigger: copied)
            .task(id: copied) {
                guard copied > 0 else { return }
                withAnimation(Yoin.spatial) { copiedVisible = true }
                try? await Task.sleep(for: .seconds(1.6))
                withAnimation(Yoin.spatial) { copiedVisible = false }
            }
            .onAppear { if let s = presentation.repick { repick = RepickTarget(service: s) } }
            .sheet(item: $repick) { target in
                ShareRepickSheet(service: target.service, session: session, scheme: scheme,
                                 onPicked: { repick = nil })
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
                    .ySolidSheet()
            }
    }

    private var actions: ShareElsewhereActions {
        let subject = session.state.subject
        return ShareElsewhereActions(
            onShare: { c in SystemShare.present(ShareElsewhereServices.shareText(title: c.title, artist: c.artist, url: c.url)) },
            onShareAggregate: { url in
                SystemShare.present(ShareElsewhereServices.shareText(title: subject.title, artist: subject.artist, url: url))
            },
            onCopy: { url in
                UIPasteboard.general.string = url
                copied += 1
            },
            onOpen: { url in if let u = URL(string: url) { openURL(u) } },
            onRetry: { session.retry($0) },
            onSearch: { session.search($0) },
            onShareTextOnly: {
                SystemShare.present(ShareElsewhereServices.shareText(title: subject.title, artist: subject.artist, url: nil))
            },
            onRepick: { repick = RepickTarget(service: $0) })
    }
}

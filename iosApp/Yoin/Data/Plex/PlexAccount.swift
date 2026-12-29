import Foundation
import Network
import Observation
import YoinShared

extension AppModel {
    /// The Plex account in use, as a source for the library: built again whenever the account in use changes.
    func observePlexAccount() {
        withObservationTracking {
            syncPlexAccount()
        } onChange: { [weak self] in
            Task { @MainActor in self?.observePlexAccount() }
        }
    }

    private func syncPlexAccount() {
        // An account whose sign-in is over keeps its source: what is on this device still opens, and its card asks to
        // sign in again.
        guard let p = profiles.active, p.service == .plex, let scope = p.plexScope,
              let session = profiles.plexSessions.of(p.id) else {
            guard store.plexAccount != nil else { return }
            store.plexAccount = nil
            AccountScope.shared.plex = nil
            NowPlayingData.shared.plex = nil
            return
        }
        guard store.plexAccount?.source.session !== session else { return }
        let source = PlexSource(session: session)
        store.plexAccount = (source, scope)
        AccountScope.shared.plex = scope
        NowPlayingData.shared.plex = source
    }
}

extension Profile {
    /// How this Plex account's covers are drawn, in use or not; nil for the other services.
    var plexMapping: SubsonicMapping? { plex.map { .plex(profileId: id, serverId: $0.serverId) } }

    /// Its identity on every device (`AccountFingerprints.plex`); nil for the other services.
    var plexFingerprint: String? {
        plex.flatMap { AccountFingerprints.shared.plex(serverId: $0.serverId, userId: $0.userId) }
    }
}

extension ProfileManager {
    /// A Plex account as a source, in use or not; nil when it isn't one or its sign-in can't be read.
    func plexSource(_ profileId: String) -> PlexSource? { plexSessions.of(profileId).map(PlexSource.init(session:)) }
}

/// Tells the Plex sessions when this device is on another network: the server may have a better address there, or none
/// at the old one.
@MainActor
final class PlexNetworkWatch {
    private let monitor = NWPathMonitor()
    private var last: String?
    private let changed: () -> Void

    init(_ changed: @escaping () -> Void) {
        self.changed = changed
        monitor.pathUpdateHandler = { [weak self] path in
            // The gateway tells one Wi-Fi from the next.
            let now = "\(path.status) \(path.availableInterfaces.map(\.name)) \(path.gateways)"
            Task { @MainActor in self?.isOn(now) }
        }
        monitor.start(queue: DispatchQueue(label: "com.gpo.yoin.plex-path"))
    }

    /// The first report is only where the app started.
    func isOn(_ network: String) {
        defer { last = network }
        if let last, last != network { changed() }
    }

    deinit { monitor.cancel() }
}

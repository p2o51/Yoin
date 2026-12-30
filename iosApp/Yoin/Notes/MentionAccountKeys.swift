import Foundation
import YoinShared

/// A music account's id as every device knows it (Android AccountKeys.of, YOI-94): what a mention's `acc` names,
/// since profile ids differ per device. The sync id of the account's cloud-sync binding while it syncs; otherwise,
/// for a Subsonic or Plex account, the id a binding would be minted with (`s-` + the first 24 hex of sha256 of its
/// server + user fingerprint, :shared's AccountFingerprints), worked out with no network. Nil when neither is
/// known (Spotify or Apple Music not syncing: their ids are the service's own, the same on every account).
@MainActor
enum MentionAccountKeys {
    static func key(of p: Profile, bindings: [SyncAccountRow]? = nil) -> String? {
        let rows = bindings ?? CloudSync.shared.state.accounts
        if let bound = rows.first(where: { $0.localProfileId == p.id && $0.status is SyncAccountStatusSyncing })?
            .syncProfileId, !bound.isEmpty {
            return bound
        }
        if let plex = p.plexFingerprint { return AccountFingerprints.shared.deterministicId(fingerprint: plex) }
        guard p.service == .subsonic, let url = p.baseUrl, let user = p.username else { return nil }
        let asked = "\(url)\u{1F}\(user)"
        if let known = subsonic[asked] { return known }
        let key = Profile.identity(baseUrl: url, username: user).map { AccountFingerprints.shared.deterministicId(fingerprint: $0) }
        subsonic[asked] = key
        return key
    }

    /// Subsonic keys worked out, by the address and user they were worked out from (notes redraw often).
    private static var subsonic: [String: String?] = [:]
}

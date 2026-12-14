import SwiftUI

/// A playlist page's own rows in the Play split's ▾ menu, right after Shuffle play (Android
/// `PlaylistMenuRows`, owner 2026-12-07, YOI-54: the page's actions live in the ▾ menu and the header has no
/// ⋮): Download (Subsonic), Cloud backup (waits while one is running), then Rename and Delete where the
/// account can edit the playlist (a followed playlist leaves them out). Delete still asks first.
/// The phone's bar and the iPad detail column's split both list them.
struct PlaylistMenuItems: View {
    var playlistId: String
    @Environment(AppModel.self) private var model

    var body: some View {
        let playlist = model.playlistInfo(playlistId)
        let store = model.store
        let editable = store.isReal ? PlaylistActions.shared.canEdit(playlist, store: store) : true
        // Any playlist of the account in use can be backed up, followed or not (Android onBackUp), except one
        // whose songs Spotify refused (nothing to back up).
        let canBackUp = !playlist.tracksUnavailable && (!store.isReal || PlaylistBackups.shared.source(store) != nil)
        if let c = model.detailOfflineCollection, c.kind == .playlist, c.id == playlistId {
            OfflineMenuButton(collection: c)
        }
        if canBackUp {
            Button {
                if store.isReal { PlaylistBackups.shared.backUp(playlist, library: store) }
            } label: {
                Label { Text("Cloud backup") } icon: { Image("yoin.cloud") }
            }
            .disabled(PlaylistBackups.shared.backingUp.contains(playlistId))
        }
        if editable {
            Button { PlaylistActions.shared.renaming = playlist } label: {
                Label { Text("Rename") } icon: { Image("yoin.edit") }
            }
            Button(role: .destructive) { PlaylistActions.shared.deleting = playlist } label: {
                Label { Text("Delete") } icon: { Image("yoin.delete") }
            }
        }
    }
}

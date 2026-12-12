import Foundation

/// The words of an Inbox entry's own audio (Inbox phase 2; Android strings_inbox_original.xml, EN and zh-Hans as on
/// Android), one place. iOS adds one: Ogg and Opus aren't played here ("iOS 暂不支持这种格式").
enum InboxOriginalCopy {
    // The row's third line: where its audio came from, then whether it plays.
    static var share: String { String(localized: "inbox.original.share", defaultValue: "Navidrome share") }
    static func fileFrom(_ app: String) -> String {
        String(format: NSLocalizedString("inbox.original.file_from %@", value: "%@ file", comment: ""), app)
    }
    static var file: String { String(localized: "inbox.original.file", defaultValue: "Audio file") }
    static var plays: String { String(localized: "inbox.original.plays", defaultValue: "Plays now") }
    static var expired: String { String(localized: "inbox.original.expired", defaultValue: "Expired") }

    // The row's controls.
    static var play: String { String(localized: "inbox.play", defaultValue: "Play") }
    static var pause: String { String(localized: "inbox.pause", defaultValue: "Pause") }
    static var openTracks: String { String(localized: "inbox.open_tracks", defaultValue: "Songs") }

    // The opened row: the original first, then the libraries it can go to.
    static var shareFrom: String { String(localized: "inbox.original.share_from", defaultValue: "From a friend's Navidrome") }
    static var shareDirect: String { String(localized: "inbox.original.share_direct", defaultValue: "Straight from the share") }
    static var playOriginal: String { String(localized: "inbox.original.play", defaultValue: "Play original") }
    static var rename: String { String(localized: "inbox.original.rename", defaultValue: "Rename") }
    static var download: String { String(localized: "inbox.original.download", defaultValue: "Save to phone") }
    static var shareOnly: String { String(localized: "inbox.original.share_only", defaultValue: "Plays only from this share") }
    static var destinations: String { String(localized: "inbox.original.destinations", defaultValue: "Add to my library") }
    static var destinationsSearching: String {
        String(localized: "inbox.original.destinations_searching", defaultValue: "Looking in your accounts…")
    }
    static var destinationsNone: String {
        String(localized: "inbox.original.destinations_none", defaultValue: "Not in your accounts yet")
    }
    static var openLink: String { String(localized: "inbox.original.open_link", defaultValue: "Open original link") }
    static func playOn(_ account: String) -> String {
        String(format: NSLocalizedString("inbox.original.play_on %@", value: "Play on %@", comment: ""), account)
    }

    // Rename (a file shared in with no tags, or wrong ones).
    static var renameTitle: String { String(localized: "inbox.rename.title", defaultValue: "Rename") }
    static var renameSong: String { String(localized: "inbox.rename.song", defaultValue: "Title") }
    static var renameArtist: String { String(localized: "inbox.rename.artist", defaultValue: "Artist") }
    static var renameSave: String { String(localized: "inbox.rename.save", defaultValue: "Save") }
    static var renameCancel: String { String(localized: "inbox.rename.cancel", defaultValue: "Cancel") }

    // Notices.
    static var shareExpired: String { String(localized: "inbox.share_expired", defaultValue: "This share link has expired") }
    static var fileMissing: String { String(localized: "inbox.file_missing", defaultValue: "The file is no longer here") }
    static var playFailed: String { String(localized: "inbox.original.play_failed", defaultValue: "Couldn't play it") }
    static var downloadSaved: String { String(localized: "inbox.download_saved", defaultValue: "Saved to your phone") }
    static var downloadFailed: String { String(localized: "inbox.download_failed", defaultValue: "Couldn't save it") }

    // Sharing in a link or a file that isn't kept.
    static func refusalTitle(_ why: ShareRefusal) -> String {
        switch why {
        case .ownServer: String(localized: "share_inbox.own_server", defaultValue: "Already in your library")
        case .needsPublicShare: String(localized: "share_inbox.needs_public", defaultValue: "Needs a public share link")
        case .shareExpired: String(localized: "share_inbox.share_expired", defaultValue: "This share link has expired")
        case .notAudio: String(localized: "share_inbox.not_audio", defaultValue: "Not a song file")
        case .unsupportedFormat:
            String(localized: "share_inbox.unsupported_format", defaultValue: "iOS can't play this format yet")
        case .fileUnreadable: String(localized: "share_inbox.file_failed", defaultValue: "Couldn't read the file")
        }
    }

    static func refusalBody(_ why: ShareRefusal) -> String {
        switch why {
        case .ownServer:
            String(localized: "share_inbox.own_server_body", defaultValue: "This link is from your own server.")
        case .needsPublicShare:
            String(localized: "share_inbox.needs_public_body",
                   defaultValue: "This link needs a login. A share link plays for anyone.")
        case .shareExpired:
            String(localized: "share_inbox.share_expired_body", defaultValue: "Your friend can share it again.")
        case .notAudio, .unsupportedFormat:
            String(localized: "share_inbox.not_audio_body", defaultValue: "MP3, M4A, FLAC and WAV files can be kept.")
        case .fileUnreadable:
            String(localized: "share_inbox.file_failed_body", defaultValue: "Try sharing it again.")
        }
    }

    // Now Playing, while the Inbox's own audio plays.
    static var npInbox: String { String(localized: "np.temp.inbox", defaultValue: "Inbox") }
    static var npKeep: String { String(localized: "np.temp.keep", defaultValue: "Add to Library") }
    static var npLocked: String {
        String(localized: "np.temp.locked", defaultValue: "Add it to your library to rate it and write notes")
    }
    static var npKeepTitle: String { String(localized: "np.temp.keep_title", defaultValue: "Add to which library") }
    static var npKeepNone: String {
        String(localized: "np.temp.keep_none",
               defaultValue: "It isn't in any of your accounts yet, so it can't be added for now.")
    }
    static var npKeepSearching: String { String(localized: "np.temp.keep_searching", defaultValue: "Looking in your accounts…") }
    static var npKeepAdd: String { String(localized: "np.temp.keep_add", defaultValue: "Add") }
    static var npKeepInLibrary: String { String(localized: "np.temp.keep_in_library", defaultValue: "In library") }
    static func npKept(_ account: String) -> String {
        String(format: NSLocalizedString("np.temp.kept %@", value: "Added to %@", comment: ""), account)
    }
    static var npKeepFailed: String { String(localized: "np.temp.keep_failed", defaultValue: "Couldn't add it") }
}

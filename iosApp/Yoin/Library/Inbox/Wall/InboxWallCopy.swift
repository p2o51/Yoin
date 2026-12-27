import Foundation

/// The wall's own words (Android strings_inbox.xml), beside `InboxCopy`.
enum InboxWallCopy {
    static var delete: String { String(localized: "inbox.delete", defaultValue: "Delete") }
    static var deleted: String { String(localized: "inbox.deleted", defaultValue: "Deleted") }
    static var again: String { String(localized: "inbox.match.again", defaultValue: "Search again") }
    static var none: String { String(localized: "inbox.match.none", defaultValue: "Not found") }
    static var add: String { String(localized: "inbox.add_fab", defaultValue: "Add") }
    static var close: String { String(localized: "inbox.card.close", defaultValue: "Close") }
}

extension InboxPlaylistCopy {
    static var take: String { String(localized: "inbox.playlist.take", defaultValue: "Use this song") }
    /// A pull to the start on a playlist with songs still missing: they open to be looked at.
    static var check: String { String(localized: "inbox.playlist.check", defaultValue: "Check songs") }
}

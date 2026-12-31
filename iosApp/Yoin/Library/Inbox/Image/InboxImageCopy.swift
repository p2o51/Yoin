import Foundation

/// The Inbox's screenshots and photos (YOI-97, YOI-226; Android strings_inbox_image.xml, EN and zh-Hans), one place.
enum InboxImageCopy {
    static var kind: String { String(localized: "inbox.kind.image", defaultValue: "Picture") }
    static var filter: String { String(localized: "library.part.images", defaultValue: "Pictures") }
    static var picked: String { String(localized: "inbox.source.picked", defaultValue: "From your photos") }
    static var pasted: String { String(localized: "inbox.source.pasted", defaultValue: "Pasted") }
    static var dropKeptFailed: String { String(localized: "inbox.drop.kept_failed", defaultValue: "Couldn't keep that picture.") }
    static var today: String { String(localized: "inbox.day.today", defaultValue: "Today") }
    static var yesterday: String { String(localized: "inbox.day.yesterday", defaultValue: "Yesterday") }

    // How reading it went.
    static var reading: String { String(localized: "inbox.image.reading", defaultValue: "Reading the words") }
    static var looking: String { String(localized: "inbox.image.looking", defaultValue: "Looking for songs") }
    static var noText: String { String(localized: "inbox.image.no_text_body", defaultValue: "No words in this picture") }
    static var noSong: String { String(localized: "inbox.image.none_body", defaultValue: "No song names found in the words.") }
    static var notRead: String { String(localized: "inbox.image.not_read", defaultValue: "Not read") }
    static var screenshot: String { String(localized: "inbox.image.screenshot", defaultValue: "Screenshot") }
    static var photo: String { String(localized: "inbox.image.photo", defaultValue: "Photo") }
    static var open: String { String(localized: "inbox.image.open", defaultValue: "Open picture") }
    static var gone: String { String(localized: "inbox.image.gone", defaultValue: "This picture is no longer in your Inbox.") }

    // The keys under it, and its menu.
    static var toolsWords: String { String(localized: "inbox.image.tools_words", defaultValue: "Pick words") }
    static var lens: String { String(localized: "inbox.image.tools_lens", defaultValue: "Google Lens") }
    static var lensFailed: String { String(localized: "inbox.image.lens_failed", defaultValue: "Couldn't hand the picture over.") }
    static var more: String { String(localized: "inbox.image.more", defaultValue: "More") }
    static var savePicture: String { String(localized: "inbox.image.save_picture", defaultValue: "Save picture") }
    static var sharePicture: String { String(localized: "inbox.image.share_picture", defaultValue: "Share picture") }
    static var pictureSaved: String { String(localized: "inbox.image.picture_saved", defaultValue: "Saved to your photos") }
    static var pictureSaveFailed: String { String(localized: "inbox.image.picture_save_failed", defaultValue: "Couldn't save the picture.") }
    static var addPictures: String { String(localized: "inbox.image.add_pictures", defaultValue: "Add pictures") }
    static var takeOut: String { String(localized: "inbox.image.take_out", defaultValue: "Remove this picture") }
    static var takenOut: String { String(localized: "inbox.image.taken_out", defaultValue: "Picture removed") }
    static var copyText: String { String(localized: "inbox.image.copy_text", defaultValue: "Copy text") }
    static var copied: String { String(localized: "inbox.image.copied", defaultValue: "Copied") }
    static var reread: String { String(localized: "inbox.image.reread", defaultValue: "Read again") }
    static var clear: String { String(localized: "inbox.image.clear", defaultValue: "Clear what was read") }
    static var privacyCloud: String { String(localized: "inbox.image.privacy_cloud", defaultValue: "The words read here go to the AI service you set up") }
    static var enlarge: String { String(localized: "inbox.image.enlarge", defaultValue: "Enlarge") }
    static var shrink: String { String(localized: "inbox.image.shrink", defaultValue: "Back to the songs") }
    static var next: String { String(localized: "inbox.image.next", defaultValue: "Next picture") }
    static var previous: String { String(localized: "inbox.image.previous", defaultValue: "Previous picture") }

    // Its songs.
    static var play: String { String(localized: "inbox.image.play_all", defaultValue: "Listen") }
    static var source: String { String(localized: "inbox.image.source", defaultValue: "Listen in") }
    static var save: String { String(localized: "inbox.image.save", defaultValue: "Save to library") }
    static var saved: String { String(localized: "inbox.image.saved", defaultValue: "In your library") }
    static var saveAll: String { String(localized: "inbox.image.save_all", defaultValue: "Add all to library") }
    static var saveFailed: String { String(localized: "inbox.image.save_failed", defaultValue: "Couldn't save it to your library.") }
    static var addAll: String { String(localized: "inbox.image.add_all", defaultValue: "Add all to a playlist") }
    static var addAllNone: String { String(localized: "inbox.image.add_all_none", defaultValue: "These songs aren't in the account in use") }
    static var inList: String { String(localized: "inbox.image.in_list", defaultValue: "Added") }
    static var swap: String { String(localized: "inbox.image.swap", defaultValue: "Swap song") }
    static var remove: String { String(localized: "inbox.image.remove", defaultValue: "Remove from the picture") }
    static var removed: String { String(localized: "inbox.image.removed", defaultValue: "Removed") }
    static var confirm: String { String(localized: "inbox.image.confirm", defaultValue: "That's it") }
    static var current: String { String(localized: "inbox.image.current", defaultValue: "The one it is now") }
    static var unsure: String { String(localized: "inbox.image.unsure_state", defaultValue: "To be checked") }
    static var notFound: String { String(localized: "inbox.image.not_found", defaultValue: "Not found") }
    static var unlooked: String { String(localized: "inbox.image.unlooked", defaultValue: "Not looked up yet") }
    static var lookingOne: String { String(localized: "inbox.image.looking_one", defaultValue: "Being looked up") }
    static var lookAgain: String { String(localized: "inbox.image.look_again", defaultValue: "Look again") }
    static var offline: String { String(localized: "inbox.image.offline", defaultValue: "No network connection") }
    static var addAccount: String { String(localized: "inbox.image.add_account", defaultValue: "Add an account") }

    // Words for more songs.
    static var done: String { String(localized: "inbox.image.done", defaultValue: "Done") }
    static var typeName: String { String(localized: "inbox.image.type_name", defaultValue: "Type a name") }
    static var wordsChosen: String { String(localized: "inbox.image.words_chosen", defaultValue: "Words for a song") }
    static var addToList: String { String(localized: "inbox.image.add_to_list", defaultValue: "Add to the list") }
    static var there: String { String(localized: "inbox.image.there", defaultValue: "On the list already") }
    static var byLetter: String { String(localized: "inbox.image.by_letter", defaultValue: "Pick single letters") }
    static var clearWords: String { String(localized: "inbox.bigbang.none", defaultValue: "Clear") }
    static var copyWords: String { String(localized: "inbox.bigbang.copy", defaultValue: "Copy") }
    static var googleSearch: String { String(localized: "inbox.image.google_search", defaultValue: "Search Google") }
    static var yoinSearch: String { String(localized: "inbox.image.yoin_search", defaultValue: "Search in Yoin") }
    static var googleFailed: String { String(localized: "inbox.image.google_failed", defaultValue: "No app here can open a web search") }

    // What was copied in another app and came back (YOI-243).
    static var text: String { String(localized: "inbox.image.text", defaultValue: "Copied text") }
    static func textCame(_ n: Int) -> String { counted("inbox.image.text_came %lld", "Text detected, %lld songs found", n) }
    static var noSongInText: String { String(localized: "inbox.image.no_song", defaultValue: "No songs found in text") }
    static var link: String { String(localized: "inbox.image.link", defaultValue: "Link") }

    static func screenshotFrom(_ app: String) -> String {
        String(format: NSLocalizedString("inbox.image.screenshot_from %@", value: "%@ screenshot", comment: ""), app)
    }
    static func place(_ at: Int, of all: Int) -> String {
        String(format: NSLocalizedString("inbox.image.place %1$lld %2$lld", value: "Picture %1$lld of %2$lld", comment: ""), at, all)
    }
    static func dayCount(_ n: Int) -> String { counted("inbox.day.count %lld", "%lld things", n) }
    static func found(_ n: Int) -> String { counted("inbox.image.found %lld", "%lld songs found", n) }
    static func reviewCount(_ n: Int) -> String { counted("inbox.image.review_count %lld", "%lld to check", n) }
    static func pictures(_ n: Int) -> String { counted("inbox.image.pictures %lld", "%lld pictures", n) }
    static func songs(_ n: Int) -> String { counted("inbox.image.songs %lld", "%lld songs", n) }
    static func doneWith(_ n: Int) -> String { counted("inbox.image.done_with %lld", "Done (%lld songs)", n) }
    static func leftOut(_ n: Int) -> String {
        counted("inbox.image.add_all_left_out %lld", "%lld songs aren't in this account and won't be added", n)
    }

    private static func counted(_ key: String, _ value: String, _ n: Int) -> String {
        String.localizedStringWithFormat(NSLocalizedString(key, value: value, comment: ""), n)
    }
}

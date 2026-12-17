import Foundation

/// The Inbox's screenshots and photos (YOI-97; Android strings_inbox_image.xml, EN and zh-Hans), one place.
/// Generated with the catalog entries; keep the keys in step with Localizable.xcstrings.
enum InboxImageCopy {
    static var kind: String { String(localized: "inbox.kind.image", defaultValue: "Picture") }
    static var filter: String { String(localized: "library.part.images", defaultValue: "Pictures") }
    static var picked: String { String(localized: "inbox.source.picked", defaultValue: "From your photos") }
    static var pasted: String { String(localized: "inbox.source.pasted", defaultValue: "Pasted") }
    static var dropTitle: String { String(localized: "inbox.drop.title", defaultValue: "Drop anything in here") }
    static var dropBody: String { String(localized: "inbox.drop.body", defaultValue: "Screenshots, photos, links and songs you hear. Song names in a screenshot are found for you.") }
    static var dropPaste: String { String(localized: "inbox.drop.paste", defaultValue: "Paste") }
    static var dropPick: String { String(localized: "inbox.drop.pick", defaultValue: "Pick pictures") }
    static var dropListen: String { String(localized: "inbox.drop.listen", defaultValue: "Identify song") }
    static var dropMore: String { String(localized: "inbox.drop.more", defaultValue: "More ways") }
    static var dropKeptFailed: String { String(localized: "inbox.drop.kept_failed", defaultValue: "Couldn't keep that picture.") }
    static var dropNothing: String { String(localized: "inbox.drop.nothing", defaultValue: "Nothing to paste. Copy a picture or a music link first.") }
    static var today: String { String(localized: "inbox.day.today", defaultValue: "Today") }
    static var yesterday: String { String(localized: "inbox.day.yesterday", defaultValue: "Yesterday") }
    static var reading: String { String(localized: "inbox.image.reading", defaultValue: "Reading the words") }
    static var looking: String { String(localized: "inbox.image.looking", defaultValue: "Looking for songs") }
    static var noSong: String { String(localized: "inbox.image.no_song", defaultValue: "No song found") }
    static var noText: String { String(localized: "inbox.image.no_text", defaultValue: "No words in it") }
    static var notRead: String { String(localized: "inbox.image.not_read", defaultValue: "Not read yet") }
    static var screenshot: String { String(localized: "inbox.image.screenshot", defaultValue: "Screenshot") }
    static var photo: String { String(localized: "inbox.image.photo", defaultValue: "Photo") }
    static var open: String { String(localized: "inbox.image.open", defaultValue: "Open picture") }
    static var privacy: String { String(localized: "inbox.image.privacy", defaultValue: "Words are read on this device and never uploaded") }
    static var privacyCloud: String { String(localized: "inbox.image.privacy_cloud", defaultValue: "The words read here go to the AI service you set up") }
    static var googleSearch: String { String(localized: "inbox.image.google_search", defaultValue: "Search Google") }
    static var yoinSearch: String { String(localized: "inbox.image.yoin_search", defaultValue: "Search in Yoin") }
    static var pickClose: String { String(localized: "inbox.image.pick_close", defaultValue: "Close word picking") }
    static var googleFailed: String { String(localized: "inbox.image.google_failed", defaultValue: "No app here can open a web search") }
    static var sectionFound: String { String(localized: "inbox.image.section_found", defaultValue: "Songs in it") }
    static var sectionReview: String { String(localized: "inbox.image.section_review", defaultValue: "Check these") }
    static var sectionReviewBody: String { String(localized: "inbox.image.section_review_body", defaultValue: "The name matches, but it may be another song by that name.") }
    static var sectionNotFound: String { String(localized: "inbox.image.section_not_found", defaultValue: "Not found") }
    static var save: String { String(localized: "inbox.image.save", defaultValue: "Save to library") }
    static var saved: String { String(localized: "inbox.image.saved", defaultValue: "In your library") }
    static var tearOff: String { String(localized: "inbox.image.tear_off", defaultValue: "Not this one") }
    static var torn: String { String(localized: "inbox.image.torn", defaultValue: "Taken off") }
    static var confirm: String { String(localized: "inbox.image.confirm", defaultValue: "That's it") }
    static var fix: String { String(localized: "inbox.image.fix", defaultValue: "Fix") }
    static var elsewhere: String { String(localized: "inbox.image.elsewhere", defaultValue: "Open in Library search") }
    static var fixTitle: String { String(localized: "inbox.image.fix_title", defaultValue: "Pick the right song") }
    static var fixNone: String { String(localized: "inbox.image.fix_none", defaultValue: "Nothing found for these words.") }
    static var tagLive: String { String(localized: "inbox.image.tag_live", defaultValue: "Live") }
    static var tagCover: String { String(localized: "inbox.image.tag_cover", defaultValue: "Cover") }
    static var tagRemix: String { String(localized: "inbox.image.tag_remix", defaultValue: "Remix") }
    static var toolsWords: String { String(localized: "inbox.image.tools_words", defaultValue: "Pick words") }
    static var toolsLens: String { String(localized: "inbox.image.tools_lens", defaultValue: "Look with Google Lens") }
    static var lensFailed: String { String(localized: "inbox.image.lens_failed", defaultValue: "Couldn't hand the picture over.") }
    static var noTextBody: String { String(localized: "inbox.image.no_text_body", defaultValue: "No words in this picture. Google Lens can look at what's in it.") }
    static var failedBody: String { String(localized: "inbox.image.failed_body", defaultValue: "Couldn't read it. Try Read again in the ⋯ menu.") }
    static var clearedBody: String { String(localized: "inbox.image.cleared_body", defaultValue: "What was read is cleared.") }
    static var noneBody: String { String(localized: "inbox.image.none_body", defaultValue: "No song names found in the words.") }
    static var reread: String { String(localized: "inbox.image.reread", defaultValue: "Read again") }
    static var clear: String { String(localized: "inbox.image.clear", defaultValue: "Clear what was read") }
    static var copyText: String { String(localized: "inbox.image.copy_text", defaultValue: "Copy text") }
    static var copied: String { String(localized: "inbox.image.copied", defaultValue: "Copied") }
    static var searchHint: String { String(localized: "inbox.image.search_hint", defaultValue: "Search for a song") }
    static var search: String { String(localized: "inbox.image.search", defaultValue: "Search") }
    static var searchNone: String { String(localized: "inbox.image.search_none", defaultValue: "No songs found") }
    static var noAccount: String { String(localized: "inbox.image.no_account", defaultValue: "Add a music account to search.") }
    static var lookAgain: String { String(localized: "inbox.image.look_again", defaultValue: "Look again") }
    static var more: String { String(localized: "inbox.image.more", defaultValue: "More") }
    static var gone: String { String(localized: "inbox.image.gone", defaultValue: "This picture is no longer in your Inbox.") }
    static var saveFailed: String { String(localized: "inbox.image.save_failed", defaultValue: "Couldn't save it to your library.") }
    static var characters: String { String(localized: "inbox.bigbang.characters", defaultValue: "One by one") }
    static var pickHint: String { String(localized: "inbox.bigbang.hint", defaultValue: "Tap words, or slide across them to join them.") }
    static var pickAll: String { String(localized: "inbox.bigbang.all", defaultValue: "Select all") }
    static var pickNone: String { String(localized: "inbox.bigbang.none", defaultValue: "Clear") }
    static var pickCopy: String { String(localized: "inbox.bigbang.copy", defaultValue: "Copy") }
    static var pickField: String { String(localized: "inbox.bigbang.field", defaultValue: "Words to search") }
    static var pickEmpty: String { String(localized: "inbox.bigbang.empty", defaultValue: "No words read in this picture.") }
    static var shareBody: String { String(localized: "share_inbox.image_body", defaultValue: "Song names in it are found on this device.") }
    static func screenshotFrom(_ app: String) -> String {
        String(format: NSLocalizedString("inbox.image.screenshot_from %@", value: "%@ screenshot", comment: ""), app)
    }
    static func moreSongs(_ n: Int) -> String {
        String(format: NSLocalizedString("inbox.image.more_songs %lld", value: "+%lld", comment: ""), n)
    }
    static func inAccount(_ account: String) -> String {
        String(format: NSLocalizedString("inbox.image.in_account %@", value: "In %@", comment: ""), account)
    }
    static func dayCount(_ n: Int) -> String {
        String.localizedStringWithFormat(NSLocalizedString("inbox.day.count %lld", value: "%lld things", comment: ""), n)
    }
    static func found(_ n: Int) -> String {
        String.localizedStringWithFormat(NSLocalizedString("inbox.image.found %lld", value: "%lld songs found", comment: ""), n)
    }
    static func reviewCount(_ n: Int) -> String {
        String.localizedStringWithFormat(NSLocalizedString("inbox.image.review_count %lld", value: "%lld to check", comment: ""), n)
    }
    static func kept(_ n: Int) -> String {
        String.localizedStringWithFormat(NSLocalizedString("share_inbox.images_kept %lld", value: "%lld pictures kept", comment: ""), n)
    }
}

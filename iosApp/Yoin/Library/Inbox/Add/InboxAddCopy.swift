import Foundation

/// The add panel's words (Android strings_inbox.xml, `inbox_add_*` and `inbox_listen_*`).
enum InboxAddCopy {
    static var button: String { String(localized: "inbox.add.button", defaultValue: "Add") }
    static var takePhoto: String { String(localized: "inbox.add.take_photo", defaultValue: "Take photo") }
    static var photos: String { String(localized: "inbox.add.photos", defaultValue: "Photos") }
    static var audio: String { String(localized: "inbox.add.audio", defaultValue: "Audio") }
    static var viewfinder: String { String(localized: "inbox.add.viewfinder", defaultValue: "Viewfinder") }
    static var save: String { String(localized: "inbox.add.save", defaultValue: "Save") }
    static var results: String { String(localized: "inbox.add.results", defaultValue: "Results") }
    static var cameraDenied: String {
        String(localized: "inbox.add.camera_denied", defaultValue: "Yoin needs the camera to take photos and read codes.")
    }
    static var cameraUnavailable: String {
        String(localized: "inbox.add.camera_unavailable", defaultValue: "The camera isn't available. Another app may be using it.")
    }
    static var field: String { String(localized: "inbox.add.field", defaultValue: "Link or text") }
    static var paste: String { String(localized: "inbox.add.paste", defaultValue: "Paste") }
    static var clipboardEmpty: String { String(localized: "inbox.add.clipboard_empty", defaultValue: "The clipboard is empty.") }
    static var noSong: String { String(localized: "inbox.add.no_song", defaultValue: "No song found") }
    static var fileFailed: String { String(localized: "inbox.add.file_failed", defaultValue: "Couldn't add that file.") }
    static var offline: String { String(localized: "inbox.sheet.barcode_failed", defaultValue: "Couldn't connect. Try again.") }
    static var barcodeNone: String { String(localized: "inbox.sheet.barcode_none", defaultValue: "No album found for this barcode") }

    /// What the mascot says while it listens, one after another.
    static var sayings: [String] {
        [String(localized: "inbox.listen.closer", defaultValue: "Closer to the music"),
         String(localized: "inbox.listen.familiar", defaultValue: "Sounds familiar"),
         String(localized: "inbox.listen.almost", defaultValue: "Almost got it")]
    }
}

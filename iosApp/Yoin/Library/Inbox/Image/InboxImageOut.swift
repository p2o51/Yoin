import ImageIO
import Photos
import UIKit
import UniformTypeIdentifiers

/// An Inbox picture on its way out: into the photo library as it is, or to another app as a copy that doesn't say where or
/// with what it was taken (Android PictureOut, PictureLocation).
enum InboxImageOut {
    /// The picture into the photo library (add-only access). False when it couldn't be.
    @MainActor static func save(_ file: URL, type: String?) async -> Bool {
        guard ShareExport.refused(await PHPhotoLibrary.requestAuthorization(for: .addOnly)) == nil else { return false }
        let name = name(type.flatMap { UTType(mimeType: $0) } ?? .jpeg)
        return await withCheckedContinuation { done in
            PHPhotoLibrary.shared().performChanges({
                let options = PHAssetResourceCreationOptions()
                options.originalFilename = name
                PHAssetCreationRequest.forAsset().addResource(with: .photo, fileURL: file, options: options)
            }, completionHandler: { ok, _ in done.resume(returning: ok) })
        }
    }

    /// The folder the copies are in: one at a time, the next one takes the last one's place.
    static var folder: URL { FileManager.default.temporaryDirectory.appendingPathComponent("inbox-picture-out", isDirectory: true) }

    /// A copy of [file] for another app. Nil when it couldn't be made.
    static func handOut(_ file: URL) async -> URL? {
        await Task.detached(priority: .userInitiated) {
            guard let data = try? Data(contentsOf: file), let (plain, type) = plain(data) else { return nil }
            try? FileManager.default.removeItem(at: folder)
            let own = folder.appendingPathComponent(UUID().uuidString, isDirectory: true)
            let out = own.appendingPathComponent(name(type))
            do {
                try FileManager.default.createDirectory(at: own, withIntermediateDirectories: true)
                try plain.write(to: out)
                return out
            } catch { return nil }
        }.value
    }

    /// [data] without what was noted in it, but for the way it is up. Not one that can be taken apart: painted anew.
    static func plain(_ data: Data) -> (Data, UTType)? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil), CGImageSourceGetCount(source) > 0 else { return nil }
        if let type = CGImageSourceGetType(source), let kind = UTType(type as String), [.jpeg, .png, .heic].contains(kind) {
            let out = NSMutableData()
            let notes = CGImageMetadataCreateMutable()
            let own = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any]
            if let up = own?[kCGImagePropertyOrientation] as? Int, up != 1 {
                CGImageMetadataSetValueMatchingImageProperty(notes, kCGImagePropertyTIFFDictionary, kCGImagePropertyTIFFOrientation, up as CFNumber)
            }
            let options = [kCGImageDestinationMetadata: notes, kCGImageDestinationMergeMetadata: false] as CFDictionary
            if let to = CGImageDestinationCreateWithData(out, type, 1, nil), CGImageDestinationCopyImageSource(to, source, options, nil),
               !tells(out as Data) {
                return (out as Data, kind)
            }
        }
        // `jpegData` writes no notes of its own.
        return UIImage(data: data)?.jpegData(compressionQuality: 0.95).map { ($0, .jpeg) }
    }

    /// It still says where it was taken, or with what.
    static func tells(_ data: Data) -> Bool {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let own = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any] else { return false }
        let tiff = own[kCGImagePropertyTIFFDictionary] as? [CFString: Any]
        let exif = own[kCGImagePropertyExifDictionary] as? [CFString: Any]
        return own[kCGImagePropertyGPSDictionary] != nil || tiff?[kCGImagePropertyTIFFModel] != nil || exif?[kCGImagePropertyExifDateTimeOriginal] != nil
    }

    private static func name(_ type: UTType) -> String {
        let form = DateFormatter()
        form.locale = Locale(identifier: "en_US_POSIX")
        form.dateFormat = "yyyyMMdd-HHmmss"
        return "Yoin-\(form.string(from: .now)).\(type.preferredFilenameExtension ?? "jpg")"
    }
}

/// The listener away from the page: in another app, or in the system's sheet, where the Google app's own row takes the
/// picture (Google Lens has no door of its own on iOS). What was copied there is known by the clipboard having changed since.
@MainActor
struct ImageLensTrip {
    private var left: Int?
    /// The system's sheet is up with the picture: they may come and go while it is.
    private(set) var sheet = false
    /// The clipboard as it is: how often it changed, and whether there are words on it. Neither asks for leave to paste.
    var clipboard: () -> (changes: Int, words: Bool) = {
        (UIPasteboard.general.changeCount, UIPasteboard.general.hasStrings || UIPasteboard.general.hasURLs)
    }

    var away: Bool { left != nil }

    mutating func leaves(sheet: Bool = false) {
        if left == nil { left = clipboard().changes }
        if sheet { self.sheet = true }
    }

    /// True, once, when words or a link were copied since they left. `closed`: the sheet has gone.
    mutating func back(closed: Bool = false) -> Bool {
        if closed { sheet = false }
        guard let was = left else { return false }
        let now = clipboard()
        left = sheet ? now.changes : nil
        return now.changes != was && now.words
    }
}

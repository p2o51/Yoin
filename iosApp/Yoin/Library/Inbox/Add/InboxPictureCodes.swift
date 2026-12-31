import CoreImage
import Foundation
import ImageIO
import UIKit
import Vision
import YoinShared

/// A code Yoin has a use for, in a picture or in the viewfinder (Android InboxPictureCode).
enum InboxPictureCode: Hashable, Sendable {
    /// A Yoin tide code: the song or the album it names (`TideCodes.link`).
    case tide(Int64)
    /// An album's EAN / UPC, looked up on MusicBrainz.
    case barcode(String)
    /// A QR code with a music link in it (all it says), kept as the link pasted would be.
    case link(String)

    /// The code among [values] (what the scanner read, and whether each was a QR code) that Yoin has a use for: an album's
    /// barcode, else a QR code with a link Yoin keeps. A QR code that says anything else is no code.
    static func of(_ values: [(text: String, qr: Bool)]) -> InboxPictureCode? {
        for (text, qr) in values where !qr {
            let digits = String(text.unicodeScalars.filter { ("0"..."9").contains(Character($0)) }.map(Character.init))
            if [8, 12, 13].contains(digits.count) { return .barcode(digits) }
        }
        return values.first { $0.qr && holdsMusicLink($0.text) }
            .map { .link($0.text.trimmingCharacters(in: .whitespacesAndNewlines)) }
    }

    static func holdsMusicLink(_ text: String) -> Bool {
        OpenInLink.findFirst(text) != nil || NavidromeShares.find(text) != nil
    }

    static let symbologies: [VNBarcodeSymbology] = [.ean13, .ean8, .upce, .qr]
}

/// A picture on its way into the Inbox: its bytes as they came, and what the panel draws of it.
struct InboxShotPicture: Sendable, Equatable {
    let id = UUID()
    var data: Data
    var image: UIImage

    static func == (a: InboxShotPicture, b: InboxShotPicture) -> Bool { a.id == b.id }

    /// [data] opened, drawn at most [side] on its long side; nil when it is no picture.
    static func open(_ data: Data, side: Int = InboxPictureReader.maxSide) async -> InboxShotPicture? {
        await Task.detached(priority: .userInitiated) {
            InboxPictureReader.upright(data, side: side).map { InboxShotPicture(data: data, image: UIImage(cgImage: $0)) }
        }.value
    }
}

/// Reads the codes in a still picture, on the device (Android InboxPictureCodes): a tide code first, then an album's
/// barcode or a QR code with a music link. A picture that can't be opened reads as no code.
enum InboxPictureReader {
    /// A barcode reads fine at this size, and memory stays small.
    static let maxSide = 1600

    static func code(in data: Data) async -> InboxPictureCode? {
        await Task.detached(priority: .userInitiated) {
            guard let image = upright(data, side: maxSide) else { return nil }
            if let id = tide(in: image) { return .tide(id) }
            let request = VNDetectBarcodesRequest()
            request.symbologies = InboxPictureCode.symbologies
            #if targetEnvironment(simulator)
            // The simulator has no neural engine: the newest revision doesn't load there.
            request.revision = VNDetectBarcodesRequestRevision1
            #endif
            guard (try? VNImageRequestHandler(cgImage: image).perform([request])) != nil else { return nil }
            return InboxPictureCode.of((request.results ?? []).compactMap { r in
                r.payloadStringValue.map { ($0, r.symbology == .qr) }
            })
        }.value
    }

    /// The tide code in [data] alone; nil for none, or for no picture.
    static func tide(in data: Data) async -> Int64? {
        await Task.detached(priority: .userInitiated) { upright(data, side: maxSide).flatMap { tide(in: $0) } }.value
    }

    /// The tide code in [image], when it names something this Yoin knows (one of a later kind reads as none).
    static func tide(in image: CGImage) -> Int64? {
        guard let gray = gray(image, side: maxSide), let read = TideCode.shared.decode(image: gray),
              TideCodeContent.companion.read(id: read.id) != nil else { return nil }
        return read.id
    }

    /// The picture in [data] the right way up, at most [side] on its long side.
    static func upright(_ data: Data, side: Int) -> CGImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        return CGImageSourceCreateThumbnailAtIndex(source, 0, [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: side,
        ] as CFDictionary)
    }

    /// Its brightness alone, as the shared tide reader takes it.
    static func gray(_ image: CGImage, side: Int) -> TideGray? {
        let scale = min(1, Double(side) / Double(max(image.width, image.height, 1)))
        let w = max(Int(Double(image.width) * scale), 1), h = max(Int(Double(image.height) * scale), 1)
        var luma = [UInt8](repeating: 0, count: w * h)
        guard let context = CGContext(data: &luma, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w,
                                      space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue)
        else { return nil }
        context.interpolationQuality = .medium
        context.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        return gray(luma, width: w, height: h)
    }

    static func gray(_ luma: [UInt8], width: Int, height: Int) -> TideGray {
        IosTideCodes.companion.gray(luma: Data(luma), width: Int32(width), height: Int32(height))
    }
}

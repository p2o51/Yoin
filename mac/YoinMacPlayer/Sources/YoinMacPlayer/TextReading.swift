import Foundation
import ImageIO
import UniformTypeIdentifiers
import Vision

// The Inbox's pictures on the Mac (YOI-97 on desktop): the words in a screenshot read on this Mac with Vision (on the
// device, nothing generated, nothing uploaded), word breaks for 选词 from macOS's own ICU tokenizer, and pictures the
// JVM can't open (HEIC) turned into a JPEG with ImageIO. All calls block their caller, which must not be the main
// thread. Strings come back as UTF-8 the caller frees with yoin_free.

/// Reads the text in the picture at [path] with Vision's accurate recognizer in [languages] (comma-separated BCP 47
/// tags, most wanted first). With more than one, Vision detects each line's language itself, in one pass (as the iPhone
/// reads): forced passes per script, merged, let a Korean pass write Chinese lines as Hangul. No language correction:
/// it "corrects" names and titles into dictionary words. Returns JSON:
/// {"width":w,"height":h,"lines":[{"text":…,"left":…,"top":…,"right":…,"bottom":…,"confidence":…}]} in the picture's
/// pixels, top-left origin, the picture's orientation applied. nil when the picture can't be opened or Vision fails
/// (yoin_mk_last_message says why).
@_cdecl("yoin_text_read")
public func yoin_text_read(_ path: UnsafePointer<CChar>?, _ languages: UnsafePointer<CChar>?) -> UnsafeMutablePointer<CChar>? {
    guard let path else { return nil }
    let url = URL(fileURLWithPath: String(cString: path))
    let langs = languages.map { String(cString: $0) }?
        .split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty } ?? []
    guard let image = orientedImage(url, maxPixel: 4096) else {
        say("text read: can't open the picture")
        return nil
    }
    let width = image.width, height = image.height
    let request = textRequest(langs)
    do {
        try VNImageRequestHandler(cgImage: image, options: [:]).perform([request])
    } catch {
        say("text read failed: \(error.localizedDescription)")
        return nil
    }
    var lines: [[String: Any]] = []
    for observation in request.results ?? [] {
        guard let best = observation.topCandidates(1).first else { continue }
        let box = observation.boundingBox // normalized, bottom-left origin
        lines.append([
            "text": best.string,
            "left": Int((box.minX * CGFloat(width)).rounded()),
            "top": Int(((1 - box.maxY) * CGFloat(height)).rounded()),
            "right": Int((box.maxX * CGFloat(width)).rounded()),
            "bottom": Int(((1 - box.minY) * CGFloat(height)).rounded()),
            "confidence": Double(best.confidence),
        ])
    }
    let result: [String: Any] = ["width": width, "height": height, "lines": lines]
    guard let data = try? JSONSerialization.data(withJSONObject: result),
          let json = String(data: data, encoding: .utf8) else { return nil }
    return strdup(json)
}

/// Vision's accurate recognizer for [languages]: one pass that detects the language when given several (or none).
func textRequest(_ languages: [String]) -> VNRecognizeTextRequest {
    let request = VNRecognizeTextRequest()
    request.recognitionLevel = .accurate
    request.usesLanguageCorrection = false
    request.automaticallyDetectsLanguage = languages.count != 1
    if !languages.isEmpty { request.recognitionLanguages = languages }
    return request
}

/// The languages Vision's accurate recognizer reads on this Mac, comma-separated.
@_cdecl("yoin_text_languages")
public func yoin_text_languages() -> UnsafeMutablePointer<CChar>? {
    let request = VNRecognizeTextRequest()
    request.recognitionLevel = .accurate
    let langs = (try? request.supportedRecognitionLanguages()) ?? []
    return strdup(langs.joined(separator: ","))
}

/// Where macOS's word tokenizer (CFStringTokenizer: ICU's dictionaries, as Android's BreakIterator) cuts [text] in
/// [language] (a BCP 47 tag; empty for none): "start,end" per piece in UTF-16 units, one per line, gaps included as
/// pieces of their own, as ICU's BreakIterator gives them.
@_cdecl("yoin_text_words")
public func yoin_text_words(_ text: UnsafePointer<CChar>?, _ language: UnsafePointer<CChar>?) -> UnsafeMutablePointer<CChar>? {
    let string = text.map { String(cString: $0) } ?? ""
    let tag = language.map { String(cString: $0) } ?? ""
    let ns = string as NSString
    let locale = tag.isEmpty ? Locale(identifier: "en_US_POSIX") : Locale(identifier: tag)
    guard let tokenizer = CFStringTokenizerCreate(
        nil, ns as CFString, CFRange(location: 0, length: ns.length), kCFStringTokenizerUnitWordBoundary, locale as CFLocale
    ) else { return strdup("") }
    var pieces: [String] = []
    var at = 0
    while CFStringTokenizerAdvanceToNextToken(tokenizer).rawValue != 0 {
        let range = CFStringTokenizerGetCurrentTokenRange(tokenizer)
        if range.location > at { pieces.append("\(at),\(range.location)") }
        pieces.append("\(range.location),\(range.location + range.length)")
        at = range.location + range.length
    }
    if at < ns.length { pieces.append("\(at),\(ns.length)") }
    return strdup(pieces.joined(separator: "\n"))
}

/// Writes the picture at [path] (any format ImageIO opens: HEIC, HEIF, TIFF, RAW…) as a JPEG at [outPath], its
/// orientation applied, its longer side at most [maxPixel]. 0 when written, -1 when it can't be opened, -2 when it
/// can't be written.
@_cdecl("yoin_image_to_jpeg")
public func yoin_image_to_jpeg(_ path: UnsafePointer<CChar>?, _ outPath: UnsafePointer<CChar>?, _ maxPixel: Int32) -> Int32 {
    guard let path, let outPath else { return -1 }
    guard let image = orientedImage(URL(fileURLWithPath: String(cString: path)), maxPixel: Int(maxPixel)) else {
        say("image: can't open the picture")
        return -1
    }
    let out = URL(fileURLWithPath: String(cString: outPath))
    guard let dest = CGImageDestinationCreateWithURL(out as CFURL, UTType.jpeg.identifier as CFString, 1, nil) else { return -2 }
    CGImageDestinationAddImage(dest, image, [kCGImageDestinationLossyCompressionQuality: 0.9] as CFDictionary)
    return CGImageDestinationFinalize(dest) ? 0 : -2
}

/// The picture at [url], upright (its EXIF orientation applied), its longer side at most [maxPixel].
private func orientedImage(_ url: URL, maxPixel: Int) -> CGImage? {
    guard let source = CGImageSourceCreateWithURL(url as CFURL, nil), CGImageSourceGetCount(source) > 0 else { return nil }
    let options: [CFString: Any] = [
        kCGImageSourceCreateThumbnailFromImageAlways: true,
        kCGImageSourceCreateThumbnailWithTransform: true,
        kCGImageSourceThumbnailMaxPixelSize: max(maxPixel, 1),
        kCGImageSourceShouldCacheImmediately: true,
    ]
    return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary)
}

#if DEBUG
import AVFAudio
import SwiftUI
import UIKit
import YoinShared

/// Debug: the add panel without a camera, a service or a song playing. `-inboxCameraDemo page|album|link|tide|tidenone|
/// tidefailed|failed|denied|unavailable` draws what the viewfinder shows and what it comes to rest on (`page`: a gig poster, nothing to take hold
/// of; `tide`: a share card on a phone; `interrupted`: something else has it for a while); `-inboxSongsDemo found|none|failed|sent` is what the words on it,
/// or typed ones, name; `-inboxSheetDemo shot` has taken the photo already. Release builds have none of it.
@MainActor
enum InboxAddDemo {
    static var cameraMode: String? { UserDefaults.standard.string(forKey: "inboxCameraDemo") }
    static var songsMode: String? { UserDefaults.standard.string(forKey: "inboxSongsDemo") }

    static var camera: InboxCameraDoor? {
        guard let mode = cameraMode else { return nil }
        return InboxCameraDoor(access: { mode == "denied" ? .denied : mode == "unavailable" ? .unavailable : .granted },
                               ask: { true }, make: { InboxStillCamera(mode) })
    }

    /// `-inboxSheetDemo`'s ways in, in the panel.
    static func open(_ demo: String, _ model: InboxAddModel) {
        model.open(demo == "identify" ? .identify : demo == "camera" || demo == "shot" ? .image : demo == "field" ? .text : .add)
        switch demo {
        case "barcode", "barcodefailed": model.onBarcode(barcode)
        case "paste", "pastefield", "pastebad", "pastelist": model.pasteIn(InboxDemo.paste?.text)
        case "words":
            model.typed = "Low Tide Static - Kiri Ono"
            model.submit()
        case "photo":
            guard let data = scene("page", size: CGSize(width: 1500, height: 1500)).jpegData(compressionQuality: 0.9) else { return }
            model.takePictures([data])
        case "shot": Task { if let shot = await InboxStillCamera(cameraMode ?? "page").take() { model.onPhoto(shot) } }
        default: break
        }
    }

    static let barcode = "0724385522925"
    static let link = "https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa"
    /// A song's tide code, and where the still camera's card has it (0…1 across the picture).
    static let tide = TideCodeContent(kind: .song, number: 4242).id
    private static let tideAt = CGRect(x: 0.27, y: 0.55, width: 0.34, height: 0.34 * 44 / 211.7)
    private static func isTide(_ mode: String) -> Bool { mode.hasPrefix("tide") }

    /// What the still camera comes to rest on.
    static func sighting(_ mode: String) -> InboxSighting? {
        let code: InboxPictureCode, at: CGRect
        switch mode {
        case "album", "failed": (code, at) = (.barcode(barcode), CGRect(x: 0.28, y: 0.38, width: 0.44, height: 0.24))
        case "link": (code, at) = (.link(link), CGRect(x: 0.28, y: 0.38, width: 0.44, height: 0.24))
        case _ where isTide(mode): (code, at) = (.tide(tide), tideAt)
        default: return nil
        }
        return InboxSighting(code: code, corners: [CGPoint(x: at.minX, y: at.minY), CGPoint(x: at.maxX, y: at.minY),
                                                   CGPoint(x: at.maxX, y: at.maxY), CGPoint(x: at.minX, y: at.maxY)])
    }

    /// The panel's doors with the demo's answers behind them, whatever the network is.
    static func doors() -> InboxAddModel.Doors {
        var doors = InboxAddModel.Doors()
        guard cameraMode != nil || songsMode != nil else { return doors }
        doors.barcode = { code in
            try await Task.sleep(for: .milliseconds(700))
            if UserDefaults.standard.string(forKey: "inboxCameraDemo") == "failed" { throw URLError(.notConnectedToInternet) }
            return code == "0724385522925"
                ? BarcodeRelease(title: "OK Computer", artist: "Radiohead", year: 1997, trackCount: 12, coverUrl: nil) : nil
        }
        doors.readLink = { _ in
            try? await Task.sleep(for: .milliseconds(700))
            return MusicLinkMetadata(kind: .album, title: "Low Tide Static", artist: "Kiri Ono")
        }
        doors.tideItem = { _ in
            try await Task.sleep(for: .milliseconds(700))
            if cameraMode == "tidefailed" { throw TideCodes.Unreached() }
            return cameraMode == "tidenone" ? nil
                : TideCodes.Item(url: "https://music.apple.com/jp/song/4242",
                                 metadata: MusicLinkMetadata(kind: .track, title: InboxDemo.tide.title, artist: InboxDemo.tide.artist))
        }
        return doors
    }

    static var looker: InboxLooker? {
        guard let mode = songsMode else { return nil }
        var looker = InboxLooker()
        looker.names = InboxNameReader(device: { nil }, cloud: { mode == "sent" ? InboxDemoNames() : nil })
        looker.finder.accounts = { [InboxAccount(id: "demo", provider: "subsonic", name: "Demo")] }
        looker.finder.search = { _, query in
            try await Task.sleep(for: .milliseconds(450))
            if mode == "failed" { throw URLError(.notConnectedToInternet) }
            if mode == "none" { return [] }
            return songs.filter { query.localizedCaseInsensitiveContains($0.0) }.map { title, artist in
                ImageSearchHit(profileId: "demo", provider: "subsonic", mediaId: title, title: title, artist: artist, album: nil,
                               artworkUrl: nil, coverKey: nil, durationSec: nil)
            }
        }
        return looker
    }

    static let songs = [("Low Tide Static", "Kiri Ono"), ("Paper Lanterns", "Kite Season"), ("Night Ferry", "Marlow Vane")]

    /// A gig poster, or a record's back with its barcode: what the still camera looks at.
    static func scene(_ mode: String, size: CGSize) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).image { ctx in
            let w = size.width, h = size.height
            UIColor(red: 0.52, green: 0.45, blue: 0.40, alpha: 1).setFill()
            ctx.fill(CGRect(origin: .zero, size: size))
            if isTide(mode) { return card(size) }
            let paper = CGRect(x: w * 0.13, y: h * 0.09, width: w * 0.74, height: h * 0.82)
            UIColor(red: 0.95, green: 0.92, blue: 0.85, alpha: 1).setFill()
            UIBezierPath(roundedRect: paper, cornerRadius: w * 0.012).fill()
            let ink = UIColor(red: 0.13, green: 0.14, blue: 0.22, alpha: 1)
            func say(_ text: String, _ y: CGFloat, _ height: CGFloat, _ weight: UIFont.Weight = .semibold) {
                let style = NSMutableParagraphStyle()
                style.alignment = .center
                (text as NSString).draw(in: CGRect(x: paper.minX, y: paper.minY + paper.height * y, width: paper.width, height: height * 1.4),
                                        withAttributes: [.font: UIFont.systemFont(ofSize: height, weight: weight), .foregroundColor: ink,
                                                         .paragraphStyle: style])
            }
            if mode == "page" {
                UIColor(red: 0.86, green: 0.36, blue: 0.27, alpha: 1).setFill()
                UIBezierPath(ovalIn: CGRect(x: w * 0.36, y: h * 0.15, width: w * 0.28, height: w * 0.28)).fill()
                for (i, song) in songs.enumerated() { say("\(song.0) - \(song.1)", 0.52 + 0.13 * CGFloat(i), h * 0.036) }
            } else {
                let box = CGRect(x: w * 0.30, y: h * 0.40, width: w * 0.40, height: h * 0.20)
                UIColor.white.setFill()
                ctx.fill(box.insetBy(dx: -w * 0.02, dy: -h * 0.02))
                ink.setFill()
                let bars = InboxDemoBarcode.ean13(barcode)
                let unit = box.width / CGFloat(bars.count)
                for (i, on) in bars.enumerated() where on {
                    ctx.fill(CGRect(x: box.minX + CGFloat(i) * unit, y: box.minY, width: unit, height: box.height))
                }
                say("LIVE IN TOKYO", 0.12, h * 0.04, .bold)
            }
        }
    }
}

extension InboxAddDemo {
    /// A phone with a share card on it.
    private static func card(_ size: CGSize) {
        let w = size.width, h = size.height
        UIColor(white: 0.07, alpha: 1).setFill()
        UIBezierPath(roundedRect: CGRect(x: w * 0.17, y: h * 0.06, width: w * 0.66, height: h * 1.1), cornerRadius: w * 0.07).fill()
        UIColor(red: 0.87, green: 0.91, blue: 1, alpha: 1).setFill()
        UIRectFill(CGRect(x: w * 0.19, y: h * 0.2, width: w * 0.62, height: h * 0.47))
        let ink = UIColor(red: 0.15, green: 0.19, blue: 0.4, alpha: 1)
        for (i, line) in ["The tide goes out", "and leaves the", "radio on"].enumerated() {
            (line as NSString).draw(at: CGPoint(x: w * 0.27, y: h * (0.25 + 0.075 * CGFloat(i))),
                                    withAttributes: [.font: UIFont.systemFont(ofSize: w * 0.055, weight: .semibold), .foregroundColor: ink])
        }
        let at = CGRect(x: tideAt.minX * w, y: tideAt.minY * h, width: tideAt.width * w, height: tideAt.height * h)
        let code = UIBezierPath(cgPath: TideCodeShape(id: tide).path(in: at).cgPath)
        code.usesEvenOddFillRule = true
        ink.setFill()
        code.fill()
    }
}

/// A cloud model that names what the poster says (`sent`).
private struct InboxDemoNames: SongNameModel {
    func answer(instructions: String, userPrompt: String, prompt: String) async -> SongNameAnswer? {
        .names(await InboxAddDemo.songs.map { SongNameGuess(title: $0.0, artist: $0.1, album: nil) })
    }
}

/// EAN-13's bars, so that the demo's record can be read by the real reader.
enum InboxDemoBarcode {
    static func ean13(_ code: String) -> [Bool] {
        let d = code.compactMap(\.wholeNumberValue)
        guard d.count == 13 else { return [] }
        let l = ["0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011"]
        let parity = ["LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG", "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL"]
        func r(_ n: Int) -> String { String(l[n].map { $0 == "0" ? "1" : "0" }) }
        var out = "101"
        for (i, p) in parity[d[0]].enumerated() { out += p == "L" ? l[d[i + 1]] : String(r(d[i + 1]).reversed()) }
        out += "01010"
        for i in 7..<13 { out += r(d[i]) }
        return (out + "101").map { $0 == "1" }
    }
}

/// A drawn picture in the camera's place.
@MainActor
final class InboxStillCamera: InboxCameraSource {
    var onSighting: (InboxSighting?) -> Void = { _ in }
    var onLit: () -> Void = {}
    var onAway: (Bool) -> Void = { _ in }
    private let mode: String
    private var task: Task<Void, Never>?

    init(_ mode: String) { self.mode = mode }

    var view: AnyView {
        AnyView(GeometryReader { geo in
            Image(uiImage: InboxAddDemo.scene(self.mode, size: CGSize(width: 1200, height: 1200)))
                .resizable().scaledToFill().frame(width: geo.size.width, height: geo.size.height).clipped()
        })
    }

    func start() {
        task = Task {
            try? await Task.sleep(for: .milliseconds(180))
            guard !Task.isCancelled else { return }
            onLit()
            if self.mode == "interrupted" {
                try? await Task.sleep(for: .seconds(3))
                guard !Task.isCancelled else { return }
                onAway(true)
                try? await Task.sleep(for: .seconds(4))
                guard !Task.isCancelled else { return }
                onAway(false)
                try? await Task.sleep(for: .milliseconds(180))
                if !Task.isCancelled { onLit() }
            }
            guard let seen = InboxAddDemo.sighting(self.mode) else { return }
            try? await Task.sleep(for: .milliseconds(1100))
            guard !Task.isCancelled else { return }
            onSighting(seen)
        }
    }

    func stop() { task?.cancel() }
    func resume() {}

    func take() async -> InboxShotPicture? {
        let image = InboxAddDemo.scene(mode, size: CGSize(width: 1500, height: 1500))
        try? await Task.sleep(for: .milliseconds(250))
        return image.jpegData(compressionQuality: 0.9).map { InboxShotPicture(data: $0, image: image) }
    }
}
#endif

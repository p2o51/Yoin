#if DEBUG
import Foundation
import UIKit
import os

/// What a `PlexFake` has: made-up artists, albums, songs and playlists, as the server's own JSON.
final class PlexFakeLibrary: @unchecked Sendable {
    struct Artist: Sendable { var key, name, sort: String }
    struct Album: Sendable { var key, title, artist: String; var year, added, plays: Int }
    struct Song: Sendable {
        var key: String
        var title: String?
        var album: String?
        var number: Int
        var durationMs: Int
        var plays = 0
        var codec = "wav"
        var by: String?
        var explicitDisc = 1
    }
    struct Playlist: Sendable { var key, title: String; var songs: [String]; var smart = false }

    let artists: [Artist]
    let albums: [Album]
    let songs: [Song]
    let playlists: [Playlist]
    /// The words by stream key; a song has stream "s<key>" when it is here.
    let words: [String: String]
    private let ratings: OSAllocatedUnfairLock<[String: Double]>

    init(artists: [Artist], albums: [Album], songs: [Song], playlists: [Playlist], words: [String: String], ratings: [String: Double]) {
        self.artists = artists
        self.albums = albums
        self.songs = songs
        self.playlists = playlists
        self.words = words
        self.ratings = .init(initialState: ratings)
    }

    func rating(_ key: String) -> Double? { ratings.withLock { $0[key] } }
    /// Below 0 clears it, as Plex takes it.
    func rate(_ key: String, _ rating: Double?) { ratings.withLock { $0[key] = rating.flatMap { $0 < 0 ? nil : $0 } } }
    func song(_ key: String) -> Song? { songs.first { $0.key == key } }
    func has(_ key: String) -> Bool { item(key, full: false) != nil }
    func partKey(_ s: Song) -> String { "/library/parts/\(s.key)/1700000000/file.\(s.codec == "alac" ? "m4a" : s.codec)" }

    func sound(_ s: Song) -> Data { PlexFakeSound.wav(ms: s.durationMs, seed: Int(s.key) ?? 0) }

    func item(_ key: String, full: Bool) -> String? {
        if let s = song(key) { return json(s, full: full) }
        if let a = albums.first(where: { $0.key == key }) { return json(a) }
        return artists.first { $0.key == key }.map(json)
    }

    func json(_ a: Artist) -> String {
        Self.object([("ratingKey", a.key), ("type", "artist"), ("title", a.name), ("titleSort", a.sort), ("librarySectionID", 3),
                     ("thumb", "/library/metadata/\(a.key)/thumb/1700000000"), ("userRating", rating(a.key))])
    }

    func json(_ a: Album) -> String {
        Self.object([("ratingKey", a.key), ("type", "album"), ("title", a.title), ("parentRatingKey", a.artist),
                     ("parentTitle", artists.first { $0.key == a.artist }?.name), ("year", a.year),
                     ("thumb", "/library/metadata/\(a.key)/thumb/1700000000"), ("leafCount", songs.filter { $0.album == a.key }.count),
                     ("addedAt", a.added), ("viewCount", a.plays), ("lastViewedAt", a.plays > 0 ? 1_700_000_000 + a.plays : nil),
                     ("userRating", rating(a.key)), ("librarySectionID", 3)])
    }

    func json(_ s: Song) -> String { json(s, full: false) }

    func json(_ s: Song, full: Bool) -> String {
        let album = albums.first { $0.key == s.album }
        let artist = artists.first { $0.key == album?.artist }
        var streams = Self.object([("streamType", 2), ("codec", s.codec), ("samplingRate", 44_100), ("bitDepth", 16), ("channels", 2)])
        if words["s\(s.key)"] != nil {
            streams += "," + Self.object([("streamType", 4), ("codec", "lrc"), ("format", "lrc"), ("timed", "1"),
                                          ("key", "/library/streams/s\(s.key)")])
        }
        let part = Self.object([("key", partKey(s)), ("size", PlexFakeSound.wavSize(ms: s.durationMs)), ("container", s.codec),
                                ("file", "/music/\(s.title ?? "07 Untitled Take").\(s.codec)")])
            .dropLast() + (full ? #","Stream":[\#(streams)]}"# : "}")
        let media = Self.object([("bitrate", 705), ("audioChannels", 2), ("container", s.codec), ("audioCodec", s.codec)])
            .dropLast() + #","Part":[\#(part)]}"#
        return Self.object([
            ("ratingKey", s.key), ("type", "track"), ("title", s.title), ("index", s.number), ("parentIndex", s.explicitDisc),
            ("originalTitle", s.by), ("parentRatingKey", album?.key), ("parentTitle", album?.title), ("grandparentRatingKey", artist?.key),
            ("grandparentTitle", artist?.name), ("parentThumb", album.map { "/library/metadata/\($0.key)/thumb/1700000000" }),
            ("duration", s.durationMs), ("userRating", rating(s.key)), ("viewCount", s.plays), ("guid", "plex://track/\(s.key)"),
            ("lastViewedAt", s.plays > 0 ? 1_700_000_000 + s.plays : nil), ("librarySectionID", 3),
        ]).dropLast() + #","Media":[\#(media)]}"#
    }

    func json(_ p: Playlist) -> String {
        Self.object([("ratingKey", p.key), ("type", "playlist"), ("title", p.title), ("playlistType", "audio"),
                     ("leafCount", p.songs.count), ("smart", p.smart ? "1" : "0"), ("composite", "/playlists/\(p.key)/composite/1700000000"),
                     ("duration", p.songs.compactMap { song($0)?.durationMs }.reduce(0, +))])
    }

    private static func object(_ fields: [(String, Any?)]) -> String {
        let known = fields.compactMap { name, value in value.map { (name, $0) } }
        let data = try! JSONSerialization.data(withJSONObject: Dictionary(uniqueKeysWithValues: known))
        return String(decoding: data, as: UTF8.self)
    }

    /// Two artists, three albums, a playlist; songs a few seconds long.
    static var small: PlexFakeLibrary {
        PlexFakeLibrary(
            artists: [.init(key: "251", name: "The Lanterns", sort: "Lanterns"), .init(key: "252", name: "Mira Vale", sort: "Vale")],
            albums: [.init(key: "265", title: "Harbour", artist: "251", year: 2014, added: 1_681_152_176, plays: 9),
                     .init(key: "266", title: "Low Season", artist: "251", year: 2018, added: 1_681_152_177, plays: 0),
                     .init(key: "267", title: "Vale", artist: "252", year: 2021, added: 1_681_152_178, plays: 0)],
            songs: [.init(key: "301", title: "Low Tide", album: "265", number: 1, durationMs: 6000, plays: 4),
                    .init(key: "302", title: "High Water", album: "265", number: 2, durationMs: 8000, by: "The Lanterns feat. Mira Vale"),
                    .init(key: "303", title: "Old Rope", album: "265", number: 3, durationMs: 6000, codec: "opus"),
                    .init(key: "304", title: nil, album: nil, number: -1, durationMs: 6000)],
            playlists: [.init(key: "900", title: "Evening", songs: ["302", "301"])],
            words: ["s301": "[00:01.00]The tide goes out\n[00:05.00]The tide comes in\n"], ratings: ["301": 7, "265": 8])
    }

    /// Enough of a library to look at.
    static var demo: PlexFakeLibrary {
        let artists = ["The Lanterns", "Mira Vale", "Cobalt Harbor", "Ten Paper Boats", "Sundial Club", "Ana Whitlow"]
        let titles = [["Harbour", "Low Season"], ["Vale", "Letters to Winter"], ["Night Ferry", "Signal & Salt"], ["Fold Here"],
                      ["Half Past Noon", "Long Shadows"], ["Kitchen Songs", "Moth Weather"]]
        let songs = ["Low Tide", "High Water", "Old Rope", "Glass Weather", "A Map of Rain", "Slow Lamp", "Northbound", "Second Coat"]
        var a: [Artist] = [], b: [Album] = [], s: [Song] = []
        for (i, name) in artists.enumerated() {
            a.append(.init(key: "\(201 + i)", name: name, sort: name.hasPrefix("The ") ? String(name.dropFirst(4)) : name))
            for title in titles[i] {
                let key = 300 + b.count
                b.append(.init(key: "\(key)", title: title, artist: "\(201 + i)", year: 2008 + (b.count * 7) % 17,
                               added: 1_780_000_000 + ((b.count * 5) % 11) * 86_400, plays: (b.count * 3) % 7))
                for n in 0..<8 {
                    let ms = 150_000 + ((n * 37 + b.count * 53) % 110) * 1000
                    let title = songs[(n + b.count * 3) % songs.count]
                    s.append(.init(key: "\(key * 10 + n)", title: title, album: "\(key)", number: n + 1, durationMs: ms,
                                   plays: (n * b.count) % 5, codec: b.count == 3 ? "opus" : "wav"))
                }
            }
        }
        let lines = ["The harbour lights go out in rows", "One for the boat, one for the bell", "Nobody saw which way it goes",
                     "Nobody ever asks to tell", "Hold the lamp a little lower", "Let the water find the stair",
                     "Every year it comes in slower", "Every year I'm waiting there"]
        let words = (0..<24).map { (i: Int) -> String in
            let at = i * 6 + 4
            return String(format: "[%02d:%02d.00]", at / 60, at % 60) + lines[i % lines.count]
        }.joined(separator: "\n")
        return PlexFakeLibrary(
            artists: a, albums: b, songs: s,
            playlists: [.init(key: "900", title: "Evening", songs: s.enumerated().filter { $0.offset % 9 == 0 }.map(\.element.key)),
                        .init(key: "901", title: "Recently Added", songs: s.suffix(12).map(\.key), smart: true)],
            words: ["s3000": words], ratings: ["3000": 9, "3001": 7, "300": 8, "304": 10])
    }
}

/// Sounds and pictures made on the spot.
enum PlexFakeSound {
    private static let wavRate = 8000

    static func wavSize(ms: Int) -> Int { 44 + ms * wavRate / 1000 * 2 }

    /// A quiet tone, 16 bit mono.
    static func wav(ms: Int, seed: Int) -> Data {
        let samples = ms * wavRate / 1000
        var d = Data(capacity: 44 + samples * 2)
        func u32(_ v: Int) { withUnsafeBytes(of: UInt32(v).littleEndian) { d.append(contentsOf: $0) } }
        func u16(_ v: Int) { withUnsafeBytes(of: UInt16(v).littleEndian) { d.append(contentsOf: $0) } }
        d.append(contentsOf: "RIFF".utf8); u32(36 + samples * 2); d.append(contentsOf: "WAVEfmt ".utf8)
        u32(16); u16(1); u16(1); u32(wavRate); u32(wavRate * 2); u16(2); u16(16)
        d.append(contentsOf: "data".utf8); u32(samples * 2)
        let period = 24 + seed % 17
        let wave = (0..<period).map { Int16(300 * sin(2 * .pi * Double($0) / Double(period))).littleEndian }
        let bytes = wave.withUnsafeBytes { Data($0) }
        var left = samples * 2
        while left > 0 {
            d.append(bytes.prefix(left))
            left -= bytes.count
        }
        return d
    }

    private static let kbps = [32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320]

    /// Silence as MPEG-1 Layer III frames (44.1 kHz, mono), the bit rate another one every few frames.
    static func mp3(seconds: Double) -> Data {
        let frames = Int((seconds * 44_100 / 1152).rounded())
        var d = Data()
        for i in 0..<frames {
            let index = (i / 5 * 7) % kbps.count
            let size = 144_000 * kbps[index] / 44_100
            d.append(contentsOf: [0xFF, 0xFB, UInt8((index + 1) << 4), 0xC0])
            d.append(Data(count: size - 4))
        }
        return d
    }

    static func cover(_ path: String, side: Int) -> Data {
        let seed = path.unicodeScalars.reduce(7) { ($0 &* 31 &+ Int($1.value)) & 0xFFFF }
        let size = CGSize(width: side, height: side)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).pngData { ctx in
            let hue = CGFloat(seed % 360) / 360, s = CGFloat(side)
            UIColor(hue: hue, saturation: 0.55, brightness: 0.45, alpha: 1).setFill()
            ctx.fill(CGRect(origin: .zero, size: size))
            for i in 0..<4 {
                UIColor(hue: (hue + CGFloat(i) * 0.09).truncatingRemainder(dividingBy: 1), saturation: 0.6,
                        brightness: 0.6 + CGFloat(i) * 0.1, alpha: 0.85).setFill()
                let r = s * (0.5 - CGFloat(i) * 0.1)
                let x = s * CGFloat((seed >> i) % 7) / 8, y = s * CGFloat((seed >> (i + 3)) % 7) / 8
                ctx.cgContext.fillEllipse(in: CGRect(x: x, y: y, width: r, height: r))
            }
        }
    }
}
#endif

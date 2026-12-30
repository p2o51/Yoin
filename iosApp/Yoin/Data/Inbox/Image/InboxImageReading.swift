import Foundation
import FoundationModels
import ImageIO
import Vision
import YoinShared

/*
 * The three steps a picture goes through in the Inbox (YOI-97; Android InboxTextReader, SongNameModels, ImageSongs):
 * its words read on this device (Vision), the song names in them picked out (Apple's on-device model, else the AI
 * service set up in Settings with the text only, else Yoin's rules, all through `:shared`'s question and rules), and
 * each name looked for in the listener's accounts and judged by `:shared`'s verdicts. The picture never leaves the
 * device.
 */

// MARK: - Reading the words

/// One line Vision read, with how sure it was (only for the merge; never kept).
struct InboxReadLine: Sendable, Hashable {
    var line: InboxImageLine
    var confidence: Float
}

/// Reads the words in a picture on the device (Android InboxTextReader over ML Kit; the Mac's TextReading.swift).
protocol InboxTextReading: Sendable {
    /// The lines in the picture at [url], each recognizer's reading separately (Chinese, Japanese, Korean), in the
    /// picture's pixels [width] × [height]. Throws when the picture can't be opened or read.
    func read(_ url: URL, width: Int, height: Int) async throws -> InboxTextReadings
}

/// One reading per script's recognizer: Vision reads one script well at a time, as ML Kit does (merged by
/// `:shared`'s OcrMerge).
struct InboxTextReadings: Sendable, Hashable {
    var chinese: [InboxReadLine] = []
    var japanese: [InboxReadLine] = []
    var korean: [InboxReadLine] = []
}

struct InboxTextReadError: Error {}

/// Vision's accurate recognizer with automatic language detection across CJK and Latin in a single pass.
/// Running forced per-script passes (e.g. `ko-KR` over Chinese) caused Apple Vision's quantized confidence
/// (`0.3`/`0.5`/`1.0`) to tie in `OcrMerge` and overwrite Chinese Hanzi with hallucinated Hangul.
struct VisionTextReader: InboxTextReading {
    static let languages: [String] = ["zh-Hans", "zh-Hant", "ja-JP", "ko-KR", "en-US"]

    func read(_ url: URL, width: Int, height: Int) async throws -> InboxTextReadings {
        try await Task.detached(priority: .utility) {
            guard let image = Self.uprightImage(url, maxPixel: max(width, height, 1)) else { throw InboxTextReadError() }
            let w = width > 0 ? width : image.width
            let h = height > 0 ? height : image.height
            let lines = try Self.recognize(image, languages: Self.languages, width: w, height: h)
            return InboxTextReadings(chinese: lines)
        }.value
    }

    private static func recognize(_ image: CGImage, languages: [String], width: Int, height: Int) throws -> [InboxReadLine] {
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = false
        request.automaticallyDetectsLanguage = true
        request.recognitionLanguages = languages
        try VNImageRequestHandler(cgImage: image, options: [:]).perform([request])
        return (request.results ?? []).compactMap { observation in
            guard let best = observation.topCandidates(1).first else { return nil }
            let box = observation.boundingBox // normalized, bottom-left origin
            let line = InboxImageLine(
                text: best.string,
                left: Int((box.minX * CGFloat(width)).rounded()),
                top: Int(((1 - box.maxY) * CGFloat(height)).rounded()),
                right: Int((box.maxX * CGFloat(width)).rounded()),
                bottom: Int(((1 - box.minY) * CGFloat(height)).rounded()))
            return InboxReadLine(line: line, confidence: best.confidence)
        }
    }

    /// The picture at [url], upright (its EXIF orientation applied), its longer side at most [maxPixel].
    static func uprightImage(_ url: URL, maxPixel: Int) -> CGImage? {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil), CGImageSourceGetCount(source) > 0 else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(maxPixel, 1),
            kCGImageSourceShouldCacheImmediately: true,
        ]
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary)
    }
}

/// `:shared`'s side of a picture's lines.
@MainActor
enum InboxImageText {
    static func kotlin(_ lines: [InboxReadLine]) -> [OcrLine] {
        lines.map {
            YoinInboxPictures.shared.line(text: $0.line.text, left: Int32($0.line.left), top: Int32($0.line.top),
                                          right: Int32($0.line.right), bottom: Int32($0.line.bottom),
                                          confidence: $0.confidence)
        }
    }

    static func kotlin(_ lines: [InboxImageLine]) -> [OcrLine] {
        kotlin(lines.map { InboxReadLine(line: $0, confidence: 1) })
    }

    static func swift(_ lines: [OcrLine]) -> [InboxImageLine] {
        lines.map { InboxImageLine(text: $0.text, left: Int($0.left), top: Int($0.top), right: Int($0.right), bottom: Int($0.bottom)) }
    }

    /// The three readings as one, in reading order (Android's OcrMerge: kana over none, Hangul where the Korean
    /// reading is as sure, else the Chinese one).
    static func merge(_ readings: InboxTextReadings) -> [InboxImageLine] {
        swift(YoinInboxPictures.shared.merge(chinese: kotlin(readings.chinese), japanese: kotlin(readings.japanese),
                                             korean: kotlin(readings.korean)))
    }
}

// MARK: - The names in the words

/// A song the text may name (`:shared` SongCandidate): [lines] are the lines it was read from; [swappable] the text
/// doesn't say which side is the title ("A - B").
struct InboxImageCandidate: Codable, Sendable, Hashable {
    var title: String
    var artist: String?
    var album: String?
    var lines: [Int]
    var swappable: Bool
    /// Big letters alone, one Latin word: shown only once a search finds it (Android SongCandidate.weak).
    var weak: Bool
    var key: String

    @MainActor init(_ c: SongCandidate) {
        title = c.title
        artist = c.artist
        album = c.album
        lines = c.lines.map(\.intValue)
        swappable = c.swappable
        weak = c.weak
        key = c.key
    }

    init(title: String, artist: String?, album: String? = nil, lines: [Int] = [], swappable: Bool = false,
         weak: Bool = false, key: String) {
        self.title = title
        self.artist = artist
        self.album = album
        self.lines = lines
        self.swappable = swappable
        self.weak = weak
        self.key = key
    }
}

/// One song a model says the text names.
struct SongNameGuess: Sendable, Hashable {
    var title: String
    var artist: String?
    var album: String?
}

/// What a model answered: names it gave as structured output, or its plain text for `:shared` to read.
enum SongNameAnswer: Sendable, Hashable {
    case names([SongNameGuess])
    case text(String)
}

/// A language model asked which songs a picture's text names: the text only, never the picture (Android SongNameModel).
protocol SongNameModel: Sendable {
    /// [instructions] and [userPrompt] for a model that takes them apart; [prompt] the two as one. Nil when it couldn't
    /// answer now.
    func answer(instructions: String, userPrompt: String, prompt: String) async -> SongNameAnswer?
}

/// Android SongNamesSchema, as FoundationModels guided generation (the macro takes literals: 12 is `:shared`'s
/// `YoinInboxPictures.maxModelSongs`, which InboxImagesTests holds it to).
@Generable(description: "Songs named in text read off a screenshot")
struct SongNamesSchema {
    @Guide(description: "Each song the text names, at most 12, in the order the text names them; empty when it names none",
           .maximumCount(12))
    var songs: [SongNameSchema]
}

@Generable(description: "One song named in the text")
struct SongNameSchema {
    @Guide(description: "The song's title exactly as written in the text, without quotes or brackets")
    var title: String
    @Guide(description: "The artist as written in the text, or empty when the text doesn't name one")
    var artist: String
    @Guide(description: "The album as written in the text, or empty when the text doesn't name one")
    var album: String
}

/// Apple Intelligence's on-device model: structured output, else plain text (Android NanoSongNameModel).
struct AppleSongNameModel: SongNameModel {
    static var available: Bool { SystemLanguageModel.default.availability == .available }

    func answer(instructions: String, userPrompt: String, prompt: String) async -> SongNameAnswer? {
        let options = GenerationOptions(temperature: Double(YoinInboxPicturesConstants.temperature),
                                        maximumResponseTokens: YoinInboxPicturesConstants.maxOutputTokens)
        do {
            let session = LanguageModelSession(instructions: instructions)
            let r = try await session.respond(to: userPrompt, generating: SongNamesSchema.self, options: options)
            return .names(r.content.songs.map { SongNameGuess(title: $0.title, artist: $0.artist, album: $0.album) })
        } catch let e as LanguageModelSession.GenerationError {
            switch e {
            case .decodingFailure, .unsupportedGuide: break
            default: return nil
            }
        } catch {
            return nil
        }
        do {
            let r = try await LanguageModelSession().respond(to: prompt, options: options)
            return .text(r.content)
        } catch {
            return nil
        }
    }
}

/// The AI service set up in Settings (text in, text out); a failed call is no answer (Android CloudSongNameModel).
struct CloudSongNameModel: SongNameModel {
    var generate: @Sendable (String) async throws -> String

    func answer(instructions: String, userPrompt: String, prompt: String) async -> SongNameAnswer? {
        guard let raw = try? await generate(prompt) else { return nil }
        return .text(raw)
    }

    /// The service in Settings when it is set up; nil otherwise.
    @MainActor
    static func configured() -> CloudSongNameModel? {
        let ai = GeminiSettings.shared.effectiveAiSettings
        guard ai.isReady else { return nil }
        return CloudSongNameModel { prompt in
            try await GeminiClient().generateText(ai: ai, prompt: prompt, temperature: 0.1, useSearch: false,
                                                  timeout: 25)
        }
    }
}

/// `:shared`'s model constants, read once (plain values Swift can pass anywhere).
enum YoinInboxPicturesConstants {
    static let temperature: Float = YoinInboxPictures.shared.modelTemperature
    /// Room for twelve songs' JSON (Android's 640).
    static let maxOutputTokens = Int(YoinInboxPictures.shared.modelMaxOutputTokens)
}

/// What the names came to, who named them, and whether the text was sent to a cloud AI service.
struct InboxNamesRead: Sendable, Hashable {
    var candidates: [InboxImageCandidate]
    var by: InboxNamesBy
    var textSent: Bool = false
}

/// The names in a picture's text (Android ImageNameReader): a model's ([device], else [cloud]) and only the model's,
/// even when it names none (but for a list's rows it left out), a title the text doesn't have dropped as made up; the
/// rules alone when there is no model, or the one there is gave no usable answer in time. The model reads the text laid
/// out as the picture has it (rows, " | " beside, a blank line between blocks), misread dashes put right. A device model
/// that fails doesn't hand the text to the cloud: the listener's text leaves the device only when there is no device model.
@MainActor
struct InboxNameReader {
    var device: @MainActor () -> SongNameModel?
    var cloud: @MainActor () -> SongNameModel?
    /// A long playlist's answer is a few hundred tokens: time to write it on the device (Android's 40 s).
    var deviceTimeout: Duration = .seconds(40)
    var cloudTimeout: Duration = .seconds(30)

    /// Apple's model where this device has it ready; else the service in Settings; else the rules.
    static let app = InboxNameReader(
        device: { AppleSongNameModel.available ? AppleSongNameModel() : nil },
        cloud: { CloudSongNameModel.configured() })

    /// Whether reading a picture's text right now will send it to a configured Cloud AI service.
    var willUseCloud: Bool { device() == nil && cloud() != nil }

    func read(_ lines: [InboxImageLine], onCloudSend: @MainActor () -> Void = {}) async -> InboxNamesRead {
        let pictures = YoinInboxPictures.shared
        let kotlinLines = InboxImageText.kotlin(lines)
        let byRules = pictures.rules(lines: kotlinLines).map(InboxImageCandidate.init)
        let text = pictures.modelText(lines: kotlinLines)
        guard lines.contains(where: { !$0.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) else {
            return InboxNamesRead(candidates: byRules, by: .rules, textSent: false)
        }
        let model: SongNameModel
        let by: InboxNamesBy
        let limit: Duration
        if let nano = device() {
            (model, by, limit) = (nano, .device, deviceTimeout)
        } else if let service = cloud() {
            (model, by, limit) = (service, .cloud, cloudTimeout)
        } else {
            return InboxNamesRead(candidates: byRules, by: .rules, textSent: false)
        }
        let sentToCloud = by == .cloud
        if sentToCloud { onCloudSend() }
        let instructions = pictures.modelInstructions()
        let user = pictures.modelUserPrompt(text: text)
        let prompt = pictures.modelPrompt(text: text)
        let answer = await OnDeviceTimeout.run(limit, fallback: nil as SongNameAnswer?) {
            await model.answer(instructions: instructions, userPrompt: user, prompt: prompt)
        }
        let names: [AiSongName]?
        switch answer {
        case .names(let guesses):
            names = pictures.tidy(names: guesses.map { pictures.songName(title: $0.title, artist: $0.artist, album: $0.album) })
        case .text(let raw):
            names = pictures.parseModelAnswer(raw: raw)
        case nil:
            names = nil
        }
        guard let names else { return InboxNamesRead(candidates: byRules, by: .rules, textSent: sentToCloud) }
        let candidates = pictures.candidates(lines: kotlinLines, names: names).map(InboxImageCandidate.init)
        return InboxNamesRead(candidates: candidates, by: by, textSent: sentToCloud)
    }
}

// MARK: - Looking the names up

/// A song a search turned up in one account.
struct ImageSearchHit: Sendable, Hashable {
    var profileId: String
    var provider: String
    var mediaId: String
    var title: String?
    var artist: String?
    var album: String?
    var artworkUrl: String?
    var coverKey: String?
    var durationSec: Int?

    var key: String { "\(profileId)|\(provider):\(mediaId)" }
}

/// Looks the candidates up in the listener's accounts, the one in use first, with each service's own search, and
/// judges each hit by `:shared`'s verdicts (found, to check, not found) (Android ImageSongFinder over ImageSongJudge).
/// Stops at the first account that finds it for sure. One name at a time, from the top of the picture; an account that
/// wants to be left alone is, and is asked again. A name no account answered for is left for later: it isn't "not found".
@MainActor
struct InboxImageFinder {
    var accounts: @MainActor () -> [InboxAccount] = { InboxCoordinator.shared.accounts() }
    /// One account's search for [query]; throws when the service can't be reached.
    var search: @MainActor (InboxAccount, String) async throws -> [ImageSearchHit] = { account, query in
        try await InboxImageFinder.appSearch(account, query)
    }
    /// How long an account is waited for in all (Android AccountAsking.PATIENCE_MS); a longer rest leaves the names.
    var patience: TimeInterval = 30
    var sleep: @MainActor (TimeInterval) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }

    /// What a look-up came to (Android ImageSongFinder.Looked).
    struct Looked: Sendable {
        /// Each name answered, with its song; nil for a weak name no search backed, not shown.
        var settled: [InboxImageCandidate: ImageSong?] = [:]
        /// In how long to go on with the others, when an account asked to be left alone.
        var rest: TimeInterval?
    }

    /// [candidates] with the songs found, those not answered for left out; nil when no account answered for any.
    func find(_ candidates: [InboxImageCandidate], readText: String) async -> [ImageSong]? {
        let looked = await look(candidates, readText: readText)
        guard !looked.settled.isEmpty else { return nil }
        return candidates.compactMap { looked.settled[$0] ?? nil }
    }

    func look(_ candidates: [InboxImageCandidate], readText: String) async -> Looked {
        var looked = Looked()
        // When each account that wants to be left alone can be asked again; what is left of the patience with it.
        var rests: [String: Date] = [:]
        var left: [String: TimeInterval] = [:]
        let read = readText.components(separatedBy: "\n")
        let all = accounts()
        for candidate in candidates.sorted(by: { Self.place($0, in: read) < Self.place($1, in: read) }) {
            var best: Judged?
            var resting = false
            accounts: for account in all {
                while true {
                    let wait = rests[account.id]?.timeIntervalSinceNow ?? 0
                    if wait > 0 {
                        guard wait <= left[account.id] ?? patience, (try? await sleep(wait)) != nil else {
                            resting = true
                            looked.rest = min(looked.rest ?? .infinity, wait)
                            continue accounts
                        }
                        left[account.id] = (left[account.id] ?? patience) - wait
                        rests[account.id] = nil
                    }
                    do {
                        let judged = try await judge(candidate, readText: readText, in: account)
                        if judged.verdict == .found {
                            best = judged
                            break accounts
                        }
                        if best == nil || (best?.verdict == .notFound && judged.verdict == .review) { best = judged }
                        continue accounts
                    } catch {
                        guard let rest = Self.rest(error) else { continue accounts }
                        rests[account.id] = Date(timeIntervalSinceNow: rest)
                    }
                }
            }
            guard let best else { continue }
            if let hit = best.hit, best.verdict != .notFound {
                looked.settled[candidate] = .some(ImageSong(
                    key: candidate.key, candidateTitle: best.title, candidateArtist: best.artist, state: best.verdict,
                    lines: candidate.lines, profileId: hit.profileId, provider: hit.provider, mediaId: hit.mediaId,
                    title: hit.title, artist: hit.artist, album: hit.album, artworkUrl: hit.artworkUrl,
                    coverKey: hit.coverKey, durationSec: hit.durationSec))
            } else if !resting {
                looked.settled[candidate] = .some(candidate.weak ? nil : ImageSong(
                    key: candidate.key, candidateTitle: candidate.title, candidateArtist: candidate.artist,
                    state: .notFound, lines: candidate.lines))
            }
        }
        return looked
    }

    /// Where in the picture [candidate] stands: its title's line.
    private static func place(_ candidate: InboxImageCandidate, in read: [String]) -> Int {
        Int(AccountAskingKt.placeOf(title: candidate.title, lines: candidate.lines.map { KotlinInt(int: Int32($0)) }, read: read))
    }

    /// How long a service asked to be left alone when [error] is its rate limit; nil for any other failure. Apple Music
    /// names no time (Android's 15 minutes).
    static func rest(_ error: Error) -> TimeInterval? {
        if case SpotifyAPIError.rateLimited(let seconds) = error { return TimeInterval(max(1, seconds)) }
        return AppleMusicSource.httpStatus(of: error) == 429 ? 15 * 60 : nil
    }

    private typealias Judged = (verdict: ImageSong.State, hit: ImageSearchHit?, title: String, artist: String?)

    /// [candidate] in one account (Android ImageSongJudge.judge): a search for title and artist (the other way round too
    /// when the text doesn't say which is which), else for the title alone; the first found of the first few songs,
    /// else the first to check. Throws when the account couldn't be asked.
    private func judge(_ candidate: InboxImageCandidate, readText: String, in account: InboxAccount) async throws -> Judged {
        var orders: [(String, String?)] = [(candidate.title, candidate.artist)]
        if candidate.swappable, let artist = candidate.artist { orders.append((artist, candidate.title)) }
        let depth = Int(YoinInboxPictures.shared.searchDepth)
        var review: Judged?
        for (title, artist) in orders {
            let query = [title, artist].compactMap { $0 }.joined(separator: " ")
            var hits = Array(try await search(account, query).prefix(depth))
            if hits.isEmpty, artist != nil { hits = Array(try await search(account, title).prefix(depth)) }
            for hit in hits {
                switch Self.verdict(title: title, artist: artist, readText: readText, hit: hit) {
                case .found: return (.found, hit, title, artist)
                case .review: if review == nil { review = (.review, hit, title, artist) }
                case .notFound, .unlooked: break
                }
            }
        }
        return review ?? (.notFound, nil, candidate.title, candidate.artist)
    }

    static func verdict(title: String, artist: String?, readText: String, hit: ImageSearchHit) -> ImageSong.State {
        let code = YoinInboxPictures.shared.verdict(title: title, artist: artist, readText: readText,
                                                    trackTitle: hit.title, trackArtist: hit.artist)
        return ImageSong.State(rawValue: code) ?? .notFound
    }

    /// The search results for [query] in each account, the one in use first: the 改 picker's and the search field's
    /// list. An account that can't be reached gives none; nothing found while one couldn't be is that failure, not
    /// "nothing found".
    func choices(_ query: String, perAccount: Int = 5) async throws -> [ImageSearchHit] {
        var out: [ImageSearchHit] = []
        var failure: Error?
        for account in accounts() {
            do {
                out.append(contentsOf: try await search(account, query).prefix(perAccount))
            } catch {
                failure = error
            }
        }
        if out.isEmpty, let failure { throw failure }
        return out
    }

    /// One account's songs for [query] through its Memories catalog (the doors a transfer uses, so an account not in
    /// use is searched without switching to it).
    static func appSearch(_ account: InboxAccount, _ query: String) async throws -> [ImageSearchHit] {
        guard let catalog = MemoryCatalogs.make(target: account.id, source: nil) else { throw InboxTextReadError() }
        defer { catalog.close() }
        return try await catalog.searchTracksOrThrow(query).map { t in
            ImageSearchHit(profileId: account.id, provider: t.provider.isEmpty ? account.provider : t.provider,
                           mediaId: t.rawId, title: t.track.title, artist: t.track.artist, album: t.track.album,
                           artworkUrl: t.artwork, coverKey: t.coverId,
                           durationSec: t.track.durationSec.map { Int($0.int32Value) })
        }
    }
}

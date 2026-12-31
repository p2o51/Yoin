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
                bottom: Int(((1 - box.minY) * CGFloat(height)).rounded()),
                angle: tilt(observation, width: width, height: height))
            return InboxReadLine(line: line, confidence: best.confidence)
        }
    }

    /// How far the line's lower edge leans, clockwise; nil when it is as good as level.
    private static func tilt(_ line: VNRecognizedTextObservation, width: Int, height: Int) -> Float? {
        let across = (line.bottomRight.x - line.bottomLeft.x) * CGFloat(width)
        let down = (line.bottomLeft.y - line.bottomRight.y) * CGFloat(height)
        let angle = Float(atan2(down, across) * 180 / .pi)
        return abs(angle) >= 0.5 ? angle : nil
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
            OcrLine(text: $0.line.text, left: Int32($0.line.left), top: Int32($0.line.top), right: Int32($0.line.right),
                    bottom: Int32($0.line.bottom), confidence: $0.confidence, angle: $0.line.angle ?? 0)
        }
    }

    static func kotlin(_ lines: [InboxImageLine]) -> [OcrLine] {
        kotlin(lines.map { InboxReadLine(line: $0, confidence: 1) })
    }

    static func swift(_ lines: [OcrLine]) -> [InboxImageLine] {
        lines.map {
            InboxImageLine(text: $0.text, left: Int($0.left), top: Int($0.top), right: Int($0.right), bottom: Int($0.bottom),
                           angle: $0.angle == 0 ? nil : $0.angle)
        }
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
    var search: @MainActor @Sendable (InboxAccount, String) async throws -> [ImageSearchHit] = { account, query in
        try await InboxImageFinder.appSearch(account, query)
    }
    /// One account's songs of a recording, by its code; none where the service has no such search.
    var byCode: @MainActor @Sendable (InboxAccount, String) async -> [ImageSearchHit] = { await InboxImageFinder.appByCode($0, $1) }
    var sleep: @MainActor (TimeInterval) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    /// Every picture's questions, and the page's: a few at a time to each account, none while it wants to be left alone.
    var asking = InboxAccountAsking()

    /// What a look-up came to (Android ImageSongFinder.Looked).
    struct Looked: Sendable {
        /// Each name answered, with its song; nil for a weak name no search backed, not shown.
        var settled: [InboxImageCandidate: ImageSong?] = [:]
        /// The names still to be asked about, with what is known so far.
        var left: [InboxImageCandidate: ImageSong] = [:]
        /// In how long to go on with them, when an account asked to be left alone.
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
        let read = readText.components(separatedBy: "\n")
        let all = accounts()
        // One that couldn't be asked in time isn't waited on again for each name.
        var down = Set<String>()
        for candidate in candidates.sorted(by: { Self.place($0, in: read) < Self.place($1, in: read) }) {
            var best: Judged?
            var known: [String: ImageMatch] = [:]
            var resting = false
            for account in all where !down.contains(account.id) {
                let answer = await asking.ask(account.id, sleep: sleep) { try await judge(candidate, readText: readText, in: account) }
                switch answer {
                case .given(let judged):
                    known[account.id] = judged.match
                    if best == nil || judged.verdict == .found || best?.verdict == .notFound && judged.verdict == .review { best = judged }
                case .silent: down.insert(account.id)
                case .failed: break
                case .resting(let wait):
                    resting = true
                    looked.rest = min(looked.rest ?? .infinity, wait)
                }
                if best?.verdict == .found { break }
            }
            var song = ImageSong(key: candidate.key, candidateTitle: candidate.title, candidateArtist: candidate.artist,
                                 state: .unlooked, lines: candidate.lines)
            if let best, let hit = best.hit {
                song.candidateTitle = best.title
                song.candidateArtist = best.artist
                looked.settled[candidate] = .some(song.withAnswer(hit.profileId, best.match).withAnswers(known))
            } else if best != nil, !resting {
                looked.settled[candidate] = .some(candidate.weak ? nil : song.withAnswers(known))
            } else {
                song.matches = known
                looked.left[candidate] = song
            }
        }
        return looked
    }

    /// Where in the picture [candidate] stands: its title's line.
    private static func place(_ candidate: InboxImageCandidate, in read: [String]) -> Int { place(candidate.title, candidate.lines, in: read) }

    static func place(_ title: String, _ lines: [Int], in read: [String]) -> Int {
        Int(AccountAskingKt.placeOf(title: title, lines: lines.map { KotlinInt(int: Int32($0)) }, read: read))
    }

    /// How long a service asked to be left alone when [error] is its rate limit; nil for any other failure. Apple Music
    /// names no time (Android's 15 minutes).
    nonisolated static func rest(_ error: Error) -> TimeInterval? {
        if case SpotifyAPIError.rateLimited(let seconds) = error { return TimeInterval(max(1, seconds)) }
        return AppleMusicSource.httpStatus(of: error) == 429 ? 15 * 60 : nil
    }

    /// A name judged in one account: the song it is ([verdict] not found: none), and the words the search that found it was
    /// made with.
    struct Judged: Sendable {
        var verdict: ImageSong.State
        var hit: ImageSearchHit?
        var title: String
        var artist: String?

        var match: ImageMatch { hit.map { ImageMatch($0, state: verdict) } ?? .none }
    }

    /// What [profileId]'s account has for [song]: by the song another account was told it is, or found for sure; else by
    /// the words it was added with, or the name read. Nil when that account couldn't be asked, or rests.
    func answer(in profileId: String, for song: ImageSong, readText: String) async -> ImageMatch? {
        guard let account = accounts().first(where: { $0.id == profileId }) else { return nil }
        if let link = song.link, !song.answers.values.contains(where: \.fixed) { return await answer(in: account, for: link) }
        let known = song.answers.sorted { $0.key < $1.key }.map(\.value).filter { $0.found && $0.title != nil }
        let told = known.first(where: \.fixed) ?? known.first
        let answer = await asking.ask(profileId, sleep: sleep) { () async throws -> ImageMatch in
            func named(_ title: String, _ artist: String?, swappable: Bool = false) async throws -> ImageMatch {
                let name = InboxImageCandidate(title: title, artist: artist, swappable: swappable, key: song.key)
                return try await judge(name, readText: readText, in: account).match
            }
            var byName: ImageMatch?
            if let told, let title = told.title { byName = try await named(title, told.artist) }
            if let byName, byName.mediaId != nil { return byName }
            if let words = song.words {
                return try await judgeWords(words, lineBreaks: song.wordsPerLine, readText: readText, in: account).match
            }
            if let byName { return byName }
            return try await named(song.candidateTitle, song.candidateArtist, swappable: song.swappable)
        }
        if case .given(let match) = answer { return match }
        return nil
    }

    /// The song a [link] names: on the link's own service that very one, on another by its recording, else by its names.
    private func answer(in account: InboxAccount, for link: SongLink) async -> ImageMatch? {
        if let own = link.answer(on: account.provider) { return own }
        let matcher = TrackMatcher.shared
        let wanted = MatchTrack(id: "link", title: link.title, artist: link.artist, album: link.album,
                                durationSec: link.durationSec.map { KotlinInt(int: Int32($0)) }, isrc: link.isrc)
        func pick(_ hits: [ImageSearchHit], byCode: Bool = false) -> ImageMatch? {
            let tracks = hits.map {
                MatchTrack(id: $0.mediaId, title: $0.title, artist: $0.artist, album: $0.album,
                           durationSec: $0.durationSec.map { KotlinInt(int: Int32($0)) }, isrc: byCode ? link.isrc : nil)
            }
            let chosen = byCode ? matcher.chooseByIsrc(source: wanted, candidates: tracks) : matcher.choose(source: wanted, candidates: tracks)
            guard let id = (chosen as? MatchDecisionMatched)?.track.id else { return nil }
            return hits.first { $0.mediaId == id }.map { ImageMatch($0, state: .found) }
        }
        let answer = await asking.ask(account.id, sleep: sleep) { [search, byCode] () async throws -> ImageMatch in
            if let code = link.isrc, let found = pick(await byCode(account, code), byCode: true) { return found }
            let query = matcher.searchQuery(track: wanted)
            if let query, let found = pick(try await search(account, query)) { return found }
            if let title = matcher.titleQuery(track: wanted), title != query, let found = pick(try await search(account, title)) { return found }
            return .none
        }
        if case .given(let match) = answer { return match }
        return nil
    }

    /// [song] in [profileId]'s account (全部添加到播放列表): as that account found it, else the first of its search hits sure to
    /// be it. Nil when that account hasn't it, or couldn't be asked.
    func match(in profileId: String, for song: ImageSong, readText: String) async -> ImageMatch? {
        if let here = song.answers[profileId], here.state != .unlooked { return here.found ? here : nil }
        return await answer(in: profileId, for: song, readText: readText).flatMap { $0.found ? $0 : nil }
    }

    /// The search results for [query] in [profileId]'s account: what 换一首 chooses from. Nil: it couldn't be asked.
    func choices(in profileId: String, _ query: String, count: Int) async -> [ImageSearchHit]? {
        guard let account = accounts().first(where: { $0.id == profileId }) else { return nil }
        return await OnDeviceTimeout.run(InboxAccountAsking.timeout, fallback: nil) { [search] in
            (try? await search(account, query)).map { Array($0.prefix(count)) }
        }
    }

    // MARK: ImageSongJudge

    private static let searchDepth = Int(YoinInboxPictures.shared.searchDepth)
    /// How many of a title-only search's songs are weighed: a common title's song may be well down the list.
    private static let titleDepth = 25
    /// How many readings of a listener's words are searched for on their own.
    private static let maxReadings = 3

    /// The searches one question makes, each asked once.
    @MainActor private final class Searched {
        var hits: [String: [ImageSearchHit]] = [:]
        let find: @MainActor @Sendable (String) async throws -> [ImageSearchHit]
        init(_ find: @escaping @MainActor @Sendable (String) async throws -> [ImageSearchHit]) { self.find = find }
        func callAsFunction(_ query: String, _ depth: Int) async throws -> [ImageSearchHit] {
            if let known = hits[query] { return Array(known.prefix(depth)) }
            let found = try await find(query)
            hits[query] = found
            return Array(found.prefix(depth))
        }
    }

    /// [candidate] in one account (Android ImageSongJudge.judge): a search for title and artist (the other way round too
    /// when the text doesn't say which is which), and when that finds it for no one sure, for the title alone; then, with
    /// nothing near yet, for the artist alone (a misread title finds nothing however it is searched), and for the title as
    /// it likely was. The first found of the first few songs, else the first to check. Throws when the account couldn't be
    /// asked.
    private func judge(_ candidate: InboxImageCandidate, readText: String, in account: InboxAccount) async throws -> Judged {
        try await judge(candidate, readText: readText, Searched { [search] in try await search(account, $0) })
    }

    private func judge(_ candidate: InboxImageCandidate, readText: String, _ searched: Searched) async throws -> Judged {
        var orders: [(String, String?)] = [(candidate.title, candidate.artist)]
        if candidate.swappable, let artist = candidate.artist { orders.append((artist, candidate.title)) }
        var review: Judged?
        for (title, artist) in orders {
            let depth = artist == nil ? Self.titleDepth : Self.searchDepth
            /// The first of [hits] that is it for sure; the first likely one is kept. [guessed]: only ever to check.
            func sure(_ hits: [ImageSearchHit], guessed: Bool = false) -> Judged? {
                for hit in hits {
                    let verdict = Self.verdict(title: title, artist: artist, readText: readText, hit: hit)
                    if verdict == .found, !guessed { return Judged(verdict: .found, hit: hit, title: title, artist: artist) }
                    if verdict == .found || verdict == .review, review == nil {
                        review = Judged(verdict: .review, hit: hit, title: title, artist: artist)
                    }
                }
                return nil
            }
            if let found = sure(try await searched([title, artist].compactMap { $0 }.joined(separator: " "), depth)) { return found }
            if let artist {
                if let found = sure(try await searched(title, Self.titleDepth)) { return found }
                // A swappable name's other order searches its artist alone already.
                if !candidate.swappable, review == nil, let found = sure(try await searched(artist, Self.titleDepth)) { return found }
            }
            // A title with characters a reader mixes up, searched as it likely was: a guess, so to check at best.
            let mended = OcrConfusables.shared.fold(text: title)
            if mended != title, review == nil {
                _ = sure(try await searched([mended, artist].compactMap { $0 }.joined(separator: " "), depth), guessed: true)
            }
        }
        return review ?? Judged(verdict: .notFound, title: candidate.title, artist: candidate.artist)
    }

    /// The words a listener picked (or typed) for one song (Android ImageSongJudge.judgeWords): a title, or a title and who
    /// sings it, in either order and with nothing to say where the one ends. They are searched as they are, each hit weighed
    /// against every way to read them; when none is it for sure, the likeliest readings are looked for as a name read off
    /// the picture is. [lineBreaks]: how many words each picked line holds.
    private func judgeWords(_ words: String, lineBreaks: [Int], readText: String, in account: InboxAccount) async throws -> Judged {
        let asked = words.trimmingCharacters(in: .whitespacesAndNewlines)
        let readings = Self.readings(asked, lineBreaks: lineBreaks)
        let searched = Searched { [search] in try await search(account, $0) }
        // Who sings it may be among the words themselves: they needn't be the picture's.
        let text = asked + "\n" + readText
        for hit in try await searched(asked, Self.searchDepth) {
            for (title, artist) in readings where Self.verdict(title: title, artist: artist, readText: text, hit: hit) == .found {
                return Judged(verdict: .found, hit: hit, title: title, artist: artist)
            }
        }
        var review: Judged?
        for (title, artist) in readings.prefix(Self.maxReadings) {
            let judged = try await judge(InboxImageCandidate(title: title, artist: artist, key: asked), readText: text, searched)
            if judged.verdict == .found { return judged }
            if judged.verdict == .review, review == nil { review = judged }
        }
        return review ?? Judged(verdict: .notFound, title: asked)
    }

    /// How [words] can be read, likeliest first: a title and its artist where a line ends, the same the other way round, all
    /// of it one title, then every other place to part them.
    nonisolated static func readings(_ words: String, lineBreaks: [Int]) -> [(String, String?)] {
        let parts = words.split(whereSeparator: \.isWhitespace).map(String.init)
        let all = parts.count > 1 ? Array(1..<parts.count) : []
        var end = 0
        let byLine = lineBreaks.dropLast().map { end += $0; return end }.filter(all.contains)
        let likely = !byLine.isEmpty ? byLine : parts.count == 2 ? all : []
        func parted(_ at: Int) -> [(String, String?)] {
            let a = parts.prefix(at).joined(separator: " "), b = parts.dropFirst(at).joined(separator: " ")
            return [(a, b), (b, a)]
        }
        return likely.flatMap(parted) + [(words, nil)] + all.filter { !likely.contains($0) }.flatMap(parted)
    }

    static func verdict(title: String, artist: String?, readText: String, hit: ImageSearchHit) -> ImageSong.State {
        let code = YoinInboxPictures.shared.verdict(title: title, artist: artist, readText: readText,
                                                    trackTitle: hit.title, trackArtist: hit.artist)
        return ImageSong.State(rawValue: code) ?? .notFound
    }

    /// One account's songs for [query] through its Memories catalog (the doors a transfer uses, so an account not in
    /// use is searched without switching to it).
    static func appSearch(_ account: InboxAccount, _ query: String) async throws -> [ImageSearchHit] {
        guard let catalog = MemoryCatalogs.make(target: account.id, source: nil) else { throw InboxTextReadError() }
        defer { catalog.close() }
        return try await catalog.searchTracksOrThrow(query).map { hit(account, $0) }
    }

    static func appByCode(_ account: InboxAccount, _ isrc: String) async -> [ImageSearchHit] {
        guard let catalog = MemoryCatalogs.make(target: account.id, source: nil) else { return [] }
        defer { catalog.close() }
        return await (catalog.tracksByIsrc([isrc])[isrc] ?? []).map { hit(account, $0) }
    }

    private static func hit(_ account: InboxAccount, _ t: CatalogTrack) -> ImageSearchHit {
        ImageSearchHit(profileId: account.id, provider: t.provider.isEmpty ? account.provider : t.provider,
                       mediaId: t.rawId, title: t.track.title, artist: t.track.artist, album: t.track.album,
                       artworkUrl: t.artwork, coverKey: t.coverId,
                       durationSec: t.track.durationSec.map { Int($0.int32Value) })
    }
}

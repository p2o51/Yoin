import SwiftUI
import UIKit
import YoinShared

/// Something found that can go in (Android InboxHitUi): a barcode's album, a link's song, a song read off words.
struct InboxHit: Hashable, Identifiable {
    var key: String
    var kind: InboxKind
    var title: String
    var line: String
    var palette: CoverPalette
    var draft: InboxDraft
    /// The link it came from: kept as pasting that would be, rather than as [draft].
    var link: String?
    var id: String { key }
    var dedupeKey: String { InboxDedupe.key(draft.kind, draft.title, draft.artist) }
}

/// Why nothing came of what was pasted, typed or picked, said over the panel's ways in (Android InboxPasteProblem).
enum InboxPasteProblem: Equatable {
    case clipboardEmpty
    /// The link in it was none Yoin keeps after all.
    case noLink
    /// A link Yoin reads but doesn't keep: a share on the listener's own server, one that is gone.
    case refused(ShareRefusal)
    /// The audio file couldn't be kept; [ShareRefusal]: why, when it is known.
    case file(ShareRefusal?)

    var text: String {
        switch self {
        case .clipboardEmpty: InboxAddCopy.clipboardEmpty
        case .noLink: InboxCopy.pasteNoLink
        case .refused(.ownServer): InboxOriginalCopy.refusalBody(.ownServer)
        case .refused(let why): InboxOriginalCopy.refusalTitle(why)
        case .file(.unsupportedFormat): InboxOriginalCopy.refusalTitle(.unsupportedFormat)
        case .file: InboxAddCopy.fileFailed
        }
    }
}

/// A pasted link, kept (Android ShareToInboxState.Kept in the panel): what it shows follows its read.
struct InboxPasted: Equatable {
    /// The row it went to; once read, the row it ended up in (an entry kept another way, when it was the same).
    var entryId: String
    /// It was in the Inbox already.
    var again: Bool
    /// The music link kept; nil for a Navidrome public share (it plays as it is).
    var link: OpenInLink?
    /// Its read is under way.
    var reading: Bool
}

/// What a picture's or typed words' names came to (Android InboxImages.Look).
struct InboxLook: Sendable, Equatable {
    var songs: [ImageSong] = []
    /// Names no account answered for (not among [songs]) wait to be looked for again.
    var unreached = false
    /// The words went to the AI service in Settings, which picked the names out of them.
    var textSent = false
    /// What was read, so a photo kept later isn't read (or its words sent) a second time.
    var reading: Reading?

    struct Reading: Sendable, Equatable {
        var lines: [InboxImageLine]
        var width: Int
        var height: Int
        var names: [InboxImageCandidate]
        var by: InboxNamesBy
    }

    /// The songs worth showing: those found, then those that may be the ones meant.
    var toShow: [ImageSong] {
        Array((songs.filter(\.found) + songs.filter { !$0.found && $0.state == .review }).prefix(5))
    }
}

/// The picture the panel holds: a photo just taken, or the one picked. Nothing of it is kept until 保存.
struct InboxShot: Equatable {
    var picture: InboxShotPicture
    var origin: InboxOrigin
    /// The songs and albums found on it so far.
    var hits: [InboxHit] = []
    var looking = false
    /// The names on it couldn't be looked for.
    var failed = false
    /// The results page is open: the photo as a print, what was found under it.
    var page = false
    var look: InboxLook?
}

/// What the viewfinder holds on to, and what the shutter is while it does (Android InboxSight).
enum InboxSight: Equatable {
    /// Nothing in view: the shutter takes a photo.
    case none
    /// A code read, what it names being looked up.
    case looking(InboxPictureCode)
    /// The album, or the link's or tide code's song: the shutter adds it.
    case found(InboxPictureCode, InboxHit)
    /// Read, with nothing to do about it (an album nobody knows, a number no store has): the shutter stays a shutter.
    case seen(InboxPictureCode)
    /// The look-up didn't go through: the shutter tries again.
    case failed(InboxPictureCode)
}

/// Whether the viewfinder may show.
enum InboxCameraAccess: Equatable {
    case granted
    /// Refused: only Settings can change it.
    case denied
    /// Allowed, but no camera answered.
    case unavailable
}

/// What was added and is on its way from the panel to its place on the wall (Android InboxLanding).
struct InboxLanding: Equatable {
    var entryId: String
    var hit: InboxHit
    var landed = false
}

/// The Inbox's add panel (Android InboxSheetState and InboxViewModel's half of it): what each way in came to, what is
/// being looked for, and what is leaving for the wall. Nothing goes in until it is said, but for a pasted link, which is
/// kept first and read after, as sharing it in does.
@MainActor @Observable
final class InboxAddModel {
    static let shared = InboxAddModel()

    enum Mode: Equatable { case pick, link, text, barcode, camera, shot, picture, recognize, textList, file }

    enum Barcode: Equatable {
        case idle, looking(String), found(String, InboxHit), none(String)
        /// MusicBrainz couldn't be reached: the same code can be tried again.
        case failed(String)
    }

    enum Words: Equatable { case idle, reading(String), found(String, [InboxHit]), none(String), failed(String) }

    private(set) var open = false
    /// Its work is done: the panel shrinks back into its button.
    private(set) var leaving = false
    private(set) var mode: Mode = .pick
    /// What is typed or pasted into the field.
    var typed = ""
    /// Asks the field for the keyboard, each time it changes.
    private(set) var fieldFocus = 0
    /// Whether this opening asked for it: the count outlives it.
    private(set) var fieldWanted = false
    private(set) var problem: InboxPasteProblem?
    private(set) var pasted: InboxPasted?
    private(set) var words: Words = .idle
    /// The typed words went to the AI service in Settings.
    private(set) var wordsSent = false
    private(set) var barcode: Barcode = .idle
    /// What the song list's page confirms.
    var textList: InboxTextListDraft?
    private(set) var camera: InboxCameraAccess = .granted
    private(set) var sight: InboxSight = .none
    private(set) var shot: InboxShot?
    private(set) var recognize: InboxRecognizeModel?
    private(set) var landing: InboxLanding?
    /// What was leaving couldn't be kept: nothing will land.
    private(set) var lost = false
    /// A picture is being copied in since then (epoch ms): its entry comes before the panel hears its name.
    @ObservationIgnored private var coming: Int64?
    /// An audio file just kept: the Inbox opens its piece, once the panel is its button again.
    private(set) var reveal: String?
    @ObservationIgnored private var revealAfter: String?
    /// 照片's and 音频's system pickers.
    var pickingPhotos = false
    var pickingAudio = false

    // MARK: What it asks of the app

    @MainActor struct Doors {
        var barcode: @Sendable (String) async throws -> BarcodeRelease? = { try await MusicBrainzBarcodeClient.shared.release($0) }
        /// Share to Yoin's pipeline: a pasted link goes in as a shared one.
        var keep: @MainActor (String) -> ShareToInbox.Kept = { ShareToInbox.shared.keep($0) }
        /// Why a share read late wasn't kept after all.
        var refusal: @MainActor (String) -> ShareRefusal? = { ShareToInbox.shared.refusal(for: $0) }
        /// Keeps a confirmed text list: name, artist line, the ticked songs.
        var keepText: @MainActor (String, String, [InboxPlaylistTrack]) -> String? = { name, artists, tracks in
            InboxCoordinator.shared.keepTextPlaylist(name: name, artistLine: artists, tracks: tracks)?.entryId
        }
        var add: @MainActor (InboxDraft) -> String = { InboxCoordinator.shared.add($0).entryId }
        var listed: @MainActor () -> Set<String> = { InboxStore.shared.listedKeys }
        var entry: @MainActor (String) -> InboxEntry? = { InboxStore.shared.entry($0) }
        /// What a link names; nil when its page can't be read.
        var readLink: @MainActor (String) async -> MusicLinkMetadata? = { await InboxAddModel.appReadLink($0) }
        var codeIn: @Sendable (Data) async -> InboxPictureCode? = { await InboxPictureReader.code(in: $0) }
        /// What a tide code names; nil for nothing. Throws when it couldn't be looked up.
        var tideItem: @MainActor (Int64) async throws -> TideCodes.Item? = { try await TideCodes.shared.find($0) }
        var lookAtWords: @MainActor (String) async -> InboxLook = { await InboxLooker.app.words($0) }
        var lookAtPicture: @MainActor (InboxShotPicture) async -> InboxLook = { await InboxLooker.app.picture($0) }
        /// Keeps a picture, with what was read off it so far; its entry's id.
        var keepPicture: @MainActor (Data, InboxOrigin, InboxLook?) async -> String? = { await InboxLooker.app.keep($0, $1, $2) }
        /// Several picked together, as one entry; false when none could be kept.
        var keepTogether: @MainActor ([Data]) async -> Bool = { datas in
            await InboxLooker.app.images.importTogether(datas.map { .data($0, name: nil) }, origin: .picked).entryId != nil
        }
        var keepAudio: @MainActor (URL) async -> InboxAudioFiles.Imported = { await InboxAudioFiles.shared.importFile($0) }
        var searchInYoin: @MainActor (String) -> Void = { AppModel.shared.handleOpenIn(.searchLibrary($0)) }
        var notice: @MainActor (String) -> Void = { PlaylistActions.shared.show($0) }
        var recognizer: @MainActor () -> InboxRecognizeModel = { InboxRecognizeModel() }
        var camera: InboxCameraDoor = .app
        var songPalette: @MainActor (ImageSong) -> CoverPalette = {
            ImageSongCovers.palette($0, store: AppModel.shared.store, activeId: AppModel.shared.profiles.activeId)
        }
        /// A new entry flies from the panel to its place rather than simply being there.
        var flies = true
    }

    @ObservationIgnored var doors: Doors

    @ObservationIgnored private var pasteTask: Task<Void, Never>?
    @ObservationIgnored private var wordsTask: Task<Void, Never>?
    @ObservationIgnored private var barcodeTask: Task<Void, Never>?
    @ObservationIgnored private var pictureTask: Task<Void, Never>?
    @ObservationIgnored private var sightTask: Task<Void, Never>?
    @ObservationIgnored private var leaveTask: Task<Void, Never>?
    /// What the panel put in since it opened.
    private(set) var added: Set<String> = []
    /// What the look-ups of this viewfinder came to, so a code seen again shows at once.
    @ObservationIgnored private var known: [InboxPictureCode: InboxSight] = [:]
    /// Each opening is its own: what an earlier one still waits for doesn't reach a later one.
    @ObservationIgnored private var session = 0

    /// Everything the panel found is in: it closes this long after.
    static let allIn: Duration = .milliseconds(420)
    /// A pasted link shows what it is for this long before it goes to the wall.
    static let linkShown: Duration = .milliseconds(900)

    init(doors: Doors? = nil) {
        #if DEBUG
        self.doors = doors ?? InboxAddDemo.doors()
        #else
        self.doors = doors ?? Doors()
        #endif
    }

    // MARK: Opening and closing

    /// Opens the panel, at [way]'s place in it.
    func open(_ way: WidgetLink.InboxWay = .add) {
        // Another way asked for while it is up, or still on its way back into its button: that one, from the start.
        reset()
        session += 1
        open = true
        switch way {
        case .add: break
        case .identify: identify()
        case .image, .scan: openCamera()
        // The field with its paste key: the clipboard is only read by the listener's own tap there.
        case .text, .paste: focusField()
        }
    }

    private func focusField() {
        fieldWanted = true
        fieldFocus += 1
    }

    /// The page with its button is gone, and the panel with it.
    func gone() {
        reveal = nil
        if open || leaving || mode != .pick { reset() }
    }

    /// ✕, a tap outside, back, a pull: any listen and any look stops with it.
    func close() {
        guard open else { return }
        letLand()
        stopWork()
        open = false
    }

    /// Its work is done: the panel shrinks back while what was added flies to its place.
    private func leave() {
        guard open, !leaving else { return }
        leaving = true
        open = false
        stopWork()
    }

    private func leave(with entryId: String, _ hit: InboxHit) {
        guard open else { return }
        land(entryId, hit)
        leave()
    }

    private func land(_ entryId: String, _ hit: InboxHit) {
        landing = doors.flies ? InboxLanding(entryId: entryId, hit: hit) : nil
    }

    /// [entryId] turned out to be [other], kept before in another way: what is on its way goes to that one's place.
    private func joined(_ entryId: String, _ other: String) {
        guard other != entryId, landing?.entryId == entryId, landing?.landed == false else { return }
        landing?.entryId = other
    }

    /// What was to fly in doesn't after all: its piece is simply there.
    private func letLand() { landed(met: false) }

    /// The flight is over: the wall's piece takes its place, in this very frame. [met]: it was brought there; else it
    /// grows in.
    func landed(met: Bool = false) {
        guard let landing, !landing.landed else { return }
        self.landing?.landed = true
        InboxLandings.shared.arrived(landing.entryId, met)
    }

    /// [entryId] is on its way from the panel: its place in the Inbox is kept free until it is there.
    func awaits(_ entryId: String) -> Bool {
        if let landing { return landing.entryId == entryId && !landing.landed }
        guard leaving, let coming, let entry = doors.entry(entryId) else { return false }
        return entry.kind == .image && entry.listedAt >= coming
    }

    /// The panel is its button again: nothing of what it held is kept.
    func closed() {
        guard !open else { return }
        reveal = revealAfter
        reset()
    }

    /// [reveal] is open, or can't be.
    func revealed() { reveal = nil }

    private func reset() {
        stopWork()
        letLand()
        open = false
        leaving = false
        mode = .pick
        typed = ""
        fieldWanted = false
        problem = nil
        pasted = nil
        words = .idle
        wordsSent = false
        barcode = .idle
        textList = nil
        camera = .granted
        sight = .none
        shot = nil
        recognize = nil
        added = []
        known = [:]
        lost = false
        coming = nil
        landing = nil
        revealAfter = nil
    }

    private func stopWork() {
        for task in [pasteTask, wordsTask, barcodeTask, pictureTask, sightTask, leaveTask] { task?.cancel() }
        recognize?.stop()
    }

    // MARK: The field

    /// Typing: what was said about the last try goes; over the songs found for some words, back to the ways in.
    func typing() {
        if problem != nil { problem = nil }
        if mode == .text { backToPick() }
    }

    func backToPick() {
        wordsTask?.cancel()
        words = .idle
        mode = .pick
    }

    /// The field handed on: a barcode's digits, a link, a song list or some words.
    func submit() {
        let text = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        if let code = Self.digits(text) { onBarcode(code) } else { paste(text) }
    }

    /// An album's barcode typed by hand (where there is no camera to read it): 8, 12 or 13 digits and nothing else.
    static func digits(_ text: String) -> String? {
        guard text.allSatisfy({ $0.isASCII && ($0.isNumber || $0 == " " || $0 == "-") }) else { return nil }
        let digits = text.filter(\.isNumber)
        return [8, 12, 13].contains(digits.count) ? digits : nil
    }

    /// What the paste key handed over, or the clipboard's text: it shows in the field, and is read.
    func pasteIn(_ text: String?) {
        typed = text ?? ""
        let digits = text.flatMap { Self.digits($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
        if let digits { onBarcode(digits) } else { paste(text) }
    }

    /// [text]: a music link in it goes into the Inbox exactly as sharing it in does (kept first, then read); no link, but a
    /// song list: its page; other words: the songs they name.
    func paste(_ text: String?) {
        pasteTask?.cancel()
        // A link before it that hasn't gone to its place yet is simply there.
        letLand()
        problem = nil
        let said = (text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !said.isEmpty else {
            problem = .clipboardEmpty
            focusField()
            return
        }
        let kept = doors.keep(said)
        if case .refused(let why) = kept.outcome { return refuse(.refused(why)) }
        guard case let .saved(entryId, again) = kept.outcome, kept.link != nil || kept.navidrome else {
            if let list = InboxTextListDraft.parse(said) {
                textList = list
                mode = .textList
            } else {
                readWords(said)
            }
            return
        }
        let now = InboxPasted(entryId: entryId, again: again, link: kept.link, reading: kept.reading != nil)
        pasted = now
        mode = .link
        // New: its place on the wall is kept free from now on, and it comes there once, out of the panel.
        if !again { land(entryId, linkHit(now)) }
        pasteTask = Task { [weak self] in
            if let reading = kept.reading {
                let id = await reading.value
                guard let self, !Task.isCancelled, var shown = pasted, shown.entryId == entryId else { return }
                // A share that turned out gone, or no share at all: nothing kept, the panel says why.
                if kept.navidrome, id == nil, doors.entry(entryId) == nil {
                    pasted = nil
                    landing = nil
                    return refuse(doors.refusal(entryId).map(InboxPasteProblem.refused) ?? .noLink)
                }
                if let id { shown.entryId = id }
                shown.reading = false
                pasted = shown
                if !again { land(shown.entryId, linkHit(shown)) }
            }
            try? await Task.sleep(for: Self.linkShown)
            guard let self, !Task.isCancelled, mode == .link, let shown = pasted else { return }
            leave(with: shown.entryId, linkHit(shown))
        }
    }

    /// Said over the ways in, wherever the link came from (the viewfinder too).
    private func refuse(_ why: InboxPasteProblem) {
        // A picked picture whose code named nothing that can be kept: the picture itself still can.
        if mode == .picture { return saveShot() }
        mode = .pick
        sight = .none
        shot = nil
        problem = why
        focusField()
    }

    static let keptKey = "kept"

    /// The kept link as its row shows it: what is known of it now.
    func linkHit(_ pasted: InboxPasted) -> InboxHit {
        let entry = doors.entry(pasted.entryId)
        let named = entry.map { $0.pending ? "" : $0.title } ?? ""
        let kind = entry?.kind ?? pasted.link.flatMap { ShareToInbox.kind($0.kind) } ?? .song
        let title = !named.isEmpty ? named
            : pasted.link.map { $0.canonicalUrl.replacingOccurrences(of: "https://", with: "") } ?? entry?.originService ?? ""
        let line = pasted.again ? InboxCopy.sheetAdded : entry?.artist ?? ""
        return InboxHit(key: Self.keptKey, kind: kind, title: title, line: line,
                        palette: AppleMusicMapping.palette(InboxAudioFiles.resolve(entry?.artworkUrl), key: entry?.dedupeKey ?? Self.keptKey),
                        draft: InboxDraft(kind: kind, title: title, artist: entry?.artist ?? "", origin: .link))
    }

    // MARK: Words

    /// Words that were no link and no song list: the songs they name, looked for in every account. None: Library's search
    /// for them is offered. A look-up that didn't go through is no "none found".
    private func readWords(_ text: String) {
        wordsTask?.cancel()
        mode = .text
        words = .reading(text)
        wordsSent = false
        wordsTask = Task { [weak self] in
            guard let self else { return }
            let look = await doors.lookAtWords(text)
            guard !Task.isCancelled, mode == .text else { return }
            let hits = Self.once(look.toShow.map { songHit($0, origin: .typed) })
            wordsSent = look.textSent
            words = look.unreached && hits.isEmpty ? .failed(text) : hits.isEmpty ? .none(text) : .found(text, hits)
        }
    }

    func retryWords() { if case .failed(let text) = words { readWords(text) } }

    /// Library's search for the words; the panel goes.
    func searchWords() {
        let text: String
        switch words {
        case .none(let t), .found(let t, _), .failed(let t): text = t
        default: return
        }
        close()
        doors.searchInYoin(text)
    }

    /// The same song named twice is one line.
    private static func once(_ hits: [InboxHit]) -> [InboxHit] {
        var seen = Set<String>()
        return hits.filter { seen.insert($0.dedupeKey).inserted }
    }

    private func songHit(_ song: ImageSong, origin: InboxOrigin) -> InboxHit {
        let title = song.title ?? song.candidateTitle
        let artist = song.artist ?? song.candidateArtist ?? ""
        var known: InboxKnownMatch?
        if song.found, let profile = song.profileId, let provider = song.provider, let id = song.mediaId {
            known = InboxKnownMatch(profileId: profile, match: InboxMatch(provider: provider, state: .found(
                mediaId: id, title: title, detail: song.album)))
        }
        let draft = InboxDraft(kind: .song, title: title, artist: artist, album: song.album, artworkUrl: song.artworkUrl,
                               coverKey: song.coverKey, coverProfileId: song.coverKey == nil ? nil : song.profileId,
                               durationSec: song.durationSec, origin: origin, originProvider: song.provider,
                               originId: song.mediaId, known: known)
        return InboxHit(key: "typed:\(song.key)", kind: .song, title: title,
                        line: [artist, song.album ?? ""].filter { !$0.isEmpty }.joined(separator: " · "),
                        palette: doors.songPalette(song), draft: draft)
    }

    // MARK: A song list

    /// Keeps the page's ticked songs as one playlist entry named [name].
    func keepTextList(name: String, artistLine: String) {
        guard let tracks = textList?.tracks, !tracks.isEmpty, open else { return }
        _ = doors.keepText(name, artistLine, tracks)
        leave()
    }

    // MARK: Adding

    func isIn(_ hit: InboxHit) -> Bool { added.contains(hit.dedupeKey) || doors.listed().contains(hit.dedupeKey) }

    /// A found song's or album's plus. Once everything the panel found is in, it closes on its own, the last one flying to
    /// its place.
    func add(_ hit: InboxHit) {
        guard open else { return }
        let entryId: String
        if let link = hit.link {
            guard case .saved(let id, _) = doors.keep(link).outcome else { return }
            entryId = id
        } else {
            entryId = doors.add(hit.draft)
        }
        added.insert(hit.dedupeKey)
        let hits: [InboxHit] = switch mode {
        case .barcode: if case .found(_, let hit) = barcode { [hit] } else { [] }
        case .text: if case .found(_, let hits) = words { hits } else { [] }
        case .shot: shot.map { $0.looking ? [] : $0.hits } ?? []
        default: []
        }
        guard !hits.isEmpty, hits.allSatisfy(isIn) else { return }
        // Its place on the wall is kept free from now on: it comes there once, out of the panel.
        land(entryId, hit)
        let at = mode
        leaveTask?.cancel()
        leaveTask = Task { [weak self] in
            try? await Task.sleep(for: Self.allIn)
            guard let self, !Task.isCancelled else { return }
            if mode == at { leave() } else { letLand() }
        }
    }

    // MARK: A barcode

    /// A barcode read off a picture, or typed: its release, as an album to add.
    func onBarcode(_ code: String) {
        barcodeTask?.cancel()
        pasteTask?.cancel()
        letLand()
        problem = nil
        mode = .barcode
        barcode = .looking(code)
        barcodeTask = Task { [weak self] in
            guard let self else { return }
            let next: Barcode
            do {
                next = try await doors.barcode(code).map { .found(code, Self.barcodeHit(code, $0)) } ?? .none(code)
            } catch {
                next = .failed(code)
            }
            guard !Task.isCancelled else { return }
            barcode = next
        }
    }

    func retryBarcode() { if case .failed(let code) = barcode { onBarcode(code) } }

    static func barcodeHit(_ code: String, _ r: BarcodeRelease) -> InboxHit {
        let draft = InboxDraft(kind: .album, title: r.title, artist: r.artist, artworkUrl: r.coverUrl, upc: code,
                               origin: .scanned)
        return InboxHit(key: "barcode:\(code)", kind: .album, title: r.title,
                        line: [r.artist, r.year.map(String.init) ?? ""].filter { !$0.isEmpty }.joined(separator: " · "),
                        palette: AppleMusicMapping.palette(r.coverUrl.flatMap(URL.init(string:)), key: code), draft: draft)
    }

    // MARK: Pictures

    /// Pictures picked in 照片. One is read for a code first (a tide code, an album's barcode, a music link); else, or with several,
    /// they are kept as one entry (YOI-226) and the panel goes.
    func takePictures(_ datas: [Data]) {
        guard !datas.isEmpty, open else { return }
        pictureTask?.cancel()
        let session = session
        pictureTask = Task { [weak self] in
            guard let self else { return }
            guard datas.count == 1, let picture = await InboxShotPicture.open(datas[0]) else {
                // They go in whether or not the panel is still up.
                Task { [doors] in
                    if await !doors.keepTogether(Array(datas.prefix(InboxImages.maxPerShare))) { doors.notice(InboxImageCopy.dropKeptFailed) }
                }
                if self.session == session { leave() }
                return
            }
            guard !Task.isCancelled, open else { return }
            await read(picture, origin: .picked)
        }
    }

    /// What the one [picture] says: a song or an album goes in as its link would, a barcode's album is offered, else the
    /// picture itself is kept. Off the clipboard only a tide code counts: a picture copied is meant as one.
    private func read(_ picture: InboxShotPicture, origin: InboxOrigin) async {
        problem = nil
        // A pasted one never shows in the panel, which stays as it is meanwhile.
        if origin != .pasted {
            mode = .picture
            shot = InboxShot(picture: picture, origin: origin)
        }
        let code = await doors.codeIn(picture.data)
        guard !Task.isCancelled else { return }
        switch code {
        case .tide(let id):
            let link = try? await doors.tideItem(id)?.url
            guard !Task.isCancelled else { return }
            if let link { return paste(link) }
        case .barcode(let digits) where origin != .pasted: return onBarcode(digits)
        case .link(let text) where origin != .pasted: return paste(text)
        default: break
        }
        shot = InboxShot(picture: picture, origin: origin)
        saveShot()
    }

    /// A picture off the clipboard: a tide code's song or album, else it goes in as one, and flies from the panel to its
    /// place.
    func pastePicture(_ data: Data) {
        pictureTask?.cancel()
        pictureTask = Task { [weak self] in
            guard let picture = await InboxShotPicture.open(data), let self, open, !Task.isCancelled else {
                self?.doors.notice(InboxImageCopy.dropKeptFailed)
                return
            }
            await read(picture, origin: .pasted)
        }
    }

    static let pictureKey = "picture"

    /// 保存 (or a picture with no code): it goes in, with the songs found so far, and flies to its place. The panel
    /// doesn't wait for it.
    func saveShot() {
        guard let shot, open else { return }
        let session = session
        if doors.flies { coming = Int64(Date().timeIntervalSince1970 * 1000) }
        leave()
        Task { [weak self] in
            guard let self else { return }
            let id = await doors.keepPicture(shot.picture.data, shot.origin, shot.look)
            guard let id else {
                if self.session == session { lost = true }
                return doors.notice(InboxImageCopy.dropKeptFailed)
            }
            guard self.session == session, leaving else { return }
            land(id, InboxHit(key: Self.pictureKey, kind: .image, title: "", line: "",
                              palette: AppleMusicMapping.palette(nil, key: id),
                              draft: InboxDraft(kind: .image, title: "", artist: "", origin: shot.origin)))
        }
    }

    // MARK: 拍照

    /// 拍照's first tap asks for the camera; the viewfinder opens in the panel, or says why it can't.
    func openCamera() {
        problem = nil
        sightTask?.cancel()
        known = [:]
        sight = .none
        switch doors.camera.access() {
        case .granted: showCamera(.granted)
        case .denied: showCamera(.denied)
        case .unavailable: showCamera(.unavailable)
        case nil:
            let session = session
            Task { [weak self] in
                let ok = await self?.doors.camera.ask() == true
                guard let self, open, self.session == session else { return }
                showCamera(ok ? .granted : .denied)
            }
        }
    }

    private func showCamera(_ access: InboxCameraAccess) {
        mode = .camera
        camera = access
        shot = nil
    }

    /// Something else has the camera, or it is back.
    func cameraAway(_ away: Bool) {
        guard open, mode == .camera else { return }
        if away {
            // What it rested on is gone with it.
            sightTask?.cancel()
            sight = .none
            camera = .unavailable
        } else if camera == .unavailable {
            camera = .granted
        }
    }

    /// Back from Settings with what was missing allowed: on without another tap.
    func cameBack() {
        guard open else { return }
        if mode == .camera, camera == .denied, doors.camera.access() == .granted { showCamera(.granted) }
        if mode == .recognize, recognize?.state == .denied, recognize?.permission() == .granted { recognize?.listen() }
    }

    /// [code] is what the viewfinder rests on now (nil: nothing): what it names is looked up, and the shutter follows.
    func onSight(_ code: InboxPictureCode?) {
        guard open, mode == .camera else { return }
        sightTask?.cancel()
        guard let code else { return sight = .none }
        if let before = known[code] { return sight = before }
        sight = .looking(code)
        sightTask = Task { [weak self] in
            guard let self else { return }
            let next: InboxSight
            do {
                next = try await hit(for: code).map { .found(code, $0) } ?? .seen(code)
            } catch {
                if !Task.isCancelled { sight = .failed(code) }
                return
            }
            guard !Task.isCancelled else { return }
            known[code] = next
            sight = next
        }
    }

    /// What [code] names, to add; nil for nothing. Throws when it couldn't be looked up.
    private func hit(for code: InboxPictureCode) async throws -> InboxHit? {
        switch code {
        case .barcode(let digits): try await doors.barcode(digits).map { Self.barcodeHit(digits, $0) }
        case .link(let text): codeHit(text, await doors.readLink(text))
        case .tide(let id): try await doors.tideItem(id).map { codeHit($0.url, $0.metadata) }
        }
    }

    /// A link in a QR code or behind a tide code: what it names, or (its page not read) the link itself, which is read again once kept.
    private func codeHit(_ text: String, _ read: MusicLinkMetadata?) -> InboxHit {
        let link = OpenInLink.findFirst(text)
        let kind = (read?.kind ?? link?.kind).flatMap(ShareToInbox.kind) ?? .song
        let named = read?.title?.trimmingCharacters(in: .whitespaces) ?? ""
        let title = named.isEmpty ? link?.canonicalUrl ?? text : named
        return InboxHit(key: "link:\(text)", kind: kind, title: title.replacingOccurrences(of: "https://", with: ""),
                        line: read?.artist ?? "", palette: AppleMusicMapping.palette(read?.artworkUrl, key: text),
                        draft: InboxDraft(kind: kind, title: title, artist: read?.artist ?? "", origin: .link), link: text)
    }

    static func appReadLink(_ text: String) async -> MusicLinkMetadata? {
        guard let link = OpenInLink.findFirst(text) else { return nil }
        let lookup = ShareToInbox.shared.lookup
        guard let resolved = await lookup.resolve(link) else { return nil }
        return await lookup.metadata(resolved)
    }

    /// The shutter while the viewfinder holds something: its album or song goes in and flies to its place, or 重试.
    func takeSight() {
        guard open else { return }
        switch sight {
        case .failed(let code): onSight(code)
        case .found(_, let hit):
            guard let link = hit.link else { return leave(with: doors.add(hit.draft), hit) }
            // As pasting it does: kept first, its title filled in by the share's own read.
            let kept = doors.keep(link)
            guard case .saved(let id, _) = kept.outcome else { return paste(link) }
            leave(with: id, hit)
            if let reading = kept.reading {
                Task { [weak self] in if let read = await reading.value { self?.joined(id, read) } }
            }
        default: break
        }
    }

    /// A photo taken in the viewfinder: it stays on the panel, the songs and albums on it looked for meanwhile.
    func onPhoto(_ picture: InboxShotPicture) {
        sightTask?.cancel()
        guard open, mode == .camera else { return }
        sight = .none
        shot = InboxShot(picture: picture, origin: .camera, looking: true)
        mode = .shot
        lookAtShot()
    }

    func retryShot() {
        guard shot?.failed == true else { return }
        shot?.looking = true
        shot?.failed = false
        lookAtShot()
    }

    private func lookAtShot() {
        guard let picture = shot?.picture else { return }
        pictureTask?.cancel()
        pictureTask = Task { [weak self] in
            guard let self else { return }
            @MainActor func show(_ change: (inout InboxShot) -> Void) {
                guard !Task.isCancelled, var now = shot, now.picture == picture else { return }
                change(&now)
                shot = now
            }
            var coded: InboxHit?
            if let code = await doors.codeIn(picture.data) {
                coded = try? await hit(for: code)
                if let coded, case .tide = code {
                    // A share card: the code names its song, and the words beside it are its lyrics or notes.
                    return show {
                        $0.hits = [coded]
                        $0.looking = false
                    }
                }
            }
            if let coded { show { $0.hits = [coded] } }
            let look = await doors.lookAtPicture(picture)
            let hits = Self.once([coded].compactMap { $0 } + look.toShow.map { self.songHit($0, origin: .camera) })
            show {
                $0.hits = hits
                $0.looking = false
                $0.failed = hits.isEmpty && look.unreached
                $0.look = look
            }
        }
    }

    /// → beside 保存: the photo as a print with what was found under it. It isn't kept by this.
    func openShotPage() { shot?.page = true }
    func closeShotPage() { shot?.page = false }

    // MARK: 音频

    /// An audio file picked: copied in, its tags read; it plays at once.
    func keepAudioFile(_ url: URL) {
        guard open else { return }
        problem = nil
        mode = .file
        let session = session
        Task { [weak self] in
            guard let self else { return }
            let imported = await doors.keepAudio(url)
            let here = open && mode == .file && self.session == session
            if case let .kept(entryId, wasListed, title, artist, _) = imported {
                guard here else { return }
                let art = doors.entry(entryId)?.artworkUrl
                let hit = InboxHit(key: Self.keptKey, kind: .song, title: title, line: artist,
                                   palette: AppleMusicMapping.palette(InboxAudioFiles.resolve(art), key: entryId),
                                   draft: InboxDraft(kind: .song, title: title, artist: artist, origin: .file))
                if wasListed { leave() } else { leave(with: entryId, hit) }
                revealAfter = entryId
            } else if here {
                // Said in the panel while it is there.
                mode = .pick
                problem = .file(ShareRefusal(imported))
            } else {
                doors.notice(InboxAddCopy.fileFailed)
            }
        }
    }

    func audioPickFailed() { problem = .file(nil) }

    // MARK: 听歌识曲

    func identify() {
        problem = nil
        recognize?.stop()
        let model = doors.recognizer()
        recognize = model
        mode = .recognize
        model.begin()
    }

    /// 加入收件箱 on the found song: it flies from the panel to its place.
    func addRecognized() {
        guard open, case .found(let song) = recognize?.state else { return }
        let draft = InboxRecognizeModel.draft(song)
        let hit = InboxHit(key: "recognized", kind: .song, title: song.title, line: song.artist,
                           palette: AppleMusicMapping.palette(song.artworkURL, key: song.title), draft: draft)
        leave(with: doors.add(draft), hit)
    }
}

/// Reads words and pictures for the songs they name, and keeps a picture with what was read (Android InboxImages.look).
@MainActor
struct InboxLooker {
    var reader: InboxTextReading = VisionTextReader()
    var names: InboxNameReader = .app
    var finder = InboxImageFinder()
    var images: InboxImages = .shared

    static var app: InboxLooker {
        #if DEBUG
        if let demo = InboxAddDemo.looker { return demo }
        #endif
        return InboxLooker()
    }

    /// Typed words, a line each, laid out one under another as a picture's would be.
    func words(_ text: String) async -> InboxLook {
        let said = text.split(whereSeparator: \.isNewline).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        let lines = said.enumerated().map { i, line in
            InboxImageLine(text: line, left: 0, top: i * 60, right: max(line.count, 1) * 24, bottom: i * 60 + 40)
        }
        return await look(lines)
    }

    func picture(_ picture: InboxShotPicture) async -> InboxLook {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("inbox-shot-\(picture.id.uuidString).jpg")
        defer { try? FileManager.default.removeItem(at: url) }
        let w = picture.image.cgImage?.width ?? 0, h = picture.image.cgImage?.height ?? 0
        let data = picture.data
        let wrote = await Task.detached { (try? data.write(to: url)) != nil }.value
        guard wrote, w > 0, let read = try? await reader.read(url, width: w, height: h) else { return InboxLook() }
        return await look(InboxImageText.merge(read), width: w, height: h)
    }

    private func look(_ lines: [InboxImageLine], width: Int = 0, height: Int = 0) async -> InboxLook {
        guard lines.contains(where: { !$0.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }), !Task.isCancelled else {
            return InboxLook(reading: .init(lines: [], width: width, height: height, names: [], by: .rules))
        }
        let read = await names.read(lines)
        let reading = InboxLook.Reading(lines: lines, width: width, height: height, names: read.candidates, by: read.by)
        guard !read.candidates.isEmpty, !Task.isCancelled else { return InboxLook(textSent: read.textSent, reading: reading) }
        let looked = await finder.look(read.candidates, readText: lines.map(\.text).joined(separator: "\n"))
        // No account at all is no failure to reach one.
        return InboxLook(songs: read.candidates.compactMap { looked.settled[$0] ?? nil },
                         unreached: looked.settled.count < read.candidates.count && !finder.accounts().isEmpty, textSent: read.textSent,
                         reading: reading)
    }

    /// Keeps the picture in [data]; what [look] read is put beside it, so it is neither read nor sent anywhere twice.
    func keep(_ data: Data, _ origin: InboxOrigin, _ look: InboxLook?) async -> String? {
        let made = await images.importTogether([.data(data, name: nil)], origin: origin)
        guard let entryId = made.entryId, let id = made.pictures.first else { return nil }
        let store = images.store
        guard let look, let reading = look.reading, let image = store.picture(id), image.textState == .pending else { return entryId }
        guard !reading.lines.isEmpty else {
            store.setImageText(id, state: .none, text: nil, lines: [])
            return entryId
        }
        // As the kept copy lies: it may be smaller than what was read.
        let sx = reading.width > 0 ? Double(image.width) / Double(reading.width) : 1
        let sy = reading.height > 0 ? Double(image.height) / Double(reading.height) : 1
        let lines = reading.lines.map { l in
            InboxImageLine(text: l.text, left: Int(Double(l.left) * sx), top: Int(Double(l.top) * sy),
                           right: Int(Double(l.right) * sx), bottom: Int(Double(l.bottom) * sy), angle: l.angle)
        }
        store.setImageText(id, state: .read, text: lines.map(\.text).joined(separator: "\n"), lines: lines)
        if look.textSent { store.markImageTextSent(id) }
        store.setImageNames(id, reading.names, by: reading.by, textSent: look.textSent)
        // Names no account answered for are looked for again by the Inbox's own worker.
        if !look.unreached { store.setImageSongs(id, look.songs, namesBy: nil) }
        images.poke()
        return entryId
    }
}

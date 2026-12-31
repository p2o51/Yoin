import CryptoKit
import Foundation
import ImageIO
import UniformTypeIdentifiers

/// What the page asks the accounts right now, and what they couldn't say.
@MainActor
@Observable
final class InboxLookUps {
    /// One song asked of one account.
    struct LookUp: Hashable, Sendable {
        var entryId: String
        var key: String
        var profileId: String
    }

    /// A song put on the list turned out to be one that is there already ([key]), the only one left.
    struct Same: Hashable, Sendable {
        var entryId: String
        var was: String
        var key: String
    }

    fileprivate(set) var looking: Set<LookUp> = []
    /// Asked, and the account couldn't be: they are asked again once the network or the accounts change.
    fileprivate(set) var unanswered: Set<LookUp> = []
    fileprivate(set) var same: Same?
}

/// Screenshots and photos in the Inbox (YOI-97, the Inbox as a scrapbook; Android data/inbox/image/InboxImages.kt).
/// Each one shared in, picked or pasted is copied into the app's own Inbox image folder ([directory]: private, never
/// backed up), made no larger than it needs to be (turned the right way up) and kept as an image entry on top of the
/// list at once. Then, in the background and one at a time: its text is read on the device ([reader]), the names in
/// it picked out ([names]: Apple's on-device model, else the AI service set up in Settings, else the rules) and looked
/// for in the listener's accounts ([finder]). Both answers are kept in the Inbox's book, so neither is worked out
/// twice. The picture never leaves the device; its text does only when the AI service in Settings is asked.
///
/// Several of one thing are one entry (YOI-226): each picture is read by itself, and their songs are one list
/// (`InboxPictures.songs`). The copies live as long as the entry is listed or archived ([sweep]).
@MainActor
final class InboxImages {
    static let shared = InboxImages(store: .shared)

    enum Imported: Equatable, Sendable {
        case kept(entryId: String, wasListed: Bool)
        /// Not a picture iOS can open.
        case notImage
        /// Larger than [maxInputBytes].
        case tooLarge
        /// It couldn't be read (the app took it back, the disk is full).
        case failed
    }

    /// A picture handed in: its bytes, or the file they are in ([move]: removed once read).
    enum Source: Sendable {
        case data(Data, name: String?)
        case file(URL, name: String?, move: Bool)
    }

    /// What became of pictures handed in together, each by itself: one that can't be kept keeps none of the others out.
    /// [pictures]: the ids of those kept, in the entry's order; [fresh]: how many of them weren't there before.
    struct Together: Equatable, Sendable {
        var each: [Imported]
        var entryId: String?
        var pictures: [String] = []
        var fresh = 0
    }

    let store: InboxStore
    let directory: URL
    let lookUps = InboxLookUps()
    /// What was copied in another app and brought back to an entry's pictures.
    let copied: CopiedIntoPictures
    /// The pictures coming in now, by stem: no entry holds them yet.
    private var incoming: Set<String> = []
    var reader: InboxTextReading = VisionTextReader()
    var names: InboxNameReader = .app
    var finder = InboxImageFinder()
    var clock: () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }
    var newStem: () -> String = { UUID().uuidString.lowercased() }

    init(store: InboxStore, directory: URL = InboxImages.directory) {
        self.store = store
        self.directory = directory
        copied = CopiedIntoPictures(store: store)
        copied.images = self
    }

    /// How long a copy outlives its entry leaving the list: the archive's Undo has had its time.
    nonisolated static let graceMs: Int64 = 30_000
    /// The largest picture taken in.
    nonisolated static let maxInputBytes: Int64 = 40 * 1024 * 1024
    /// Kept no wider than this: a phone screenshot's width, text still sharp.
    nonisolated static let maxWidth = 1600
    /// Kept no larger than this many pixels (a long scrolling screenshot fits).
    nonisolated static let maxPixels = 16 * 1024 * 1024
    /// A copy kept as it came is no larger than this.
    nonisolated static let maxKeptBytes: Int64 = 12 * 1024 * 1024
    /// Most pictures taken in at a time (a share or a pick of many).
    nonisolated static let maxPerShare = OpenInInbox.maxImages

    /// The app's Inbox image folder: Application Support/Inbox/images.
    nonisolated static var directory: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        return base.appendingPathComponent("Inbox", isDirectory: true).appendingPathComponent("images", isDirectory: true)
    }

    /// Where [image]'s copy is now.
    func url(_ image: InboxImage) -> URL { directory.appendingPathComponent(image.fileName) }

    // MARK: Taking pictures in

    /// Keeps the picture in [data]; [name] is its file name as the app gave it, [appName] the app it came from.
    func importData(_ data: Data, name: String?, origin: InboxOrigin, appName: String? = nil) async -> Imported {
        await importTogether([.data(data, name: name)], origin: origin, appName: appName).each[0]
    }

    /// Copies [sources] in and keeps them as one entry, in their order (shared or picked together, they are of one
    /// thing), or adds them to the entry [into].
    func importTogether(_ sources: [Source], origin: InboxOrigin, appName: String? = nil, into: String? = nil) async -> Together {
        struct Taken { var hash: String; var kept: Kept; var screenshot: Bool }
        enum Took { case taken(Taken), not(Imported) }
        var stems: [String] = []
        defer { incoming.subtract(stems) }
        var took: [Took] = []
        for source in sources {
            let stem = newStem()
            stems.append(stem)
            incoming.insert(stem)
            do { try prepareDirectory() } catch {
                took.append(.not(.failed))
                continue
            }
            switch await Task.detached(priority: .userInitiated, operation: { [directory] in Self.take(source, into: directory, stem: stem) }).value {
            case .success(let one):
                took.append(.taken(Taken(hash: one.hash, kept: one.kept, screenshot: Self.looksLikeScreenshot(
                    name: one.name, mime: one.kept.mime, width: one.kept.width, height: one.kept.height))))
            case .failure(let why): took.append(.not(why.imported))
            }
        }
        let good = took.compactMap { if case .taken(let one) = $0 { one } else { nil } }
        guard !good.isEmpty else { return Together(each: took.map { if case .not(let why) = $0 { why } else { .failed } }) }
        let new = good.map { one in
            InboxNewPicture(hash: one.hash) { entryId in
                InboxImage(entryId: entryId, fileName: one.kept.fileName, mimeType: one.kept.mime, width: one.kept.width,
                           height: one.kept.height, sizeBytes: one.kept.bytes, contentHash: one.hash, screenshot: one.screenshot,
                           appName: appName)
            }
        }
        let there: (InboxImage) -> Bool = { [directory] in
            FileManager.default.fileExists(atPath: directory.appendingPathComponent($0.fileName).path)
        }
        var entryId = into
        var wasListed = true
        var kept: [String: InboxImage] = [:]
        var fresh = Set(good.map(\.hash))
        if let into {
            let added = store.addImages(into, new, copyExists: there)
            kept = added?.pictures ?? [:]
            fresh = added?.fresh ?? []
        } else {
            let made = store.keepImages(new, origin: origin, appName: appName, copyExists: there)
            entryId = made.result.entryId
            wasListed = made.result.wasListed
            kept = made.pictures
        }
        // A copy no row has: the picture was there already, twice among these, or its entry is gone.
        let used = Set(kept.values.map(\.fileName))
        for one in good where !used.contains(one.kept.fileName) {
            try? FileManager.default.removeItem(at: directory.appendingPathComponent(one.kept.fileName))
        }
        poke()
        let ids = good.compactMap { kept[$0.hash]?.id }.uniqued()
        return Together(each: took.map {
            switch $0 {
            case .not(let why): why
            case .taken(let one): if let entryId, kept[one.hash] != nil { .kept(entryId: entryId, wasListed: wasListed) } else { .failed }
            }
        }, entryId: ids.isEmpty ? nil : entryId, pictures: ids, fresh: fresh.count)
    }

    private struct NotTaken: Error { var imported: Imported }

    /// [source] copied into [dir] as it will be kept, or why it wasn't.
    private nonisolated static func take(_ source: Source, into dir: URL, stem: String) -> Result<(hash: String, kept: Kept, name: String?), NotTaken> {
        let data: Data
        let name: String?
        switch source {
        case .data(let bytes, let said): (data, name) = (bytes, said)
        case .file(let url, let said, let move):
            let scoped = url.startAccessingSecurityScopedResource()
            defer {
                if scoped { url.stopAccessingSecurityScopedResource() }
                if move { try? FileManager.default.removeItem(at: url) }
            }
            let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize).map(Int64.init)
            if let size, size > maxInputBytes { return .failure(NotTaken(imported: .tooLarge)) }
            guard let bytes = try? Data(contentsOf: url) else { return .failure(NotTaken(imported: .failed)) }
            (data, name) = (bytes, said ?? url.lastPathComponent)
        }
        guard !data.isEmpty else { return .failure(NotTaken(imported: .failed)) }
        guard Int64(data.count) <= maxInputBytes else { return .failure(NotTaken(imported: .tooLarge)) }
        guard let kept = normalize(data, into: dir, stem: stem) else { return .failure(NotTaken(imported: .notImage)) }
        return .success((SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined(), kept, name))
    }

    // MARK: The worker

    private var working = false
    private var again = false

    /// Wakes the worker: something may be waiting to be read or looked for. One picture at a time, in the order
    /// they were listed.
    func poke() {
        if working {
            again = true
            return
        }
        working = true
        Task { [weak self] in
            guard let self else { return }
            repeat {
                again = false
                await workAll()
            } while again
            working = false
        }
    }

    /// Waits until the worker is idle (tests).
    func idle() async {
        while working { try? await Task.sleep(for: .milliseconds(20)) }
    }

    private func workAll() async {
        for image in store.imagesToWork {
            if image.textState == .pending { await read(image) }
            if let now = store.picture(image.id), now.textState == .read, now.songsState == .pending,
               store.entry(now.entryId)?.state == .inbox {
                await check(now)
            }
        }
    }

    /// Reads [image]'s words now.
    private func read(_ image: InboxImage) async {
        // The listener's own songs stay on the list, in the lines as they are read now.
        func keep(_ state: InboxImageTextState, _ lines: [InboxImageLine] = []) {
            let own = (store.picture(image.id)?.songs ?? []).map { song -> ImageSong in
                if song.added { return song.readAgain(lines) }
                var song = song
                song.also = []
                return song
            }
            store.setImageText(image.id, state: state, text: lines.isEmpty ? nil : lines.map(\.text).joined(separator: "\n"),
                               lines: lines, songs: own)
        }
        let file = url(image)
        guard FileManager.default.fileExists(atPath: file.path) else { return keep(.failed) }
        do {
            let readings = try await reader.read(file, width: image.width, height: image.height)
            // Cleared or read again meanwhile: this reading is for nothing.
            guard store.picture(image.id)?.textState == .pending else { return }
            let lines = InboxImageText.merge(readings)
            let empty = lines.allSatisfy { $0.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            keep(empty ? .none : .read, empty ? [] : lines)
        } catch {
            keep(.failed)
        }
    }

    /// What earlier look-ups of a picture's names settled, by its id, while some are still to be asked about; good for the
    /// accounts asked.
    private var rounds: [String: (accounts: [String], settled: [InboxImageCandidate: ImageSong?])] = [:]

    /// Picks the names out of [image]'s text (once: they are kept) and looks for them; those no account answered for
    /// are kept as not looked for and tried again later, they alone ([retryUnreached]; by itself once an account that
    /// asked to be left alone has been).
    private func check(_ image: InboxImage) async {
        let id = image.id
        let candidates: [InboxImageCandidate]
        if let kept = image.names {
            candidates = kept
        } else {
            let read = await names.read(image.lines) { [store] in store.markImageTextSent(id) }
            guard store.picture(id)?.textState == .read else { return }
            store.setImageNames(id, read.candidates, by: read.by, textSent: read.textSent)
            candidates = read.candidates
        }
        let text = image.text ?? image.lines.map(\.text).joined(separator: "\n")
        let accounts = finder.accounts().map(\.id)
        let earlier = rounds[id].flatMap { $0.accounts == accounts ? $0.settled : nil } ?? [:]
        let looked = await finder.look(candidates.filter { earlier[$0] == nil }, readText: text)
        // Cleared or read again meanwhile: these names are another reading's.
        guard let now = store.picture(id), now.textState == .read, now.names == candidates else { return }
        let settled = earlier.merging(looked.settled) { _, new in new }
        let others = store.pictures(now.entryId).shown.filter { $0.id != id }.flatMap(\.songs)
        var keys = Set<String>()
        let songs = candidates.compactMap { name -> ImageSong? in
            if let song = settled[name] { return song }
            // Not reached: what was found before is no less true.
            if let was = now.songs.first(where: {
                $0.names(name.key, name.title, name.artist) || !$0.added && $0.alsoNamed(name.title, name.artist)
            }), !was.answers.isEmpty { return was }
            return name.weak ? nil : looked.left[name]
        }.filter { keys.insert($0.key).inserted }.oneRowEach().withHandMade(now.songs).map { $0.asOn(others) }
        if looked.left.isEmpty {
            rounds[id] = nil
            store.setImageSongs(id, songs, namesBy: nil)
        } else {
            rounds[id] = (accounts, settled)
            store.setImageUnreached(id, songs)
            if let rest = looked.rest { goOn(in: rest) }
        }
    }

    /// The names left because an account wants to be left alone are looked for once it has been.
    private func goOn(in rest: TimeInterval) {
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(rest))
            self?.retryUnreached()
        }
    }

    // MARK: What the page asks

    /// 重新识别 the picture [id]: read again from the start. A song torn off of it is wanted again if it is named, and so it
    /// is on the entry's other pictures; the listener's own and what they put right stay.
    func reread(_ id: String) {
        guard let image = store.picture(id) else { return }
        let torn = Set(image.songs.filter(\.dismissed).map(\.key))
        if !torn.isEmpty {
            store.editSongs(image.entryId) { pictures in
                Dictionary(uniqueKeysWithValues: pictures.rows.filter { $0.id != id }.map { other in
                    (other.id, other.songs.map { song in
                        var song = song
                        if torn.contains(song.key) { song.dismissed = false }
                        return song
                    })
                })
            }
        }
        rounds[id] = nil
        store.clearImageReading(id, state: .pending, songs: image.songs.filter { !$0.dismissed && ($0.byHand || $0.touched) })
        poke()
    }

    /// 清除识别结果 of the picture [id]: the words read and the songs found on it go; the picture stays, and so do the songs
    /// the listener put there.
    func clear(_ id: String) {
        guard let image = store.picture(id) else { return }
        rounds[id] = nil
        store.clearImageReading(id, state: .cleared, songs: image.songs.filter { !$0.dismissed && $0.byHand })
    }

    /// 再找一次: the names on [entryId]'s pictures looked up again (an account added since, a search that failed).
    func recheck(_ entryId: String) {
        if store.recheckImages(entryId) { poke() }
    }

    /// Its page opened: a read that failed, or a look-up no account answered, is tried again now.
    func opened(_ entryId: String) {
        let read = store.retryImages(entryId)
        let looked = store.retryUnreached(entryId)
        if read || looked { poke() }
    }

    /// The network back, Yoin in front, an account added: the names no account could be asked about, again.
    func retryUnreached() {
        if store.retryUnreached() { poke() }
        Task { await copied.readAll() }
        let waiting = lookUps.unanswered
        if !waiting.isEmpty { Task { await lookUp(Array(waiting)) } }
    }

    // MARK: An entry's pictures

    /// The picture [id] taken out of its entry, its songs with it, unless another picture names them or the listener put
    /// them on the list; [putPictureBack] brings all of it back until [sweep] has let it go. False when it isn't there, or
    /// is the only one: that is the entry's to archive.
    func takePictureOut(_ id: String) -> Bool {
        guard let image = store.picture(id), store.pictures(image.entryId).shown.contains(where: { $0.id != id }),
              store.takeOutImage(id) else { return false }
        sweep(after: .milliseconds(Self.graceMs + 1_000))
        return true
    }

    /// [takePictureOut] undone; false: it has gone for good.
    @discardableResult
    func putPictureBack(_ id: String) -> Bool {
        guard store.takeOutImage(id, back: true) else { return false }
        poke()
        return true
    }

    /// 从图片中移除: the song [key] torn off [entryId]'s list, as it was before; nil when it isn't there.
    func remove(_ entryId: String, key: String) -> TornOff? {
        guard let row = store.pictures(entryId).song(key) else { return nil }
        var gone = row.song
        gone.dismissed = true
        store.editSongs(entryId) { $0.changed(row, gone) }
        return TornOff(row)
    }

    /// [remove] undone.
    func putBack(_ entryId: String, _ torn: TornOff) { store.editSongs(entryId) { $0.putBack(torn) } }

    /// Changes the song [key] of [entryId]'s list; nothing when it isn't there (any more).
    func updateSong(_ entryId: String, key: String, _ change: (ImageSong) -> ImageSong) {
        store.editSongs(entryId) { pictures in
            pictures.song(key).map { pictures.changed($0, change($0.song)) } ?? [:]
        }
    }

    // MARK: A song put on the list by the listener, and what one account has

    typealias LookUp = InboxLookUps.LookUp

    /// Puts [song] (`ImageSong.added`) on top of [entryId]'s list, unless its words name a song that is there. [on]: where
    /// its words stand on each picture they are from; none: on the first. The song's key, and whether it is new there.
    func add(_ entryId: String, _ song: ImageSong, on: [String: [ImageSpan]] = [:]) -> (key: String, isNew: Bool) {
        let pictures = store.pictures(entryId)
        if let there = pictures.songs.first(where: { $0.isKnownAs(song.key) || $0.song.reads(song.query) }) { return (there.key, false) }
        var places = on.filter { id, _ in pictures.shown.contains { $0.id == id } }
        if places.isEmpty, let first = pictures.shown.first { places = [first.id: []] }
        var song = song
        song.addedAt = clock()
        store.editSongs(entryId) { $0.put(song, on: places) }
        return (song.key, true)
    }

    /// What [profileId]'s account has for the song [key], asked now and kept. [justAdded]: the listener put it on the list
    /// this moment, and if it turns out to be one that is there already, there is one row (`InboxLookUps.same`). At any
    /// other time no answer takes a row away: another account may know two songs of the list as one.
    func lookUp(_ entryId: String, key: String, profileId: String, justAdded: Bool = false) async {
        await lookUp([LookUp(entryId: entryId, key: key, profileId: profileId)], justAdded: justAdded)
    }

    /// Each of [asks] that isn't being asked already, in their order.
    func lookUp(_ asks: [LookUp], justAdded: Bool = false) async {
        let own = asks.filter { !lookUps.looking.contains($0) }
        guard !own.isEmpty else { return }
        lookUps.looking.formUnion(own)
        lookUps.unanswered.subtract(own)
        let running = own.map { ask in
            Task { @MainActor in
                await answer(ask, justAdded: justAdded)
                lookUps.looking.remove(ask)
            }
        }
        for one in running { await one.value }
    }

    private func answer(_ ask: LookUp, justAdded: Bool) async {
        while let row = store.pictures(ask.entryId).song(ask.key) {
            // A song that came as a link: first what it is.
            if row.song.link?.read == false {
                guard await copied.readSong(ask.entryId, key: row.key) else {
                    lookUps.unanswered.insert(ask)
                    return
                }
                continue
            }
            guard let answer = await finder.answer(in: ask.profileId, for: row.song,
                                                   readText: store.pictures(ask.entryId).text(of: row)) else {
                lookUps.unanswered.insert(ask)
                goOn(with: ask.profileId)
                return
            }
            let pictures = store.pictures(ask.entryId)
            guard let now = pictures.song(ask.key) else { return }
            let picked = now.song.answers[ask.profileId]?.fixed == true
            // Put right meanwhile: that was the answer for the name it had. This account's own pick stands.
            guard picked || now.song.asked == row.song.asked else { continue }
            let others = !justAdded || !now.song.added || !now.song.answers.isEmpty || !answer.found ? [] : pictures.songs.filter {
                $0.key != now.key && $0.song.answers[ask.profileId]?.found == true
            }
            let twin = others.first { $0.song.answers[ask.profileId]?.mediaId == answer.mediaId } ?? others.first { other in
                // A text's song, found as another release than the picture's own reading of it: still one song.
                guard now.song.from != nil, !other.song.byHand, !other.song.touched, let found = other.song.answers[ask.profileId] else { return false }
                return now.song.isSame(as: other.song, found: found, title: answer.title, artist: answer.artist)
            }
            if let twin, let from = now.song.from, !twin.song.byHand, !twin.song.touched {
                copied.took(from, twin.copies)
                let both = now.song.withAnswers(twin.song.answers.filter(\.value.found).merging([ask.profileId: answer]) { _, own in own })
                store.editSongs(ask.entryId) { $0.tookIn(now, twin, both) }
                return
            }
            if let twin {
                store.editSongs(ask.entryId) { $0.joined(now, twin) }
                lookUps.same = .init(entryId: ask.entryId, was: now.key, key: twin.key)
            } else if !picked {
                store.editSongs(ask.entryId) { $0.changed(now, now.song.withAnswer(ask.profileId, answer)) }
            }
            return
        }
    }

    private var goingOn = Set<String>()

    /// What [profileId]'s account wasn't asked because it wants to be left alone, once it has been.
    private func goOn(with profileId: String) {
        let rest = finder.asking.rest(profileId)
        guard rest > 0, goingOn.insert(profileId).inserted else { return }
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(rest))
            guard let self else { return }
            goingOn.remove(profileId)
            await lookUp(lookUps.unanswered.filter { $0.profileId == profileId })
        }
    }

    /// Every song of [entryId] that [profileId]'s account hasn't answered for, asked now, from the top of the first picture.
    func lookIn(_ entryId: String, profileId: String) async {
        let pictures = store.pictures(entryId)
        // The names read are the worker's while it is still to look for them.
        let settled = Set(pictures.shown.filter { $0.songsState == .checked }.map(\.id))
        let order = Dictionary(uniqueKeysWithValues: pictures.shown.enumerated().map { ($0.element.id, $0.offset) })
        let read = pictures.shown.map { ($0.text ?? "").components(separatedBy: "\n") }
        func place(_ row: ItemSong) -> (Int, Int) {
            guard let first = row.copies.compactMap({ copy in order[copy.picture].map { ($0, copy.song) } }).min(by: { $0.0 < $1.0 })
            else { return (.max, 0) }
            return (first.0, InboxImageFinder.place(first.1.candidateTitle, first.1.lines, in: read[first.0]))
        }
        let songs = pictures.songs.filter { row in
            row.song.answers[profileId] == nil && row.copies.contains { $0.song.byHand || settled.contains($0.picture) }
        }
        await lookUp(songs.map { ($0, place($0)) }.sorted { $0.1 < $1.1 }.map {
            LookUp(entryId: entryId, key: $0.0.key, profileId: profileId)
        })
    }

    /// The songs a search for [query] turns up in [profileId]'s account: what 换一首 chooses from; nil: not reached.
    func choices(_ profileId: String, _ query: String) async -> [ImageSearchHit]? {
        await finder.choices(in: profileId, query, count: Self.choices)
    }

    /// How many songs 换一首 offers.
    nonisolated static let choices = 8

    /// The songs found on [entryId]'s pictures (not torn off), as they are in [profileId]'s account, in the list's order
    /// (全部添加到播放列表), and how many it hasn't.
    func foundIn(_ entryId: String, profileId: String) async -> (matches: [ImageMatch], missing: Int) {
        let pictures = store.pictures(entryId)
        let found = pictures.songs.filter { $0.song.answers.values.contains(where: \.found) }
        let running = found.map { row in
            let text = pictures.text(of: row)
            return Task { @MainActor [finder] in await finder.match(in: profileId, for: row.song, readText: text) }
        }
        var all: [ImageMatch?] = []
        for one in running { all.append(await one.value) }
        var ids = Set<String>()
        return (all.compactMap { $0 }.filter { ids.insert("\($0.provider ?? ""):\($0.mediaId ?? "")").inserted }, all.filter { $0 == nil }.count)
    }

    // MARK: Files

    /// Deletes the copies of entries neither listed nor archived once [graceMs] has passed since they left, those of
    /// pictures taken out of their entry that long ago, and anything else in the folder that old no entry holds. What goes
    /// is settled at once, the files off the main thread ([InboxFileSweep]): the task is done when they are gone.
    @discardableResult
    func sweep(graceMs: Int64 = InboxImages.graceMs) -> Task<Void, Never> {
        guard store.knowsItsFiles else { return Task {} }
        let now = clock()
        var keep = Set<String>()
        var drop = Set<String>()
        for (image, entry) in store.imagesWithEntries {
            let stays = entry?.state == .inbox || (store.unlimited && entry?.state == .archived)
                || entry.map { now - $0.updatedAt < graceMs } ?? false
            let out = image.takenOutAt.map { now - $0 >= graceMs } ?? false
            if stays, !out {
                keep.insert(image.fileName)
            } else {
                // What the listener put on the list while looking at this one stays on it.
                if stays { store.editSongs(image.entryId) { $0.handedOn(image) } }
                rounds[image.id] = nil
                store.deleteImage(image.id)
                drop.insert(image.fileName)
            }
        }
        return Task { [directory, store, keep, drop] in
            await InboxFileSweep.run(in: directory, keep: keep, drop: drop, now: now, graceMs: graceMs,
                                     ready: { await store.written() }, held: { self.holds($0) })
        }
    }

    /// Whether an entry has [file] now, or it is coming in.
    private func holds(_ file: String) -> Bool {
        incoming.contains((file as NSString).deletingPathExtension)
            || store.book.images.values.contains { $0.fileName == file }
    }

    /// Sweeps once [delay] has passed (an archive's Undo).
    func sweep(after delay: Duration) {
        Task { @MainActor [weak self] in
            try? await Task.sleep(for: delay)
            self?.sweep()
        }
    }

    private func prepareDirectory() throws {
        var dir = directory
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? dir.setResourceValues(values)
    }

    // MARK: Pictures as they are kept

    struct Kept: Sendable {
        var fileName: String
        var mime: String
        var width: Int
        var height: Int
        var bytes: Int64
    }

    /// [data] written into [dir] as it will be kept: as it came when it is a JPEG or PNG of a sensible size the right
    /// way up; else decoded, turned upright, scaled to fit [maxWidth] and [maxPixels], and written as a JPEG. Nil when
    /// it isn't a picture iOS can open.
    nonisolated static func normalize(_ data: Data, into dir: URL, stem: String) -> Kept? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil), CGImageSourceGetCount(source) > 0,
              let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let w = props[kCGImagePropertyPixelWidth] as? Int, let h = props[kCGImagePropertyPixelHeight] as? Int,
              w > 0, h > 0 else { return nil }
        let orientation = (props[kCGImagePropertyOrientation] as? UInt32) ?? 1
        let type = CGImageSourceGetType(source).map { $0 as String }
        let asIs: (ext: String, mime: String)? = switch type {
        case UTType.jpeg.identifier: ("jpg", "image/jpeg")
        case UTType.png.identifier: ("png", "image/png")
        default: nil
        }
        // Rotated a quarter turn: the upright copy is the other way round.
        let quarter = orientation >= 5 && orientation <= 8
        let (uw, uh) = quarter ? (h, w) : (w, h)
        if let asIs, orientation == 1, w <= maxWidth, w * h <= maxPixels, Int64(data.count) <= maxKeptBytes {
            let name = "\(stem).\(asIs.ext)"
            guard (try? data.write(to: dir.appendingPathComponent(name), options: .atomic)) != nil else { return nil }
            return Kept(fileName: name, mime: asIs.mime, width: w, height: h, bytes: Int64(data.count))
        }
        let scale = min(1.0, Double(maxWidth) / Double(uw), (Double(maxPixels) / Double(uw * uh)).squareRoot())
        let longest = Int((Double(max(uw, uh)) * scale).rounded())
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(longest, 1),
            kCGImageSourceShouldCacheImmediately: true,
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        let name = "\(stem).jpg"
        let out = dir.appendingPathComponent(name)
        guard let dest = CGImageDestinationCreateWithURL(out as CFURL, UTType.jpeg.identifier as CFString, 1, nil) else { return nil }
        CGImageDestinationAddImage(dest, image, [kCGImageDestinationLossyCompressionQuality: 0.9] as CFDictionary)
        guard CGImageDestinationFinalize(dest) else { return nil }
        let bytes = (try? out.resourceValues(forKeys: [.fileSizeKey]).fileSize).map(Int64.init) ?? 0
        return Kept(fileName: name, mime: "image/jpeg", width: image.width, height: image.height, bytes: bytes)
    }

    nonisolated static let screenshotNames = ["screenshot", "screen_shot", "screen shot", "截屏", "截图", "スクリーンショット",
                                              "スクショ", "capture"]

    /// By its name ("Screenshot 2026…"), else by its kind and shape (a tall PNG) (Android looksLikeScreenshot).
    nonisolated static func looksLikeScreenshot(name: String?, mime: String?, width: Int, height: Int) -> Bool {
        let n = (name ?? "").lowercased()
        if screenshotNames.contains(where: { n.contains($0) }) { return true }
        return (mime == "image/png" || mime == "image/webp") && Double(height) >= Double(width) * 1.6
    }
}

private extension ImageSong {
    /// Whether this is the name [key] ([title] by [artist]) stands for, though another song may have its title now.
    func names(_ key: String, _ title: String, _ artist: String?) -> Bool {
        if self.key == key { return true }
        guard !byHand, let own = candidateArtist, let artist else { return false }
        return ImageNames.fold(candidateTitle) == ImageNames.fold(title) && ImageNames.fold(own) == ImageNames.fold(artist)
    }
}

extension [ImageSong] {
    /// Hand-made changes since (a song saved, torn off or picked) stand, and so does a song the listener put there; one read
    /// now that is that very song is another place it stands at, not a second row.
    func withHandMade(_ before: [ImageSong]) -> [ImageSong] {
        let read = before.filter { !$0.byHand }
        let merged = map { song -> ImageSong in
            var song = song
            guard let was = read.first(where: { $0.names(song.key, song.candidateTitle, song.candidateArtist) }) else { return song }
            // Words of the picture that turned out to be this song are marked still.
            song.also = (song.also + was.also.filter { !$0.spans.isEmpty }).uniqued()
            guard was.touched || was.dismissed else { return song }
            // Its other accounts' answers are as new as the look-up; but not once the listener made it another song.
            let known = was.answers
            var own = was.isStill(song) ? was.withAnswers(song.answers.filter { known[$0.key] == nil }) : was
            own.key = song.key
            own.lines = song.lines
            own.also = song.also
            return own
        }
        // One put right by hand whose name isn't read this time, too.
        let lost = read.filter { own in
            own.touched && !own.dismissed && !contains { own.names($0.key, $0.candidateTitle, $0.candidateArtist) }
        }
        return (before.filter(\.added) + merged + lost + before.filter { $0.byHand && !$0.added }).takenIn()
    }
}

import Foundation

// Pictures kept in the Inbox (YOI-97; Android InboxRepository's images half): kept beside their entries in the same
// book, so every change is still one write of the whole Inbox.

/// A picture to keep: the [hash] of its bytes, and its row in the entry it goes into.
struct InboxNewPicture {
    var hash: String
    var row: (_ entryId: String) -> InboxImage
}

/// What keeping pictures did: the add, and each picture as the entry has it, by its hash (Android InboxImageKept).
struct InboxImageKept: Hashable, Sendable {
    var result: InboxAddResult
    var pictures: [String: InboxImage]
}

/// Pictures added to an entry: each as it has it, and which weren't there before (Android InboxImagesAdded).
struct InboxImagesAdded: Hashable, Sendable {
    var pictures: [String: InboxImage]
    var fresh: Set<String>
}

extension InboxBook {
    /// What the same pictures are found by, in whatever order they come.
    static func imageKey(_ hashes: [String]) -> String { "\(InboxKind.image.rawValue)|\(hashes.sorted().joined(separator: "+"))" }

    /// [entryId]'s pictures in their order, those taken out among them.
    func imageRows(_ entryId: String) -> [InboxImage] {
        InboxPictures.ordered(images.values.filter { $0.entryId == entryId })
    }

    private func shownImages(_ entryId: String) -> [InboxImage] { imageRows(entryId).filter { $0.takenOutAt == nil } }

    private static func byHash(_ rows: [InboxImage]) -> [String: InboxImage] {
        Dictionary(rows.map { ($0.contentHash, $0) }, uniquingKeysWith: { a, _ in a })
    }

    /// Keeps [pictures], shared or picked together, as one image entry on top of the list, in their order, each of them
    /// once. The same ones again are the same entry brought to the top, and so are some of one that is listed: it holds
    /// them all already. What was read off one that is there and what the listener did stay, whether its copy is still
    /// there ([copyExists]) or gone (a new phone has the backup's list and none of the pictures): then it takes the new
    /// copy, and nothing else of the new row. Otherwise it is a new entry, whatever others hold of them: those stay as they
    /// are, and what they have read isn't read again. The cap applies as for any add.
    mutating func keepImages(_ pictures: [InboxNewPicture], origin: InboxOrigin, appName: String?,
                             copyExists: (InboxImage) -> Bool, limit: Int?, now: Int64, newId: () -> String) -> InboxImageKept {
        let hashes = pictures.map(\.hash).uniqued()
        let key = Self.imageKey(hashes)
        let existing = entries.values.first { $0.dedupeKey == key } ?? listed(with: hashes)
        let id = existing?.id ?? newId()
        entries[id] = InboxEntry(
            id: id, kind: .image, title: "", artist: "", album: nil, artworkUrl: nil, coverKey: nil,
            coverProfileId: nil, isrc: nil, upc: nil, durationSec: nil, origin: origin, originService: appName,
            originProvider: nil, originId: nil, linkUrl: nil, dedupeKey: existing?.dedupeKey ?? key, state: .inbox,
            addedAt: existing?.addedAt ?? now, listedAt: now, updatedAt: now)
        putImages(id, pictures, copyExists: copyExists, newId: newId)
        return InboxImageKept(result: InboxAddResult(entryId: id, created: existing == nil, previous: existing,
                                                     evicted: evictOverflow(limit: limit, now: now)),
                              pictures: Self.byHash(shownImages(id)))
    }

    /// 添加图片: [pictures] after the ones [entryId] has; one it has already isn't there twice. Nil when it isn't listed.
    mutating func addImages(_ entryId: String, _ pictures: [InboxNewPicture], copyExists: (InboxImage) -> Bool, now: Int64,
                            newId: () -> String) -> InboxImagesAdded? {
        guard entries[entryId]?.state == .inbox else { return nil }
        let fresh = putImages(entryId, pictures, copyExists: copyExists, newId: newId)
        rekeyImages(entryId, now: now)
        return InboxImagesAdded(pictures: Self.byHash(shownImages(entryId)), fresh: fresh)
    }

    /// The hashes of the ones that weren't there.
    @discardableResult
    private mutating func putImages(_ entryId: String, _ pictures: [InboxNewPicture], copyExists: (InboxImage) -> Bool,
                                    newId: () -> String) -> Set<String> {
        let before = imageRows(entryId)
        var end = before.map(\.position).max() ?? -1
        var fresh = Set<String>()
        var seen = Set<String>()
        for new in pictures where seen.insert(new.hash).inserted {
            var row = new.row(entryId)
            if let there = before.first(where: { $0.contentHash == new.hash }) {
                var now = there
                if !copyExists(there) {
                    (now.fileName, now.mimeType) = (row.fileName, row.mimeType)
                    (now.width, now.height, now.sizeBytes) = (row.width, row.height, row.sizeBytes)
                    // Read in vain while there was nothing to read.
                    if now.textState == .failed { now.textState = .pending }
                }
                if there.takenOutAt != nil {
                    now.takenOutAt = nil
                    fresh.insert(new.hash)
                }
                images[there.id] = now
            } else {
                end += 1
                row.id = images[entryId] == nil ? entryId : "\(entryId)+\(newId())"
                row.position = end
                images[row.id] = row.readAs(images.values.filter { $0.contentHash == new.hash && $0.readAt != nil }.min { $0.id < $1.id })
                fresh.insert(new.hash)
            }
        }
        return fresh
    }

    /// The listed entry that holds every one of [hashes], the newest of several.
    private func listed(with hashes: [String]) -> InboxEntry? {
        guard let first = hashes.first else { return nil }
        func holding(_ hash: String) -> Set<String> { Set(images.values.filter { $0.contentHash == hash }.map(\.entryId)) }
        return hashes.dropFirst().reduce(holding(first)) { $0.intersection(holding($1)) }
            .compactMap { entries[$0] }.filter { $0.state == .inbox }.max { ($0.listedAt, $0.id) < ($1.listedAt, $1.id) }
    }

    /// The entry's pictures are others now: it is found by these. Another entry with just the same ones keeps its key.
    private mutating func rekeyImages(_ entryId: String, now: Int64) {
        let hashes = shownImages(entryId).map(\.contentHash)
        guard entries[entryId] != nil, !hashes.isEmpty else { return }
        let key = Self.imageKey(hashes)
        let taken = entries.values.contains { $0.dedupeKey == key && $0.id != entryId }
        entries[entryId]?.dedupeKey = taken ? "\(key)|\(entryId)" : key
        entries[entryId]?.updatedAt = now
    }

    /// The picture [id] taken out of its entry, or [back] in its place. Until its row goes nothing of it is lost: only it
    /// doesn't show, and neither do its songs, but for those put on the list by hand.
    @discardableResult
    mutating func takeOutImage(_ id: String, back: Bool, now: Int64) -> Bool {
        guard let image = images[id], (image.takenOutAt == nil) != back else { return false }
        images[id]?.takenOutAt = back ? nil : now
        rekeyImages(image.entryId, now: now)
        return true
    }

    /// The songs of the pictures that change; a look-up of all of them still to come stays to come.
    mutating func editSongs(_ edits: SongEdits) {
        for (id, songs) in edits { images[id]?.songs = songs }
    }

    mutating func deleteImages(of entryId: String) {
        images = images.filter { $0.value.entryId != entryId }
        copied = copied.filter { $0.value.entryId != entryId }
    }

    /// The listed entries' pictures, those taken out left out.
    var listedImages: [InboxImage] { images.values.filter { $0.takenOutAt == nil && entries[$0.entryId]?.state == .inbox } }

    /// Listed pictures not read yet, or read and their names not looked for yet, oldest listed first.
    var imagesToWork: [InboxImage] {
        func place(_ image: InboxImage) -> (Int64, String, Int) { (entries[image.entryId]?.listedAt ?? 0, image.entryId, image.position) }
        return listedImages
            .filter { $0.textState == .pending || ($0.textState == .read && $0.songsState == .pending) }
            .sorted { place($0) < place($1) }
    }

    /// What was read off the picture [id] ([state]); its songs are looked for again, but for the listener's own ([songs]).
    mutating func setImageText(_ id: String, state: InboxImageTextState, text: String?, lines: [InboxImageLine],
                               songs: [ImageSong] = [], now: Int64) {
        guard var image = images[id] else { return }
        image.textState = state
        image.text = text
        image.lines = lines
        image.readAt = now
        image.songsState = .pending
        image.songs = songs
        image.names = nil
        image.checkedAt = nil
        image.namesBy = nil
        image.textSentToCloud = false
        images[id] = image
    }

    /// Marks that the picture [id]'s text is being sent (or was sent) to a configured Cloud AI service.
    mutating func markImageTextSent(_ id: String) {
        guard var image = images[id] else { return }
        image.textSentToCloud = true
        images[id] = image
    }

    /// The songs [id]'s names came to, and who named them ([namesBy] nil: as it was).
    mutating func setImageSongs(_ id: String, _ songs: [ImageSong], namesBy: InboxNamesBy?, textSent: Bool = false,
                                now: Int64) {
        guard var image = images[id] else { return }
        image.songs = songs
        image.songsState = .checked
        image.checkedAt = now
        if let namesBy { image.namesBy = namesBy }
        if textSent || namesBy == .cloud { image.textSentToCloud = true }
        images[id] = image
    }

    /// The names picked out of [id]'s text and who named them, before they are looked for.
    mutating func setImageNames(_ id: String, _ names: [InboxImageCandidate], by: InboxNamesBy, textSent: Bool) {
        guard var image = images[id] else { return }
        image.names = names
        image.namesBy = by
        if textSent || by == .cloud { image.textSentToCloud = true }
        images[id] = image
    }

    /// No account could be asked about [id]'s names: [songs] shown as not looked for, to be tried again.
    mutating func setImageUnreached(_ id: String, _ songs: [ImageSong], now: Int64) {
        guard var image = images[id] else { return }
        image.songs = songs
        image.songsState = .unreached
        image.checkedAt = now
        images[id] = image
    }

    /// The look-ups no account answered are tried again; [entryId] nil: every picture's.
    @discardableResult
    mutating func retryUnreached(_ entryId: String? = nil) -> Bool {
        let waiting = images.values.filter { $0.songsState == .unreached && (entryId == nil || $0.entryId == entryId) }.map(\.id)
        for id in waiting { images[id]?.songsState = .pending }
        return !waiting.isEmpty
    }

    /// Looks the names on [entryId]'s pictures up again: what the listener did by hand is kept for the next look.
    @discardableResult
    mutating func recheckImages(_ entryId: String) -> Bool {
        let read = images.values.filter { $0.entryId == entryId && $0.textState == .read }.map(\.id)
        for id in read { images[id]?.songsState = .pending }
        return !read.isEmpty
    }

    /// 清除识别结果 ([state] cleared: read again only when asked) or 重新识别 ([state] pending: read again now); [songs] stay.
    mutating func clearImageReading(_ id: String, state: InboxImageTextState, songs: [ImageSong] = []) {
        guard var image = images[id] else { return }
        image.textState = state
        image.text = nil
        image.lines = []
        image.readAt = nil
        image.songsState = .pending
        image.songs = songs
        image.names = nil
        image.checkedAt = nil
        image.namesBy = nil
        image.textSentToCloud = false
        images[id] = image
    }

    /// [entryId]'s reads that failed are tried again (its page opened, or the app came back).
    @discardableResult
    mutating func retryImages(_ entryId: String) -> Bool {
        let failed = images.values.filter { $0.entryId == entryId && $0.textState == .failed }.map(\.id)
        for id in failed { images[id]?.textState = .pending }
        return !failed.isEmpty
    }

    mutating func deleteImage(_ id: String) {
        guard let entryId = images.removeValue(forKey: id)?.entryId else { return }
        if !images.values.contains(where: { $0.entryId == entryId }) { copied = copied.filter { $0.value.entryId != entryId } }
    }

    // MARK: What was copied in another app and brought back to them (YOI-243)

    /// The texts and links brought back to [entryId]'s pictures, the oldest first.
    func copied(of entryId: String) -> [InboxCopied] {
        copied.values.filter { $0.entryId == entryId }.sorted { ($0.at, $0.position, $0.id) < ($1.at, $1.position, $1.id) }
    }

    /// Nothing when the entry's pictures have gone meanwhile.
    mutating func keepCopied(_ things: [InboxCopied]) {
        for thing in things where images.values.contains(where: { $0.entryId == thing.entryId }) { copied[thing.id] = thing }
    }
}

extension InboxStore {
    /// The first of [entryId]'s pictures.
    func image(_ entryId: String) -> InboxImage? { pictures(entryId).shown.first }

    /// The picture [id].
    func picture(_ id: String) -> InboxImage? { book.images[id] }

    /// [entryId]'s pictures; none when it has none.
    func pictures(_ entryId: String) -> InboxPictures { lists.of(entryId, book.imageRows(entryId)) }

    var imagesToWork: [InboxImage] { book.imagesToWork }

    func keepImages(_ pictures: [InboxNewPicture], origin: InboxOrigin, appName: String?,
                    copyExists: (InboxImage) -> Bool) -> InboxImageKept {
        let (limit, now) = (limit, clock())
        return mutate {
            $0.keepImages(pictures, origin: origin, appName: appName, copyExists: copyExists, limit: limit, now: now, newId: newId)
        }
    }

    func addImages(_ entryId: String, _ pictures: [InboxNewPicture], copyExists: (InboxImage) -> Bool) -> InboxImagesAdded? {
        let now = clock()
        return mutate { $0.addImages(entryId, pictures, copyExists: copyExists, now: now, newId: newId) }
    }

    func takeOutImage(_ id: String, back: Bool = false) -> Bool {
        let now = clock()
        return mutate { $0.takeOutImage(id, back: back, now: now) }
    }

    /// What [change] makes of [entryId]'s list, written to its pictures; nothing when nothing changes.
    func editSongs(_ entryId: String, _ change: (InboxPictures) -> SongEdits) {
        let pictures = pictures(entryId)
        let edits = change(pictures).filter { id, songs in pictures[id]?.songs != songs }
        if !edits.isEmpty { mutate { $0.editSongs(edits) } }
    }

    func setImageText(_ id: String, state: InboxImageTextState, text: String?, lines: [InboxImageLine], songs: [ImageSong] = []) {
        let now = clock()
        mutate { $0.setImageText(id, state: state, text: text, lines: lines, songs: songs, now: now) }
    }

    func markImageTextSent(_ id: String) { mutate { $0.markImageTextSent(id) } }

    func setImageSongs(_ id: String, _ songs: [ImageSong], namesBy: InboxNamesBy?, textSent: Bool = false) {
        let now = clock()
        mutate { $0.setImageSongs(id, songs, namesBy: namesBy, textSent: textSent, now: now) }
    }

    func setImageNames(_ id: String, _ names: [InboxImageCandidate], by: InboxNamesBy, textSent: Bool) {
        mutate { $0.setImageNames(id, names, by: by, textSent: textSent) }
    }

    func setImageUnreached(_ id: String, _ songs: [ImageSong]) {
        let now = clock()
        mutate { $0.setImageUnreached(id, songs, now: now) }
    }

    /// Nothing is written when none waits.
    @discardableResult
    func retryUnreached(_ entryId: String? = nil) -> Bool {
        guard book.images.values.contains(where: { $0.songsState == .unreached && (entryId == nil || $0.entryId == entryId) }) else { return false }
        return mutate { $0.retryUnreached(entryId) }
    }

    func recheckImages(_ entryId: String) -> Bool { mutate { $0.recheckImages(entryId) } }

    func clearImageReading(_ id: String, state: InboxImageTextState, songs: [ImageSong] = []) {
        mutate { $0.clearImageReading(id, state: state, songs: songs) }
    }

    @discardableResult
    func retryImages(_ entryId: String) -> Bool { mutate { $0.retryImages(entryId) } }

    func deleteImage(_ id: String) { mutate { $0.deleteImage(id) } }

    func copied(of entryId: String) -> [InboxCopied] { book.copied(of: entryId) }

    /// Every picture with its entry as it is now (nil: the entry is gone), for the file sweep.
    var imagesWithEntries: [(InboxImage, InboxEntry?)] {
        book.images.values.map { ($0, book.entries[$0.entryId]) }
    }
}

/// The entries' lists as they were last made out of their pictures: a wall redrawn doesn't make them again.
@MainActor
final class InboxPictureLists {
    private var made: [String: InboxPictures] = [:]

    func of(_ entryId: String, _ rows: [InboxImage]) -> InboxPictures {
        if let known = made[entryId], known.rows == rows { return known }
        let pictures = InboxPictures(rows)
        made[entryId] = rows.isEmpty ? nil : pictures
        return pictures
    }
}

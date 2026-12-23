import Foundation

// Pictures kept in the Inbox (YOI-97; Android InboxRepository's images half): kept beside their entries in the same
// book, so every change is still one write of the whole Inbox.

/// What keeping a picture did: the add, and whether the copy kept before was used again (Android InboxImageKept).
struct InboxImageKept: Hashable, Sendable {
    var result: InboxAddResult
    var reusedCopy: Bool
}

extension InboxBook {
    /// The key a picture is kept under: the same bytes again are the same entry.
    static func imageKey(_ hash: String) -> String { "\(InboxKind.image.rawValue)|\(hash)" }

    /// Keeps a picture whose bytes hash to [hash] as an image entry on top of the list. The same picture again is the
    /// same entry brought to the top; when its copy is still there ([copyExists]) that copy and what was read off it
    /// stay and [image] isn't used. The cap applies as for any add.
    mutating func keepImage(hash: String, origin: InboxOrigin, appName: String?, image: (String) -> InboxImage,
                            copyExists: (InboxImage) -> Bool, limit: Int?, now: Int64,
                            newId: () -> String) -> InboxImageKept {
        let key = Self.imageKey(hash)
        let existing = entries.values.first { $0.dedupeKey == key }
        let id = existing?.id ?? newId()
        entries[id] = InboxEntry(
            id: id, kind: .image, title: "", artist: "", album: nil, artworkUrl: nil, coverKey: nil,
            coverProfileId: nil, isrc: nil, upc: nil, durationSec: nil, origin: origin, originService: appName,
            originProvider: nil, originId: nil, linkUrl: nil, dedupeKey: key, state: .inbox,
            addedAt: existing?.addedAt ?? now, listedAt: now, updatedAt: now)
        let reused = images[id].map(copyExists) ?? false
        if !reused { images[id] = image(id) }
        let result = InboxAddResult(entryId: id, created: existing == nil, previous: existing,
                                    evicted: evictOverflow(limit: limit, now: now))
        return InboxImageKept(result: result, reusedCopy: reused)
    }

    /// The listed entries' pictures, by entry id.
    var listedImages: [String: InboxImage] { images.filter { entries[$0.key]?.state == .inbox } }

    /// Listed pictures not read yet, or read and their names not looked for yet, oldest listed first.
    var imagesToWork: [InboxImage] {
        listedImages.values
            .filter { $0.textState == .pending || ($0.textState == .read && $0.songsState == .pending) }
            .sorted { (entries[$0.entryId]?.listedAt ?? 0, $0.entryId) < (entries[$1.entryId]?.listedAt ?? 0, $1.entryId) }
    }

    /// What was read off [id]'s picture ([state]); its songs are looked for again.
    mutating func setImageText(_ id: String, state: InboxImageTextState, text: String?, lines: [InboxImageLine],
                               now: Int64) {
        guard var image = images[id] else { return }
        image.textState = state
        image.text = text
        image.lines = lines
        image.readAt = now
        image.songsState = .pending
        image.songs = []
        image.names = nil
        image.checkedAt = nil
        image.namesBy = nil
        image.textSentToCloud = false
        images[id] = image
    }

    /// Marks that [id]'s text is being sent (or was sent) to a configured Cloud AI service.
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

    /// The look-ups no account answered are tried again; [id] nil: every picture's.
    @discardableResult
    mutating func retryUnreached(_ id: String? = nil) -> Bool {
        let waiting = images.values.filter { $0.songsState == .unreached && (id == nil || $0.entryId == id) }.map(\.entryId)
        for entry in waiting { images[entry]?.songsState = .pending }
        return !waiting.isEmpty
    }

    /// Looks [id]'s names up again: back to pending, what the listener did by hand kept for the next look.
    mutating func recheckImage(_ id: String) {
        guard var image = images[id], image.textState == .read else { return }
        image.songsState = .pending
        images[id] = image
    }

    /// 清除识别结果 ([state] cleared: read again only when asked) or 重新识别 ([state] pending: read again now).
    mutating func clearImageReading(_ id: String, state: InboxImageTextState) {
        guard var image = images[id] else { return }
        image.textState = state
        image.text = nil
        image.lines = []
        image.readAt = nil
        image.songsState = .pending
        image.songs = []
        image.names = nil
        image.checkedAt = nil
        image.namesBy = nil
        image.textSentToCloud = false
        images[id] = image
    }

    /// A read that failed is tried again (its page opened, or the app came back).
    @discardableResult
    mutating func retryImage(_ id: String) -> Bool {
        guard var image = images[id], image.textState == .failed else { return false }
        image.textState = .pending
        images[id] = image
        return true
    }

    /// Changes one song of [id]'s list ([change] on the one with [key]); a new one when [key] isn't there; nil drops it.
    mutating func updateImageSong(_ id: String, key: String, _ change: (ImageSong?) -> ImageSong?) {
        guard var image = images[id] else { return }
        if let at = image.songs.firstIndex(where: { $0.key == key }) {
            if let next = change(image.songs[at]) { image.songs[at] = next } else { image.songs.remove(at: at) }
        } else if let next = change(nil) {
            image.songs.append(next)
        }
        images[id] = image
    }

    mutating func deleteImage(_ id: String) { images[id] = nil }
}

extension InboxStore {
    func image(_ entryId: String) -> InboxImage? { book.images[entryId] }

    /// The listed entries' pictures, by entry id.
    var images: [String: InboxImage] { book.listedImages }

    var imagesToWork: [InboxImage] { book.imagesToWork }

    @discardableResult
    func keepImage(hash: String, origin: InboxOrigin, appName: String?, image: (String) -> InboxImage,
                   copyExists: (InboxImage) -> Bool) -> InboxImageKept {
        let (limit, now) = (limit, clock())
        return mutate {
            $0.keepImage(hash: hash, origin: origin, appName: appName, image: image, copyExists: copyExists,
                         limit: limit, now: now, newId: newId)
        }
    }

    func setImageText(_ id: String, state: InboxImageTextState, text: String?, lines: [InboxImageLine]) {
        let now = clock()
        mutate { $0.setImageText(id, state: state, text: text, lines: lines, now: now) }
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
    func retryUnreached(_ id: String? = nil) -> Bool {
        guard book.images.values.contains(where: { $0.songsState == .unreached && (id == nil || $0.entryId == id) }) else { return false }
        return mutate { $0.retryUnreached(id) }
    }

    func recheckImage(_ id: String) { mutate { $0.recheckImage(id) } }

    func clearImageReading(_ id: String, state: InboxImageTextState) { mutate { $0.clearImageReading(id, state: state) } }

    @discardableResult
    func retryImage(_ id: String) -> Bool { mutate { $0.retryImage(id) } }

    func updateImageSong(_ id: String, key: String, _ change: (ImageSong?) -> ImageSong?) {
        mutate { $0.updateImageSong(id, key: key, change) }
    }

    func deleteImage(_ id: String) { mutate { $0.deleteImage(id) } }

    /// Every picture with its entry as it is now (nil: the entry is gone), for the file sweep.
    var imagesWithEntries: [(InboxImage, InboxEntry?)] {
        book.images.values.map { ($0, book.entries[$0.entryId]) }
    }
}

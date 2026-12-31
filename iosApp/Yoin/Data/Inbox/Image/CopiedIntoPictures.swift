import Foundation
import YoinShared

/// What the listener copied in another app and brought back to an entry's pictures (YOI-243; Android
/// CopiedIntoPictures.kt), as `:shared`'s `YoinCopiedTextReader` took it: the songs of a text go on the list together and
/// stay known as one thing (the text is kept, and can be split again: [split]); a link to a song is a song; every other
/// link is kept beside the songs. One arrival is taken back in one step ([takeBack]).
@MainActor
final class CopiedIntoPictures {
    /// What came: the text [id] it is kept as (nil: it was links alone), the [songs] new on the list, the links new beside it
    /// ([links]), and what was [there] already (songs by their key, texts and links by their id).
    struct Arrival: Hashable, Sendable {
        var entryId: String
        var id: String?
        var songs: [String] = []
        var links: [String] = []
        var there: [String] = []
        var isNew: Bool { !songs.isEmpty || !links.isEmpty }
    }

    private let store: InboxStore
    weak var images: InboxImages?
    /// What a link names; the page's own, so that a test asks no service.
    var lookup: MusicLinkLookup = MusicLinkResolver()

    init(store: InboxStore) { self.store = store }

    /// The songs read off the pictures that a text's songs took in, by that text, while its Undo is on offer.
    private var taken: [String: [SongCopy]] = [:]

    func took(_ from: String, _ copies: [SongCopy]) { taken[from, default: []] += copies }

    /// The keys the songs of [copied] will have on the list, before they are there.
    static func songKeys(_ copied: YoinCopiedText) -> [String] {
        ((copied.kind == .songs ? copied.list.songs : []).map { ImageSong.copied($0.title, $0.artist).key }
            + copied.links.filter(\.isSong).map { ImageSong.linked($0.key, url: $0.url).key }).uniqued()
    }

    /// Puts [copied], read from [text], with [entryId]'s pictures; its songs go with the picture [on] (nil: the first). A text
    /// that is there already stays as the listener left it, lines left out or put right included: nothing comes.
    func bring(_ entryId: String, _ copied: YoinCopiedText, text: String, on: String? = nil) -> Arrival {
        let kept = store.copied(of: entryId)
        let isText = copied.kind == .songs
        if isText, let same = kept.first(where: { $0.text?.says(text) == true }) { return Arrival(entryId: entryId, there: [same.id]) }
        var arrival = Arrival(entryId: entryId, id: isText ? store.newId() : nil)
        let at = store.clock()
        var things: [InboxCopied] = []
        if let id = arrival.id {
            let thing = InboxCopied(id: id, entryId: entryId, at: at, text: CopiedText(text, copied.list))
            things.append(thing)
            store.editSongs(entryId) { pictures in
                let came = pictures.arrived(from: id, thing.songs, at: at, on: on)
                arrival.songs += came.new
                arrival.there += came.there
                took(id, came.took)
                return came.edits
            }
        }
        for link in copied.links where link.isSong {
            guard let added = images?.add(entryId, .linked(link.key, url: link.url), on: on.map { [$0: []] } ?? [:]) else { continue }
            if added.isNew { arrival.songs.append(added.key) } else { arrival.there.append(added.key) }
        }
        for link in copied.links where !link.isSong {
            if let known = kept.first(where: { $0.link?.key == link.key }) {
                arrival.there.append(known.id)
            } else {
                let thing = InboxCopied(id: store.newId(), entryId: entryId, at: at, position: things.count + 1, link: CopiedLink(link))
                things.append(thing)
                arrival.links.append(thing.id)
            }
        }
        if arrival.isNew { store.mutate { $0.keepCopied(things) } }
        return arrival
    }

    /// All of [arrival] gone again: its songs and links; what was there before is as it was.
    func takeBack(_ arrival: Arrival) {
        store.editSongs(arrival.entryId) { pictures in
            let edits = arrival.id.map { pictures.withoutText($0, taken.removeValue(forKey: $0) ?? []) }
                ?? pictures.edited(pictures.rows.map(\.id), \.songs)
            // The ones that came as links belong to no text.
            return edits.mapValues { songs in songs.filter { $0.link == nil || !arrival.songs.contains($0.key) } }
        }
        delete(arrival.links + [arrival.id].compactMap { $0 })
    }

    /// The text [id] is split as [now] has it: only the songs that are new by it come on the list (they are returned, to be
    /// looked for), the ones it no longer has go, the others stay as they are.
    @discardableResult
    func split(_ id: String, _ now: CopiedText) -> [String] {
        guard var thing = store.book.copied[id] else { return [] }
        thing.text = now
        var new: [String] = []
        store.editSongs(thing.entryId) { pictures in
            let arrived = pictures.arrived(from: id, thing.songs, at: thing.at, on: nil)
            new = arrived.new
            return arrived.edits
        }
        set(thing)
        return new
    }

    /// The song [key] of the text [id] was taken off the list by itself, or is back [on] it: its line says so.
    func tick(_ id: String, key: String, on: Bool) {
        guard var thing = store.book.copied[id], var text = thing.text else { return }
        for i in text.lines.indices where text.lines[i].songKey == key { text.lines[i].picked = on }
        thing.text = text
        set(thing)
    }

    /// The text [id] gone, and the songs it gave; what brings it back (its songs are looked for again: they are returned).
    func removeText(_ id: String) -> (@MainActor () -> [String])? {
        guard let thing = store.book.copied[id], let text = thing.text else { return nil }
        takeBack(Arrival(entryId: thing.entryId, id: id))
        return { [weak self] in
            guard let self else { return [] }
            store.mutate { $0.keepCopied([thing]) }
            return split(id, text)
        }
    }

    /// The link [id] taken from beside the songs; what brings it back.
    func removeLink(_ id: String) -> (@MainActor () -> Void)? {
        guard let thing = store.book.copied[id] else { return nil }
        delete([id])
        return { [store] in store.mutate { $0.keepCopied([thing]) } }
    }

    private func set(_ thing: InboxCopied) { store.mutate { $0.copied[thing.id] = thing } }

    private func delete(_ ids: [String]) {
        store.mutate { book in for id in ids { book.copied[id] = nil } }
    }

    // MARK: What the links name

    private static let readsAtOnce = 3
    private var free = readsAtOnce
    private var queue: [CheckedContinuation<Void, Never>] = []
    /// One reading of a link at a time each: the page and a look-up may both want it.
    private var reading: [String: Task<Bool, Never>] = [:]

    /// Every link of [entryId] not read yet, the songs' too; those that can't be are left for later.
    func read(_ entryId: String) async {
        let songs = store.pictures(entryId).songs.filter { $0.song.link?.read == false }.map(\.key)
        let links = store.copied(of: entryId).filter { $0.link?.read == false }.map(\.id)
        let running = songs.map { key in Task { _ = await readSong(entryId, key: key) } } + links.map { id in Task { await readLink(id) } }
        for one in running { await one.value }
    }

    /// The links left unread, of every entry: the network is back.
    func readAll() async {
        let entries = Set(store.book.copied.values.filter { $0.link?.read == false }.map(\.entryId)
            + store.book.images.values.filter { $0.songs.contains { $0.link?.read == false } }.map(\.entryId))
        for entry in entries.sorted() { await read(entry) }
    }

    /// Asks its service what the song [key] of [entryId] is; false: it couldn't be.
    func readSong(_ entryId: String, key: String) async -> Bool {
        await once("\(entryId) \(key)") { [self] in
            guard let link = store.pictures(entryId).song(key)?.song.link, !link.read else { return true }
            guard let music = link.music, let meta = await metadata(music) else { return false }
            store.editSongs(entryId) { pictures in
                pictures.edited(pictures.rows.map(\.id)) { $0.songs.map { $0.key == key && $0.link?.read == false ? $0.known(meta) : $0 } }
            }
            return true
        }
    }

    private func readLink(_ id: String) async {
        _ = await once(id) { [self] in
            guard let thing = store.book.copied[id], var link = thing.link, !link.read, let found = link.music else { return true }
            guard let item = found.needsRedirectResolution ? await limited({ [lookup] in await lookup.resolve(found) }) : found else { return false }
            if item.kind == .track {
                // A short link that leads to a song: it is one.
                guard store.book.copied[id] != nil else { return true }
                delete([id])
                guard let images else { return true }
                let added = images.add(thing.entryId, .linked(item.key, url: item.canonicalUrl))
                return await readSong(thing.entryId, key: added.key)
            }
            let meta = await metadata(item)
            // Followed, it needn't be again.
            if found.needsRedirectResolution { link.url = item.canonicalUrl }
            link.title = meta?.title
            link.artist = meta?.artist
            link.coverUrl = meta?.artworkUrl?.absoluteString
            link.read = meta != nil
            // Taken off meanwhile: it stays away.
            guard var now = store.book.copied[id] else { return true }
            now.link = link
            set(now)
            return link.read
        }
    }

    private func once(_ key: String, _ read: @escaping @MainActor () async -> Bool) async -> Bool {
        if let running = reading[key] { return await running.value }
        let task = Task { await read() }
        reading[key] = task
        defer { reading[key] = nil }
        return await task.value
    }

    private func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? {
        let meta = await limited { [lookup] in await lookup.metadata(link) }
        return meta?.isEmpty == false ? meta : nil
    }

    private func limited<T>(_ ask: @MainActor () async -> T) async -> T {
        if free > 0 { free -= 1 } else { await withCheckedContinuation { queue.append($0) } }
        defer { if queue.isEmpty { free += 1 } else { queue.removeFirst().resume() } }
        return await ask()
    }
}

private extension ImageSong {
    /// What its service says it is.
    func known(_ meta: MusicLinkMetadata) -> ImageSong {
        var song = self
        song.candidateTitle = meta.title ?? ""
        song.candidateArtist = meta.artist
        song.link?.read = true
        song.link?.title = meta.title
        song.link?.artist = meta.artist
        song.link?.album = meta.album
        song.link?.coverUrl = meta.artworkUrl?.absoluteString
        song.link?.durationSec = meta.durationSec
        song.link?.isrc = meta.isrc
        return song
    }
}

// MARK: - What it does to the list (Android ItemEdits.kt)

/// What a text's songs did to the list: the [edits], the songs [there] already, and the ones read that they [took] in.
struct ArrivedSongs {
    var edits: SongEdits = [:]
    var new: [String] = []
    var there: [String] = []
    var took: [SongCopy] = []
}

extension InboxPictures {
    /// The [songs] of the text [from] on the list, together and in their order: the ones of it that are there stay as they
    /// are, the ones it doesn't name any more go. One the listener put there or had a hand in before isn't doubled; one Yoin
    /// read off a picture by itself is taken in, so the text's songs stand together. [on]: the picture they go with.
    func arrived(from: String, _ songs: [ImageSong], at: Int64, on: String?) -> ArrivedSongs {
        guard let home = rows.first(where: { $0.songs.contains { $0.from == from } }) ?? shown.first(where: { $0.id == on }) ?? shown.first
        else { return ArrivedSongs() }
        var out = ArrivedSongs()
        let own = home.songs.filter { $0.from == from }
        let others = self.songs.filter { $0.song.from != from }
        var keys = Set<String>()
        let now = songs.filter { keys.insert($0.key).inserted }.compactMap { song -> ImageSong? in
            if var known = own.first(where: { $0.key == song.key }) {
                known.dismissed = false
                return known
            }
            if let before = others.first(where: { $0.isKnownAs(song.key) || $0.song.reads(song.query) }), before.song.byHand || before.song.touched {
                out.there.append(before.key)
                return nil
            }
            out.new.append(song.key)
            var song = song
            song.from = from
            song.addedAt = at
            return song
        }
        let here = Set(now.map(\.key)), new = Set(out.new)
        let rest = home.songs.filter { $0.from != from && !here.contains($0.key) }
        let list = (now + rest).takenIn().map { new.contains($0.key) ? $0.foundOnly() : $0 }
        let left = Set(list.map(\.key))
        out.took = rest.filter { !left.contains($0.key) }.map { SongCopy(picture: home.id, song: $0) }
        out.edits = edited(rows.filter { row in row.id != home.id && row.songs.contains { $0.from == from } }.map(\.id)) { row in
            row.songs.filter { $0.from != from || here.contains($0.key) }
        }
        out.edits[home.id] = list
        return out
    }

    /// The songs of the text [from] gone again, and the ones they [took] in back.
    func withoutText(_ from: String, _ took: [SongCopy]) -> SongEdits {
        edited(rows.map(\.id)) { picture in
            let stay = picture.songs.filter { $0.from != from }
            var keys = Set(stay.map(\.key))
            return stay + took.filter { $0.picture == picture.id && keys.insert($0.song.key).inserted }.map(\.song)
        }
    }

    /// [row], of a text that came just now, turned out to be [read], a song Yoin read by itself: it is [now], and takes that in.
    func tookIn(_ row: ItemSong, _ read: ItemSong, _ now: ImageSong) -> SongEdits {
        edited(row.copies.map(\.picture)) { picture in
            let own = row.copies.first { $0.picture == picture.id }?.song.key
            let twin = read.copies.first { $0.picture == picture.id }?.song
            return picture.songs.filter { twin == nil || $0.key != twin?.key }.map { song in
                guard song.key == own else { return song }
                let mine = song.like(now)
                return twin.map(mine.alsoAt) ?? mine
            }
        }
    }
}

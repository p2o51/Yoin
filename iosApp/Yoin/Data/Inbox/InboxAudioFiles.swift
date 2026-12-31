import AVFoundation
import Foundation
import UniformTypeIdentifiers

/// What a shared file's tags say; each nil when the file doesn't say (Android InboxAudioTags).
struct InboxAudioTags: Hashable, Sendable {
    var title: String? = nil
    var artist: String? = nil
    var album: String? = nil
    var durationSec: Int? = nil
    var picture: Data? = nil

    /// The platform's reader (AVFoundation: ID3, MP4, FLAC's Vorbis comments, WAV's INFO), never throwing: a file
    /// it can't read has no tags.
    static func read(_ url: URL) async -> InboxAudioTags {
        let asset = AVURLAsset(url: url)
        var tags = InboxAudioTags()
        if let common = try? await asset.load(.commonMetadata) {
            func text(_ id: AVMetadataIdentifier) async -> String? {
                guard let item = AVMetadataItem.metadataItems(from: common, filteredByIdentifier: id).first,
                      let value = try? await item.load(.stringValue) else { return nil }
                let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
                return trimmed.isEmpty ? nil : trimmed
            }
            tags.title = await text(.commonIdentifierTitle)
            tags.artist = await text(.commonIdentifierArtist)
            tags.album = await text(.commonIdentifierAlbumName)
            if let art = AVMetadataItem.metadataItems(from: common, filteredByIdentifier: .commonIdentifierArtwork).first,
               let data = try? await art.load(.dataValue), !data.isEmpty {
                tags.picture = data
            }
        }
        if let duration = try? await asset.load(.duration), duration.isNumeric {
            let sec = Int(duration.seconds.rounded())
            tags.durationSec = sec > 0 ? sec : nil
        }
        return tags
    }
}

/// Audio files shared into the Inbox from another app or Files (Inbox phase 2; Android InboxAudioFiles): each is
/// copied into the app's own Inbox folder ([directory]: private, never backed up), its tags read (title, artist,
/// album, cover; else its name), and kept as a song entry that plays from the copy at once (`InboxOriginal.Kind.file`),
/// then looked for in each account like any other.
///
/// The copy lives only as long as the entry is listed (owner's decision): archived (once the archive's Undo has had its
/// time, [grace]), added to a library, rolled off, or deleted, it goes ([sweep]).
@MainActor
final class InboxAudioFiles {
    static let shared = InboxAudioFiles(store: .shared, matchMissing: { InboxCoordinator.shared.matchMissing($0) })

    enum Imported: Equatable, Sendable {
        case kept(entryId: String, wasListed: Bool, title: String, artist: String, format: String)
        /// Not an audio file Yoin keeps (by its name and type).
        case notAudio
        /// Audio iOS can't play (Ogg Vorbis, Opus; Android keeps them): "iOS 暂不支持这种格式".
        case unsupportedFormat
        /// Larger than [maxBytes].
        case tooLarge
        /// It couldn't be read (the app took it back, the disk is full).
        case failed
    }

    let store: InboxStore
    var matchMissing: @MainActor (String) -> Void
    var tags: @Sendable (URL) async -> InboxAudioTags = { await InboxAudioTags.read($0) }
    var clock: () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }
    var newStem: () -> String = { UUID().uuidString.lowercased() }
    /// Where the copies live; [Self.directory] in the app.
    let directory: URL
    /// The files coming in now, by stem: no entry holds them yet.
    private var incoming: Set<String> = []

    init(store: InboxStore, directory: URL = InboxAudioFiles.directory,
         matchMissing: @escaping @MainActor (String) -> Void = { _ in }) {
        self.store = store
        self.directory = directory
        self.matchMissing = matchMissing
    }

    /// How long a copy outlives its entry leaving the list: the archive's Undo has had its time (Android GRACE_MS).
    nonisolated static let graceMs: Int64 = 30_000
    /// The largest file kept (a long lossless live set fits).
    nonisolated static let maxBytes: Int64 = OpenInInbox.maxAudioBytes
    /// What a cover or a copy is kept as in an entry or an original: a name in [directory], not a path (the app's
    /// container moves between installs).
    nonisolated static let refScheme = "inbox-file:"

    /// The formats Yoin keeps and iOS plays, by extension (Android's set without Ogg and Opus).
    nonisolated static let formats: Set<String> = OpenInInbox.audioFormats
    /// Audio Android keeps that iOS can't play: refused with a word of why.
    nonisolated static let unsupported: Set<String> = OpenInInbox.unsupportedAudioFormats

    /// The app's Inbox audio folder: Application Support/Inbox/audio.
    nonisolated static var directory: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        return base.appendingPathComponent("Inbox", isDirectory: true).appendingPathComponent("audio", isDirectory: true)
    }

    nonisolated static func url(ofName name: String) -> URL? {
        guard !name.isEmpty, !name.contains("/") else { return nil }
        return directory.appendingPathComponent(name)
    }

    /// [name] as an entry's or an original's cover reference.
    nonisolated static func ref(_ name: String) -> String { refScheme + name }

    /// A cover reference as a URL: a kept file's where it is now; any other URL as it is.
    nonisolated static func resolve(_ ref: String?) -> URL? {
        guard let ref, !ref.isEmpty else { return nil }
        if ref.hasPrefix(refScheme) { return url(ofName: String(ref.dropFirst(refScheme.count))) }
        return URL(string: ref)
    }

    /// The file's format by its name, else its type; nil when it isn't audio at all. An unsupported format (Ogg, Opus)
    /// comes back as itself (see [unsupported]).
    nonisolated static func format(name: String?, type: UTType? = nil) -> String? {
        if let ext = name.map({ ($0 as NSString).pathExtension.lowercased() }), !ext.isEmpty,
           formats.contains(ext) || unsupported.contains(ext) {
            return ext
        }
        guard let type else { return nil }
        if type.conforms(to: .mp3) { return "mp3" }
        if type.conforms(to: .mpeg4Audio) || type.conforms(to: .appleProtectedMPEG4Audio) { return "m4a" }
        if type.conforms(to: .wav) { return "wav" }
        if type.conforms(to: .aiff) { return "aiff" }
        if type.identifier == "org.xiph.flac" || type.preferredFilenameExtension == "flac" { return "flac" }
        if let ext = type.preferredFilenameExtension?.lowercased(), formats.contains(ext) || unsupported.contains(ext) {
            return ext
        }
        return nil
    }

    /// [url]'s format by its first bytes (Android InboxAudioFiles.sniff): an MP4 (an .m4a), FLAC, Ogg / Opus, WAV, AIFF,
    /// ADTS AAC, MP3; nil when they say nothing Yoin keeps, or it can't be read.
    nonisolated static func sniff(_ url: URL) -> String? {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? handle.close() }
        guard let head = try? handle.read(upToCount: 64), !head.isEmpty else { return nil }
        guard let tag = id3Size(head) else { return sniff(head) }
        // An ID3 tag (a cover can make it large) comes before MP3 frames, and now and then before FLAC or AAC.
        try? handle.seek(toOffset: tag)
        guard let after = try? handle.read(upToCount: 64), !after.isEmpty else { return "mp3" }
        return sniff(after) ?? "mp3"
    }

    /// The container [head] begins.
    nonisolated static func sniff(_ head: Data) -> String? {
        let b = [UInt8](head)
        func at(_ offset: Int, _ text: String) -> Bool {
            let t = Array(text.utf8)
            return b.count >= offset + t.count && Array(b[offset..<offset + t.count]) == t
        }
        if at(4, "ftyp") { return "m4a" }
        if at(0, "fLaC") { return "flac" }
        if at(0, "OggS") { return at(28, "OpusHead") ? "opus" : "ogg" }
        if at(0, "RIFF"), at(8, "WAVE") { return "wav" }
        if at(0, "FORM"), at(8, "AIFF") || at(8, "AIFC") { return "aiff" }
        if id3Size(head) != nil { return "mp3" }
        if b.count >= 2, b[0] == 0xFF, b[1] & 0xF0 == 0xF0, b[1] & 0x06 == 0 { return "aac" }
        if b.count >= 2, b[0] == 0xFF, b[1] & 0xE0 == 0xE0, b[1] & 0x06 != 0 { return "mp3" }
        return nil
    }

    /// Where the audio begins after an ID3v2 tag at the start of [head]; nil when there is none.
    private nonisolated static func id3Size(_ head: Data) -> UInt64? {
        let b = [UInt8](head)
        guard b.count >= 10, b[0] == 0x49, b[1] == 0x44, b[2] == 0x33 else { return nil }
        let size = b[6...9].reduce(UInt64(0)) { ($0 << 7) | UInt64($1 & 0x7F) }
        return 10 + size + (b[5] & 0x10 != 0 ? 10 : 0)
    }

    /// A file's name without its extension, as a title ("02 晴天.flac" → "02 晴天").
    nonisolated static func title(fromName name: String?) -> String? {
        guard let name else { return nil }
        let last = (name as NSString).lastPathComponent
        let stem = last.contains(".") ? (last as NSString).deletingPathExtension : last
        let title = stem.replacingOccurrences(of: "_", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        return title.isEmpty ? nil : title
    }

    /// Copies [source] in (moving it when [move]: a copy the share extension made) and keeps it; [name] is the file's
    /// name as the sharing app gave it, [appName] the app it came from as it names itself (iOS doesn't say: nil).
    func importFile(_ source: URL, name: String? = nil, appName: String? = nil, move: Bool = false) async -> Imported {
        let shownName = name ?? source.lastPathComponent
        let type = UTType(filenameExtension: source.pathExtension)
        guard let claimed = Self.format(name: shownName, type: type) ?? Self.format(name: source.lastPathComponent, type: type)
        else { return .notAudio }
        if Self.unsupported.contains(claimed) {
            if move { try? FileManager.default.removeItem(at: source) }
            return .unsupportedFormat
        }
        let scoped = source.startAccessingSecurityScopedResource()
        defer { if scoped { source.stopAccessingSecurityScopedResource() } }
        let size = (try? source.resourceValues(forKeys: [.fileSizeKey]).fileSize).map(Int64.init)
        if let size, size > Self.maxBytes {
            if move { try? FileManager.default.removeItem(at: source) }
            return .tooLarge
        }
        let stem = newStem()
        incoming.insert(stem)
        defer { incoming.remove(stem) }
        var format = claimed
        var fileName = "\(stem).\(format)"
        let fm = FileManager.default
        do {
            try prepareDirectory()
            let target = directory.appendingPathComponent(fileName)
            if move { try fm.moveItem(at: source, to: target) } else { try fm.copyItem(at: source, to: target) }
        } catch {
            return .failed
        }
        // The bytes have the last word (YOI-97): AVFoundation opens a file by its extension, so an .m4a shared under
        // another name or type ("voice.aac", a nameless "public.mp3") must be kept as the .m4a it is to play.
        if let sniffed = Self.sniff(directory.appendingPathComponent(fileName)), sniffed != format {
            if Self.unsupported.contains(sniffed) {
                try? fm.removeItem(at: directory.appendingPathComponent(fileName))
                return .unsupportedFormat
            }
            let renamed = "\(stem).\(sniffed)"
            if (try? fm.moveItem(at: directory.appendingPathComponent(fileName),
                                 to: directory.appendingPathComponent(renamed))) != nil {
                format = sniffed
                fileName = renamed
            }
        }
        let copy = directory.appendingPathComponent(fileName)
        let bytes = (try? copy.resourceValues(forKeys: [.fileSizeKey]).fileSize).map(Int64.init) ?? size
        guard (bytes ?? 0) > 0 else {
            try? fm.removeItem(at: copy)
            return .failed
        }
        let read = await tags(copy)
        var coverRef: String?
        if let picture = read.picture {
            let coverName = "\(stem).cover"
            if (try? picture.write(to: directory.appendingPathComponent(coverName), options: .atomic)) != nil {
                coverRef = Self.ref(coverName)
            }
        }
        let title = read.title ?? Self.title(fromName: shownName) ?? format.uppercased()
        let artist = read.artist ?? ""
        let draft = InboxDraft(kind: .song, title: title, artist: artist, album: read.album, artworkUrl: coverRef,
                               durationSec: read.durationSec, origin: .file, originService: appName)
        let result = store.keepWithOriginal(draft, original: { id, now in
            InboxOriginal(entryId: id, type: .file,
                          tracks: [InboxOriginalTrack(title: title, artist: artist, album: read.album,
                                                      durationSec: read.durationSec, source: fileName)],
                          coverUrl: coverRef, format: format, appName: appName, filePath: fileName,
                          sizeBytes: bytes, readAt: now)
        })
        matchMissing(result.entryId)
        let entry = store.entry(result.entryId)
        return .kept(entryId: result.entryId, wasListed: result.wasListed, title: entry?.title ?? title,
                     artist: entry?.artist ?? artist, format: format)
    }

    /// A file opened into Yoin (Files' Share › Yoin): imported (the system's copy in Documents/Inbox removed), and a
    /// toast says it is in the Inbox, or why it isn't.
    func receive(_ url: URL) async {
        let inbox = url.path.contains("/Documents/Inbox/")
        let imported = await importFile(url, move: inbox)
        if inbox { try? FileManager.default.removeItem(at: url) }
        if let why = ShareRefusal(imported) {
            PlaylistActions.shared.show(InboxOriginalCopy.refusalTitle(why))
        } else {
            PlaylistActions.shared.show(InboxCopy.quickAdded)
        }
    }

    /// Deletes the copies of entries no longer listed (archived, added to a library, rolled off, gone) once [graceMs]
    /// has passed since they left, and anything else in the folder that long that no entry holds. An entry that leaves
    /// for good loses its audio with it. What goes is settled at once, the files off the main thread ([InboxFileSweep]):
    /// the task is done when they are gone.
    @discardableResult
    func sweep(graceMs: Int64 = InboxAudioFiles.graceMs) -> Task<Void, Never> {
        guard store.knowsItsFiles else { return Task {} }
        let now = clock()
        var keep = shownCovers
        var drop = Set<String>()
        var left: [String] = []
        for (original, entry) in store.originalsWithEntries where original.type == .file {
            let listed = entry?.state == .inbox
            let leftLately = entry.map { now - $0.updatedAt < graceMs } ?? false
            if listed || leftLately {
                keep.formUnion(Self.names(original))
            } else {
                left.append(original.entryId)
                drop.formUnion(Self.names(original))
            }
        }
        if !left.isEmpty { store.mutate { book in left.forEach { book.deleteOriginal($0) } } }
        // What a gone entry held goes now; anything else no entry holds once it is that old (an import cut short).
        return Task { [directory, store, keep, drop] in
            await InboxFileSweep.run(in: directory, keep: keep, drop: drop, now: now, graceMs: graceMs,
                                     ready: { await store.written() }, held: { self.holds($0) })
        }
    }

    /// The files [original] is made of.
    private static func names(_ original: InboxOriginal) -> [String] {
        [original.filePath, original.coverUrl.flatMap(name(ofRef:))].compactMap { $0 }
    }

    /// The covers listed entries show, also ones an earlier copy of the song brought.
    private var shownCovers: Set<String> {
        Set(store.book.listed.compactMap { $0.artworkUrl.flatMap(Self.name(ofRef:)) })
    }

    /// Whether an entry has [file] now, or it is coming in.
    private func holds(_ file: String) -> Bool {
        incoming.contains((file as NSString).deletingPathExtension) || shownCovers.contains(file)
            || store.book.originals.values.contains { $0.type == .file && Self.names($0).contains(file) }
    }

    /// Sweeps once [delay] has passed (the archive's Undo; Android `sweepFiles(GRACE_MS + 1 s)`).
    func sweep(after delay: Duration) {
        Task { @MainActor [weak self] in
            try? await Task.sleep(for: delay)
            self?.sweep()
        }
    }

    nonisolated static func name(ofRef ref: String) -> String? {
        ref.hasPrefix(refScheme) ? String(ref.dropFirst(refScheme.count)) : nil
    }

    private func prepareDirectory() throws {
        var dir = directory
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? dir.setResourceValues(values)
    }
}

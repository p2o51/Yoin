import Foundation
import os

/// Whether something in a file of the Inbox couldn't be read while the rest of it was: a decoder carries one along
/// ([InboxKept] marks it).
final class InboxReadLoss: Sendable {
    static let key = CodingUserInfoKey(rawValue: "com.gpo.yoin.inbox.loss")!
    private let marked = OSAllocatedUnfairLock(initialState: false)
    var any: Bool { marked.withLock { $0 } }
    fileprivate func mark() { marked.withLock { $0 = true } }

    static func mark(_ decoder: any Decoder) { (decoder.userInfo[key] as? InboxReadLoss)?.mark() }
}

/// One of many things in a file: when it can't be read only it is lost, and [InboxReadLoss] knows.
struct InboxKept<T: Decodable>: Decodable {
    var value: T?

    init(from decoder: any Decoder) throws {
        do { value = try T(from: decoder) } catch { InboxReadLoss.mark(decoder) }
    }
}

extension KeyedDecodingContainer {
    /// What is under [key], [fallback] when nothing is; also when it can't be read at all, which [decoder] is told.
    private func kept<All: Decodable>(_ key: Key, _ decoder: any Decoder, _ fallback: All) -> All {
        do { return try decodeIfPresent(All.self, forKey: key) ?? fallback } catch {
            InboxReadLoss.mark(decoder)
            return fallback
        }
    }

    func each<T: Decodable>(_ type: T.Type, _ key: Key, _ decoder: any Decoder) -> [T] {
        kept(key, decoder, [InboxKept<T>]()).compactMap(\.value)
    }

    func byId<T: Decodable>(_ type: T.Type, _ key: Key, _ decoder: any Decoder) -> [String: T] {
        kept(key, decoder, [String: InboxKept<T>]()).compactMapValues(\.value)
    }

    func byIds<T: Decodable>(_ type: T.Type, _ key: Key, _ decoder: any Decoder) -> [String: [String: T]] {
        kept(key, decoder, [String: [String: InboxKept<T>]]()).mapValues { $0.compactMapValues(\.value) }
    }
}

/// The Inbox as its two files have it (`inbox.json`, and `copied.json` beside it). A file that is there and can't be read
/// is never taken for an empty one: it is put aside as it was ("inbox.unreadable-….json"), before anything is written
/// over it, and what can be read is.
struct InboxRead {
    var book = InboxBook()
    /// Something of it couldn't be read: files that nothing in [book] holds may be that part's.
    var damaged = false
    /// The files hold less than whole things now: [book] is to be written at once.
    var stale = false
    /// False: what couldn't be read couldn't be put aside either, so nothing may be written over it.
    var writes = true

    private enum Bytes {
        case none, some(Data), unreadable

        init(_ url: URL) {
            do { self = .some(try Data(contentsOf: url)) } catch let error as CocoaError where [.fileReadNoSuchFile, .fileNoSuchFile].contains(error.code) {
                self = .none
            } catch { self = .unreadable }
        }

        var isUnreadable: Bool { if case .unreadable = self { true } else { false } }

        /// The value in it: nil when there is none, or none that can be read ([bad]); [loss]: not all of it could.
        func decoded<T: Decodable>(_ type: T.Type) -> (value: T?, bad: Bool, loss: Bool) {
            switch self {
            case .none: return (nil, false, false)
            case .unreadable: return (nil, true, false)
            case .some(let data):
                let loss = InboxReadLoss(), decoder = JSONDecoder()
                decoder.userInfo[InboxReadLoss.key] = loss
                let value = try? decoder.decode(type, from: data)
                return (value, value == nil, loss.any)
            }
        }
    }

    /// The Inbox at [url]; nil: it is there and can't be read yet, as the phone wasn't unlocked since it started ([unlocked]
    /// is asked only when something couldn't be read).
    @MainActor
    static func from(_ url: URL, unlocked: @MainActor () -> Bool) -> InboxRead? {
        let beside = InboxCopiedFile.url(beside: url)
        let (own, other) = (Bytes(url), Bytes(beside))
        if own.isUnreadable || other.isUnreadable, !unlocked() { return nil }
        let inbox = own.decoded(InboxBook.self), copied = other.decoded(InboxCopiedFile.self)
        var read = InboxRead()
        let stamp = Int64(Date().timeIntervalSince1970 * 1000)
        func aside(_ file: URL, moved: Bool) {
            read.damaged = true
            guard FileManager.default.fileExists(atPath: file.path) else { return }
            let stem = file.deletingPathExtension().lastPathComponent
            let to = file.deletingLastPathComponent().appendingPathComponent("\(stem).unreadable-\(stamp).json")
            do {
                if moved { return try FileManager.default.moveItem(at: file, to: to) }
                // A link takes no room on a full disk; the next write puts a new file in the old one's place.
                do { try FileManager.default.linkItem(at: file, to: to) } catch { try FileManager.default.copyItem(at: file, to: to) }
                read.stale = true
            } catch { read.writes = false }
        }
        if let book = inbox.value {
            read.book = book
            copied.value?.put(into: &read.book)
            if inbox.loss { aside(url, moved: false) }
            // What lost its entry here is still there.
            if copied.bad { aside(beside, moved: true) } else if copied.loss || inbox.loss { aside(beside, moved: false) }
        } else {
            if inbox.bad { aside(url, moved: true) }
            // The texts of an Inbox that isn't there: they go with it.
            if copied.bad || copied.value?.isEmpty == false { aside(beside, moved: true) }
        }
        return read
    }
}

extension InboxBook {
    /// What was [added] before this one could be read; what it has already isn't there twice.
    mutating func takeIn(_ added: InboxBook) {
        let keys = Set(entries.values.map(\.dedupeKey))
        let new = added.entries.filter { entries[$0.key] == nil && !keys.contains($0.value.dedupeKey) }
        func own<T>(_ all: [String: T]) -> [String: T] { all.filter { new[$0.key] != nil } }
        entries.merge(new) { a, _ in a }
        matches.merge(own(added.matches)) { a, _ in a }
        playlists.merge(own(added.playlists)) { a, _ in a }
        playlistMatches.merge(own(added.playlistMatches)) { a, _ in a }
        originals.merge(own(added.originals)) { a, _ in a }
        images.merge(added.images.filter { new[$0.value.entryId] != nil }) { a, _ in a }
        copied.merge(added.copied.filter { new[$0.value.entryId] != nil }) { a, _ in a }
    }
}

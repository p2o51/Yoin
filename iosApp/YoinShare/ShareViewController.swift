import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// "Save to Inbox" in the share sheet (docs/open-in-yoin.md; Android ShareToInboxActivity, #493 / YOI-46). Tiny on
/// purpose and public API only (owner 2026-11-25: it must pass App Review). It takes the shared link or text, keeps
/// it in the App Group's Inbox queue (OpenInInbox.enqueue) and says so (ShareConfirmation): "Saved to Inbox", the
/// link's kind and service as far as its address tells, where to find it. Yoin saves it to the Inbox, reads it and
/// matches it the next time it comes to the front (at once when it is already in front). Text with no music link
/// isn't kept ("No music link found"). A share extension can't open its app (Apple documents
/// `NSExtensionContext.open` for Today and iMessage extensions only), so there is no "Open in Yoin" here, and
/// nothing is sent anywhere from here.
final class ShareViewController: UIViewController {
    private var handled = false

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        guard !handled else { return }
        handled = true
        let items = extensionContext?.inputItems as? [NSExtensionItem] ?? []
        Task { @MainActor in
            // Check shared text for a music link before pictures: Safari, Apple Music, Spotify, WeChat and Xiaohongshu
            // often attach a cover thumbnail (`public.image`) alongside a music URL; the link wins.
            let text = await Self.sharedText(items)
            if let text {
                // A Navidrome public share (Inbox phase 2): kept, unless it is on the listener's own server or a link
                // into the web app that needs a login (Yoin reads the share itself, and says so if it is gone).
                if let navidrome = OpenInInbox.navidromeGlance(text) {
                    let own = OpenInInbox.ownHosts().contains(navidrome.host)
                    if navidrome.login || own {
                        showConfirmation(.refused(own ? .ownServer : .needsPublicShare))
                    } else {
                        OpenInInbox.enqueue(text)
                        OpenInInbox.postShared()
                        showConfirmation(.saved(OpenInInbox.Glance(service: "Navidrome", kind: nil)))
                    }
                    return
                }
                if let glance = OpenInInbox.glance(text) {
                    OpenInInbox.enqueue(text)
                    OpenInInbox.postShared()
                    showConfirmation(.saved(glance))
                    return
                }
            }
            // Screenshots and photos (YOI-97): copied for Yoin, which reads them on its next return.
            if let pictures = await Self.keepImages(items) {
                showConfirmation(pictures)
                return
            }
            // Audio files (Inbox phase 2: WeChat, Files): copied for Yoin, which keeps them on its next return.
            if let files = await Self.keepAudio(items) {
                showConfirmation(files)
                return
            }
            guard text != nil else {
                // Nothing Yoin can take (no link, no text): the share ends without a word.
                extensionContext?.completeRequest(returningItems: nil)
                return
            }
            showConfirmation(.noLink)
        }
    }

    /// The shared audio files, each copied into the App Group's incoming folder and queued for Yoin; what the card
    /// says (the last file kept, else why none was). nil when nothing shared is a file.
    static func keepAudio(_ items: [NSExtensionItem]) async -> ShareConfirmation.Outcome? {
        let providers = items.flatMap { $0.attachments ?? [] }
        let files = providers.compactMap(fileType)
        guard !files.isEmpty else { return nil }
        var kept: String?
        var refusals: [ShareConfirmation.Refusal] = []
        for (provider, type) in files {
            switch await keepFile(provider, type: type) {
            case .success(let format): kept = format
            case .failure(let why): refusals.append(why.refusal)
            }
        }
        if let kept { OpenInInbox.postShared(); return .savedFile(kept.uppercased()) }
        if !refusals.isEmpty, refusals.allSatisfy({ $0 == .unsupportedFormat }) { return .refused(.unsupportedFormat) }
        if !refusals.isEmpty, refusals.allSatisfy({ $0 == .notAudio || $0 == .unsupportedFormat }) {
            return .refused(refusals.contains(.notAudio) ? .notAudio : .unsupportedFormat)
        }
        return .refused(.fileUnreadable)
    }

    /// The most pictures one share keeps (Android InboxImages.MAX_PER_SHARE).
    static let maxImages = 10
    /// The largest picture taken in (Android InboxImages.MAX_INPUT_BYTES).
    static let maxImageBytes = 40 * 1024 * 1024

    /// The shared pictures (YOI-97), each copied into the App Group's incoming folder and queued for Yoin, which
    /// reads them on the device; nil when nothing shared is a picture. Only the pictures go in when a share mixes them
    /// with text (a caption): the text isn't a link to keep.
    static func keepImages(_ items: [NSExtensionItem]) async -> ShareConfirmation.Outcome? {
        let providers = items.flatMap { $0.attachments ?? [] }
        let pictures = providers.compactMap { p -> (NSItemProvider, String)? in
            p.registeredTypeIdentifiers.first { UTType($0)?.conforms(to: .image) == true }.map { (p, $0) }
        }
        guard !pictures.isEmpty else { return nil }
        var kept = 0
        for (provider, type) in pictures.prefix(maxImages) where await keepImage(provider, type: type) { kept += 1 }
        guard kept > 0 else { return .refused(.fileUnreadable) }
        OpenInInbox.postShared()
        return .savedImages(kept)
    }

    private static func keepImage(_ provider: NSItemProvider, type: String) async -> Bool {
        await withCheckedContinuation { continuation in
            _ = provider.loadFileRepresentation(forTypeIdentifier: type) { url, _ in
                guard let url, let dir = OpenInInbox.incomingDirectory else { return continuation.resume(returning: false) }
                let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
                guard size > 0, size <= maxImageBytes else { return continuation.resume(returning: false) }
                let ext = UTType(type)?.preferredFilenameExtension ?? (url.pathExtension.isEmpty ? "img" : url.pathExtension)
                let copy = "\(OpenInInbox.imagePrefix)\(UUID().uuidString.lowercased()).\(ext.lowercased())"
                do {
                    try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
                    try FileManager.default.copyItem(at: url, to: dir.appendingPathComponent(copy))
                } catch {
                    return continuation.resume(returning: false)
                }
                let shownName = provider.suggestedName.map { name in
                    (name as NSString).pathExtension.isEmpty ? "\(name).\(ext)" : name
                } ?? url.lastPathComponent
                OpenInInbox.enqueueFile(copy: copy, name: shownName)
                continuation.resume(returning: true)
            }
        }
    }

    /// A shared attachment that is a file (audio, or a file of any kind that isn't a web link) and the type to load
    /// it as; nil for a link or text.
    private static func fileType(_ provider: NSItemProvider) -> (NSItemProvider, String)? {
        let types = provider.registeredTypeIdentifiers
        if let audio = types.first(where: { id in
            UTType(id).map { $0.conforms(to: .audio) } ?? false || id.hasPrefix("org.xiph.")
        }) {
            return (provider, audio)
        }
        if types.contains(where: { UTType($0)?.conforms(to: .url) == true || UTType($0)?.conforms(to: .text) == true }) {
            return nil
        }
        if let data = types.first(where: { UTType($0)?.conforms(to: .data) == true }) { return (provider, data) }
        return nil
    }

    struct FileProblem: Error {
        var refusal: ShareConfirmation.Refusal
    }

    /// Copies one shared file into the incoming folder and queues it; its format, or why it wasn't kept.
    private static func keepFile(_ provider: NSItemProvider, type: String) async -> Result<String, FileProblem> {
        await withCheckedContinuation { continuation in
            _ = provider.loadFileRepresentation(forTypeIdentifier: type) { url, _ in
                guard let url else { return continuation.resume(returning: .failure(FileProblem(refusal: .fileUnreadable))) }
                let shownName = provider.suggestedName.map { name in
                    (name as NSString).pathExtension.isEmpty ? "\(name).\(url.pathExtension)" : name
                } ?? url.lastPathComponent
                let ext = (shownName as NSString).pathExtension.lowercased()
                let format = OpenInInbox.audioFormats.contains(ext) ? ext
                    : (OpenInInbox.audioFormats.contains(url.pathExtension.lowercased()) ? url.pathExtension.lowercased() : nil)
                if OpenInInbox.unsupportedAudioFormats.contains(ext) || OpenInInbox.unsupportedAudioFormats.contains(url.pathExtension.lowercased()) {
                    return continuation.resume(returning: .failure(FileProblem(refusal: .unsupportedFormat)))
                }
                guard let format else { return continuation.resume(returning: .failure(FileProblem(refusal: .notAudio))) }
                let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
                guard size > 0, Int64(size) <= OpenInInbox.maxAudioBytes, let dir = OpenInInbox.incomingDirectory else {
                    return continuation.resume(returning: .failure(FileProblem(refusal: .fileUnreadable)))
                }
                let copy = "\(UUID().uuidString.lowercased()).\(format)"
                do {
                    try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
                    try FileManager.default.copyItem(at: url, to: dir.appendingPathComponent(copy))
                } catch {
                    return continuation.resume(returning: .failure(FileProblem(refusal: .fileUnreadable)))
                }
                OpenInInbox.enqueueFile(copy: copy, name: shownName)
                continuation.resume(returning: .success(format))
            }
        }
    }

    private func showConfirmation(_ outcome: ShareConfirmation.Outcome) {
        let host = UIHostingController(rootView: ShareConfirmation(outcome: outcome) { [weak self] in
            self?.extensionContext?.completeRequest(returningItems: nil)
        })
        host.view.backgroundColor = .clear
        addChild(host)
        host.view.frame = view.bounds
        host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(host.view)
        host.didMove(toParent: self)
    }

    /// The shared URL, else the shared text, else the item's own text (some apps put the title there and
    /// the link alone in the attachment; the link wins).
    static func sharedText(_ items: [NSExtensionItem]) async -> String? {
        let providers = items.flatMap { $0.attachments ?? [] }
        for p in providers where p.hasItemConformingToTypeIdentifier(UTType.url.identifier) {
            if let url = try? await p.loadItem(forTypeIdentifier: UTType.url.identifier) as? URL, !url.isFileURL {
                return url.absoluteString
            }
        }
        for p in providers where p.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) {
            if let text = try? await p.loadItem(forTypeIdentifier: UTType.plainText.identifier) as? String,
               !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return text
            }
        }
        return items.compactMap { $0.attributedContentText?.string }
            .first { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    }
}

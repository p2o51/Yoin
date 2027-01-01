import SwiftUI
import UIKit

/// The small card the share ends on (Android ShareToInboxSheet, #493 / YOI-46): Saved to Inbox, the link's kind and
/// service as far as its address tells, where to find it, Done. It goes by itself about 2.5 s after it settles
/// (not while VoiceOver is on), on a tap outside or on Done. Public API only, system look (the extension carries
/// none of Yoin's fonts or symbols), a card at the bottom over a dim. Its words are in the `Share` table
/// (Share.xcstrings), bundled in the extension and, for the QA screenshot (`-openInDemo share-confirm`), in the app.
struct ShareConfirmation: View {
    enum Outcome: Equatable {
        case saved(OpenInInbox.Glance)
        /// An audio file kept for the Inbox (Inbox phase 2): its format ("FLAC").
        case savedFile(String)
        /// Screenshots or photos kept for the Inbox (YOI-97): how many.
        case savedImages(Int)
        /// Text with no music link: nothing kept.
        case noLink
        /// A link or file kept back, and why (Inbox phase 2, Android share_inbox_* refusals).
        case refused(Refusal)
    }

    /// Why a link or a file isn't kept (Android ShareToInboxState.Refused.Reason; [unsupportedFormat] is iOS's own).
    enum Refusal: Equatable {
        case ownServer, needsPublicShare, notAudio, unsupportedFormat, fileUnreadable
    }

    /// Nothing was kept: the grey mark, no success haptic.
    private var keptNothing: Bool {
        switch outcome {
        case .noLink, .refused: true
        case .saved, .savedFile, .savedImages: false
        }
    }

    var outcome: Outcome = .saved(OpenInInbox.Glance(service: "Spotify", kind: .album))
    var done: () -> Void
    @State private var shown = false
    @State private var checked = false
    @State private var closed = false

    /// Android: the sheet closes about 2.5 s after it settles with no touch.
    static let idleClose: Duration = .milliseconds(2500)

    var body: some View {
        ZStack(alignment: .bottom) {
            Color.black.opacity(shown ? 0.25 : 0)
                .ignoresSafeArea()
                .onTapGesture(perform: close)
                .accessibilityHidden(true)
            VStack(spacing: 16) {
                mark
                VStack(spacing: 6) {
                    switch outcome {
                    case .saved(let glance):
                        Text("Saved to Inbox", tableName: "Share",
                             comment: "Share extension: the share was kept for the Inbox (Android share_inbox_saved).")
                            .font(.title3.weight(.semibold))
                        if let kind = glance.kind {
                            // The kind and the service, two words told apart by a gap, not a glyph.
                            HStack(spacing: 6) {
                                Text(Self.kindKey(kind), tableName: "Share").fontWeight(.medium)
                                Text(LocalizedStringKey(glance.service), tableName: "Share")
                            }
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        } else {
                            Text(LocalizedStringKey(glance.service), tableName: "Share").font(.subheadline).foregroundStyle(.secondary)
                        }
                        Text("Find it in Library › Inbox", tableName: "Share",
                             comment: "Share extension: where the shared link is (Android share_inbox_where).")
                            .font(.body)
                            .foregroundStyle(.secondary)
                    case .savedFile(let format):
                        Text("Saved to Inbox", tableName: "Share")
                            .font(.title3.weight(.semibold))
                        // Where it came from and its format, two words told apart by a gap (Android's row line).
                        HStack(spacing: 6) {
                            Text("Audio file", tableName: "Share",
                                 comment: "Share extension: an audio file shared in (Android inbox_original_file).")
                                .fontWeight(.medium)
                            Text(verbatim: format)
                        }
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        Text("Find it in Library › Inbox", tableName: "Share")
                            .font(.body)
                            .foregroundStyle(.secondary)
                    case .savedImages(let count):
                        Text("\(count) pictures kept", tableName: "Share",
                             comment: "Share extension: screenshots or photos kept for the Inbox (Android share_inbox_images_kept).")
                            .font(.title3.weight(.semibold))
                        Text("Words in it are read on this device.", tableName: "Share",
                             comment: "Share extension: the pictures' text is read on the device (Android share_inbox_image_body).")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        Text("Find it in Library › Inbox", tableName: "Share")
                            .font(.body)
                            .foregroundStyle(.secondary)
                    case .noLink:
                        Text("No music link found", tableName: "Share",
                             comment: "Share extension: nothing Yoin can keep (Android share_inbox_no_link).")
                            .font(.title3.weight(.semibold))
                        Text("Only links from music apps can be saved to the Inbox.", tableName: "Share",
                             comment: "Share extension (Android share_inbox_no_link_body).")
                            .font(.body)
                            .foregroundStyle(.secondary)
                    case .refused(let why):
                        Text(Self.refusalTitle(why), tableName: "Share")
                            .font(.title3.weight(.semibold))
                        Text(Self.refusalBody(why), tableName: "Share")
                            .font(.body)
                            .foregroundStyle(.secondary)
                    }
                }
                .multilineTextAlignment(.center)
                Button(action: close) {
                    Text("Done", tableName: "Share", comment: "Closes the share confirmation.")
                        .font(.body.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                }
                .buttonStyle(.borderedProminent)
                .buttonBorderShape(.capsule)
            }
            .padding(24)
            .frame(maxWidth: 420)
            .background(.regularMaterial, in: .rect(cornerRadius: 32, style: .continuous))
            .padding(.horizontal, 16)
            .padding(.bottom, 12)
            .offset(y: shown ? 0 : 400)
            .accessibilityElement(children: .contain)
        }
        // Yoin violet (Theme.swift `Yoin.violet` light), white on it in both modes.
        .tint(Color(red: 0x6B / 255, green: 0x4F / 255, blue: 0xD8 / 255))
        .sensoryFeedback(.success, trigger: checked) { _, now in now && !keptNothing }
        .onAppear {
            withAnimation(.spring(response: 0.42, dampingFraction: 0.86)) { shown = true }
            // The receipt's check pops in once the card has landed (Android's expressive spring).
            withAnimation(.spring(response: 0.35, dampingFraction: 0.55).delay(0.25)) { checked = true }
        }
        .task {
            // No auto-close for VoiceOver: the card stays until Done (Android gives TalkBack the system's time).
            guard !UIAccessibility.isVoiceOverRunning else { return }
            try? await Task.sleep(for: .milliseconds(450) + Self.idleClose)
            close()
        }
    }

    private var mark: some View {
        Image(systemName: keptNothing ? "questionmark.circle.fill" : "tray.and.arrow.down.fill")
            .font(.system(size: 34, weight: .semibold))
            .foregroundStyle(.white)
            .frame(width: 64, height: 64)
            .background(keptNothing ? AnyShapeStyle(.secondary) : AnyShapeStyle(.tint), in: .circle)
            .scaleEffect(checked ? 1 : 0.4)
            .opacity(checked ? 1 : 0)
            .accessibilityHidden(true)
    }

    private func close() {
        guard !closed else { return }
        closed = true
        withAnimation(.easeIn(duration: 0.2)) { shown = false }
        Task {
            try? await Task.sleep(for: .milliseconds(200))
            done()
        }
    }

    /// Android share_inbox_own_server / needs_public / not_audio / file_failed, and iOS's unsupported format.
    static func refusalTitle(_ why: Refusal) -> LocalizedStringKey {
        switch why {
        case .ownServer: "Already in your library"
        case .needsPublicShare: "Needs a public share link"
        case .notAudio: "Not a song file"
        case .unsupportedFormat: "iOS can't play this format yet"
        case .fileUnreadable: "Couldn't read the file"
        }
    }

    static func refusalBody(_ why: Refusal) -> LocalizedStringKey {
        switch why {
        case .ownServer: "This link is from your own server."
        case .needsPublicShare: "This link needs a login. A share link plays for anyone."
        case .notAudio, .unsupportedFormat: "MP3, M4A, FLAC and WAV files can be kept."
        case .fileUnreadable: "Try sharing it again."
        }
    }

    static func kindKey(_ kind: OpenInInbox.Glance.Kind) -> LocalizedStringKey {
        switch kind {
        case .song: "Song"
        case .album: "Album"
        case .playlist: "Playlist"
        case .artist: "Artist"
        }
    }
}

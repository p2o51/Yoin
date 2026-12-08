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
        /// Text with no music link: nothing kept.
        case noLink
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
                                Text(verbatim: glance.service)
                            }
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        } else {
                            Text(verbatim: glance.service).font(.subheadline).foregroundStyle(.secondary)
                        }
                        Text("Find it in Library › Inbox", tableName: "Share",
                             comment: "Share extension: where the shared link is (Android share_inbox_where).")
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
        .sensoryFeedback(.success, trigger: checked) { _, now in now && outcome != .noLink }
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
        Image(systemName: outcome == .noLink ? "questionmark.circle.fill" : "tray.and.arrow.down.fill")
            .font(.system(size: 34, weight: .semibold))
            .foregroundStyle(.white)
            .frame(width: 64, height: 64)
            .background(outcome == .noLink ? AnyShapeStyle(.secondary) : AnyShapeStyle(.tint), in: .circle)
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

    static func kindKey(_ kind: OpenInInbox.Glance.Kind) -> LocalizedStringKey {
        switch kind {
        case .song: "Song"
        case .album: "Album"
        case .playlist: "Playlist"
        case .artist: "Artist"
        }
    }
}

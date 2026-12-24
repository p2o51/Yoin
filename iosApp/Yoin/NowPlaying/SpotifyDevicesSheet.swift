import SwiftUI

/// Now Playing's Devices for a Spotify song (Android NowPlayingViewModel's Spotify Connect devices,
/// Codex N17): the account's Connect devices from the Web API, the one playing marked; a tap moves
/// playback there. The system route picker (AirPlay) is for Yoin's own audio, not the Spotify app's.
///
/// A speaker Spotify names without an id, or won't move to through the Web API (Sonos), is listed and
/// opens the Spotify app to switch there: iOS has no output panel for another app's audio (Android
/// opens its system output switcher). Devices seen before stay as recently used for 30 days
/// (`SpotifyDeviceMemory`), and the list reads again when Yoin comes back (from Spotify, say).
struct SpotifyDevicesSheet: View {
    var spotify: SpotifySource
    /// The Spotify account's scope, the key its remembered devices are kept under (nil: none kept).
    var scope: String?
    var scheme: CoverScheme
    var memory = SpotifyDeviceMemory()
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @State private var reads = SpotifyDeviceReads()
    @State private var moving: String?

    var body: some View {
        ScrollView {
            SpotifyDevicesList(devices: reads.devices, failure: reads.failure, moving: moving, loading: reads.loading, scheme: scheme,
                               onRefresh: { Task { await load() } },
                               // Sonos and the like take no Web API transfer: the Spotify app does it.
                               onRow: { d in if d.spotifyOnly { openSpotify() } else { Task { await move(to: d) } } },
                               onMore: openSpotify)
        }
        .refreshable { await load() }
        .presentationDetents([.medium, .large])
        .presentationBackground(scheme.surfaceContainerLow)
        .task { await load() }
        // Back from the Spotify app (a speaker picked there): read where it plays now.
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { Task { await load() } }
        }
        .animation(Yoin.effects, value: reads.devices)
        .animation(Yoin.effects, value: reads.failure)
    }

    /// The line where the list would be: looking (not loaded yet), none found, or nothing when a
    /// failed load already says why.
    static func statusLine(devices: [SpotifySource.Device]?, failed: Bool) -> String? {
        guard devices?.isEmpty ?? true else { return nil }
        if devices == nil { return String(localized: "Looking for devices…") }
        return failed ? nil : String(localized: "No Spotify devices found. Open Spotify on the device you want to play on.")
    }

    /// A row's second line (Android localizedForSheet): moving, a private session (Android's status wins
    /// over the rest), playing, through Spotify, recently used, else Spotify's type.
    static func detail(_ d: SpotifySource.Device, moving: Bool) -> String {
        if moving { return String(localized: "Moving…") }
        if d.privateSession { return String(localized: "Private session") }
        if d.isActive { return String(localized: "Playing here") }
        if d.spotifyOnly { return String(localized: "Switch through Spotify") }
        if d.remembered { return String(localized: "May need waking in Spotify") }
        return typeLabel(d.type)
    }

    /// A row's symbol by Spotify's device type: a speaker for the ones that only play sound, else the
    /// computer-and-phone one.
    static func icon(_ type: String) -> String {
        ["Speaker", "AVR", "CastAudio"].contains(type) ? "speaker" : "devices"
    }

    /// Spotify's device type in the app's language (Android shows an icon, no word, so there are no
    /// Android strings for these); a type Spotify adds later shows as it comes.
    static func typeLabel(_ type: String) -> String {
        switch type {
        case "Computer": String(localized: "Computer", comment: "A Spotify device type")
        case "Smartphone": String(localized: "Smartphone", comment: "A Spotify device type")
        case "Tablet": String(localized: "Tablet", comment: "A Spotify device type")
        case "Speaker": String(localized: "Speaker", comment: "A Spotify device type")
        case "TV": String(localized: "TV", comment: "A Spotify device type")
        case "AVR": String(localized: "AVR", comment: "A Spotify device type: an AV receiver")
        case "STB": String(localized: "STB", comment: "A Spotify device type: a set-top box")
        case "GameConsole": String(localized: "GameConsole", comment: "A Spotify device type")
        case "CastVideo": String(localized: "CastVideo", comment: "A Spotify device type: a Google Cast video device")
        case "CastAudio": String(localized: "CastAudio", comment: "A Spotify device type: a Google Cast audio device")
        case "Automobile": String(localized: "Automobile", comment: "A Spotify device type")
        default: type
        }
    }

    /// The Spotify app, where its own picker reaches the speakers Yoin can't move to.
    private func openSpotify() {
        guard let url = URL(string: "spotify:") else { return }
        openURL(url) { opened in
            if !opened { reads.failure = String(localized: "Couldn't open Spotify.") }
        }
    }

    /// [moveFailed]: the reload behind a move that failed.
    private func load(moveFailed: Bool = false) async {
        await reads.load(moveFailed: moveFailed) {
            let listed = try await spotify.sheetDevices()
            let now = Int64(Date().timeIntervalSince1970 * 1000)
            return scope.map { memory.rows(listed, scope: $0, nowMs: now) } ?? listed
        }
    }

    private func move(to d: SpotifySource.Device) async {
        reads.failure = nil
        moving = d.id
        defer { moving = nil }
        do {
            try await spotify.transfer(to: d.id)
            NotificationCenter.default.post(name: SpotifyPlayingDevice.transferred, object: nil,
                                            userInfo: ["id": d.id, "name": d.name, "type": d.type])
            dismiss()
        } catch {
            if d.remembered {
                // Asleep: Spotify only wakes a local speaker from its own picker.
                reads.failure = String(localized: "That speaker is asleep. Pick it once in Spotify (More devices), then Yoin can control it.")
                openSpotify()
            } else {
                reads.failure = SpotifySource.message(for: error)
            }
            await load(moveFailed: true)
        }
    }
}

/// What the Devices sheet has read. Opening it, its refresh, a pull and coming back to Yoin each start a read, so two
/// can be under way: the later one counts, and an earlier one that ends after it changes nothing.
@MainActor
@Observable
final class SpotifyDeviceReads {
    private(set) var devices: [SpotifySource.Device]?
    /// The line above the list: a read's failure, or what the sheet says of a move.
    var failure: String?
    private var last = 0
    private var running: Set<Int> = []
    private var ended = 0
    /// The latest read that ended while a later one was still under way.
    private var waiting: Read?

    private struct Read {
        var number: Int
        var result: Result<[SpotifySource.Device], any Error>
        var moveFailed: Bool
    }

    /// A read that still counts is under way: the header's refresh turns to a spinner (Android DevicesSheet loading).
    var loading: Bool { running.contains { $0 > ended } }

    /// [moveFailed]: the reload behind a move that failed.
    func load(moveFailed: Bool = false, _ read: () async throws -> [SpotifySource.Device]) async {
        last += 1
        let number = last
        running.insert(number)
        let result: Result<[SpotifySource.Device], any Error>
        do { result = .success(try await read()) } catch { result = .failure(error) }
        running.remove(number)
        if case .failure(let error) = result, error is CancellationError {
            // Called off (a pull let go of): it says nothing, and what the read before it brought counts after all.
            if let waiting, !running.contains(where: { $0 > waiting.number }) { take(waiting) }
            return
        }
        let read = Read(number: number, result: result, moveFailed: moveFailed)
        if running.contains(where: { $0 > number }) {
            if number > (waiting?.number ?? ended) { waiting = read }
        } else if number > ended {
            take(read)
        }
    }

    private func take(_ read: Read) {
        ended = read.number
        waiting = nil
        let moveFailed = read.moveFailed
        switch read.result {
        case .success(let listed):
            devices = listed
            failure = Self.failure(after: nil, showing: failure, moveFailed: moveFailed)
        case .failure(let error):
            // The devices read before stay under the line.
            if devices == nil { devices = [] }
            failure = Self.failure(after: SpotifySource.message(for: error), showing: failure, moveFailed: moveFailed)
        }
    }

    /// What stands above the list after a read: its own failure, or none once it went through. [moveFailed]: the
    /// read right after a move that failed, whose line stays (the read isn't the listener's).
    static func failure(after readFailure: String?, showing current: String?, moveFailed: Bool) -> String? {
        moveFailed ? (current ?? readFailure) : readFailure
    }
}

/// The Devices sheet's content: the title and its refresh, a failure, the devices (the one playing marked), and
/// More devices. What a tap does is the caller's: the sheet moves playback or opens the Spotify app; the tip
/// page's demo phone (Tips, SpotifySpeakers) acts it out on made-up devices with nothing behind them.
struct SpotifyDevicesList: View {
    var devices: [SpotifySource.Device]?
    var failure: String?
    /// The device a move is under way to.
    var moving: String?
    /// A read is under way: the header's refresh turns to a spinner (Android DevicesSheet loading).
    var loading: Bool
    var scheme: CoverScheme
    var onRefresh: () -> Void
    var onRow: (SpotifySource.Device) -> Void
    var onMore: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 8) {
                Text("Devices")
                    .yoinRole(Tokens.type.headlineSmall)
                    .foregroundStyle(scheme.onSurface)
                Spacer(minLength: 0)
                refreshButton
            }
            // A failed load or move says so above the list, whether or not the list has devices
            // (Android DevicesSheet errorMessage, parity C-U10).
            if let failure {
                Text(failure)
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(scheme.error)
                    .padding(.horizontal, 8)
                    .transition(.opacity)
            }
            if let devices, !devices.isEmpty {
                VStack(spacing: 2) {
                    ForEach(Array(devices.enumerated()), id: \.element.id) { i, d in
                        row(d).background(scheme.surfaceBright, in: CloudSyncView.segment(i, devices.count))
                    }
                }
            } else if let line = SpotifyDevicesSheet.statusLine(devices: devices, failed: failure != nil) {
                Text(line)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
            }
            // The Web API lists only devices online in Spotify's cloud; Sonos and Cast speakers
            // wake only from Spotify's own picker (Android MoreDevicesRow, owner 2026-11-08).
            if devices != nil { moreDevices.transition(.opacity) }
        }
        .padding(24)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Reads the list again (Android DevicesSheet's header IconButton): a spinner while it reads, which
    /// pulling the list down does too.
    private var refreshButton: some View {
        Button(action: onRefresh) {
            Group {
                if loading {
                    ProgressView().controlSize(.small).tint(scheme.onSurfaceVariant)
                } else {
                    YoinIcon("refresh", size: 22).foregroundStyle(scheme.onSurfaceVariant)
                }
            }
            .frame(width: 44, height: 44)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        .disabled(loading)
        .accessibilityLabel(String(localized: "Refresh devices"))
        .demoTarget("devicesRefresh")
    }

    private var moreDevices: some View {
        Button(action: onMore) {
            HStack(spacing: 16) {
                YoinIcon("speaker", size: 22)
                    .foregroundStyle(scheme.onSurfaceVariant)
                VStack(alignment: .leading, spacing: 2) {
                    Text("More devices…")
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(scheme.onSurface)
                    Text("Sonos and other speakers, through Spotify. Yoin keeps control.")
                        .yoinRole(Tokens.type.bodySmall)
                        .foregroundStyle(scheme.onSurfaceVariant)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 64, alignment: .leading)
            .background(scheme.surfaceContainer, in: CloudSyncView.segment(0, 1))
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        .demoTarget("devicesMore")
    }

    private func row(_ d: SpotifySource.Device) -> some View {
        Button { onRow(d) } label: {
            HStack(spacing: 16) {
                YoinIcon(d.isActive ? "equalizer" : SpotifyDevicesSheet.icon(d.type), size: 22)
                    .foregroundStyle(d.isActive ? scheme.primary : scheme.onSurfaceVariant)
                VStack(alignment: .leading, spacing: 2) {
                    Text(d.name)
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(d.isActive ? scheme.primary : scheme.onSurface)
                    Text(SpotifyDevicesSheet.detail(d, moving: moving == d.id))
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        // One line gives way to the next at once: a cross-fade laid "Moving…" over the line it
                        // replaced (two lines over one in Chinese).
                        .contentTransition(.identity)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 64, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        // The playing row keeps full strength (Android DeviceRow: alpha 1 when active); the others dim
        // while a move is under way.
        .allowsHitTesting(!d.isActive && moving == nil)
        .opacity(moving != nil && moving != d.id && !d.isActive ? 0.6 : 1)
        .animation(Yoin.effects, value: moving)
        .accessibilityAddTraits(d.isActive ? .isSelected : [])
        .demoTarget("device-\(d.id)")
    }
}

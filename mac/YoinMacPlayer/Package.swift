// swift-tools-version:5.10
// Yoin's Mac player: MusicKit (ApplicationMusicPlayer) for Apple Music, AVQueuePlayer for Subsonic /
// any URL stream, MPNowPlayingInfoCenter + MPRemoteCommandCenter, and the Apple Music tokens, behind a
// C ABI that the Compose desktop app loads over JNA (desktopApp/.../player/JnaMacPlayerNative.kt).
// docs/mac-player.md describes the API; docs/mac-compose-spike.md has the spike's findings.
import PackageDescription

let package = Package(
    name: "YoinMacPlayer",
    platforms: [.macOS(.v14)],
    products: [
        .library(name: "YoinMacPlayer", type: .dynamic, targets: ["YoinMacPlayer"]),
        .executable(name: "mk-probe", targets: ["mk-probe"]),
    ],
    targets: [
        .target(
            name: "YoinMacPlayer",
            linkerSettings: [
                .linkedFramework("MusicKit"),
                .linkedFramework("AVFoundation"),
                .linkedFramework("MediaPlayer"),
                .linkedFramework("AppKit"),
                // The Inbox's pictures (TextReading.swift): text read on the Mac, HEIC opened.
                .linkedFramework("Vision"),
                .linkedFramework("ImageIO"),
            ]
        ),
        // The spike's MusicKit calls from a plain Swift executable (debug aid), to tell a
        // JVM-hosting problem apart from a MusicKit / signing one.
        .executableTarget(name: "mk-probe", dependencies: ["YoinMacPlayer"]),
        // `swift test`: AVQueuePlayer queue edits on silent local WAV files, never played (AVEngineQueueTests).
        .testTarget(name: "YoinMacPlayerTests", dependencies: ["YoinMacPlayer"]),
    ]
)

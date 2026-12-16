// swift-tools-version:5.10
// Yoin's Mac player: MusicKit (ApplicationMusicPlayer) for Apple Music, AVQueuePlayer for Subsonic /
// any URL stream, MPNowPlayingInfoCenter + MPRemoteCommandCenter, and the Apple Music tokens, behind a
// C ABI that the Compose desktop app loads over JNA (desktopApp/.../player/JnaMacPlayerNative.kt).
// docs/mac-player.md describes the API; docs/mac-compose-spike.md has the spike's findings.
// Sing (Sources/YoinMacPlayer/Sing/): Core ML separation, AVAssetReader decoding and the live tap that takes the vocal
// out of the playing item; CYoinSing holds the C11 atomics its audio thread needs (macOS 14 has no Swift Atomics).
import PackageDescription

let package = Package(
    name: "YoinMacPlayer",
    platforms: [.macOS(.v14)],
    products: [
        .library(name: "YoinMacPlayer", type: .dynamic, targets: ["YoinMacPlayer"]),
        .executable(name: "mk-probe", targets: ["mk-probe"]),
    ],
    targets: [
        .target(name: "CYoinSing"),
        .target(
            name: "YoinMacPlayer",
            dependencies: ["CYoinSing"],
            linkerSettings: [
                .linkedFramework("MusicKit"),
                .linkedFramework("AVFoundation"),
                .linkedFramework("MediaPlayer"),
                .linkedFramework("AppKit"),
                // The Inbox's pictures (TextReading.swift): text read on the Mac, HEIC opened.
                .linkedFramework("Vision"),
                .linkedFramework("ImageIO"),
                // Sing: the Lyra-Sing-Lite model (Core ML), the tap (MediaToolbox), vDSP (Accelerate).
                .linkedFramework("CoreML"),
                .linkedFramework("MediaToolbox"),
                .linkedFramework("Accelerate"),
            ]
        ),
        // The spike's MusicKit calls from a plain Swift executable (debug aid), to tell a
        // JVM-hosting problem apart from a MusicKit / signing one.
        .executableTarget(name: "mk-probe", dependencies: ["YoinMacPlayer"]),
        // `swift test`: AVQueuePlayer queue edits on silent local WAV files, never played (AVEngineQueueTests).
        // Sing: the golden mix vectors (shared/src/commonTest/resources/golden/sing-mix.json), the model's shape, a real
        // tap on a muted AVPlayer.
        .testTarget(name: "YoinMacPlayerTests", dependencies: ["YoinMacPlayer", "CYoinSing"]),
    ]
)

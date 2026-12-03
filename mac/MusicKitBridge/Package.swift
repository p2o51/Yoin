// swift-tools-version:5.10
// Yoin macOS spike: MusicKit (ApplicationMusicPlayer) behind a C ABI, loaded by the
// Compose desktop app over JNA (desktopApp/.../musickit/AppleMusicBridge.kt).
// docs/mac-compose-spike.md has the findings.
import PackageDescription

let package = Package(
    name: "YoinMusicKitBridge",
    platforms: [.macOS(.v14)],
    products: [
        .library(name: "YoinMusicKitBridge", type: .dynamic, targets: ["YoinMusicKitBridge"]),
        .executable(name: "mk-probe", targets: ["mk-probe"]),
    ],
    targets: [
        .target(name: "YoinMusicKitBridge", linkerSettings: [.linkedFramework("MusicKit")]),
        // The same calls from a plain Swift executable (debug aid), to tell a
        // JVM-hosting problem apart from a MusicKit / signing one.
        .executableTarget(name: "mk-probe", dependencies: ["YoinMusicKitBridge"]),
    ]
)

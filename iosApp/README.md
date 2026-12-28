# Yoin for iOS & iPadOS (`iosApp/`)

Native SwiftUI client (`iOS 26` / `iPadOS 26`, Liquid Glass, also running on macOS via Designed for iPad alongside KMP `desktopApp`) linked against static `YoinShared.xcframework` from `:shared` (`Subsonic`, `Plex`, `Apple MusicKit`, `Spotify`, `CloudKit` + `Google Drive` sync, `CoreML` Sing, `YoinShare` extension, and `WidgetKit`). Guardrail checks live in `YoinTests/SourceGuardrailTests.swift`.

## Build & Test

1. Build the KMP framework when `:shared` changes:
   ```sh
   ./gradlew :shared:assembleYoinSharedXCFramework
   ```
2. Regenerate the Xcode project after adding or moving Swift files (`project.yml`):
   ```sh
   cd iosApp && xcodegen generate
   ```
3. Run unit and guardrail tests on Simulator:
   ```sh
   DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer xcodebuild test \
     -project iosApp/Yoin.xcodeproj -scheme Yoin \
     -destination 'platform=iOS Simulator,name=iPhone 17 Pro'
   ```

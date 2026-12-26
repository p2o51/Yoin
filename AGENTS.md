# AGENTS.md

## Build & Verify

- Android & KMP: `./gradlew ktlintCheck :shared:testAndroidHostTest :ui:core:testAndroidHostTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
- Shared UI against Compose Multiplatform 1.12: `./gradlew checkUiCmpFloor -Pyoin.uiCmpFloor=true -Pyoin.desktop=false`
- UI string check: `./scripts/check-hardcoded-strings.sh`
- HarmonyOS: `cd harmony && flutter analyze && flutter test`
- iOS / iPadOS: `cd iosApp && xcodegen generate` then `xcodebuild test -project iosApp/Yoin.xcodeproj -scheme Yoin`
- macOS desktop (`desktopApp/`, JDK 21, e.g. Android Studio's JBR): `./gradlew :desktopApp:test :shared:jvmTest :ui:core:jvmTest :ui:components:jvmTest` and `cd mac/YoinMacPlayer && swift test`; `./gradlew :desktopApp:run` to launch. `-Pyoin.desktop=false` leaves `:desktopApp` out of the build (the Android CI jobs and Release use it).

## Mechanized Guardrails (Source of Truth)

Architecture, UI, motion, test-hygiene, and localization rules are enforced by automated tests rather than prose docs:

- `app/src/test/java/com/gpo/yoin/ArchitectureGuardrailTest.kt` — `:shared` `commonMain` purity, no new Android-bound UI files (Android parts go in `*Android.kt`; `android-ui-baseline.txt` only shrinks), provider DTO boundary, Room `@Entity` `provider` column isolation, `data/repository/` acyclic & `<= 750` LOC limit, manifest permission allowlist, and `*DetailActivity` predictive-back theme.
- `app/src/test/java/com/gpo/yoin/SharedUiGuardrailTest.kt` — the shared UI rules below.
- `app/src/test/java/com/gpo/yoin/ui/UiAndCopyGuardrailTest.kt` — `YoinSymbols`-only icons (`../yoin-symbols`), `YoinModalBottomSheet` & shared back-handler wrappers, `LocalYoinWindowInfo` + `topBarsPadding()`, EN/`zh-rCN` string parity, zero hardcoded UI strings, and zero leaked storage/code identifiers, buzzwords, or inline glyph separators in UI copy.
- `app/src/test/java/com/gpo/yoin/ui/theme/MotionGuardrailTest.kt` — `YoinMotion` springs over raw `tween()`.
- `app/src/test/java/com/gpo/yoin/TestHygieneGuardrailTest.kt` — zero `@Ignore`, zero non-opt-in `Thread.sleep`, zero private reflection.
- `harmony/test/architecture_guardrail_test.dart` & `iosApp/YoinTests/SourceGuardrailTests.swift` — HarmonyOS and Apple symbol/window guardrails.

## Shared UI (`ui/`)

One Compose UI for Android, the Mac and Windows. iOS stays SwiftUI.

- `:shared` — logic only, no Compose.
- `:ui:core` — colours, type, shapes and icons, and the platform seams: `LocalYoinImages`, `LocalYoinCoverColors`, `rememberYoinHaptics`, `LocalYoinWindowInfo`, `LocalYoinMotionSpecs` (until the motion files move here). Each app provides them in its theme.
- `:ui:components` — small components built on `:ui:core`, and their texts: `uiText(UiText.name)`, written once as Android string XML in `ui/components/src/sharedRes` (`values`, `values-zh-rCN`). A string moves there with the component that needs it; its name must not exist in `app/src/main/res`.
- `:app` and `:desktopApp` keep their shells: navigation, back, windows, menus, player.

Android is the reference look. Where the desktop differs on purpose, the shared component takes a parameter for it.

1. Common code has no `android.*`, `java.*`, `R` or Coil. Images go through the one image interface of `:ui:core`.
2. Colours, type, shapes and motion come from `:ui:core` and are declared nowhere else.
3. `desktopApp/.../ported/` takes no new files. `desktop-ported-baseline.txt` only shrinks; when it is empty the folder goes.
4. Only API that Compose Multiplatform 1.12 already has (`gradle/ui-cmp-floor.gradle.kts`), so a HarmonyOS build stays possible. Where that can't be done, keep the call in the app shell or behind an `expect`, and write the reason next to it.

`SharedUiGuardrailTest` checks 1–3 (`./gradlew :app:sourceGuardrails` runs all guardrails, uncached); `checkUiCmpFloor` compiles against 1.12 for 4. The icon, motion, window and copy rules above also cover `ui/`.

## Irreducible Domain Judgments

- Classify new surfaces cleanly as a root tab, pushed Activity / wide-column entry, shell overlay, or `YoinModalBottomSheet` without mixing routes and overlays.
- For the macOS desktop app, consult [`docs/mac-ui.md`](docs/mac-ui.md) (UI, data, sync, release DMG) and [`docs/mac-player.md`](docs/mac-player.md) (the Swift player bridge).
- Consult [`docs/platforms.md`](docs/platforms.md) for the live cross-platform feature parity matrix and [`docs/i18n/zh-glossary.md`](docs/i18n/zh-glossary.md) for canonical Chinese UI terminology.
- Follow the copywriting boundaries in [`docs/i18n/zh-glossary.md`](docs/i18n/zh-glossary.md) ("作者原文保护与改写边界"): fix typos, translationese, and terminology inconsistencies without bureaucratizing author voice, and never rewrite strings marked with `<!-- keep-copy -->` or `// keep-copy`.
- Keep user-facing release notes to 1–2 plain user-benefit sentences per feature; synchronize privacy/compliance disclosures in [`docs/privacy-policy-draft.md`](docs/privacy-policy-draft.md), CI/release setup in [`docs/ci-cd.md`](docs/ci-cd.md), visual prototypes in [`design/hifi/`](design/hifi/README.md), and public site docs in sibling `../yoin-site`.

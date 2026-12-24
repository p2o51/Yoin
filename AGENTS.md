# AGENTS.md

## Build & Verify

- Android & KMP: `./gradlew ktlintCheck :shared:testAndroidHostTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
- UI string check: `./scripts/check-hardcoded-strings.sh`
- HarmonyOS: `cd harmony && flutter analyze && flutter test`
- iOS / iPadOS: `cd iosApp && xcodegen generate` then `xcodebuild test -project iosApp/Yoin.xcodeproj -scheme Yoin`
- macOS desktop (`desktopApp/`, JDK 21, e.g. Android Studio's JBR): `./gradlew :desktopApp:test :shared:jvmTest` and `cd mac/YoinMacPlayer && swift test`; `./gradlew :desktopApp:run` to launch. `-Pyoin.desktop=false` leaves `:desktopApp` out of the build (the Android CI jobs and Release use it).

## Mechanized Guardrails (Source of Truth)

Architecture, UI, motion, test-hygiene, and localization rules are enforced by automated tests rather than prose docs:

- `app/src/test/java/com/gpo/yoin/ArchitectureGuardrailTest.kt` — `:shared` `commonMain` purity, no new Android-bound UI files (Android parts go in `*Android.kt`; `android-ui-baseline.txt` only shrinks), provider DTO boundary, Room `@Entity` `provider` column isolation, `data/repository/` acyclic & `<= 750` LOC limit, manifest permission allowlist, and `*DetailActivity` predictive-back theme.
- `app/src/test/java/com/gpo/yoin/ui/UiAndCopyGuardrailTest.kt` — `YoinSymbols`-only icons (`../yoin-symbols`), `YoinModalBottomSheet` & shared back-handler wrappers, `LocalYoinWindowInfo` + `topBarsPadding()`, EN/`zh-rCN` string parity, zero hardcoded UI strings, and zero leaked storage/code identifiers, buzzwords, or inline glyph separators in UI copy.
- `app/src/test/java/com/gpo/yoin/ui/theme/MotionGuardrailTest.kt` — `YoinMotion` springs over raw `tween()`.
- `app/src/test/java/com/gpo/yoin/TestHygieneGuardrailTest.kt` — zero `@Ignore`, zero non-opt-in `Thread.sleep`, zero private reflection.
- `harmony/test/architecture_guardrail_test.dart` & `iosApp/YoinTests/SourceGuardrailTests.swift` — HarmonyOS and Apple symbol/window guardrails.

## Irreducible Domain Judgments

- Classify new surfaces cleanly as a root tab, pushed Activity / wide-column entry, shell overlay, or `YoinModalBottomSheet` without mixing routes and overlays.
- For the macOS desktop app, consult [`docs/mac-ui.md`](docs/mac-ui.md) (UI, data, sync, release DMG) and [`docs/mac-player.md`](docs/mac-player.md) (the Swift player bridge).
- Consult [`docs/platforms.md`](docs/platforms.md) for the live cross-platform feature parity matrix and [`docs/i18n/zh-glossary.md`](docs/i18n/zh-glossary.md) for canonical Chinese UI terminology.
- Follow the copywriting boundaries in [`docs/i18n/zh-glossary.md`](docs/i18n/zh-glossary.md) ("作者原文保护与改写边界"): fix typos, translationese, and terminology inconsistencies without bureaucratizing author voice, and never rewrite strings marked with `<!-- keep-copy -->` or `// keep-copy`.
- Keep user-facing release notes to 1–2 plain user-benefit sentences per feature; synchronize privacy/compliance disclosures in [`docs/privacy-policy-draft.md`](docs/privacy-policy-draft.md), CI/release setup in [`docs/ci-cd.md`](docs/ci-cd.md), visual prototypes in [`design/hifi/`](design/hifi/README.md), and public site docs in sibling `../yoin-site`.

# CI/CD, Secrets & Release Runbook

Workflow definitions live in [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) and [`.github/workflows/release.yml`](../.github/workflows/release.yml).

## Automated Gates

- **`ktlint` job (runs on all PRs including forks)**: `./gradlew ktlintCheck` + `./scripts/check-hardcoded-strings.sh`.
- **Unit & Guardrail Suites**: `:shared:testAndroidHostTest` and `:app:testDebugUnitTest` (including `ArchitectureGuardrailTest`, `UiAndCopyGuardrailTest`, `MotionGuardrailTest`, and `TestHygieneGuardrailTest`), plus `:app:lintDebug` and `:app:assembleDebug`.
- **Android goldens (not in the `CI gate` yet)**: [`.github/workflows/goldens.yml`](../.github/workflows/goldens.yml) runs `./gradlew :app:verifyGoldens` on a macOS arm64 runner for PRs and `main` pushes that touch UI, resources, `:shared` common code, goldens or the build; on failure it uploads the expected / actual / diff images (`golden-diffs`). The 99 PNGs in `app/src/test/goldens` (JUnit category `com.gpo.yoin.golden.GoldenTest`, excluded from every other test run) are recorded on macOS arm64 with `./gradlew :app:recordGoldens`; review the PNG diff and say in the PR why any changed.
- **HarmonyOS & Apple**: `flutter analyze && flutter test` (`harmony/test/architecture_guardrail_test.dart`) and Xcode unit tests (`iosApp/YoinTests/SourceGuardrailTests.swift`).

## External Secrets & Proprietary Assets

- **Apple MusicKit AARs (`CI_ASSETS_TOKEN`)**: `musickitauth-release-1.1.2.aar` and `mediaplayback-release-1.1.1.aar` ([`app/libs/README-apple-music.md`](../app/libs/README-apple-music.md)) cannot be redistributed in this public repo. First-party CI runs fetch them via `.github/actions/apple-musickit` using `CI_ASSETS_TOKEN`; fork and Dependabot PRs skip compile/test/lint jobs while enforcing `ktlintCheck` and `check-hardcoded-strings.sh`.
- **Sibling `yoin-symbols` Checkout**: CI checks out `p2o51/yoin-symbols@main` and passes `-PyoinSymbolsDir=yoin-symbols`.
- **Offline Robolectric Jars**: `app/build.gradle.kts` pins `android-all-instrumented` jars via `:app:robolectricDepsProperties` (retried with 30/60/120s backoff in CI) so unit tests never download Maven artifacts mid-run.
- **Release Signing**: Android release AABs/APKs read keystore credentials from GitHub Secrets (`YOIN_UPLOAD_*`); macOS `0.8` DMGs notarize via keychain profile `yoin-notary`.

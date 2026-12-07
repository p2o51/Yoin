# Contributing to Yoin

Thanks for helping out! This is a short guide to the workflow. For CI/CD and release
details see [docs/ci-cd.md](docs/ci-cd.md).

## Workflow

1. **Branch off `main`.** Use a descriptive prefix: `feat/…`, `fix/…`, `refactor/…`,
   `chore/…`, `docs/…`.
2. **Make the change** and keep commits in
   [Conventional Commits](https://www.conventionalcommits.org/) style
   (`feat(detail): …`, `fix(np): …`), matching the existing history.
3. **Update Tips and public/compliance docs in the same PR.**
   - **Tips:** New gestures, shortcuts, or hidden entry points require an in-app Tip update (`HomeBubbleTip` in `ui/home/HomeBubbleSay.kt`, demos in `ui/tips/`, and platform counterparts).
   - **Privacy & Releases (`0.x.y`):** Changes affecting storage, network requests, permissions, or third-party SDKs must update [`docs/privacy-policy-draft.md`](docs/privacy-policy-draft.md) (and `yoin-site` on release).
4. **Run the checks locally** (see below) before opening a PR.
5. **Open a pull request** into `main`. The PR template walks through summary,
   testing, and the checklist.
6. **CI must be green** and conversations resolved before merging.

Direct pushes to `main` are blocked by branch protection.

## Running checks locally

Use Android Studio's bundled JBR for command-line builds:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"

./scripts/check-hardcoded-strings.sh # zero hardcoded UI strings — CI gate
./gradlew ktlintCheck                # style — CI gate
./gradlew ktlintFormat               # auto-fix style
./gradlew test                       # unit & guardrail tests — CI gate
./gradlew :app:lintDebug             # Android Lint (baseline) — CI gate
./gradlew assembleDebug              # debug build — CI gate
```

If your PR touches `harmony/` or `iosApp/` / `:shared`, also run the platform checks documented in [`harmony/README.md`](harmony/README.md) (`flutter analyze && flutter test`) and [`iosApp/README.md`](iosApp/README.md).

## Don't commit secrets

Keystores (`*.jks`/`*.keystore`), `local.properties`, and API tokens are
git-ignored — keep it that way. Release signing and Play uploads run from GitHub
Actions secrets (see [docs/ci-cd.md](docs/ci-cd.md)).

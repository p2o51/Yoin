<!-- Keep the title in Conventional Commits style, e.g. feat(detail): ... / fix(np): ... -->

## Summary

<!-- What does this change and why? Link any related issue (Closes #123). -->

## Type of change

- [ ] feat — new user-facing capability
- [ ] fix — bug fix
- [ ] refactor / chore — no behaviour change
- [ ] docs / ci

## How was this tested?

<!-- Unit tests, manual device/emulator runs, screenshots for UI work. -->

## Checklist

- [ ] `./gradlew ktlintCheck` and `./scripts/check-hardcoded-strings.sh` pass locally (and `flutter analyze && flutter test` / Xcode tests when touching `harmony/` or `iosApp/`)
- [ ] `./gradlew test` passes locally (including architecture, UI/copy, motion, and test-hygiene guardrail suites)
- [ ] UI changes include before/after screenshots or a screen recording
- [ ] Changes affecting data storage, permissions, or network requests update `docs/privacy-policy-draft.md`
- [ ] New or changed gestures, shortcuts, and hidden entry points update in-app Tips (`HomeBubbleTip` / `ui/tips/`) in the same PR
- [ ] No secrets, keystores, or tokens committed

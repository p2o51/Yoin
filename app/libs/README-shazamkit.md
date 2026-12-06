# Apple ShazamKit Android SDK

Song recognition in the Inbox (听歌识曲, `docs/design.md` › Inbox) runs on Apple's ShazamKit Android SDK. Apple
distributes it as an AAR from its developer site (sign in with an Apple developer account):
https://developer.apple.com/shazamkit/android/ (download: ShazamKit Android SDK, 2.1.1). It isn't on Maven and
can't be redistributed, so, like the MusicKit AARs, it is gitignored here.

Put the AAR in this folder under a name starting `shazamkit-android-` (Apple ships it as
`shazamkit-android-release.aar`):

- `shazamkit-android-release.aar` 2.1.1 (`com.shazam.shazamkit.BuildConfig.LIBRARY_VERSION_NAME`), downloaded
  2026-12-06, SHA-256 `e85310c6737f1025a3b0f7852fa73f06840fad5b484ea38ca4912d5d8ad2bc86`.

Use 2.1.0 or later: earlier versions' native libraries don't load on 16 KB page devices (2.1.1's `libsigx.so` and
`libc++_shared.so` have 16 KB `PT_LOAD` alignment).

What the build does with it (`app/build.gradle.kts`, `shazamKitAar`):

- **AAR present**: `src/shazamkit/java` (the ShazamKit recognizer) is compiled instead of `src/noShazamkit/java`
  (a stand-in with no recognizer), the AAR and Retrofit's Gson converter are added (ShazamKit calls Apple through
  Retrofit + Gson on OkHttp, as Apple's install notes list), and the Inbox offers 识别歌曲 once Yoin's developer
  token can be fetched.
- **AAR absent** (CI and release builds today): nothing changes; the entry is never shown.

Two native-library notes:

- ShazamKit and the MusicKit playback AAR both ship `libc++_shared.so`. The build packages ShazamKit's copy as the
  app's own (`shazamKitLibcxx` task), which wins over both dependencies' copies. It exports every libc++ symbol
  `libappleMusicSDK.so` imports; the 2019 MusicKit copy lacks `basic_stringbuf` / `basic_ostringstream` symbols that
  `libsigx.so` needs. Apple Music playback with this libc++ still needs a device check.
- ShazamKit adds `libsigx.so` for all four ABIs (about 0.4 MB each).

The developer token is Yoin's MusicKit token (`YoinTokenService`, the Cloudflare Worker in
`services/apple-music-token/`): ShazamKit takes the same ES256 JWT, and ShazamKit is enabled on the Media ID
`media.com.gpo.yoin` behind that key. No key or token is bundled.

CI: `.github/actions/apple-musickit` downloads the MusicKit AARs from a release of the private
`p2o51/yoin-ci-assets` repository with `CI_ASSETS_TOKEN`. ShazamKit could ship the same way (a release such as
`apple-shazamkit-2.1.1` with this AAR, and a SHA-256-checked download step); until then CI builds don't include it.

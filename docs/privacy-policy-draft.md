# Yoin Privacy Policy Reference (`0.6.5`)

> Canonical in-repo privacy disclosure baseline kept in sync with `https://yoin.gojyuplus.com/privacy` and actual Android, iOS/iPadOS, macOS, Wear OS, and HarmonyOS code.

## 1. Local-First Storage & Credentials

- **No Yoin Account or First-Party Telemetry**: Yoin operates without a Yoin user account, advertising SDKs, or third-party behavioral analytics. Listening history, 0.1-step ratings, timestamped notes, Scrapbook entries, and Inbox items are stored locally on your device.
- **Credential & API Key Storage**:
  - **Android**: Music service credentials (`noBackupFilesDir/profile_credentials/`, AES-GCM encrypted via Android Keystore), NeoDB tokens, and Online AI / external search keys (Google Gemini, DeepSeek, Qwen, custom OpenAI/Anthropic endpoints, Exa, Tavily, Brave, Volcengine Doubao in `noBackupFilesDir/ai_provider.json`) are stored in private non-backed-up storage excluded from both Android Auto Backup and Google Drive cloud sync. (Before database v46 the Gemini key was kept in the local Room database, which Android Auto Backup can include; updating moves it out once.)
  - **iOS / iPadOS / macOS**: Credentials and API keys are stored in the Apple system **Keychain**.
  - **HarmonyOS**: Credentials and API keys are stored in HarmonyOS **Asset Store Kit (`SecretStore`)**.
  - **Wear OS**: Short-lived salted grants transfer over `MessageClient` into Keystore-sealed `watch_logins.sealed`.

## 2. Network Requests Triggered by Features

- **Connected Music Sources**: Subsonic/OpenSubsonic servers, Spotify (Web API & App Remote/Connect), and Apple Music (MusicKit) receive authentication and library/playback requests directly from your device (Apple Music developer tokens may be fetched from Yoin's stateless token worker unless you supply your own).
- **Lyrics, Metadata & Magic Links**: Foreground clipboard link checks inspect `ClipDescription` metadata before reading copied URLs (storing only a local timestamp/hash to avoid repeat prompts). Automatic or manual lyric/metadata/link lookups query QQ Music, NetEase (directly at `music.163.com`), LRCLIB, Huawei Music (manual search), MusicBrainz (ISRC lookup), Discogs, Odesli (`song.link`), or public music-link pages using track/album titles, artist names, barcodes, or ISRCs.
- **Inbox shares and files (Android, iOS)**: A Navidrome public share link you share or paste into the Inbox is read from that server's public share page (no login, no credentials sent), and its audio, cover and, when the share allows it, its download are streamed from that server only when you play or save it. Audio files you share into the Inbox are copied into app-private storage on your device (never uploaded or backed up) and deleted once the entry leaves the Inbox; what you play from them is not added to listening history. On iOS, the share extension hands a file to Yoin through the app's own App Group container, and Yoin keeps the hosts (not the addresses or sign-ins) of your own servers there so the extension can tell a share from your own server.
- **Microphone & Camera (`RECORD_AUDIO`, iOS `NSCameraUsageDescription`)**: Microphone access is requested at runtime only when you explicitly start Inbox song recognition (ShazamKit, generating an ephemeral acoustic signature without background recording or storing raw audio); iOS camera access is requested only when you open the Inbox album barcode/QR scanner, decoding barcodes locally on device.
- **Smart Assist (Online AI & On-Device Models)**:
  - **Online AI**: When you use Lyrics translation, Song/Album `About`, or `Ask`, prompts containing song/album metadata and lyrics are sent directly using **your own API key** to your selected provider (Google Gemini, DeepSeek, Qwen, or your custom OpenAI/Anthropic endpoint) and optional search provider (Google Search grounding, DeepSeek, Exa, Tavily, Brave, or Doubao).
  - **On-Device AI**: Android **Gemini Nano** (AICore), **Lyra Sing** (`:sing-model-pack` LiteRT vocal separation via Play AI Delivery), and Apple **FoundationModels** / **CoreML Sing** run locally on your device without uploading audio or notes to Yoin.
- **Cloud Sync & NeoDB**:
  - **Google Drive (`appDataFolder`) & Apple iCloud (`CloudKit` private database `iCloud.com.gpo.yoin`)**: When enabled by you, syncs ratings, song/album notes, Album About/Q&A, album links, lyric translations, and playlist backups (`playlist_backup`) over HTTPS into your own cloud storage. Credentials and API keys are never uploaded to cloud sync.
  - **NeoDB**: Public review lookups (`别人怎么说`) and optional rating/review publishing run only against your configured NeoDB instance. When that page opens, its 在别处看看 / Look elsewhere line looks the album's title and artist up on MusicBrainz and Wikidata to link the album's Discogs, AllMusic and Wikipedia pages (nothing about you is sent; the answers are kept in memory only).
- **Casting**: The Android build includes the **Google Cast SDK** for Chromecast playback, which sends standard anonymous Cast device/session diagnostics to Google. iOS/macOS use system AirPlay and HarmonyOS uses system `AVCastPickerHelper`.

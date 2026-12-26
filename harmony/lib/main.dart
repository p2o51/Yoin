import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'data/inbox/inbox_providers.dart';
import 'app/platform_overrides.dart';
import 'app/providers.dart';
import 'cards/play_card.dart';
import 'data/applemusic/apple_music_name_region.dart';
import 'continueon/continue_on_card.dart';
import 'continueon/continue_on_controller.dart';
import 'data/applemusic/apple_music_source.dart';
import 'data/cache/cover_cache.dart';
import 'data/cache/cover_color_cache.dart';
import 'data/backup/playlist_backup_providers.dart';
import 'data/sync/cloud_sync_providers.dart';
import 'data/profile/profile.dart';
import 'desktop/desktop_history.dart';
import 'data/subsonic/subsonic_music_source.dart';
import 'home/home_bubble_tips.dart';
import 'landing/landing_host.dart';
import 'launch/launch_splash.dart';
import 'launch/launch_splash_overlay.dart';
import 'neodb/neodb_providers.dart';
import 'nowplaying/haptics.dart';
import 'nowplaying/lyrics_prefetch.dart';
import 'offline/offline_providers.dart';
import 'platform/input/yoin_binding.dart';
import 'platform/motion/system_motion.dart';
import 'platform/playback/channel_playback_engine.dart';
import 'platform/posture/display_posture.dart';
import 'platform/window/start_window.dart';
import 'platform/window/window_caption.dart';
import 'openin/open_in_host_widget.dart';
import 'platform/yoin_platform.dart';
import 'playback/play_trace.dart';
import 'playback/playback_controller.dart';
import 'settings/backup/restore_live_update.dart';
import 'settings/stream_quality.dart';
import 'shell/app_chrome.dart';
import 'shell/shell_screen.dart';
import 'shell/shell_state.dart';
import 'theme/playback_theme.dart';
import 'theme/system_bars.dart';
import 'ui/adaptive/edge_split.dart';
import 'ui/adaptive/yoin_window_info.dart';
import 'ui/component/ai_service_scope.dart';
import 'ui/component/artwork_image.dart';
import 'ui/component/artwork_retry.dart';
import 'ui/component/system_reduce_motion_scope.dart';

Future<void> main() async {
  YoinBinding.ensureInitialized();
  // Edge to edge: content runs under the status and navigation bars.
  SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
  // The ONE place the platform is chosen: HarmonyOS channels, or the
  // Windows / desktop stand-ins (docs/windows.md).
  final platform = YoinPlatform.forHost();
  // Named haptics are static calls (YoinHaptics); they play on the platform's vibrator.
  YoinHaptics.install(platform.haptics);
  // Settings › Help and about › Export log: from here on, playback events are kept (cacheDir/playtrace.log).
  PlayTrace.shared.install(platform.appFiles.cacheDirectory);
  PlayTrace.shared.log('app launch');
  // Every cover reads through one disk cache under the cache folder, and a
  // failed one asks again when the network recovers or the app comes back.
  ArtworkImages.install(
    CoverDiskCache(directory: platform.appFiles.cacheDirectory, freeBytes: platform.appFiles.cacheFreeBytes),
  );
  ArtworkRetryWatcher.start(platform.networkBearer);
  // Preload the compact cover-colour cache alongside system motion settings so
  // previously seen covers paint in their true colours on Frame 1 without waiting
  // for image decode or isolate quantisation.
  final colorCacheReady = CoverColorStore.install(platform.appFiles.cacheDirectory);
  // Reduce motion is known before the first frame, so a cold start under 减弱动画 or power saving skips
  // Home's intro bloom (Android reads it synchronously); a plugin that never answers can't hold the launch.
  // A PC window's caption too, so the first frame is laid out for the desktop shell when the window is ready for it;
  // no answer in time counts as not settled yet, and the launch splash holds over it.
  var caption = const WindowCaption(pending: true);
  await Future.wait<void>([
    platform.systemMotion.read().timeout(
      systemMotionFirstReadTimeout,
      onTimeout: () => SystemMotionSettings.normal,
    ),
    colorCacheReady.timeout(const Duration(milliseconds: 120), onTimeout: () {}),
    platform.windowCaption
        .read()
        .then((read) => caption = read)
        .timeout(const Duration(milliseconds: 120), onTimeout: () => caption),
  ]);
  LaunchSplash.begin();
  runApp(
    ProviderScope(
      overrides: [
        ...platformOverrides(platform),
        musicSourceFactoryProvider.overrideWith(
          (ref) => (credentials) => switch (credentials) {
            // Settings › Streaming quality decides each song's stream.
            SubsonicCredentials() => SubsonicMusicSource(credentials, streamPlanner: subsonicStreamPlanner(ref)),
            // Settings › the account's page › Song names decides its names.
            AppleMusicCredentials() => AppleMusicSource(
              credentials,
              yoinTokens: ref.read(yoinAppleMusicTokensProvider),
              nameRegion: appleMusicNameRegionReader(
                () => ref.read(profileRepositoryProvider),
                () => ref.read(keyValueStoreProvider),
                credentials,
              ),
              // Personal builds only (YOIN_AM_PLAYBACK): songs play once the native player loaded.
              nativePlayerReady: switch (platform.playbackEngine) {
                final ChannelPlaybackEngine engine => () => engine.hasPlayer(appleMusicPlayerScheme),
                _ => null,
              },
            ),
          },
        ),
      ],
      child: YoinApp(
        windowCaption: platform.windowCaption,
        initialCaption: caption,
        startWindow: platform.startWindow,
      ),
    ),
  );
}

class YoinApp extends ConsumerWidget {
  const YoinApp({
    super.key,
    this.windowCaption = const ChannelWindowCaptionHost(),
    this.initialCaption = WindowCaption.none,
    this.startWindow = const NoStartWindowHost(),
  });

  /// The platform's window caption host (HarmonyOS 2in1: title bar hidden).
  final WindowCaptionHost windowCaption;

  /// Its caption as read before the first frame.
  final WindowCaption initialCaption;

  /// The system's start window, which the launch splash takes over from.
  final StartWindowHost startWindow;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    // The playback chain lives as long as the app, with or without a bar or
    // player on screen: scrobbling, play history, rehydrating the queue and
    // the system's "open Now Playing" all run in it.
    ref.listen(playbackControllerProvider, (_, _) {});
    // The next songs' lyrics are fetched ahead for every place that shows them.
    ref.listen(lyricsPrefetchProvider, (_, _) {});
    // The Play service card follows the active account's listening for as
    // long as the app runs, and delivers card taps (lib/cards/play_card.dart).
    ref.listen(playCardPublisherProvider, (_, _) {});
    // Downloads left queued carry on as the app starts (Android ensureStarted).
    ref.listen(offlineDownloadsProvider, (_, _) {});
    // Cloud sync runs with the app (a cycle on coming to the front, an upload on leaving).
    ref.listen(cloudSyncLifecycleProvider, (_, _) {});
    // Playlist backups follow their playlists each time the app comes to the front (never in the background).
    ref.listen(playlistBackupFollowerProvider, (_, _) {});
    // The Inbox's sweep of shared files' copies and its account pruning.
    ref.listen(inboxBackgroundProvider, (_, _) {});
    // A playlist restore's notification, tapped, opens its backup's page.
    ref.listen(restoreNoticeTapsProvider, (_, _) {});
    // After a Phone Clone or cloud restore, the old phone's NeoDB dirty flags go (once per launch).
    ref.listen(neoDbRestoreGuardProvider, (_, _) {});
    // Continue On lives with the app: it offers the hand-off while a song is
    // loaded and takes one this device is started or brought back with.
    ref.listen(continueOnProvider, (_, _) {});
    // The playing cover themes the whole app, in ONE cut (no theme tween:
    // owner 2026-11-04); equal schemes keep the same ThemeData instance.
    final seed = ref.watch(playbackThemeProvider.select((t) => t.seed));
    return MaterialApp(
      title: 'Yoin',
      debugShowCheckedModeBanner: false,
      theme: playbackThemeData(seed, Brightness.light),
      darkTheme: playbackThemeData(seed, Brightness.dark),
      themeMode: ThemeMode.system,
      themeAnimationDuration: Duration.zero,
      supportedLocales: const [Locale('en'), Locale('zh')],
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      navigatorKey: appNavigatorKey,
      // The desktop shell's title row follows the pages (Back / Forward, the rail's open cover).
      navigatorObservers: [DesktopHistory.instance],
      // Inside the theme (the builder's own context is above it), so the
      // status-bar icons follow light / dark.
      builder: (context, child) => Builder(
        // The system's reduce motion (HarmonyOS 减弱动画, animations off) as disableAnimations for every
        // reduced path below, followed while the app runs (Android MotionCapabilityProvider).
        builder: (context) => SystemReduceMotionScope(
          // The AI service in use, for every line of copy that names it (Ask DeepSeek, 问千问).
          child: ActiveAiServiceScope(
            child: YoinWindowCaption(
              host: windowCaption,
              initial: initialCaption,
              child: YoinSystemBars(
                // The first-run landing covers the whole chrome (bar and player included).
                child: _PostureWindowScope(
                  child: Stack(
                    fit: StackFit.expand,
                    children: [
                      LandingHost(child: AppChrome(child: child!)),
                      // A Continue On hand-off's card, over everything, the first-run landing included (Android
                      // MainActivity draws it above LandingHost): a device without the account still says so.
                      const ContinueOnCardHost(),
                      // Open in Yoin: text shared to Yoin, the clipboard's music links and their card.
                      const OpenInCardHost(),
                      // A cold start's first frames: the start window's mark, until there is something to show.
                      LaunchSplashOverlay(startWindow: startWindow),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
      home: const ShellScreen(),
    );
  }
}

/// The window, measured, with the display's posture (yoin/posture): Tabletop
/// on a half fold with a horizontal crease, and the side cutouts the
/// landscape Button Group stands beside.
class _PostureWindowScope extends ConsumerWidget {
  const _PostureWindowScope({required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final posture = ref.watch(displayPostureProvider).value ?? DisplayPosture.flat;
    if (posture.foldable case final folds?) HomeBubbleTip.deviceFolds = folds;
    return DisplayPostureScope(
      posture: posture,
      child: YoinWindowScope.measured(posture: posture, child: child),
    );
  }
}

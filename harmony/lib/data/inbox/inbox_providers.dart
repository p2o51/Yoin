/// The Inbox's app-wide pieces as Riverpod providers (Android AppContainer's
/// inbox block). main() keeps [inboxBackgroundProvider] alive for the app's
/// lifetime: the audio-file sweep and account pruning run whether or not the
/// Inbox is open.
library;

import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../app/providers.dart';
import '../../inbox/inbox_strings.dart';
import '../../library/album_library.dart';
import '../../offline/offline_providers.dart';
import '../../platform/inbox/inbox_host.dart';
import '../ai/ai_client.dart';
import '../ai/ai_settings.dart';
import '../model/model.dart';
import '../openin/open_in_coordinator.dart';
import '../openin/open_in_settings.dart';
import '../profile/profile.dart';
import '../source/music_source.dart';
import 'image/image_song_finder.dart';
import 'image/inbox_images.dart';
import 'image/song_name_models.dart';
import 'inbox_audio_files.dart';
import 'inbox_coordinator.dart';
import 'inbox_matcher.dart';
import 'inbox_models.dart';
import 'inbox_playlist_matcher.dart';
import 'inbox_repository.dart';
import 'musicbrainz_barcode.dart';
import 'navidrome_share.dart';
import 'navidrome_share_reader.dart';
import 'share_to_inbox.dart';
import 'shared_playlist_reader.dart';

/// The listener's accounts: the one in use through [activeSourceProvider],
/// any other built for one call and released after it.
final class AppInboxAccounts implements InboxAccounts {
  AppInboxAccounts(this._ref);

  final Ref _ref;

  @override
  Future<List<Profile>> profiles() async {
    final repo = _ref.read(profileRepositoryProvider);
    final all = await repo.profiles();
    final active = (await repo.activeProfile())?.id;
    return [...all.where((p) => p.id == active), ...all.where((p) => p.id != active)];
  }

  @override
  Future<String?> activeProfileId() async => (await _ref.read(profileRepositoryProvider).activeProfile())?.id;

  @override
  Future<T?> withSource<T>(String profileId, Future<T> Function(MusicSource source) block) async {
    final repo = _ref.read(profileRepositoryProvider);
    if ((await repo.activeProfile())?.id == profileId) {
      final source = await _ref.read(activeSourceProvider.future);
      return source == null ? null : await block(source);
    }
    final credentials = await repo.credentials(profileId);
    if (credentials == null) return null;
    final source = _ref.read(musicSourceFactoryProvider)(credentials);
    try {
      return await block(source);
    } finally {
      source.dispose();
    }
  }
}

final inboxAccountsProvider = Provider<InboxAccounts>((ref) => AppInboxAccounts(ref));

/// The book, in the app's files folder (in memory where the build keeps no files).
final inboxRepositoryProvider = Provider<InboxRepository>((ref) {
  final repository = InboxRepository(FileInboxBookStorage(ref.watch(appFilesHostProvider)));
  ref.onDispose(repository.dispose);
  return repository;
});

/// Bumped by every change to the book: what the Inbox's screens watch (they read the repository then).
final inboxRevisionProvider = NotifierProvider<InboxRevision, int>(InboxRevision.new);

class InboxRevision extends Notifier<int> {
  @override
  int build() {
    final repository = ref.watch(inboxRepositoryProvider);
    final sub = repository.changes.listen((_) {
      if (ref.mounted) state++;
    });
    ref.onDispose(sub.cancel);
    // Once the book is read, its rows show.
    unawaited(
      repository.ready().then((_) {
        if (ref.mounted) state++;
      }),
    );
    return 0;
  }
}

/// 加入资料库 in one account: the heart's one owner for the account in use (so every list shows it at
/// once), straight on the source for another.
Future<void> _writeToLibrary(Ref ref, String profileId, InboxKind kind, MediaId id) async {
  final accounts = ref.read(inboxAccountsProvider);
  final active = await accounts.activeProfileId();
  if (profileId == active) {
    final source = await ref.read(activeSourceProvider.future);
    if (source == null) throw StateError('No source');
    if (inboxLibraryRoute(kind, source.capabilities) == InboxLibraryRoute.favorite) {
      final landed = await ref.read(favoriteOverridesProvider.notifier).setFavorite(id, target: true, previous: false);
      if (!landed) throw StateError('Not favorited');
      return;
    }
    if (inboxLibraryRoute(kind, source.capabilities) == InboxLibraryRoute.saveAlbum) {
      // The album's page shows it, and Library reads its lists again.
      await ref.read(albumLibraryProvider.notifier).save(id);
      return;
    }
    await addInboxEntryTo(source, kind, id);
    return;
  }
  final done = await accounts.withSource(profileId, (source) async {
    await addInboxEntryTo(source, kind, id);
    return true;
  });
  if (done != true) throw StateError('No source for $profileId');
}

/// 加入资料库 for one account, as the rows do it: what an Inbox picture's song page saves a song with (YOI-97).
final inboxLibraryWriterProvider = Provider<Future<void> Function(String profileId, InboxKind kind, MediaId id)>(
  (ref) => (profileId, kind, id) => _writeToLibrary(ref, profileId, kind, id),
);

final inboxCoordinatorProvider = Provider<InboxCoordinator>((ref) {
  final coordinator = InboxCoordinator(
    repository: ref.watch(inboxRepositoryProvider),
    accounts: ref.watch(inboxAccountsProvider),
    writer: (profileId, kind, id) => _writeToLibrary(ref, profileId, kind, id),
  );
  ref.onDispose(coordinator.dispose);
  return coordinator;
});

final inboxPlaylistMatcherProvider = Provider<InboxPlaylistMatcher>((ref) {
  final matcher = InboxPlaylistMatcher(
    repository: ref.watch(inboxRepositoryProvider),
    accounts: ref.watch(inboxAccountsProvider),
  );
  ref.onDispose(matcher.dispose);
  return matcher;
});

final sharedPlaylistLookupProvider = Provider<SharedPlaylistLookup>(
  (ref) => SharedPlaylistReader(client: ref.watch(musicLinkHttpClientProvider)),
);

final navidromeShareReaderProvider = Provider<NavidromeShareReader>(
  (ref) => NavidromeShareReader.over(ref.watch(musicLinkHttpClientProvider)),
);

final musicBrainzBarcodeProvider = Provider<MusicBrainzBarcodeClient>(
  (ref) => MusicBrainzBarcodeClient(ref.watch(musicLinkHttpClientProvider)),
);

/// `<filesDir>/inbox/audio`, where the ArkTS share handler copies audio files to.
Future<Directory?> _audioDirectory(Ref ref) async {
  final root = await ref.read(appFilesHostProvider).filesDirectory();
  if (root == null) return null;
  final sep = Platform.pathSeparator;
  return Directory('${root.path}${sep}inbox${sep}audio');
}

final inboxAudioFilesProvider = Provider<InboxAudioFiles>((ref) {
  final files = InboxAudioFiles(
    repository: ref.watch(inboxRepositoryProvider),
    directory: () => _audioDirectory(ref),
    matchMissing: ref.watch(inboxCoordinatorProvider).matchMissing,
  );
  ref.onDispose(files.dispose);
  return files;
});

/// `<filesDir>/inbox/images`, where the ArkTS intake copies pictures to (YOI-97).
Future<Directory?> _imageDirectory(Ref ref) async {
  final root = await ref.read(appFilesHostProvider).filesDirectory();
  if (root == null) return null;
  final sep = Platform.pathSeparator;
  return Directory('${root.path}${sep}inbox${sep}images');
}

/// How long the AI service set up in Settings has to name a picture's songs.
const _imageNamesTimeout = Duration(seconds: 30);

/// The Inbox's pictures (YOI-97): their text read on the device, the names
/// in it picked out by the AI service set up in Settings (the text only, when
/// one is ready; else the rules; HarmonyOS gives apps no on-device model) and
/// looked for in the listener's accounts.
final inboxImagesProvider = Provider<InboxImages>((ref) {
  final images = InboxImages(
    repository: ref.watch(inboxRepositoryProvider),
    reader: HostTextReader(ref.watch(inboxHostProvider)),
    finder: ImageSongFinder(ref.watch(inboxAccountsProvider)),
    links: ref.watch(musicLinkLookupProvider),
    directory: () => _imageDirectory(ref),
    names: ImageNameReader(
      device: () async => null,
      cloud: () async {
        final ai = await ref.read(aiSettingsProvider.future);
        if (!ai.isReady) return null;
        final client = ref.read(aiClientProvider);
        return CloudSongNameModel(
          (prompt) => client.generate(
            ai,
            prompt,
            temperature: SongNamePrompt.temperature,
            useSearch: false,
            timeout: _imageNamesTimeout,
          ),
        );
      },
      cloudTimeout: _imageNamesTimeout,
    ),
  );
  ref.onDispose(images.dispose);
  return images;
});

/// Whether a picture's names go to the AI service set up in Settings (its privacy line says so).
final inboxImageNamesInCloudProvider = FutureProvider<bool>((ref) async {
  final ai = await ref.watch(aiSettingsProvider.future);
  return ai.isReady;
});

/// The strings the data layer writes into entries (a share's artist line), in the system's language.
InboxStrings _systemStrings() {
  try {
    return InboxStrings.forLanguage(PlatformDispatcher.instance.locale.languageCode);
  } catch (_) {
    return InboxStrings.en;
  }
}

/// The hosts of the listener's own Subsonic / Navidrome servers: a share there is already in their library.
Future<Set<String>> _ownHosts(Ref ref) async {
  final repo = ref.read(profileRepositoryProvider);
  final hosts = <String>{};
  for (final p in await repo.profiles()) {
    try {
      final credentials = await repo.credentials(p.id);
      if (credentials is SubsonicCredentials) {
        final host = NavidromeShareParser.hostOf(credentials.baseUrl);
        if (host != null) hosts.add(host);
      }
    } catch (_) {}
  }
  return hosts;
}

final shareToInboxProvider = Provider<ShareToInbox>(
  (ref) => ShareToInbox(
    repository: ref.watch(inboxRepositoryProvider),
    coordinator: ref.watch(inboxCoordinatorProvider),
    lookup: ref.watch(musicLinkLookupProvider),
    playlists: ref.watch(sharedPlaylistLookupProvider),
    playlistMatcher: ref.watch(inboxPlaylistMatcherProvider),
    navidrome: ref.watch(navidromeShareReaderProvider),
    audioFiles: ref.watch(inboxAudioFilesProvider),
    serviceEnabled: (service) async {
      final settings = ref.read(openInSettingsProvider.notifier);
      await settings.ready();
      return ref.read(openInSettingsProvider).isServiceEnabled(service);
    },
    ownHosts: () => _ownHosts(ref),
    artistLine: (artists) => _systemStrings().artistLine(artists),
  ),
);

/// The Inbox's work that runs while the app does: copies of audio files swept
/// once their entries have left, and what removed accounts had matched forgotten.
final inboxBackgroundProvider = Provider<void>((ref) {
  try {
    ref.read(inboxAudioFilesProvider).watch();
  } catch (e) {
    debugPrint('inbox: sweep not started (${e.runtimeType})');
  }
  try {
    ref.read(inboxImagesProvider).start();
  } catch (e) {
    debugPrint('inbox: pictures not started (${e.runtimeType})');
  }
  ref.listen(activeSourceProvider, (_, next) {
    if (!next.hasValue) return;
    unawaited(ref.read(inboxCoordinatorProvider).pruneProfiles().catchError((Object _) {}));
    // Another account, or this one reconnected: the names of pictures no account could be asked about, again.
    unawaited(ref.read(inboxImagesProvider).askAgain().catchError((Object _) {}));
  });
});

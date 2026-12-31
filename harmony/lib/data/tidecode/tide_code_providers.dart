/// Tide codes over Apple Music's public catalogue (Android di/NetworkGraph.kt, YOI-246): read with Yoin's own developer
/// token, never a listener's, and there without an Apple Music account too.
library;

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../app/providers.dart';
import '../../playback/playback_controller.dart';
import '../applemusic/apple_music_api.dart';
import '../openin/music_link.dart';
import '../openin/open_in_coordinator.dart';
import '../openin/open_in_settings.dart';
import '../shareelsewhere/share_elsewhere_models.dart';
import '../source/music_source.dart';
import 'share_tide_codes.dart';
import 'tide_code_links.dart';
import 'tide_pictures.dart';

final publicAppleMusicCatalogProvider = Provider<AppleMusicApi>((ref) {
  final tokens = ref.watch(yoinAppleMusicTokensProvider);
  return AppleMusicApi(
    developerToken: tokens.token,
    musicUserToken: () => null,
    client: ref.watch(musicLinkHttpClientProvider),
    onDeveloperTokenRejected: tokens.reject,
  );
});

Future<bool> _appleMusicLinksOn(Ref ref) async {
  await ref.read(openInSettingsProvider.notifier).ready();
  return ref.read(openInSettingsProvider).isServiceEnabled(MusicLinkService.appleMusic);
}

/// The tide code a share card prints for its song; null where none is ever printed (a demo).
final shareTideCodesProvider = Provider<ShareCodeSource?>(
  (ref) => ShareTideCodes(
    catalog: ref.watch(publicAppleMusicCatalogProvider),
    storefront: shareRegionStorefront,
    enabled: () => _appleMusicLinksOn(ref),
    track: (id) async {
      final source = await ref.read(activeSourceProvider.future);
      if (source == null || source.provider != id.provider) return null;
      final playing = ref.read(playbackControllerProvider).current;
      final track = playing?.id == id ? playing : await source.trackLookup?.getTrack(id);
      return track == null ? null : (track: track, isrc: source.trackCodes?.isrcOf(id));
    },
  ),
);

/// What a tide code read off a card opens.
final tideCodeLinksProvider = Provider<TideCodeLinks>(
  (ref) => TideCodeLinks(
    catalog: ref.watch(publicAppleMusicCatalogProvider),
    storefront: shareRegionStorefront,
    enabled: () => _appleMusicLinksOn(ref),
  ),
);

/// The song or album the tide code in the picture at a path names; null without one, or none found, or offline: the
/// picture is only a picture then.
final tidePictureItemProvider = Provider<Future<TideCodeItem?> Function(String path)>((ref) {
  final links = ref.watch(tideCodeLinksProvider);
  return (path) async {
    final content = await TidePictures.read(path);
    if (content == null) return null;
    try {
      return await links.find(content);
    } catch (e) {
      debugPrint('tide code: not looked up (${e.runtimeType})');
      return null;
    }
  };
});

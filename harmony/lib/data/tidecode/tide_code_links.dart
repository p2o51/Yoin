/// The song or album a read tide code names (Android data/tidecode/TideCodeLinks.kt, YOI-246).
library;

import 'dart:async';

import '../applemusic/apple_music_api.dart';
import '../applemusic/apple_music_mappers.dart';
import '../openin/music_link.dart';
import '../openin/music_link_metadata.dart';
import 'share_tide_codes.dart';
import 'tide_code_content.dart';

/// What a read code opens: the item's Apple Music page ([url]), kept as if it had been pasted, and what it names.
typedef TideCodeItem = ({String url, MusicLinkMetadata metadata});

/// A number is one country's: the reader's own store is asked for its counterpart there, then the others for the number
/// itself, so a song the reader's country lacks is still named and looked for in their accounts by its title and artist.
final class TideCodeLinks {
  TideCodeLinks({
    required this.catalog,
    required this.storefront,
    required this.enabled,
    this.timeout = const Duration(seconds: 8),
  });

  final AppleMusicApi catalog;
  final String Function() storefront;

  /// Settings › Smart assist › Magic links › Apple Music: off, a code opens nothing, as such a link doesn't.
  final FutureOr<bool> Function() enabled;
  final Duration timeout;

  /// Where cards come from most, the stores whose catalogues differ most from each other.
  static const _stores = ['us', 'jp', 'cn', 'tw', 'hk', 'kr', 'gb'];

  /// Null: no store has it (or Apple Music's links are off). Throws when it couldn't be looked up.
  Future<TideCodeItem?> find(TideCodeContent content) async {
    if (!await enabled()) return null;
    return _look(content).timeout(timeout);
  }

  Future<TideCodeItem?> _look(TideCodeContent content) async {
    final own = storefront();
    final number = '${content.number}';
    final type = content.kind == TideCodeKind.song ? 'songs' : 'albums';
    final page = await orNullWithoutStore(
      () => catalog.resourcePage(['v1', 'catalog', own, type], personal: false, query: {'filter[equivalents]': number}),
    );
    final here = page == null ? null : _item(content.kind, own, page);
    if (here != null) return here;
    for (final store in _stores) {
      if (store == own) continue;
      final page = await orNullWithoutStore(
        () => catalog.resourcePage(['v1', 'catalog', store, type, number], personal: false),
      );
      final item = page == null ? null : _item(content.kind, store, page);
      if (item != null) return item;
    }
    return null;
  }

  static TideCodeItem? _item(TideCodeKind kind, String store, AppleMusicJson page) {
    final resource = resources(page).firstOrNull;
    final id = text(resource, 'id');
    if (resource == null || id == null) return null;
    final linkKind = kind == TideCodeKind.song ? MusicLinkKind.track : MusicLinkKind.album;
    final metadata = MusicLinkMetadata.fromAppleMusicResource(linkKind, resource);
    if (metadata == null || metadata.isEmpty) return null;
    return (url: MusicLink(MusicLinkService.appleMusic, linkKind, id, store, '').canonicalUrl, metadata: metadata);
  }
}

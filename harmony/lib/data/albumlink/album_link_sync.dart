/// Sync codec for `album_link` records (Dart port of :shared `com.gpo.yoin.shared.albumlink.AlbumLinkSync`).
library;

import '../sync/sync_contracts.dart';
import 'album_links.dart';

abstract final class AlbumLinkSync {
  static const String kind = SyncKinds.albumLink;
  static const int kindVersion = 1;

  static String key(AlbumLinkEdge edge) => SyncFormat.compositeKey([edge.provider, edge.albumIdA, edge.albumIdB]);

  /// `(provider, albumIdA, albumIdB)` of [key], or null when not 3 non-empty parts in stored order.
  static (String, String, String)? keyParts(String key) {
    final parts = key.split(SyncFormat.keySeparator);
    if (parts.length != 3 || parts.any((p) => p.isEmpty) || parts[1].compareTo(parts[2]) >= 0) return null;
    return (parts[0], parts[1], parts[2]);
  }

  static JsonMap payload(AlbumLinkEdge edge) => {
    'provider': edge.provider,
    'albumIdA': edge.albumIdA,
    'albumIdB': edge.albumIdB,
    'state': edge.state.wire,
    'updatedAt': edge.updatedAt,
  };

  /// Parses [payload], returning null when malformed, out of order, or holding an unknown state.
  static AlbumLinkEdge? parse(JsonMap payload) {
    String? str(String name) {
      final raw = payload[name];
      return raw is String && raw.isNotEmpty ? raw : null;
    }

    final provider = str('provider');
    final a = str('albumIdA');
    final b = str('albumIdB');
    final state = AlbumLinkState.fromWire(str('state'));
    final rawTs = payload['updatedAt'];
    if (provider == null || a == null || b == null || state == null) return null;
    if (a.compareTo(b) >= 0) return null;
    if (rawTs is! int) return null;
    return AlbumLinkEdge(provider: provider, albumIdA: a, albumIdB: b, state: state, updatedAt: rawTs);
  }
}

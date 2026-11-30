/// Album links <-> [SyncKinds.albumLink] (Android adapters/AlbumLinkSyncAdapter.kt).
///
/// One record per pair per account, key = provider␟albumIdA␟albumIdB, payload = [AlbumLinkSync.payload].
/// Rows are never deleted: unlinking writes `removed`, "not the same" writes `dismissed`, both ordinary
/// last-writer-wins values (`propagatesDeletes = false`). Rows with an unknown state (from a newer
/// client) are omitted from [readAll] and skipped on [apply], never overwritten.
library;

import '../../albumlink/album_link_store.dart';
import '../../albumlink/album_link_sync.dart';
import '../sync_contracts.dart';
import 'sync_projections.dart';

typedef AlbumLinkStoreFor = AlbumLinkStore Function(String profileId);

class AlbumLinkSyncAdapter extends SyncAdapter {
  AlbumLinkSyncAdapter(this._storeFor);

  final AlbumLinkStoreFor _storeFor;

  @override
  String get kind => SyncKinds.albumLink;
  @override
  int get kindVersion => AlbumLinkSync.kindVersion;
  @override
  FileClass get fileClass => FileClass.state;
  @override
  bool get perAccount => true;
  @override
  bool get propagatesDeletes => false;
  @override
  ConflictPolicy get conflictPolicy => ConflictPolicy.lww;

  static String _profile(String? id) => id ?? (throw ArgumentError('album_link is per-account'));

  @override
  Future<List<DomainRow>> readAll(String? localProfileId) async {
    final store = _storeFor(_profile(localProfileId));
    final edges = await store.edges();
    return [
      for (final edge in edges)
        DomainRow(
          key: AlbumLinkSync.key(edge),
          projection: AlbumLinkSync.payload(edge),
          rowTs: edge.updatedAt,
        ),
    ];
  }

  @override
  JsonMap? project(JsonMap payload) {
    final edge = AlbumLinkSync.parse(payload);
    return edge == null ? null : AlbumLinkSync.payload(edge);
  }

  @override
  Future<ApplyOutcome> apply(
    String? localProfileId,
    String key,
    JsonMap payload,
    int versionTs,
    String? expectedLocalHash,
  ) {
    final store = _storeFor(_profile(localProfileId));
    return store.syncEdit((rows) {
      final parts = AlbumLinkSync.keyParts(key);
      if (parts == null) return const Skipped(SkipReason.unsupported, null);
      final (provider, a, b) = parts;
      final existing = rows[key];
      final currentHash = hashOrNull(_projection(existing));
      final edge = AlbumLinkSync.parse(payload);
      if (edge == null || edge.provider != provider || edge.albumIdA != a || edge.albumIdB != b) {
        return Skipped(SkipReason.unsupported, currentHash);
      }
      if (existing != null && existing.toEdge() == null) {
        // Unknown state written by a newer client: never overwrite it.
        return Skipped(SkipReason.unsupported, currentHash);
      }
      if (currentHash != expectedLocalHash) {
        return Skipped(SkipReason.changedLocally, currentHash);
      }
      final written = RawAlbumLinkRow.of(edge);
      rows[key] = written;
      return Applied(hashOrNull(_projection(written)));
    });
  }

  @override
  Future<ApplyOutcome> delete(String? localProfileId, String key, String? expectedLocalHash) {
    final store = _storeFor(_profile(localProfileId));
    return store.syncEdit((rows) {
      if (AlbumLinkSync.keyParts(key) == null) return const Applied(null);
      final existing = rows[key];
      if (existing == null) return const Applied(null);
      return Skipped(SkipReason.policy, hashOrNull(_projection(existing)));
    });
  }

  static JsonMap? _projection(RawAlbumLinkRow? row) {
    final edge = row?.toEdge();
    return edge == null ? null : AlbumLinkSync.payload(edge);
  }
}

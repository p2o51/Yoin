import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/albumlink/album_link_store.dart';
import 'package:yoin/data/albumlink/album_link_sync.dart';
import 'package:yoin/data/albumlink/album_links.dart';
import 'package:yoin/data/model/media_id.dart';
import 'package:yoin/data/sync/adapters/album_link_sync_adapter.dart';
import 'package:yoin/data/sync/canonical_json.dart';
import 'package:yoin/data/sync/sync_contracts.dart';
import 'package:yoin/platform/storage/stores.dart';

void main() {
  late InMemoryStore kv;
  late AlbumLinkSyncAdapter adapter;

  setUp(() {
    kv = InMemoryStore();
    adapter = AlbumLinkSyncAdapter((profileId) => AlbumLinkStore.shared(kv, profileId));
  });

  test('should_roundTripLinkDismissUnlink_throughReadAllAndApply', () async {
    final store = AlbumLinkStore.shared(kv, 'p1');
    await store.link(MediaId.subsonic('b'), MediaId.subsonic('a'), nowMs: 100);
    await store.dismiss(MediaId.subsonic('c'), MediaId.subsonic('d'), nowMs: 200);

    final rows = await adapter.readAll('p1');
    expect(rows, hasLength(2));
    final byKey = {for (final r in rows) r.key: r};
    final linkKey = SyncFormat.compositeKey([MediaId.providerSubsonic, 'a', 'b']);
    expect(byKey[linkKey]?.projection['state'], 'linked');
    expect(byKey[linkKey]?.rowTs, 100);

    // Apply an unlink from a peer onto the same pair.
    final unlinkEdge = AlbumLinks.edge(MediaId.providerSubsonic, 'a', 'b', AlbumLinkState.removed, 300);
    final outcome = await adapter.apply(
      'p1',
      linkKey,
      AlbumLinkSync.payload(unlinkEdge),
      300,
      CanonicalJson.hash(byKey[linkKey]!.projection),
    );
    expect(outcome, isA<Applied>());
    final updated = await store.edges(provider: MediaId.providerSubsonic);
    expect(updated.firstWhere((e) => e.albumIdA == 'a').state, AlbumLinkState.removed);
  });

  test('should_skipChangedLocally_when_expectedHashDoesNotMatch', () async {
    final store = AlbumLinkStore.shared(kv, 'p1');
    await store.link(MediaId.subsonic('a'), MediaId.subsonic('b'), nowMs: 100);
    final edge = AlbumLinks.edge(MediaId.providerSubsonic, 'a', 'b', AlbumLinkState.removed, 200);
    final outcome = await adapter.apply('p1', AlbumLinkSync.key(edge), AlbumLinkSync.payload(edge), 200, 'wrong-hash');
    expect(outcome, isA<Skipped>());
    expect((outcome as Skipped).reason, SkipReason.changedLocally);
  });

  test('should_preserveUnknownFutureState_onReadAllAndApply', () async {
    final store = AlbumLinkStore.shared(kv, 'p1');
    final key = SyncFormat.compositeKey([MediaId.providerSubsonic, 'a', 'b']);
    await store.syncEdit((rows) {
      rows[key] = const RawAlbumLinkRow(
        provider: MediaId.providerSubsonic,
        albumIdA: 'a',
        albumIdB: 'b',
        stateWire: 'future_state',
        updatedAt: 500,
      );
    });
    expect(await adapter.readAll('p1'), isEmpty);

    final edge = AlbumLinks.edge(MediaId.providerSubsonic, 'a', 'b', AlbumLinkState.linked, 600);
    final outcome = await adapter.apply('p1', key, AlbumLinkSync.payload(edge), 600, null);
    expect(outcome, isA<Skipped>());
    expect((outcome as Skipped).reason, SkipReason.unsupported);
    expect((await store.rawRows())[key]?.stateWire, 'future_state');
  });

  test('should_declineDeleteWithPolicy_when_rowExists', () async {
    final store = AlbumLinkStore.shared(kv, 'p1');
    await store.link(MediaId.subsonic('a'), MediaId.subsonic('b'), nowMs: 100);
    final key = SyncFormat.compositeKey([MediaId.providerSubsonic, 'a', 'b']);
    final outcome = await adapter.delete('p1', key, null);
    expect(outcome, isA<Skipped>());
    expect((outcome as Skipped).reason, SkipReason.policy);
    expect(await store.edges(), hasLength(1));
  });
}

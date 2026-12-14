// Saved in's cache (lib/data/playlist/playlist_membership_index.dart), as
// Android PlaylistMembershipIndexTest pins it: one read per playlist version,
// unversioned playlists read on every open, a bounded scan, a failed read
// keeping the old answer, a write shown at once and read again next time.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/playlist/playlist_membership_index.dart';

Playlist pl(String id, {String? changed, int? songs = 3}) =>
    Playlist(id: MediaId.subsonic(id), name: id, songCount: songs, updatedAt: changed);

void main() {
  test('should_keyAnswersOnChangedAndSongCount_andReadUnversionedOnesEveryTime', () async {
    final index = PlaylistMembershipIndex();
    final reads = <String>[];
    Future<PlaylistContents?> read(Playlist p) async {
      reads.add(p.id.rawId);
      return const PlaylistContents({'t1'});
    }

    final list = [pl('a', changed: '2026-12-01T00:00:00Z'), pl('b')];
    await index.refresh('p', list, read: read, onAnswer: (_, _) {});
    await index.refresh('p', list, read: read, onAnswer: (_, _) {});
    expect(reads..sort(), ['a', 'b', 'b'], reason: 'a is trusted under its version; b has none');
    expect(index.peek('p', pl('a', changed: '2026-12-01T00:00:00Z'))!.fresh, isTrue);
    expect(index.peek('p', pl('a', changed: '2026-12-01T00:00:00Z', songs: 4))!.fresh, isFalse);
    expect(index.peek('p', pl('a', changed: '2026-12-02T00:00:00Z'))!.contents.trackIds, {'t1'});
    expect(index.peek('other-account', pl('a', changed: '2026-12-01T00:00:00Z')), isNull);
  });

  test('should_readAFewAtATime_andNoMoreThanTheBound', () async {
    final index = PlaylistMembershipIndex(maxConcurrent: 2, maxPlaylists: 5);
    var inFlight = 0;
    var peak = 0;
    final answered = <String>[];
    await index.refresh(
      'p',
      [for (var i = 1; i <= 7; i++) pl('p$i')],
      read: (p) async {
        inFlight++;
        if (inFlight > peak) peak = inFlight;
        await Future<void>.delayed(Duration.zero);
        inFlight--;
        return const PlaylistContents({});
      },
      onAnswer: (p, _) => answered.add(p.id.rawId),
    );
    expect(peak, 2);
    expect(answered..sort(), ['p1', 'p2', 'p3', 'p4', 'p5']);
  });

  test('should_keepTheOldAnswer_when_aReadFails', () async {
    final index = PlaylistMembershipIndex();
    await index.refresh('p', [pl('a')], read: (_) async => const PlaylistContents({'t1'}), onAnswer: (_, _) {});
    PlaylistContents? reported = const PlaylistContents({'x'});
    await index.refresh('p', [pl('a')], read: (_) => throw StateError('offline'), onAnswer: (_, c) => reported = c);
    expect(reported, isNull);
    expect(index.peek('p', pl('a'))!.contents.trackIds, {'t1'});
  });

  test('should_showAWriteAtOnce_andReadThePlaylistAgainNextTime', () async {
    final at = DateTime.utc(2026, 12, 6, 12);
    final index = PlaylistMembershipIndex(clock: () => at);
    final a = pl('a', changed: '2026-12-01T00:00:00Z');
    await index.refresh('p', [a], read: (_) async => const PlaylistContents({'t1', 't2'}), onAnswer: (_, _) {});
    expect(index.stale('p', [a]), isEmpty);
    index.recordWrite('p', a.id, added: ['t3'], removed: ['t1']);
    final cached = index.peek('p', a)!;
    expect(cached.contents.trackIds, {'t2', 't3'});
    expect(cached.fresh, isFalse);
    expect(cached.contents.latestAddedAt, at.toIso8601String());
    expect(index.stale('p', [a]), isNotEmpty);
    index.forget('p', a.id);
    expect(index.peek('p', a), isNull);
  });
}

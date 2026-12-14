// The writes the Saved in sheet makes when it closes
// (lib/data/playlist/playlist_edit_applier.dart), as Android
// PlaylistEditApplierTest pins them: one add and one remove per playlist,
// adds in batches, create then fill, each playlist on its own, a playlist
// made but not filled kept and named, Undo putting back what went through.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/playlist/playlist_edit_applier.dart';

import '../../support/playlist_picker_fakes.dart';

void main() {
  final road = fakePlaylist('road', 'Road');
  final night = fakePlaylist('night', 'Night');
  final broken = fakePlaylist('broken', 'Broken');

  test('should_sendOneAddPerPlaylist_andOneRemovePerPlaylist_when_applyingSeveralSongs', () async {
    final backend = FakePlaylistBackend(playlists: [road, night], songs: {'night': ['x', 't1', 't2', 't1']});
    final result = await PlaylistEditApplier(backend).apply(
      [PlaylistEditAdd(road.id, 'Road'), PlaylistEditRemove(night.id, 'Night')],
      [MediaId.subsonic('t1'), MediaId.subsonic('t2')],
      null,
    );
    expect(result.failed, isEmpty);
    expect(backend.calls, ['add:road:t1,t2', 'remove:night:t1,t2']);
    expect(backend.songs[night.id], ['x']);
  });

  test('should_splitAddsIntoBatches_when_morePlaylistSongsThanTheServiceTakesAtOnce', () async {
    final backend = FakePlaylistBackend(playlists: [road]);
    final tracks = [for (var i = 0; i < 250; i++) MediaId.subsonic('t$i')];
    await PlaylistEditApplier(backend).apply([PlaylistEditAdd(road.id, 'Road')], tracks, null);
    expect([for (final c in backend.calls) c.split(':').last.split(',').length], [100, 100, 50]);
    expect(backend.songs[road.id], [for (final t in tracks) t.rawId]);
  });

  test('should_createThenFill_andReportEachPlaylistOnItsOwn', () async {
    final backend = FakePlaylistBackend(playlists: [road, night, broken])..failing.addAll({'Broken', 'Night'});
    final song = fakeTrack('t1');
    final result = await PlaylistEditApplier(backend).apply(
      [
        const PlaylistEditCreate('Fresh'),
        PlaylistEditAdd(road.id, 'Road'),
        PlaylistEditAdd(broken.id, 'Broken'),
        PlaylistEditRemove(night.id, 'Night'),
        const PlaylistEditLike(true, 'Favorites'),
      ],
      [song.id],
      song,
    );
    expect([for (final a in result.applied) a.edit.name], ['Fresh', 'Road', 'Favorites']);
    expect([for (final f in result.failed) f.edit.name], ['Broken', 'Night']);
    final created = result.applied.first.createdId!;
    expect(backend.songs[created], ['t1']);
    expect(
      backend.calls.indexOf('create:Fresh'),
      lessThan(backend.calls.indexOf('add:${created.rawId}:t1')),
      reason: 'made, then filled',
    );
    expect(backend.liked, isTrue);
  });

  test('should_keepAPlaylistThatCouldNotBeFilled_andNameIt', () async {
    final backend = FakePlaylistBackend()..failFill = true;
    final result = await PlaylistEditApplier(
      backend,
    ).apply([const PlaylistEditCreate('Fresh')], [MediaId.subsonic('t1')], null);
    final failed = result.failed.single;
    expect(failed.createdId, MediaId.subsonic('new-1'));
    expect(backend.songs.containsKey(MediaId.subsonic('new-1')), isTrue);
  });

  test('should_putBackWhatWentThrough_when_undone', () async {
    final backend = FakePlaylistBackend(playlists: [road, night], songs: {'road': [], 'night': ['t9']});
    final song = fakeTrack('t9');
    final applier = PlaylistEditApplier(backend);
    final result = await applier.apply(
      [
        const PlaylistEditCreate('Fresh'),
        PlaylistEditAdd(road.id, 'Road'),
        PlaylistEditRemove(night.id, 'Night'),
        const PlaylistEditLike(true, 'Favorites'),
      ],
      [song.id],
      song,
    );
    backend.calls.clear();
    final notUndone = await applier.undo(result, [song.id], song);
    expect(notUndone, isEmpty);
    expect(backend.calls, ['like:false', 'add:night:t9', 'remove:road:t9', 'delete:new-1'], reason: 'newest first');
    expect(backend.songs[road.id], isEmpty);
    expect(backend.songs[night.id], ['t9']);
    expect(backend.liked, isFalse);
  });

  test('should_nameTheEditsThatCouldNotBeUndone', () async {
    final backend = FakePlaylistBackend(playlists: [road]);
    final applier = PlaylistEditApplier(backend);
    final result = await applier.apply([PlaylistEditAdd(road.id, 'Road')], [MediaId.subsonic('t1')], null);
    backend.failing.add('Road');
    expect(await applier.undo(result, [MediaId.subsonic('t1')], null), [PlaylistEditAdd(road.id, 'Road')]);
  });
}

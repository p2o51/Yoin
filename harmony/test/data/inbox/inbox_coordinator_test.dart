import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/inbox_coordinator.dart';
import 'package:yoin/data/inbox/inbox_matcher.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_playlist_matcher.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/source/music_source.dart';

import '../../support/inbox_fakes.dart';

void main() {
  late InboxRepository repo;
  late InboxFakeSource home;
  late InboxFakeSource other;
  late FakeInboxAccounts accounts;
  late InboxCoordinator coordinator;
  final writes = <(String, InboxKind, MediaId)>[];
  Object? writeFailure;

  setUp(() {
    writes.clear();
    writeFailure = null;
    var seq = 0;
    repo = InboxRepository(MemoryInboxBookStorage(), newId: () => 'e${seq++}', debug: false);
    home = InboxFakeSource(
      results: SearchResults(
        tracks: [song('h1', 'Blinding Lights', 'The Weeknd', album: 'After Hours', durationSec: 200)],
      ),
    );
    other = InboxFakeSource(results: const SearchResults());
    accounts = FakeInboxAccounts({'home': home, 'other': other}, active: 'home');
    coordinator = InboxCoordinator(
      repository: repo,
      accounts: accounts,
      writer: (profileId, kind, id) async {
        if (writeFailure != null) throw writeFailure!;
        writes.add((profileId, kind, id));
      },
    );
  });

  const lights = InboxDraft(
    kind: InboxKind.song,
    title: 'Blinding Lights',
    artist: 'The Weeknd',
    durationSec: 200,
    origin: InboxOrigin.shared,
  );

  test('should_findTheEntryInEveryAccount_when_added', () async {
    final result = await coordinator.add(lights);
    await coordinator.idle();
    final matches = repo.matches(result.entryId);
    expect(matches['home']!.found, isTrue);
    expect(matches['home']!.mediaId, 'h1');
    expect(matches['home']!.detail, 'After Hours');
    expect(matches['other']!.found, isFalse);
    expect(repo.entry(result.entryId)!.artworkUrl, 'https://covers.test/h1');
    expect(coordinator.searching.value, isEmpty);
  });

  test('should_sayNotFound_when_anAccountCantBeReached_andSearchAgainOnATap', () async {
    other.failSearch = StateError('offline');
    final result = await coordinator.add(lights);
    await coordinator.idle();
    expect(repo.matches(result.entryId)['other']!.found, isFalse);
    other
      ..failSearch = null
      ..results = SearchResults(tracks: [song('o1', 'Blinding Lights', 'The Weeknd', durationSec: 201)]);
    coordinator.research(result.entryId, 'other');
    await coordinator.idle();
    expect(repo.matches(result.entryId)['other']!.mediaId, 'o1');
  });

  test('should_leaveTheListAndMarkInLibrary_when_addedToTheAccountInUse', () async {
    final result = await coordinator.add(lights);
    await coordinator.idle();
    await coordinator.addToLibrary(result.entryId);
    expect(writes.single.$3, MediaId.subsonic('h1'));
    expect(repo.items, isEmpty);
    expect(repo.matches(result.entryId)['home']!.inLibrary, isTrue);
  });

  test('should_comeBackToTheList_when_theLibraryWriteFails', () async {
    final result = await coordinator.add(lights);
    await coordinator.idle();
    writeFailure = StateError('denied');
    await expectLater(coordinator.addToLibrary(result.entryId), throwsStateError);
    expect(repo.items.single.entry.id, result.entryId);
    expect(coordinator.adding.value, isEmpty);
  });

  test('should_stayListed_when_addedToAnotherAccount', () async {
    other.results = SearchResults(tracks: [song('o1', 'Blinding Lights', 'The Weeknd', durationSec: 200)]);
    final result = await coordinator.add(lights);
    await coordinator.idle();
    await coordinator.addToLibrary(result.entryId, profileId: 'other');
    expect(repo.items, hasLength(1));
    expect(repo.matches(result.entryId)['other']!.inLibrary, isTrue);
  });

  test('should_notSearch_when_theEntryIsAPlaylistOrAPendingLink', () async {
    final kept = await repo.keepLink('https://open.spotify.com/track/abc', InboxKind.song, 'Spotify');
    coordinator.matchMissing(kept.entry.id);
    await coordinator.idle();
    expect(home.searches, isEmpty);
  });

  test('should_routeTheLibraryAdd_byWhatTheServiceCanDo', () {
    expect(inboxLibraryRoute(InboxKind.song, {Capability.favorites}), InboxLibraryRoute.favorite);
    expect(inboxLibraryRoute(InboxKind.song, {Capability.libraryAdd}), InboxLibraryRoute.addToLibrary);
    expect(inboxLibraryRoute(InboxKind.album, {Capability.libraryAdd}), InboxLibraryRoute.addAlbumTracks);
    expect(inboxLibraryRoute(InboxKind.playlist, {Capability.favorites}), InboxLibraryRoute.unsupported);
  });

  test('should_matchAKeptPlaylistSongBySong_inEachAccount', () async {
    final kept = await repo.keepTextPlaylist('Mix', 'The Weeknd', const [
      InboxPlaylistTrack(title: 'Blinding Lights', artists: ['The Weeknd'], durationSec: 200),
      InboxPlaylistTrack(title: 'Nothing Like It', artists: ['Nobody']),
    ]);
    final matcher = InboxPlaylistMatcher(repository: repo, accounts: accounts);
    matcher.enqueue(kept.entry.id);
    await matcher.idle();
    final home = repo.playlistMatch(kept.entry.id, 'home')!;
    expect(home.checkedCount, 2);
    expect(home.completed, isTrue);
    expect(home.foundCount, 1);
    expect(home.byPosition[0]!.toTrack()!.id, MediaId.subsonic('h1'));
    expect(home.byPosition[1]!.isUnmatched, isTrue);
    expect(repo.playlistMatch(kept.entry.id, 'other')!.foundCount, 0);
    expect(matcher.pending.value, isEmpty);
  });
}

import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';

void main() {
  late int now;
  late int seq;
  late MemoryInboxBookStorage storage;
  late InboxRepository repo;

  InboxRepository build({InboxReleaseMode mode = InboxReleaseMode.cap10}) =>
      InboxRepository(storage, clock: () => now += 1000, newId: () => 'e${seq++}', releaseMode: mode, debug: false);

  setUp(() {
    now = 1_700_000_000_000;
    seq = 0;
    storage = MemoryInboxBookStorage();
    repo = build();
  });

  InboxDraft draft(String title, {String artist = 'A', InboxKind kind = InboxKind.song}) =>
      InboxDraft(kind: kind, title: title, artist: artist, origin: InboxOrigin.searched);

  test('should_keepNewestFirst_andRollTheOldestOffQuietly_when_theFreeInboxPassesTen', () async {
    for (var i = 0; i < 12; i++) {
      await repo.add(draft('Song $i'));
    }
    final titles = repo.items.map((i) => i.entry.title).toList();
    expect(titles, hasLength(10));
    expect(titles.first, 'Song 11');
    expect(titles.last, 'Song 2');
    expect(repo.entry('e0')!.state, InboxState.evicted);
  });

  test('should_bringTheSameEntryToTheTop_when_theSameSongIsAddedAgainWithOtherCaseAndWidth', () async {
    await repo.add(draft('Blinding Lights', artist: 'The Weeknd'));
    await repo.add(draft('Other'));
    final again = await repo.add(draft('ＢＬＩＮＤＩＮＧ  lights', artist: 'the weeknd'));
    expect(again.created, isFalse);
    expect(again.wasListed, isTrue);
    expect(repo.items, hasLength(2));
    expect(repo.items.first.entry.id, again.entryId);
  });

  test('should_removeTheNewEntryAndBringBackWhatItPushedOff_when_anAddIsUndone', () async {
    for (var i = 0; i < 10; i++) {
      await repo.add(draft('Song $i'));
    }
    final result = await repo.add(draft('Eleventh'));
    expect(result.evictedIds, ['e0']);
    await repo.undo(result);
    expect(repo.items.map((i) => i.entry.title), isNot(contains('Eleventh')));
    expect(repo.items, hasLength(10));
    expect(repo.entry('e0')!.listed, isTrue);
  });

  test('should_discardOnTheFreeInbox_andKeepUnderArchived_when_unlimited', () async {
    final added = await repo.add(draft('Gone'));
    final archived = await repo.archive(added.entryId);
    expect(archived!.kept, isFalse);
    expect(repo.entry(added.entryId)!.state, InboxState.discarded);
    expect(repo.archived, isEmpty);
    await repo.undoArchive(archived);
    expect(repo.items.single.entry.id, added.entryId);

    storage = MemoryInboxBookStorage();
    final unlimited = build(mode: InboxReleaseMode.unlimited);
    final kept = await unlimited.add(draft('Kept', artist: 'Björk'));
    final result = await unlimited.archive(kept.entryId);
    expect(result!.kept, isTrue);
    expect(unlimited.archived.single.title, 'Kept');
    expect(unlimited.searchArchived('bjork'), hasLength(1));
    await unlimited.unarchive(kept.entryId);
    expect(unlimited.items.single.entry.title, 'Kept');
  });

  test('should_keepALinkFirstThenFillIt_andMergeIntoTheSameSong_when_itWasSearchedBefore', () async {
    final searched = await repo.add(draft('晴天', artist: '周杰伦'));
    await repo.add(draft('Later'));
    final kept = await repo.keepLink('https://music.163.com/song?id=186016', InboxKind.song, 'NetEaseMusic');
    expect(kept.entry.pending, isTrue);
    expect(repo.items.first.entry.id, kept.entry.id);
    final filled = await repo.fillLink(
      kept.entry.id,
      const InboxDraft(kind: InboxKind.song, title: '晴天', artist: '周杰伦', origin: InboxOrigin.shared),
    );
    expect(filled!.merged, isTrue);
    expect(filled.entryId, searched.entryId);
    expect(repo.items, hasLength(2));
    expect(repo.items.first.entry.id, searched.entryId);
    expect(repo.items.first.entry.linkUrl, 'https://music.163.com/song?id=186016');
    expect(repo.items.first.entry.origin, InboxOrigin.shared);
  });

  test('should_keepATextListAsItsOwnPlaylist_evenWhenAnotherHasTheSameName', () async {
    final tracks = [
      const InboxPlaylistTrack(title: '晴天', artists: ['周杰伦']),
      const InboxPlaylistTrack(title: '红豆', artists: ['王菲']),
    ];
    final a = await repo.keepTextPlaylist('Mix', '周杰伦、王菲', tracks);
    final b = await repo.keepTextPlaylist('Mix', '周杰伦、王菲', tracks);
    expect(a.entry.id, isNot(b.entry.id));
    expect(repo.playlist(a.entry.id)!.tracks, tracks);
    expect(repo.entry(a.entry.id)!.keepsSongs, isTrue);
    expect(repo.entry(a.entry.id)!.origin, InboxOrigin.text);
  });

  test('should_dropMatchesAndKeepItsOwnKey_when_renamedToANameAnotherEntryHas', () async {
    final first = await repo.add(draft('Taken', artist: 'X'));
    final second = await repo.add(draft('track01', artist: ''));
    await repo.saveMatch(second.entryId, 'p1', const InboxMatch.notFound('subsonic'));
    expect(await repo.rename(second.entryId, 'Taken', 'X'), isTrue);
    expect(repo.matches(second.entryId), isEmpty);
    expect(repo.entry(second.entryId)!.dedupeKey, isNot(repo.entry(first.entryId)!.dedupeKey));
    expect(repo.items, hasLength(2));
  });

  test('should_restoreTheWholeBook_when_readAgainFromStorage', () async {
    final added = await repo.add(draft('Persisted'));
    await repo.saveMatch(
      added.entryId,
      'p1',
      const InboxMatch.found(provider: 'subsonic', mediaId: 's1', title: 'Persisted', inLibrary: true),
    );
    await repo.keepWithOriginal(
      draft('With audio'),
      (id, at) => InboxOriginal(
        entryId: id,
        type: InboxOriginalType.navidromeShare,
        pageUrl: 'https://n.example.org/share/AbCd1234',
        tracks: const [InboxOriginalTrack(title: 'With audio', source: 'tok')],
        readAt: at,
      ),
    );
    await repo.markArchiveNoteSeen();
    await repo.flush();
    expect(jsonDecode(storage.text!), isA<Map<String, dynamic>>());
    final again = InboxRepository(storage, debug: false);
    await again.ready();
    expect(again.items.map((i) => i.entry.title), ['With audio', 'Persisted']);
    expect(again.matches(added.entryId)['p1']!.inLibrary, isTrue);
    final original = again.listedOriginals.values.single;
    expect(original.streamOf(0), 'https://n.example.org/share/s/tok');
    expect(again.archiveNoteSeen, isTrue);
  });

  test('should_leaveTheListAndComeBack_when_aLibraryWriteFails', () async {
    final added = await repo.add(draft('Song'));
    await repo.markInLibrary(added.entryId);
    expect(repo.items, isEmpty);
    await repo.restore(added.entryId);
    expect(repo.items.single.entry.id, added.entryId);
  });

  test('should_dropMatchesOfRemovedAccounts_when_pruned', () async {
    final added = await repo.add(draft('Song'));
    await repo.saveMatch(added.entryId, 'gone', const InboxMatch.notFound('subsonic'));
    await repo.saveMatch(added.entryId, 'kept', const InboxMatch.notFound('subsonic'));
    await repo.forgetProfilesExcept(['kept']);
    expect(repo.matches(added.entryId).keys, ['kept']);
  });

  test('should_foldWidthAccentsAndSpaces_when_dedupingAndSearching', () {
    expect(InboxDedupe.key(InboxKind.song, 'Café  del Mar', 'ＡＢＣ'), 'song|cafe del mar|abc');
    expect(InboxDedupe.matches('cafe mar', ['Café del Mar', null]), isTrue);
    expect(InboxDedupe.matches('   ', ['x']), isFalse);
  });

  test('should_findEntriesFoundOnThisDayInEarlierYears', () async {
    final day = DateTime(2025, 3, 14, 12).millisecondsSinceEpoch;
    final r = InboxRepository(storage, clock: () => day, debug: false);
    await r.add(draft('Then'));
    final finds = r.findsOn(DateTime(2027, 3, 14));
    expect(finds.single.yearsAgo, 2);
    expect(r.findsOn(DateTime(2027, 3, 15)), isEmpty);
  });
}

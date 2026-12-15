// HarmonyOS's rows as 回响's inputs (lib/data/echoes/echoes_inputs.dart) and
// the release dates kept per account (echoes_release_dates.dart).
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/echoes/echoes.dart';
import 'package:yoin/data/echoes/echoes_inputs.dart';
import 'package:yoin/data/echoes/echoes_release_dates.dart';
import 'package:yoin/data/memory/memory_ledger.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/platform/storage/stores.dart';

int _ms(int y, int m, int d, [int h = 12]) => DateTime(y, m, d, h).millisecondsSinceEpoch;

MemoryLedgerAlbum _album(String id, {String profile = 'p1'}) => MemoryLedgerAlbum(
  albumId: MediaId.subsonic(id),
  name: 'Album $id',
  artist: 'Artist $id',
  cover: CoverSourceRelative('c-$id'),
  profileId: profile,
);

Album _libraryAlbum(String id, String? date, {String name = 'Name'}) => Album(
  id: MediaId.subsonic(id),
  name: name,
  artist: 'Artist',
  coverArt: CoverSourceRelative('c-$id'),
  releaseDate: date,
);

void main() {
  const today = EchoDate(2026, 11, 13);

  group('ledger entries', () {
    test('should_mapEveryWritingKind_andLeaveTitlesOut_when_read', () {
      final at = _ms(2025, 11, 13);
      MemoryLedgerEntry entry(MemoryLedgerKind kind) =>
          MemoryLedgerEntry(id: kind.name, kind: kind, at: at, album: _album('a'), profileId: 'p1');
      expect(echoWritingOf(entry(MemoryLedgerKind.review))!.kind, EchoWritingKind.review);
      expect(echoWritingOf(entry(MemoryLedgerKind.songNote))!.kind, EchoWritingKind.songNote);
      expect(echoWritingOf(entry(MemoryLedgerKind.albumRating))!.kind, EchoWritingKind.albumRating);
      expect(echoWritingOf(entry(MemoryLedgerKind.trackRating))!.kind, EchoWritingKind.trackRating);
      expect(echoWritingOf(entry(MemoryLedgerKind.title)), isNull, reason: 'a title is a name, not writing');
    });

    test('should_carryTheAccountsKeys_andTheLocalDate_when_mapped', () {
      final w = echoWritingOf(
        MemoryLedgerEntry(
          id: 'song-note:1',
          kind: MemoryLedgerKind.songNote,
          at: _ms(2025, 11, 13, 23),
          album: _album('a'),
          text: 'words',
          trackTitle: 'Song',
          songId: MediaId.subsonic('s1'),
          positionMs: 1000,
          score: null,
          profileId: 'p1',
        ),
      )!;
      expect(w.date, const EchoDate(2025, 11, 13));
      expect(w.albumKey, 'p1|subsonic|a');
      expect(w.songKey, 'p1|subsonic|s1');
      expect(w.coverKey, 'c-a');
      expect(w.albumName, 'Album a');
      expect(w.artist, 'Artist a');
      expect(w.trackTitle, 'Song');
      expect(w.text, 'words');
      expect(w.positionMs, 1000);
    });

    test('should_keepOnlyThisMonthDayInPastYears_withAlbumNotes_when_filtered', () {
      final entries = [
        MemoryLedgerEntry(id: 'a', kind: MemoryLedgerKind.review, at: _ms(2024, 11, 13), album: _album('a'), text: 'x'),
        MemoryLedgerEntry(id: 'b', kind: MemoryLedgerKind.review, at: _ms(2024, 11, 12), album: _album('b'), text: 'y'),
        MemoryLedgerEntry(id: 'c', kind: MemoryLedgerKind.review, at: _ms(2026, 11, 13), album: _album('c'), text: 'z'),
      ];
      final note = AlbumNote(
        id: 'n1',
        albumId: MediaId.subsonic('al'),
        content: '夜里开车听。',
        createdAt: _ms(2023, 11, 13),
        updatedAt: _ms(2023, 11, 13),
        albumName: 'Blonde',
        artist: 'Frank Ocean',
      );
      final blank = AlbumNote(
        id: 'n2',
        albumId: MediaId.subsonic('al'),
        content: '  ',
        createdAt: _ms(2023, 11, 13),
        updatedAt: _ms(2023, 11, 13),
      );
      final writings = echoWritingsOn(today, entries: entries, albumNotes: [('p2', note), ('p2', blank)]);
      expect(writings.map((w) => w.id), ['a', 'album-note:n1']);
      final albumNote = writings.last;
      expect(albumNote.kind, EchoWritingKind.albumNote);
      expect(albumNote.albumKey, 'p2|subsonic|al');
      expect(albumNote.albumName, 'Blonde');
      expect(albumNote.text, '夜里开车听。');
    });
  });

  group('album keys', () {
    test('should_readTheThreeParts_when_parsed', () {
      final ref = EchoAlbumRef.parse('p1|subsonic|al|with|bars')!;
      expect(ref.profileId, 'p1');
      expect(ref.provider, 'subsonic');
      expect(ref.rawId, 'al|with|bars');
      expect(ref.mediaId, MediaId.subsonic('al|with|bars'));
    });

    test('should_refuse_when_notAKey', () {
      for (final key in [null, '', 'p1', 'p1|subsonic', '|subsonic|a', 'p1||a', 'p1|subsonic|']) {
        expect(EchoAlbumRef.parse(key), isNull, reason: '$key');
      }
    });
  });

  group('release dates', () {
    test('should_keepDayPreciseDatesOnly_eachAlbumOnce_when_rowsMade', () {
      final rows = EchoesReleaseDates.rowsOf([
        _libraryAlbum('1', '2016-11-13'),
        _libraryAlbum('2', '2016-11'),
        _libraryAlbum('3', '2016'),
        _libraryAlbum('4', null),
        _libraryAlbum('1', '2017-01-01'),
        _libraryAlbum('5', '2020-02-29T00:00:00Z'),
      ]);
      expect(rows.map((r) => r.albumId), ['1', '5']);
      expect(rows.first.coverKey, 'c-1');
      expect((rows.last.year, rows.last.month, rows.last.day), (2020, 2, 29));
    });

    test('should_readBackEachAccountsReleases_inTheOrderGiven_when_recorded', () async {
      final store = InMemoryStore();
      final dates = EchoesReleaseDates(store);
      await dates.record('p1', MediaId.providerSubsonic, [_libraryAlbum('a', '2016-11-13', name: 'Ten')], nowMs: 5);
      await dates.record('p2', MediaId.providerSubsonic, [
        _libraryAlbum('b', '2021-11-13', name: 'Five'),
        _libraryAlbum('c', '2021-06-01', name: 'June'),
      ], nowMs: 6);
      final kept = await dates.read('p1');
      expect(kept!.updatedAt, 5);
      expect(kept.provider, MediaId.providerSubsonic);

      final onToday = await dates.releases(['p2', 'p1'], monthDays: {1113});
      expect(onToday.map((r) => r.albumKey), ['p2|subsonic|b', 'p1|subsonic|a']);
      expect(onToday.first.released, const EchoDate(2021, 11, 13));
      expect((await dates.releases(['p1', 'p2'])).length, 3);
      expect(await dates.releases(['gone']), isEmpty);

      // A Feb 29 release echoes on a common year's Feb 28: the month-days come from queryDays.
      final days = {for (final d in YoinEchoes.queryDays(const EchoDate(2027, 2, 28))) d.month * 100 + d.day};
      expect(days, {228, 229});

      await dates.forget('p1');
      expect(await dates.read('p1'), isNull);
    });

    test('should_readNothing_when_theRowIsUnreadable', () async {
      final store = InMemoryStore();
      store.values[EchoesReleaseDates.keyFor('p1')] = 'not json';
      expect(await EchoesReleaseDates(store).read('p1'), isNull);
      store.values[EchoesReleaseDates.keyFor('p1')] = jsonEncode({
        'p': 'subsonic',
        'u': 1,
        'r': [
          {'i': 'x'},
          'junk',
        ],
      });
      expect((await EchoesReleaseDates(store).read('p1'))!.rows, isEmpty);
    });
  });
}

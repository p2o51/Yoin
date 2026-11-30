// The Dart explicit / clean twins (lib/data/release/explicit_twins.dart) against the shared golden vectors,
// which :shared Kotlin writes through ExplicitTwins (ReleaseTwinsGoldenTest, androidHostTest) and replays on
// the JVM and the iOS simulator. A failure here means the port drifted from Android; regenerate the file only
// from the Kotlin side. The pair and collapse vectors also run through the artist page's own path (an Album
// made into an AlbumCopy by albumToCopy, explicitTwinsKept), and the page's row drops Apple Music's
// " - Single" (owner 2026-11-27, SZA on Apple Music).
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/albumlink/album_link_store.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/release/album_duplicates.dart';
import 'package:yoin/data/release/explicit_twins.dart';
import 'package:yoin/data/release/release_marks.dart';
import 'package:yoin/detail/artist_detail_view_model.dart';

const _goldenPath = '../shared/src/commonTest/resources/golden/release-twins.json';

typedef _Json = Map<String, dynamic>;

const _ratings = {'Explicit': ContentRating.explicit, 'Clean': ContentRating.clean};
const _types = {
  'Album': ReleaseType.album,
  'EP': ReleaseType.ep,
  'Single': ReleaseType.single,
  'Compilation': ReleaseType.compilation,
};

AlbumCopy _copy(_Json c) => AlbumCopy(
  name: c['name'] as String,
  artist: c['artist'] as String?,
  releaseDate: c['releaseDate'] as String?,
  trackCount: c['trackCount'] as int?,
  durationSec: c['durationSec'] as int?,
  rating: c['rating'] == null ? null : _ratings[c['rating']]!,
  kind: c['kind'] == null ? null : _types[c['kind']]!,
);

/// A golden copy as the Album a mapping makes (the date as given, the year from it).
Album _album(String id, _Json c) {
  final date = c['releaseDate'] as String?;
  return Album(
    id: MediaId(MediaId.providerAppleMusic, id),
    name: c['name'] as String,
    artist: c['artist'] as String?,
    songCount: c['trackCount'] as int?,
    durationSec: c['durationSec'] as int?,
    year: date == null ? null : int.tryParse(date.substring(0, 4)),
    releaseType: c['kind'] == null ? null : _types[c['kind']]!,
    releaseDate: date,
    contentRating: c['rating'] == null ? null : _ratings[c['rating']]!,
  );
}

void main() {
  final golden = jsonDecode(File(_goldenPath).readAsStringSync()) as _Json;
  List<_Json> vectors(String section) => (golden[section] as List).cast<_Json>();

  test('should_coverEverySection', () {
    for (final s in ['twinName', 'twinDates', 'areTwins', 'collapse']) {
      expect(vectors(s), isNotEmpty, reason: s);
    }
  });

  test('should_nameEditionsAsKotlinDoes', () {
    for (final v in vectors('twinName')) {
      expect(ExplicitTwins.twinName(v['name'] as String), v['twinName'], reason: '$v');
    }
  });

  test('should_matchDatesAsKotlinDoes', () {
    for (final v in vectors('twinDates')) {
      expect(ExplicitTwins.twinDates(v['a'] as String?, v['b'] as String?), v['match'], reason: '$v');
    }
  });

  test('should_pairTwinsAsKotlinDoes_when_copiesComeFromTheFileOrFromAlbums', () {
    for (final v in vectors('areTwins')) {
      final a = v['a'] as _Json, b = v['b'] as _Json;
      expect(ExplicitTwins.areTwins(_copy(a), _copy(b)), v['twins'], reason: '$v');
      expect(
        ExplicitTwins.areTwins(albumToCopy(_album('a', a)), albumToCopy(_album('b', b))),
        v['twins'],
        reason: '$v',
      );
    }
  });

  test('should_keepWhatKotlinKeeps_when_collapsedOrListedOnTheArtistPage', () {
    for (final (i, v) in vectors('collapse').indexed) {
      final releases = (v['releases'] as List).cast<_Json>();
      final preferClean = v['preferClean'] as bool;
      final expected = (v['kept'] as List).cast<int>();
      final candidates = [
        for (final r in releases)
          TwinCandidate(copy: _copy(r['copy'] as _Json), plays: r['plays'] as int, rated: r['rated'] as bool),
      ];
      expect(ExplicitTwins.collapse(candidates, preferClean: preferClean), expected, reason: 'collapse[$i]');
      final albums = [for (final (n, r) in releases.indexed) _album('al-$n', r['copy'] as _Json)];
      final engagement = {
        for (final (n, r) in releases.indexed) albums[n].id: (plays: r['plays'] as int, rated: r['rated'] as bool),
      };
      expect(
        explicitTwinsKept(albums, engagement: engagement, preferClean: preferClean),
        expected,
        reason: 'explicitTwinsKept[$i]',
      );
    }
  });

  group('the SZA page', () {
    Album am(String id, String name, ContentRating? rating, String date, int tracks, ReleaseType kind) => Album(
      id: MediaId(MediaId.providerAppleMusic, id),
      name: name,
      artist: 'SZA',
      songCount: tracks,
      year: int.parse(date.substring(0, 4)),
      releaseType: kind,
      releaseDate: date,
      contentRating: rating,
    );
    // SZA's Apple Music releases (US catalogue, 2026-11-30), in the order the owner's page listed them.
    final releases = newestReleasesFirst([
      am('girl-e', 'girl, get up. - Single', ContentRating.explicit, '2025-12-30', 1, ReleaseType.single),
      am('pt', 'PT Cruiser - Single', ContentRating.explicit, '2025-10-15', 1, ReleaseType.single),
      am('lana-c42', 'SOS Deluxe: LANA', ContentRating.clean, '2025-02-08', 42, ReleaseType.album),
      am('girl-c', 'girl, get up. - Single', ContentRating.clean, '2025-12-29', 1, ReleaseType.single),
      am('lana-e38', 'SOS Deluxe: LANA', ContentRating.explicit, '2024-12-20', 38, ReleaseType.album),
      am('lana-e42', 'SOS Deluxe: LANA', ContentRating.explicit, '2024-12-20', 42, ReleaseType.album),
      am('saturn', 'Saturn - Single', null, '2024-02-22', 5, ReleaseType.single),
      am('sos-e', 'SOS', ContentRating.explicit, '2022-12-09', 23, ReleaseType.album),
      am('sos-c', 'SOS', ContentRating.clean, '2022-12-09', 23, ReleaseType.album),
      am('ctrl-e', 'Ctrl', ContentRating.explicit, '2017-06-09', 14, ReleaseType.album),
      am('ctrl-c', 'Ctrl', ContentRating.clean, '2017-06-09', 14, ReleaseType.album),
    ]);

    test('should_listEachPairOnceAndDropTheSingleSuffix', () {
      final shown = [for (final i in explicitTwinsKept(releases)) releases[i]];
      // "girl, get up." a day apart pairs; the 42-track LANA pair is one row (the explicit one, under its own
      // 2024 beside the 38-track edition: tablet 11-30), and the years never go back up.
      expect(shown.map((a) => a.id.rawId), ['girl-e', 'pt', 'lana-e38', 'lana-e42', 'saturn', 'sos-e', 'ctrl-e']);
      expect(shown.map((a) => a.year), [2025, 2025, 2024, 2024, 2024, 2022, 2017]);
      expect(shown.map((a) => a.isExplicit), [true, true, true, true, false, true, true]);
      // The row's title (artist_detail_screen _ReleaseRow).
      expect(ReleaseMarks.nameWithoutKindSuffix(shown[0].name, shown[0].releaseType), 'girl, get up.');
    });

    test('should_keepTheCleanSingle_when_theUserPlayedIt', () {
      final plays = [
        TrackPlays(
          trackId: MediaId(MediaId.providerAppleMusic, 't1'),
          playCount: 2,
          lastPlayedAt: 1,
          albumId: MediaId(MediaId.providerAppleMusic, 'girl-c'),
        ),
        TrackPlays(trackId: MediaId(MediaId.providerAppleMusic, 't2'), playCount: 5, lastPlayedAt: 1),
      ];
      final engagement = albumEngagement(plays, (_) => false);
      expect(engagement, {MediaId(MediaId.providerAppleMusic, 'girl-c'): (plays: 2, rated: false)});
      final shown = [for (final i in explicitTwinsKept(releases, engagement: engagement)) releases[i]];
      expect(shown.map((a) => a.id.rawId).take(4), ['girl-c', 'pt', 'lana-e38', 'lana-e42']);
    });
  });
}

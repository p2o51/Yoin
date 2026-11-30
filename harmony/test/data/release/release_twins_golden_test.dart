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
    for (final s in ['twinName', 'areTwins', 'collapse']) {
      expect(vectors(s), isNotEmpty, reason: s);
    }
  });

  test('should_nameEditionsAsKotlinDoes', () {
    for (final v in vectors('twinName')) {
      expect(ExplicitTwins.twinName(v['name'] as String), v['twinName'], reason: '$v');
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
    Album am(String id, String name, ContentRating rating, String date, int tracks, ReleaseType kind) => Album(
      id: MediaId(MediaId.providerAppleMusic, id),
      name: name,
      artist: 'SZA',
      songCount: tracks,
      year: int.parse(date.substring(0, 4)),
      releaseType: kind,
      releaseDate: date,
      contentRating: rating,
    );
    final releases = [
      am('lana-e', 'SOS Deluxe: LANA', ContentRating.explicit, '2024-12-20', 15, ReleaseType.album),
      am('lana-c', 'SOS Deluxe: LANA', ContentRating.clean, '2024-12-20', 15, ReleaseType.album),
      am('girl-e', 'girl, get up. - Single', ContentRating.explicit, '2024-10-11', 1, ReleaseType.single),
      am('girl-c', 'girl, get up. - Single', ContentRating.clean, '2024-10-11', 1, ReleaseType.single),
      am('sos', 'SOS', ContentRating.explicit, '2022-12-09', 23, ReleaseType.album),
    ];

    test('should_listEachPairOnceAndDropTheSingleSuffix', () {
      final shown = [for (final i in explicitTwinsKept(releases)) releases[i]];
      expect(shown.map((a) => a.id.rawId), ['lana-e', 'girl-e', 'sos']);
      expect(shown.map((a) => a.isExplicit), [true, true, true]);
      // The row's title (artist_detail_screen _ReleaseRow).
      expect(shown.map((a) => ReleaseMarks.nameWithoutKindSuffix(a.name, a.releaseType)), [
        'SOS Deluxe: LANA',
        'girl, get up.',
        'SOS',
      ]);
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
      expect(shown.map((a) => a.id.rawId), ['lana-e', 'girl-c', 'sos']);
    });
  });
}

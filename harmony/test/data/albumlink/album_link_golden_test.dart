// Replays every vector of shared/src/commonTest/resources/golden/album-link.json against the Dart port
// (lib/data/albumlink/album_links.dart, album_link_sync.dart, lib/data/release/album_duplicates.dart).
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/albumlink/album_link_sync.dart';
import 'package:yoin/data/albumlink/album_links.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/release/album_duplicates.dart';
import 'package:yoin/data/sync/sync_contracts.dart';

const _goldenPath = '../shared/src/commonTest/resources/golden/album-link.json';

typedef _Json = Map<String, dynamic>;

const _ratings = {'Explicit': ContentRating.explicit, 'Clean': ContentRating.clean};
const _types = {
  'Album': ReleaseType.album,
  'EP': ReleaseType.ep,
  'Single': ReleaseType.single,
  'Compilation': ReleaseType.compilation,
};

AlbumRef _ref(_Json j) => AlbumRef(j['provider'] as String, j['albumId'] as String);

AlbumLinkEdge _edge(_Json j) => AlbumLinkEdge(
  provider: j['provider'] as String,
  albumIdA: j['albumIdA'] as String,
  albumIdB: j['albumIdB'] as String,
  state: AlbumLinkState.fromWire(j['state'] as String)!,
  updatedAt: (j['updatedAt'] as num).toInt(),
);

List<AlbumLinkEdge> _edges(List<dynamic> list) => [for (final item in list) _edge(item as _Json)];

AlbumCopy _copy(_Json j) => AlbumCopy(
  name: j['name'] as String,
  artist: j['artist'] as String?,
  releaseDate: j['releaseDate'] as String?,
  trackCount: (j['trackCount'] as num?)?.toInt(),
  durationSec: (j['durationSec'] as num?)?.toInt(),
  rating: _ratings[j['rating']],
  kind: _types[j['kind']],
);

AlbumLinkCandidate _candidate(_Json j) => AlbumLinkCandidate(
  ref: _ref(j['ref'] as _Json),
  copy: _copy(j['copy'] as _Json),
  trackTitles: [for (final t in j['trackTitles'] as List) t as String],
  records: (j['records'] as num).toInt(),
);

AlbumLinkTrack _track(_Json j) => AlbumLinkTrack(
  id: j['id'] as String,
  title: j['title'] as String,
  number: (j['number'] as num?)?.toInt(),
  disc: (j['disc'] as num?)?.toInt(),
);

void main() {
  final root = jsonDecode(File(_goldenPath).readAsStringSync()) as _Json;

  test('constants match golden', () {
    final c = root['constants'] as _Json;
    expect(AlbumLinkState.values.map((s) => s.wire).toList(), c['states']);
    expect(AlbumLinkMatch.values.map((m) => m.wire).toList(), c['matches']);
    expect(AlbumLinks.sameSongsMin, c['sameSongsMin']);
    expect(AlbumLinks.sameSongsShare, c['sameSongsShare']);
    expect(AlbumLinkSync.kind, c['kind']);
    expect(AlbumLinkSync.kindVersion, c['kindVersion']);
  });

  test('groups vectors match golden', () {
    for (final raw in root['groups'] as List) {
      final v = raw as _Json;
      final expected = [
        for (final g in v['groups'] as List) [for (final r in g as List) _ref(r as _Json)],
      ];
      expect(AlbumLinks.groups(_edges(v['edges'] as List)), expected);
    }
  });

  test('linkedTo vectors match golden', () {
    for (final raw in root['linkedTo'] as List) {
      final v = raw as _Json;
      final expected = [for (final r in v['linked'] as List) _ref(r as _Json)];
      expect(AlbumLinks.linkedTo(_edges(v['edges'] as List), _ref(v['album'] as _Json)), expected);
    }
  });

  test('canonical vectors match golden', () {
    for (final raw in root['canonical'] as List) {
      final v = raw as _Json;
      expect(
        AlbumLinks.canonical(_edges(v['edges'] as List), _ref(v['album'] as _Json)),
        _ref(v['canonical'] as _Json),
      );
    }
  });

  test('decided vectors match golden', () {
    for (final raw in root['decided'] as List) {
      final v = raw as _Json;
      expect(
        AlbumLinks.decided(_edges(v['edges'] as List), _ref(v['x'] as _Json), _ref(v['y'] as _Json)),
        v['decided'],
      );
    }
  });

  test('unlink vectors match golden', () {
    for (final raw in root['unlink'] as List) {
      final v = raw as _Json;
      expect(
        AlbumLinks.unlink(_edges(v['edges'] as List), _ref(v['album'] as _Json), (v['at'] as num).toInt()),
        _edges(v['writes'] as List),
      );
    }
  });

  test('distinctByGroup vectors match golden', () {
    for (final raw in root['distinctByGroup'] as List) {
      final v = raw as _Json;
      final refs = [for (final r in v['refs'] as List) _ref(r as _Json)];
      final expected = [for (final r in v['kept'] as List) _ref(r as _Json)];
      expect(AlbumLinks.distinctByGroup<AlbumRef>(refs, _edges(v['edges'] as List), (r) => r), expected);
    }
  });

  test('countDistinct vectors match golden', () {
    for (final raw in root['countDistinct'] as List) {
      final v = raw as _Json;
      final refs = [for (final r in v['refs'] as List) _ref(r as _Json)];
      expect(AlbumLinks.countDistinct(refs, _edges(v['edges'] as List)), v['count']);
    }
  });

  test('match vectors match golden', () {
    for (final raw in root['match'] as List) {
      final v = raw as _Json;
      final actual = AlbumLinks.match(
        _copy(v['current'] as _Json),
        [for (final t in v['currentTitles'] as List) t as String],
        _candidate(v['candidate'] as _Json),
      );
      expect(actual.wire, v['match']);
    }
  });

  test('suggest vectors match golden', () {
    for (final raw in root['suggest'] as List) {
      final v = raw as _Json;
      final actual = AlbumLinks.suggest(
        current: _ref(v['current'] as _Json),
        currentCopy: _copy(v['currentCopy'] as _Json),
        currentTitles: [for (final t in v['currentTitles'] as List) t as String],
        candidates: [for (final c in v['candidates'] as List) _candidate(c as _Json)],
        edges: _edges(v['edges'] as List),
      );
      final expectedRef = v['suggestion'] == null ? null : _ref(v['suggestion'] as _Json);
      expect(actual?.candidate.ref, expectedRef);
      expect(actual?.match.wire, v['suggestionMatch']);
    }
  });

  test('pickerRows vectors match golden', () {
    for (final raw in root['pickerRows'] as List) {
      final v = raw as _Json;
      final actual = AlbumLinks.pickerRows(
        current: _ref(v['current'] as _Json),
        currentCopy: _copy(v['currentCopy'] as _Json),
        currentTitles: [for (final t in v['currentTitles'] as List) t as String],
        candidates: [for (final c in v['candidates'] as List) _candidate(c as _Json)],
        edges: _edges(v['edges'] as List),
        query: v['query'] as String,
      );
      final mapped = [
        for (final row in actual) {'albumId': row.candidate.ref.albumId, 'match': row.match.wire},
      ];
      expect(mapped, v['rows']);
    }
  });

  test('should_matchAsLibrarySearchDoes_when_pickerSearched', () {
    const candidate = AlbumLinkCandidate(
      ref: AlbumRef('subsonic', '2'),
      copy: AlbumCopy(name: '葉惠美', artist: '周杰倫'),
      records: 1,
    );
    int found(String query) => AlbumLinks.pickerRows(
      current: const AlbumRef('subsonic', '1'),
      currentCopy: const AlbumCopy(name: 'Other'),
      currentTitles: const [],
      candidates: const [candidate],
      edges: const [],
      query: query,
    ).length;
    expect(found('叶惠美 周杰伦'), 1);
    expect(found(''), 1);
    expect(found('zzz'), 0);
  });

  test('mapTracks vectors match golden', () {
    for (final raw in root['mapTracks'] as List) {
      final v = raw as _Json;
      final actual = AlbumLinks.mapTracks(
        [for (final t in v['current'] as List) _track(t as _Json)],
        [for (final t in v['other'] as List) _track(t as _Json)],
      );
      expect(actual, v['map']);
    }
  });

  test('syncCodec vectors match golden', () {
    for (final raw in root['syncCodec'] as List) {
      final v = raw as _Json;
      if (v.containsKey('edge')) {
        final edge = _edge(v['edge'] as _Json);
        final key = AlbumLinkSync.key(edge);
        final expectedKey = SyncFormat.compositeKey([for (final p in v['key'] as List) p as String]);
        expect(key, expectedKey);
        final payload = AlbumLinkSync.payload(edge);
        expect(payload, v['payload']);
        if (v['roundTrips'] == true) {
          expect(AlbumLinkSync.parse(payload), edge);
        }
        final parts = AlbumLinkSync.keyParts(key);
        expect(parts == null ? null : [parts.$1, parts.$2, parts.$3], v['keyParts']);
      } else {
        final payload = Map<String, Object?>.from(v['payload'] as Map);
        final parsed = AlbumLinkSync.parse(payload);
        final expected = v['parsed'] == null ? null : _edge(v['parsed'] as _Json);
        expect(parsed, expected);
      }
    }
  });
}

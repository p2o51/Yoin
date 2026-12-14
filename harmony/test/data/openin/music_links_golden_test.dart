// Replays every vector of shared/src/commonTest/resources/golden/music-links.json against the Dart port
// (lib/data/openin/music_link.dart, service_page_meta.dart): the same answers as :shared's Kotlin parsers.
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/service_page_meta.dart';

const _goldenPath = '../shared/src/commonTest/resources/golden/music-links.json';

typedef _Json = Map<String, dynamic>;

Map<String, Object?>? _link(MusicLink? link) => link == null
    ? null
    : {
        'service': link.service.wire,
        'kind': link.kind.wire,
        'id': link.id,
        'storefront': link.storefront,
        'url': link.url,
        'key': link.key,
        'canonicalUrl': link.canonicalUrl,
        'needsRedirectResolution': link.needsRedirectResolution,
        'supportsDirectOpen': link.supportsDirectOpen,
      };

Map<String, Object?> _meta(ServicePageMeta m) => {
  'title': m.title,
  'artist': m.artist,
  'album': m.album,
  'owner': m.owner,
  'durationSec': m.durationSec,
  'imageUrl': m.imageUrl,
  'ogType': m.ogType,
};

void main() {
  final root = jsonDecode(File(_goldenPath).readAsStringSync()) as _Json;

  test('should_matchKotlinEnumNames_when_servicesAndKindsAreListed', () {
    expect(MusicLinkService.values.map((s) => s.wire), [
      'Spotify',
      'AppleMusic',
      'Tidal',
      'Qobuz',
      'QQMusic',
      'NetEaseMusic',
      'AmazonMusic',
      'LineMusic',
      'Deezer',
    ]);
    expect(MusicLinkKind.values.map((k) => k.wire), ['Track', 'Album', 'Playlist', 'Artist', 'ShortLink']);
  });

  test('should_parseLikeKotlin_when_everyParseVectorIsReplayed', () {
    final vectors = root['parse'] as List;
    expect(vectors, isNotEmpty);
    for (final raw in vectors) {
      final v = raw as _Json;
      expect(_link(MusicLinkParser.parse(v['input'] as String)), v['link'], reason: v['input'] as String);
    }
  });

  test('should_findLikeKotlin_when_everyFindFirstVectorIsReplayed', () {
    for (final raw in root['findFirst'] as List) {
      final v = raw as _Json;
      final input = v['input'] as String;
      expect(_link(MusicLinkParser.findFirst(input)), v['link'], reason: input);
      expect(MusicLinkParser.containsLink(input), v['link'] != null, reason: input);
    }
  });

  test('should_readSpotifyPagesLikeKotlin_when_savedPagesAreReplayed', () {
    for (final raw in root['spotifyPages'] as List) {
      final v = raw as _Json;
      expect(_meta(ServicePageParser.parseSpotify(v['html'] as String)), v['meta'], reason: v['name'] as String);
    }
  });

  test('should_readServicePagesLikeKotlin_when_everyServiceIsReplayed', () {
    for (final raw in root['servicePages'] as List) {
      final v = raw as _Json;
      final meta = ServicePageParser.parseServicePage(
        MusicLinkService.fromWire(v['service'] as String)!,
        MusicLinkKind.fromWire(v['kind'] as String)!,
        v['html'] as String,
      );
      expect(_meta(meta), v['meta'], reason: v['name'] as String);
    }
  });

  test('should_decodeLikeKotlin_when_entitiesAreReplayed', () {
    for (final raw in root['entities'] as List) {
      final v = raw as _Json;
      expect(ServicePageParser.decodeEntities(v['input'] as String), v['decoded']);
    }
  });
}

// Replays every vector of shared/src/commonTest/resources/golden/share-elsewhere.json (written by Android's
// ShareElsewhereGoldenTest) against the Dart port: the matcher's rating, ranking and version words, the subject's
// search words, Deezer's field search, the tiles' order, the services' search pages, the share text and the offline
// song.link page.
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/shareelsewhere/aggregate_link_client.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_matcher.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_models.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_searcher.dart';

const _goldenPath = '../shared/src/commonTest/resources/golden/share-elsewhere.json';

typedef _Json = Map<String, dynamic>;

MusicLinkService _service(String wire) => MusicLinkService.values.firstWhere((s) => s.wire == wire);

ShareSubject _subject(_Json j) => ShareSubject(
  kind: ShareKind.fromWire(j['kind'] as String)!,
  title: j['title'] as String,
  artist: j['artist'] as String?,
  album: j['album'] as String?,
  durationSec: j['durationSec'] as int?,
  year: j['year'] as int?,
  isrc: j['isrc'] as String?,
);

ShareCandidate _candidate(_Json j) => ShareCandidate(
  service: _service(j['service'] as String),
  kind: ShareKind.fromWire(j['kind'] as String)!,
  title: j['title'] as String,
  artist: j['artist'] as String?,
  url: j['url'] as String,
  album: j['album'] as String?,
  durationSec: j['durationSec'] as int?,
  isrc: j['isrc'] as String?,
  viaAggregate: j['viaAggregate'] as bool? ?? false,
);

ServiceResult _state(String name) => switch (name) {
  'Loading' => const ServiceLoading(),
  'Found' => const ServiceFound([
    ShareCandidate(service: MusicLinkService.qqMusic, kind: ShareKind.track, title: '夜に駆ける', artist: 'YOASOBI', url: 'x'),
  ]),
  'Empty' => const ServiceEmpty(),
  'Failed' => const ServiceFailed(ShareFailure.network),
  'SearchOnWeb' => const ServiceSearchOnWeb('https://example/search'),
  _ => throw ArgumentError(name),
};

void main() {
  final root = jsonDecode(File(_goldenPath).readAsStringSync()) as _Json;
  List<_Json> vectors(String key) => [for (final v in root[key] as List) v as _Json];

  test('should_nameVersionsLikeKotlin_when_everyTitleIsRead', () {
    for (final v in vectors('versionTags')) {
      final tags = ShareElsewhereMatcher.versionTags(v['title'] as String).toList()..sort();
      expect(tags, v['tags'], reason: v['title'] as String);
    }
  });

  test('should_trimTitlesLikeKotlin_when_coreTitleIsTaken', () {
    for (final v in vectors('coreTitle')) {
      expect(ShareElsewhereMatcher.coreTitle(v['title'] as String), v['core'], reason: v['title'] as String);
    }
  });

  test('should_rateLikeKotlin_when_everyCandidateIsRated', () {
    final vs = vectors('rate');
    expect(vs, isNotEmpty);
    for (final v in vs) {
      final subject = _subject(v['subject'] as _Json);
      final rated = ShareElsewhereMatcher.rate(subject, _candidate(v['candidate'] as _Json));
      final reason = '${v['subject']} ← ${v['candidate']}';
      expect(rated.match.wire, v['match'], reason: reason);
      expect(rated.score, closeTo((v['score'] as num).toDouble(), 1e-9), reason: reason);
      expect(rated.otherVersion, v['otherVersion'], reason: reason);
      expect(ShareElsewhereMatcher.durationOff(subject, rated), v['durationOff'], reason: reason);
    }
  });

  test('should_rankLikeKotlin_when_eachServiceListIsOrdered', () {
    for (final v in vectors('rank')) {
      final subject = _subject(v['subject'] as _Json);
      final candidates = [for (final c in v['candidates'] as List) _candidate(c as _Json)];
      expect(ShareElsewhereMatcher.rank(subject, candidates).map((c) => c.url).toList(), v['order'], reason: '${v['subject']}');
    }
  });

  test('should_searchTheSameWords_when_aSubjectOpens', () {
    for (final v in vectors('defaultQuery')) {
      expect(_subject(v['subject'] as _Json).defaultQuery, v['query'], reason: '${v['subject']}');
    }
  });

  test('should_askDeezerByField_when_aSongHasAnArtist', () {
    for (final v in vectors('deezerFieldQuery')) {
      expect(NetworkShareElsewhereSearcher.deezerFieldQuery(_subject(v['subject'] as _Json)), v['query']);
    }
  });

  test('should_orderServicesLikeKotlin_when_friendsAndSwitchesVary', () {
    final yoru = _subject((vectors('defaultQuery').first)['subject'] as _Json);
    for (final v in vectors('forSubject')) {
      final service = v['subjectService'] as String?;
      final subject = service == null ? yoru : yoru.copyWith(sourceService: _service(service));
      final order = ShareElsewhereServices.forSubject(
        subject,
        {for (final e in v['enabled'] as List) _service(e as String)},
        [for (final f in v['friends'] as List) _service(f as String)],
      );
      expect(order.map((s) => s.wire).toList(), v['order'], reason: '$v');
    }
  });

  test('should_layTilesLikeKotlin_when_slotsAndFriendsVary', () {
    final yoru = _subject((vectors('defaultQuery').first)['subject'] as _Json);
    for (final v in vectors('cards')) {
      final state = ShareElsewhereState(
        subject: yoru,
        query: yoru.defaultQuery,
        slots: [
          for (final s in v['slots'] as List)
            ServiceSlot(_service((s as _Json)['service'] as String), _state(s['state'] as String)),
        ],
        aggregate: const AggregateUnavailable(),
        friends: {for (final f in v['friends'] as List) _service(f as String)},
        unsearchable: {for (final u in (v['unsearchable'] as List?) ?? const []) _service(u as String)},
      );
      expect(state.cards.map((s) => s.service.wire).toList(), v['cards'], reason: '$v');
      expect(state.webOnly.map((s) => s.service.wire).toList(), v['webOnly']);
      expect(state.empty.map((s) => s.wire).toList(), v['empty']);
      expect(switch (state.phase) {
        SharePhase.loading => 'Loading',
        SharePhase.partial => 'Partial',
        SharePhase.done => 'Done',
      }, v['phase']);
      expect(state.nothingFound, v['nothingFound']);
    }
  });

  test('should_buildTheSameSearchPages_when_aServiceCantBeSearched', () {
    for (final v in vectors('webSearchUrl')) {
      expect(
        ShareElsewhereServices.webSearchUrl(_service(v['service'] as String), v['query'] as String, v['storefront'] as String),
        v['url'],
      );
    }
  });

  test('should_writeTheSameShareText_when_aLinkIsSent', () {
    for (final v in vectors('shareText')) {
      expect(ShareElsewhereServices.shareText(v['title'] as String, v['artist'] as String?, v['url'] as String?), v['text']);
    }
  });

  test('should_buildSongLinkPagesOffline_when_theSourceIsSpotifyOrAppleMusic', () {
    for (final v in vectors('pageUrlFor')) {
      expect(
        AggregateLinkClient.pageUrlFor(v['url'] as String, ShareKind.fromWire(v['kind'] as String)!),
        v['page'],
        reason: '$v',
      );
    }
  });
}

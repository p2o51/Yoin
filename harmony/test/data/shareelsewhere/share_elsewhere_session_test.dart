// The panel's state machine (Android ShareElsewhereSessionTest): services fill as they answer, retry alone, time out,
// report rate limits, search again on new words, ignore stale answers, seed song.link from a same-recording result,
// keep the offline song.link page, skip song.link for artists, and say when nothing was found.
import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/shareelsewhere/aggregate_link_client.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_models.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_searcher.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_session.dart';
import 'package:yoin/data/shareelsewhere/share_http.dart';

const _apple = MusicLinkService.appleMusic;
const _qq = MusicLinkService.qqMusic;
const _netease = MusicLinkService.netEaseMusic;
const _tidal = MusicLinkService.tidal;
const _qobuz = MusicLinkService.qobuz;
const _amazon = MusicLinkService.amazonMusic;
const _spotify = MusicLinkService.spotify;

const _spotifySubject = ShareSubject(
  kind: ShareKind.track,
  title: '夜に駆ける',
  artist: 'YOASOBI',
  durationSec: 261,
  isrc: 'JPP301900716',
  sourceName: 'Spotify',
  sourceService: _spotify,
  sourceUrl: 'https://open.spotify.com/track/3dPtXHP0oXQ4HCWHsOA9js',
);

/// The same song from a server: no service of its own, no link.
const _library = ShareSubject(
  kind: ShareKind.track,
  title: '夜に駆ける',
  artist: 'YOASOBI',
  durationSec: 261,
  isrc: 'JPP301900716',
  sourceName: 'Lyra',
);

ShareCandidate _candidate(MusicLinkService service, {String title = '夜に駆ける', String? isrc, String? url}) =>
    ShareCandidate(
      service: service,
      kind: ShareKind.track,
      title: title,
      artist: 'YOASOBI',
      url: url ?? 'https://${service.wire}/$title',
      durationSec: 261,
      isrc: isrc,
    );

/// A searcher whose answers the test hands out one by one.
final class _FakeSearcher implements ShareElsewhereSearcher {
  _FakeSearcher(this.searchable);

  final Set<MusicLinkService> searchable;
  final pending = <MusicLinkService, Completer<List<ShareCandidate>>>{};
  final calls = <(MusicLinkService, String)>[];
  final described = <String>[];

  void answer(MusicLinkService service, List<ShareCandidate> results) => pending[service]!.complete(results);
  void fail(MusicLinkService service, Object error) => pending[service]!.completeError(error);

  @override
  bool canSearch(MusicLinkService service, ShareKind kind) => searchable.contains(service);

  @override
  Future<List<ShareCandidate>> search(MusicLinkService service, ShareSubject subject, String query) {
    calls.add((service, query));
    final c = Completer<List<ShareCandidate>>();
    pending[service] = c;
    return c.future;
  }

  @override
  Future<ShareCandidate?> describe(MusicLinkService service, ShareKind kind, String url) async {
    described.add(url);
    return ShareCandidate(service: service, kind: kind, title: '夜に駆ける', artist: 'YOASOBI', url: url, artworkUrl: 'https://art/$url');
  }
}

final class _FakeAggregate implements AggregateLinkClient {
  _FakeAggregate(this.answer);

  final Future<AggregateLinks?> Function(String url) answer;
  final asked = <String>[];

  @override
  Future<AggregateLinks?> links(String sourceUrl, ShareKind kind, String region) {
    asked.add(sourceUrl);
    return answer(sourceUrl);
  }
}

ShareElsewhereSession _session(
  ShareSubject subject,
  List<MusicLinkService> services,
  ShareElsewhereSearcher searcher,
  AggregateLinkClient? aggregate, {
  Duration serviceTimeout = ShareElsewhereSession.defaultServiceTimeout,
}) => ShareElsewhereSession(
  subject: subject,
  services: services,
  searcher: searcher,
  aggregate: aggregate,
  region: 'JP',
  serviceTimeout: serviceTimeout,
);

ServiceResult _result(ShareElsewhereSession s, MusicLinkService service) => s.value.slotOf(service)!.result;

Future<void> _settle() => pumpEventQueue();

void main() {
  test('should_fillEachServiceAsItAnswers_when_searchesReturnAtDifferentTimes', () async {
    final searcher = _FakeSearcher({_apple, _qq});
    final aggregate = _FakeAggregate(
      (_) async => const AggregateLinks('https://song.link/s/3dPt', {'tidal': 'https://listen.tidal.com/track/1'}),
    );
    final session = _session(_spotifySubject, [_apple, _qq, _tidal, _qobuz], searcher, aggregate);

    expect(session.value.phase, SharePhase.loading);
    // Yoin can't search TIDAL or Qobuz: their own search pages from the first frame (rows under the tiles).
    expect(_result(session, _tidal), isA<ServiceSearchOnWeb>());
    expect(_result(session, _qobuz), isA<ServiceSearchOnWeb>());
    session.start();
    await _settle();

    // song.link answered at once: its page is the banner's; TIDAL's row stays as it was, its link never read.
    final ready = session.value.aggregate as AggregateReady;
    expect((ready.url, ready.serviceCount), ('https://song.link/s/3dPt', 1));
    expect(_result(session, _tidal), isA<ServiceSearchOnWeb>());
    expect(searcher.described, isEmpty);
    expect(searcher.calls.map((c) => c.$1), [_apple, _qq]);
    expect(_result(session, _apple), isA<ServiceLoading>());
    // No searched service has answered yet: the rows don't count.
    expect(session.value.phase, SharePhase.loading);

    searcher.answer(_apple, [_candidate(_apple, isrc: 'JPP301900716')]);
    await _settle();
    expect((_result(session, _apple) as ServiceFound).candidates.first.match, ShareMatch.sameRecording);
    expect(session.value.phase, SharePhase.partial);

    searcher.answer(_qq, []);
    await _settle();
    expect(_result(session, _qq), isA<ServiceEmpty>());
    expect(session.value.phase, SharePhase.done);
    expect(session.value.empty, [_qq]);
    expect(session.value.webOnly.map((s) => s.service), [_tidal, _qobuz]);
    expect(session.value.rows.map((s) => s.service), [_tidal, _qobuz]);
  });

  test('should_retryOneServiceOnly_when_itFailed', () async {
    final searcher = _FakeSearcher({_apple, _netease});
    final session = _session(_spotifySubject, [_apple, _netease], searcher, null)..start();
    await _settle();
    searcher.answer(_apple, [_candidate(_apple)]);
    searcher.fail(_netease, const ShareHttpException('offline'));
    await _settle();
    expect((_result(session, _netease) as ServiceFailed).reason, ShareFailure.network);

    session.retry(_netease);
    await _settle();
    expect(_result(session, _netease), isA<ServiceLoading>());
    expect(_result(session, _apple), isA<ServiceFound>());
    searcher.answer(_netease, [_candidate(_netease)]);
    await _settle();
    expect(_result(session, _netease), isA<ServiceFound>());
    expect(searcher.calls.where((c) => c.$1 == _netease).length, 2);
    expect(searcher.calls.where((c) => c.$1 == _apple).length, 1);
  });

  test('should_failWithTimeout_when_serviceNeverAnswers', () async {
    final searcher = _FakeSearcher({_qq});
    final session = _session(
      _spotifySubject,
      [_qq],
      searcher,
      null,
      serviceTimeout: const Duration(milliseconds: 20),
    )..start();
    await Future<void>.delayed(const Duration(milliseconds: 60));
    expect((_result(session, _qq) as ServiceFailed).reason, ShareFailure.timeout);
  });

  test('should_reportRateLimit_when_serviceAnswers429', () async {
    final searcher = _FakeSearcher({_qq});
    final session = _session(_spotifySubject, [_qq], searcher, null)..start();
    await _settle();
    searcher.fail(_qq, const ShareRateLimitedException());
    await _settle();
    expect((_result(session, _qq) as ServiceFailed).reason, ShareFailure.rateLimited);
  });

  test('should_searchEveryServiceAgainAndHideAggregate_when_queryEdited', () async {
    final searcher = _FakeSearcher({_apple, _qq});
    final aggregate = _FakeAggregate((_) async => const AggregateLinks('https://song.link/s/3dPt', {}));
    final session = _session(_spotifySubject, [_apple, _qq, _tidal], searcher, aggregate)..start();
    await _settle();
    searcher.answer(_apple, [_candidate(_apple)]);
    searcher.answer(_qq, [_candidate(_qq)]);
    await _settle();
    expect(session.value.aggregateCard, isNotNull);

    session.search('Into The Night YOASOBI');
    await _settle();
    final state = session.value;
    expect(state.queryEdited, isTrue);
    expect(state.aggregateCard, isNull);
    expect(_result(session, _apple), isA<ServiceLoading>());
    // A service Yoin can't search gets its own search page for the new words, not song.link's old link.
    expect((_result(session, _tidal) as ServiceSearchOnWeb).url, contains('Into%20The%20Night'));
    expect(searcher.calls.last.$2, 'Into The Night YOASOBI');
  });

  test('should_ignoreStaleAnswer_when_queryChangedMeanwhile', () async {
    final searcher = _FakeSearcher({_qq});
    final session = _session(_spotifySubject, [_qq], searcher, null)..start();
    await _settle();
    final first = searcher.pending[_qq]!;
    session.search('First Love');
    await _settle();
    first.complete([_candidate(_qq, title: 'stale')]);
    await _settle();
    expect(_result(session, _qq), isA<ServiceLoading>());
  });

  test('should_seedSongLinkFromSameRecording_when_subjectHasNoLink', () async {
    final searcher = _FakeSearcher({_apple, _qq});
    final aggregate = _FakeAggregate(
      (_) async => const AggregateLinks('https://song.link/i/1', {'tidal': 'https://listen.tidal.com/track/9'}),
    );
    final session = _session(_library, [_apple, _qq, _tidal], searcher, aggregate)..start();
    await _settle();
    expect(session.value.aggregate, isA<AggregateLoading>());
    expect(aggregate.asked, isEmpty);

    searcher.answer(_apple, [_candidate(_apple, isrc: 'JPP301900716', url: 'https://music.apple.com/jp/song/1')]);
    await _settle();
    expect(aggregate.asked, ['https://music.apple.com/jp/song/1']);
    expect(session.value.aggregate, isA<AggregateReady>());
    // TIDAL is a 去平台里搜 row: song.link's page carries it, its own link isn't read.
    expect(_result(session, _tidal), isA<ServiceSearchOnWeb>());
  });

  test('should_giveUpOnSongLink_when_noSeedServiceFindsTheRecording', () async {
    final searcher = _FakeSearcher({_apple});
    final aggregate = _FakeAggregate((_) => throw StateError('never asked'));
    final session = _session(_library, [_apple, _tidal], searcher, aggregate)..start();
    await _settle();
    searcher.answer(_apple, []);
    await _settle();
    expect(session.value.aggregate, isA<AggregateUnavailable>());
    expect(_result(session, _tidal), isA<ServiceSearchOnWeb>());
    expect(aggregate.asked, isEmpty);
    expect(session.value.phase, SharePhase.done);
  });

  test('should_keepOfflineSongLinkPage_when_readFails', () async {
    final aggregate = _FakeAggregate((_) async => throw const ShareHttpException('401'));
    final session = _session(_spotifySubject, [_tidal], _FakeSearcher({}), aggregate)..start();
    await _settle();
    final ready = session.value.aggregate as AggregateReady;
    expect((ready.url, ready.serviceCount), ('https://song.link/s/3dPtXHP0oXQ4HCWHsOA9js', null));
    expect(_result(session, _tidal), isA<ServiceSearchOnWeb>());
  });

  test('should_skipSongLink_when_sharingAnArtist', () async {
    const artist = ShareSubject(kind: ShareKind.artist, title: 'YOASOBI', sourceUrl: 'https://open.spotify.com/artist/64t');
    final aggregate = _FakeAggregate((_) => throw StateError('never asked'));
    final session = _session(artist, [_amazon], _FakeSearcher({}), aggregate);
    expect(session.value.aggregate, isA<AggregateUnavailable>());
    session.start();
    await _settle();
    expect(aggregate.asked, isEmpty);
    expect(_result(session, _amazon), isA<ServiceSearchOnWeb>());
  });

  test('should_reportNothingFound_when_everyServiceIsEmpty', () async {
    final searcher = _FakeSearcher({_apple, _qq});
    final session = _session(_library, [_apple, _qq, _qobuz], searcher, null)..start();
    await _settle();
    expect(session.value.nothingFound, isFalse);
    searcher.answer(_apple, []);
    searcher.answer(_qq, []);
    await _settle();
    expect(session.value.nothingFound, isTrue);
  });

  test('should_leaveOutSubjectsOwnAndSwitchedOffServices', () {
    expect(ShareElsewhereServices.forSubject(_spotifySubject, {_spotify, _apple, _qq, _tidal}), [_apple, _qq, _tidal]);
  });

  test('should_researchOneServiceAndKeepCardUntilPicked_when_cardSearchUsed', () async {
    final searcher = _FakeSearcher({_apple, _qq});
    final session = _session(_spotifySubject, [_apple, _qq], searcher, null)..start();
    await _settle();
    searcher.answer(_apple, [_candidate(_apple)]);
    searcher.answer(_qq, [_candidate(_qq, title: '夜に駆ける (伴奏)')]);
    await _settle();
    expect(session.value.shown(_qq)?.title, '夜に駆ける (伴奏)');

    session.searchService(_qq, '夜に駆ける YOASOBI THE BOOK');
    await _settle();
    expect(session.value.repickOf(_qq), isA<ServiceLoading>());
    expect(session.value.shown(_qq)?.title, '夜に駆ける (伴奏)', reason: 'the card is as it was');
    expect(_result(session, _qq), isA<ServiceFound>());
    expect(searcher.calls.last.$2, '夜に駆ける YOASOBI THE BOOK');
    expect(session.value.queryFor(_qq), '夜に駆ける YOASOBI THE BOOK');
    expect(session.value.queryEdited, isFalse);

    final better = _candidate(_qq, url: 'https://y.qq.com/n/ryqq/songDetail/better');
    searcher.answer(_qq, [better]);
    await _settle();
    expect(session.value.shown(_qq)?.title, '夜に駆ける (伴奏)', reason: 'found, not picked: closing leaves the card alone');
    session.pick(_qq, better);
    expect(session.value.shown(_qq)?.url, better.url);
    expect((_result(session, _qq) as ServiceFound).candidates.single.url, better.url);
  });

  test('should_retryTheSheetsOwnSearch_andFillAnEmptyCardOnPick', () async {
    final searcher = _FakeSearcher({_qq});
    final session = _session(_spotifySubject, [_qq], searcher, null)..start();
    await _settle();
    searcher.answer(_qq, const []);
    await _settle();
    expect(_result(session, _qq), isA<ServiceEmpty>());

    session.searchService(_qq, 'other words');
    await _settle();
    searcher.fail(_qq, const ShareHttpException('offline'));
    await _settle();
    expect(session.value.repickOf(_qq), isA<ServiceFailed>());
    expect(_result(session, _qq), isA<ServiceEmpty>(), reason: 'the card says nothing new');

    session.retryRepick(_qq);
    await _settle();
    expect(searcher.calls.last.$2, 'other words');
    final found = _candidate(_qq);
    searcher.answer(_qq, [found]);
    await _settle();
    session.pick(_qq, found);
    expect(_result(session, _qq), isA<ServiceFound>());
    expect(session.value.shown(_qq)?.url, found.url);
  });

  test('should_keepTheServiceOrder_whateverAnswersFirst', () async {
    final services = [_apple, _qq, _netease, _qobuz];
    final searcher = _FakeSearcher({_apple, _qq, _netease});
    final session = _session(_spotifySubject, services, searcher, null)..start();
    await _settle();
    // Every tile from the start, in the listener's order, and still in it as answers come in (YOI-99).
    expect(session.value.cards.map((s) => s.service), services);
    searcher.answer(_netease, [_candidate(_netease)]);
    searcher.fail(_apple, const ShareHttpException('offline'));
    await _settle();
    expect(session.value.cards.map((s) => s.service), services);
    searcher.answer(_qq, const []);
    await _settle();
    expect(_result(session, _qq), isA<ServiceEmpty>());
    expect(session.value.cards.map((s) => s.service), services);
  });

  test('should_placeUnsearchableServicesLast_fromTheFirstFrame', () async {
    // The listener's order (friends' apps first) puts TIDAL and Qobuz ahead of services Yoin can search.
    final services = [_tidal, _qq, _qobuz, _apple, _netease];
    final searcher = _FakeSearcher({_apple, _qq, _netease});
    final link = Completer<AggregateLinks?>();
    final session = ShareElsewhereSession(
      subject: _spotifySubject,
      services: services,
      searcher: searcher,
      aggregate: _FakeAggregate((_) => link.future),
      region: 'JP',
      friends: {_tidal, _qq},
    );
    final expected = [_qq, _apple, _netease, _tidal, _qobuz];

    // Before anything is searched, they are already rows at the bottom, in the listener's order, each offering its
    // own search; the searchable tiles wait for their answers.
    final first = session.value;
    expect(first.unsearchable, {_tidal, _qobuz});
    expect(first.cards.map((s) => s.service), expected);
    expect(first.tiles.map((s) => s.service), [_qq, _apple, _netease]);
    expect(first.rows.map((s) => s.service), [_tidal, _qobuz]);
    expect(first.rows.every((s) => s.result is ServiceSearchOnWeb), isTrue);
    expect(first.tiles.every((s) => s.result is ServiceLoading), isTrue);
    expect(first.phase, SharePhase.loading);
    session.start();
    await _settle();
    expect(session.value.cards.map((s) => s.service), expected);

    // song.link lists TIDAL: the rows don't change at all.
    link.complete(const AggregateLinks('https://song.link/s/3dPt', {'tidal': 'https://listen.tidal.com/track/1'}));
    await _settle();
    expect(session.value.rows, first.rows);
    expect(session.value.cards.map((s) => s.service), expected);

    searcher.answer(_netease, [_candidate(_netease)]);
    await _settle();
    expect(session.value.cards.map((s) => s.service), expected);
    searcher.answer(_qq, const []);
    searcher.fail(_apple, const ShareHttpException('offline'));
    await _settle();
    expect(session.value.phase, SharePhase.done);
    expect(session.value.cards.map((s) => s.service), expected);
    expect(session.value.rows, first.rows);
  });

  test('should_keepUnsearchableServicesInTheirOwnOrder_atTheBottom', () {
    final state = ShareElsewhereState(
      subject: _spotifySubject,
      query: _spotifySubject.defaultQuery,
      slots: [
        for (final s in [MusicLinkService.lineMusic, _apple, _qobuz, _qq, _amazon]) ServiceSlot(s, const ServiceLoading()),
      ],
      aggregate: const AggregateUnavailable(),
      unsearchable: {MusicLinkService.lineMusic, _qobuz, _amazon},
    );
    expect(state.cards.map((s) => s.service), [_apple, _qq, MusicLinkService.lineMusic, _qobuz, _amazon]);
  });

  test('should_dropLateAnswers_when_closed', () async {
    final searcher = _FakeSearcher({_qq});
    final session = _session(_spotifySubject, [_qq], searcher, null)..start();
    await _settle();
    session.close();
    searcher.answer(_qq, [_candidate(_qq)]);
    await _settle();
    expect(_result(session, _qq), isA<ServiceLoading>());
  });
}

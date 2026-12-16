/// One open panel's searches (docs/share-elsewhere.md; Android
/// ShareElsewhereSession.kt): every service in [ShareElsewhereSession.services]
/// is searched at once and fills its own slot as it answers (Loading → Found /
/// Empty / Failed / SearchOnWeb); a failed service retries alone ([retry]); a
/// new query ([search]) searches every service again. song.link runs beside
/// them: from the subject's own link when it has one, else from the first
/// search result that is the same recording on Spotify or Apple Music (a
/// server's song), never for an artist.
///
/// Services Yoin can't search take song.link's link for them when it lists one
/// (read through [ShareElsewhereSearcher.describe]) and otherwise offer their
/// own search page.
library;

import 'dart:async';

import 'package:flutter/foundation.dart';

import '../openin/music_link.dart';
import 'aggregate_link_client.dart';
import 'share_elsewhere_matcher.dart';
import 'share_elsewhere_models.dart';
import 'share_elsewhere_searcher.dart';

class ShareElsewhereSession {
  ShareElsewhereSession({
    required this.subject,
    required this.services,
    required this.searcher,
    required this.aggregate,
    required this.region,
    String? storefront,
    this.serviceTimeout = defaultServiceTimeout,
    this.aggregateTimeout = defaultAggregateTimeout,
    Set<MusicLinkService> friends = const {},
  }) : storefront = storefront ?? region.toLowerCase() {
    state = ValueNotifier(
      ShareElsewhereState(
        subject: subject,
        query: subject.defaultQuery,
        slots: [for (final s in services) ServiceSlot(s, const ServiceLoading())],
        aggregate: _aggregateEligible ? const AggregateLoading() : const AggregateUnavailable(),
        friends: friends,
        unsearchable: {
          for (final s in services)
            if (!searcher.canSearch(s, subject.kind)) s,
        },
      ),
    );
  }

  static const defaultServiceTimeout = Duration(seconds: 10);
  static const defaultAggregateTimeout = Duration(seconds: 12);
  static const maxCandidates = 5;
  static const _strongScore = 0.9;

  /// Services whose link song.link reads best (a server's song finds its card through them).
  static const seedServices = {MusicLinkService.spotify, MusicLinkService.appleMusic};

  final ShareSubject subject;
  final List<MusicLinkService> services;
  final ShareElsewhereSearcher searcher;
  final AggregateLinkClient? aggregate;
  final String region;
  final String storefront;
  final Duration serviceTimeout;
  final Duration aggregateTimeout;

  late final ValueNotifier<ShareElsewhereState> state;

  ShareElsewhereState get value => state.value;

  /// Each service's search in flight: a newer one (or [close]) makes an older answer stale.
  final _serials = <MusicLinkService, int>{};
  bool _started = false;
  bool _closed = false;

  /// song.link's links once read (null when there is none); what services without a search draw from.
  final _aggregateLinks = Completer<AggregateLinks?>();

  /// A link song.link can read for a subject without one: the first same-recording result on a seed service.
  final _seed = Completer<String?>();
  final _seedsPending = <MusicLinkService>{};

  void start() {
    if (_started) return;
    _started = true;
    if (subject.sourceUrl == null) {
      _seedsPending.addAll(services.where((s) => seedServices.contains(s) && searcher.canSearch(s, subject.kind)));
      if (_seedsPending.isEmpty) _completeSeed(null);
    }
    if (_aggregateEligible) {
      unawaited(_runAggregate());
    } else {
      _aggregateLinks.complete(null);
    }
    for (final s in services) {
      _launch(s, subject.defaultQuery);
    }
  }

  /// Search [service] again after it failed (with the words it was last searched for).
  void retry(MusicLinkService service) {
    if (!services.contains(service) || _closed) return;
    final query = value.queryFor(service);
    _setSlot(service, const ServiceLoading());
    _launch(service, query);
  }

  /// A card's 搜索: search [service] alone for [query] (the re-pick sheet). Its
  /// card keeps what it shows until the listener [pick]s one of the new results.
  void searchService(MusicLinkService service, String query) {
    final trimmed = query.trim();
    if (!services.contains(service) || trimmed.isEmpty || _closed) return;
    _update(
      (s) => s.copyWith(
        serviceQueries: {...s.serviceQueries, service: trimmed},
        slots: [for (final slot in s.slots) slot.service == service ? ServiceSlot(service, const ServiceLoading()) : slot],
      ),
    );
    _launch(service, trimmed);
  }

  /// The listener chose [candidate] for [service]'s card: what its 分享 sends from now on.
  void pick(MusicLinkService service, ShareCandidate candidate) {
    _update((s) => s.copyWith(picks: {...s.picks, service: candidate}));
  }

  /// Search every service for [query] (the listener edited the search).
  void search(String query) {
    final trimmed = query.trim();
    if (trimmed.isEmpty || trimmed == value.query || _closed) return;
    // The subject's own searches stop here: song.link reads what it already has, or nothing.
    _completeSeed(null);
    _update(
      (s) => s.copyWith(
        query: trimmed,
        serviceQueries: const {},
        picks: const {},
        slots: [for (final slot in s.slots) ServiceSlot(slot.service, const ServiceLoading())],
      ),
    );
    for (final s in services) {
      _launch(s, trimmed);
    }
  }

  /// Stops listening: answers that arrive later are dropped.
  void close() {
    _closed = true;
    _completeSeed(null);
  }

  bool get _aggregateEligible =>
      aggregate != null &&
      subject.kind != ShareKind.artist &&
      (subject.sourceUrl != null || services.any(seedServices.contains));

  Future<void> _runAggregate() async {
    final client = aggregate!;
    final sourceUrl = subject.sourceUrl ?? await _seed.future;
    if (sourceUrl == null) {
      _aggregateLinks.complete(null);
      _update((s) => s.copyWith(aggregate: const AggregateUnavailable()));
      return;
    }
    final offline = AggregateLinkClient.pageUrlFor(sourceUrl, subject.kind);
    AggregateLinks? links;
    try {
      links = await client.links(sourceUrl, subject.kind, region).timeout(aggregateTimeout);
    } catch (_) {
      links = null;
    }
    _aggregateLinks.complete(links);
    final AggregateState ready;
    if (links != null) {
      ready = AggregateReady(links.pageUrl, links.platforms.isEmpty ? null : links.platforms.length);
    } else if (offline != null) {
      ready = AggregateReady(offline, null);
    } else {
      ready = const AggregateUnavailable();
    }
    _update((s) => s.copyWith(aggregate: ready));
  }

  void _launch(MusicLinkService service, String query) {
    final serial = (_serials[service] ?? 0) + 1;
    _serials[service] = serial;
    unawaited(() async {
      final result = await _runService(service, query);
      if (_closed || _serials[service] != serial) return;
      if (value.queryFor(service) == query) _setSlot(service, result);
    }());
  }

  Future<ServiceResult> _runService(MusicLinkService service, String query) async {
    final aboutSubject = query == subject.defaultQuery;
    if (!searcher.canSearch(service, subject.kind)) {
      if (!aboutSubject) return ServiceSearchOnWeb(_webUrl(service, query));
      final linked = await _linkedCandidate(service);
      return linked != null ? ServiceFound([linked]) : ServiceSearchOnWeb(_webUrl(service, query));
    }
    List<ShareCandidate> found;
    try {
      found = await searcher.search(service, subject, query).timeout(serviceTimeout);
    } on TimeoutException {
      _seedDone(service, null);
      return const ServiceFailed(ShareFailure.timeout);
    } on ShareRateLimitedException {
      _seedDone(service, null);
      return const ServiceFailed(ShareFailure.rateLimited);
    } catch (_) {
      _seedDone(service, null);
      return const ServiceFailed(ShareFailure.network);
    }
    final ranked = ShareElsewhereMatcher.rank(subject, found).take(maxCandidates).toList();
    if (aboutSubject) {
      final lead = ranked.firstOrNull;
      _seedDone(service, lead != null && (lead.match == ShareMatch.sameRecording || _isStrong(lead)) ? lead.url : null);
    }
    if (ranked.isNotEmpty) return ServiceFound(ranked);
    final linked = aboutSubject ? await _linkedCandidate(service) : null;
    return linked != null ? ServiceFound([linked]) : const ServiceEmpty();
  }

  bool _isStrong(ShareCandidate c) =>
      c.match == ShareMatch.likely && c.score >= _strongScore && subject.kind != ShareKind.artist;

  void _seedDone(MusicLinkService service, String? url) {
    if (_seed.isCompleted || subject.sourceUrl != null || !seedServices.contains(service)) return;
    if (url != null) {
      _completeSeed(url);
      return;
    }
    _seedsPending.remove(service);
    if (_seedsPending.isEmpty) _completeSeed(null);
  }

  void _completeSeed(String? url) {
    if (!_seed.isCompleted) _seed.complete(url);
  }

  Future<ShareCandidate?> _linkedCandidate(MusicLinkService service) async {
    if (!_aggregateEligible) return null;
    final url = (await _aggregateLinks.future)?.urlFor(service);
    if (url == null) return null;
    ShareCandidate? described;
    try {
      described = await searcher.describe(service, subject.kind, url).timeout(serviceTimeout);
    } catch (_) {
      described = null;
    }
    // Unreadable page: still the link song.link paired, shown by its service and the subject's own name.
    final candidate =
        described ??
        ShareCandidate(
          service: service,
          kind: subject.kind,
          title: subject.title,
          artist: subject.artist,
          url: url,
          viaAggregate: true,
        );
    return ShareElsewhereMatcher.rate(subject, candidate.copyWith(viaAggregate: true));
  }

  String _webUrl(MusicLinkService service, String query) =>
      ShareElsewhereServices.webSearchUrl(service, query, storefront);

  void _setSlot(MusicLinkService service, ServiceResult result) => _update(
    (s) => s.copyWith(slots: [for (final slot in s.slots) slot.service == service ? ServiceSlot(service, result) : slot]),
  );

  void _update(ShareElsewhereState Function(ShareElsewhereState) change) {
    if (_closed) return;
    state.value = change(state.value);
  }
}

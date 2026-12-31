import 'dart:async';

import 'package:flutter/foundation.dart' show listEquals;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/model/model.dart';
import '../data/openin/music_link.dart';
import '../data/openin/music_link_metadata.dart';
import '../data/openin/open_in_coordinator.dart' show musicLinkLookupProvider;
import '../data/openin/open_in_matcher.dart';
import '../data/openin/open_in_routing.dart';
import '../data/search/memory_search.dart';
import '../data/search/search_filter.dart';
import '../data/search/search_page.dart' show SearchPageBest;
import '../data/source/music_source.dart';
import 'album_library.dart';
import 'library_search_memories.dart';

/// Search type chips (Android LibrarySearchFilter, :shared SearchFilter), in
/// chip order: All, Songs, Albums, Memories, Artists, Playlists. Playlists
/// only with Capability.searchPlaylists, which Subsonic lacks.
typedef LibrarySearchFilter = SearchFilter;

/// Where a search looks (Android LibrarySearchScope): the user's library, or
/// the service's whole catalogue (Apple Music) where it has one.
enum LibrarySearchScope { library, catalog }

/// The type chips the search offers in [scope] (Android searchFiltersFor).
/// Capability alone decides, never whether the current results hold that
/// type, so the row doesn't reshuffle as results land. Playlists need
/// Capability.searchPlaylists, and inside the library the library must hold
/// playlists (Capability.playlistsRead).
List<LibrarySearchFilter> searchFiltersFor(Set<Capability> capabilities, LibrarySearchScope scope) => searchFilters(
  canSearchPlaylists: capabilities.contains(Capability.searchPlaylists),
  canReadPlaylists: capabilities.contains(Capability.playlistsRead),
  savedLibrary: scope == LibrarySearchScope.library,
);

/// What a song row says after Add to library (Android LibraryActionFeedback).
enum LibraryAddFeedback { added, pending, failed }

/// A music link typed or pasted into the field became readable keywords
/// (Android SearchLinkRewrite): the field shows [text] and the keyboard goes.
final class SearchLinkRewrite {
  const SearchLinkRewrite(this.serial, this.text);

  final int serial;
  final String text;
}

/// A link on the service being searched opens its page instead of searching
/// (Android LibrarySearchNavigation): an album (a song's, for a song link),
/// an artist or a playlist.
enum SearchLinkTarget { album, artist, playlist }

final class SearchLinkNavigation {
  const SearchLinkNavigation(this.serial, this.target, this.id);

  final int serial;
  final SearchLinkTarget target;
  final MediaId id;
}

/// What a search chip lists, and the [query] it answers (Android
/// LibrarySearchRows). [results] null: the service hasn't answered it (or failed).
final class LibrarySearchRows {
  const LibrarySearchRows({
    this.query = '',
    this.results,
    this.memories = MemorySearchMatches.empty,
    this.answersTyped = true,
  });

  final String query;
  final SearchResults? results;
  final MemorySearchMatches memories;

  /// [query] is the one typed now, so finding nothing is an answer.
  final bool answersTyped;
}

/// Library search state, separate from the Library lists so typing never
/// rebuilds them (Android search* fields of LibraryUiState).
final class LibrarySearchState {
  const LibrarySearchState({
    this.query = '',
    this.results,
    String? resultsQuery,
    this.resultsMemories,
    this.moreErrors = const {},
    this.isSearching = false,
    this.error,
    this.filter = LibrarySearchFilter.all,
    this.scope = LibrarySearchScope.library,
    this.capabilities = const {},
    this.membership = const {},
    this.adding = const {},
    this.feedback = const {},
    this.addFailures = const {},
    this.searched = '',
    this.memories = MemorySearchMatches.empty,
    this.ledger = MemorySearchSnapshot.empty,
    this.keyboardAway = false,
    this.pinnedBest,
    this.pinnedRelevantKeys = const {},
    this.linkRewrite,
    this.linkNavigation,
    this.unresolvedUrl,
  }) : resultsQuery = resultsQuery ?? query;

  /// Opened from a music link (Open in Yoin) already searching: the field
  /// doesn't take focus, so the keyboard leaves the results in view.
  final bool keyboardAway;

  /// A music link's search: the item it names, pinned as the best result,
  /// and the matches kept in All (OpenInMatcher.rankResults).
  final SearchPageBest? pinnedBest;
  final Set<String> pinnedRelevantKeys;

  /// The last link the field turned into keywords.
  final SearchLinkRewrite? linkRewrite;

  /// The last link that opened a page instead.
  final SearchLinkNavigation? linkNavigation;

  /// A link nothing could be read off (Open in Yoin): the empty search offers it in the browser.
  final String? unresolvedUrl;

  final String query;

  /// The query [memories] answer (trimmed); [query] runs ahead of it while typing.
  final String searched;

  /// The listener's notes and memories [searched] met, every account's
  /// (#Yoin:#18). Local: they land before the service answers.
  final MemorySearchMatches memories;

  /// The ledger they came from: the memories kept on the returned albums are read from it.
  final MemorySearchSnapshot ledger;

  /// null = nothing searched yet (or cleared, or the last search failed).
  final SearchResults? results;

  /// The query [results] answer (trimmed): they stay on show until [query]'s own answer.
  final String resultsQuery;

  /// [resultsQuery]'s notes and memories, once [memories] are the next
  /// query's: they stay beside its rows. Null: [memories] are still those.
  final MemorySearchMatches? resultsMemories;

  /// Why a type's next page couldn't be read: said at the end of its list.
  final Map<LibrarySearchFilter, Object> moreErrors;

  /// The rows of All and the service's types. Those the last query found stay
  /// until the typed one has its answer; with none to keep, the notes and
  /// memories show ahead of the service, as [memoryRows].
  LibrarySearchRows get rows {
    final results = this.results;
    final kept = resultsMemories ?? memories;
    if (results != null && (resultsQuery == query.trim() || !results.isEmpty || !kept.isEmpty)) {
      return LibrarySearchRows(query: resultsQuery, results: results, memories: kept);
    }
    return LibrarySearchRows(query: searched, memories: memories, answersTyped: searched == query.trim());
  }

  /// The Memories chip's rows: from the device, so they change as soon as the typed query's are read, found or not.
  LibrarySearchRows get memoryRows {
    final typed = query.trim();
    // Typed back to the query the service's rows still answer.
    if (searched != typed && results != null && resultsQuery == typed) {
      return LibrarySearchRows(query: typed, results: results, memories: resultsMemories ?? memories);
    }
    return LibrarySearchRows(
      query: searched,
      results: resultsQuery == searched ? results : null,
      memories: memories,
      answersTyped: searched == typed,
    );
  }
  final bool isSearching;
  final Object? error;
  final LibrarySearchFilter filter;
  final LibrarySearchScope scope;

  /// The account in use's capabilities: which scopes, chips and buttons show.
  final Set<Capability> capabilities;

  /// Catalogue songs' place in the library, as far as it has been asked.
  final Map<MediaId, LibraryMembership> membership;

  /// Songs whose Add to library is on its way.
  final Set<MediaId> adding;

  /// The line under a song after its Add to library.
  final Map<MediaId, LibraryAddFeedback> feedback;

  /// What a failed Add to library threw: its line says why (Android toUserMessage).
  final Map<MediaId, Object> addFailures;

  static const empty = LibrarySearchState();

  /// The catalogue scope's chip is offered (Android canSearchAppleMusicCatalog).
  bool get canSearchCatalog => capabilities.contains(Capability.catalogSearch);

  /// Catalogue song rows carry Add to library (Android canAddToLibrary).
  bool get canAddToLibrary => capabilities.contains(Capability.libraryAdd);

  List<LibrarySearchFilter> get filters => searchFiltersFor(capabilities, scope);

  LibrarySearchState copyWith({
    String? query,
    SearchResults? results,
    String? resultsQuery,
    MemorySearchMatches? resultsMemories,
    Map<LibrarySearchFilter, Object>? moreErrors,
    bool clearResults = false,
    bool? isSearching,
    Object? error,
    bool clearError = false,
    LibrarySearchFilter? filter,
    LibrarySearchScope? scope,
    Set<Capability>? capabilities,
    Map<MediaId, LibraryMembership>? membership,
    Set<MediaId>? adding,
    Map<MediaId, LibraryAddFeedback>? feedback,
    Map<MediaId, Object>? addFailures,
    String? searched,
    MemorySearchMatches? memories,
    MemorySearchSnapshot? ledger,
    bool? keyboardAway,
    SearchPageBest? pinnedBest,
    Set<String>? pinnedRelevantKeys,
    bool clearPins = false,
    SearchLinkRewrite? linkRewrite,
    SearchLinkNavigation? linkNavigation,
    String? unresolvedUrl,
    bool clearUnresolvedUrl = false,
  }) => LibrarySearchState(
    query: query ?? this.query,
    results: clearResults ? null : (results ?? this.results),
    resultsQuery: clearResults ? '' : (resultsQuery ?? this.resultsQuery),
    // New rows come with their own memories: [memories], unless said.
    resultsMemories: clearResults ? null : (resultsMemories ?? (results != null ? null : this.resultsMemories)),
    moreErrors: clearResults ? const {} : (moreErrors ?? (results != null ? const {} : this.moreErrors)),
    isSearching: isSearching ?? this.isSearching,
    error: clearError ? null : (error ?? this.error),
    filter: filter ?? this.filter,
    scope: scope ?? this.scope,
    capabilities: capabilities ?? this.capabilities,
    membership: membership ?? this.membership,
    adding: adding ?? this.adding,
    feedback: feedback ?? this.feedback,
    addFailures: addFailures ?? this.addFailures,
    searched: searched ?? this.searched,
    memories: memories ?? this.memories,
    ledger: ledger ?? this.ledger,
    keyboardAway: keyboardAway ?? this.keyboardAway,
    // [clearPins] takes the old ones away; new ones may come with it.
    pinnedBest: pinnedBest ?? (clearPins ? null : this.pinnedBest),
    pinnedRelevantKeys: pinnedRelevantKeys ?? (clearPins ? const {} : this.pinnedRelevantKeys),
    linkRewrite: linkRewrite ?? this.linkRewrite,
    linkNavigation: linkNavigation ?? this.linkNavigation,
    unresolvedUrl: clearUnresolvedUrl ? null : (unresolvedUrl ?? this.unresolvedUrl),
  );
}

/// search3 after a 300 ms debounce, distinct, latest wins (Android
/// observeSearch, SEARCH_DEBOUNCE_MS).
class LibrarySearchNotifier extends Notifier<LibrarySearchState> {
  static const debounce = Duration(milliseconds: 300);

  /// Catalogue songs whose library membership is asked at once (Android Semaphore(3)).
  static const membershipReads = 3;

  /// Songs whose membership is asked per search: the All list's songs.
  static const membershipRows = 40;

  Timer? _timer;
  int _token = 0;
  int _generation = 0;
  MusicSource? _source;
  int _linkSerial = 0;

  /// What a music link named, for the search of [query] it became: ranks its results (OpenInSearchHint).
  ({String query, MusicLinkMetadata metadata})? _hint;

  @override
  LibrarySearchState build() {
    // The value alone: an account being read again is still the account in use.
    final source = ref.watch(activeSourceProvider.select((s) => s.value));
    final before = stateOrNull;
    final sameSource = identical(source, _source);
    _source = source;
    ref.onDispose(() => _timer?.cancel());
    // An album went in whole: its songs on show are in the library too.
    ref.listen(libraryRevisionProvider, (_, next) {
      final there = next.songs.where(state.membership.containsKey);
      if (there.isEmpty) return;
      state = state.copyWith(
        membership: {...state.membership, for (final id in there) id: LibraryMembership.added},
      );
    });
    if (before != null && sameSource) return before;
    _generation++;
    _timer?.cancel();
    _token++;
    final capabilities = source?.capabilities ?? const <Capability>{};
    final query = before?.query.trim() ?? '';
    if (before == null || query.isEmpty) return LibrarySearchState(capabilities: capabilities);
    // Another account in use while something is typed (one of its notes opened from here): the words stay,
    // and are searched again in it.
    final next = LibrarySearchState(
      query: before.query,
      resultsQuery: '',
      isSearching: true,
      scope: capabilities.contains(Capability.catalogSearch) ? before.scope : LibrarySearchScope.library,
      capabilities: capabilities,
      keyboardAway: before.keyboardAway,
      linkRewrite: before.linkRewrite,
      linkNavigation: before.linkNavigation,
    );
    final token = _token;
    Future.microtask(() {
      if (ref.mounted && token == _token) unawaited(_run(query));
    });
    return next.copyWith(filter: next.filters.contains(before.filter) ? before.filter : LibrarySearchFilter.all);
  }

  /// The field changed. A blank query clears the results at once; any other
  /// keeps the last rows on show until its own answer lands (Android updateSearchQuery).
  void search(String query) {
    final trimmed = query.trim();
    final typed = trimmed != state.query.trim();
    if (_hint?.query != trimmed) _hint = null;
    if (trimmed.isEmpty) {
      _timer?.cancel();
      _token++;
      state = state.copyWith(
        query: query,
        clearResults: true,
        isSearching: false,
        clearError: true,
        searched: '',
        memories: MemorySearchMatches.empty,
        clearPins: true,
      );
      return;
    }
    final answered = state.results != null && state.resultsQuery == trimmed;
    if (!typed && (answered || state.isSearching)) {
      // The same words (a space after them): their answer is here, or on its way.
      state = state.copyWith(query: query);
      return;
    }
    // Other words: whatever was being asked is no answer to them, even if they are the last ones asked
    // (edited and restored before the typing pause was over).
    _timer?.cancel();
    _token++;
    state = state.copyWith(query: query, isSearching: !answered, clearError: true, clearUnresolvedUrl: true);
    // Typed back to the words the rows on show answer: nothing to wait for.
    if (answered) return;
    _timer = Timer(debounce, () => _run(trimmed));
  }

  /// The keyboard's Search (Android submitSearch): at once, and a music link
  /// anywhere in the text is read, not only a field holding just the link.
  void submit(String query) {
    _timer?.cancel();
    final trimmed = query.trim();
    if (trimmed.isEmpty) return;
    state = state.copyWith(query: query);
    unawaited(_run(trimmed, immediate: true));
  }

  /// Which opening of the search the state belongs to: an Open in Yoin
  /// search starts a new one, so a search surface still leaving clears only its own.
  int get session => _session;
  int _session = 0;

  /// [clear], unless the state has since been opened anew ([openWith]).
  void clearSession(int session) {
    if (session == _session) clear();
  }

  /// Search opened by Open in Yoin (Android openSearchShortcut): [query]
  /// searched at once in the catalogue where the account has one, else its
  /// library; [hint] ranks the results; an empty [query] with
  /// [unresolvedUrl] offers the link in the browser. The keyboard stays away.
  void openWith(String query, {MusicLinkMetadata? hint, String? unresolvedUrl}) {
    _session++;
    _timer?.cancel();
    _token++;
    final trimmed = query.trim();
    _hint = hint != null && trimmed.isNotEmpty ? (query: trimmed, metadata: hint) : null;
    final scope = state.canSearchCatalog ? LibrarySearchScope.catalog : LibrarySearchScope.library;
    final next = LibrarySearchState(
      capabilities: state.capabilities,
      query: query,
      resultsQuery: '',
      scope: scope,
      keyboardAway: trimmed.isNotEmpty,
      unresolvedUrl: trimmed.isEmpty ? unresolvedUrl : null,
    );
    state = next.copyWith(filter: next.filters.contains(next.filter) ? next.filter : LibrarySearchFilter.all);
    if (trimmed.isNotEmpty) unawaited(_run(trimmed, immediate: true));
  }

  /// The error state's Retry.
  Future<void> retry() => _run(state.query.trim());

  void setFilter(LibrarySearchFilter filter) => state = state.copyWith(filter: filter);

  /// Library ⇄ the catalogue (Android selectSearchScope): the results go, the
  /// query is searched again where asked, and a type chip the new scope
  /// doesn't offer falls back to All.
  void setScope(LibrarySearchScope scope) {
    if (scope == state.scope) return;
    if (scope == LibrarySearchScope.catalog && !state.canSearchCatalog) return;
    _timer?.cancel();
    _token++;
    final next = state.copyWith(
      scope: scope,
      // The notes and memories are the same in either.
      clearResults: true,
      isSearching: state.query.trim().isNotEmpty,
      clearError: true,
      clearPins: true,
      clearUnresolvedUrl: true,
    );
    state = next.copyWith(filter: next.filters.contains(next.filter) ? next.filter : LibrarySearchFilter.all);
    final query = state.query.trim();
    if (query.isNotEmpty) unawaited(_run(query));
  }

  /// Collapsing the surface clears the query, the filter and the scope.
  void clear() {
    _timer?.cancel();
    _token++;
    _hint = null;
    state = LibrarySearchState(capabilities: state.capabilities);
  }

  Future<void> _run(String query, {bool immediate = false}) async {
    if (query.isEmpty) return;
    final token = ++_token;
    final scope = state.scope;
    state = state.copyWith(isSearching: true, clearError: true);
    if (await _handleMusicLink(query, immediate: immediate, token: token)) return;
    if (!ref.mounted || token != _token) return;
    // Read from the device, and in before the service's answer or failure is told.
    final ledger = _searchLedger(query, token);
    try {
      final source = await ref.read(activeSourceProvider.future);
      if (!ref.mounted || token != _token) return;
      // No account: Search failed, not a connectivity line.
      if (source == null) throw StateError('No account');
      final raw = await _searchIn(source, scope, query);
      if (!ref.mounted || token != _token) return;
      final hint = _hint?.query == query ? _hint!.metadata : null;
      final codes = source.trackCodes;
      String? isrcOf(Track t) => codes?.isrcOf(t.id);
      var ranking = OpenInMatcher.rankResults(hint, raw, isrcOf: isrcOf);
      // A link's song whose "title artist" met only covers: its title alone, on the catalogue (the
      // artist written in another script on this storefront).
      if (hint != null && ranking.pinnedBest == null && scope == LibrarySearchScope.catalog) {
        final titleOnly = OpenInMatcher.titleKeyword(hint);
        if (titleOnly != null && titleOnly.toLowerCase() != query.toLowerCase()) {
          List<Track> extra;
          try {
            extra = (await _searchIn(source, scope, titleOnly)).tracks;
          } catch (_) {
            extra = const [];
          }
          if (!ref.mounted || token != _token) return;
          if (extra.isNotEmpty) {
            final seen = {for (final t in raw.tracks) t.id};
            final merged = SearchResults(
              tracks: [...raw.tracks, ...extra.where((t) => !seen.contains(t.id))],
              albums: raw.albums,
              artists: raw.artists,
              playlists: raw.playlists,
            );
            ranking = OpenInMatcher.rankResults(hint, merged, isrcOf: isrcOf);
          }
        }
      }
      final results = ranking.results;
      await ledger;
      if (!ref.mounted || token != _token) return;
      _newRows(raw.next);
      state = state.copyWith(
        results: results,
        resultsQuery: query,
        isSearching: false,
        pinnedBest: ranking.pinnedBest,
        pinnedRelevantKeys: ranking.relevantKeys,
        // Another link's go, also where this one pins nothing.
        clearPins: true,
      );
      if (scope == LibrarySearchScope.catalog) unawaited(_readMembership(source, results.tracks, _rowsSerial));
    } catch (error) {
      await ledger;
      if (!ref.mounted || token != _token) return;
      state = state.copyWith(isSearching: false, error: error, clearResults: true, clearPins: true);
    }
  }

  /// A service with a catalogue searches it only when asked; its library has a search of its own.
  Future<SearchResults> _searchIn(MusicSource source, LibrarySearchScope scope, String query) {
    final collection = source.libraryCollection;
    return scope == LibrarySearchScope.library &&
            source.capabilities.contains(Capability.catalogSearch) &&
            collection != null
        ? collection.searchLibrary(query)
        : source.library.search(query);
  }

  /// A music link in the field (Android handleMusicLinkSearch): one on the
  /// service being searched opens its page; any other becomes readable
  /// keywords (what it names, else its URL slug), searched at once in the
  /// catalogue where there is one. [immediate] (the keyboard's Search, Open
  /// in Yoin) finds a link anywhere in the text. True when the link took the search over.
  Future<bool> _handleMusicLink(String query, {required bool immediate, required int token}) async {
    final parsed = MusicLinkParser.parse(query) ?? (immediate ? MusicLinkParser.findFirst(query) : null);
    if (parsed == null) return false;
    final lookup = ref.read(musicLinkLookupProvider);
    MusicLink? resolved;
    try {
      resolved = await lookup.resolve(parsed);
    } catch (_) {
      resolved = null;
    }
    resolved ??= parsed.needsRedirectResolution ? null : parsed;
    if (resolved == null) return false;
    bool current() => ref.mounted && token == _token && state.query.trim() == query;
    if (!current()) return true;
    final source = await ref.read(activeSourceProvider.future);
    if (!current()) return true;
    final linkProvider = OpenInRouting.providerOf(resolved.service);
    if (source != null && linkProvider != null && linkProvider == source.provider) {
      final navigation = await _linkNavigation(source, linkProvider, resolved);
      if (!current()) return true;
      if (navigation != null) {
        _hint = null;
        state = state.copyWith(
          query: '',
          clearResults: true,
          isSearching: false,
          searched: '',
          memories: MemorySearchMatches.empty,
          clearPins: true,
          linkNavigation: SearchLinkNavigation(++_linkSerial, navigation.$1, navigation.$2),
        );
        return true;
      }
    }
    MusicLinkMetadata? metadata;
    try {
      metadata = await lookup.metadata(resolved);
    } catch (_) {
      metadata = null;
    }
    if (!current()) return true;
    final keyword = OpenInMatcher.searchKeyword(metadata) ?? OpenInMatcher.offlineKeywordFromLink(resolved);
    // Nothing to search for: the link's text is searched as it is.
    if (keyword == null) return false;
    final scope = state.scope == LibrarySearchScope.library && state.canSearchCatalog
        ? LibrarySearchScope.catalog
        : state.scope;
    _hint = metadata == null ? null : (query: keyword, metadata: metadata);
    final next = state.copyWith(
      query: keyword,
      scope: scope,
      keyboardAway: true,
      linkRewrite: keyword == query ? null : SearchLinkRewrite(++_linkSerial, keyword),
    );
    state = next.copyWith(filter: next.filters.contains(next.filter) ? next.filter : LibrarySearchFilter.all);
    unawaited(_run(keyword));
    return true;
  }

  /// The page a link on the service being searched opens: a song's album (Android resolveDirectSearchNavigation).
  Future<(SearchLinkTarget, MediaId)?> _linkNavigation(MusicSource source, String provider, MusicLink link) async {
    final id = MediaId(provider, link.id);
    switch (link.kind) {
      case MusicLinkKind.album:
        return (SearchLinkTarget.album, id);
      case MusicLinkKind.artist:
        return (SearchLinkTarget.artist, id);
      case MusicLinkKind.playlist:
        return (SearchLinkTarget.playlist, id);
      case MusicLinkKind.track:
        Track? track;
        try {
          track = await source.trackLookup?.getTrack(id);
        } catch (_) {
          track = null;
        }
        final album = track?.albumId;
        return album == null ? null : (SearchLinkTarget.album, album);
      case MusicLinkKind.shortLink:
        return null;
    }
  }

  /// The ledger's answer for [query], every account's (Android
  /// searchMemories): local, so it lands before the service's.
  Future<void> _searchLedger(String query, int token) async {
    MemorySearchSnapshot ledger;
    try {
      ledger = await ref.read(memorySearchPortProvider).read();
    } catch (_) {
      ledger = MemorySearchSnapshot.empty;
    }
    if (!ref.mounted || token != _token) return;
    state = state.copyWith(
      memories: ledger.search(query),
      searched: query,
      ledger: ledger,
      // Another query's rows are still on show: its notes and memories stay beside them.
      resultsMemories: state.results == null || state.resultsQuery == query
          ? null
          : (state.resultsMemories ?? state.memories),
    );
  }

  /// Which answer the rows on show are: a new one lands as another. Typing on, or back, leaves them as they are,
  /// and with them where they go on and what is still being read about them.
  int _rowsSerial = 0;

  /// Where each type of the rows on show goes on (null: no more).
  Map<LibrarySearchFilter, int?> _moreFrom = const {};

  /// The last page read of each type: a service that answers it again doesn't page.
  final _lastPages = <LibrarySearchFilter, List<MediaId>>{};
  final _loadingMore = <LibrarySearchFilter>{};

  /// Pages of nothing but rows already shown that are read past, before the list is taken to have ended.
  static const repeatedPages = 4;

  /// Whether the rows of [serial] are still those on show.
  bool _onShow(int serial) => ref.mounted && serial == _rowsSerial && state.results != null;

  /// A new answer's rows are on show from here on.
  void _newRows(SearchNext next) {
    _rowsSerial++;
    _moreFrom = {
      LibrarySearchFilter.songs: next.songs,
      LibrarySearchFilter.albums: next.albums,
      LibrarySearchFilter.artists: next.artists,
      LibrarySearchFilter.playlists: next.playlists,
    };
    _lastPages.clear();
    _loadingMore.clear();
  }

  /// The chosen type's next page, added after the rows on show. One that can't be read leaves them, and says so
  /// at their end ([LibrarySearchState.moreErrors]), and is asked for again only by [retry].
  Future<void> loadMore({bool retry = false}) async {
    final filter = state.filter;
    final type = switch (filter) {
      LibrarySearchFilter.songs => SearchMoreType.songs,
      LibrarySearchFilter.albums => SearchMoreType.albums,
      LibrarySearchFilter.artists => SearchMoreType.artists,
      LibrarySearchFilter.playlists => SearchMoreType.playlists,
      LibrarySearchFilter.all || LibrarySearchFilter.memories => null,
    };
    if (type == null || state.results == null || state.isSearching || state.resultsQuery != state.query.trim()) return;
    if (_loadingMore.contains(filter) || _moreFrom[filter] == null) return;
    if (!retry && state.moreErrors.containsKey(filter)) return;
    final source = _source;
    final pages = switch (source?.library) {
      final MusicSearchPages p => p,
      _ => null,
    };
    if (source == null || pages == null) return;
    final serial = _rowsSerial;
    final query = state.resultsQuery;
    final savedLibrary =
        state.scope == LibrarySearchScope.library && source.capabilities.contains(Capability.catalogSearch);
    _loadingMore.add(filter);
    if (state.moreErrors.containsKey(filter)) {
      state = state.copyWith(moreErrors: {...state.moreErrors}..remove(filter));
    }
    try {
      for (var read = 1; ; read++) {
        final offset = _moreFrom[filter];
        if (offset == null) return;
        final page = await pages.searchMore(query, type, offset: offset, savedLibrary: savedLibrary);
        if (!_onShow(serial)) return;
        final ids = switch (type) {
          SearchMoreType.songs => [for (final t in page.results.tracks) t.id],
          SearchMoreType.albums => [for (final a in page.results.albums) a.id],
          SearchMoreType.artists => [for (final a in page.results.artists) a.id],
          SearchMoreType.playlists => [for (final p in page.results.playlists) p.id],
        };
        final repeated = ids.isNotEmpty && listEquals(ids, _lastPages[filter]);
        _lastPages[filter] = ids;
        final added = _addPage(page.results);
        _moreFrom[filter] = repeated || (!added && read >= repeatedPages) ? null : page.next;
        if (!added) continue;
        if (state.scope == LibrarySearchScope.catalog && page.results.tracks.isNotEmpty) {
          unawaited(_readMembership(source, page.results.tracks, serial));
        }
        return;
      }
    } catch (error) {
      if (_onShow(serial)) state = state.copyWith(moreErrors: {...state.moreErrors, filter: error});
    } finally {
      if (serial == _rowsSerial) _loadingMore.remove(filter);
    }
  }

  /// [more]'s rows after those on show, each once; false when all of them already were.
  bool _addPage(SearchResults more) {
    final now = state.results!;
    var any = false;
    List<T> joined<T>(List<T> rows, List<T> more, MediaId Function(T) idOf) {
      final seen = {for (final r in rows) idOf(r)};
      final added = [
        for (final m in more)
          if (seen.add(idOf(m))) m,
      ];
      if (added.isEmpty) return rows;
      any = true;
      return [...rows, ...added];
    }

    final results = SearchResults(
      tracks: joined(now.tracks, more.tracks, (t) => t.id),
      albums: joined(now.albums, more.albums, (a) => a.id),
      artists: joined(now.artists, more.artists, (a) => a.id),
      playlists: joined(now.playlists, more.playlists, (p) => p.id),
    );
    // The same answer's rows, so the same notes and memories beside them.
    if (any) {
      state = state.copyWith(results: results, resultsMemories: state.resultsMemories, moreErrors: state.moreErrors);
    }
    return any;
  }

  /// Asks the library about the shown catalogue songs, a few at a time
  /// (Android observeSearchLibraryMembership). An answer that fails says nothing.
  Future<void> _readMembership(MusicSource source, List<Track> tracks, int serial) async {
    final adds = source.libraryAdds;
    if (adds == null) return;
    final ids = {
      for (final t in tracks.take(membershipRows))
        if (!state.membership.containsKey(t.id)) t.id,
    }.toList();
    var next = 0;
    Future<void> worker() async {
      while (next < ids.length) {
        final id = ids[next++];
        LibraryMembership answer;
        try {
          answer = await adds.libraryMembership(id);
        } catch (_) {
          continue;
        }
        // As long as the songs are on show, whatever is typed meanwhile.
        if (!_onShow(serial)) return;
        state = state.copyWith(membership: {...state.membership, id: answer});
      }
    }

    await Future.wait([for (var i = 0; i < membershipReads; i++) worker()]);
  }

  /// Add to library on a catalogue song (Android addSongToLibrary): the row
  /// works while it runs, then says Added, Waiting for Apple Music (a later
  /// tap asks again without posting twice), or that it couldn't. Once added,
  /// it stays added.
  Future<void> addToLibrary(Track track) async {
    final id = track.id;
    if (!state.canAddToLibrary || state.adding.contains(id)) return;
    if (state.membership[id] == LibraryMembership.added) return;
    final generation = _generation;
    final source = await ref.read(activeSourceProvider.future);
    final adds = source?.libraryAdds;
    if (adds == null || !ref.mounted || generation != _generation) return;
    state = state.copyWith(adding: {...state.adding, id}, feedback: {...state.feedback}..remove(id));
    LibraryMembership? result;
    Object? failure;
    try {
      result = await adds.addToLibrary(id);
    } catch (e) {
      result = null;
      failure = e;
    }
    // Another account in use meanwhile: its search starts over, nothing to say here.
    if (!ref.mounted || generation != _generation) return;
    state = state.copyWith(
      adding: {...state.adding}..remove(id),
      membership: result == null ? state.membership : {...state.membership, id: result},
      addFailures: failure == null ? ({...state.addFailures}..remove(id)) : {...state.addFailures, id: failure},
      feedback: {
        ...state.feedback,
        id: switch (result) {
          LibraryMembership.added => LibraryAddFeedback.added,
          LibraryMembership.pending => LibraryAddFeedback.pending,
          _ => LibraryAddFeedback.failed,
        },
      },
    );
  }
}

final librarySearchProvider = NotifierProvider<LibrarySearchNotifier, LibrarySearchState>(LibrarySearchNotifier.new);

/// The @ picker (YOI-94, Android ui/notes/editor/MentionPicker.kt +
/// MentionPickerSource.kt; owner: "why not just reuse the Library search? Why
/// build a separate UI for it?"): typing `@` in a note opens the Library
/// search itself — its field, its type chips, its tiles and rows — as a sheet
/// over the editor, and a tapped result is mentioned instead of opened. Above
/// the chips, every account on this device: another one's library can be
/// searched and its song mentioned without leaving the account in use (the
/// mention names that account, `acc`, so it resolves to it later). A blank
/// query lists what the account played lately, the song playing first.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../app/providers.dart';
import '../../data/memory/memory_store.dart';
import '../../data/model/model.dart';
import '../../data/notes/note_markup.dart';
import '../../data/search/search_filter.dart';
import '../../data/source/music_source.dart';
import '../../desktop/desktop_layout.dart' show DesktopShellScope;
import '../../library/library_cells.dart';
import '../../library/library_grid_anchor.dart';
import '../../library/library_search.dart';
import '../../library/library_search_tiles.dart';
import '../../library/library_search_view.dart';
import '../../library/library_sort.dart';
import '../../memories/memories_ui_state.dart';
import '../../playback/playback_controller.dart';
import '../../settings/account_identity.dart';
import '../../theme/tokens.dart';
import '../../ui/component/expressive_segment_chip.dart';
import '../note_mentions.dart';
import '../notes_strings.dart';

/// The picker's type chips: Library's, less what a note can't name
/// (playlists) or search here (memories).
const List<LibrarySearchFilter> mentionPickerFilters = [
  LibrarySearchFilter.all,
  LibrarySearchFilter.songs,
  LibrarySearchFilter.albums,
  LibrarySearchFilter.artists,
];

/// One account the picker offers: its face, and its key as every device knows it (null when not known).
@immutable
final class MentionPickerAccount {
  const MentionPickerAccount({required this.face, this.key, this.isActive = false});

  final MemoryOtherProfile face;
  final String? key;
  final bool isActive;

  String get profileId => face.id;
}

/// What the @ picker searches.
abstract interface class MentionPickerSource {
  /// The accounts the picker offers (usable ones), the one in use flagged.
  Future<List<MentionPickerAccount>> accounts();

  /// [profileId]'s results for [query] as Library search lists them (no
  /// playlists: a note can't name one), every cover one the app can draw. A
  /// blank [query]: what the account played lately, the song playing first
  /// for the account in use. Throws when the account can't be searched.
  Future<SearchResults> search(String profileId, String query);
}

/// No accounts (previews).
final class NoMentionPicker implements MentionPickerSource {
  const NoMentionPicker();

  @override
  Future<List<MentionPickerAccount>> accounts() async => const [];

  @override
  Future<SearchResults> search(String profileId, String query) async => const SearchResults();
}

/// The app's accounts: the one in use searched through its source, another
/// through a short-lived one built for it (the app stays on the account in use).
final class AppMentionPickerSource implements MentionPickerSource {
  AppMentionPickerSource(this._ref, {Track? Function()? nowPlaying}) : _nowPlaying = nowPlaying;

  final Ref _ref;
  final Track? Function()? _nowPlaying;

  static const recentLimit = 40;
  static const searchTimeout = Duration(seconds: 10);

  @override
  Future<List<MentionPickerAccount>> accounts() async {
    final device = await _ref.read(mentionAccountsProvider.future);
    return [
      for (final a in device.all)
        if (device.faces[a.profileId] case final face?)
          MentionPickerAccount(face: face, key: a.key, isActive: a.profileId == device.current?.profileId),
    ];
  }

  @override
  Future<SearchResults> search(String profileId, String query) async {
    final q = query.trim();
    if (q.isEmpty) return _recent(profileId);
    final found = await _withSource(profileId, (source, borrowed) async {
      final raw = await source.library.search(q).timeout(searchTimeout);
      return borrowed ? withCoverUrls(raw, source) : _withoutPlaylists(raw);
    });
    if (found == null) throw StateError('No source for the account');
    return found;
  }

  /// What [profileId] played lately (its plays in Yoin), the song playing first for the account in use.
  Future<SearchResults> _recent(String profileId) async {
    final active = (await _ref.read(profileRepositoryProvider).activeProfile())?.id == profileId;
    final plays = [...await MemoryStore.shared(_ref.read(keyValueStoreProvider), profileId).trackPlays()]
      ..sort((a, b) => b.lastPlayedAt.compareTo(a.lastPlayedAt));
    final current = active ? _current() : null;
    final seen = <MediaId>{};
    final tracks = [
      for (final t in [
        ?current,
        for (final p in plays.take(recentLimit))
          if (p.title.trim().isNotEmpty)
            Track(
              id: p.trackId,
              title: p.title,
              artist: p.artist.trim().isEmpty ? null : p.artist,
              album: p.album.trim().isEmpty ? null : p.album,
              albumId: p.albumId,
              coverArt: CoverRef.fromStorageKey(p.coverArtKey),
              durationSec: p.durationSec,
            ),
      ])
        if (seen.add(t.id)) t,
    ];
    final albumIds = <MediaId>{};
    final albums = [
      for (final t in tracks)
        if (t.albumId case final id? when (t.album ?? '').trim().isNotEmpty && albumIds.add(id))
          Album(id: id, name: t.album!, artist: t.artist, artistId: t.artistId, coverArt: t.coverArt),
    ];
    final artistId = current?.artistId;
    final artistName = current?.artist;
    final results = SearchResults(
      tracks: tracks,
      albums: albums,
      artists: [
        if (artistId != null && artistName != null && artistName.trim().isNotEmpty)
          Artist(id: artistId, name: artistName),
      ],
    );
    if (active) return results;
    return await _withSource(profileId, (source, _) async => withCoverUrls(results, source)) ?? results;
  }

  Track? _current() {
    try {
      return (_nowPlaying ?? () => _ref.read(playbackControllerProvider).current)();
    } catch (_) {
      return null;
    }
  }

  /// Runs [block] with [profileId]'s source: the account in use's, else one
  /// built for it and let go after ([borrowed]). Null when there is none.
  Future<T?> _withSource<T>(String profileId, Future<T> Function(MusicSource source, bool borrowed) block) async {
    final repo = _ref.read(profileRepositoryProvider);
    if ((await repo.activeProfile())?.id == profileId) {
      final source = await _ref.read(activeSourceProvider.future);
      return source == null ? null : await block(source, false);
    }
    final credentials = await repo.credentials(profileId);
    if (credentials == null) return null;
    final source = _ref.read(musicSourceFactoryProvider)(credentials);
    try {
      return await block(source, true);
    } finally {
      source.dispose();
    }
  }

  static SearchResults _withoutPlaylists(SearchResults r) =>
      r.playlists.isEmpty ? r : SearchResults(tracks: r.tracks, albums: r.albums, artists: r.artists);

  /// [results] with every cover a URL [source] resolved (and no playlists):
  /// they outlive a borrowed source, and the app draws them as they are.
  static SearchResults withCoverUrls(SearchResults results, MusicSource source) {
    CoverRef? url(CoverRef? cover) {
      if (cover is! CoverSourceRelative) return cover;
      final resolved = source.resolveCoverUrl(cover, size: libraryCoverRequestSize);
      return resolved == null ? null : CoverUrl(resolved);
    }

    return SearchResults(
      tracks: [
        for (final t in results.tracks)
          // A song with no cover of its own shows its album's (LibrarySongRow).
          t.copyWith(coverArt: url(t.coverArt ?? (t.albumId == null ? null : CoverSourceRelative(t.albumId!.rawId)))),
      ],
      albums: [for (final a in results.albums) a.copyWith(coverArt: url(a.coverArt))],
      artists: [for (final a in results.artists) a.copyWith(coverArt: url(a.coverArt))],
    );
  }
}

/// Where editors' @ pickers search: the app's accounts.
final mentionPickerSourceProvider = Provider<MentionPickerSource>((ref) => AppMentionPickerSource(ref));

/// The mention a pick writes; [account]: the key of the account it came from. Null when [id] can't be named.
NoteMention? mentionPickOf(
  MentionKind kind,
  MediaId id,
  String title, {
  String? artist,
  String? album,
  String? account,
}) {
  if (id.rawId.isEmpty || !NoteMention.isValidProvider(id.provider)) return null;
  return NoteMention(
    kind: kind,
    provider: id.provider,
    id: id.rawId,
    title: title.trim().isEmpty ? id.rawId : title,
    artist: kind != MentionKind.artist && artist != null && artist.trim().isNotEmpty ? artist : null,
    album: kind == MentionKind.track && album != null && album.trim().isNotEmpty ? album : null,
    account: account != null && account.trim().isNotEmpty ? account : null,
  );
}

/// The page left showing above the picker in the desktop shell, and M3's sheet width.
const double _desktopTopGap = 48;
const double _desktopMaxWidth = 640;

/// In the desktop shell the sheet stops short of its pane's top: filling the rounded pane, its own rounder corners let
/// the scrim through as four dark slivers. Null (M3's own) elsewhere.
BoxConstraints? _desktopConstraints(BuildContext context) {
  if (!DesktopShellScope.read(context)) return null;
  final pane = Navigator.of(context).context.findRenderObject();
  if (pane is! RenderBox || !pane.hasSize) return null;
  return BoxConstraints(maxWidth: _desktopMaxWidth, maxHeight: math.max(0, pane.size.height - _desktopTopGap));
}

/// The @ picker as a full-height sheet over the editor; the pick (null: dismissed).
Future<NoteMention?> showMentionPicker(
  BuildContext context, {
  required String initialQuery,
  required MentionPickerSource source,
}) => showModalBottomSheet<NoteMention>(
  context: context,
  constraints: _desktopConstraints(context),
  useSafeArea: true,
  isScrollControlled: true,
  showDragHandle: true,
  backgroundColor: Theme.of(context).colorScheme.surfaceContainerHigh,
  builder: (context) => Padding(
    padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
    child: SizedBox(
      height: MediaQuery.sizeOf(context).height,
      child: MentionPicker(
        initialQuery: initialQuery,
        source: source,
        onPick: (mention) => Navigator.of(context).pop(mention),
      ),
    ),
  ),
);

/// What the picker lists now: whose, for which words, and how the search went.
@immutable
final class _Shown {
  const _Shown({this.profileId, this.query = '', this.results, this.searching = false, this.error});

  final String? profileId;
  final String query;
  final SearchResults? results;
  final bool searching;
  final Object? error;
}

/// The picker's page: Library search's field (starting with [initialQuery],
/// the words typed after the `@`), the accounts, Library's type chips, and
/// Library's results.
class MentionPicker extends StatefulWidget {
  const MentionPicker({super.key, required this.initialQuery, required this.source, required this.onPick});

  final String initialQuery;
  final MentionPickerSource source;
  final ValueChanged<NoteMention> onPick;

  static const debounce = Duration(milliseconds: 250);

  @override
  State<MentionPicker> createState() => _MentionPickerState();
}

class _MentionPickerState extends State<MentionPicker> {
  late final TextEditingController _field = TextEditingController.fromValue(
    TextEditingValue(
      text: widget.initialQuery,
      selection: TextSelection.collapsed(offset: widget.initialQuery.length),
    ),
  );
  final _scrolls = <LibrarySearchFilter, ScrollController>{};
  List<MentionPickerAccount> _accounts = const [];
  String? _chosen;
  LibrarySearchFilter _filter = LibrarySearchFilter.all;
  _Shown _shown = const _Shown(searching: true);
  Timer? _debounce;
  int _generation = 0;

  @override
  void initState() {
    super.initState();
    unawaited(_loadAccounts());
  }

  @override
  void dispose() {
    _debounce?.cancel();
    _field.dispose();
    for (final c in _scrolls.values) {
      c.dispose();
    }
    super.dispose();
  }

  Future<void> _loadAccounts() async {
    List<MentionPickerAccount> accounts;
    try {
      accounts = await widget.source.accounts();
    } catch (_) {
      accounts = const [];
    }
    if (!mounted) return;
    setState(() => _accounts = accounts);
    unawaited(_search());
  }

  /// The account searched: the one chosen, else the one in use.
  MentionPickerAccount? get _account {
    for (final a in _accounts) {
      if (a.profileId == _chosen) return a;
    }
    for (final a in _accounts) {
      if (a.isActive) return a;
    }
    return _accounts.firstOrNull;
  }

  void _onQuery(String _) {
    _debounce?.cancel();
    if (_field.text.trim().isEmpty) {
      unawaited(_search());
      return;
    }
    setState(
      () => _shown = _Shown(profileId: _shown.profileId, query: _shown.query, results: _shown.results, searching: true),
    );
    _debounce = Timer(MentionPicker.debounce, () => unawaited(_search()));
  }

  Future<void> _search() async {
    _debounce?.cancel();
    final generation = ++_generation;
    final account = _account;
    final query = _field.text.trim();
    if (account == null) {
      setState(() => _shown = _Shown(query: query, results: const SearchResults()));
      return;
    }
    setState(
      () => _shown = _Shown(
        profileId: _shown.profileId,
        query: _shown.query,
        results: _shown.results,
        searching: query.isNotEmpty,
      ),
    );
    _Shown next;
    try {
      next = _Shown(
        profileId: account.profileId,
        query: query,
        results: await widget.source.search(account.profileId, query),
      );
    } catch (error) {
      next = _Shown(profileId: account.profileId, query: query, error: query.isEmpty ? null : error);
    }
    if (!mounted || generation != _generation) return;
    for (final c in _scrolls.values) {
      if (c.hasClients) c.jumpTo(0);
    }
    setState(() => _shown = next);
  }

  void _choose(MentionPickerAccount account) {
    if (account.profileId == _account?.profileId) return;
    setState(() => _chosen = account.profileId);
    unawaited(_search());
  }

  /// A pick names the account its results came from.
  void _pick(NoteMention? Function(String? account) mentionFor) {
    String? key;
    for (final a in _accounts) {
      if (a.profileId == _shown.profileId) key = a.key;
    }
    final mention = mentionFor(key);
    if (mention != null) widget.onPick(mention);
  }

  void _pickTrack(Track t) => _pick(
    (key) => mentionPickOf(MentionKind.track, t.id, t.title ?? '', artist: t.artist, album: t.album, account: key),
  );

  void _pickAlbum(Album a) =>
      _pick((key) => mentionPickOf(MentionKind.album, a.id, a.name, artist: a.artist, account: key));

  void _pickArtist(Artist a) => _pick((key) => mentionPickOf(MentionKind.artist, a.id, a.name, account: key));

  ScrollController _scrollFor(LibrarySearchScope _, LibrarySearchFilter f) => _scrolls.putIfAbsent(
    f,
    () => switch (f) {
      LibrarySearchFilter.artists || LibrarySearchFilter.albums => LibraryGridScrollController(exact: true),
      _ => ScrollController(),
    },
  );

  late final LibrarySearchTaps _taps = LibrarySearchTaps(
    actions: (r) => SearchTileActions(
      onSong: _pickTrack,
      onSongLongPress: _pickTrack,
      onNote: (_, _) {},
      onAlbum: (album, _) => _pickAlbum(album),
      onLedgerAlbum: (_) {},
      onArtist: _pickArtist,
      onPlaylist: (_) {},
      onShowAll: (section) => setState(() => _filter = searchFilterFor(section)),
    ),
    onSong: (tracks, i) => _pickTrack(tracks[i]),
    onSongLongPress: _pickTrack,
    onItem: (_, item) {
      switch (item) {
        case LibraryAlbumItem(:final album):
          _pickAlbum(album);
        case LibraryArtistItem(:final artist):
          _pickArtist(artist);
        case LibraryPlaylistItem():
          break;
      }
    },
    onRetry: () => unawaited(_search()),
  );

  @override
  Widget build(BuildContext context) {
    final strings = NotesStrings.of(context);
    final text = Theme.of(context).textTheme;
    final colors = Theme.of(context).colorScheme;
    final shown = _shown;
    final account = _account;
    // What is listed, not what is typed: the songs played lately stay until the first words have their answer.
    final blank = shown.query.isEmpty;
    final results = shown.results;
    // Played lately has no best match to lead with: All lists its songs.
    final filter = blank && _filter == LibrarySearchFilter.all ? LibrarySearchFilter.songs : _filter;
    final state = LibrarySearchState(
      query: shown.query,
      searched: shown.query,
      results: results,
      isSearching: shown.searching && results == null,
      error: shown.error,
      filter: filter,
    );
    Widget body;
    if (blank && results != null && results.isEmpty) {
      body = Padding(
        padding: const EdgeInsets.symmetric(
          horizontal: NoteEditorTokens.pickerEmptyPadH,
          vertical: NoteEditorTokens.pickerEmptyPadV,
        ),
        child: Text(
          strings.mentionPickerTypeToSearch(account?.face.name ?? ''),
          style: text.bodyLarge!.copyWith(color: colors.onSurfaceVariant),
        ),
      );
    } else {
      body = LibrarySearchResults(state: state, taps: _taps, scrollFor: _scrollFor);
      if (blank && results != null) {
        body = Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            LibrarySectionHeader(strings.mentionPickerRecent),
            Expanded(child: body),
          ],
        );
      }
    }
    return Material(
      type: MaterialType.transparency,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          LibrarySearchFieldRow(
            controller: _field,
            hint: strings.mentionSearchHint,
            searching: shown.searching,
            hasQuery: _field.text.isNotEmpty,
            onChanged: _onQuery,
            onClear: () => _onQuery(''),
          ),
          if (_accounts.length > 1 && account != null)
            _AccountRow(accounts: _accounts, selected: account.profileId, onSelect: _choose),
          LibrarySearchFilterRow(
            filters: mentionPickerFilters,
            selected: _filter,
            onFilter: (f) => setState(() => _filter = f),
          ),
          Expanded(child: body),
        ],
      ),
    );
  }
}

/// Every account on this device, as chips: its mark and name; the one searched is selected.
class _AccountRow extends StatelessWidget {
  const _AccountRow({required this.accounts, required this.selected, required this.onSelect});

  final List<MentionPickerAccount> accounts;
  final String selected;
  final ValueChanged<MentionPickerAccount> onSelect;

  @override
  Widget build(BuildContext context) => SingleChildScrollView(
    scrollDirection: Axis.horizontal,
    padding: const EdgeInsets.only(
      left: NoteEditorTokens.pickerRowPadH,
      right: NoteEditorTokens.pickerRowPadH,
      top: NoteEditorTokens.pickerAccountsTop,
    ),
    child: Row(
      children: [
        for (final (i, account) in accounts.indexed) ...[
          if (i > 0) const SizedBox(width: LibraryTokens.chipGap),
          ExpressiveSegmentChip(
            key: ValueKey('mentionPickerAccount-${account.profileId}'),
            label: account.face.name,
            selected: account.profileId == selected,
            onTap: () => onSelect(account),
            leading: AccountMark(
              shapeIndex: account.face.shape,
              identity: ServiceIdentity.forProvider(account.face.provider),
              size: NoteEditorTokens.pickerAccountMark,
            ),
          ),
        ],
      ],
    ),
  );
}

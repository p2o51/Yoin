/// An Inbox picture opened (YOI-97; Android ui/inbox/image/InboxImageScreen.kt
/// and InboxImageViewModel.kt): the workbench. The picture with the lines of
/// the songs found faintly underlined (a tapped song's lines glow a moment);
/// a privacy line (read on this device; or, when the AI service in Settings
/// picked the names, that the text went there); the songs in three groups
/// (认出的歌 / 待确认 / 没找到), each with play, 收进资料库, ✕ and 改; 选词
/// (the picture's words as tiles, then 「Google 搜索」 or 「Yoin 搜索」) and a
/// round button that hands the picture to another app (HarmonyOS has no Google
/// Lens: the system share sheet); a light search field at the bottom. All
/// reading happened on the device ([InboxImages]); a search goes to the
/// listener's own accounts only on their tap.
library;

import 'dart:async';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../app/providers.dart';
import '../../data/inbox/image/image_song_finder.dart';
import '../../data/inbox/image/image_text.dart';
import '../../data/inbox/image/inbox_image_models.dart';
import '../../data/inbox/image/song_candidates.dart';
import '../../data/inbox/image/song_name_models.dart';
import '../../data/inbox/image/word_tiles.dart';
import '../../data/inbox/inbox_models.dart';
import '../../data/inbox/inbox_providers.dart';
import '../../data/model/model.dart';
import '../../data/profile/profile.dart';
import '../../data/source/music_source.dart';
import '../../library/library_search.dart';
import '../../platform/browser/url_opener.dart';
import '../../platform/inbox/inbox_host.dart';
import '../../platform/share/file_share.dart';
import '../../playback/playback_controller.dart';
import '../../settings/account_switch.dart';
import '../../shell/bar_suppression.dart';
import '../../shell/chrome_back.dart';
import '../../shell/desktop_shortcuts.dart' show openLibrarySearchShortcut;
import '../../ui/component/media_artwork.dart';
import '../../ui/component/yoin_loading_indicator.dart';
import '../../ui/navigation/yoin_push_route.dart';
import '../inbox_actions.dart';
import '../inbox_pane.dart';
import '../inbox_strings.dart';
import 'inbox_image_strings.dart';

/// Opens [entryId]'s picture.
void openInboxImage(BuildContext context, String entryId) =>
    Navigator.of(context).push(YoinPushRoute<void>(builder: (_) => InboxImagePage(entryId: entryId)));

/// How far reading a picture has got (Android InboxImageReading).
enum InboxImageReading {
  /// Its text is being read, or its names looked for.
  working,

  /// Read; songs found, likely, or none.
  done,

  /// No text in it (a photo): another app is the way in.
  noText,

  /// The read failed for now, or was cleared.
  notRead,
}

InboxImageReading readingOf(InboxImage image) => switch (image.textState) {
  ImageTextState.pending || ImageTextState.waiting => InboxImageReading.working,
  ImageTextState.none => InboxImageReading.noText,
  ImageTextState.failed || ImageTextState.cleared => InboxImageReading.notRead,
  _ => image.songsState == ImageSongsState.pending ? InboxImageReading.working : InboxImageReading.done,
};

/// "微博截图", "截图", "照片".
String inboxImageName(InboxImageStrings s, InboxImage image) {
  final app = image.appName;
  if (image.screenshot && app != null) return s.screenshotFrom(app);
  if (image.screenshot) return s.screenshot;
  return app ?? s.photo;
}

/// A song's cover as a URL: a public one as it is, an id only the account in use can draw through its source.
String? inboxImageCoverUrl(String? coverKey, String? profileId, String? activeProfileId, MusicSource? source, {int size = 256}) {
  final ref = CoverRef.fromStorageKey(coverKey);
  return switch (ref) {
    null => null,
    CoverUrl(:final url) => url,
    _ => profileId == activeProfileId ? source?.resolveCoverUrl(ref, size: size) : null,
  };
}

/// A version a search hit's title names (matched, never shown as typed).
enum ImageVersionTag { live, cover, remix }

List<ImageVersionTag> imageVersionTags(Set<String> tags) => [
  if (tags.any((t) => t.contains('live') || t.contains('现场') || t.contains('ライブ'))) ImageVersionTag.live, // i18n-allow
  if (tags.any((t) => t.contains('cover') || t.contains('翻唱') || t.contains('カバー'))) ImageVersionTag.cover, // i18n-allow
  if (tags.any((t) => t.contains('remix') || t.contains('mix'))) ImageVersionTag.remix,
];

/// A search and what it found: [query] as run; [searched] once it has; [noAccount] nothing to search in.
@immutable
final class _Search {
  const _Search({this.query = '', this.running = false, this.searched = false, this.hits = const [], this.noAccount = false});

  final String query;
  final bool running;
  final bool searched;
  final List<ImageSongChoice> hits;
  final bool noAccount;
}

/// 选词: the words as tiles, those picked, and the words they join to (editable).
@immutable
final class _BigBang {
  const _BigBang({required this.characters, required this.tiles, this.picked = const {}});

  final bool characters;
  final List<WordTile> tiles;
  final Set<int> picked;
}

class InboxImagePage extends ConsumerStatefulWidget {
  const InboxImagePage({super.key, required this.entryId});

  final String entryId;

  @override
  ConsumerState<InboxImagePage> createState() => _InboxImagePageState();
}

class _InboxImagePageState extends ConsumerState<InboxImagePage> {
  static const _highlightFor = Duration(milliseconds: 1800);
  static const _maxHits = 3;
  static const _fixHits = 8;

  String? _highlight;
  Timer? _highlightTimer;
  _Search _search = const _Search();
  _BigBang? _bigBang;
  Map<String, List<String>> _segments = const {};
  final _savedHits = <String>{};
  final _dockField = TextEditingController();
  final _pickField = TextEditingController();
  int _searchRun = 0;

  late final ChromeBackEntry _pickerBack = ChromeBackEntry(
    () => scheduleMicrotask(_closeBigBang),
    owns: () => _bigBang != null,
    priority: ChromeBackPriority.page,
  );

  String get _id => widget.entryId;

  InboxImage? get _image => ref.read(inboxRepositoryProvider).image(_id);

  @override
  void initState() {
    super.initState();
    // A read that failed is tried again as the page opens.
    unawaited(Future(() => ref.read(inboxImagesProvider).opened(_id)).catchError((Object _) {}));
  }

  @override
  void dispose() {
    _highlightTimer?.cancel();
    _pickerBack.dispose();
    _dockField.dispose();
    _pickField.dispose();
    super.dispose();
  }

  void _say(String text, {String? actionLabel, VoidCallback? onAction}) {
    try {
      ref.read(playbackControllerProvider.notifier).showMessage(text, actionLabel: actionLabel, onAction: onAction);
    } catch (_) {
      // No shell (tests without a player).
    }
  }

  ImageSong? _song(String key) => _image?.songList.where((s) => s.key == key).firstOrNull;

  // ── the songs ─────────────────────────────────────────────────────────────

  /// A song tapped: its words glow on the picture for a moment.
  void _highlightSong(String key) {
    _highlightTimer?.cancel();
    setState(() => _highlight = key);
    _highlightTimer = Timer(_highlightFor, () {
      if (mounted && _highlight == key) setState(() => _highlight = null);
    });
  }

  /// [track] in [profileId]'s account plays now; the account comes into use first when it isn't.
  Future<void> _playIn(String profileId, Track track) async {
    final container = ProviderScope.containerOf(context, listen: false);
    final active = await ref.read(inboxAccountsProvider).activeProfileId();
    if (active != profileId && !await switchAccountFromShell(container, profileId)) {
      if (mounted) _say(InboxStrings.of(context).playlistPlayFailed);
      return;
    }
    await container.read(playbackControllerProvider.notifier).playSingle(track);
  }

  void _play(String key) {
    final song = _song(key);
    final profileId = song?.profileId;
    final provider = song?.provider;
    final mediaId = song?.mediaId;
    if (song == null || profileId == null || provider == null || mediaId == null) return;
    final track = Track(
      id: MediaId(provider, mediaId),
      title: song.title ?? song.candidateTitle,
      artist: song.artist,
      album: song.album,
      coverArt: CoverRef.fromStorageKey(song.coverKey),
      durationSec: song.durationSec,
    );
    unawaited(_playIn(profileId, track));
  }

  /// 收进资料库: the song into its account's library; the picture stays in the Inbox (it may hold more).
  Future<void> _save(String key) async {
    final s = InboxImageStrings.of(context);
    final song = _song(key);
    final profileId = song?.profileId;
    final provider = song?.provider;
    final mediaId = song?.mediaId;
    if (song == null || profileId == null || provider == null || mediaId == null) return;
    try {
      await ref.read(inboxLibraryWriterProvider)(profileId, InboxKind.song, MediaId(provider, mediaId));
    } catch (_) {
      _say(s.saveFailed);
      return;
    }
    // Saving a likely one says it's the one.
    await ref
        .read(inboxImagesProvider)
        .updateSong(_id, key, (it) => it?.copyWith(saved: true, state: ImageSong.found));
  }

  /// 就是这首: a likely song confirmed; it goes on the wall.
  void _confirm(String key) => unawaited(
    ref.read(inboxImagesProvider).updateSong(_id, key, (it) => it?.copyWith(state: ImageSong.found, fixed: true)),
  );

  /// ✕: the sticker torn off (kept, so it isn't looked for again), with Undo.
  Future<void> _tearOff(String key) async {
    final s = InboxImageStrings.of(context);
    final undo = InboxStrings.of(context).undo;
    final images = ref.read(inboxImagesProvider);
    await images.updateSong(_id, key, (it) => it?.copyWith(dismissed: true));
    _say(
      s.torn,
      actionLabel: undo,
      onAction: () => unawaited(images.updateSong(_id, key, (it) => it?.copyWith(dismissed: false))),
    );
  }

  /// Library search holding [query]; the page goes.
  Future<void> _searchElsewhere(String query) async {
    final container = ProviderScope.containerOf(context, listen: false);
    Navigator.of(context).popUntil((route) => route.isFirst);
    await WidgetsBinding.instance.endOfFrame;
    container.read(librarySearchProvider);
    container.read(librarySearchProvider.notifier).openWith(query.trim());
    openLibrarySearchShortcut(container);
  }

  // ── search (the dock, 选词, 改) ────────────────────────────────────────────

  Future<_Search> _find(String query, int limit) async {
    List<ImageSongChoice> found;
    try {
      found = await ref.read(inboxImagesProvider).choices(query);
    } catch (_) {
      found = const [];
    }
    final accounts = ref.read(inboxAccountsProvider);
    if (found.isEmpty && (await accounts.profiles()).isEmpty) {
      return _Search(query: query, searched: true, noAccount: true);
    }
    final active = await accounts.activeProfileId();
    final sorted = [...found.where((c) => c.profileId == active), ...found.where((c) => c.profileId != active)];
    return _Search(query: query, searched: true, hits: sorted.take(limit).toList());
  }

  /// Searches [query] in the listener's accounts: the top few, in place.
  Future<void> _runSearch(String query) async {
    final words = query.trim();
    if (words.isEmpty) return;
    final run = ++_searchRun;
    setState(() => _search = _Search(query: words, running: true));
    final found = await _find(words, _maxHits);
    if (mounted && run == _searchRun) setState(() => _search = found);
  }

  /// A song found by hand, saved: into the library, and onto the picture as found (it shows on the wall).
  Future<void> _saveHit(ImageSongChoice choice) async {
    final s = InboxImageStrings.of(context);
    final query = _bigBang != null && _pickField.text.trim().isNotEmpty ? _pickField.text.trim() : _search.query;
    try {
      await ref.read(inboxLibraryWriterProvider)(choice.profileId, InboxKind.song, choice.track.id);
    } catch (_) {
      _say(s.saveFailed);
      return;
    }
    if (mounted) setState(() => _savedHits.add(_hitKey(choice)));
    final key = 'hand|${ImageNoise.fold(choice.track.title ?? '')}';
    await ref.read(inboxImagesProvider).updateSong(_id, key, (existing) {
      final song = existing ?? ImageSong(key: key, candidateTitle: query, state: ImageSong.found);
      return _into(choice, song).copyWith(saved: true);
    });
  }

  static String _hitKey(ImageSongChoice c) => '${c.profileId}|${c.track.id}';

  /// The candidate becomes [choice], found by hand.
  static ImageSong _into(ImageSongChoice choice, ImageSong song) => ImageSong(
    key: song.key,
    candidateTitle: song.candidateTitle,
    candidateArtist: song.candidateArtist,
    state: ImageSong.found,
    lines: song.lines,
    profileId: choice.profileId,
    provider: choice.track.id.provider,
    mediaId: choice.track.id.rawId,
    title: choice.track.title,
    artist: choice.track.artist,
    album: choice.track.album,
    coverKey: choice.track.coverArt?.storageKey,
    durationSec: choice.track.durationSec,
    saved: song.saved,
    fixed: true,
  );

  // ── 改 ────────────────────────────────────────────────────────────────────

  Future<void> _openFix(String key) async {
    final song = _song(key);
    if (song == null) return;
    final picked = await showModalBottomSheet<ImageSongChoice>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) => ChromeBarSuppression(
        child: _FixSheet(query: song.query, find: (q) => _find(q, _fixHits), cover: _hitCover),
      ),
    );
    if (picked == null) return;
    await ref.read(inboxImagesProvider).updateSong(_id, key, (it) => it == null ? null : _into(picked, it));
  }

  String? _hitCover(ImageSongChoice c) {
    final profiles = ref.read(inboxProfilesProvider).value;
    return inboxImageCoverUrl(
      c.track.coverArt?.storageKey,
      c.profileId,
      profiles?.$2,
      ref.read(activeSourceProvider).value,
      size: 160,
    );
  }

  // ── 选词 ──────────────────────────────────────────────────────────────────

  List<WordTile> _tilesFor(String text, bool characters) =>
      WordTiles.words(text, characters: characters, breaker: PiecesBreaker(_segments));

  void _openBigBang() {
    final text = _image?.text ?? '';
    _pickField.text = '';
    setState(() => _bigBang = _BigBang(characters: false, tiles: _tilesFor(text, false)));
    if (!_pickerBack.isAttached) _pickerBack.attach(Navigator.of(context));
    // Chinese lines split by the system's word segmentation when it has it; the tiles follow once it answers.
    final lines = [for (final l in text.split('\n')) if (_hasHan(l)) l];
    if (lines.isEmpty || _segments.isNotEmpty) return;
    unawaited(
      ref.read(inboxHostProvider).segmentWords(lines).then((words) {
        if (!mounted || words.isEmpty) return;
        _segments = words;
        final bang = _bigBang;
        if (bang != null && !bang.characters && bang.picked.isEmpty) {
          setState(() => _bigBang = _BigBang(characters: false, tiles: _tilesFor(text, false)));
        }
      }).catchError((Object _) {}),
    );
  }

  static bool _hasHan(String s) => s.runes.any((c) => (c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3400 && c <= 0x4DBF));

  void _closeBigBang() {
    if (_pickerBack.isAttached) _pickerBack.detach();
    if (mounted) setState(() => _bigBang = null);
  }

  /// 逐字: every character its own tile, or words again.
  void _setCharacters(bool characters) {
    final text = _image?.text ?? '';
    _pickField.text = '';
    setState(() => _bigBang = _BigBang(characters: characters, tiles: _tilesFor(text, characters)));
  }

  void _pick(Set<int> Function(Set<int> picked) change) {
    final bang = _bigBang;
    if (bang == null) return;
    final picked = change(bang.picked);
    _pickField.text = WordTiles.join(_image?.text ?? '', bang.tiles, picked);
    setState(() => _bigBang = _BigBang(characters: bang.characters, tiles: bang.tiles, picked: picked));
  }

  void _toggleTile(int index) => _pick((p) => p.contains(index) ? ({...p}..remove(index)) : {...p, index});

  void _pickRange(int from, int to, bool adding) =>
      _pick((p) => adding ? {...p, ...WordTiles.range(from, to)} : ({...p}..removeAll(WordTiles.range(from, to))));

  void _pickAll() => _pick((p) {
    final all = {for (final t in _bigBang?.tiles ?? const <WordTile>[]) t.index};
    return p.containsAll(all) ? <int>{} : all;
  });

  // ── out of the app ────────────────────────────────────────────────────────

  /// The picture to another app (the share sheet: HarmonyOS has no Google Lens).
  Future<void> _lens() async {
    final image = _image;
    final s = InboxImageStrings.of(context);
    if (image == null) return;
    final ok = await ref.read(fileShareProvider).shareFile(image.filePath, kind: SharedFileKind.image, title: s.toolsLens);
    if (!ok) _say(s.lensFailed);
  }

  Future<void> _google(String words) async {
    final s = InboxImageStrings.of(context);
    final url = Uri.https('www.google.com', '/search', {'q': words});
    final ok = await ref.read(urlOpenerProvider).open(url);
    if (!ok) _say(s.googleFailed);
  }

  Future<void> _copy(String text) async {
    final s = InboxImageStrings.of(context);
    await Clipboard.setData(ClipboardData(text: text));
    _say(s.copied);
  }

  // ── the picture ───────────────────────────────────────────────────────────

  void _clearReading() {
    unawaited(ref.read(inboxImagesProvider).clear(_id));
    _closeBigBang();
    setState(() => _highlight = null);
  }

  Future<void> _archive() async {
    final navigator = Navigator.of(context);
    await InboxActions.of(context, ref).archive(context, _id);
    if (mounted && navigator.canPop()) navigator.pop();
  }

  @override
  Widget build(BuildContext context) {
    ref.watch(inboxRevisionProvider);
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final image = ref.watch(inboxRepositoryProvider).image(_id);
    final profiles = ref.watch(inboxProfilesProvider).value ?? (const <Profile>[], null);
    final source = ref.watch(activeSourceProvider).value;
    return ChromeBarSuppression(
      child: Scaffold(
        backgroundColor: colors.surface,
        appBar: AppBar(
          title: Text(image == null ? '' : inboxImageName(s, image), maxLines: 1, overflow: TextOverflow.ellipsis),
          actions: [if (image != null) _menu(context, s, image)],
        ),
        body: image == null
            ? Center(
                child: Padding(
                  padding: const EdgeInsets.all(32),
                  child: Text(
                    s.gone,
                    textAlign: TextAlign.center,
                    style: Theme.of(context).textTheme.bodyLarge?.copyWith(color: colors.onSurfaceVariant),
                  ),
                ),
              )
            : _workbench(context, s, image, profiles, source),
      ),
    );
  }

  Widget _menu(BuildContext context, InboxImageStrings s, InboxImage image) {
    final reading = readingOf(image);
    final text = image.text;
    return PopupMenuButton<String>(
      key: const ValueKey('inbox-image-menu'),
      tooltip: s.more,
      icon: const Icon(YoinSymbols.moreVertical),
      onSelected: (v) {
        switch (v) {
          case 'copy':
            if (text != null) unawaited(_copy(text));
          case 'reread':
            unawaited(ref.read(inboxImagesProvider).reread(_id));
          case 'clear':
            _clearReading();
          case 'archive':
            unawaited(_archive());
        }
      },
      itemBuilder: (_) => [
        if (text != null && text.trim().isNotEmpty) _menuItem('copy', YoinSymbols.copy, s.copyText),
        _menuItem('reread', YoinSymbols.refresh, s.reread, enabled: reading != InboxImageReading.working),
        if (image.textState != ImageTextState.cleared && reading != InboxImageReading.working)
          _menuItem('clear', YoinSymbols.deleteSweep, s.clear),
        _menuItem('archive', YoinSymbols.folder, InboxStrings.of(context).archive),
      ],
    );
  }

  PopupMenuItem<String> _menuItem(String value, IconData icon, String label, {bool enabled = true}) => PopupMenuItem(
    value: value,
    enabled: enabled,
    child: Row(children: [Icon(icon, size: 20), const SizedBox(width: 12), Text(label)]),
  );

  Widget _workbench(
    BuildContext context,
    InboxImageStrings s,
    InboxImage image,
    (List<Profile>, String?) profiles,
    MusicSource? source,
  ) {
    final wide = MediaQuery.sizeOf(context).width >= 840;
    final picture = _PictureWithLines(image: image, name: inboxImageName(s, image), highlight: _highlight);
    final panel = _panel(context, s, image, profiles, source);
    return Column(
      children: [
        Expanded(
          child: wide
              ? Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Expanded(
                      child: SingleChildScrollView(padding: const EdgeInsets.fromLTRB(16, 0, 12, 24), child: picture),
                    ),
                    Expanded(
                      child: Align(
                        alignment: AlignmentDirectional.topStart,
                        child: ConstrainedBox(
                          constraints: const BoxConstraints(maxWidth: 560),
                          child: SingleChildScrollView(
                            padding: const EdgeInsets.fromLTRB(12, 0, 16, 24),
                            child: panel,
                          ),
                        ),
                      ),
                    ),
                  ],
                )
              : SingleChildScrollView(
                  padding: const EdgeInsets.fromLTRB(16, 0, 16, 24),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [_MaxHeight(maxHeight: 520, child: picture), const SizedBox(height: 12), panel],
                  ),
                ),
        ),
        // While picking words, the picker's own field and results stand in for the dock.
        if (_bigBang == null) _searchDock(context, s, profiles, source),
      ],
    );
  }

  Widget _panel(
    BuildContext context,
    InboxImageStrings s,
    InboxImage image,
    (List<Profile>, String?) profiles,
    MusicSource? source,
  ) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final reading = readingOf(image);
    final namesBy = NamesBy.of(image.namesBy);
    final modelRead = namesBy == NamesBy.device || namesBy == NamesBy.cloud;
    final songs = [for (final song in image.songList) if (!song.dismissed) song];
    final found = [for (final x in songs) if (x.state == ImageSong.found) x];
    final review = [for (final x in songs) if (x.state == ImageSong.review) x];
    final notFound = [for (final x in songs) if (x.state != ImageSong.found && x.state != ImageSong.review) x];
    final many = profiles.$1.length > 1;
    String? accountName(String? id) =>
        many ? profiles.$1.where((p) => p.id == id).map((p) => p.displayName).firstOrNull : null;
    _SongRow row(ImageSong song) => _SongRow(
      song: song,
      coverUrl: inboxImageCoverUrl(song.coverKey, song.profileId, profiles.$2, source, size: 160),
      accountName: accountName(song.profileId),
      onPlay: () => _play(song.key),
      onHighlight: () => _highlightSong(song.key),
      onConfirm: () => _confirm(song.key),
      onFix: () => unawaited(_openFix(song.key)),
      onSave: () => unawaited(_save(song.key)),
      onTearOff: () => unawaited(_tearOff(song.key)),
    );
    final quiet = switch (reading) {
      InboxImageReading.noText => s.noTextBody,
      _ when image.textState == ImageTextState.cleared => s.clearedBody,
      _ when image.textState == ImageTextState.failed => s.failedBody,
      InboxImageReading.done when songs.isEmpty => s.noneBody,
      _ => null,
    };
    final wordsFirst = !modelRead;
    final tools = _ImageToolRow(
      hasWords: reading != InboxImageReading.noText && (image.text?.trim().isNotEmpty ?? false),
      noText: reading == InboxImageReading.noText,
      primary: !modelRead || found.isEmpty,
      open: _bigBang != null,
      onOpen: _openBigBang,
      onLens: () => unawaited(_lens()),
      picker: _bigBang == null ? null : _pickerOpen(context, s, profiles, source),
    );
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _PrivacyLine(
          cloud: namesBy == NamesBy.cloud,
          working: reading == InboxImageReading.working,
          status: image.text == null ? s.reading : s.looking,
        ),
        if (wordsFirst) ...[const SizedBox(height: 12), tools],
        if (found.isNotEmpty) ...[_SectionTitle(s.sectionFound), for (final x in found) row(x)],
        if (review.isNotEmpty) ...[
          _SectionTitle(s.sectionReview),
          Padding(
            padding: const EdgeInsets.only(bottom: 4),
            child: Text(s.sectionReviewBody, style: text.bodySmall?.copyWith(color: colors.onSurfaceVariant)),
          ),
          for (final x in review) row(x),
        ],
        if (notFound.isNotEmpty) ...[
          _SectionTitle(s.sectionNotFound),
          for (final x in notFound)
            _NotFoundRow(
              song: x,
              onHighlight: () => _highlightSong(x.key),
              onFix: () => unawaited(_openFix(x.key)),
              onElsewhere: () => unawaited(_searchElsewhere(x.query)),
              onTearOff: () => unawaited(_tearOff(x.key)),
            ),
        ],
        if (quiet != null) ...[
          const SizedBox(height: 12),
          Text(quiet, style: text.bodyMedium?.copyWith(color: colors.onSurfaceVariant)),
        ],
        if (reading == InboxImageReading.done && songs.isNotEmpty && found.isEmpty) ...[
          const SizedBox(height: 4),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton.icon(
              onPressed: () => unawaited(ref.read(inboxImagesProvider).recheck(_id)),
              icon: const Icon(YoinSymbols.refresh, size: 18),
              label: Text(s.lookAgain),
            ),
          ),
        ],
        if (!wordsFirst) ...[const SizedBox(height: 16), tools],
      ],
    );
  }

  Widget _pickerOpen(BuildContext context, InboxImageStrings s, (List<Profile>, String?) profiles, MusicSource? source) {
    final bang = _bigBang!;
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final all = bang.tiles.isNotEmpty && bang.picked.length == bang.tiles.length;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(16, 6, 8, 14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Icon(YoinSymbols.article, size: 20, color: colors.primary),
              const SizedBox(width: 10),
              Expanded(child: Text(s.toolsWords, style: text.titleMedium)),
              FilterChip(
                key: const ValueKey('inbox-image-characters'),
                label: Text(s.characters),
                selected: bang.characters,
                showCheckmark: false,
                onSelected: (on) => _setCharacters(on),
              ),
              IconButton(
                tooltip: s.pickClose,
                onPressed: _closeBigBang,
                icon: Icon(YoinSymbols.close, color: colors.onSurfaceVariant),
              ),
            ],
          ),
          Padding(
            padding: const EdgeInsetsDirectional.only(end: 8, bottom: 8),
            child: Text(
              bang.tiles.isEmpty ? s.pickerEmpty : s.pickerHint,
              style: text.labelMedium?.copyWith(color: colors.onSurfaceVariant),
            ),
          ),
          ConstrainedBox(
            constraints: const BoxConstraints(maxHeight: 300),
            child: SingleChildScrollView(
              child: _TilePool(
                tiles: bang.tiles,
                picked: bang.picked,
                onTap: _toggleTile,
                onRange: _pickRange,
              ),
            ),
          ),
          const SizedBox(height: 10),
          _LightField(
            controller: _pickField,
            hint: s.field,
            onSearch: () => unawaited(_runSearch(_pickField.text)),
            onChanged: (_) => setState(() {}),
          ),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            children: [
              _SmallAction(label: all ? s.selectNone : s.selectAll, onTap: _pickAll),
              if (_pickField.text.trim().isNotEmpty) _SmallAction(label: s.copy, onTap: () => unawaited(_copy(_pickField.text))),
            ],
          ),
          const SizedBox(height: 8),
          Row(
            children: [
              Expanded(
                child: FilledButton.tonal(
                  key: const ValueKey('inbox-image-google'),
                  onPressed: _pickField.text.trim().isEmpty ? null : () => unawaited(_google(_pickField.text.trim())),
                  style: FilledButton.styleFrom(minimumSize: const Size(0, 48)),
                  child: Text(s.googleSearch, maxLines: 1, overflow: TextOverflow.ellipsis),
                ),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: FilledButton(
                  key: const ValueKey('inbox-image-yoin-search'),
                  onPressed: _pickField.text.trim().isEmpty ? null : () => unawaited(_runSearch(_pickField.text)),
                  style: FilledButton.styleFrom(minimumSize: const Size(0, 48)),
                  child: Text(s.yoinSearch, maxLines: 1, overflow: TextOverflow.ellipsis),
                ),
              ),
            ],
          ),
          Padding(
            padding: const EdgeInsets.only(top: 6),
            child: _results(context, s, _search, profiles, source),
          ),
        ],
      ),
    );
  }

  Widget _searchDock(BuildContext context, InboxImageStrings s, (List<Profile>, String?) profiles, MusicSource? source) {
    final colors = Theme.of(context).colorScheme;
    return Material(
      color: colors.surfaceContainerLow,
      child: SafeArea(
        top: false,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              _results(context, s, _search, profiles, source),
              _LightField(
                controller: _dockField,
                hint: s.searchHint,
                onSearch: () => unawaited(_runSearch(_dockField.text)),
                send: true,
                sendLabel: s.search,
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _results(
    BuildContext context,
    InboxImageStrings s,
    _Search search,
    (List<Profile>, String?) profiles,
    MusicSource? source,
  ) {
    if (!search.running && !search.searched) return const SizedBox.shrink();
    final many = profiles.$1.length > 1;
    return AnimatedSize(
      duration: const Duration(milliseconds: 220),
      alignment: Alignment.topCenter,
      child: Padding(
        padding: const EdgeInsets.only(bottom: 6),
        child: switch (search) {
          _Search(running: true) => const SizedBox(height: 56, child: Center(child: YoinLoadingIndicator(size: 28))),
          _Search(noAccount: true) => _QuietLine(s.noAccount),
          _Search(hits: []) => Row(
            children: [
              Expanded(child: _QuietLine(s.searchNone)),
              _SmallAction(label: s.elsewhere, onTap: () => unawaited(_searchElsewhere(search.query))),
            ],
          ),
          _ => Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (final hit in search.hits)
                _HitRow(
                  choice: hit,
                  coverUrl: inboxImageCoverUrl(hit.track.coverArt?.storageKey, hit.profileId, profiles.$2, source, size: 128),
                  accountName: many
                      ? profiles.$1.where((p) => p.id == hit.profileId).map((p) => p.displayName).firstOrNull
                      : null,
                  saved: _savedHits.contains(_hitKey(hit)),
                  onPlay: () => unawaited(_playIn(hit.profileId, hit.track)),
                  onSave: () => unawaited(_saveHit(hit)),
                ),
              Align(
                alignment: AlignmentDirectional.centerEnd,
                child: _SmallAction(label: s.elsewhere, onTap: () => unawaited(_searchElsewhere(search.query))),
              ),
            ],
          ),
        },
      ),
    );
  }
}

/// Caps [child]'s height (a long screenshot shows its top).
class _MaxHeight extends StatelessWidget {
  const _MaxHeight({required this.maxHeight, required this.child});

  final double maxHeight;
  final Widget child;

  @override
  Widget build(BuildContext context) => ConstrainedBox(
    constraints: BoxConstraints(maxHeight: maxHeight),
    child: ClipRect(child: child),
  );
}

/// The picture at the page's width, its found songs' lines faintly underlined
/// and the tapped song's lines lit for a moment.
class _PictureWithLines extends StatelessWidget {
  const _PictureWithLines({required this.image, required this.name, required this.highlight});

  final InboxImage image;
  final String name;
  final String? highlight;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final songs = [for (final x in image.songList) if (!x.dismissed) x];
    final matched = {
      for (final x in songs)
        if (x.isFound) ...x.lines,
    };
    final lit = {...?songs.where((x) => x.key == highlight).firstOrNull?.lines};
    final ratio = image.width > 0 && image.height > 0 ? image.height / image.width : 1.0;
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        final height = width * ratio;
        return ClipRRect(
          borderRadius: BorderRadius.circular(16),
          child: Container(
            color: colors.surfaceContainerHigh,
            width: width,
            height: height,
            child: Stack(
              fit: StackFit.expand,
              children: [
                Semantics(
                  label: name,
                  image: true,
                  child: Image.file(
                    File(image.filePath),
                    fit: BoxFit.cover,
                    alignment: Alignment.topCenter,
                    cacheWidth: (width * MediaQuery.devicePixelRatioOf(context)).round().clamp(1, 2400),
                    errorBuilder: (_, _, _) => Icon(YoinSymbols.image, color: colors.onSurfaceVariant),
                  ),
                ),
                if (image.lines.isNotEmpty && image.width > 0)
                  TweenAnimationBuilder<double>(
                    tween: Tween(end: lit.isEmpty ? 0 : 1),
                    duration: const Duration(milliseconds: 250),
                    builder: (context, glow, _) => CustomPaint(
                      painter: _LinesPainter(
                        lines: image.lines,
                        scale: width / image.width,
                        matched: matched,
                        lit: lit,
                        glow: glow,
                        color: colors.primary,
                      ),
                    ),
                  ),
              ],
            ),
          ),
        );
      },
    );
  }
}

class _LinesPainter extends CustomPainter {
  _LinesPainter({
    required this.lines,
    required this.scale,
    required this.matched,
    required this.lit,
    required this.glow,
    required this.color,
  });

  final List<OcrLine> lines;
  final double scale;
  final Set<int> matched;
  final Set<int> lit;
  final double glow;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    for (var i = 0; i < lines.length; i++) {
      final l = lines[i];
      final box = Rect.fromLTRB(l.left * scale, l.top * scale, l.right * scale, l.bottom * scale);
      if (lit.contains(i) && glow > 0) {
        canvas.drawRRect(
          RRect.fromRectAndRadius(box.inflate(4), const Radius.circular(8)),
          Paint()..color = color.withValues(alpha: 0.22 * glow),
        );
      }
      if (matched.contains(i)) {
        final y = box.bottom + 2;
        canvas.drawLine(
          Offset(box.left, y),
          Offset(box.right, y),
          Paint()
            ..color = color.withValues(alpha: 0.55)
            ..strokeWidth = 2,
        );
      }
    }
  }

  @override
  bool shouldRepaint(_LinesPainter old) =>
      old.lines != lines || old.scale != scale || old.glow != glow || old.lit != lit || old.matched != matched;
}

/// 文字在本机识别，不上传 (or that the text went to the AI service), and what is being done now.
class _PrivacyLine extends StatelessWidget {
  const _PrivacyLine({required this.cloud, required this.working, required this.status});

  final bool cloud;
  final bool working;
  final String status;

  @override
  Widget build(BuildContext context) {
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final style = Theme.of(context).textTheme.labelMedium;
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 4),
      child: Row(
        children: [
          Icon(cloud ? YoinSymbols.send : YoinSymbols.lock, size: 14, color: colors.onSurfaceVariant),
          const SizedBox(width: 6),
          Expanded(
            child: Text(cloud ? s.privacyCloud : s.privacy, style: style?.copyWith(color: colors.onSurfaceVariant)),
          ),
          if (working) ...[
            Text(status, style: style?.copyWith(color: colors.primary)),
            const SizedBox(width: 6),
            const YoinLoadingIndicator(size: 20),
          ],
        ],
      ),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  const _SectionTitle(this.text);
  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(top: 16, bottom: 4),
    child: Text(text, style: Theme.of(context).textTheme.titleSmall),
  );
}

/// 选词 as a wide pill with the round picture button beside it; open, it grows in place into the word picker.
/// A picture with no words has only the picture button, as a pill of its own.
class _ImageToolRow extends StatelessWidget {
  const _ImageToolRow({
    required this.hasWords,
    required this.noText,
    required this.primary,
    required this.open,
    required this.onOpen,
    required this.onLens,
    required this.picker,
  });

  final bool hasWords;
  final bool noText;
  final bool primary;
  final bool open;
  final VoidCallback onOpen;
  final VoidCallback onLens;
  final Widget? picker;

  static const _pickHeight = 56.0;

  @override
  Widget build(BuildContext context) {
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    if (!hasWords) {
      return Align(
        alignment: AlignmentDirectional.centerStart,
        child: _ToolPill(icon: YoinSymbols.camera, label: s.toolsLens, primary: noText, onTap: onLens),
      );
    }
    final container = open ? colors.surfaceContainerLow : (primary ? colors.primary : colors.secondaryContainer);
    final content = primary ? colors.onPrimary : colors.onSecondaryContainer;
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Expanded(
          child: AnimatedContainer(
            duration: const Duration(milliseconds: 300),
            curve: Curves.easeOutCubic,
            decoration: BoxDecoration(color: container, borderRadius: BorderRadius.circular(open ? 24 : _pickHeight / 2)),
            clipBehavior: Clip.antiAlias,
            child: AnimatedSize(
              duration: const Duration(milliseconds: 300),
              curve: Curves.easeOutCubic,
              alignment: Alignment.topCenter,
              child: open && picker != null
                  ? picker!
                  : InkWell(
                      key: const ValueKey('inbox-image-pick-words'),
                      onTap: onOpen,
                      child: SizedBox(
                        height: _pickHeight,
                        child: Padding(
                          padding: const EdgeInsets.symmetric(horizontal: 22),
                          child: Row(
                            children: [
                              Icon(YoinSymbols.article, size: 20, color: content),
                              const SizedBox(width: 10),
                              Text(s.toolsWords, style: Theme.of(context).textTheme.titleMedium?.copyWith(color: content)),
                            ],
                          ),
                        ),
                      ),
                    ),
            ),
          ),
        ),
        if (!open) ...[
          const SizedBox(width: 10),
          SizedBox.square(
            dimension: _pickHeight,
            child: IconButton.filledTonal(
              key: const ValueKey('inbox-image-lens'),
              tooltip: s.toolsLens,
              onPressed: onLens,
              icon: const Icon(YoinSymbols.camera),
            ),
          ),
        ],
      ],
    );
  }
}

class _ToolPill extends StatelessWidget {
  const _ToolPill({required this.icon, required this.label, required this.primary, required this.onTap});

  final IconData icon;
  final String label;
  final bool primary;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final style = FilledButton.styleFrom(minimumSize: const Size(0, 48), padding: const EdgeInsets.symmetric(horizontal: 18));
    return primary
        ? FilledButton.icon(onPressed: onTap, style: style, icon: Icon(icon, size: 18), label: Text(label))
        : FilledButton.tonalIcon(onPressed: onTap, style: style, icon: Icon(icon, size: 18), label: Text(label));
  }
}

/// A song found (or likely): cover (tap plays), title and artist (tap lights its words on the picture), then
/// 收进资料库 (a faint mark once in), and ✕ to tear it off. A likely one also has 就是这首 and 改; a found one 改 as an icon.
class _SongRow extends StatelessWidget {
  const _SongRow({
    required this.song,
    required this.coverUrl,
    required this.accountName,
    required this.onPlay,
    required this.onHighlight,
    required this.onConfirm,
    required this.onFix,
    required this.onSave,
    required this.onTearOff,
  });

  final ImageSong song;
  final String? coverUrl;
  final String? accountName;
  final VoidCallback onPlay;
  final VoidCallback onHighlight;
  final VoidCallback onConfirm;
  final VoidCallback onFix;
  final VoidCallback onSave;
  final VoidCallback onTearOff;

  @override
  Widget build(BuildContext context) {
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final review = song.state == ImageSong.review;
    final line = [?song.artist, if (accountName != null) s.inAccount(accountName!)];
    return ConstrainedBox(
      constraints: const BoxConstraints(minHeight: 64),
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 4),
        child: Row(
          children: [
            Semantics(
              button: true,
              label: s.play,
              child: GestureDetector(
                onTap: onPlay,
                child: SizedBox.square(
                  dimension: 52,
                  child: MediaArtwork(url: coverUrl, fallbackIcon: YoinSymbols.musicNote, radius: 26, circle: true),
                ),
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: GestureDetector(
                behavior: HitTestBehavior.opaque,
                onTap: onHighlight,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(song.title ?? song.candidateTitle, style: text.titleMedium, maxLines: 1, overflow: TextOverflow.ellipsis),
                    if (line.isNotEmpty)
                      Text(
                        line.join('  '),
                        style: text.bodySmall?.copyWith(color: colors.onSurfaceVariant),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    if (review)
                      Padding(
                        padding: const EdgeInsets.only(top: 4),
                        child: Wrap(
                          spacing: 6,
                          children: [
                            _SmallAction(label: s.confirm, onTap: onConfirm),
                            _SmallAction(label: s.fix, onTap: onFix),
                          ],
                        ),
                      ),
                  ],
                ),
              ),
            ),
            if (!review)
              IconButton(
                tooltip: s.fix,
                onPressed: onFix,
                icon: Icon(YoinSymbols.edit, color: colors.onSurfaceVariant),
              ),
            _SaveButton(saved: song.saved, onSave: onSave),
            IconButton(
              tooltip: s.tearOff,
              onPressed: onTearOff,
              icon: Icon(YoinSymbols.close, color: colors.onSurfaceVariant),
            ),
          ],
        ),
      ),
    );
  }
}

/// A name read but not found: the words, 改 (search them here) and Library search.
class _NotFoundRow extends StatelessWidget {
  const _NotFoundRow({
    required this.song,
    required this.onHighlight,
    required this.onFix,
    required this.onElsewhere,
    required this.onTearOff,
  });

  final ImageSong song;
  final VoidCallback onHighlight;
  final VoidCallback onFix;
  final VoidCallback onElsewhere;
  final VoidCallback onTearOff;

  @override
  Widget build(BuildContext context) {
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    return ConstrainedBox(
      constraints: const BoxConstraints(minHeight: 52),
      child: Row(
        children: [
          Container(
            width: 36,
            height: 36,
            decoration: BoxDecoration(color: colors.surfaceContainerHigh, shape: BoxShape.circle),
            child: Icon(YoinSymbols.musicNote, size: 18, color: colors.onSurfaceVariant),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: GestureDetector(
              behavior: HitTestBehavior.opaque,
              onTap: onHighlight,
              child: Text(
                song.query,
                style: Theme.of(context).textTheme.bodyLarge?.copyWith(color: colors.onSurfaceVariant),
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
              ),
            ),
          ),
          _SmallAction(label: s.fix, onTap: onFix),
          IconButton(tooltip: s.elsewhere, onPressed: onElsewhere, icon: Icon(YoinSymbols.search, color: colors.primary)),
          IconButton(tooltip: s.tearOff, onPressed: onTearOff, icon: Icon(YoinSymbols.close, color: colors.onSurfaceVariant)),
        ],
      ),
    );
  }
}

class _SaveButton extends StatelessWidget {
  const _SaveButton({required this.saved, required this.onSave});

  final bool saved;
  final VoidCallback onSave;

  @override
  Widget build(BuildContext context) {
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    if (saved) {
      return Tooltip(
        message: s.saved,
        child: SizedBox.square(
          dimension: 48,
          child: Icon(YoinSymbols.libraryAdded, color: colors.primary.withValues(alpha: 0.6)),
        ),
      );
    }
    return IconButton.filledTonal(
      tooltip: s.save,
      onPressed: onSave,
      icon: const Icon(YoinSymbols.libraryAdd, size: 20),
    );
  }
}

class _SmallAction extends StatelessWidget {
  const _SmallAction({required this.label, required this.onTap});

  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return TextButton(
      onPressed: onTap,
      style: TextButton.styleFrom(
        minimumSize: const Size(0, 40),
        backgroundColor: colors.primary.withValues(alpha: 0.08),
        shape: const StadiumBorder(),
        padding: const EdgeInsets.symmetric(horizontal: 12),
      ),
      child: Text(label, maxLines: 1),
    );
  }
}

class _QuietLine extends StatelessWidget {
  const _QuietLine(this.text);
  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 12),
    child: Text(
      text,
      style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: Theme.of(context).colorScheme.onSurfaceVariant),
    ),
  );
}

/// A song a search turned up: its cover plays, 收进资料库 beside it; [onPick] instead for 改.
class _HitRow extends StatelessWidget {
  const _HitRow({
    required this.choice,
    required this.coverUrl,
    required this.accountName,
    this.saved = false,
    this.onPlay,
    this.onSave,
    this.onPick,
  });

  final ImageSongChoice choice;
  final String? coverUrl;
  final String? accountName;
  final bool saved;
  final VoidCallback? onPlay;
  final VoidCallback? onSave;
  final VoidCallback? onPick;

  @override
  Widget build(BuildContext context) {
    final s = InboxImageStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final track = choice.track;
    final tags = imageVersionTags(choice.versionTags);
    final line = [?track.artist, ?track.album, if (accountName != null) s.inAccount(accountName!)];
    final row = ConstrainedBox(
      constraints: const BoxConstraints(minHeight: 56),
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 4),
        child: Row(
          children: [
            Semantics(
              button: onPlay != null,
              label: onPlay != null ? s.play : null,
              child: GestureDetector(
                onTap: onPlay,
                child: SizedBox.square(
                  dimension: 44,
                  child: MediaArtwork(url: coverUrl, fallbackIcon: YoinSymbols.musicNote, radius: 22, circle: true),
                ),
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Flexible(
                        child: Text(track.title ?? '', style: text.titleSmall, maxLines: 1, overflow: TextOverflow.ellipsis),
                      ),
                      for (final tag in tags) ...[
                        const SizedBox(width: 6),
                        Container(
                          padding: const EdgeInsets.symmetric(horizontal: 5, vertical: 1),
                          decoration: BoxDecoration(
                            color: colors.tertiaryContainer,
                            borderRadius: BorderRadius.circular(4),
                          ),
                          child: Text(
                            switch (tag) {
                              ImageVersionTag.live => s.tagLive,
                              ImageVersionTag.cover => s.tagCover,
                              ImageVersionTag.remix => s.tagRemix,
                            },
                            style: text.labelSmall?.copyWith(color: colors.onTertiaryContainer),
                          ),
                        ),
                      ],
                    ],
                  ),
                  Text(
                    line.join('  '),
                    style: text.bodySmall?.copyWith(color: colors.onSurfaceVariant),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                ],
              ),
            ),
            if (onPick == null && onSave != null) _SaveButton(saved: saved, onSave: onSave!),
          ],
        ),
      ),
    );
    return onPick == null ? row : InkWell(onTap: onPick, child: row);
  }
}

/// The search fields: one line, a search key on the keyboard (and beside it on the dock).
class _LightField extends StatelessWidget {
  const _LightField({
    required this.controller,
    required this.hint,
    required this.onSearch,
    this.onChanged,
    this.send = false,
    this.sendLabel,
  });

  final TextEditingController controller;
  final String hint;
  final VoidCallback onSearch;
  final ValueChanged<String>? onChanged;
  final bool send;
  final String? sendLabel;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Row(
      children: [
        Expanded(
          child: TextField(
            controller: controller,
            onChanged: onChanged,
            textInputAction: TextInputAction.search,
            onSubmitted: (_) => onSearch(),
            decoration: InputDecoration(
              hintText: hint,
              prefixIcon: const Icon(YoinSymbols.search),
              filled: true,
              fillColor: colors.surfaceContainerHigh,
              border: OutlineInputBorder(borderRadius: BorderRadius.circular(28), borderSide: BorderSide.none),
              contentPadding: const EdgeInsets.symmetric(vertical: 14),
            ),
          ),
        ),
        if (send) ...[
          const SizedBox(width: 8),
          ListenableBuilder(
            listenable: controller,
            builder: (context, _) => IconButton(
              tooltip: sendLabel,
              onPressed: controller.text.trim().isEmpty ? null : onSearch,
              icon: const Icon(YoinSymbols.send),
            ),
          ),
        ],
      ],
    );
  }
}

/// 改: the right song picked from a search for the words read (8 at most, across the accounts).
class _FixSheet extends StatefulWidget {
  const _FixSheet({required this.query, required this.find, required this.cover});

  final String query;
  final Future<_Search> Function(String query) find;
  final String? Function(ImageSongChoice choice) cover;

  @override
  State<_FixSheet> createState() => _FixSheetState();
}

class _FixSheetState extends State<_FixSheet> {
  late final _field = TextEditingController(text: widget.query);
  _Search _search = const _Search();
  int _run = 0;

  @override
  void initState() {
    super.initState();
    unawaited(_go());
  }

  @override
  void dispose() {
    _field.dispose();
    super.dispose();
  }

  Future<void> _go() async {
    final query = _field.text.trim();
    if (query.isEmpty) return;
    final run = ++_run;
    setState(() => _search = _Search(query: query, running: true));
    final found = await widget.find(query);
    if (mounted && run == _run) setState(() => _search = found);
  }

  @override
  Widget build(BuildContext context) {
    final s = InboxImageStrings.of(context);
    return Padding(
      padding: EdgeInsets.fromLTRB(16, 0, 16, 16 + MediaQuery.viewInsetsOf(context).bottom),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(s.fixTitle, style: Theme.of(context).textTheme.titleLarge),
          const SizedBox(height: 8),
          _LightField(controller: _field, hint: s.searchHint, onSearch: () => unawaited(_go()), send: true, sendLabel: s.search),
          const SizedBox(height: 8),
          ConstrainedBox(
            constraints: const BoxConstraints(maxHeight: 420),
            child: SingleChildScrollView(
              child: switch (_search) {
                _Search(running: true) => const SizedBox(height: 56, child: Center(child: YoinLoadingIndicator(size: 28))),
                _Search(noAccount: true) => _QuietLine(s.noAccount),
                _Search(searched: true, hits: []) => _QuietLine(s.fixNone),
                _ => Column(
                  children: [
                    for (final hit in _search.hits)
                      _HitRow(
                        choice: hit,
                        coverUrl: widget.cover(hit),
                        accountName: null,
                        onPick: () => Navigator.of(context).pop(hit),
                      ),
                  ],
                ),
              },
            ),
          ),
        ],
      ),
    );
  }
}

/// The tiles, flowing in rows; a tap picks one, a sideways slide picks the run it crosses.
class _TilePool extends StatefulWidget {
  const _TilePool({required this.tiles, required this.picked, required this.onTap, required this.onRange});

  final List<WordTile> tiles;
  final Set<int> picked;
  final ValueChanged<int> onTap;
  final void Function(int from, int to, bool adding) onRange;

  @override
  State<_TilePool> createState() => _TilePoolState();
}

class _TilePoolState extends State<_TilePool> {
  final _keys = <int, GlobalKey>{};
  int? _anchor;
  int _over = -1;
  bool _adding = true;

  int? _tileAt(Offset global) {
    for (final MapEntry(:key, :value) in _keys.entries) {
      final box = value.currentContext?.findRenderObject() as RenderBox?;
      if (box == null || !box.hasSize) continue;
      final local = box.globalToLocal(global);
      if ((Offset.zero & box.size).contains(local)) return key;
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return GestureDetector(
      onHorizontalDragStart: (d) {
        final anchor = _tileAt(d.globalPosition);
        _anchor = anchor;
        _over = -1;
        if (anchor == null) return;
        _adding = !widget.picked.contains(anchor);
        _over = anchor;
        widget.onRange(anchor, anchor, _adding);
      },
      onHorizontalDragUpdate: (d) {
        final anchor = _anchor;
        if (anchor == null) return;
        final tile = _tileAt(d.globalPosition);
        if (tile == null || tile == _over) return;
        _over = tile;
        unawaited(HapticFeedback.selectionClick());
        widget.onRange(anchor, tile, _adding);
      },
      onHorizontalDragEnd: (_) => _anchor = null,
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 4),
        child: Wrap(
          spacing: 6,
          runSpacing: 6,
          children: [
            for (final tile in widget.tiles)
              _Tile(
                key: _keys.putIfAbsent(tile.index, GlobalKey.new),
                text: tile.text,
                picked: widget.picked.contains(tile.index),
                onTap: () {
                  unawaited(HapticFeedback.selectionClick());
                  widget.onTap(tile.index);
                },
                colors: colors,
              ),
          ],
        ),
      ),
    );
  }
}

class _Tile extends StatelessWidget {
  const _Tile({super.key, required this.text, required this.picked, required this.onTap, required this.colors});

  final String text;
  final bool picked;
  final VoidCallback onTap;
  final ColorScheme colors;

  @override
  Widget build(BuildContext context) => Semantics(
    selected: picked,
    button: true,
    child: GestureDetector(
      onTap: onTap,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 150),
        constraints: const BoxConstraints(minHeight: 40),
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
        decoration: BoxDecoration(
          color: picked ? colors.primary : colors.surfaceContainerHigh,
          borderRadius: BorderRadius.circular(10),
        ),
        child: Text(
          text,
          style: Theme.of(context).textTheme.bodyLarge?.copyWith(color: picked ? colors.onPrimary : colors.onSurface),
        ),
      ),
    ),
  );
}

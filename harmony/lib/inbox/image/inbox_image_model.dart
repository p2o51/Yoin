/// An Inbox picture opened (YOI-97, YOI-226, YOI-244; Android
/// ui/inbox/image/InboxImageViewModel.kt): the songs on it, as one account has
/// them, to listen to as one list, to keep and to put into a playlist; words
/// chosen right on the picture for more songs, each looked for as soon as it is
/// on the list; what was copied in another app sorted in; and any of them put
/// right here. The reading itself is [InboxImages]'.
library;

import 'dart:async';

import 'package:flutter/foundation.dart';

import '../../data/inbox/copied_text.dart';
import '../../data/inbox/image/copied_into_pictures.dart';
import '../../data/inbox/image/copied_things.dart';
import '../../data/inbox/image/image_text.dart';
import '../../data/inbox/image/inbox_image_models.dart';
import '../../data/inbox/image/inbox_images.dart';
import '../../data/inbox/image/inbox_pictures.dart';
import '../../data/inbox/image/song_name_models.dart';
import '../../data/inbox/image/word_tiles.dart';
import '../../data/inbox/inbox_models.dart';
import '../../data/inbox/inbox_repository.dart';
import '../../data/model/model.dart';
import '../../data/openin/music_link.dart';
import '../../data/openin/open_in_routing.dart';
import '../../data/profile/profile.dart';
import '../../data/source/music_source.dart';
import '../../library/playlist_picker_session.dart';
import '../../ui/component/component_strings.dart';
import '../../ui/component/meta_line.dart' show formatTrackDuration;
import '../inbox_strings.dart';
import 'image_player.dart';
import 'inbox_image_state.dart';
import 'inbox_image_strings.dart';
import 'inbox_image_words.dart';

/// The listener's accounts as the page sees them. [reconnect]: the one in use
/// needs signing in again. [addsToPlaylists]: it takes songs into its playlists.
@immutable
final class ImageAccounts {
  const ImageAccounts({
    this.all = const [],
    this.active,
    this.source,
    this.reconnect = false,
    this.addsToPlaylists = true,
  });

  final List<Profile> all;
  final String? active;
  final MusicSource? source;
  final bool reconnect;
  final bool addsToPlaylists;
}

/// The words the page says over the app, in the listener's language.
typedef ImageWording = ({InboxImageStrings image, InboxStrings inbox, ComponentStrings component});

/// What the page reaches the rest of the app by. What these start goes on when the page has closed.
abstract interface class InboxImageDoors {
  /// Into [profileId]'s library; throws when it couldn't.
  Future<void> add(String profileId, InboxKind kind, MediaId id);

  /// Puts an account in use, as playing from it does; false: it didn't come up.
  Future<bool> use(String profileId);

  /// One more try at the account in use (Home's Reconnect); true when it works now.
  Future<bool> retryAccount();

  /// Reconnect didn't fix the account in use, or there is none yet (null): its own page opens.
  void openAccount(Profile? profile);

  /// Archives the entry, with its Undo.
  Future<void> archive();

  void say(String text, {String? actionLabel, VoidCallback? onAction});

  /// The addresses of another account's covers, by key; null when it can't be asked.
  Future<Map<String, String>?> covers(String profileId, Set<String> keys);

  /// The words the system cuts [lines] into; empty when it can't.
  Future<Map<String, List<String>>> segment(List<String> lines);

  /// The account in use's playlists.
  PlaylistPickerBackend get playlists;
}

class InboxImageModel extends ChangeNotifier {
  InboxImageModel({
    required this.entryId,
    required InboxRepository repository,
    required InboxImages images,
    required ImagePlayer player,
    required InboxImageDoors doors,
    required this.wording,
    ImageAccounts accounts = const ImageAccounts(),
    this.searchPause = const Duration(milliseconds: 250),
    this.listedRow = const Duration(milliseconds: 620),
    this.listedKey = const Duration(seconds: 2),
  }) : _repository = repository,
       _images = images,
       _player = player,
       _doors = doors,
       _accounts = accounts {
    _subs = [
      repository.changes.listen((_) => _refresh()),
      images.same.listen((ask) {
        if (ask.entryId == entryId) _nudge(ask.key);
      }),
    ];
    images.looking.addListener(_refresh);
    images.unanswered.addListener(_refresh);
    player.addListener(_refresh);
    unawaited(
      repository.ready().then((_) {
        if (_disposed) return;
        _ready = true;
        _refresh();
        // A read that failed is tried again as the page opens.
        images.opened(entryId).ignore();
        images.copied.read(entryId).ignore();
      }),
    );
  }

  final String entryId;
  final InboxRepository _repository;
  final InboxImages _images;
  final ImagePlayer _player;
  final InboxImageDoors _doors;

  /// Set again when the language changes.
  ImageWording wording;

  /// A word picked or typed, before it is looked for: the next one may be on its way.
  final Duration searchPause;

  /// The check in its row, then on the bar's key.
  final Duration listedRow;
  final Duration listedKey;

  late final List<StreamSubscription<void>> _subs;
  bool _disposed = false;
  bool _ready = false;

  InboxImageScreenState _state = const InboxImageScreenState();
  InboxImageScreenState get state => _state;

  ImageAccounts _accounts;
  ImageAccounts get accounts => _accounts;
  set accounts(ImageAccounts accounts) {
    _accounts = accounts;
    _refresh();
  }

  /// The page goes: archived here.
  final leave = ValueNotifier<bool>(false);

  @override
  void dispose() {
    _disposed = true;
    for (final sub in _subs) {
      unawaited(sub.cancel());
    }
    _images.looking.removeListener(_refresh);
    _images.unanswered.removeListener(_refresh);
    _player
      ..removeListener(_refresh)
      ..dispose();
    _searching?.cancel();
    _listedTimer?.cancel();
    _closePicker();
    leave.dispose();
    super.dispose();
  }

  // ── what the page has of its own ──────────────────────────────────────────

  /// The account chosen here; null: [_pinned].
  String? _source;

  /// The account the songs were first looked at in: it stays, whatever else is found since.
  String? _pinned;
  ImageWordsUi? _words;

  /// The words picked for [_words], by picture, in the order they were first picked from: the state has them with its tiles.
  Map<String, Set<int>> _picks = const {};
  Set<String> _added = const {};

  /// The picture in view; null: the first.
  String? _at;
  ImageListsUi? _playlists;
  bool _listed = false;
  ImageSplit? _split;
  String? _landed;
  ImageBeat? _dropped;
  ImageBeat? _nudged;
  InboxPictures _pictures = InboxPictures(const []);

  void _set(VoidCallback change) {
    change();
    _refresh();
  }

  void _refresh() {
    if (_disposed || !_ready) return;
    _pictures = _repository.pictures(entryId);
    final now = _player.now;
    _lastPlaying = now != null && now.playing ? now.id : null;
    _state = _pictures.shown.isEmpty
        ? const InboxImageScreenState(loaded: true, gone: true)
        : _shown(_pictures, _accounts, now);
    _cutWords();
    notifyListeners();
    _askAccount();
  }

  /// The account looked at is asked for every song it hasn't answered for:
  /// chosen just now, or the names just read (of one more picture).
  List<String>? _askedIn;
  void _askAccount() {
    final s = _state;
    final source = s.source;
    if (!s.loaded || s.gone || s.busy || source == null) return;
    final now = [
      source,
      for (final p in s.pictures)
        if (!p.reading.working) p.id,
    ];
    if (listEquals(now, _askedIn)) return;
    _askedIn = now;
    _images.lookIn(entryId, source).ignore();
  }

  InboxImageScreenState _shown(InboxPictures own, ImageAccounts accounts, ImageNow? now) {
    final looking = _images.looking.value, unanswered = _images.unanswered.value;
    final rows = own.songs;
    final kept = [for (final r in rows) r.song];
    final each = [for (final p in own.shown) readingOf(p)];
    final reading = readingTogether(each, songs: kept.isNotEmpty);
    final unreached = {
      for (final (i, p) in own.shown.indexed)
        if (each[i] == InboxImageReading.unreached) p.id,
    };
    final at = _placeOf(own, _at);
    final source = _sourceOf(kept, unanswered);
    ImageLookUp ask(String key, String profileId) => (entryId: entryId, key: key, profileId: profileId);
    final here = [for (final s in kept) source == null ? s : s.inAccount(source)];
    final songs = <ImageSongUi>[];
    for (final (i, song) in here.indexed) {
      final row = rows[i];
      final unasked =
          source == null ||
          !song.byHand && row.copies.any((c) => unreached.contains(c.picture)) ||
          unanswered.contains(ask(song.key, source));
      final ImageSongState state;
      if (source != null && looking.contains(ask(song.key, source))) {
        state = ImageSongState.looking;
      } else {
        state = switch (song.state) {
          ImageSong.unlooked => unasked ? ImageSongState.unlooked : ImageSongState.looking,
          ImageSong.found => ImageSongState.found,
          ImageSong.review => ImageSongState.review,
          _ => ImageSongState.notFound,
        };
      }
      songs.add(
        ImageSongUi(
          key: song.key,
          state: state,
          readTitle: song.candidateTitle,
          readArtist: song.candidateArtist,
          title: song.title ?? song.calledTitle,
          artist: song.mediaId != null ? song.artist : song.calledArtist,
          coverUrl: (source == null ? null : _coverOf(song.coverKey, source)) ?? song.link?.coverUrl,
          saved: song.saved,
          places: {
            for (final c in row.copies)
              if (c.shown) c.picture: row.placesOn(c.picture),
          },
          words: song.query,
        ),
      );
    }
    // What plays is the account in use's: another one of the same service may have a song of its own under that id.
    final playing = now == null || source != accounts.active
        ? null
        : here.where((s) => s.isFound && s.id == now.id).firstOrNull;
    final lost = unreached.isNotEmpty || songs.any((s) => s.state == ImageSongState.unlooked);
    final words = _words;
    ImageWordsUi? chosen;
    if (words != null) {
      final near = {
        for (var i = at - 1; i <= at + 1; i++)
          if (i >= 0 && i < own.shown.length)
            own.shown[i].id: ImagePicks(_tiles(own.shown[i].id, words.letters), _picks[own.shown[i].id] ?? const {}),
      };
      final inView = near.remove(own.shown[at].id)!;
      chosen = words.copyWith(
        tiles: inView.tiles,
        picked: inView.picked,
        beside: near,
        hits: [for (final h in words.hits) h.asHeard(now != null && now.playing && _isHeard(h, now))],
      );
    }
    return InboxImageScreenState(
      loaded: true,
      pictures: [
        for (final (i, p) in own.shown.indexed)
          ImagePictureUi(
            id: p.id,
            filePath: p.filePath,
            width: p.width,
            height: p.height,
            mimeType: p.mimeType,
            screenshot: p.screenshot,
            appName: p.appName,
            reading: each[i],
            text: p.text,
            lines: p.lines,
            inCloud: NamesBy.of(p.namesBy) == NamesBy.cloud,
          ),
      ],
      at: at,
      reading: reading,
      songs: songs,
      sources: [
        for (final p in [
          ...accounts.all.where((p) => p.id == accounts.active),
          ...accounts.all.where((p) => p.id != accounts.active),
        ])
          ImageSourceUi(
            p,
            kept.where((s) => s.answers[p.id]?.found ?? false).length,
            active: p.id == accounts.active,
            asking: looking.any((l) => l.entryId == entryId && l.profileId == p.id),
          ),
      ],
      source: source,
      nowKey: playing?.key,
      playing: playing != null && now!.playing,
      fromHere: _player.hasList,
      words: chosen,
      playlists: _playlists,
      listed: _listed,
      copied: [for (final c in _repository.copiedOf(entryId)) _copied(c, accounts.all, source)],
      split: _split,
      landed: _landed,
      dropped: _dropped,
      nudged: _nudged,
      added: {
        for (final key in _added)
          if (kept.any((s) => s.key == key)) key,
      },
      lookupTrouble: !lost
          ? null
          : accounts.all.isEmpty
          ? ImageLookupTrouble.noAccount
          : accounts.reconnect && (source == null || source == accounts.active)
          ? ImageLookupTrouble.reconnect
          : ImageLookupTrouble.unreachable,
      // An account that isn't in use yet: every service here takes songs into its playlists.
      canAddAll: source != null && (source != accounts.active || accounts.addsToPlaylists),
    );
  }

  /// The account chosen; else the one in use, unless it has none of the songs and another has. Not asked yet isn't none.
  String? _sourceOf(List<ImageSong> kept, Set<ImageLookUp> unanswered) {
    final ids = [for (final p in _accounts.all) p.id];
    final chosen = _source ?? _pinned;
    if (chosen != null && ids.contains(chosen)) return chosen;
    final has = {for (final id in ids) id: kept.where((s) => s.answers[id]?.found ?? false).length};
    final active = ids.contains(_accounts.active) ? _accounts.active : null;
    if (active != null &&
        has[active] == 0 &&
        kept.any(
          (s) => s.answers[active] == null && !unanswered.contains((entryId: entryId, key: s.key, profileId: active)),
        )) {
      return active;
    }
    String? best = active != null && has[active]! > 0 ? active : null;
    if (best == null) {
      for (final id in ids) {
        if (has[id]! > 0 && (best == null || has[id]! > has[best]!)) best = id;
      }
    }
    if (best != null) _pinned = best;
    return best ?? active ?? ids.firstOrNull;
  }

  // ── covers ────────────────────────────────────────────────────────────────

  static const coverPx = 256;

  /// Another account's covers, asked for once: by account and key; null while asked, or none.
  final _covers = <(String, String), String?>{};
  final _coversWanted = <String, Set<String>>{};

  String? _coverOf(String? key, String profileId) {
    if (key == null) return null;
    final ref = CoverRef.fromStorageKey(key);
    if (ref == null) return null;
    if (ref is CoverUrl) return ref.url;
    if (profileId == _accounts.active) return _accounts.source?.resolveCoverUrl(ref, size: coverPx);
    if (_covers.containsKey((profileId, key))) return _covers[(profileId, key)];
    _covers[(profileId, key)] = null;
    if (_coversWanted.isEmpty) scheduleMicrotask(_askCovers);
    (_coversWanted[profileId] ??= {}).add(key);
    return null;
  }

  void _askCovers() {
    final wanted = {..._coversWanted};
    _coversWanted.clear();
    for (final MapEntry(key: profileId, value: keys) in wanted.entries) {
      unawaited(
        _doors.covers(profileId, keys).then((urls) {
          if (urls == null || urls.isEmpty) return;
          for (final e in urls.entries) {
            _covers[(profileId, e.key)] = e.value;
          }
          _refresh();
        }, onError: (Object _) {}),
      );
    }
  }

  // ── what came back from another app, beside the songs ─────────────────────

  static ImageCopiedUi _copied(InboxCopied row, List<Profile> all, String? source) {
    switch (row.content) {
      case final CopiedText text:
        return ImageCopiedUi(row.id, ImageCopiedKind.text, songs: text.picked);
      case final CopiedLink link:
        final music = link.music;
        final kind = switch (music?.kind) {
          MusicLinkKind.album => ImageCopiedKind.album,
          MusicLinkKind.artist => ImageCopiedKind.artist,
          MusicLinkKind.playlist => ImageCopiedKind.playlist,
          _ => ImageCopiedKind.other,
        };
        final own = kind == ImageCopiedKind.album ? OpenInRouting.providerOf(music!.service) : null;
        final accounts = [
          for (final p in all)
            if (own != null && p.provider == own) p.id,
        ];
        return ImageCopiedUi(
          row.id,
          kind,
          name: link.name,
          artist: link.artist,
          coverUrl: link.coverUrl,
          url: link.url,
          saveIn: accounts.contains(source) ? source : accounts.firstOrNull,
        );
    }
  }

  void _say(String text, [Future<void> Function()? undo]) => _doors.say(
    text,
    actionLabel: undo == null ? null : wording.inbox.undo,
    onAction: undo == null ? null : () => undo().ignore(),
  );

  /// A text with its songs, or a link, taken off the page, with Undo.
  Future<void> removeCopied(String id) async {
    final row = _repository.copied(id);
    if (row == null) return;
    final Future<void> Function() back;
    if (row.text != null) {
      final again = await _images.copied.removeText(id);
      if (again == null) return;
      back = () async => _lookUp(await again());
    } else {
      final again = await _images.copied.removeLink(id);
      if (again == null) return;
      back = again;
    }
    _say(wording.image.removed, back);
  }

  /// The album a link leads to, into its account's library.
  Future<void> saveAlbum(String id) async {
    final album = _state.copied.where((c) => c.id == id).firstOrNull;
    final profileId = album?.saveIn;
    final link = MusicLinkParser.parse(album?.url ?? '');
    final provider = link == null ? null : OpenInRouting.providerOf(link.service);
    if (profileId == null || provider == null) return;
    try {
      await _doors.add(profileId, InboxKind.album, MediaId(provider, link!.id));
      _say(wording.image.saved);
    } catch (_) {
      _say(wording.image.saveFailed);
    }
  }

  /// The text [id] line by line, to be split another way.
  void openText(String id) {
    final text = _repository.copied(id)?.text;
    if (text != null) _set(() => _split = ImageSplit(id, text));
  }

  void changeText(CopiedText text) {
    final split = _split;
    if (split != null) _set(() => _split = ImageSplit(split.id, text));
  }

  void closeText() => _set(() => _split = null);

  /// The list follows the text as it is now; with no song taken from it, it goes.
  Future<void> saveText() async {
    final split = _split;
    if (split == null) return;
    closeText();
    if (split.text.picked == 0) return removeCopied(split.id);
    await _lookUp(await _images.copied.split(split.id, split.text));
  }

  Future<void> _lookUp(List<String> keys) async {
    final profileId = _state.source;
    if (profileId != null) await _images.lookUp(entryId, keys, profileId, justAdded: true);
  }

  // ── the pictures, side by side ────────────────────────────────────────────

  /// Where the picture in view was last: another comes into its place when it goes.
  int _lastPlace = 0;

  int _placeOf(InboxPictures own, String? id) {
    if (id == null) return _lastPlace = 0;
    final at = own.shown.indexWhere((p) => p.id == id);
    return _lastPlace = at >= 0 ? at : _lastPlace.clamp(0, own.shown.length - 1);
  }

  /// The picture in view.
  InboxImage? get _here => _pictures.shown.isEmpty ? null : _pictures.shown[_placeOf(_pictures, _at)];

  InboxImage? _picture(String id) => _pictures.shown.where((p) => p.id == id).firstOrNull;

  /// The picture [index] is the one in view.
  void turnTo(int index) {
    if (index < 0 || index >= _pictures.shown.length || index == _state.at) return;
    _set(() => _at = _pictures.shown[index].id);
  }

  /// The picture in view, or the first one that names the song [key] when that one doesn't.
  void _turnToSong(String key) {
    final row = _pictures.songs.where((s) => s.key == key).firstOrNull;
    final on = {
      for (final c in row?.copies ?? const <SongCopy>[])
        if (c.shown) c.picture,
    };
    if (on.contains(_here?.id)) return;
    final first = _pictures.shown.where((p) => on.contains(p.id)).firstOrNull;
    if (first != null) _set(() => _at = first.id);
  }

  /// 添加图片: [picked] after the ones that are there; the first new one comes in view.
  Future<void> addPictures(List<ImageIntake> picked, {InboxOrigin origin = InboxOrigin.picked}) async {
    if (picked.isEmpty) return;
    final came = await _images.keepTogether(
      picked.take(InboxImages.maxPerShare).toList(),
      origin: origin,
      into: entryId,
    );
    final kept = came.whereType<ImageKept>().toList();
    final shows = kept.where((k) => k.isNew).firstOrNull ?? kept.firstOrNull;
    if (shows == null) return _say(wording.image.keptFailed);
    _set(() => _at = shows.picture);
  }

  /// 移除这张图片: the one in view, its songs with it, with Undo. The only one: the entry is archived.
  Future<void> takeOut() async {
    final id = _here?.id;
    if (id == null) return;
    if (_pictures.shown.length < 2) return archive();
    if (!await _images.takePictureOut(id)) return;
    _say(wording.image.takenOut, () async {
      if (await _images.putPictureBack(id)) {
        _set(() => _at = id);
      } else {
        _say(wording.image.gone);
      }
    });
  }

  // ── listening ─────────────────────────────────────────────────────────────

  /// The songs as [profileId]'s account has them, as they are kept now.
  List<ImageSong> _songsIn(String profileId) => [
    for (final row in _repository.pictures(entryId).songs) row.song.inAccount(profileId),
  ];

  ImageSong? _songOf(String? key) => _pictures.songs.where((s) => s.key == key).firstOrNull?.song;

  /// The song [key] as the account looked at has it, for its menu.
  Track? trackOf(String key) {
    final source = _state.source;
    final song = source == null ? null : _songOf(key)?.inAccount(source);
    return song != null && song.isFound ? song.toTrack() : null;
  }

  /// The song's row: play the picture's songs from it, or pause and go on when it is what plays.
  Future<void> play(String key) async {
    _turnToSong(key);
    switch (_state.songs.where((s) => s.key == key).firstOrNull?.state) {
      case ImageSongState.found when _state.nowKey == key:
        _player.togglePause();
      case ImageSongState.found:
        await _startList(key);
      case ImageSongState.unlooked:
        final source = _state.source;
        if (source != null) await _images.lookUp(entryId, [key], source);
      default:
    }
  }

  /// 聆听: all the songs found, from the first; or pause and go on.
  Future<void> playAll() async =>
      _state.fromHere && _state.nowKey != null ? _player.togglePause() : await _startList(null);

  Future<void> _startList(String? key) async {
    if (!await _list(key)) _say(wording.inbox.playlistPlayFailed);
  }

  /// What the page shows as found, as one list, from [key] on (null: from the first).
  Future<bool> _list(String? key, {int positionMs = 0, bool paused = false}) async {
    final profileId = _state.source;
    if (profileId == null) return false;
    final songs = _songsIn(profileId).where((s) => s.isFound).toList();
    final from = key == null ? 0 : songs.indexWhere((s) => s.key == key);
    if (from < 0 || from >= songs.length) return false;
    return _player.playList(
      profileId,
      [for (final s in songs) s.toTrack()!],
      from,
      positionMs: positionMs,
      paused: paused,
    );
  }

  /// The accounts are shown: each is asked for the songs it wasn't yet.
  void openSources() {
    for (final p in _accounts.all) {
      _images.lookIn(entryId, p.id).ignore();
    }
  }

  /// The songs as [profileId]'s account has them.
  void chooseSource(String profileId) => _set(() => _source = profileId);

  // ── keeping ───────────────────────────────────────────────────────────────

  /// 加入资料库: the song into its account's library; the picture stays in the Inbox (it may hold more).
  Future<void> save(String key) async {
    final profileId = _state.source;
    if (profileId != null && !await _keep(key, profileId)) _say(wording.image.saveFailed);
  }

  bool _savingAll = false;

  /// 全部加入资料库: every song found for sure. Those to check wait until they are.
  Future<void> saveAll() async {
    final profileId = _state.source;
    if (_savingAll || profileId == null) return;
    _savingAll = true;
    try {
      var failed = false;
      for (final song in _songsIn(profileId).where((s) => s.isFound && !s.saved)) {
        if (!await _keep(song.key, profileId)) failed = true;
      }
      if (failed) _say(wording.image.saveFailed);
    } finally {
      _savingAll = false;
    }
  }

  Future<bool> _keep(String key, String profileId) async {
    final id = _songsIn(profileId).where((s) => s.key == key).firstOrNull?.id;
    if (id == null) return true;
    try {
      await _doors.add(profileId, InboxKind.song, id);
    } catch (_) {
      return false;
    }
    // Only if it is still that song: it may have been put right meanwhile.
    await _images.updateSong(
      entryId,
      key,
      (song) => song.changedIn(
        profileId,
        (m) => m.mediaId == id.rawId ? m.copyWith(saved: true, state: ImageSong.found, fixed: true) : m,
      ),
    );
    return true;
  }

  /// 就是这首.
  Future<void> confirm(String key) async {
    final profileId = _state.source;
    if (profileId == null) return;
    await _images.updateSong(
      entryId,
      key,
      (song) => song.changedIn(profileId, (m) => m.copyWith(state: ImageSong.found, fixed: true)),
    );
  }

  /// 从图片中移除, with Undo.
  Future<void> remove(String key) async {
    final from = _songOf(key)?.from;
    final torn = await _images.remove(entryId, key);
    if (torn == null) return;
    if (from != null) await _images.copied.tick(from, key, on: false);
    _say(wording.image.removed, () async {
      await _images.putBack(entryId, torn);
      if (from != null) await _images.copied.tick(from, key, on: true);
    });
  }

  // ── 分词: words chosen on the picture, each time one more song ────────────

  /// Words for more songs; or [target]'s own, taken already (its song's, when
  /// the picture doesn't spell it out), with what they turn up. The list pauses then: the ears are wanted.
  void openWords([String? target]) {
    final song = target == null ? null : _state.songs.where((s) => s.key == target).firstOrNull;
    if (target != null && song == null) return;
    if (target != null) _turnToSong(target);
    final picks = song == null ? const <String, Set<int>>{} : _ownWords(song);
    final query = song?.words ?? '';
    _closePicker(write: true);
    _heard = null;
    _place = null;
    _paused = song != null && _state.playing && _state.fromHere;
    if (_paused) _player.togglePause();
    _hits.clear();
    _set(() {
      _words = ImageWordsUi(target: song?.key, given: picks.isNotEmpty, query: query);
      _picks = picks;
      _added = const {};
      _playlists = null;
    });
    if (song != null) _look(query, Duration.zero);
  }

  /// The words of [song] on the picture in view; one put together from several pictures has them on each.
  Map<String, Set<int>> _ownWords(ImageSongUi song) {
    final row = _pictures.songs.where((s) => s.key == song.key).firstOrNull;
    if (row == null) return const {};
    final parts = [
      for (final c in row.copies)
        if (c.shown && c.song.added && c.song.spans.isNotEmpty) c.picture,
    ];
    final on = parts.length > 1 ? parts : [?_here?.id];
    final words = <String, Set<int>>{};
    for (final id in on) {
      final lines = _picture(id)?.lines ?? const <OcrLine>[];
      final picked = tilesIn(lines, _tiles(id, false), ownSpans(lines, song.places[id] ?? const []));
      if (picked.isNotEmpty) words[id] = picked;
    }
    return words;
  }

  /// The words the system cut the Chinese lines of the pictures into.
  final _pieces = <String, List<String>>{};
  final _piecesAsked = <String>{};

  static final _han = RegExp(r'[\u3400-\u4DBF\u4E00-\u9FFF]');

  /// The lines that read as Chinese are cut by the system's own segmentation, once; what was picked stays picked.
  void _cutWords() {
    final lines = [
      for (final p in _pictures.shown)
        for (final line in (p.text ?? '').split('\n'))
          if (_han.hasMatch(line) && _piecesAsked.add(line)) line,
    ];
    if (lines.isEmpty) return;
    unawaited(
      _doors.segment(lines).then((words) {
        if (_disposed || words.isEmpty) return;
        _recut(() => _pieces.addAll(words), letters: _words?.letters ?? false);
        _refresh();
      }, onError: (Object _) {}),
    );
  }

  /// The tiles cut another way by [change]; those picked are the ones over the same letters.
  void _recut(VoidCallback change, {required bool letters}) {
    final was = {
      for (final e in _picks.entries)
        e.key: [
          for (final t in _tiles(e.key, _words?.letters ?? false))
            if (e.value.contains(t.index)) t,
        ],
    };
    change();
    _tiled.clear();
    _picks = {
      for (final e in was.entries)
        e.key: {
          for (final t in _tiles(e.key, letters))
            if (e.value.any((o) => o.start < t.end && o.end > t.start)) t.index,
        },
    };
  }

  /// A picture's words, cut out once.
  final _tiled = <String, (String, bool, List<WordTile>)>{};

  List<WordTile> _tiles(String id, bool letters) {
    final picture = _picture(id);
    final text = picture?.text ?? '';
    if (_tiled[id] case (final was, final how, final tiles) when was == text && how == letters) return tiles;
    final tiles = [
      for (final t in WordTiles.words(text, characters: letters, breaker: PiecesBreaker(_pieces)))
        if (t.line < (picture?.lines.length ?? 0)) t,
    ];
    _tiled[id] = (text, letters, tiles);
    return tiles;
  }

  /// 逐字选: a tile for each character, or the words again.
  void byLetter(bool on) {
    final words = _words;
    if (words == null || words.letters == on) return;
    _set(() => _recut(() => _words = words.copyWith(letters: on), letters: on));
  }

  /// The words [indices] of the picture in view taken, or let go.
  void pickWords(Set<int> indices, {required bool on}) {
    final words = _words;
    final id = _here?.id;
    if (words == null || id == null) return;
    final tiles = _tiles(id, words.letters);
    final before = _picks[id] ?? const <int>{};
    final lines = {
      for (final t in tiles)
        if (indices.contains(t.index)) t.line,
    };
    final elsewhere = words.given && !tiles.any((t) => before.contains(t.index) && lines.contains(t.line));
    final picked = on ? {if (!elsewhere) ...before, ...indices} : before.difference(indices);
    if (setEquals(picked, before)) return;
    // One picture's words after the other's, in the order they were begun on.
    final picks = {if (!(on && elsewhere)) ..._picks, id: picked}..removeWhere((_, p) => p.isEmpty);
    _chosen(
      words.copyWith(
        given: false,
        query: [
          for (final e in picks.entries)
            for (final part in _partsOf(e.key, words.letters, e.value)) part.said,
        ].join(' '),
      ),
      picks,
    );
  }

  /// Typed, pasted or cleared: the words on the picture are no longer what is meant.
  void setQuery(String query) {
    final words = _words;
    if (words == null || words.query == query) return;
    _chosen(words.copyWith(given: false, query: query), const {});
  }

  void _chosen(ImageWordsUi words, Map<String, Set<int>> picks) {
    _set(() {
      _words = words;
      _picks = picks;
    });
    if (words.target != null) _look(words.query, searchPause);
  }

  /// What was chosen in one line of the picture: a name may go on in the next
  /// line, or the next line be the artist. One name where running text only breaks it ("…「また明日の駅" / "で」…" is one word).
  List<({String said, List<ImageSpan> spans})> _partsOf(String id, bool letters, Set<int> picked) {
    final tiles = _tiles(id, letters);
    final lines = _picture(id)?.lines ?? const <OcrLine>[];
    final text = _picture(id)?.text ?? '';
    final starts = <int>[0];
    for (final line in text.split('\n')) {
      starts.add(starts.last + line.length + 1);
    }
    final byLine = <int, List<WordTile>>{};
    for (final t in tiles) {
      if (picked.contains(t.index)) (byLine[t.line] ??= []).add(t);
    }
    final parts = <({String said, List<ImageSpan> spans})>[];
    Set<int>? above;
    for (final line in byLine.keys.toList()..sort()) {
      final own = byLine[line]!;
      final indices = {for (final t in own) t.index};
      final said = WordTiles.join(text, tiles, indices);
      final spans = _runsOf(line, own, starts[line]);
      if (above != null && WordTiles.goesOn(lines, text, tiles, above, indices)) {
        final last = parts.removeLast();
        parts.add((said: last.said + said, spans: [...last.spans, ...spans]));
      } else {
        parts.add((said: said, spans: spans));
      }
      above = indices;
    }
    return parts;
  }

  /// Words side by side are one place on the picture.
  static List<ImageSpan> _runsOf(int line, List<WordTile> own, int at) {
    final runs = <ImageSpan>[];
    var last = -2;
    for (final tile in [...own]..sort((a, b) => a.start.compareTo(b.start))) {
      if (tile.index == last + 1) {
        runs.last = ImageSpan(line, runs.last.start, tile.end - at);
      } else {
        runs.add(ImageSpan(line, tile.start - at, tile.end - at));
      }
      last = tile.index;
    }
    return runs;
  }

  /// ↓: the words chosen are a song of the list; the next ones can be chosen.
  Future<void> drop() async {
    final words = _words;
    if (words == null || words.target != null || words.query.trim().isEmpty) return;
    final parts = {for (final e in _picks.entries) e.key: _partsOf(e.key, words.letters, e.value)};
    _words = words.copyWith(query: '');
    _picks = const {};
    // It is named on every picture its words are from; typed, it goes with the one in view.
    final on = {
      for (final e in parts.entries) e.key: [for (final p in e.value) ...p.spans],
    };
    final perLine = [
      for (final own in parts.values)
        for (final p in own) p.said.split(' ').length,
    ];
    await _put(ImageSong.fromWords(words.query, wordsPerLine: perLine), on: on.isEmpty ? null : on);
  }

  /// On top of the list, and looked for at once; what is there already stirs instead.
  Future<void> _put(
    ImageSong song, {
    Map<String, List<ImageSpan>>? on,
    VoidCallback? onThere,
    VoidCallback? onNew,
  }) async {
    final here = _here?.id;
    _set(() {
      _dropped = ImageBeat(song.key, ++_beats, words: song.query);
      _landed = null;
    });
    final profileId = _state.source;
    final added = await _images.add(entryId, song, on: on ?? (here == null ? null : {here: const []}));
    if (added.isNew) {
      _set(() => _added = {..._added, added.key});
      onNew?.call();
      if (profileId != null) await _images.lookUp(entryId, [added.key], profileId, justAdded: true);
    } else {
      _nudge(added.key);
      onThere?.call();
    }
  }

  int _beats = 0;

  void _nudge(String key) => _set(() => _nudged = ImageBeat(key, ++_beats));

  /// 完成: the words still chosen are the last song.
  Future<void> done() async {
    final last = drop();
    showSongs();
    await last;
  }

  /// Back from another app with [text] copied there. What it is Yoin sees by
  /// itself ([CopiedTextReader]) and puts it where that belongs, with one Undo
  /// for all of it; a name goes into the field while that is open.
  Future<void> onClipboard(String? text) async {
    final said = text ?? '';
    final copied = CopiedTextReader.read(said);
    switch (copied.kind) {
      case CopiedKind.songs || CopiedKind.links:
        await _bring(copied, said);
      case CopiedKind.name:
        final name = copied.name.join(' ');
        if (_words != null) return setQuery(name);
        final song = ImageSong.fromWords(name, wordsPerLine: [for (final l in copied.name) l.split(' ').length]);
        await _put(
          song,
          // Said too: a row that stirs while the page is still coming back isn't seen.
          onThere: () => _say(wording.image.there),
          onNew: () => _say(wording.image.inList, () => _images.remove(entryId, song.key)),
        );
      case CopiedKind.nothing:
        _say(wording.image.textNoSong);
    }
  }

  Future<void> _bring(CopiedReading copied, String text) async {
    // One song put right, or the playlists: the list is wanted now.
    if (_words?.target != null || _playlists != null) showSongs();
    final on = _here?.id;
    final keys = CopiedIntoPictures.songKeys(copied);
    if (keys.isNotEmpty) {
      final first = copied.list.songs.firstOrNull?.title ?? copied.links.first.host;
      _set(() {
        _dropped = ImageBeat(keys.first, ++_beats, words: first, keys: keys);
        _landed = null;
      });
    }
    final arrival = await _images.copied.bring(entryId, copied, text, on: on);
    if (!arrival.isNew) {
      if (arrival.there.firstOrNull case final there?) _nudge(there);
      return _say(wording.image.there);
    }
    _set(() => _added = {..._added, ...arrival.songs});
    _say(
      copied.kind == CopiedKind.songs ? wording.image.textCame(copied.list.songs.length) : wording.image.inList,
      () => _images.copied.takeBack(arrival),
    );
    _images.copied.read(entryId).ignore();
    await _lookUp(arrival.songs);
  }

  // ── 换一首: one song put right ────────────────────────────────────────────

  final _hits = <String, Track>{};
  Timer? _searching;
  int _searches = 0;

  /// What [query] is, as soon as it stands still for a moment.
  void _look(String query, Duration pause) {
    _searching?.cancel();
    final turn = ++_searches;
    final blank = query.trim().isEmpty;
    _set(() => _words = _words?.copyWith(running: !blank, unreached: false, hits: blank ? [?_currentHit()] : null));
    if (blank) return;
    Future<void> go() async {
      final found = await _search(query.trim());
      if (_disposed || turn != _searches || _words?.query != query) return;
      _set(
        () => _words = _words?.copyWith(running: false, unreached: found == null, hits: [?_currentHit(), ...?found]),
      );
    }

    if (pause == Duration.zero) {
      go().ignore();
    } else {
      _searching = Timer(pause, () => go().ignore());
    }
  }

  void _stopLooking() {
    _searching?.cancel();
    _searches++;
  }

  /// What the song is now, or may be: it leads what else it could be.
  ImageHitUi? _currentHit() {
    final profileId = _state.source;
    final track = profileId == null ? null : _songOf(_words?.target)?.inAccount(profileId).toTrack();
    return track == null ? null : _hit(track, profileId!, current: true);
  }

  /// Null: the account couldn't be asked.
  Future<List<ImageHitUi>?> _search(String query) async {
    final profileId = _state.source;
    if (profileId == null) return null;
    final choices = await _images.choices(profileId, query);
    if (choices == null) return null;
    final seen = {_currentHit()?.key};
    return [
      for (final c in choices)
        if (seen.add(c.track.id.toString())) _hit(c.track, profileId),
    ];
  }

  ImageHitUi _hit(Track track, String profileId, {bool current = false}) {
    final key = track.id.toString();
    _hits[key] = track;
    final seconds = track.durationSec ?? 0;
    return ImageHitUi(
      key: key,
      title: track.title ?? '',
      line: {
        for (final part in [track.artist, track.album])
          if (part != null && part.trim().isNotEmpty) part,
      }.join(' · '),
      coverUrl: _coverOf(track.coverArt?.storageKey, profileId),
      length: seconds > 0 ? formatTrackDuration(seconds) : null,
      current: current,
    );
  }

  /// The list paused for [openWords].
  bool _paused = false;

  /// The song last listened to on its cover.
  MediaId? _heard;

  /// Where the list was when another song was listened to first; null: there was none.
  (String, int)? _place;

  /// The song in the player while it plays.
  MediaId? _lastPlaying;

  bool _isHeard(ImageHitUi hit, ImageNow now) => _heard != null && _hits[hit.key]?.id == _heard && now.id == _heard;

  /// Is this the song? Heard first, or paused.
  Future<void> hear(ImageHitUi hit) async {
    final track = _hits[hit.key];
    final profileId = _state.source;
    if (track == null || profileId == null) return;
    if (_heard == track.id) return _player.togglePause();
    if (_heard == null && _state.fromHere && _state.nowKey != null) _place = (_state.nowKey!, _player.positionMs);
    _heard = track.id;
    if (!await _player.hear(profileId, track)) _say(wording.inbox.playlistPlayFailed);
  }

  /// This is the song.
  Future<void> pickHit(ImageHitUi hit) async {
    final track = _hits[hit.key];
    final key = _words?.target;
    final profileId = _state.source;
    if (track == null || key == null || profileId == null) return;
    _stopLooking();
    final was = _songsIn(profileId).where((s) => s.key == key).firstOrNull;
    final old = was != null && was.isFound ? was.id : null;
    await _images.updateSong(entryId, key, (song) => song.corrected(profileId, track));
    if (_heard == null && old != null && old != track.id && profileId == _accounts.active) _player.replace(old, track);
    _set(() {
      _words = null;
      _picks = const {};
      _landed = key;
    });
    await _backToList(key, track.id);
  }

  /// The list is what is heard again. [taken] was chosen for [key]: the list
  /// has it now, and goes on with it if it is what was being listened to. Else it goes on where it was.
  Future<void> _backToList([String? key, MediaId? taken]) async {
    final was = _place, hearing = _heard, resume = _paused;
    _place = null;
    _heard = null;
    _paused = false;
    final on = hearing != null && hearing == _lastPlaying;
    if (hearing == null) {
      if (resume) _player.togglePause();
    } else if (taken != null && hearing == taken && on) {
      await _list(key, positionMs: _player.positionMs);
    } else if (was != null) {
      await _list(was.$1, positionMs: was.$1 == key ? 0 : was.$2, paused: !resume);
    } else if (on) {
      _player.togglePause();
    }
  }

  // ── into a playlist ───────────────────────────────────────────────────────

  static const newList = 'new';

  PlaylistPickerSession? _picker;

  /// Told apart: an answer for lists that were closed meanwhile is none.
  int _listings = 0;
  bool _writing = false;
  Timer? _listedTimer;

  void _closePicker({bool write = false}) {
    _listings++;
    final picker = _picker;
    _picker = null;
    if (picker == null) return;
    picker.removeListener(_onLists);
    if (write) picker.commit().ignore();
  }

  /// The account's playlists in the songs' place, for every song found on the
  /// picture (or [key] alone); the account looked at is put in use as playing
  /// from it does. How many it hasn't is said over the playlists.
  Future<void> openPlaylists([String? key]) async {
    final profileId = _state.source;
    if (profileId == null || !_state.canAddAll) return;
    _closePicker();
    final turn = _listings;
    _set(() {
      _playlists = const ImageListsUi();
      _words = null;
      _picks = const {};
    });
    if (_accounts.active != profileId && !await _doors.use(profileId)) {
      if (turn == _listings) _set(() => _playlists = _playlists?.copyWith(loading: false, failed: true));
      return;
    }
    final one = key == null ? null : _songsIn(profileId).where((s) => s.key == key).firstOrNull?.toTrack();
    var tracks = [?one];
    var missing = 0;
    if (one == null) {
      final found = await _images.foundIn(entryId, profileId);
      if (turn != _listings) return;
      if (found.ids.isEmpty) {
        _say(wording.image.addAllNone);
        return showSongs();
      }
      final known = {for (final s in _songsIn(profileId)) s.id: s.toTrack()};
      tracks = [for (final id in found.ids) known[id] ?? Track(id: id)];
      missing = found.missing;
    }
    if (turn != _listings || _disposed) return;
    final picker = PlaylistPickerSession(
      tracks: tracks,
      backend: _doors.playlists,
      strings: wording.component,
      notice: (text, {actionLabel, onAction}) => _doors.say(text, actionLabel: actionLabel, onAction: onAction),
    );
    _missing = missing;
    _picker = picker..addListener(_onLists);
    await picker.load();
  }

  int _missing = 0;

  void _onLists() {
    final picker = _picker;
    if (picker == null || _playlists == null || _writing) return;
    _set(
      () => _playlists = ImageListsUi(
        loading: picker.list == PlaylistPickerListState.loading,
        failed: picker.list == PlaylistPickerListState.failed,
        canCreate: picker.canCreate,
        missing: _missing,
        lists: [
          for (final key in picker.order)
            if (picker.rows[key] case final row?)
              ImageListUi(
                key,
                row.name,
                row.cover == null ? null : _accounts.source?.resolveCoverUrl(row.cover!, size: coverPx),
                on: picker.picks.isOn(key),
              ),
        ],
      ),
    );
  }

  void addToPlaylist(String key) {
    final list = _playlists?.lists.where((l) => l.key == key).firstOrNull;
    if (list == null || _writing) return;
    // It holds the one song already: there is nothing to write.
    _write(key, (picker) {
      if (!list.on) picker.toggle(key);
    });
  }

  void newPlaylist(String name) {
    final called = name.trim();
    final lists = _playlists;
    if (called.isEmpty || _writing || lists == null || !lists.canCreate) return;
    _playlists = lists.copyWith(lists: [ImageListUi(newList, called, null), ...lists.lists]);
    _write(newList, (picker) => picker.stageNewPlaylist(called));
  }

  /// Written at once (its notice has Undo); the row says so for a beat, and the songs are back.
  void _write(String key, void Function(PlaylistPickerSession picker) stage) {
    final picker = _picker;
    if (picker == null) return;
    _writing = true;
    stage(picker);
    _closePicker(write: true);
    _set(() {
      _listed = true;
      _playlists = _playlists?.copyWith(
        lists: [for (final l in _playlists!.lists) l.key == key ? ImageListUi(l.key, l.name, l.coverUrl, on: true) : l],
      );
    });
    _listedTimer?.cancel();
    _listedTimer = Timer(listedRow, () {
      _writing = false;
      if (_playlists != null) showSongs();
      _listedTimer = Timer(listedKey, () => _set(() => _listed = false));
    });
  }

  /// Back to the songs.
  void showSongs() {
    _stopLooking();
    _closePicker();
    _set(() {
      _words = null;
      _picks = const {};
      _playlists = null;
      _landed = null;
    });
    _backToList().ignore();
  }

  // ── the picture ───────────────────────────────────────────────────────────

  /// 清除识别结果: the words read and the songs found go (the picture stays); read again only when asked.
  Future<void> clearReading() async {
    final id = _here?.id;
    showSongs();
    if (id != null) await _images.clear(id);
  }

  Future<void> reread() async {
    final id = _here?.id;
    showSongs();
    if (id != null) await _images.reread(id);
  }

  /// The pictures that weren't read (any more) are.
  Future<void> readUnread() async {
    for (final p in _state.pictures) {
      if (p.reading == InboxImageReading.notRead) await _images.reread(p.id);
    }
  }

  Future<void> lookAgain() async {
    final profileId = _state.source;
    if (_state.pictures.any((p) => p.reading == InboxImageReading.unreached)) await _images.recheck(entryId);
    if (profileId != null) await _images.lookIn(entryId, profileId);
  }

  void addAccount() => _doors.openAccount(null);

  Future<void> reconnect() async {
    if (await _doors.retryAccount()) return lookAgain();
    final active = _accounts.all.where((p) => p.id == _accounts.active).firstOrNull;
    if (active != null) _doors.openAccount(active);
  }

  Future<void> archive() async {
    await _doors.archive();
    if (!_disposed) leave.value = true;
  }
}

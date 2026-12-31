/// What an opened Inbox picture's page shows (YOI-97, YOI-226; Android
/// ui/inbox/image/InboxImageUiState.kt). Plain values worked out by
/// [InboxImageModel]; what the bar and the tools offer is decided here.
library;

import 'package:flutter/foundation.dart';

import '../../data/inbox/image/image_text.dart';
import '../../data/inbox/image/inbox_image_models.dart';
import '../../data/inbox/image/word_tiles.dart';
import '../../data/inbox/image/copied_things.dart';
import '../../data/profile/profile.dart';

/// How far reading a picture has got (Android InboxImageReading).
enum InboxImageReading {
  /// Its text is being read.
  reading,

  /// Its text is read; the names in it are being picked out and looked for.
  looking,

  /// Read; songs found, likely, or none.
  done,

  /// The names are picked out, but no account could be asked (offline, signed out, none): tried again later.
  unreached,

  /// No text in it (a photo): another app is the way in.
  noText,

  /// The read failed for now, or was cleared.
  notRead;

  bool get working => this == reading || this == looking;
}

/// How far [image] has got: the one source the wall and the opened picture's page both show.
InboxImageReading readingOf(InboxImage image) => switch (image.textState) {
  ImageTextState.pending || ImageTextState.waiting => InboxImageReading.reading,
  ImageTextState.none => InboxImageReading.noText,
  ImageTextState.failed || ImageTextState.cleared => InboxImageReading.notRead,
  _ => switch (image.songsState) {
    ImageSongsState.pending => InboxImageReading.looking,
    ImageSongsState.unreached => InboxImageReading.unreached,
    _ => InboxImageReading.done,
  },
};

const _readingOrder = [
  InboxImageReading.unreached,
  InboxImageReading.done,
  InboxImageReading.notRead,
  InboxImageReading.noText,
];

/// How far an entry's pictures ([each]) have got together, [songs] being on
/// its list or not: it is busy while there is nothing to show and one is still
/// being read; then what helps on comes first (accounts to be asked).
InboxImageReading readingTogether(List<InboxImageReading> each, {required bool songs}) {
  final working = each.where((r) => r.working).toList();
  if (working.isNotEmpty && (!songs || working.length == each.length)) return working.first;
  return _readingOrder.where(each.contains).firstOrNull ?? InboxImageReading.done;
}

/// What a song of the picture came to in the account looked at: every one
/// shows, none is dropped quietly. [looking]: that account is being asked now; [unlooked]: it couldn't be asked.
enum ImageSongState { found, review, notFound, looking, unlooked }

/// One song of the picture: a name the app read, or words the listener chose
/// ([words], as they are written there), and the song it is in the account
/// looked at ([title] … [coverUrl], when there is one). [places]: where its
/// words stand, on each picture that names it (by the picture's id). [saved]: in that account's library from here.
@immutable
final class ImageSongUi {
  const ImageSongUi({
    required this.key,
    required this.state,
    required this.readTitle,
    this.readArtist,
    required this.title,
    this.artist,
    this.coverUrl,
    this.saved = false,
    this.places = const {},
    String? words,
  }) : _words = words;

  final String key;
  final ImageSongState state;
  final String readTitle;
  final String? readArtist;
  final String title;
  final String? artist;
  final String? coverUrl;
  final bool saved;
  final Map<String, List<ImagePlace>> places;
  final String? _words;

  String get words => _words ?? [readTitle, ?readArtist].join(' ');

  bool get found => state == ImageSongState.found;

  /// Not a song for sure: it hangs as a print under the list.
  bool get hangs => state == ImageSongState.review || state == ImageSongState.notFound;
}

/// Why songs couldn't be looked for: no account here, the one in use needs
/// signing in again, or no answer. (HarmonyOS's shell isn't told of the network, so "offline" is no answer.)
enum ImageLookupTrouble { noAccount, reconnect, unreachable }

/// A song it may be, in the account looked at. [current]: it is the one now. [heard]: it is being listened to.
@immutable
final class ImageHitUi {
  const ImageHitUi({
    required this.key,
    required this.title,
    required this.line,
    this.coverUrl,
    this.length,
    this.current = false,
    this.heard = false,
  });

  final String key;
  final String title;
  final String line;
  final String? coverUrl;
  final String? length;
  final bool current;
  final bool heard;

  ImageHitUi asHeard(bool heard) => heard == this.heard
      ? this
      : ImageHitUi(
          key: key,
          title: title,
          line: line,
          coverUrl: coverUrl,
          length: length,
          current: current,
          heard: heard,
        );
}

/// The words of a picture that can be picked ([tiles]), and those that are ([picked]).
@immutable
final class ImagePicks {
  const ImagePicks([this.tiles = const [], this.picked = const {}]);

  final List<WordTile> tiles;
  final Set<int> picked;
}

/// Words being chosen: those of the picture in view, [tiles] ([letters]: one a
/// character) and [picked], and of the ones [beside] it; and what all that are
/// picked make ([query], which can be typed too): a title may stand on one
/// picture and its artist on the next. [target]: the song they are put right
/// for, with what the account turns up ([hits]); null while songs are added.
@immutable
final class ImageWordsUi {
  const ImageWordsUi({
    this.target,
    this.given = false,
    this.tiles = const [],
    this.letters = false,
    this.picked = const {},
    this.query = '',
    this.running = false,
    this.unreached = false,
    this.hits = const [],
    this.beside = const {},
  });

  final String? target;

  /// [picked] are the song's own, none of them picked by hand yet: a word elsewhere takes their place.
  final bool given;
  final List<WordTile> tiles;
  final bool letters;
  final Set<int> picked;
  final String query;
  final bool running;

  /// The account couldn't be asked.
  final bool unreached;
  final List<ImageHitUi> hits;
  final Map<String, ImagePicks> beside;

  ImageWordsUi copyWith({
    bool? given,
    List<WordTile>? tiles,
    bool? letters,
    Set<int>? picked,
    String? query,
    bool? running,
    bool? unreached,
    List<ImageHitUi>? hits,
    Map<String, ImagePicks>? beside,
  }) => ImageWordsUi(
    target: target,
    given: given ?? this.given,
    tiles: tiles ?? this.tiles,
    letters: letters ?? this.letters,
    picked: picked ?? this.picked,
    query: query ?? this.query,
    running: running ?? this.running,
    unreached: unreached ?? this.unreached,
    hits: hits ?? this.hits,
    beside: beside ?? this.beside,
  );
}

/// A playlist the songs can go into; [on]: they are in it (or were just put there).
@immutable
final class ImageListUi {
  const ImageListUi(this.key, this.name, this.coverUrl, {this.on = false});

  final String key;
  final String name;
  final String? coverUrl;
  final bool on;
}

/// The account's playlists, in the songs' place. [missing]: how many of the songs that account hasn't.
@immutable
final class ImageListsUi {
  const ImageListsUi({
    this.loading = true,
    this.failed = false,
    this.lists = const [],
    this.canCreate = true,
    this.missing = 0,
  });

  final bool loading;
  final bool failed;
  final List<ImageListUi> lists;
  final bool canCreate;
  final int missing;

  ImageListsUi copyWith({bool? loading, bool? failed, List<ImageListUi>? lists}) => ImageListsUi(
    loading: loading ?? this.loading,
    failed: failed ?? this.failed,
    lists: lists ?? this.lists,
    canCreate: canCreate,
    missing: missing,
  );
}

/// An account to listen in, and how many of the picture's songs it has. [asking]: it is still being asked.
@immutable
final class ImageSourceUi {
  const ImageSourceUi(this.profile, this.songs, {this.active = false, this.asking = false});

  final Profile profile;
  final int songs;
  final bool active;
  final bool asking;
}

/// Something that happened to the song [key] ([words]: what it was asked for
/// by), once ([n] tells one from the next); to all of [keys] at the same time, when a text brought them.
@immutable
final class ImageBeat {
  ImageBeat(this.key, this.n, {this.words = '', List<String>? keys}) : keys = keys ?? [key];

  final String key;
  final int n;
  final String words;
  final List<String> keys;
}

/// What stands beside the songs: a text they came in, or a link to something
/// that is no song. [other]: a page Yoin doesn't know.
enum ImageCopiedKind { text, album, artist, playlist, other }

/// Something copied in another app that is no song (YOI-226), by its row's
/// [id]. A text has its number of [songs]; a link its [name] (the host until it
/// is read), [artist] and cover. [saveIn]: the account an album can go into the library of.
@immutable
final class ImageCopiedUi {
  const ImageCopiedUi(
    this.id,
    this.kind, {
    this.name = '',
    this.artist,
    this.coverUrl,
    this.songs = 0,
    this.url,
    this.saveIn,
  });

  final String id;
  final ImageCopiedKind kind;
  final String name;
  final String? artist;
  final String? coverUrl;
  final int songs;
  final String? url;
  final String? saveIn;
}

/// A text opened to be split another way: its row's [id] and its lines as they are now.
@immutable
final class ImageSplit {
  const ImageSplit(this.id, this.text);

  final String id;
  final CopiedText text;
}

/// What the page is for now: its songs, choosing words for more, putting one right, or the playlists.
enum ImageMode { songs, words, fix, playlists }

/// One of the page's pictures, and what was read off it.
@immutable
final class ImagePictureUi {
  const ImagePictureUi({
    required this.id,
    required this.filePath,
    required this.width,
    required this.height,
    this.mimeType,
    this.screenshot = false,
    this.appName,
    this.reading = InboxImageReading.done,
    this.text,
    this.lines = const [],
    this.inCloud = false,
  });

  final String id;
  final String filePath;
  final int width;
  final int height;
  final String? mimeType;
  final bool screenshot;
  final String? appName;
  final InboxImageReading reading;
  final String? text;
  final List<OcrLine> lines;

  /// The AI service set up in Settings picked the names out of the text.
  final bool inCloud;

  /// Its height over its width.
  double get ratio => width > 0 && height > 0 ? height / width : 1;

  /// Nothing on it to pick.
  bool get wordless => lines.isEmpty && !reading.working;
}

@immutable
final class InboxImageScreenState {
  const InboxImageScreenState({
    this.loaded = false,
    this.gone = false,
    this.pictures = const [],
    this.at = 0,
    this.reading = InboxImageReading.reading,
    this.songs = const [],
    this.sources = const [],
    this.source,
    this.nowKey,
    this.playing = false,
    this.fromHere = false,
    this.words,
    this.playlists,
    this.listed = false,
    this.copied = const [],
    this.split,
    this.landed,
    this.dropped,
    this.nudged,
    this.added = const {},
    this.lookupTrouble,
    this.canAddAll = true,
  });

  final bool loaded;

  /// The entry left the Inbox (archived elsewhere, rolled off): the page says so.
  final bool gone;

  /// Side by side in their order (YOI-226), and the one in view.
  final List<ImagePictureUi> pictures;
  final int at;

  /// How far they have got together ([readingTogether]).
  final InboxImageReading reading;

  /// The songs of all of them, each once.
  final List<ImageSongUi> songs;

  /// The accounts, and the one the songs are looked at in.
  final List<ImageSourceUi> sources;
  final String? source;

  /// The song of these that is in the player, playing or paused ([playing]).
  final String? nowKey;
  final bool playing;

  /// What the player has was started here: 聆听 pauses it and goes on.
  final bool fromHere;
  final ImageWordsUi? words;
  final ImageListsUi? playlists;

  /// They have just gone into a playlist: the bar's key says so for a moment.
  final bool listed;

  /// The texts and links that came back from another app, the newest first: they stand between the keys and the songs.
  final List<ImageCopiedUi> copied;

  /// One of the texts, opened to be split another way.
  final ImageSplit? split;

  /// The song last put right: its row comes from where it was picked.
  final String? landed;

  /// What was last sent to the list, with ↓ or from another app: it falls into it.
  final ImageBeat? dropped;

  /// They were on it already: that one stirs.
  final ImageBeat? nudged;

  /// The songs put on it since words are chosen, still there: 完成 counts them.
  final Set<String> added;

  /// Songs that couldn't be looked for: why, for the way on.
  final ImageLookupTrouble? lookupTrouble;

  /// The account looked at takes songs into its playlists.
  final bool canAddAll;

  /// The picture in view.
  ImagePictureUi? get picture => at >= 0 && at < pictures.length ? pictures[at] : null;

  ImageMode get mode => words != null
      ? (words!.target == null ? ImageMode.words : ImageMode.fix)
      : playlists != null
      ? ImageMode.playlists
      : ImageMode.songs;

  /// The text went to the AI service set up in Settings: the menu says so (reading on the device goes unsaid).
  bool get textSent => pictures.any((p) => p.inCloud);

  /// Being read, or its names looked for: nothing to press yet.
  bool get busy => reading.working;

  /// One of the pictures is still being read, and there are songs of the others to go on with.
  bool get more => !busy && pictures.any((p) => p.reading.working);

  /// The words read of one of them are gone, or never came.
  bool get unread => !busy && pictures.any((p) => p.reading == InboxImageReading.notRead);

  /// The list: what is there for sure, and what is still to be known.
  List<ImageSongUi> get list => [
    for (final s in songs)
      if (!s.hangs) s,
  ];

  /// The prints under it: not sure, or not there.
  List<ImageSongUi> get hanging => [
    for (final s in songs)
      if (s.hangs) s,
  ];

  List<ImageSongUi> get found => [
    for (final s in songs)
      if (s.found) s,
  ];

  /// Every song found for sure is in the library.
  bool get allSaved => found.isNotEmpty && found.every((s) => s.saved);

  ImageSourceUi? get account => sources.where((s) => s.profile.id == source).firstOrNull;

  InboxImageScreenState copyWith({
    List<ImageSourceUi>? sources,
    ImageWordsUi? words,
    ImageListsUi? playlists,
    List<ImageCopiedUi>? copied,
    bool? canAddAll,
    ImageLookupTrouble? lookupTrouble,
    ImageBeat? dropped,
    ImageBeat? nudged,
    Set<String>? added,
    int? at,
    bool? playing,
    bool? fromHere,
    String? nowKey,
    bool? listed,
    String? landed,
  }) => InboxImageScreenState(
    loaded: loaded,
    gone: gone,
    pictures: pictures,
    at: at ?? this.at,
    reading: reading,
    songs: songs,
    sources: sources ?? this.sources,
    source: source,
    nowKey: nowKey ?? this.nowKey,
    playing: playing ?? this.playing,
    fromHere: fromHere ?? this.fromHere,
    words: words ?? this.words,
    playlists: playlists ?? this.playlists,
    listed: listed ?? this.listed,
    copied: copied ?? this.copied,
    split: split,
    landed: landed ?? this.landed,
    dropped: dropped ?? this.dropped,
    nudged: nudged ?? this.nudged,
    added: added ?? this.added,
    lookupTrouble: lookupTrouble ?? this.lookupTrouble,
    canAddAll: canAddAll ?? this.canAddAll,
  );
}

/// The bar's keys. The first is what is wanted most here, and the widest.
enum ImageKey { play, source, saveAll, toPlaylist, done }

/// What the bar offers: listen, in which account, keep, into a playlist. While
/// words are chosen, 完成 alone; while one song is put right, nothing. With no
/// song found there is nothing to listen to, only another account to look in.
List<ImageKey> imageKeys(InboxImageScreenState state) {
  if (!state.loaded || state.gone) return const [];
  if (state.mode == ImageMode.words) return const [ImageKey.done];
  if (state.mode != ImageMode.songs || state.busy) return const [];
  final listens = state.found.isNotEmpty;
  return [
    if (listens) ImageKey.play,
    if (state.sources.length > 1 && state.songs.isNotEmpty) ImageKey.source,
    if (listens) ImageKey.saveAll,
    if (listens && state.canAddAll) ImageKey.toPlaylist,
  ];
}

/// The keys under the picture; [elsewhere]: another app looks at it (Android: Google Lens).
enum ImageTool { words, elsewhere }

/// Which of the two is filled: only while there is nothing to listen to, and
/// one filled key is enough. Words, where there are any; else another app is the likelier way.
ImageTool? leadingTool(InboxImageScreenState state) {
  if (state.mode != ImageMode.songs || state.found.isNotEmpty) return null;
  return state.picture?.wordless == true ? ImageTool.elsewhere : ImageTool.words;
}

/// What lies under the picture's keys: its songs, what a song may be, or the playlists.
sealed class ImageRow {
  const ImageRow();

  String get key;
}

final class SongRow extends ImageRow {
  const SongRow(this.song, {this.now = false, this.playing = false});

  final ImageSongUi song;
  final bool now;
  final bool playing;

  static String keyOf(String song) => 'song:$song';

  @override
  String get key => keyOf(song.key);
}

/// Songs couldn't be looked for: why, and the way on.
final class TroubleRow extends ImageRow {
  const TroubleRow(this.trouble);

  final ImageLookupTrouble trouble;

  @override
  String get key => 'trouble';
}

/// The words read went: the way to read them again.
final class UnreadRow extends ImageRow {
  const UnreadRow();

  @override
  String get key => 'unread';
}

final class HitRow extends ImageRow {
  const HitRow(this.hit);

  final ImageHitUi hit;

  @override
  String get key => 'hit:${hit.key}';
}

final class ListRow extends ImageRow {
  const ListRow(this.list);

  final ImageListUi list;

  @override
  String get key => 'list:${list.key}';
}

/// What a line of words alone says.
enum ImageSaying { notFound, listsFailed, leftOut }

/// A line of words alone; [n]: how many songs an account hasn't ([ImageSaying.leftOut]).
final class SaidRow extends ImageRow {
  const SaidRow(this.saying, [this.n = 0]);

  final ImageSaying saying;
  final int n;

  @override
  String get key => 'said';
}

final class SeekingRow extends ImageRow {
  const SeekingRow();

  @override
  String get key => 'seeking';
}

List<ImageRow> rowsOf(InboxImageScreenState state) {
  switch (state.mode) {
    case ImageMode.songs || ImageMode.words:
      return [
        for (final song in state.list)
          SongRow(song, now: song.key == state.nowKey, playing: song.key == state.nowKey && state.playing),
        if (!state.busy) ...[
          if (state.lookupTrouble case final trouble?) TroubleRow(trouble),
          if (state.unread) const UnreadRow(),
          // One of several still being read: more may come.
          if (state.more) const SeekingRow(),
        ],
      ];
    case ImageMode.fix:
      final words = state.words!;
      final others = words.hits.any((h) => !h.current);
      return [
        for (final hit in words.hits) HitRow(hit),
        if (words.running && !others)
          const SeekingRow()
        else if (words.unreached)
          TroubleRow(state.lookupTrouble ?? ImageLookupTrouble.unreachable)
        else if (words.query.trim().isNotEmpty && !others)
          const SaidRow(ImageSaying.notFound),
      ];
    case ImageMode.playlists:
      final lists = state.playlists!;
      if (lists.failed) return const [SaidRow(ImageSaying.listsFailed)];
      if (lists.loading) return const [SeekingRow()];
      return [
        if (lists.missing > 0) SaidRow(ImageSaying.leftOut, lists.missing),
        for (final list in lists.lists) ListRow(list),
      ];
  }
}

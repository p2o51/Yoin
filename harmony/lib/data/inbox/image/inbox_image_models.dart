/// A screenshot or photo kept in the Inbox (YOI-97, YOI-226; Android
/// data/local/InboxImageRow.kt): one or several per image entry
/// ([InboxKind.image]), kept beside the entries in the Inbox's files. The
/// picture itself is a copy in the app's own Inbox image folder; the text read
/// off it on the device and the songs that text named are kept here so neither
/// is worked out twice. Local to this device, like the rest of the Inbox.
library;

import 'package:flutter/foundation.dart';

import '../inbox_models.dart';
import 'image_song.dart';
import 'image_text.dart';
import 'song_candidates.dart';

export 'image_song.dart';

/// How reading a picture's text went ([InboxImage.textState]).
abstract final class ImageTextState {
  static const pending = 'pending';
  static const read = 'read';

  /// Read, nothing there.
  static const none = 'none';

  /// No text recognizer on the device yet (Android's Play services download;
  /// HarmonyOS's Core Vision Kit ships with the system, so it is never set here).
  static const waiting = 'waiting';
  static const failed = 'failed';

  /// 清除识别结果: the listener took what was read away; read again only when asked.
  static const cleared = 'cleared';
}

/// Whether the names in the text have been looked for ([InboxImage.songsState]).
abstract final class ImageSongsState {
  static const pending = 'pending';
  static const checked = 'checked';

  /// They were picked out but no account could be asked (offline, signed out,
  /// too slow, resting): the names show ([ImageSong.unlooked]) and are looked for again later.
  static const unreached = 'unreached';
}

/// One picture of an image entry and what was read off it.
@immutable
final class InboxImage {
  const InboxImage({
    String? id,
    required this.entryId,
    required this.filePath,
    required this.width,
    required this.height,
    required this.sizeBytes,
    required this.contentHash,
    required this.screenshot,
    this.mimeType,
    this.appName,
    this.textState = ImageTextState.pending,
    this.text,
    this.lines = const [],
    this.readAt,
    this.songsState = ImageSongsState.pending,
    this.songs,
    this.checkedAt,
    this.namesBy,
    this.names,
    this.position = 0,
    this.takenOutAt,
  }) : id = id ?? entryId;

  /// The picture's own id. One kept before an entry could have several goes by its entry's.
  final String id;
  final String entryId;

  /// The copy in the app's Inbox image folder (absolute path).
  final String filePath;
  final String? mimeType;
  final int width;
  final int height;
  final int sizeBytes;

  /// SHA-256 of the copy's bytes: the same picture shared twice is one entry, and once in it.
  final String contentHash;

  /// Looks like a screenshot (its name, its shape) rather than a photo.
  final bool screenshot;

  /// The app it was shared from, as it names itself ("微博"); null when picked or not known.
  final String? appName;
  final String textState;

  /// What was read, line by line in reading order; null until read.
  final String? text;
  final List<OcrLine> lines;
  final int? readAt;
  final String songsState;

  /// Every name looked for and what was found for it; null until checked.
  final List<ImageSong>? songs;
  final int? checkedAt;

  /// Who picked the names out of [text] (NamesBy's code); null until picked out.
  final String? namesBy;

  /// The names picked out of [text] by [namesBy]: kept so they are looked for
  /// again without asking a model again. Null until picked out, and again once the text is read anew.
  final List<SongCandidate>? names;

  /// Its place among the entry's pictures, as they were shared. Gaps mean nothing.
  final int position;

  /// Taken out of the entry then: it shows nowhere, and its row and copy wait for the Undo to be over.
  final int? takenOutAt;

  bool get shown => takenOutAt == null;

  List<ImageSong> get songList => songs ?? const [];

  /// The same picture in another entry (two pending links that turned out one).
  InboxImage forEntry(String entryId) => InboxImage._from(this, entryId: entryId);

  /// This picture in the place of [other], as another Yoin has it.
  InboxImage inPlaceOf(InboxImage other) => InboxImage._from(this, id: other.id, position: other.position);

  InboxImage at(int position, {String? id}) => InboxImage._from(this, id: id, position: position);

  /// This picture, its copy gone, with the copy [other] brings: it shows, and is read now if it couldn't be without.
  InboxImage withFileOf(InboxImage other) => InboxImage._(
    this,
    id,
    entryId,
    position,
    textState == ImageTextState.failed ? withStates(text: ImageTextState.pending)._reading : _reading,
    (null,),
    file: other,
  );

  /// [songs]: the ones that outlive a new reading (the listener's own).
  InboxImage withText(String state, String? text, List<OcrLine> lines, int? at, List<ImageSong>? songs) =>
      InboxImage._from(this, reading: (state, text, lines, at, ImageSongsState.pending, songs, null, null, null));

  /// Back to not read ([state] pending: read again; cleared: left until asked); [songs] stay.
  InboxImage cleared(String state, List<ImageSong>? songs) => withText(state, null, const [], null, songs);

  /// What was read off [other], the same picture in another entry: its text and the songs found there.
  InboxImage readAs(InboxImage? other) {
    if (other == null || readAt != null) return this;
    return InboxImage._from(
      this,
      reading: (
        other.textState,
        other.text,
        other.lines,
        other.readAt,
        other.songsState,
        other.songs?.where((s) => !s.byHand && !s.dismissed).toList(),
        other.checkedAt,
        other.namesBy,
        other.names,
      ),
    );
  }

  InboxImage withSongs(String state, List<ImageSong>? songs, int at) =>
      InboxImage._from(this, reading: (textState, text, lines, readAt, state, songs, at, namesBy, names));

  /// The songs changed one by one: a look-up of all of them still to come stays to come.
  InboxImage withSongsOnly(List<ImageSong> songs, {bool none = false}) => InboxImage._from(
    this,
    reading: (textState, text, lines, readAt, songsState, none ? null : songs, checkedAt, namesBy, names),
  );

  InboxImage withStates({String? text, String? songs}) => InboxImage._from(
    this,
    reading: (text ?? textState, this.text, lines, readAt, songs ?? songsState, this.songs, checkedAt, namesBy, names),
  );

  InboxImage withNames(String? by, List<SongCandidate> names) =>
      InboxImage._from(this, reading: (textState, text, lines, readAt, songsState, songs, checkedAt, by, names));

  InboxImage withNamesKept(List<SongCandidate>? names) =>
      InboxImage._from(this, reading: (textState, text, lines, readAt, songsState, songs, checkedAt, namesBy, names));

  InboxImage takenOut(int? at) => InboxImage._from(this, out: (at,));

  InboxImage._from(InboxImage it, {String? id, String? entryId, int? position, _Reading? reading, (int?,)? out})
    : this._(
        it,
        id ?? it.id,
        entryId ?? it.entryId,
        position ?? it.position,
        reading ?? it._reading,
        out ?? (it.takenOutAt,),
      );

  InboxImage._(InboxImage it, this.id, this.entryId, this.position, _Reading reading, (int?,) out, {InboxImage? file})
    : filePath = (file ?? it).filePath,
      mimeType = (file ?? it).mimeType,
      width = (file ?? it).width,
      height = (file ?? it).height,
      sizeBytes = (file ?? it).sizeBytes,
      contentHash = it.contentHash,
      screenshot = it.screenshot,
      appName = it.appName,
      textState = reading.$1,
      text = reading.$2,
      lines = reading.$3,
      readAt = reading.$4,
      songsState = reading.$5,
      songs = reading.$6,
      checkedAt = reading.$7,
      namesBy = reading.$8,
      names = reading.$9,
      takenOutAt = out.$1;

  _Reading get _reading => (textState, text, lines, readAt, songsState, songs, checkedAt, namesBy, names);

  Map<String, Object?> toJson() => {
    ..._json(songsState, songs, (s) => s.toJson()),
    'id': id,
    'position': position,
    'takenOutAt': ?takenOutAt,
    if (names != null) 'names': [for (final n in names!) n.toJson()],
  };

  /// As a Yoin from before an entry could have several pictures reads and
  /// writes it: one row an entry. A look-up no account answered is one still
  /// to come there, and songs not looked for yet are left out: it knows neither.
  Map<String, Object?> toBookJson() => _json(
    songsState == ImageSongsState.unreached ? ImageSongsState.pending : songsState,
    songs?.where((s) => s.state != ImageSong.unlooked).toList(),
    (s) => s.toBookJson(),
  );

  Map<String, Object?> _json(String songsState, List<ImageSong>? songs, Object? Function(ImageSong) song) => {
    'entryId': entryId,
    'filePath': filePath,
    'mimeType': ?mimeType,
    'width': width,
    'height': height,
    'sizeBytes': sizeBytes,
    'contentHash': contentHash,
    'screenshot': screenshot,
    'appName': ?appName,
    'textState': textState,
    'text': ?text,
    if (lines.isNotEmpty) 'lines': [for (final l in lines) l.toJson()],
    'readAt': ?readAt,
    'songsState': songsState,
    if (songs != null) 'songs': [for (final s in songs) song(s)],
    'checkedAt': ?checkedAt,
    'namesBy': ?namesBy,
  };

  static InboxImage? fromJson(Object? json) {
    if (json is! Map) return null;
    String? s(String k) => json[k] is String ? json[k] as String : null;
    int? n(String k) => json[k] is num ? (json[k] as num).toInt() : null;
    final entryId = s('entryId');
    final path = s('filePath');
    final hash = s('contentHash');
    if (entryId == null || path == null || hash == null) return null;
    final songs = json['songs'];
    final names = json['names'];
    return InboxImage(
      id: s('id'),
      entryId: entryId,
      filePath: path,
      mimeType: s('mimeType'),
      width: n('width') ?? 0,
      height: n('height') ?? 0,
      sizeBytes: n('sizeBytes') ?? 0,
      contentHash: hash,
      screenshot: json['screenshot'] == true,
      appName: s('appName'),
      textState: s('textState') ?? ImageTextState.pending,
      text: s('text'),
      lines: [for (final l in (json['lines'] as List?) ?? const []) ?OcrLine.fromJson(l)],
      readAt: n('readAt'),
      songsState: s('songsState') ?? ImageSongsState.pending,
      songs: songs is List ? [for (final x in songs) ?ImageSong.fromJson(x)] : null,
      checkedAt: n('checkedAt'),
      namesBy: s('namesBy'),
      names: names is List ? [for (final x in names) ?SongCandidate.fromJson(x)] : null,
      position: n('position') ?? 0,
      takenOutAt: n('takenOutAt'),
    );
  }
}

typedef _Reading = (
  String textState,
  String? text,
  List<OcrLine> lines,
  int? readAt,
  String songsState,
  List<ImageSong>? songs,
  int? checkedAt,
  String? namesBy,
  List<SongCandidate>? names,
);

/// A picture handed in to be kept: the [hash] of its bytes, and its row in the entry it goes to.
@immutable
final class InboxNewPicture {
  const InboxNewPicture(this.hash, this.row);

  final String hash;
  final InboxImage Function(String id, String entryId) row;
}

/// What keeping pictures did ([InboxRepository.keepImages]): the add, and the entry's pictures by their hash.
@immutable
final class InboxImageKept {
  const InboxImageKept({required this.result, required this.pictures});

  final InboxAddResult result;
  final Map<String, InboxImage> pictures;

  String get entryId => result.entryId;
  bool get created => result.created;
  bool get wasListed => result.wasListed;
}

/// What adding pictures to an entry did ([InboxRepository.addImages]); [fresh]: the hashes of those that weren't there.
@immutable
final class InboxImagesAdded {
  const InboxImagesAdded({required this.pictures, required this.fresh});

  final Map<String, InboxImage> pictures;
  final Set<String> fresh;
}

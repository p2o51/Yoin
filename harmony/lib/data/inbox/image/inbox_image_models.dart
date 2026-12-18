/// A screenshot or photo kept in the Inbox (YOI-97; Android
/// data/local/InboxImageRow.kt and data/inbox/image/ImageSongs.kt's
/// ImageSong): one per image entry ([InboxKind.image]), kept beside the
/// entries in the Inbox's JSON book (`images`; a book without it reads as
/// none). The picture itself is a copy in the app's own Inbox image folder;
/// the text read off it on the device and the songs that text named are kept
/// here so neither is worked out twice. Local to this device, like the rest
/// of the Inbox.
library;

import 'package:flutter/foundation.dart';

import '../inbox_models.dart';
import 'image_text.dart';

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
}

/// A name read off an Inbox picture and what Yoin's search made of it. Every
/// candidate keeps a state the listener can see: [found], [review], [notFound].
/// The song is the one in [profileId]'s account ([provider], [mediaId]);
/// [coverKey] is its cover there ([CoverRef.storageKey]). [saved]: put in that
/// library from here; [dismissed]: torn off (✕); [fixed]: picked by hand (改).
@immutable
final class ImageSong {
  const ImageSong({
    required this.key,
    required this.candidateTitle,
    required this.state,
    this.candidateArtist,
    this.lines = const [],
    this.profileId,
    this.provider,
    this.mediaId,
    this.title,
    this.artist,
    this.album,
    this.coverKey,
    this.durationSec,
    this.saved = false,
    this.dismissed = false,
    this.fixed = false,
  });

  // ImageVerdict's codes.
  static const found = 'found';
  static const review = 'review';
  static const notFound = 'not_found';

  final String key;
  final String candidateTitle;
  final String? candidateArtist;
  final String state;
  final List<int> lines;
  final String? profileId;
  final String? provider;
  final String? mediaId;
  final String? title;
  final String? artist;
  final String? album;
  final String? coverKey;
  final int? durationSec;
  final bool saved;
  final bool dismissed;
  final bool fixed;

  bool get isFound => state == found && mediaId != null;

  /// What to search for it again (改): the words read.
  String get query => [candidateTitle, ?candidateArtist].join(' ');

  ImageSong copyWith({
    String? state,
    String? profileId,
    String? provider,
    String? mediaId,
    String? title,
    String? artist,
    String? album,
    String? coverKey,
    int? durationSec,
    bool? saved,
    bool? dismissed,
    bool? fixed,
  }) => ImageSong(
    key: key,
    candidateTitle: candidateTitle,
    candidateArtist: candidateArtist,
    state: state ?? this.state,
    lines: lines,
    profileId: profileId ?? this.profileId,
    provider: provider ?? this.provider,
    mediaId: mediaId ?? this.mediaId,
    title: title ?? this.title,
    artist: artist ?? this.artist,
    album: album ?? this.album,
    coverKey: coverKey ?? this.coverKey,
    durationSec: durationSec ?? this.durationSec,
    saved: saved ?? this.saved,
    dismissed: dismissed ?? this.dismissed,
    fixed: fixed ?? this.fixed,
  );

  Map<String, Object?> toJson() => {
    'key': key,
    'candidateTitle': candidateTitle,
    'candidateArtist': ?candidateArtist,
    'state': state,
    'lines': lines,
    'profileId': ?profileId,
    'provider': ?provider,
    'mediaId': ?mediaId,
    'title': ?title,
    'artist': ?artist,
    'album': ?album,
    'coverKey': ?coverKey,
    'durationSec': ?durationSec,
    if (saved) 'saved': true,
    if (dismissed) 'dismissed': true,
    if (fixed) 'fixed': true,
  };

  static ImageSong? fromJson(Object? json) {
    if (json is! Map) return null;
    String? s(String k) => json[k] is String ? json[k] as String : null;
    final key = s('key');
    final candidate = s('candidateTitle');
    final state = s('state');
    if (key == null || candidate == null || state == null) return null;
    return ImageSong(
      key: key,
      candidateTitle: candidate,
      candidateArtist: s('candidateArtist'),
      state: state,
      lines: [for (final l in (json['lines'] as List?) ?? const []) if (l is num) l.toInt()],
      profileId: s('profileId'),
      provider: s('provider'),
      mediaId: s('mediaId'),
      title: s('title'),
      artist: s('artist'),
      album: s('album'),
      coverKey: s('coverKey'),
      durationSec: json['durationSec'] is num ? (json['durationSec'] as num).toInt() : null,
      saved: json['saved'] == true,
      dismissed: json['dismissed'] == true,
      fixed: json['fixed'] == true,
    );
  }
}

/// One image entry's picture and what was read off it.
@immutable
final class InboxImage {
  const InboxImage({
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
  });

  final String entryId;

  /// The copy in the app's Inbox image folder (absolute path).
  final String filePath;
  final String? mimeType;
  final int width;
  final int height;
  final int sizeBytes;

  /// SHA-256 of the copy's bytes: the same picture shared twice is one entry.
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

  /// Who picked the names out of [text] (NamesBy's code); null until checked.
  final String? namesBy;

  List<ImageSong> get songList => songs ?? const [];

  /// The same picture, [entryId] another entry's (two pending links that turned out one).
  InboxImage forEntry(String id) => _copy(entryId: id);

  InboxImage withText(String state, String? text, List<OcrLine> lines, int at) => InboxImage(
    entryId: entryId,
    filePath: filePath,
    mimeType: mimeType,
    width: width,
    height: height,
    sizeBytes: sizeBytes,
    contentHash: contentHash,
    screenshot: screenshot,
    appName: appName,
    textState: state,
    text: text,
    lines: lines,
    readAt: at,
  );

  /// Back to not read ([state] pending: read again; cleared: left until asked).
  InboxImage cleared(String state) => InboxImage(
    entryId: entryId,
    filePath: filePath,
    mimeType: mimeType,
    width: width,
    height: height,
    sizeBytes: sizeBytes,
    contentHash: contentHash,
    screenshot: screenshot,
    appName: appName,
    textState: state,
  );

  InboxImage withSongs(List<ImageSong>? songs, int at) =>
      _copy(songsState: ImageSongsState.checked, songs: songs, checkedAt: at, keepSongs: false);

  /// The names looked for again: the songs dropped, the check pending.
  InboxImage songsPending() => InboxImage(
    entryId: entryId,
    filePath: filePath,
    mimeType: mimeType,
    width: width,
    height: height,
    sizeBytes: sizeBytes,
    contentHash: contentHash,
    screenshot: screenshot,
    appName: appName,
    textState: textState,
    text: text,
    lines: lines,
    readAt: readAt,
  );

  InboxImage withTextState(String state) => _copy(textState: state);

  InboxImage withNamesBy(String? namesBy) => _copy(namesBy: namesBy, keepNamesBy: false);

  InboxImage _copy({
    String? entryId,
    String? textState,
    String? songsState,
    List<ImageSong>? songs,
    int? checkedAt,
    bool keepSongs = true,
    String? namesBy,
    bool keepNamesBy = true,
  }) => InboxImage(
    entryId: entryId ?? this.entryId,
    filePath: filePath,
    mimeType: mimeType,
    width: width,
    height: height,
    sizeBytes: sizeBytes,
    contentHash: contentHash,
    screenshot: screenshot,
    appName: appName,
    textState: textState ?? this.textState,
    text: text,
    lines: lines,
    readAt: readAt,
    songsState: songsState ?? this.songsState,
    songs: keepSongs ? this.songs : songs,
    checkedAt: checkedAt ?? this.checkedAt,
    namesBy: keepNamesBy ? this.namesBy : namesBy,
  );

  Map<String, Object?> toJson() => {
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
    if (songs != null) 'songs': [for (final s in songs!) s.toJson()],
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
    return InboxImage(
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
    );
  }
}

/// What keeping a picture did ([InboxRepository.keepImage]): the add, and
/// whether the copy kept before (and what was read off it) was reused.
@immutable
final class InboxImageKept {
  const InboxImageKept({required this.result, required this.reusedCopy});

  final InboxAddResult result;
  final bool reusedCopy;

  String get entryId => result.entryId;
  bool get created => result.created;
  bool get wasListed => result.wasListed;
}

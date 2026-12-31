import 'dart:async';
import 'dart:io';

import 'package:yoin/data/inbox/image/account_asking.dart';
import 'package:yoin/data/inbox/image/image_song_finder.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/inbox_image_models.dart';
import 'package:yoin/data/inbox/image/inbox_images.dart';
import 'package:yoin/data/inbox/image/song_name_models.dart';
import 'package:yoin/data/inbox/inbox_matcher.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/openin/music_link_resolver.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/data/source/music_source.dart';

import 'inbox_fakes.dart';

/// How the accounts of a [PictureBench] answer: reached, not reached (signed out, offline), or never (a hung search).
enum Reach { yes, no, hangs }

/// The Inbox with pictures whose words are told ([said]) and accounts held in
/// memory: the real repository, worker and look-ups over them.
class PictureBench implements InboxTextReader, InboxAccounts {
  PictureBench({
    InboxReleaseMode mode = InboxReleaseMode.unlimited,
    MemoryInboxBookStorage? storage,
    this.links,
    Directory? dir,
  }) : storage = storage ?? MemoryInboxBookStorage(),
       dir = dir ?? Directory.systemTemp.createTempSync('inbox-pictures') {
    repository = InboxRepository(
      this.storage,
      clock: () => ++now,
      newId: () => 'n${++_ids}',
      releaseMode: mode,
      debug: false,
    );
  }

  static int _ids = 0;

  final MemoryInboxBookStorage storage;
  final MusicLinkLookup? links;
  late final InboxRepository repository;
  late InboxImages images;
  final Directory dir;

  /// Moves by itself, and by hand.
  int now = 1000;

  /// What is written on the picture of this file name.
  final said = <String, List<String>>{};
  int reads = 0;

  /// Held: a picture is read once it opens.
  Completer<void>? readGate;

  final sources = <String, InboxFakeSource>{'nav': InboxFakeSource()};
  Reach reach = Reach.yes;
  int asked = 0;

  /// Held: an account answers once it opens.
  Completer<void>? gate;

  InboxFakeSource get nav => sources['nav']!;

  /// The account [id] has [songs], whatever it is asked for.
  void has(List<Track> songs, {String id = 'nav'}) =>
      (sources[id] ??= InboxFakeSource()).results = SearchResults(tracks: songs);

  InboxImages open({
    ImageNameReader? names,
    List<Duration> retryDelays = const [],
    Duration accountTimeout = const Duration(milliseconds: 300),
    AccountAsking? asking,
  }) => images = InboxImages(
    repository: repository,
    reader: this,
    finder: ImageSongFinder(this, accountTimeout: accountTimeout, asking: asking),
    directory: () async => dir,
    names: names,
    links: links,
    clock: () => ++now,
    retryDelays: retryDelays,
  );

  void close() {
    images.dispose();
    if (dir.existsSync()) dir.deleteSync(recursive: true);
  }

  /// The picture [name], with [lines] on it, as the platform copied it in.
  ImageIntake picture(String name, [List<String> lines = const []]) {
    said[name] = lines;
    final file = File('${dir.path}/$name-${++_ids}.png')..writeAsBytesSync([1, 2, 3]);
    return ImageIntake(
      status: ImageIntake.kept,
      name: 'Screenshot_$name.png',
      path: file.path,
      hash: name,
      mimeType: 'image/png',
      width: 1080,
      height: 2400,
      sizeBytes: 3,
    );
  }

  Future<List<ImageKept>> share(List<ImageIntake> pictures, {String? into}) async => [
    for (final k in await images.keepTogether(pictures, origin: InboxOrigin.shared, appName: 'Weibo', into: into))
      k as ImageKept,
  ];

  /// One entry with [pictures], read and looked through.
  Future<String> keep(Map<String, List<String>> pictures) async {
    final kept = await share([for (final e in pictures.entries) picture(e.key, e.value)]);
    await images.idle();
    return kept.first.entryId;
  }

  /// The one picture of an entry, looked through, with [songs] on its list.
  Future<String> withSongs(List<ImageSong> songs) async {
    final id = await keep({'p${++_ids}': const []});
    await repository.setImageText(id, ImageTextState.read, '', const []);
    await repository.setImageSongs(id, songs);
    return id;
  }

  List<ImageSong> songs(String entryId) => [for (final s in repository.pictures(entryId).songs) s.song];

  /// What the songs of [entryId] are called, in the list's order.
  List<String> names(String entryId) => [for (final s in songs(entryId)) s.title ?? s.candidateTitle];

  List<String> hashes(String entryId) => [for (final p in repository.pictures(entryId).shown) p.contentHash];

  List<String> get files => [
    for (final f in dir.listSync(recursive: true))
      if (f is File) f.path,
  ];

  // ── the reader ────────────────────────────────────────────────────────────

  @override
  Future<OcrText> read(String path) async {
    reads++;
    await readGate?.future;
    final name = path.split(Platform.pathSeparator).last;
    final lines = said[name.substring(0, name.lastIndexOf('-'))]!;
    return OcrText(ocr(lines));
  }

  static List<OcrLine> ocr(List<String> lines) => [
    for (final (i, l) in lines.indexed) OcrLine(l, 10, 100 + i * 80, 600, 140 + i * 80),
  ];

  // ── the accounts ──────────────────────────────────────────────────────────

  @override
  Future<List<Profile>> profiles() async => [
    for (final e in sources.entries) Profile(id: e.key, provider: e.value.provider, displayName: e.key),
  ];

  @override
  Future<String?> activeProfileId() async => sources.keys.firstOrNull;

  @override
  Future<T?> withSource<T>(String profileId, Future<T> Function(MusicSource source) block) async {
    asked++;
    switch (reach) {
      case Reach.no:
        return null;
      case Reach.hangs:
        return Completer<T?>().future;
      case Reach.yes:
        await gate?.future;
        final source = sources[profileId];
        return source == null ? null : await block(source);
    }
  }
}

/// A model that names what [answer] says, counted.
class FakeNameModel implements SongNameModel {
  FakeNameModel(this.answer);

  List<AiSongName>? Function(String text) answer;
  int asked = 0;

  @override
  Future<List<AiSongName>?> names(String text) async {
    asked++;
    return answer(text);
  }
}

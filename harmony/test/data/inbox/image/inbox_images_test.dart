import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_song_finder.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/inbox_image_models.dart';
import 'package:yoin/data/inbox/image/inbox_images.dart';
import 'package:yoin/data/inbox/image/song_name_models.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/model/model.dart';

import '../../../support/inbox_fakes.dart';

/// A text reader answering [lines] for every picture (or failing).
class _FakeReader implements InboxTextReader {
  _FakeReader(this.lines);

  List<OcrLine> lines;
  Object? fail;
  final reads = <String>[];

  @override
  Future<OcrText> read(String path) async {
    reads.add(path);
    if (fail != null) throw fail!;
    return OcrText(lines);
  }
}

Track _track(String id, String title, String artist) =>
    Track(id: MediaId.subsonic(id), title: title, artist: artist, coverArt: CoverUrl('https://c.test/$id.jpg'));

void main() {
  late Directory dir;
  late int clock;
  late MemoryInboxBookStorage storage;
  late InboxRepository repository;
  var ids = 0;

  InboxRepository newRepository() => InboxRepository(
    storage,
    clock: () => clock,
    newId: () => 'e${++ids}',
    releaseMode: InboxReleaseMode.cap10,
    debug: false,
  );

  setUp(() {
    dir = Directory.systemTemp.createTempSync('inbox-images');
    clock = 1_000_000;
    storage = MemoryInboxBookStorage();
    repository = newRepository();
  });

  tearDown(() {
    if (dir.existsSync()) dir.deleteSync(recursive: true);
  });

  String copy(String name) {
    final f = File('${dir.path}/$name')..writeAsBytesSync([1, 2, 3]);
    return f.path;
  }

  ImageIntake intake(String path, {String hash = 'abc', String? name, String mime = 'image/png', int w = 1080, int h = 2400}) =>
      ImageIntake(status: ImageIntake.kept, name: name, path: path, hash: hash, mimeType: mime, width: w, height: h, sizeBytes: 3);

  group('InboxRepository pictures', () {
    test('should_readABookFromBeforePictures_asNone', () async {
      storage.text = jsonEncode({
        'version': 1,
        'entries': [
          {
            'id': 'a',
            'kind': 'song',
            'title': '晴天',
            'artist': '周杰伦',
            'origin': 'searched',
            'dedupeKey': 'song|晴天|周杰伦',
            'state': 'inbox',
            'addedAt': 1,
            'listedAt': 1,
            'updatedAt': 1,
          },
        ],
      });
      await repository.ready();
      expect(repository.items.single.entry.title, '晴天');
      expect(repository.listedPictures, isEmpty);
    });

    test('should_keepThePictureAndWhatWasRead_acrossARestart', () async {
      final images = InboxImages(
        repository: repository,
        reader: _FakeReader(const []),
        finder: ImageSongFinder(FakeInboxAccounts({})),
        directory: () async => dir,
      );
      final kept = await images.keep(intake(copy('a.png'), name: 'Screenshot_2026.png'), origin: InboxOrigin.shared, appName: '微博');
      expect(kept, isA<ImageKept>());
      final id = (kept as ImageKept).entryId;
      await repository.setImageText(id, ImageTextState.read, '晴天\n周杰伦', const [
        OcrLine('晴天', 0, 0, 100, 20),
        OcrLine('周杰伦', 0, 30, 100, 50),
      ]);
      await repository.flush();

      final again = newRepository();
      await again.ready();
      final entry = again.entry(id)!;
      expect(entry.kind, InboxKind.image);
      expect(entry.origin, InboxOrigin.shared);
      expect(entry.originService, '微博');
      final image = again.image(id)!;
      expect(image.screenshot, isTrue);
      expect(image.text, '晴天\n周杰伦');
      expect(image.lines, hasLength(2));
      expect(image.songsState, ImageSongsState.pending);
      images.dispose();
    });

    test('should_bringTheSamePictureToTheTop_andReuseItsCopy_when_keptAgain', () async {
      final images = InboxImages(
        repository: repository,
        reader: _FakeReader(const []),
        finder: ImageSongFinder(FakeInboxAccounts({})),
        directory: () async => dir,
      );
      final first = await images.keep(intake(copy('a.png')), origin: InboxOrigin.picked) as ImageKept;
      clock += 1000;
      final secondPath = copy('b.png');
      final second = await images.keep(intake(secondPath), origin: InboxOrigin.shared) as ImageKept;
      expect(second.entryId, first.entryId);
      expect(second.wasListed, isTrue);
      expect(File(secondPath).existsSync(), isFalse, reason: 'the copy kept before stays; the new one goes');
      expect(repository.items, hasLength(1));
      images.dispose();
    });

    test('should_forgetThePicture_when_itsAddIsUndone', () async {
      final result = await repository.keepImages(
        [InboxNewPicture('h', (id, entryId) => InboxImage(
          id: id,
          entryId: entryId,
          filePath: '/x.png',
          width: 1,
          height: 1,
          sizeBytes: 1,
          contentHash: 'h',
          screenshot: false,
        ))],
        origin: InboxOrigin.picked,
        appName: null,
        copyExists: (_) => true,
      );
      expect(repository.image(result.entryId), isNotNull);
      await repository.undo(result.result);
      expect(repository.image(result.entryId), isNull);
      expect(repository.entry(result.entryId), isNull);
    });
  });

  group('InboxImages', () {
    test('should_readTheText_pickTheNames_andFindTheSongs', () async {
      final source = InboxFakeSource(
        byQuery: {
          '晴天 周杰伦': SearchResults(tracks: [_track('1', '晴天', '周杰伦')]),
        },
      );
      final reader = _FakeReader(const [OcrLine('歌名：晴天', 0, 0, 200, 20), OcrLine('歌手：周杰伦', 0, 30, 200, 50)]);
      final images = InboxImages(
        repository: repository,
        reader: reader,
        finder: ImageSongFinder(FakeInboxAccounts({'p1': source})),
        directory: () async => dir,
        names: ImageNameReader.rulesOnly(),
      );
      final kept = await images.keep(intake(copy('a.png')), origin: InboxOrigin.picked) as ImageKept;
      await images.idle();
      final image = repository.image(kept.entryId)!;
      expect(image.textState, ImageTextState.read);
      expect(image.songsState, ImageSongsState.checked);
      expect(image.namesBy, NamesBy.rules.code);
      final song = image.songList.single;
      expect(song.state, ImageSong.found);
      expect(song.title, '晴天');
      expect(song.profileId, 'p1');
      expect(song.mediaId, '1');
      expect(song.coverKey, 'https://c.test/1.jpg');
      images.dispose();
    });

    test('should_keepTheReadFailed_andTryAgain_when_thePageOpens', () async {
      final reader = _FakeReader(const [])..fail = Exception('no ocr');
      final images = InboxImages(
        repository: repository,
        reader: reader,
        finder: ImageSongFinder(FakeInboxAccounts({})),
        directory: () async => dir,
        retryDelays: const [],
      );
      final kept = await images.keep(intake(copy('a.png')), origin: InboxOrigin.picked) as ImageKept;
      await images.idle();
      expect(repository.image(kept.entryId)!.textState, ImageTextState.failed);
      reader
        ..fail = null
        ..lines = const [OcrLine('nothing here', 0, 0, 10, 10)];
      await images.opened(kept.entryId);
      await images.idle();
      expect(repository.image(kept.entryId)!.textState, ImageTextState.read);
      images.dispose();
    });

    test('should_markAPictureWithNoWords_none', () async {
      final images = InboxImages(
        repository: repository,
        reader: _FakeReader(const []),
        finder: ImageSongFinder(FakeInboxAccounts({})),
        directory: () async => dir,
      );
      final kept = await images.keep(intake(copy('a.jpg'), mime: 'image/jpeg', w: 4000, h: 3000), origin: InboxOrigin.picked)
          as ImageKept;
      await images.idle();
      final image = repository.image(kept.entryId)!;
      expect(image.textState, ImageTextState.none);
      expect(image.screenshot, isFalse);
      images.dispose();
    });

    test('should_findTheSongs_when_lookedForAgainAfterAnAccountIsAdded', () async {
      final accounts = FakeInboxAccounts({'p1': InboxFakeSource()});
      final images = InboxImages(
        repository: repository,
        reader: _FakeReader(const [OcrLine('歌名：晴天', 0, 0, 200, 20), OcrLine('歌手：周杰伦', 0, 30, 200, 50)]),
        finder: ImageSongFinder(accounts),
        directory: () async => dir,
      );
      final kept = await images.keep(intake(copy('a.png')), origin: InboxOrigin.picked) as ImageKept;
      await images.idle();
      expect(repository.image(kept.entryId)!.songList.single.state, ImageSong.notFound);
      accounts.sources['p2'] = InboxFakeSource(
        byQuery: {
          '晴天 周杰伦': SearchResults(tracks: [_track('1', '晴天', '周杰伦')]),
        },
      );
      await images.recheck(kept.entryId);
      await images.idle();
      final song = repository.image(kept.entryId)!.songList.single;
      expect(song.state, ImageSong.found);
      expect(song.profileId, 'p2');
      images.dispose();
    });

    test('should_clearWhatWasRead_andReadAgainOnlyWhenAsked', () async {
      final reader = _FakeReader(const [OcrLine('hello', 0, 0, 10, 10)]);
      final images = InboxImages(
        repository: repository,
        reader: reader,
        finder: ImageSongFinder(FakeInboxAccounts({})),
        directory: () async => dir,
      );
      final kept = await images.keep(intake(copy('a.png')), origin: InboxOrigin.picked) as ImageKept;
      await images.idle();
      await images.clear(kept.entryId);
      images.poke();
      await images.idle();
      expect(repository.image(kept.entryId)!.textState, ImageTextState.cleared);
      expect(repository.image(kept.entryId)!.text, isNull);
      await images.reread(kept.entryId);
      await images.idle();
      expect(repository.image(kept.entryId)!.textState, ImageTextState.read);
      images.dispose();
    });

    test('should_sweepTheCopy_onceItsEntryHasLeftForLongerThanTheGrace', () async {
      final images = InboxImages(
        repository: repository,
        reader: _FakeReader(const []),
        finder: ImageSongFinder(FakeInboxAccounts({})),
        directory: () async => dir,
        clock: () => clock,
      );
      final path = copy('a.png');
      final stray = File('${dir.path}/stray.part')..writeAsBytesSync([0]);
      stray.setLastModifiedSync(DateTime.fromMillisecondsSinceEpoch(0));
      final kept = await images.keep(intake(path), origin: InboxOrigin.picked) as ImageKept;
      await images.idle();
      await repository.archive(kept.entryId);
      await images.sweep();
      expect(File(kept.filePath).existsSync(), isTrue, reason: 'Undo still has its time');
      clock += InboxImages.graceMs + 1;
      await images.sweep();
      expect(File(kept.filePath).existsSync(), isFalse);
      expect(stray.existsSync(), isFalse);
      expect(repository.image(kept.entryId), isNull);
      images.dispose();
    });

    test('should_tellAScreenshot_byItsName_orItsShape', () {
      expect(InboxImages.looksLikeScreenshot('Screenshot_20261217.jpg', 'image/jpeg', 1080, 1080), isTrue);
      expect(InboxImages.looksLikeScreenshot('截屏2026-12-17.jpg', 'image/jpeg', 1080, 1080), isTrue);
      expect(InboxImages.looksLikeScreenshot('IMG_1.png', 'image/png', 1080, 2400), isTrue);
      expect(InboxImages.looksLikeScreenshot('IMG_1.jpg', 'image/jpeg', 1080, 2400), isFalse);
      expect(InboxImages.looksLikeScreenshot(null, 'image/png', 1600, 1200), isFalse);
    });

    test('should_readThePlatformsIntakeMap', () {
      final kept = ImageIntake.fromMap({
        'status': 'kept',
        'name': 'a.png',
        'path': '/files/inbox/images/x.png',
        'hash': 'ff',
        'mime': 'image/png',
        'width': 10,
        'height': 20,
        'size': 30,
      });
      expect(kept.status, ImageIntake.kept);
      expect(kept.width, 10);
      expect(ImageIntake.fromMap({'status': 'kept'}).status, ImageIntake.failed);
      expect(ImageIntake.fromMap({'status': 'not_image'}).status, ImageIntake.notImage);
    });
  });
}

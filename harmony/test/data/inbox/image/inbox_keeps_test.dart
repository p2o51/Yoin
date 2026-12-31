import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/copied_text.dart';
import 'package:yoin/data/inbox/image/inbox_image_models.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/music_link_resolver.dart';
import 'package:yoin/platform/storage/app_files.dart';

import '../../../support/inbox_fakes.dart';
import '../../../support/inbox_picture_bench.dart';

/// No room, or a file that can't be read this once.
class _Flaky extends MemoryInboxBookStorage {
  bool failBook = false;
  bool failPictures = false;
  bool blindBook = false;
  bool blindPictures = false;

  @override
  Future<String?> read() async => blindBook ? throw const FileSystemException('Input/output error') : super.read();

  @override
  Future<String?> readPictures() async =>
      blindPictures ? throw const FileSystemException('Input/output error') : super.readPictures();

  @override
  Future<void> write(String json) async =>
      failBook ? throw const FileSystemException('No space left on device') : super.write(json);

  @override
  Future<void> writePictures(String json) async =>
      failPictures ? throw const FileSystemException('No space left on device') : super.writePictures(json);
}

class _Files implements AppFilesHost {
  _Files(this.dir);
  final Directory dir;

  @override
  dynamic noSuchMethod(Invocation invocation) => Future<Directory?>.value(dir);
}

/// Short links lead to a song once [gate] opens.
class _Links implements MusicLinkLookup {
  final gate = Completer<void>();

  @override
  Future<MusicLink?> resolve(MusicLink link) async {
    await gate.future;
    return MusicLinkParser.parse('https://open.spotify.com/track/7k8L9m0N1o2P3q4R5s6T7u');
  }

  @override
  Future<MusicLinkMetadata?> metadata(MusicLink link) async =>
      MusicLinkMetadata(kind: link.kind, title: 'Paper Boats', artist: 'Otto Vale');
}

const _text = '1. 夜の庭 / 白瀬ナギ\n2. Citron / Otto Vale\n3. Glass Harbour / The Paper Lamps';
const _shortLink = 'https://spotify.link/AbCdEf12';

/// Nothing the listener kept gets lost: not when a save fails or a file can't
/// be read, not when the same picture comes again, and nothing taken away comes back.
void main() {
  PictureBench make({MemoryInboxBookStorage? storage, _Links? links, Directory? dir}) {
    final bench = PictureBench(storage: storage, links: links, dir: dir)
      ..has([song('lemon', 'Lemon', '米津玄師'), song('sunny', '晴天', '周杰伦')])
      ..open();
    addTearDown(bench.close);
    return bench;
  }

  /// Yoin started again, a while later, over the same files.
  Future<PictureBench> reopened(PictureBench was) async {
    await was.repository.flush();
    final again = make(storage: was.storage, dir: was.dir);
    again.said.addAll(was.said);
    again.now = DateTime.now().millisecondsSinceEpoch + 100000;
    await again.repository.ready();
    return again;
  }

  Future<String> two(PictureBench bench) => bench.keep({
    'a': ['Lemon - 米津玄師'],
    'b': ['晴天 - 周杰伦'],
  });

  Future<void> bring(PictureBench bench, String id) =>
      bench.images.copied.bring(id, CopiedTextReader.read(_text), _text);

  Future<void> other(PictureBench bench) async {
    await bench.repository.add(
      const InboxDraft(kind: InboxKind.song, title: 'Side Street', artist: 'Mira', origin: InboxOrigin.searched),
    );
    await bench.repository.flush();
  }

  void agedCopies(PictureBench bench) {
    for (final f in bench.files) {
      File(f).setLastModifiedSync(DateTime(2020));
    }
  }

  group('a save that failed', () {
    for (final which in ['book', 'pictures']) {
      test('should_beMadeUpForWithTheNextChange_when_itWasThe$which', () async {
        final storage = _Flaky();
        final bench = make(storage: storage);
        final id = await two(bench);
        await bench.repository.flush();
        which == 'book' ? storage.failBook = true : storage.failPictures = true;
        await bring(bench, id);
        await bench.repository.flush();
        storage.failBook = storage.failPictures = false;
        await other(bench);
        final before = bench.names(id);
        expect(before, hasLength(5));

        final again = await reopened(bench);
        expect(again.names(id), before);
        expect(again.repository.copiedOf(id), hasLength(1));
        expect(again.hashes(id), ['a', 'b']);
      });
    }

    test('should_keepEveryCopy_when_theFirstSaveOfThePicturesFailed', () async {
      final storage = _Flaky()..failPictures = true;
      final bench = make(storage: storage);
      final id = await two(bench);
      await bench.repository.flush();
      storage.failPictures = false;
      await other(bench);
      agedCopies(bench);
      final again = await reopened(bench);
      await again.images.sweep();
      expect(again.hashes(id), ['a', 'b']);
      expect(again.files, hasLength(2));
    });
  });

  group('only the book was written', () {
    test('should_overwriteNoOtherPicture_when_theFirstWasPutBack', () async {
      final storage = _Flaky();
      final bench = make(storage: storage);
      final id = await two(bench);
      await bench.images.takePictureOut(id);
      await bench.repository.flush();
      storage.failPictures = true;
      await bench.images.putPictureBack(id);

      final again = await reopened(bench);
      storage.failPictures = false;
      agedCopies(again);
      await again.images.sweep();
      expect(again.hashes(id), ['a', 'b']);
      expect(again.names(id), ['Lemon', '晴天']);
      expect(again.files, hasLength(2));
    });

    test('should_haveThePictureOnlyTheBookKnows_besideTheOthers', () async {
      final storage = _Flaky();
      final bench = make(storage: storage);
      final id = await bench.keep({
        'a': ['Lemon - 米津玄師'],
      });
      await bench.repository.flush();
      storage.failPictures = true;
      await bench.share([
        bench.picture('b', ['晴天 - 周杰伦']),
      ], into: id);
      await bench.images.idle();
      await bench.images.takePictureOut(id);

      final again = await reopened(bench);
      expect(again.hashes(id), ['a', 'b']);
      expect(again.names(id), ['Lemon', '晴天']);
      expect({for (final p in again.repository.pictures(id).rows) p.id}, hasLength(2));
    });
  });

  group('the same picture again after its copy has gone', () {
    test('should_keepTheRow_andTakeTheNewFile', () async {
      final bench = make();
      final id = await bench.keep({
        'a': ['Lemon - 米津玄師'],
      });
      await bench.images.add(id, ImageSong.fromWords('糸 中島みゆき'));
      await bring(bench, id);
      final before = bench.names(id);
      expect(before, hasLength(5));
      for (final f in bench.files) {
        File(f).deleteSync();
      }
      final kept = await bench.share([
        bench.picture('a', ['Lemon - 米津玄師']),
      ]);
      await bench.images.idle();
      expect(kept.single.entryId, id);
      expect(bench.names(id), before);
      expect(bench.repository.copiedOf(id), hasLength(1));
      expect(File(bench.repository.image(id)!.filePath).existsSync(), isTrue);
    });

    test('should_beReadNow_when_itCouldNotBeWithoutItsCopy', () async {
      final bench = make();
      final id = await bench.keep({
        'a': ['Lemon - 米津玄師'],
      });
      for (final f in bench.files) {
        File(f).deleteSync();
      }
      await bench.images.reread(id);
      await bench.images.idle();
      expect(bench.repository.image(id)!.textState, ImageTextState.failed);
      await bench.share([
        bench.picture('a', ['Lemon - 米津玄師']),
      ]);
      await bench.images.idle();
      expect(bench.names(id), ['Lemon']);
    });
  });

  group('a file that can not be read', () {
    test('should_keepTheCopiesAndTheBooksPictures_when_itIsThePictures', () async {
      final storage = _Flaky();
      final bench = make(storage: storage);
      final id = await two(bench);
      await bench.repository.flush();
      storage.blindPictures = true;
      agedCopies(bench);
      final again = await reopened(bench);
      storage.blindPictures = false;
      await again.images.sweep();
      await other(again);
      expect(again.hashes(id), ['a']);
      expect(again.names(id), ['Lemon']);
      expect(again.files, hasLength(2));

      // Nor the next time: the pictures put aside may still name them.
      final later = await reopened(again);
      await later.images.sweep();
      expect(later.files, hasLength(2));
    });

    test('should_sweepNothingOfThem_when_thePicturesFileIsEmpty', () async {
      final bench = make();
      await two(bench);
      await bench.repository.flush();
      bench.storage.pictures = '';
      agedCopies(bench);
      final again = await reopened(bench);
      await again.images.sweep();
      expect(again.files, hasLength(2));
    });

    for (final how in ['unread', 'cut short', 'missing', 'empty']) {
      test('should_keepThePicturesWithTheirSongs_when_theBookIs_$how', () async {
        final storage = _Flaky();
        final bench = make(storage: storage);
        final id = await two(bench);
        await bring(bench, id);
        await bench.repository.flush();
        final before = bench.names(id);
        switch (how) {
          case 'unread':
            storage.blindBook = true;
          case 'cut short':
            storage.text = storage.text!.substring(0, 200);
          case 'missing':
            storage.text = null;
          case 'empty':
            storage.text = '';
        }
        agedCopies(bench);
        final again = await reopened(bench);
        storage.blindBook = false;
        await again.images.sweep();
        await other(again);
        expect(again.repository.listedPictures.keys, [id]);
        expect(again.names(id), before);
        expect(again.files, hasLength(2));

        final later = await reopened(again);
        expect(later.names(id), before);
        expect(later.repository.copiedOf(id), hasLength(1));
        expect(later.repository.items, hasLength(2));
      });
    }

    for (final (name, own) in [('inbox.json', 'entries'), ('pictures.json', 'images')]) {
      test('should_layItAsideAsItIs_when_itIs_$name', () async {
        final root = Directory.systemTemp.createTempSync('inbox-book');
        addTearDown(() => root.deleteSync(recursive: true));
        final folder = Directory('${root.path}/inbox')..createSync();
        final broken = '{"version":1,"$own":[{"id":"x"';
        File('${folder.path}/$name').writeAsStringSync(broken);
        final repository = InboxRepository(FileInboxBookStorage(_Files(root)), debug: false);
        await repository.ready();
        await repository.add(
          const InboxDraft(kind: InboxKind.song, title: 'Side Street', artist: 'Mira', origin: InboxOrigin.searched),
        );
        await repository.flush();
        final kept = [
          for (final f in folder.listSync().whereType<File>())
            if (f.readAsStringSync() == broken) f.path,
        ];
        expect(kept, hasLength(1));
        expect(kept.single, isNot(endsWith('/$name')));
        expect(jsonDecode(File('${folder.path}/inbox.json').readAsStringSync()), isA<Map<String, dynamic>>());
      });
    }
  });

  group('a picture taken out', () {
    for (final third in [false, true]) {
      test('should_leaveTheSongPutOnFromIt_when_itWasTornOffAnotherBefore${third ? '_ofThree' : ''}', () async {
        final bench = make();
        final id = await bench.keep({
          'a': [''],
          'b': [''],
          if (third) 'c': [''],
        });
        final [first, second, ...] = bench.repository.pictures(id).shown;
        final song = ImageSong.fromWords('First Love');
        await bench.images.add(id, song, on: {first.id: const []});
        await bench.images.remove(id, song.key);
        await bench.images.add(id, song, on: {second.id: const []});
        await bench.images.takePictureOut(second.id);
        expect(bench.names(id), ['First Love']);
        bench.now += 40000;
        await bench.images.sweep();
        expect(bench.names(id), ['First Love']);
        final own = bench.repository.image(first.id)!.songList.where((s) => s.key == song.key);
        expect(own.single.dismissed, isFalse);
      });
    }
  });

  group('an answer that comes late', () {
    test('should_bringNothingBack_when_theReadingWasClearedMeanwhile', () async {
      final bench = make()..gate = Completer<void>();
      final kept = await bench.share([
        bench.picture('a', ['Lemon - 米津玄師']),
      ]);
      final id = kept.single.entryId;
      while (bench.asked == 0) {
        await Future<void>.delayed(const Duration(milliseconds: 5));
      }
      await bench.images.clear(id);
      bench.gate!.complete();
      await bench.images.idle();
      final image = bench.repository.image(id)!;
      expect((image.textState, image.songList.length, image.names), (ImageTextState.cleared, 0, null));
    });

    test('should_leaveItCleared_when_thePictureWasBeingRead', () async {
      final bench = make()..readGate = Completer<void>();
      final kept = await bench.share([
        bench.picture('a', ['Lemon - 米津玄師']),
      ]);
      final id = kept.single.entryId;
      while (bench.reads == 0) {
        await Future<void>.delayed(const Duration(milliseconds: 5));
      }
      await bench.images.clear(id);
      bench.readGate!.complete();
      await bench.images.idle();
      final image = bench.repository.image(id)!;
      expect(image.textState, ImageTextState.cleared);
      expect(image.text, isNull);
      expect(bench.names(id), isEmpty);
    });

    for (final after in [false, true]) {
      test('should_leaveAShortLinkGone_when_itWasTakenBack_${after ? 'once' : 'before'}_itWasFollowed', () async {
        final links = _Links();
        final bench = make(links: links);
        final id = await bench.withSongs(const []);
        final came = await bench.images.copied.bring(id, CopiedTextReader.read(_shortLink), _shortLink);
        expect(came.links, hasLength(1));
        final reading = bench.images.copied.read(id);
        if (after) {
          links.gate.complete();
          await reading;
          expect(bench.names(id), ['Paper Boats']);
        }
        await bench.images.copied.takeBack(came);
        if (!after) links.gate.complete();
        await reading;
        expect(bench.names(id), isEmpty);
        expect(bench.repository.copiedOf(id), isEmpty);
      });
    }
  });

  test('should_sweepNoFileOfAnAddStillGoingOn', () async {
    final bench = make()..now = DateTime.now().millisecondsSinceEpoch;
    final pictures = [for (var i = 0; i < 30; i++) bench.picture('p$i')];
    agedCopies(bench);
    final adding = bench.share(pictures);
    for (var i = 0; i < 4; i++) {
      await bench.images.sweep();
    }
    final kept = await adding;
    expect(kept, hasLength(30));
    expect([for (final k in kept) File(k.filePath).existsSync()], everyElement(isTrue));
  });
}

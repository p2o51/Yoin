import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/inbox_image_models.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';

import '../../../support/inbox_fakes.dart';
import '../../../support/inbox_picture_bench.dart';

/// How the pictures are kept: a book from before an entry could have several
/// opens, and one an older Yoin had meanwhile comes back with nothing lost.
void main() {
  late PictureBench bench;
  final song1 = song('lemon', 'Lemon', '米津玄師');
  final song2 = song('sunny', '晴天', '周杰伦');

  setUp(() {
    bench = PictureBench()
      ..has([song1, song2])
      ..open();
  });
  tearDown(() => bench.close());

  Future<PictureBench> reopened() async {
    await bench.repository.flush();
    final again = PictureBench(storage: bench.storage)
      ..has([song1, song2])
      ..open();
    addTearDown(again.close);
    await again.repository.ready();
    return again;
  }

  Map<String, dynamic> book() => jsonDecode(bench.storage.text!) as Map<String, dynamic>;
  Map<String, dynamic> row(Map<String, dynamic> book) => (book['images'] as List).single as Map<String, dynamic>;
  List<Object?> rows(PictureBench b, String id) => [for (final r in b.repository.pictures(id).rows) r.toJson()];

  /// Two pictures with everything only this Yoin knows: another account's answer, words put on the list, a copied text.
  Future<String> filled() async {
    bench.sources['b'] = InboxFakeSource();
    final id = await bench.keep({
      'a': ['Lemon - 米津玄師'],
      'b': ['晴天 - 周杰伦'],
    });
    await bench.images.lookIn(id, 'b');
    await bench.images.add(id, ImageSong.fromWords('糸 中島みゆき'));
    await bench.repository.flush();
    return id;
  }

  test('should_openABookFromBefore_withItsOnePictureAsItWas', () async {
    final id = await bench.keep({
      'a': ['Lemon - 米津玄師'],
    });
    await bench.repository.flush();
    bench.storage.pictures = null;
    expect(row(book()).keys, isNot(contains('id')), reason: 'the book knows one picture an entry, as before');

    final again = await reopened();
    final image = again.repository.pictures(id).shown.single;
    expect((image.id, image.entryId, image.textState), (id, id, ImageTextState.read));
    expect(again.names(id), ['Lemon']);
    expect(again.repository.pictures(id).songs.single.song.isFound, isTrue);
  });

  test('should_comeBackWhole_acrossARestart', () async {
    final id = await filled();
    final again = await reopened();
    expect(rows(again, id), rows(bench, id));
    expect(again.names(id), ['糸 中島みゆき', 'Lemon', '晴天']);
  });

  group('an older Yoin in between', () {
    test('should_loseNothing_when_itOnlyOpenedTheBook', () async {
      final id = await filled();
      final before = rows(bench, id);
      bench.storage.text = jsonEncode(book());
      expect(rows(await reopened(), id), before);
    });

    test('should_takeInWhatWasDoneThere_andKeepWhatItDidNotKnow', () async {
      final id = await filled();
      final now = book();
      final songs = row(now)['songs'] as List;
      final lemon = songs.cast<Map<String, dynamic>>().firstWhere((s) => s['candidateTitle'] == 'Lemon');
      lemon['saved'] = true;
      bench.storage.text = jsonEncode(now);

      final again = await reopened();
      expect(again.names(id), ['糸 中島みゆき', 'Lemon', '晴天']);
      final song = again.songs(id)[1];
      expect(song.answers['nav']!.saved, isTrue);
      expect(song.answers.keys, unorderedEquals(['nav', 'b']));
      expect(again.hashes(id), ['a', 'b']);
    });

    test('should_leaveASongTornOff_when_itWasTornOffThere', () async {
      final id = await filled();
      final now = book();
      for (final s in (row(now)['songs'] as List).cast<Map<String, dynamic>>()) {
        if (s['candidateTitle'] == 'Lemon') s['dismissed'] = true;
      }
      bench.storage.text = jsonEncode(now);
      expect((await reopened()).names(id), ['糸 中島みゆき', '晴天']);
    });

    test('should_haveTheNewReading_andTheListenersOwnSongs_when_itWasReadAgainThere', () async {
      final id = await filled();
      final now = book();
      row(now)
        ..['readAt'] = 9_000_000
        ..['text'] = '晴天 - 周杰伦'
        ..['lines'] = [const OcrLine('晴天 - 周杰伦', 0, 0, 100, 20).toJson()]
        ..['songs'] = [
          {
            'key': 'sunny|',
            'candidateTitle': '晴天',
            'state': ImageSong.notFound,
            'lines': [0],
          },
        ];
      bench.storage.text = jsonEncode(now);
      final again = await reopened();
      final first = again.repository.pictures(id).shown.first;
      expect(first.text, '晴天 - 周杰伦');
      expect([for (final s in first.songList) s.candidateTitle], ['糸 中島みゆき', '晴天']);
      expect(again.names(id).first, '糸 中島みゆき');
      expect(again.hashes(id), ['a', 'b']);
    });

    test('should_haveThePictureKeptThere_andDropTheOnesLetGoThere', () async {
      final id = await filled();
      final now = book();
      final picture = {...row(now), 'entryId': 'there', 'contentHash': 'c', 'filePath': '/x/c.png'};
      final entry = (now['entries'] as List).cast<Map<String, dynamic>>().single;
      // The older Yoin discarded the entry, and swept its picture; another was shared in.
      now['entries'] = [
        {...entry, 'state': InboxState.discarded.token},
        {...entry, 'id': 'there', 'dedupeKey': 'image|c'},
      ];
      now['images'] = [picture];
      bench.storage.text = jsonEncode(now);
      final again = await reopened();
      expect(again.repository.pictures(id).rows, isEmpty);
      expect(again.hashes('there'), ['c']);
    });

    test('should_keepAnArchivedEntrysPictures_thoughItLetsTheirRowGo', () async {
      final id = await filled();
      await bench.repository.archive(id);
      await bench.repository.flush();
      final now = book()..remove('images');
      bench.storage.text = jsonEncode(now);
      final again = await reopened();
      expect(again.hashes(id), ['a', 'b'], reason: 'the copies are out of its sweep');
    });
  });
}

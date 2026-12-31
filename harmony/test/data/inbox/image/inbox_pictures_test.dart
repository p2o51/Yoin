import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_song.dart';
import 'package:yoin/data/inbox/image/inbox_images.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';

import '../../../support/inbox_fakes.dart';
import '../../../support/inbox_picture_bench.dart';

/// Several pictures in one entry (YOI-226; Android's InboxPicturesTest):
/// shared together they are one, each is read by itself, their songs make one
/// list, and a picture comes and goes with what it names.
void main() {
  late PictureBench bench;

  PictureBench opened({InboxReleaseMode mode = InboxReleaseMode.unlimited}) {
    final b = PictureBench(mode: mode)
      ..has([song('lemon', 'Lemon', '米津玄師'), song('sunny', '晴天', '周杰伦'), song('bluerev', 'Blue Rev', 'Alvvays')])
      ..open();
    addTearDown(b.close);
    return b;
  }

  setUp(() => bench = opened());

  test('should_beOneEntry_inTheirOrder_howeverManyAreSharedTogether', () async {
    for (final count in [1, 5, 20]) {
      final kept = await bench.share([
        for (var i = 0; i < count; i++) bench.picture('$count-$i', ['page $i']),
      ]);
      expect({for (final k in kept) k.entryId}, hasLength(1));
      expect(bench.hashes(kept.first.entryId), [for (var i = 0; i < count; i++) '$count-$i']);
      expect({for (final k in kept) k.filePath}, hasLength(count), reason: 'each its own copy');
    }
    expect(bench.repository.items, hasLength(3));
    expect(bench.files, hasLength(26), reason: 'nothing else in the folder');
  });

  test('should_keepTheOthers_when_oneOfThemIsNoPicture', () async {
    final a = bench.picture('a');
    final b = bench.picture('b');
    final kept = await bench.images.keepTogether([
      a,
      const ImageIntake(status: ImageIntake.notImage),
      b,
      const ImageIntake(status: ImageIntake.tooLarge),
      const ImageIntake(status: ImageIntake.failed),
    ], origin: InboxOrigin.shared);
    expect(kept[0], isA<ImageKept>());
    expect(kept[1], isA<ImageNotImage>());
    expect(kept[2], isA<ImageKept>());
    expect(kept[3], isA<ImageTooLarge>());
    expect(kept[4], isA<ImageNotKept>());
    expect(bench.hashes((kept[0] as ImageKept).entryId), ['a', 'b']);
  });

  test('should_makeOneList_inTheOrderOfThePicturesAndTheirLines', () async {
    final id = await bench.keep({
      'a': ['Blue Rev - Alvvays', 'Lemon - 米津玄師'],
      'b': ['Lemon - 米津玄師', '晴天 - 周杰伦'],
    });
    expect(bench.names(id), ['Blue Rev', 'Lemon', '晴天']);
    expect(bench.reads, 2, reason: 'each read by itself');
    final pictures = bench.repository.pictures(id);
    final [first, second] = [for (final p in pictures.shown) p.id];
    final lemon = pictures.songs[1];
    expect(lemon.placesOn(first).single.lines, [1], reason: 'marked on both');
    expect(lemon.placesOn(second).single.lines, [0]);
    expect(pictures.songs[0].placesOn(second), isEmpty);
  });

  test('should_changeASongOnEveryPictureThatNamesIt', () async {
    final id = await bench.keep({
      'a': ['Lemon - 米津玄師'],
      'b': ['Lemon - 米津玄師', '晴天 - 周杰伦'],
    });
    final lemon = bench.songs(id).first.key;
    await bench.images.updateSong(id, lemon, (s) => s.changedIn('nav', (m) => m.copyWith(saved: true)));
    expect(bench.repository.pictures(id).songs.first.copies.map((c) => c.song.answers['nav']!.saved), [true, true]);

    final torn = await bench.images.remove(id, lemon);
    expect(bench.names(id), ['晴天']);
    await bench.images.putBack(id, torn!);
    expect(bench.names(id), ['Lemon', '晴天']);
  });

  test('should_takeItsSongsWithIt_butForThoseNamedElsewhereOrAddedByHand_when_aPictureIsTakenOut', () async {
    final id = await bench.keep({
      'a': ['Lemon - 米津玄師'],
      'b': ['Lemon - 米津玄師', '晴天 - 周杰伦', '糸'],
    });
    final second = bench.repository.pictures(id).shown[1];
    await bench.images.add(
      id,
      ImageSong.fromWords('糸 中島みゆき'),
      on: {
        second.id: const [ImageSpan(2, 0, 1)],
      },
    );
    final all = bench.names(id);
    expect(all, ['糸 中島みゆき', 'Lemon', '晴天']);

    expect(await bench.images.takePictureOut(second.id), isTrue);
    expect(bench.hashes(id), ['a']);
    expect(bench.names(id), ['糸 中島みゆき', 'Lemon']);

    expect(await bench.images.putPictureBack(second.id), isTrue, reason: 'one undo');
    expect(bench.hashes(id), ['a', 'b']);
    expect(bench.names(id), all);

    // Taken out and left so: the copy goes, and what the listener put on the list while looking at it stays.
    expect(await bench.images.takePictureOut(second.id), isTrue);
    await bench.images.sweep();
    expect(File(second.filePath).existsSync(), isTrue, reason: 'there for the undo');
    bench.now += InboxImages.graceMs;
    await bench.images.sweep();
    expect(File(second.filePath).existsSync(), isFalse);
    expect(bench.repository.image(second.id), isNull);
    expect(await bench.images.putPictureBack(second.id), isFalse);
    expect(bench.names(id), ['糸 中島みゆき', 'Lemon']);
  });

  test('should_notTakeOutTheOnlyPicture', () async {
    final [one, two] = await bench.share([bench.picture('a'), bench.picture('b')]);
    expect(await bench.images.takePictureOut(one.picture), isTrue);
    expect(await bench.images.takePictureOut(two.picture), isFalse, reason: "that is the entry's to archive");
    expect(bench.hashes(one.entryId), ['b']);
  });

  test('should_beThereOnce_when_theSamePictureComesTwice', () async {
    final kept = await bench.share([bench.picture('a'), bench.picture('b'), bench.picture('a')]);
    final id = kept.first.entryId;
    expect(bench.hashes(id), ['a', 'b']);
    expect(bench.files, hasLength(2), reason: 'no copy left over');

    final again = await bench.share([bench.picture('b'), bench.picture('c')], into: id);
    expect(bench.hashes(id), ['a', 'b', 'c']);
    expect([for (final k in again) k.isNew], [false, true]);
    expect(bench.files, hasLength(3));
  });

  test('should_comeToTheTop_when_theSameOnesOrSomeOfThemAreSharedAgain', () async {
    final id = await bench.keep({
      'a': ['Lemon - 米津玄師'],
      'b': ['晴天 - 周杰伦'],
    });
    await bench.keep({'other': const []});

    final some = (await bench.share([bench.picture('b')])).single;
    expect(some.entryId, id);
    expect(some.wasListed, isTrue);
    expect(bench.hashes(id), ['a', 'b'], reason: 'all of it');
    expect(bench.repository.items.first.entry.id, id);
    expect((await bench.share([bench.picture('b'), bench.picture('a')])).first.entryId, id);
    expect(bench.repository.items, hasLength(2));
    expect(bench.names(id), ['Lemon', '晴天']);
  });

  test('should_leaveTheOtherEntryAlone_andNotReadItAgain_when_aPictureOfItIsSharedWithNewOnes', () async {
    final first = await bench.keep({
      'a': ['Lemon - 米津玄師'],
    });
    await bench.images.add(first, ImageSong.fromWords('糸 中島みゆき'));

    final second = await bench.keep({
      'a': ['Lemon - 米津玄師'],
      'b': ['晴天 - 周杰伦'],
    });
    expect(second, isNot(first));
    expect(bench.reads, 2, reason: 'read once each');
    expect(bench.names(first), ['糸 中島みゆき', 'Lemon']);
    expect(bench.names(second), ['Lemon', '晴天'], reason: "not what was put on the other's list by hand");
    final files = [
      for (final id in [first, second]) bench.repository.pictures(id).shown.first.filePath,
    ];
    expect(files.toSet(), hasLength(2));
  });

  test('should_addPicturesAfterTheOnesThere_andTheirSongsToTheList', () async {
    final id = await bench.keep({
      'a': ['Lemon - 米津玄師'],
    });
    await bench.images.remove(id, bench.songs(id).single.key);

    await bench.share([
      bench.picture('b', ['晴天 - 周杰伦', 'Lemon - 米津玄師']),
    ], into: id);
    await bench.images.idle();
    expect(bench.hashes(id), ['a', 'b']);
    expect(bench.names(id), ['晴天'], reason: 'torn off, it stays away');

    // Read again, the listener wants what it names after all.
    await bench.images.reread(bench.repository.pictures(id).shown.first.id);
    await bench.images.idle();
    expect(bench.names(id), ['Lemon', '晴天']);
  });

  test('should_beAsItWas_when_anArchivedEntryComesBack', () async {
    final id = await bench.keep({
      'a': ['Lemon - 米津玄師'],
      'b': ['晴天 - 周杰伦'],
    });
    await bench.images.add(id, ImageSong.fromWords('糸 中島みゆき'));
    final before = [for (final r in bench.repository.pictures(id).rows) r.toJson()];

    await bench.repository.archive(id);
    bench.now += InboxImages.graceMs * 100;
    await bench.images.sweep();
    expect(bench.repository.items, isEmpty);

    await bench.repository.unarchive(id);
    final rows = bench.repository.pictures(id).rows;
    expect([for (final r in rows) r.toJson()], before);
    expect(rows.every((r) => File(r.filePath).existsSync()), isTrue);
    expect(bench.names(id), ['糸 中島みゆき', 'Lemon', '晴天']);
  });

  test('should_letThePicturesGo_when_theFreeInboxLetsTheEntryGo', () async {
    final free = opened(mode: InboxReleaseMode.cap10);
    final kept = await free.share([free.picture('a'), free.picture('b')]);
    await free.repository.archive(kept.first.entryId);
    free.now += InboxImages.graceMs;
    await free.images.sweep();
    expect(free.repository.pictures(kept.first.entryId).rows, isEmpty);
    expect(free.files, isEmpty);
  });

  test('should_countAsOneOfTheFreeInbox_howeverManyPicturesItHas', () async {
    final free = opened(mode: InboxReleaseMode.cap10);
    for (var i = 0; i < 10; i++) {
      await free.share([free.picture('$i-a'), free.picture('$i-b')]);
    }
    expect(free.repository.items, hasLength(10));
  });
}

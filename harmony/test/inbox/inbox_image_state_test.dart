import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/inbox/image/inbox_image_state.dart';

/// What an opened picture's page offers and lists (Android's InboxImageKeysTest).
void main() {
  ImageSourceUi account(String id) =>
      ImageSourceUi(Profile(id: id, provider: MediaId.providerSubsonic, displayName: id), 1);

  InboxImageScreenState picture(
    List<ImageSongState> songs, {
    InboxImageReading reading = InboxImageReading.done,
    List<OcrLine> lines = const [OcrLine('Citron', 0, 0, 10, 10)],
    int accounts = 2,
    bool canAddAll = true,
    ImageWordsUi? words,
    ImageListsUi? playlists,
    ImageLookupTrouble? trouble,
    List<ImageCopiedUi> copied = const [],
    List<InboxImageReading> beside = const [],
  }) => InboxImageScreenState(
    loaded: true,
    pictures: [
      for (final r in [reading, ...beside])
        ImagePictureUi(id: r.name, filePath: '/nowhere.png', width: 100, height: 200, reading: r, lines: lines),
    ],
    reading: reading,
    songs: [for (final s in songs) ImageSongUi(key: s.name, state: s, readTitle: s.name, title: s.name)],
    sources: [
      for (final id in ['a', 'b'].take(accounts)) account(id),
    ],
    source: 'a',
    canAddAll: canAddAll,
    words: words,
    playlists: playlists,
    lookupTrouble: trouble,
    copied: copied,
  );

  group('the bar', () {
    test('should_listenChooseKeepAndAdd_when_songsWereFound', () {
      expect(imageKeys(picture(const [ImageSongState.found, ImageSongState.notFound])), [
        ImageKey.play,
        ImageKey.source,
        ImageKey.saveAll,
        ImageKey.toPlaylist,
      ]);
    });

    test('should_offerNoOtherAccount_when_thereIsOnlyOne_andNoPlaylists_when_itTakesNone', () {
      expect(imageKeys(picture(const [ImageSongState.found], accounts: 1)), [
        ImageKey.play,
        ImageKey.saveAll,
        ImageKey.toPlaylist,
      ]);
      expect(imageKeys(picture(const [ImageSongState.found], canAddAll: false)), [
        ImageKey.play,
        ImageKey.source,
        ImageKey.saveAll,
      ]);
    });

    test('should_onlyLookElsewhere_when_noneIsForSure', () {
      expect(imageKeys(picture(const [ImageSongState.review])), [ImageKey.source]);
      expect(imageKeys(picture(const [ImageSongState.looking])), [ImageKey.source]);
      expect(imageKeys(picture(const [])), isEmpty);
    });

    test('should_onlyBeDone_while_wordsAreChosen_andNothing_while_oneIsPutRight', () {
      const found = [ImageSongState.found];
      expect(imageKeys(picture(found, words: const ImageWordsUi())), [ImageKey.done]);
      expect(imageKeys(picture(found, words: const ImageWordsUi(target: 'found'))), isEmpty);
      expect(imageKeys(picture(found, playlists: const ImageListsUi())), isEmpty);
    });

    test('should_offerNothing_while_itIsRead_orGone', () {
      expect(imageKeys(picture(const [], reading: InboxImageReading.reading)), isEmpty);
      expect(imageKeys(const InboxImageScreenState(loaded: true, gone: true)), isEmpty);
    });
  });

  test('should_leadWithWords_orAnotherAppWhereThereAreNone_onlyWhileNothingPlays', () {
    expect(leadingTool(picture(const [])), ImageTool.words);
    expect(leadingTool(picture(const [ImageSongState.notFound])), ImageTool.words);
    expect(leadingTool(picture(const [], reading: InboxImageReading.noText, lines: const [])), ImageTool.elsewhere);
    expect(leadingTool(picture(const [ImageSongState.found])), isNull);
    expect(leadingTool(picture(const [], words: const ImageWordsUi())), isNull, reason: '↓ or 完成 is');
  });

  group('the list', () {
    List<String> kinds(InboxImageScreenState state) => [for (final r in rowsOf(state)) r.key.split(':').first];

    test('should_listWhatIsKnownAndWhatIsAwaited_andHangTheRest', () {
      final open = picture(const [
        ImageSongState.looking,
        ImageSongState.found,
        ImageSongState.review,
        ImageSongState.notFound,
        ImageSongState.unlooked,
      ]);
      expect([for (final r in rowsOf(open)) (r as SongRow).song.key], ['looking', 'found', 'unlooked']);
      expect([for (final s in open.hanging) s.key], ['review', 'notFound']);
    });

    test('should_sayWhyAndHowToGoOn_when_songsCouldNotBeLookedFor', () {
      const trouble = ImageLookupTrouble.unreachable;
      expect(kinds(picture(const [ImageSongState.unlooked], trouble: trouble)), ['song', 'trouble']);
      expect(kinds(picture(const [], reading: InboxImageReading.notRead, lines: const [])), ['unread']);
      expect(
        kinds(picture(const [], reading: InboxImageReading.looking, trouble: trouble)),
        isEmpty,
        reason: 'not while it is read',
      );
      expect(kinds(picture(const [ImageSongState.found], beside: const [InboxImageReading.reading])), [
        'song',
        'seeking',
      ]);
    });

    test('should_keepTextsAndLinksOutOfTheSongs', () {
      const album = ImageCopiedUi('a', ImageCopiedKind.album, name: 'Paper Harbour');
      expect(kinds(picture(const [ImageSongState.found], copied: const [album])), ['song']);
    });

    test('should_neverLeaveTheCorrectionEmpty', () {
      const now = ImageHitUi(key: 'now', title: 'Citron', line: '水野ハル', current: true);
      const other = ImageHitUi(key: 'b', title: 'Citron', line: 'Marlow Pines');
      List<String> fixing({bool running = false, bool unreached = false, List<ImageHitUi> hits = const [now]}) => kinds(
        picture(const [
          ImageSongState.found,
        ], words: ImageWordsUi(target: 'found', query: 'Citron', running: running, unreached: unreached, hits: hits)),
      );
      expect(fixing(running: true), ['hit', 'seeking']);
      expect(fixing(), ['hit', 'said']);
      expect(fixing(unreached: true), ['hit', 'trouble']);
      expect(fixing(running: true, hits: const [now, other]), [
        'hit',
        'hit',
      ], reason: 'the ones before stand while the next are looked for');
    });
  });

  test('should_tellHowFarTheyHaveGotTogether', () {
    const reading = InboxImageReading.reading, looking = InboxImageReading.looking, done = InboxImageReading.done;
    expect(readingTogether([done, reading], songs: false), reading, reason: 'nothing to show yet');
    expect(readingTogether([done, reading], songs: true), done, reason: 'the songs of the other are there');
    expect(readingTogether([looking, reading], songs: true), looking);
    expect(
      readingTogether([InboxImageReading.noText, InboxImageReading.unreached], songs: false),
      InboxImageReading.unreached,
    );
    expect(
      readingTogether([InboxImageReading.noText, InboxImageReading.notRead], songs: false),
      InboxImageReading.notRead,
    );
  });
}

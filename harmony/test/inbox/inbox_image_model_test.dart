import 'package:flutter/foundation.dart' show VoidCallback;
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/inbox_image_models.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/inbox/image/image_player.dart';
import 'package:yoin/inbox/image/inbox_image_model.dart';
import 'package:yoin/inbox/image/inbox_image_state.dart';
import 'package:yoin/inbox/image/inbox_image_strings.dart';
import 'package:yoin/inbox/inbox_strings.dart';
import 'package:yoin/ui/component/component_strings.dart';

import '../support/inbox_fakes.dart';
import '../support/inbox_picture_bench.dart';
import '../support/playlist_picker_fakes.dart';

/// The app's player: what it was asked for, and what it then says is playing.
class FakeImagePlayer extends ImagePlayer {
  @override
  ImageNow? now;
  @override
  bool hasList = false;
  @override
  int positionMs = 0;
  int toggled = 0;
  final lists = <(String, List<String>, int)>[];
  final from = <(int, bool)>[];
  final heard = <String>[];
  final replaced = <(String, String)>[];

  void plays(MediaId id, {bool playing = true}) {
    now = (id: id, playing: playing);
    notifyListeners();
  }

  @override
  Future<bool> playList(
    String profileId,
    List<Track> tracks,
    int start, {
    int positionMs = 0,
    bool paused = false,
  }) async {
    lists.add((profileId, [for (final t in tracks) t.id.rawId], start));
    from.add((positionMs, paused));
    hasList = true;
    plays(tracks[start].id, playing: !paused);
    return true;
  }

  @override
  Future<bool> hear(String profileId, Track track) async {
    heard.add(track.id.rawId);
    hasList = false;
    plays(track.id);
    return true;
  }

  @override
  void replace(MediaId old, Track track) {
    replaced.add((old.rawId, track.id.rawId));
    if (now?.id == old) plays(track.id, playing: now!.playing);
  }

  @override
  void togglePause() {
    toggled++;
    if (now case final n?) plays(n.id, playing: !n.playing);
  }
}

/// The rest of the app around the page.
class FakeImageDoors implements InboxImageDoors {
  final added = <(String, String)>[];
  bool addWorks = true;
  bool reconnected = false;
  final used = <String>[];
  void Function(String profileId)? onUse;
  final accountsOpened = <Profile?>[];
  int archived = 0;
  final said = <String>[];
  Future<void> Function()? undoing;
  VoidCallback? undo;
  Map<String, List<String>> words = const {};
  @override
  FakePlaylistBackend playlists = FakePlaylistBackend(accountId: 'nav', hasFavorites: false);

  @override
  Future<void> add(String profileId, InboxKind kind, MediaId id) async {
    if (!addWorks) throw StateError('refused');
    added.add((profileId, id.rawId));
  }

  @override
  Future<bool> use(String profileId) async {
    used.add(profileId);
    onUse?.call(profileId);
    return true;
  }

  @override
  Future<bool> retryAccount() async => reconnected;

  @override
  void openAccount(Profile? profile) => accountsOpened.add(profile);

  @override
  Future<void> archive() async => archived++;

  @override
  void say(String text, {String? actionLabel, VoidCallback? onAction}) {
    said.add(text);
    undo = onAction;
  }

  @override
  Future<Map<String, String>?> covers(String profileId, Set<String> keys) async => {
    for (final key in keys) key: 'https://covers.test/$profileId/$key',
  };

  @override
  Future<Map<String, List<String>>> segment(List<String> lines) async => {for (final line in lines) line: ?words[line]};
}

const imageWording = (image: InboxImageStrings.en, inbox: InboxStrings.en, component: ComponentStrings.en);

/// An opened Inbox picture: its songs listened to, kept, put into a playlist,
/// swapped and found by its words; what was copied elsewhere sorted in (Android's InboxImageViewModelTest).
void main() {
  late PictureBench bench;
  late FakeImagePlayer player;
  late FakeImageDoors doors;
  late InboxImageModel vm;
  late List<InboxImageScreenState> seen;
  late String entryId;

  setUp(() {
    bench = PictureBench()..open();
    player = FakeImagePlayer();
    doors = FakeImageDoors();
    seen = [];
  });
  tearDown(() {
    vm.dispose();
    bench.close();
  });

  /// The picture's words: two songs and a line of talk.
  const words = [
    OcrLine('Citron - 水野ハル', 40, 100, 600, 140),
    OcrLine('夜明けの自転車 ミナトノオト', 40, 200, 600, 240),
    OcrLine('Blue Rev, Half Lantern again', 40, 300, 600, 340),
  ];
  const also = [OcrLine('Citron', 40, 100, 600, 140), OcrLine('Half Lantern', 40, 200, 600, 240)];

  ImageSong song(String id, String title, String artist, int line, {String state = ImageSong.found}) => ImageSong(
    key: id,
    candidateTitle: title,
    candidateArtist: artist,
    state: state,
    lines: [line],
    profileId: 'nav',
    provider: MediaId.providerSubsonic,
    mediaId: id,
    title: title,
    artist: artist,
  );

  final lemon = song('lemon', 'Citron', '水野ハル', 0);
  final idol = song('idol', '夜明けの自転車', 'ミナトノオト', 1);
  ImageSong unsure(ImageSong s) => s.changedIn('nav', (m) => m.copyWith(state: ImageSong.review));

  Track track(String id, String title, String artist, {String provider = MediaId.providerSubsonic}) =>
      Track(id: MediaId(provider, id), title: title, artist: artist);
  final blueRev = track('bluerev', 'Blue Rev', 'Half Lantern');

  Future<void> until(bool Function() ok) async {
    final end = DateTime.now().add(const Duration(seconds: 8));
    while (!ok()) {
      if (DateTime.now().isAfter(end)) fail('waited in vain');
      await Future<void>.delayed(const Duration(milliseconds: 1));
    }
  }

  Future<ImageAccounts> accounts([String? active = 'nav']) async =>
      ImageAccounts(all: await bench.profiles(), active: active, source: bench.sources[active]);

  /// One more picture of the entry (or its first), read, with [songs] on it; its id.
  Future<String> picture(String name, List<OcrLine> lines, List<ImageSong> songs, {String? into}) async {
    final kept = (await bench.share([bench.picture(name)], into: into)).single;
    await bench.images.idle();
    final text = [for (final l in lines) l.text].join('\n');
    await bench.repository.setImageText(
      kept.picture,
      lines.isEmpty ? ImageTextState.none : ImageTextState.read,
      text,
      lines,
    );
    await bench.repository.setImageSongs(kept.picture, songs);
    entryId = kept.entryId;
    return kept.picture;
  }

  /// The page over a picture with [songs], shown and settled.
  Future<void> page(List<ImageSong> songs, {List<OcrLine> lines = words, String? active = 'nav'}) async {
    await picture('one', lines, songs);
    vm = InboxImageModel(
      entryId: entryId,
      repository: bench.repository,
      images: bench.images,
      player: player,
      doors: doors,
      wording: imageWording,
      accounts: await accounts(active),
      searchPause: const Duration(milliseconds: 20),
      listedRow: const Duration(milliseconds: 20),
      listedKey: const Duration(milliseconds: 40),
    );
    vm.addListener(() => seen.add(vm.state));
    doors.onUse = (id) async => vm.accounts = await accounts(id);
    await until(() => vm.state.loaded && !vm.state.gone);
  }

  Future<String> another(String name, List<OcrLine> lines, List<ImageSong> songs) async {
    final id = await picture(name, lines, songs, into: entryId);
    await until(() => vm.state.pictures.length == 2 && vm.state.pictures.last.reading == InboxImageReading.done);
    return id;
  }

  int tile(String text) => vm.state.words!.tiles.firstWhere((t) => t.text.contains(text)).index;
  List<String> titles() => [for (final s in vm.state.songs) s.title];
  List<String> keys(Iterable<ImageSongUi> songs) => [for (final s in songs) s.key];
  const s = InboxImageStrings.en;

  group('listening', () {
    test('should_playThePicturesSongsFromTheOneTapped', () async {
      await page([lemon, idol]);
      await vm.play('idol');
      expect(player.lists.single.$2, ['lemon', 'idol']);
      expect(player.lists.single.$3, 1);
    });

    test('should_playWhatTheListShowsAsFound_fromTheTop', () async {
      await page([unsure(lemon), idol]);
      await vm.playAll();
      expect(player.lists.single.$2, ['idol'], reason: "one that hangs under the list isn't in it");
    });

    test('should_pauseAndGoOn_when_itsListIsWhatPlays', () async {
      await page([lemon, idol]);
      await vm.playAll();
      expect((vm.state.playing, vm.state.fromHere), (true, true));
      await vm.playAll();
      expect(vm.state.playing, isFalse);
      await vm.play('lemon');
      expect(vm.state.playing, isTrue);
      expect((player.toggled, player.lists.length), (2, 1));
      // Another of its songs is not a pause.
      await vm.play('idol');
      expect((player.toggled, player.lists.length), (2, 2));
    });

    test('should_startItsOwnList_when_theSongPlaysFromElsewhere', () async {
      await page([lemon, idol]);
      player.plays(MediaId.subsonic('lemon'));
      expect(vm.state.nowKey, 'lemon');
      await vm.playAll();
      expect((player.lists.length, player.toggled), (1, 0));
    });
  });

  group('which account', () {
    void apple(List<Track> songs) {
      bench.sources['apple'] = InboxFakeSource(provider: MediaId.providerAppleMusic);
      bench.has(songs, id: 'apple');
    }

    Track there(String id, String title, String artist) =>
        track(id, title, artist, provider: MediaId.providerAppleMusic);

    test('should_showAndPlayTheSongs_asTheAccountChosenHasThem', () async {
      apple([there('a0', 'Citron', '水野ハル')]);
      await page([lemon, idol]);
      expect(vm.state.source, 'nav', reason: 'the one in use, as it has them');
      vm.openSources();
      await until(() => vm.state.sources.map((s) => (s.songs, s.asking)).join() == '(2, false)(1, false)');
      vm.chooseSource('apple');
      expect(vm.state.source, 'apple');
      expect(keys(vm.state.found), ['lemon']);
      expect(keys(vm.state.hanging), ['idol'], reason: 'the other hangs under the list');
      await vm.playAll();
      expect(player.lists.single.$1, 'apple');
      expect(player.lists.single.$2, ['a0']);
      vm.chooseSource('nav');
      expect(vm.state.found, hasLength(2));
      expect(vm.state.hanging, isEmpty, reason: 'and back at once, nothing asked again');
    });

    test('should_leaveTheListAlone_when_anotherAccountOfTheServiceNumbersItsSongsTheSame', () async {
      bench.sources['nav2'] = InboxFakeSource();
      final theirs = ImageMatch.of(track('lemon', 'Citron', '水野ハル'), ImageSong.found);
      await page([lemon.withAnswer('nav2', theirs)]);
      await vm.playAll();
      expect(vm.state.nowKey, 'lemon');
      vm.chooseSource('nav2');
      expect(vm.state.nowKey, isNull, reason: 'another song than the one heard');
      bench.has([blueRev], id: 'nav2');
      vm.openWords('lemon');
      await until(() => vm.state.words!.hits.any((h) => h.title == 'Blue Rev'));
      await vm.pickHit(vm.state.words!.hits.firstWhere((h) => h.title == 'Blue Rev'));
      expect(player.replaced, isEmpty);
      await until(() => vm.state.found.any((s) => s.title == 'Blue Rev'));
      await vm.playAll();
      expect(player.lists.last.$1, 'nav2');
      expect(player.lists.last.$2, ['bluerev']);
    });

    test('should_beginWithTheAccountThatHasTheSongs_when_theOneInUseHasNone', () async {
      apple(const []);
      await page([lemon, idol], active: 'apple');
      await until(() => vm.state.source == 'nav');
      expect(vm.state.found, hasLength(2));
    });

    test('should_stayWithTheAccountInUse_when_itWasNotAskedYet_andHasThem', () async {
      apple([there('a0', 'Citron', '水野ハル')]);
      await page([lemon], active: 'apple');
      await until(() => vm.state.found.isNotEmpty);
      expect(vm.state.source, 'apple');
    });

    test('should_askAnotherAccountForItsCovers_once', () async {
      bench.sources['nav2'] = InboxFakeSource();
      final theirs = ImageMatch.of(
        Track(id: MediaId.subsonic('x'), title: 'Citron', artist: '水野ハル', coverArt: const CoverSourceRelative('al-1')),
        ImageSong.found,
      );
      await page([lemon.withAnswer('nav2', theirs)]);
      vm.chooseSource('nav2');
      expect(vm.state.songs.single.coverUrl, isNull);
      await until(() => vm.state.songs.single.coverUrl != null);
      expect(vm.state.songs.single.coverUrl, startsWith('https://covers.test/nav2/'));
    });
  });

  group('keeping', () {
    test('should_keepEverySongForSure_andLeaveThoseToCheck', () async {
      await page([lemon, unsure(idol)]);
      await vm.saveAll();
      await until(() => vm.state.allSaved);
      expect(doors.added, [('nav', 'lemon')]);
      expect(vm.state.songs.firstWhere((s) => s.key == 'idol').saved, isFalse);
    });

    test('should_takeALikelySongAsRight_when_itIsKept', () async {
      await page([unsure(lemon)]);
      await vm.save('lemon');
      await until(() => vm.state.songs.single.saved);
      expect(vm.state.songs.single.state, ImageSongState.found);
    });

    test('should_sayItOnce_when_someCouldNotBeKept', () async {
      doors.addWorks = false;
      await page([lemon, idol]);
      await vm.saveAll();
      expect(doors.said, [s.saveFailed]);
      expect(vm.state.songs.any((s) => s.saved), isFalse);
    });

    test('should_beSure_when_theTickIsPressed', () async {
      await page([unsure(lemon)]);
      await vm.confirm('lemon');
      await until(() => vm.state.songs.single.found);
      expect(doors.added, isEmpty, reason: 'not kept by that');
    });
  });

  group('words for more songs', () {
    test('should_putTheChosenWordsOnTheList_andLookForThemAtOnce_andGoOn', () async {
      bench.has([blueRev]);
      await page([lemon]);
      bench.nav.searches.clear();
      vm.openWords();
      vm.pickWords({tile('Blue'), tile('Rev')}, on: true);
      expect(vm.state.words!.query, 'Blue Rev');
      expect(bench.nav.searches, isEmpty, reason: 'nothing is looked for before it is on the list');
      await vm.drop();
      await until(() => vm.state.songs.length == 2 && vm.state.songs.first.found);
      final made = vm.state.songs.first;
      expect(made.places.values.single.single.lines, [2], reason: 'marked where it was chosen');
      expect(vm.state.dropped?.key, made.key);
      expect(vm.state.mode, ImageMode.words, reason: 'ready for the next');
      expect(vm.state.words!.query, isEmpty);
      expect(vm.state.words!.picked, isEmpty);
    });

    test('should_takeATitleBrokenOverTwoLines_asOneWord', () async {
      await page(
        const [],
        lines: const [
          OcrLine('昨日聴いた「また明日の駅', 40, 100, 1000, 140),
          OcrLine('で」がよかった', 40, 150, 400, 190),
          OcrLine('水野ハル', 40, 300, 300, 340),
        ],
      );
      vm.openWords();
      vm.byLetter(true);
      final tiles = vm.state.words!.tiles;
      final name = {
        for (final t in tiles.where((t) => t.line == 0).skipWhile((t) => t.text != 'ま')) t.index,
        tiles.firstWhere((t) => t.line == 1).index,
      };
      vm.pickWords(name, on: true);
      expect(vm.state.words!.query, 'また明日の駅で');
      vm.pickWords({
        for (final t in tiles)
          if (t.line == 2) t.index,
      }, on: true);
      expect(vm.state.words!.query, 'また明日の駅で 水野ハル', reason: 'the artist is a word of its own');
      await vm.drop();
      final made = bench.songs(entryId).single;
      expect(made.wordsPerLine, [1, 1]);
      expect(made.spans, hasLength(3), reason: 'marked where it stands');
    });

    test('should_takeTheWordsStillChosen_when_done', () async {
      bench.has([blueRev]);
      await page(const []);
      vm.openWords();
      vm.pickWords({tile('Blue'), tile('Rev')}, on: true);
      await vm.done();
      await until(() => vm.state.found.length == 1);
      expect(vm.state.mode, ImageMode.songs);
      vm.openWords();
      await vm.done();
      expect(vm.state.songs, hasLength(1), reason: 'nothing chosen, nothing added');
    });

    test('should_stirTheSongThatIsThere_when_itsWordsComeAgain', () async {
      bench.has([blueRev]);
      await page(const []);
      vm.openWords();
      vm.setQuery('Blue Rev');
      await vm.drop();
      await until(() => vm.state.found.length == 1);
      vm.setQuery('blue rev');
      await vm.drop();
      expect(vm.state.nudged?.key, vm.state.songs.single.key);
    });

    test('should_hangIt_when_theAccountHasNoSuchSong_andSayWhy_when_itCouldNotBeAsked', () async {
      await page([lemon]);
      vm.openWords();
      vm.setQuery('片道切符');
      await vm.drop();
      await until(() => vm.state.hanging.singleOrNull?.state == ImageSongState.notFound);
      bench.reach = Reach.no;
      vm.setQuery('満ちる潮 柊そら');
      await vm.drop();
      await until(() => vm.state.lookupTrouble != null);
      expect(vm.state.lookupTrouble, ImageLookupTrouble.unreachable);
      expect(vm.state.list.firstWhere((s) => s.state == ImageSongState.unlooked).title, '満ちる潮 柊そら');
      bench
        ..reach = Reach.yes
        ..has([track('tide', '満ちる潮', '柊そら')]);
      await vm.lookAgain();
      await until(() => vm.state.list.any((s) => s.found && s.artist == '柊そら'));
      expect(vm.state.lookupTrouble, isNull);
    });

    test('should_countTheSongsOfThisGo_andBeginAgainWithTheNext', () async {
      await page([lemon]);
      vm.openWords();
      vm.setQuery('Blue Rev');
      await vm.drop();
      vm.setQuery('Paper Moonrise');
      await vm.drop();
      await until(() => vm.state.added.length == 2);
      // One that is there already isn't one more.
      vm.setQuery('Citron 水野ハル');
      await vm.drop();
      expect(vm.state.nudged, isNotNull);
      expect(vm.state.added, hasLength(2));
      await vm.done();
      expect(vm.state.added, hasLength(2), reason: 'the list shows them once it is back');
      vm.openWords();
      expect(vm.state.added, isEmpty);
    });

    test('should_cutChineseLinesAsTheSystemDoes_andKeepWhatIsPicked', () async {
      const line = '在深夜码头听晚风电台';
      doors.words = {
        line: ['在', '深夜码头', '听', '晚风电台'],
      };
      await page(const [], lines: const [OcrLine(line, 0, 0, 900, 60)]);
      vm.openWords();
      await until(() => vm.state.words!.tiles.any((t) => t.text == '晚风电台'));
      vm.pickWords({tile('晚风电台')}, on: true);
      vm.byLetter(true);
      expect(vm.state.words!.picked, hasLength(4));
      vm.byLetter(false);
      expect(vm.state.words!.picked, {tile('晚风电台')});
    });
  });

  group('back from another app', () {
    const list = 'Here are some songs:\n1. Glass Harbour / Half Lantern\n2. 夜を渡る傘 / 柊そら\n3. Slow Ferry / Marlow Pines';
    const albumLink = 'https://open.spotify.com/album/1a2B3c4D5e6F7g8H9i0JkL';

    test('should_putTheOneNameOnTheList_withUndo', () async {
      bench.has([blueRev]);
      await page(const []);
      await vm.onClipboard('  Blue\n Rev ');
      await until(() => vm.state.found.length == 1);
      expect(titles(), ['Blue Rev']);
      expect(doors.said, [s.inList]);
      doors.undo!();
      await until(() => vm.state.songs.isEmpty);
    });

    test('should_sayItIsOnTheList_when_theNameCopiedIsThereAlready', () async {
      bench.has([blueRev]);
      await page(const []);
      await vm.onClipboard('Blue Rev');
      await vm.onClipboard('Blue Rev');
      expect(doors.said.last, s.there);
      expect(vm.state.songs, hasLength(1));
    });

    test('should_sayThereIsNoSong_andPutNothingIn_when_theTextHasNone', () async {
      await page([lemon]);
      await vm.onClipboard(
        "I couldn't tell you much about this picture, but it looks like a quiet evening street somewhere near the coast.",
      );
      expect(doors.said, [s.textNoSong]);
      expect(keys(vm.state.songs), ['lemon']);
      await vm.onClipboard(null);
      expect(doors.said, hasLength(2));
    });

    test('should_putEverySongOfTheTextOnTheList_andTakeAllOfItBackAtOnce', () async {
      await page([lemon]);
      await vm.onClipboard(list);
      await until(() => vm.state.songs.length == 4 && vm.state.copied.isNotEmpty);
      expect(
        [for (final s in vm.state.songs.take(3)) (s.title, s.artist)],
        [('Glass Harbour', 'Half Lantern'), ('夜を渡る傘', '柊そら'), ('Slow Ferry', 'Marlow Pines')],
      );
      expect(vm.state.dropped!.keys, hasLength(3));
      expect((vm.state.copied.single.kind, vm.state.copied.single.songs), (ImageCopiedKind.text, 3));
      expect(doors.said, [s.textCame(3)]);
      doors.undo!();
      await until(() => vm.state.songs.length == 1 && vm.state.copied.isEmpty);
      expect(keys(vm.state.songs), ['lemon']);
    });

    test('should_sayItIsThere_andAddNothing_when_aTextWithALineLeftOutIsCopiedAgain', () async {
      await page([lemon]);
      await vm.onClipboard(list);
      final text = vm.state.copied.single.id;
      vm.openText(text);
      vm.changeText(vm.state.split!.text.toggled(3));
      await vm.saveText();
      await until(() => vm.state.songs.length == 3 && vm.state.copied.single.songs == 2);
      await vm.onClipboard(list);
      expect(doors.said.last, s.there);
      expect(vm.state.nudged?.key, text);
      expect(titles().take(2), ['Glass Harbour', '夜を渡る傘']);
      expect(vm.state.songs, hasLength(3));
      expect((vm.state.copied.single.id, vm.state.copied.single.songs), (text, 2));
    });

    test('should_keepALinkBesideTheSongs_andNotTwice', () async {
      await page([lemon]);
      await vm.onClipboard('Have a look: $albumLink?si=abc');
      final album = vm.state.copied.single;
      expect((album.kind, album.name), (ImageCopiedKind.album, 'open.spotify.com'));
      expect(album.saveIn, isNull, reason: 'no account on its service');
      expect(keys(vm.state.songs), ['lemon']);
      await vm.onClipboard(albumLink);
      expect(vm.state.nudged?.key, album.id);
      expect(vm.state.copied, hasLength(1));
      await vm.removeCopied(album.id);
      await until(() => vm.state.copied.isEmpty);
      expect(doors.said.last, s.removed);
      doors.undo!();
      await until(() => vm.state.copied.length == 1);
    });

    test('should_putAnAlbumIntoItsAccountsLibrary', () async {
      bench.sources['apple'] = InboxFakeSource(provider: MediaId.providerAppleMusic);
      await page([lemon]);
      await vm.onClipboard('https://music.apple.com/jp/album/paper-harbour/1234567890');
      final album = vm.state.copied.single;
      expect(album.saveIn, 'apple');
      await vm.saveAlbum(album.id);
      expect(doors.added, [('apple', '1234567890')]);
      expect(doors.said.last, s.saved);
      doors.addWorks = false;
      await vm.saveAlbum(album.id);
      expect(doors.said.last, s.saveFailed);
    });

    test('should_putANameIntoTheField_andAListOnTheList_while_wordsAreChosen', () async {
      await page([lemon]);
      vm.openWords();
      await vm.onClipboard('Blue Rev');
      expect(vm.state.words?.query, 'Blue Rev');
      expect(vm.state.songs, hasLength(1));
      await vm.onClipboard(list);
      await until(() => vm.state.added.length == 3);
      expect(vm.state.words?.query, 'Blue Rev', reason: 'the field is left as it is');
      vm.openWords('lemon');
      expect(vm.state.mode, ImageMode.fix);
      await vm.onClipboard('$list\n4. Cedar Smoke / June Alder');
      await until(() => vm.state.mode == ImageMode.songs && vm.state.songs.length == 5);
    });

    test('should_followTheText_when_itIsSplitAgain', () async {
      await page([lemon]);
      await vm.onClipboard(list);
      vm.openText(vm.state.copied.single.id);
      final text = vm.state.split!.text;
      expect(text.lines, hasLength(4), reason: 'its lines, the one about the list too');
      vm.changeText(text.swappedAt(1).toggled(3));
      await vm.saveText();
      await until(() => vm.state.songs.length == 3);
      expect(
        [for (final s in vm.state.songs.take(2)) (s.title, s.artist)],
        [('Half Lantern', 'Glass Harbour'), ('夜を渡る傘', '柊そら')],
      );
      expect(vm.state.split, isNull);
      expect(vm.state.copied.single.songs, 2);
      // One of its songs torn off by itself: the text knows.
      await vm.remove(vm.state.songs.first.key);
      await until(() => vm.state.copied.single.songs == 1);
      // None taken: the text goes.
      vm.openText(vm.state.copied.single.id);
      vm.changeText(vm.state.split!.text.toggled(2));
      await vm.saveText();
      await until(() => vm.state.copied.isEmpty);
      expect(keys(vm.state.songs), ['lemon']);
      expect(doors.said.last, s.removed);
      doors.undo!();
      await until(() => vm.state.copied.isNotEmpty && vm.state.songs.length == 2);
    });
  });

  group('one song put right', () {
    Future<void> fixing(String key, {int hits = 2}) async {
      vm.openWords(key);
      await until(() => vm.state.words!.hits.length == hits);
    }

    test('should_openWithItsOwnWords_whatItIsNow_andWhatElseItMayBe', () async {
      bench.has([track('lemon', 'Citron', '水野ハル'), blueRev]);
      await page([lemon, idol]);
      await vm.playAll();
      await fixing('lemon');
      final w = vm.state.words!;
      expect((w.target, w.given), ('lemon', true));
      expect(w.query, allOf(contains('Citron'), contains('水野ハル')));
      expect([for (final h in w.hits) (h.title, h.current)], [('Citron', true), ('Blue Rev', false)]);
      expect(vm.state.playing, isFalse, reason: 'the ears are wanted: the list waits');
      vm.showSongs();
      expect(vm.state.playing, isTrue);
    });

    test('should_openWithTheNameAsRead_when_thePictureSpellsItOtherwise', () async {
      await page([song('tide', '満ちる潮', '柊そら', 2)]);
      vm.openWords('tide');
      expect(vm.state.words!.picked, isEmpty, reason: 'not the whole line it was read from');
      expect(vm.state.words!.query, allOf(contains('満ちる潮'), isNot(contains('Blue'))));
    });

    test('should_letTheNamesWordsGo_when_aWordElsewhereIsPickedFirst', () async {
      await page([lemon, idol]);
      vm.openWords('lemon');
      vm.pickWords({tile('Blue')}, on: true);
      expect(vm.state.words!.query, 'Blue');
      vm.pickWords({tile('Rev')}, on: true);
      expect(vm.state.words!.query, 'Blue Rev');
      vm.pickWords({tile('Blue')}, on: false);
      expect(vm.state.words!.query, 'Rev');
    });

    test('should_putTheRightSongInTheWrongOnesPlace_inTheQueueToo', () async {
      bench.has([blueRev]);
      await page([lemon.changedIn('nav', (m) => m.copyWith(saved: true)), idol]);
      await vm.playAll();
      await fixing('lemon');
      await vm.pickHit(vm.state.words!.hits.last);
      await until(() => titles().first == 'Blue Rev');
      expect(titles(), ['Blue Rev', '夜明けの自転車']);
      expect(vm.state.songs.first.readTitle, 'Citron', reason: 'the words on the picture stay');
      expect(vm.state.songs.first.saved, isFalse, reason: 'another song: not the one kept');
      expect(vm.state.landed, 'lemon');
      expect(player.replaced, [('lemon', 'bluerev')]);
      expect((vm.state.playing, vm.state.nowKey), (true, 'lemon'));
      expect(player.lists, hasLength(1), reason: 'the queue was not started over');
    });

    test('should_beFound_when_oneThatWasNotIsPutRight', () async {
      await page([
        lemon,
        const ImageSong(
          key: 'idol',
          candidateTitle: '夜明けの自転車',
          candidateArtist: 'ミナトノオト',
          state: ImageSong.notFound,
          lines: [1],
        ),
      ]);
      bench.has([blueRev]);
      await fixing('idol', hits: 1);
      await vm.pickHit(vm.state.words!.hits.last);
      await until(() => vm.state.found.length == 2);
      expect(keys(vm.state.songs), ['lemon', 'idol']);
    });

    test('should_goBackToWhereTheListWas_when_oneWasOnlyListenedTo', () async {
      bench.has([blueRev]);
      await page([lemon, idol]);
      await vm.play('idol');
      player.positionMs = 42000;
      await fixing('idol');
      await vm.hear(vm.state.words!.hits.last);
      expect(vm.state.words!.hits.last.heard, isTrue);
      expect(player.heard, ['bluerev']);
      vm.showSongs();
      await until(() => player.lists.length == 2);
      expect((player.lists.last.$2.join(), player.lists.last.$3), ('lemonidol', 1));
      expect(player.from.last, (42000, false), reason: 'where it was, going on');
    });

    test('should_goOnWithTheSongHeard_when_itIsTaken', () async {
      bench.has([blueRev]);
      await page([lemon, idol]);
      await vm.play('idol');
      await fixing('idol');
      await vm.hear(vm.state.words!.hits.last);
      player.positionMs = 7000;
      await vm.pickHit(vm.state.words!.hits.last);
      expect((player.lists.last.$2.join(' '), player.lists.last.$3), ('lemon bluerev', 1));
      expect(player.from.last, (7000, false));
    });

    test('should_lookOnce_when_theWordsChangeOneAfterAnother', () async {
      bench.has([blueRev]);
      await page([lemon]);
      vm.openWords('lemon');
      await until(() => !vm.state.words!.running);
      bench.nav.searches.clear();
      vm.pickWords({tile('Blue')}, on: true);
      vm.pickWords({tile('Rev')}, on: true);
      await until(() => !vm.state.words!.running && vm.state.words!.query == 'Blue Rev');
      expect(bench.nav.searches.toSet(), {'Blue Rev'});
    });

    test('should_takeItOffThePicture_withAWayBack', () async {
      await page([lemon, idol]);
      await vm.remove('lemon');
      await until(() => vm.state.songs.length == 1);
      expect(doors.said, [s.removed]);
      doors.undo!();
      await until(() => vm.state.songs.length == 2);
      expect(keys(vm.state.songs), ['lemon', 'idol']);
    });

    test('should_giveTheSongsMenuTheSong_asTheAccountHasIt', () async {
      await page([lemon, unsure(idol)]);
      expect(vm.trackOf('lemon')?.id, MediaId.subsonic('lemon'));
      expect(vm.trackOf('idol'), isNull, reason: 'not for sure: no menu');
    });
  });

  group('into a playlist', () {
    Playlist night() => Playlist(id: MediaId.subsonic('p1'), name: 'Night Drive', canWrite: true);

    Future<void> lists([String? key]) async {
      await vm.openPlaylists(key);
      await until(() => vm.state.playlists!.lists.isNotEmpty);
    }

    test('should_addEverySongForSure_sayIt_andComeBack', () async {
      doors.playlists = FakePlaylistBackend(playlists: [night()], accountId: 'nav', hasFavorites: false);
      await page([lemon, idol]);
      await lists();
      vm.addToPlaylist(vm.state.playlists!.lists.single.key);
      await until(() => vm.state.mode == ImageMode.songs && !vm.state.listed);
      expect(seen.any((s) => s.listed && (s.playlists?.lists.single.on ?? false)), isTrue, reason: 'its row says so');
      expect(doors.playlists.calls, ['add:p1:lemon,idol']);
      expect(doors.said, isNotEmpty);
    });

    test('should_addTheOneSong_when_itsMenuAsks', () async {
      doors.playlists = FakePlaylistBackend(playlists: [night()], accountId: 'nav', hasFavorites: false);
      await page([lemon, idol]);
      await lists('idol');
      vm.addToPlaylist(vm.state.playlists!.lists.single.key);
      await until(() => vm.state.mode == ImageMode.songs);
      expect(doors.playlists.calls, ['add:p1:idol']);
    });

    test('should_putTheAccountInUse_when_itsPlaylistsAreOpened', () async {
      bench.sources['apple'] = InboxFakeSource(provider: MediaId.providerAppleMusic);
      bench.has([track('a0', 'Citron', '水野ハル', provider: MediaId.providerAppleMusic)], id: 'apple');
      await page([lemon]);
      vm.chooseSource('apple');
      await until(() => vm.state.found.isNotEmpty);
      await vm.openPlaylists();
      expect(doors.used, ['apple']);
    });

    test('should_makeThePlaylist_when_aNewOneIsNamed', () async {
      doors.playlists = FakePlaylistBackend(playlists: [night()], accountId: 'nav', hasFavorites: false);
      await page([lemon]);
      await lists();
      vm.newPlaylist('  ');
      expect(doors.playlists.calls, isEmpty);
      vm.newPlaylist(' 冬夜 ');
      expect([for (final l in vm.state.playlists!.lists) l.name], ['冬夜', 'Night Drive']);
      await until(() => vm.state.mode == ImageMode.songs);
      expect(doors.playlists.calls, ['create:冬夜', 'add:new-1:lemon']);
    });

    test('should_neverTakeASongOut_when_aPlaylistHasItAlready', () async {
      doors.playlists = FakePlaylistBackend(
        playlists: [night()],
        songs: {
          'p1': ['lemon'],
        },
        accountId: 'nav',
        hasFavorites: false,
      );
      await page([lemon]);
      await lists();
      await until(() => vm.state.playlists!.lists.single.on);
      vm.addToPlaylist(vm.state.playlists!.lists.single.key);
      await until(() => vm.state.mode == ImageMode.songs);
      expect(doors.playlists.calls, isEmpty);
    });

    test('should_sayHowManyAreLeftOut', () async {
      doors.playlists = FakePlaylistBackend(playlists: [night()], accountId: 'nav', hasFavorites: false);
      bench.sources['nav2'] = InboxFakeSource();
      final theirs = ImageMatch.of(track('x', '夜明けの自転車', 'ミナトノオト'), ImageSong.found);
      await page([
        lemon,
        idol.withAnswers({'nav': ImageMatch.none, 'nav2': theirs}),
      ]);
      await lists();
      expect(vm.state.playlists!.missing, 1);
      expect(rowsOf(vm.state).first, isA<SaidRow>().having((r) => (r.saying, r.n), 'line', (ImageSaying.leftOut, 1)));
    });
  });

  group('no way to look', () {
    const unasked = ImageSong(
      key: 'lemon',
      candidateTitle: 'Citron',
      candidateArtist: '水野ハル',
      state: ImageSong.unlooked,
      lines: [0],
    );

    test('should_leadToSettings_when_thereIsNoAccount', () async {
      bench
        ..sources.clear()
        ..reach = Reach.no;
      await page(const [unasked], active: null);
      expect(vm.state.lookupTrouble, ImageLookupTrouble.noAccount);
      vm.addAccount();
      expect(doors.accountsOpened, [null]);
    });

    test('should_openTheAccountsPage_when_reconnectingDidNotHelp', () async {
      bench.reach = Reach.no;
      await page(const [unasked]);
      vm.accounts = ImageAccounts(all: await bench.profiles(), active: 'nav', reconnect: true);
      await until(() => vm.state.lookupTrouble == ImageLookupTrouble.reconnect);
      await vm.reconnect();
      expect(doors.accountsOpened.single?.id, 'nav');
    });
  });

  group('several pictures', () {
    test('should_putTogetherASong_fromWordsOfTwoPictures', () async {
      bench.has([blueRev]);
      await page([lemon]);
      final first = vm.state.pictures.single.id;
      final second = await another('second', also, const []);
      vm.openWords();
      vm.pickWords({tile('Blue'), tile('Rev')}, on: true);
      vm.turnTo(1);
      expect(vm.state.words!.query, 'Blue Rev', reason: 'what is chosen stays, and shows in the field');
      expect(vm.state.words!.picked, isEmpty, reason: "none of this picture's words are");
      vm.pickWords({tile('Half'), tile('Lantern')}, on: true);
      expect(vm.state.words!.query, 'Blue Rev Half Lantern');
      vm.turnTo(0);
      expect(vm.state.words!.picked, hasLength(2), reason: 'chosen here still');
      await vm.drop();
      await until(() => vm.state.songs.length == 2 && vm.state.added.length == 1);
      expect(vm.state.words!.query, '');
      expect(vm.state.songs.first.places.keys, [first, second], reason: 'marked on both');
    });

    test('should_showThePictureThatNamesIt_when_aSongIsTapped', () async {
      await page([lemon]);
      await another('second', also, [idol, lemon]);
      await vm.play('idol');
      expect(vm.state.at, 1);
      // This one names it too: nothing moves.
      await vm.play('lemon');
      expect(player.lists, hasLength(2));
      expect(vm.state.at, 1);
    });

    test('should_takeThePictureInViewOut_withOneUndo', () async {
      await page([lemon]);
      await another('second', also, [lemon, idol]);
      vm.turnTo(1);
      await vm.takeOut();
      await until(() => vm.state.pictures.length == 1);
      expect(keys(vm.state.songs), ['lemon']);
      expect(vm.state.at, 0);
      expect(doors.said, [s.takenOut]);
      doors.undo!();
      await until(() => vm.state.pictures.length == 2 && vm.state.at == 1);
      expect(vm.state.songs, hasLength(2));
      expect(doors.archived, 0);
    });

    test('should_archiveTheEntry_when_itsOnlyPictureIsTakenOut', () async {
      await page([lemon]);
      await vm.takeOut();
      expect((doors.archived, vm.leave.value), (1, true));
      expect(vm.state.pictures, hasLength(1));
    });

    test('should_clearOnlyThePictureInView', () async {
      await page([lemon]);
      await another('second', also, [idol]);
      vm.turnTo(1);
      await vm.clearReading();
      await until(() => vm.state.songs.length == 1);
      expect(keys(vm.state.songs), ['lemon']);
      expect([for (final p in vm.state.pictures) p.reading], [InboxImageReading.done, InboxImageReading.notRead]);
      expect(rowsOf(vm.state).last, isA<UnreadRow>());
    });

    test('should_showTheFirstNewOne_when_picturesAreAdded', () async {
      await page([lemon]);
      await vm.addPictures([
        bench.picture('one', const []),
        bench.picture('two', const ['Slow Ferry']),
      ]);
      await until(() => vm.state.pictures.length == 2);
      expect(vm.state.at, 1);
      expect(vm.state.songs.first.key, 'lemon', reason: 'the songs there stay');
    });
  });

  test('should_sayItIsGone_when_theEntryLeavesTheInbox', () async {
    await page([lemon]);
    await bench.repository.archive(entryId);
    for (final p in bench.repository.pictures(entryId).rows) {
      await bench.repository.deleteImage(p.id);
    }
    await until(() => vm.state.gone);
  });
}

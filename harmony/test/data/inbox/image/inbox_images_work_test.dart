import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/account_asking.dart';
import 'package:yoin/data/inbox/image/inbox_image_models.dart';
import 'package:yoin/data/inbox/image/inbox_images.dart';
import 'package:yoin/data/inbox/image/song_name_models.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/model/model.dart';

import '../../../support/inbox_fakes.dart';
import '../../../support/inbox_picture_bench.dart';

class _TooMany implements Exception {}

/// The picture worker, and the songs the listener puts on the list (Android's
/// InboxImagesWorkTest): what it does as the model and the accounts can or can't answer.
void main() {
  late PictureBench bench;
  late FakeNameModel lemonModel;

  setUp(() {
    bench = PictureBench()..has([song('lemon', 'Lemon', '米津玄師')]);
    lemonModel = FakeNameModel((_) => const [AiSongName('Lemon', '米津玄師', null)]);
  });
  tearDown(() => bench.close());

  ImageNameReader by(SongNameModel model) => ImageNameReader(device: () async => model, cloud: () async => null);
  InboxImages open({List<Duration> retryDelays = const [], AccountAsking? asking}) =>
      bench.open(names: by(lemonModel), retryDelays: retryDelays, asking: asking);

  const lemon = ['Lemon - 米津玄師'];
  InboxImage only(String id) => bench.repository.pictures(id).shown.single;
  String state(String id) => only(id).songsState;

  Future<void> waitFor(String what, bool Function() check) async {
    for (var i = 0; i < 500 && !check(); i++) {
      await Future<void>.delayed(const Duration(milliseconds: 10));
    }
    expect(check(), isTrue, reason: what);
  }

  /// A picture looked through.
  Future<String> checked([List<String> lines = lemon]) async {
    open();
    final id = await bench.keep({'a': lines});
    expect(state(id), ImageSongsState.checked);
    return id;
  }

  test('should_showTheNamesNotLookedFor_when_noAccountAnswers_andLookAgainWithoutAskingTheModel', () async {
    bench.reach = Reach.no;
    open();
    final id = await bench.keep({'a': lemon});
    expect(state(id), ImageSongsState.unreached);
    expect(
      [for (final s in only(id).songList) (s.candidateTitle, s.candidateArtist, s.state)],
      [('Lemon', '米津玄師', ImageSong.unlooked)],
    );
    expect(only(id).namesBy, NamesBy.device.code);
    expect(lemonModel.asked, 1);

    // More pictures in: the one not reached isn't asked of the model again.
    await bench.keep({
      'b': ['晴天 - 周杰伦'],
    });
    expect(lemonModel.asked, 2);
    expect(state(id), ImageSongsState.unreached);

    // An account is back: looked for again with the names kept.
    bench.reach = Reach.yes;
    await bench.images.askAgain();
    await bench.images.idle();
    expect(state(id), ImageSongsState.checked);
    expect(only(id).songList.single.state, ImageSong.found);
    await bench.images.recheck(id);
    await bench.images.idle();
    expect(state(id), ImageSongsState.checked);
    expect(lemonModel.asked, 2);
  });

  test('should_giveUpWaitingOnAHungSearch_andTryAgainWhenThePageOpens', () async {
    bench.reach = Reach.hangs;
    open();
    final id = await bench.keep({'a': lemon});
    expect(state(id), ImageSongsState.unreached);

    bench.reach = Reach.yes;
    await bench.images.opened(id);
    await bench.images.idle();
    expect(state(id), ImageSongsState.checked);
    expect(lemonModel.asked, 1);
  });

  test('should_keepWhatWasDoneByHand_when_aLookUpFails', () async {
    final id = await checked();
    await bench.images.updateSong(
      id,
      bench.songs(id).single.key,
      (s) => s.changedIn('nav', (m) => m.copyWith(saved: true)),
    );
    bench.reach = Reach.no;
    await bench.images.recheck(id);
    await bench.images.idle();
    expect(state(id), ImageSongsState.unreached);
    final kept = bench.songs(id).single;
    expect(kept.saved && kept.isFound, isTrue);
  });

  test('should_putItOnTopAndLookForItAtOnce_when_wordsAreAdded', () async {
    final id = await checked();
    bench.has([song('bluerev', 'Blue Rev', 'Alvvays')]);
    final added = await bench.images.add(id, ImageSong.fromWords('Blue Rev Alvvays'));
    expect(added.isNew, isTrue);
    expect([for (final s in bench.songs(id)) s.candidateTitle], ['Blue Rev Alvvays', 'Lemon']);
    expect(bench.songs(id).first.state, ImageSong.unlooked);

    await bench.images.lookUp(id, [added.key], 'nav');
    expect(bench.songs(id).first.isFound, isTrue);
    expect(bench.songs(id).first.mediaId, 'bluerev');
    expect(bench.images.looking.value, isEmpty);
  });

  test('should_pointAtTheSongThere_when_theSameWordsAreAddedAgain', () async {
    final id = await checked();
    final first = await bench.images.add(id, ImageSong.fromWords('Blue Rev'));
    expect(await bench.images.add(id, ImageSong.fromWords('blue  rev')), (key: first.key, isNew: false));
    final there = bench.songs(id).last.key;
    expect(await bench.images.add(id, ImageSong.fromWords('米津玄師 Lemon')), (key: there, isNew: false));
    expect(bench.songs(id), hasLength(2));
  });

  test('should_keepOneRow_when_theWordsTurnOutToBeASongAlreadyThere', () async {
    final id = await checked();
    final there = bench.songs(id).single.key;
    final said = bench.images.same.first;

    // A name read wrong the first time, say: the words differ, the song is the same.
    final added = await bench.images.add(id, ImageSong.fromWords('lemon single version'));
    bench.has([song('lemon', 'lemon single version', '米津玄師')]);
    await bench.images.lookUp(id, [added.key], 'nav', justAdded: true);
    expect([for (final s in bench.songs(id)) s.key], [there]);
    expect((await said).key, there);
  });

  test('should_keepBothRows_when_anotherAccountHasOneSongForTheTwo', () async {
    final id = await checked();
    Future<String> put(String words, Track track) async {
      bench.has([track]);
      final added = await bench.images.add(id, ImageSong.fromWords(words));
      await bench.images.lookUp(id, [added.key], 'nav', justAdded: true);
      return added.key;
    }

    final blue = await put('Blue Ann Rivers', song('blue', 'Blue', 'Ann Rivers'));
    final other = await put('Blue Harbour Ann Rivers', song('blue11', 'Blue Harbour', 'Ann Rivers'));
    expect(bench.songs(id), hasLength(3));

    bench.has([song('one', 'Blue', 'Ann Rivers'), song('one', 'Blue Harbour', 'Ann Rivers')], id: 'b');
    await bench.images.lookIn(id, 'b');
    expect({for (final s in bench.songs(id)) s.key}, containsAll([blue, other]));
    expect(bench.songs(id), hasLength(3), reason: 'asking another account takes no row away');
    final now = bench.songs(id).firstWhere((s) => s.key == other);
    expect((now.answers['nav']?.mediaId, now.answers['b']?.mediaId), ('blue11', 'one'));
  });

  test('should_dropALateAnswer_when_theSongWasPutRightMeanwhile', () async {
    final id = await checked();
    final key = bench.songs(id).single.key;
    bench.has([song('lemonB', 'Lemon', '米津玄師'), song('rainB', 'Rain Letters', 'Ann Rivers')], id: 'b');
    bench.gate = Completer();
    final before = bench.asked;
    final asked = bench.images.lookIn(id, 'b');
    await waitFor('asked', () => bench.asked > before);

    await bench.images.updateSong(id, key, (s) => s.corrected('nav', song('rain', 'Rain Letters', 'Ann Rivers')));
    bench.gate!.complete();
    await asked;
    final now = bench.songs(id).single;
    expect(now.answers['b']?.mediaId, 'rainB', reason: 'asked again, for the song it is now');
    expect(now.answers['nav']?.mediaId, 'rain');
  });

  test('should_notTakeTheOldNamesAnswers_when_theNamesAreLookedForAgain', () async {
    final id = await checked();
    final key = bench.songs(id).single.key;
    await bench.images.updateSong(id, key, (s) => s.corrected('nav', song('rain', 'Rain Letters', 'Ann Rivers')));
    bench
      ..has([song('lemonB', 'Lemon', '米津玄師')], id: 'b')
      ..has(const []);
    await bench.images.recheck(id);
    await bench.images.idle();
    expect(bench.songs(id).single.answers.keys, {'nav'});
  });

  test('should_putASongBack_when_thePictureWasReadAgainOrClearedSince', () async {
    final id = await checked();
    bench.has([song('bluerev', 'Blue Rev', 'Alvvays'), song('lemon', 'Lemon', '米津玄師')]);
    final added = await bench.images.add(id, ImageSong.fromWords('Blue Rev'));
    await bench.images.lookUp(id, [added.key], 'nav');
    final read = bench.songs(id).last.key;

    final removed = await bench.images.remove(id, added.key);
    await bench.images.reread(id);
    await bench.images.idle();
    expect([for (final s in bench.songs(id)) s.key], [read]);
    await bench.images.putBack(id, removed!);
    expect([for (final s in bench.songs(id)) s.key], [added.key, read]);
    expect(bench.songs(id).first.mediaId, 'bluerev', reason: 'with what was found for it');

    final twice = await bench.images.remove(id, added.key);
    await bench.images.clear(id);
    await bench.images.putBack(id, twice!);
    expect([for (final s in bench.songs(id)) s.key], [added.key]);
  });

  test('should_haveOneRow_when_aSongPutThereIsReadByItselfLater', () async {
    lemonModel.answer = (text) => [
      const AiSongName('Lemon', '米津玄師', null),
      if (text.contains('Blue')) const AiSongName('Blue Rev', 'Alvvays', null),
    ];
    final id = await checked();
    bench.has([song('bluerev', 'Blue Rev', 'Alvvays'), song('lemon', 'Lemon', '米津玄師')]);
    final added = await bench.images.add(id, ImageSong.fromWords('Blue Rev'));
    await bench.images.lookUp(id, [added.key], 'nav', justAdded: true);
    final read = bench.songs(id).last.key;

    bench.said['a'] = [...lemon, 'Blue Rev - Alvvays'];
    await bench.images.reread(id);
    await bench.images.idle();
    expect([for (final s in bench.songs(id)) s.key], [added.key, read]);
    expect(bench.songs(id).first.also.single.lines, [1]);
    await bench.images.recheck(id);
    await bench.images.idle();
    expect([for (final s in bench.songs(id)) s.key], [added.key, read]);
    expect(bench.songs(id).first.also, hasLength(1));
  });

  test('should_haveOneRow_when_thePictureNamesASongTwice', () async {
    lemonModel.answer = (_) => const [AiSongName('また明日の駅 で', null, null), AiSongName('また明日の駅で', '水野ハル', null)];
    bench.has([song('eki', 'また明日の駅で', '水野ハル')]);
    final id = await checked(['歌:「また明日の駅', 'で」を聴いた', 'また明日の駅で - 水野ハル']);
    final one = bench.songs(id).single;
    expect(one.isFound, isTrue);
    expect({...one.lines, for (final p in one.also) ...p.lines}, {0, 1, 2}, reason: 'both places are its own');
  });

  test('should_keepTwoSongs_when_twoArtistsShareATitle', () async {
    final id = await checked();
    await bench.images.add(id, ImageSong.fromWords('花火 aiko'));
    await bench.images.add(id, ImageSong.fromWords('花火 三浦大知'));
    expect({for (final s in bench.songs(id)) s.key}, hasLength(3));
  });

  test('should_keepWhatTheListenerAdded_when_thePictureIsReadAgainOrItsReadingCleared', () async {
    final id = await checked();
    final read = bench.songs(id).single.key;
    final added = await bench.images.add(id, ImageSong.fromWords('Blue Rev', spans: const [ImageSpan(7, 0, 8)]));

    bench.said['a'] = ['a line above', 'Blue Rev', ...lemon];
    await bench.images.reread(id);
    await bench.images.idle();
    expect([for (final s in bench.songs(id)) s.key], [added.key, read]);
    expect(bench.songs(id).first.lines, [1], reason: 'where its words are now');

    await bench.images.clear(id);
    expect([for (final s in bench.songs(id)) s.key], [added.key], reason: 'the names the app read go');
  });

  test('should_keepASongAddedByHand_when_theNamesAreLookedForAgain', () async {
    final id = await checked();
    final read = bench.songs(id).single.key;
    final added = await bench.images.add(id, ImageSong.fromWords('Blue Rev'));
    bench.reach = Reach.no;
    await bench.images.recheck(id);
    await bench.images.idle();
    expect(bench.songs(id).last.state, ImageSong.found, reason: 'what was found stays found');
    bench.reach = Reach.yes;
    await bench.images.recheck(id);
    await bench.images.idle();
    expect(state(id), ImageSongsState.checked);
    expect([for (final s in bench.songs(id)) s.key], [added.key, read]);
  });

  test('should_leaveTheNamesToBeLookedFor_when_aSongIsAddedMeanwhile', () async {
    bench.reach = Reach.no;
    open();
    final id = await bench.keep({'a': lemon});
    final added = await bench.images.add(id, ImageSong.fromWords('Blue Rev'));
    await bench.images.lookUp(id, [added.key], 'nav');
    expect(state(id), ImageSongsState.unreached, reason: 'still to be tried again');
    expect(bench.images.unanswered.value, {(entryId: id, key: added.key, profileId: 'nav')});

    // An account is back: asked again by itself.
    bench
      ..reach = Reach.yes
      ..has([song('bluerev', 'Blue Rev', 'Alvvays')]);
    await bench.images.askAgain();
    await waitFor('asked again', () => bench.songs(id).first.mediaId == 'bluerev');
    expect(bench.images.unanswered.value, isEmpty);
  });

  test('should_askOnlyForWhatAnAccountHasNotAnswered_when_itIsChosen', () async {
    final id = await checked();
    bench.sources['b'] = InboxFakeSource();
    await bench.images.lookIn(id, 'b');
    expect(bench.songs(id).single.answers.keys, unorderedEquals(['nav', 'b']));
    final asked = bench.asked;
    await bench.images.lookIn(id, 'b');
    expect(bench.asked, asked);
  });

  test('should_lookForEverySongOfAPlaylist_thoughTheModelNamesTwelve', () async {
    final playlist = [for (var i = 1; i <= 20; i++) AiSongName('Song $i', 'Artist $i', null)];
    lemonModel.answer = (_) => playlist.take(SongNamePrompt.maxSongs).toList();
    final id = await checked([for (final n in playlist) '${n.title} - ${n.artist}']);
    expect([for (final s in bench.songs(id)) s.candidateTitle], [for (final n in playlist) n.title]);
  });

  group('an account that wants to be left alone', () {
    final chart = [for (var i = 1; i <= 20; i++) 'Sketch No. ${String.fromCharCode(65 + i)}'];
    final lines = ['冬季单曲榜 TOP 20', for (final (i, t) in chart.indexed) '${i + 1} $t | Kohaku'];

    SearchResults hasOnlyTheChart(String query, String id) {
      final title = query.endsWith(' Kohaku') ? query.substring(0, query.length - 7) : query;
      return SearchResults(tracks: [if (chart.contains(title)) song(id, title, 'Kohaku')]);
    }

    /// The account's searches: found, but for the [tooMany]th one asked.
    void answers([Set<int> tooMany = const {}]) {
      var asked = 0;
      bench.nav.onSearch = (query) async {
        if (tooMany.contains(++asked)) throw _TooMany();
        await Future<void>.delayed(const Duration(milliseconds: 5));
        return hasOnlyTheChart(query, query);
      };
    }

    InboxImages resting(int restMs, int patienceMs) => bench.open(
      accountTimeout: const Duration(seconds: 1),
      asking: AccountAsking(
        restOf: (e) => e is _TooMany ? Duration(milliseconds: restMs) : null,
        patience: Duration(milliseconds: patienceMs),
      ),
    );

    test('should_findTheWholeChart_when_theAccountAsksForAMomentInBetween', () async {
      answers({7, 15});
      resting(150, 5000);
      final id = await bench.keep({'chart': lines});
      expect(
        [for (final s in bench.songs(id)) (s.candidateTitle, s.state)],
        [for (final t in chart) (t, ImageSong.found)],
      );
    });

    test('should_keepWhatWasFound_andGoOnByItself_when_theAccountAsksForLonger', () async {
      answers({9});
      resting(700, 0);
      final id = await bench.keep({'chart': lines});
      expect(state(id), ImageSongsState.unreached);
      expect([for (final s in bench.songs(id)) s.candidateTitle], chart);
      expect({for (final s in bench.songs(id)) s.state}, {ImageSong.found, ImageSong.unlooked});

      await waitFor('gone on with', () => state(id) == ImageSongsState.checked);
      expect({for (final s in bench.songs(id)) s.state}, {ImageSong.found});
      // One question was turned away; none was asked twice but that one.
      expect(bench.nav.searches.where((q) => q.endsWith(' Kohaku')), hasLength(chart.length + 1));
    });

    test('should_askAgainByItself_when_theAccountChosenWantsToBeLeftAlone', () async {
      answers();
      final images = resting(500, 0)..start();
      final id = await bench.keep({'chart': lines});
      expect(state(id), ImageSongsState.checked);

      final asked = <String>[];
      bench.sources['b'] = InboxFakeSource()
        ..onSearch = (query) async {
          asked.add(query);
          if (asked.length == 4) throw _TooMany();
          await Future<void>.delayed(const Duration(milliseconds: 5));
          return hasOnlyTheChart(query, 'other $query');
        };
      await images.lookIn(id, 'b');
      expect(asked.take(3), [for (final t in chart.take(3)) '$t Kohaku'], reason: 'from the top of the picture');
      expect(images.unanswered.value, isNotEmpty);
      await waitFor('asked again', () => bench.songs(id).every((s) => s.answers['b']?.found ?? false));
      expect(images.unanswered.value, isEmpty);
    });
  });

  test('should_startTheTimedRetriesOver_when_theAccountsChange', () async {
    bench.reach = Reach.no;
    open(retryDelays: const [Duration(milliseconds: 50)]);
    final id = await bench.keep({'a': lemon});
    expect(state(id), ImageSongsState.unreached);
    await waitFor('tried again once', () => bench.asked >= 2);
    await Future<void>.delayed(const Duration(milliseconds: 200));
    final settled = bench.asked;
    expect(settled, 2, reason: 'once after each delay');

    await bench.images.askAgain();
    await waitFor('asked now and on a timer again', () => bench.asked >= settled + 2);
  });
}

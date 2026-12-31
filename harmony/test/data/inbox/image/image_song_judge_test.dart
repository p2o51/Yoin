// What a name read off a picture comes to in the listener's accounts: :shared's ImageSongJudgeTest, ChosenWordsTest
// and the words that go on in the next line (ChartNamesTest) on the Dart port. Songs and singers beyond the
// well-known titles are invented.
import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/account_asking.dart';
import 'package:yoin/data/inbox/image/image_song_judge.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/song_candidates.dart';
import 'package:yoin/data/inbox/image/word_tiles.dart';

typedef Song = ({String title, String artist});

Song s(String title, String artist) => (title: title, artist: artist);

const judge = ImageSongJudge();

class TooMany implements Exception {
  TooMany(this.wait);
  final Duration wait;
}

void main() {
  final searched = <String>[];
  setUp(searched.clear);

  Future<JudgedSong<Song>> look(
    SongCandidate candidate,
    List<Song> Function(String query) library, {
    String read = '',
    List<Song> Function(String query, int count)? songs,
  }) => judge.judge<Song>(
    candidate: candidate,
    readText: read,
    search: (q) async {
      searched.add(q);
      return library(q);
    },
    titleOf: (h) => h.title,
    artistOf: (h) => h.artist,
    searchSongs: songs == null ? null : (q, count) async => songs(q, count),
  );

  group('a verdict', () {
    test('is found, to check or not found as title and artist agree', () {
      expect(judge.verdict('Lemon', '米津玄師', '', 'Lemon', '米津玄師'), ImageVerdict.found);
      expect(judge.verdict('Lemon', null, '米津玄師\n《Lemon》', 'Lemon', '米津玄師'), ImageVerdict.found);
      expect(judge.verdict('Lemon', null, '今天听了《Lemon》', 'Lemon', '米津玄師'), ImageVerdict.review);
      expect(judge.verdict('晴天', '周杰伦', '', 'Lemon', '米津玄師'), ImageVerdict.notFound);
    });

    test("goes by the row's own artist, not one the list names elsewhere", () {
      const playlist = '长街之后\n王菲\n晴天\n周杰伦\n花火\n米津玄師\nFirst Love\n宇多田ヒカル';
      expect(judge.verdict('长街之后', '王菲', playlist, '长街之后', '周杰伦'), ImageVerdict.review);
      expect(judge.verdict('长街之后', '王菲', playlist, '长街之后', '王菲'), ImageVerdict.found);
      expect(judge.verdict('花火', null, playlist, '花火', '宇多田ヒカル'), ImageVerdict.found);
    });

    test('only checks a title without its subtitle, or with misread characters', () {
      for (final (a, b, by) in [
        ('Cherish', 'Cherish (My Love)', 'ILLIT'),
        ('Cherish (My Love)', 'Cherish', 'ILLIT'),
        ('Cherish (My', 'Cherish (My Love)', 'ILLIT'),
        ('夜曲', '夜曲 - Live', '周杰伦'),
        ('藩多粒', '潘多拉', '林小舟'),
        ('末来', '未来', '林小舟'),
      ]) {
        expect(judge.verdict(a, by, '', b, by), ImageVerdict.review, reason: '$a / $b');
      }
      expect(judge.verdict('Cherish', 'ILLIT', '', 'Perish (Remix)', 'ILLIT'), ImageVerdict.notFound);
      expect(judge.verdict('末', null, '', '未', '林小舟'), ImageVerdict.notFound);
    });

    test('of a weak name is shown only when a search backs it', () {
      const weak = SongCandidate('Midnight', null, CandidateRule.layout);
      expect(judge.keeps(weak, ImageVerdict.notFound), isFalse);
      expect(judge.keeps(weak, null), isFalse);
      expect(judge.keeps(weak, ImageVerdict.review), isTrue);
      expect(
        judge.keeps(const SongCandidate('Lemon', '米津玄師', CandidateRule.possessive), ImageVerdict.notFound),
        isTrue,
      );
    });
  });

  group('one name', () {
    test('is looked for the other way round when nothing says which is the title', () async {
      final judged = await look(
        const SongCandidate('Kiri Ono', 'Night Ferry', CandidateRule.dash, swappable: true),
        (q) => q == 'Night Ferry Kiri Ono' ? [s('Night Ferry', 'Kiri Ono')] : const [],
      );
      expect((judged.verdict, judged.title), (ImageVerdict.found, 'Night Ferry'));
      expect(searched, ['Kiri Ono Night Ferry', 'Kiri Ono', 'Night Ferry Kiri Ono']);
    });

    test('is searched once when that finds it, else by its title alone, and deep', () async {
      const glow = SongCandidate('微光', '周杰伦', CandidateRule.model);
      await look(glow, (_) => [s('微光', '周杰伦')]);
      expect(searched, ['微光 周杰伦']);
      searched.clear();
      final judged = await look(
        glow,
        (q) => q == '微光' ? [for (var i = 1; i < 10; i++) s('微光', 'Singer $i'), s('微光', '周杰伦')] : [s('晴天', '周杰伦')],
      );
      expect((judged.verdict, judged.hit!.artist), (ImageVerdict.found, '周杰伦'));
      expect(searched, ['微光 周杰伦', '微光']);
    });

    test("with a misread title is looked for among the artist's songs, then as it likely was", () async {
      const misread = SongCandidate('别怕，末来会来', '林小舟', CandidateRule.model);
      final asked = <(String, int)>[];
      final all = [for (var i = 1; i < 22; i++) s('Song $i', '林小舟'), s('别怕，未来会来', '林小舟')];
      final judged = await look(
        misread,
        (_) => const [],
        songs: (q, count) {
          asked.add((q, count));
          return all.take(count).toList();
        },
      );
      expect((judged.verdict, judged.hit!.title), (ImageVerdict.review, '别怕，未来会来'));
      expect(asked, [('林小舟', ImageSongJudge.titleSearchDepth)]);
      expect(searched, ['别怕，末来会来 林小舟', '别怕，末来会来']);

      searched.clear();
      final mended = await look(
        misread,
        (q) => q == '别怕，未来会来 林小舟' ? [s('别怕，未来会来', '林小舟')] : const [],
        songs: (_, _) => all.take(21).toList(),
      );
      expect(mended.verdict, ImageVerdict.review);
      expect(searched.last, '别怕，未来会来 林小舟');

      searched.clear();
      await look(
        const SongCandidate('Hello', 'Adele', CandidateRule.model),
        (_) => const [],
        songs: (_, _) => const [],
      );
      expect(searched, ['Hello Adele', 'Hello']);
    });

    test('is never found for sure by the mended title alone', () async {
      final judged = await look(
        const SongCandidate('我们的末来会更好的明天吧', '林小舟', CandidateRule.model),
        (q) => q == '我们的未来会更好的明天吧 林小舟' ? [s('我们的未来会更好的明天吧', '林小舟')] : const [],
      );
      expect(judged.verdict, ImageVerdict.review);
    });
  });

  group('picked words', () {
    Future<JudgedSong<Song>> words(
      String words,
      List<Song> Function(String) library, {
      List<int> perLine = const [],
      String read = '',
    }) => judge.judgeWords<Song>(
      words: words,
      lineBreaks: perLine,
      readText: read,
      search: (q) async {
        searched.add(q);
        return library(q);
      },
      titleOf: (h) => h.title,
      artistOf: (h) => h.artist,
    );

    test('find the song whichever way round they stand', () async {
      final ferry = s('Night Ferry', 'Kiri Ono');
      expect((await words('Night Ferry Kiri Ono', (_) => [ferry])).verdict, ImageVerdict.found);
      expect((await words('Kiri Ono Night Ferry', (_) => [ferry])).verdict, ImageVerdict.found);
      expect(searched, ['Night Ferry Kiri Ono', 'Kiri Ono Night Ferry']);
    });

    test('take the artist from the picture when only a title is picked', () async {
      final hits = [s('Night Ferry', 'Someone Else'), s('Night Ferry', 'Kiri Ono')];
      final found = await words('Night Ferry', (_) => hits, read: 'Kiri Ono\nNight Ferry');
      expect((found.verdict, found.hit), (ImageVerdict.found, hits[1]));
      expect((await words('Night Ferry', (_) => hits)).verdict, ImageVerdict.review);
    });

    test('part where their line ends', () async {
      final found = await words(
        'Rolling Slow The Lamps of May',
        (q) => q == 'Rolling Slow' ? [s('Rolling Slow', 'The Lamps of May')] : const [],
        perLine: [2, 4],
      );
      expect((found.title, found.artist), ('Rolling Slow', 'The Lamps of May'));
      final none = await words('tonight again', (_) => [s('Something', 'Else')]);
      expect((none.verdict, none.hit), (ImageVerdict.notFound, null));
    });
  });

  group('the accounts', () {
    final thirty = [
      for (var i = 1; i <= 30; i++) SongCandidate('Sketch $i', 'Kohaku', CandidateRule.dash, lines: [i]),
    ];
    JudgedSong<Song> found(SongCandidate c) => JudgedSong(ImageVerdict.found, s(c.title, 'Kohaku'), c.title, 'Kohaku');

    /// Runs [work] on the test's clock and says how long it took by it.
    Future<Duration> timed(WidgetTester tester, Future<void> work) async {
      var done = false;
      final start = tester.binding.clock.now();
      unawaited(work.whenComplete(() => done = true));
      while (!done) {
        await tester.pump(const Duration(milliseconds: 10));
      }
      await work;
      return tester.binding.clock.now().difference(start);
    }

    AccountAsking asking(WidgetTester tester) {
      final start = tester.binding.clock.now();
      return AccountAsking(
        restOf: (e) => e is TooMany ? e.wait : null,
        now: () => tester.binding.clock.now().difference(start),
      );
    }

    test('give the best answer of all, or none when nobody answered', () async {
      const lemon = SongCandidate('Lemon', null, CandidateRule.bracketed);
      final answers = <String, JudgedSong<Song>>{
        'a': const JudgedSong(ImageVerdict.notFound, null, 'Lemon', null),
        'b': JudgedSong(ImageVerdict.review, s('Lemon', 'Someone'), 'Lemon', null),
        'c': JudgedSong(ImageVerdict.found, s('Lemon', '米津玄師'), 'Lemon', null),
      };
      final best = await judge.find<String, Song>([lemon], ['a', 'x', 'b', 'c'], (account, _) async {
        if (account == 'x') throw StateError('offline');
        return answers[account]!;
      });
      expect(best!.single!.$1, 'c');
      expect(await judge.find<String, Song>([lemon], ['x'], (_, _) async => null), isNull);
      expect(await judge.find<String, Song>([lemon], const <String>[], (_, _) async => null), isNull);
    });

    testWidgets('are asked a few names at a time, from the top of the picture', (tester) async {
      final begun = <int>[];
      var now = 0, most = 0;
      List<JudgedIn<String, Song>?>? songs;
      await timed(
        tester,
        judge
            .find<String, Song>(thirty.reversed.toList(), ['nav'], (_, c) async {
              begun.add(c.lines.single);
              now++;
              if (now > most) most = now;
              await Future<void>.delayed(Duration(milliseconds: 100 + c.lines.single % 4 * 30));
              now--;
              return found(c);
            }, asking: asking(tester))
            .then((v) => songs = v),
      );
      expect(begun, [for (var i = 1; i <= 30; i++) i]);
      expect(most, 3);
      expect(songs!.every((v) => v != null), isTrue);
    });

    testWidgets('that never answer are given up on after the first names', (tester) async {
      final asked = <String, int>{};
      List<JudgedIn<String, Song>?>? songs;
      final took = await timed(
        tester,
        judge
            .find<String, Song>(thirty.take(5).toList(), ['hung', 'nav'], (account, c) {
              asked[account] = (asked[account] ?? 0) + 1;
              return account == 'hung' ? Completer<JudgedSong<Song>>().future : Future.value(found(c));
            }, timeout: const Duration(seconds: 1))
            .then((v) => songs = v),
      );
      expect(songs!.map((v) => v!.$1), List.filled(5, 'nav'));
      expect(asked['hung'], 3);
      expect(took, lessThan(const Duration(milliseconds: 1100)));
    });

    testWidgets('that say there were too many are waited for, and nothing ends as not found', (tester) async {
      var asked = 0;
      final begun = <int>[];
      Duration? restsUntil;
      final start = tester.binding.clock.now();
      Duration now() => tester.binding.clock.now().difference(start);
      List<JudgedIn<String, Song>?>? songs;
      final took = await timed(
        tester,
        judge
            .find<String, Song>(thirty, ['apple'], (_, c) async {
              await Future<void>.delayed(const Duration(milliseconds: 50));
              if (restsUntil != null && now() < restsUntil!) throw TooMany(restsUntil! - now());
              if (++asked == 10) {
                restsUntil = now() + const Duration(seconds: 12);
                throw TooMany(const Duration(seconds: 12));
              }
              begun.add(c.lines.single);
              return found(c);
            }, asking: asking(tester))
            .then((v) => songs = v),
      );
      expect(songs!.where((v) => v?.$2.verdict == ImageVerdict.found).length, 30);
      expect(begun, [for (var i = 1; i <= 30; i++) i]);
      expect(took.inSeconds, inInclusiveRange(12, 13));
    });

    testWidgets('that want a long rest leave what is left for later', (tester) async {
      final through = asking(tester);
      final told = <int, Duration?>{};
      var asked = 0;
      const long = Duration(minutes: 15);
      List<JudgedIn<String, Song>?>? songs;
      await timed(
        tester,
        judge
            .find<String, Song>(
              thirty,
              ['apple'],
              (_, c) async {
                asked++;
                if (c.lines.single > 5) throw TooMany(long);
                return found(c);
              },
              asking: through,
              onAnswer: (name, _, rest) => told[name.lines.single] = rest,
            )
            .then((v) => songs = v),
      );
      expect(
        [
          for (var i = 0; i < 30; i++)
            if (songs![i] != null) i + 1,
        ],
        [1, 2, 3, 4, 5],
      );
      expect(
        [
          for (final e in told.entries)
            if (e.value != null) e.key,
        ]..sort(),
        [for (var i = 6; i <= 30; i++) i],
      );
      expect(asked, lessThanOrEqualTo(8), reason: "it isn't asked again meanwhile");
      expect(through.rest('apple'), greaterThan(const Duration(minutes: 14)));
      expect(through.rest('nav'), Duration.zero);
    });
  });

  group('words picked over two lines', () {
    bool joined(List<OcrLine> lines, String from, String to) {
      final text = OcrText(lines).text;
      final tiles = WordTiles.words(text, characters: true);
      final a = tiles.lastWhere((t) => t.start < text.indexOf(from) + from.length && t.end > text.indexOf(from));
      final b = tiles.firstWhere((t) => t.start >= text.indexOf(to));
      return WordTiles.goesOn(lines, text, tiles, {a.index}, {b.index});
    }

    test('are one title only in running text', () {
      const post = [OcrLine('昨日ずっと聴いてた「また明日の駅', 40, 100, 1000, 140), OcrLine('で」がよかった', 40, 150, 400, 190)];
      expect(joined(post, 'また明日の駅', 'で」'), isTrue);
      const stacked = [OcrLine('踊る影法師', 40, 100, 400, 140), OcrLine('水野ハル', 40, 150, 300, 190)];
      final said = const OcrText(stacked).text;
      final whole = WordTiles.words(said, characters: true);
      Set<int> on(int line) => {
        for (final t in whole)
          if (t.line == line) t.index,
      };
      expect(WordTiles.goesOn(stacked, said, whole, on(0), on(1)), isFalse);
    });
  });
}

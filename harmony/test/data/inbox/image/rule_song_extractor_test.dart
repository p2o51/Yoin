// The song names read out of a screenshot's text (YOI-97): Android's
// app RuleSongExtractorTest and :shared RuleSongExtractorByTest / ImageSongJudgeTest,
// replayed on the Dart port with the same fixtures and the same expected output.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_song_judge.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/song_candidates.dart';

OcrText lines(List<String> text) =>
    OcrText([for (var i = 0; i < text.length; i++) OcrLine(text[i], 40, 100 + i * 60, 1000, 140 + i * 60)]);

List<(String, String?)> extract(OcrText text) => [
  for (final c in RuleSongExtractor.instance.extract(text)) (c.title, c.artist),
];

List<(String, String?)> read(List<String> text) => extract(lines(text));

void main() {
  group('RuleSongExtractorTest (app)', () {
    test('should_readArtistAndTitle_when_chinesePostNamesThemWithDe', () {
      final found = read([
        '晚风吹过的耳机',
        '下班路上随机到米津玄師的《さよーならまたいつか！》，前奏一出来直接愣在地铁口。',
        '评论区说 YOASOBI 的《アイドル》也要补，今晚就循环这两首。',
        '转发 128',
        '赞 2.1万',
      ]);
      expect(found, contains(('さよーならまたいつか！', '米津玄師')), reason: '$found');
      expect(found, contains(('アイドル', 'YOASOBI')), reason: '$found');
    });

    test('should_readArtistAndTitle_when_japaneseUsesNoParticleOrKatakanaArtist', () {
      final found = read(['YOASOBIの「夜に駆ける」を聴いてる', '今日はずっとヨルシカ「ただ君に晴れ」']);
      expect(found, contains(('夜に駆ける', 'YOASOBI')), reason: '$found');
      expect(found, contains(('ただ君に晴れ', 'ヨルシカ')), reason: '$found');
    });

    test('should_readLabelledLines_when_songPageSaysTitleAndSinger', () {
      final found = RuleSongExtractor.instance.extract(lines(['歌名：晴天', '歌手：周杰伦', '12:03']));
      expect(found.first.title, '晴天');
      expect(found.first.artist, '周杰伦');
      expect(found.first.rule, CandidateRule.labeled);
      expect(found.first.lines, [0, 1]);
    });

    test('should_readTitleOverArtist_when_playerShowsThemByLetterSize', () {
      const text = OcrText([
        OcrLine('夜に駆ける', 80, 900, 600, 960),
        OcrLine('YOASOBI', 80, 975, 320, 1011),
        OcrLine('下一首', 80, 1200, 200, 1230),
        OcrLine('播放列表', 300, 1200, 480, 1230),
      ]);
      final found = RuleSongExtractor.instance.extract(text);
      expect((found.first.title, found.first.artist), ('夜に駆ける', 'YOASOBI'));
      expect(found.first.rule, CandidateRule.layout);
    });

    test('should_readHangulTitleOverArtist_when_aKoreanPlayerShowsThemByLetterSize', () {
      // A Melon-style now-playing card: the Hangul title large, the group a little smaller below, then buttons.
      const text = OcrText([
        OcrLine('빌려온 고양이', 80, 900, 640, 960),
        OcrLine('ILLIT (아일릿)', 80, 975, 420, 1011),
        OcrLine('좋아요 1.2만', 80, 1200, 300, 1230),
        OcrLine('가사', 400, 1200, 470, 1230),
        OcrLine('다음 곡', 560, 1200, 680, 1230),
      ]);
      final found = RuleSongExtractor.instance.extract(text);
      final top = found.first;
      expect(top.title, '빌려온 고양이');
      expect(top.artist, 'ILLIT (아일릿)');
      expect(top.rule, CandidateRule.layout);
      expect(found.where((c) => c.title == '좋아요 1.2만' || c.title == '가사' || c.title == '다음 곡'), isEmpty);
    });

    test('should_readArtistAndTitle_when_koreanPostUsesUiAndSingleQuotes', () {
      final found = read(['출근길에 아이유의 ‘밤편지’ 듣는 중', '요즘 ILLIT ‘Magnetic’ 무한 반복', '곡명: 봄날', '가수: 방탄소년단', '댓글 128']);
      expect(found, contains(('밤편지', '아이유')), reason: '$found');
      expect(found, contains(('Magnetic', 'ILLIT')), reason: '$found');
      expect(found, contains(('봄날', '방탄소년단')), reason: '$found');
      expect(found.where((f) => f.$1 == '댓글 128'), isEmpty);
      // One bracketed Hangul syllable is a whole title, as 《糸》 is.
      expect(read(['오늘의 노래 ‘봄’']).any((f) => f.$1 == '봄'), isTrue);
    });

    test('should_tryBothWays_when_lineIsArtistDashTitle', () {
      final found = RuleSongExtractor.instance.extract(lines(['晴天 - 周杰伦'])).single;
      expect(found.title, '晴天');
      expect(found.artist, '周杰伦');
      expect(found.swappable, isTrue);
    });

    test('should_keepSingleCharacterTitle_when_itIsInBrackets', () {
      expect(read(['中島みゆき的《糸》真的好听']).any((f) => f.$1 == '糸'), isTrue);
    });

    test('should_skipPostLabels_when_bracketsHoldTags', () {
      final found = read(['【4K 现场】藤井風《死ぬのがいいわ》']);
      expect(found.any((f) => f.$1 == '死ぬのがいいわ'), isTrue, reason: '$found');
      expect(found.any((f) => f.$1.contains('现场')), isFalse, reason: '$found');
    });

    test('should_findNothing_when_textIsOnlyCountsTimesAndButtons', () {
      expect(read(['21:06', '赞 2.1万', '转发 128', '评论', 'いいね', '12-14']), isEmpty);
    });

    test('should_readTitleAcrossLines_when_bracketBreaksOverTwo', () {
      final found = read(['米津玄師的《さよーならまた', 'いつか！》，前奏一出来']);
      expect(found, contains(('さよーならまたいつか！', '米津玄師')), reason: '$found');
    });

    test('should_sendAtMostThirty_when_textNamesMany', () {
      const numbers = '一二三四五六七八九十';
      final many = lines([
        for (var i = 0; i < 4; i++)
          for (var j = 0; j < 9; j++) '《第${numbers[i]}集${numbers[j]}首歌》',
      ]);
      expect(RuleSongExtractor.instance.extract(many).length, CombinedExtractor.maxCandidates);
      expect(CombinedExtractor.maxCandidates, 30);
    });

    test('should_tellNoiseFromNames_when_judgingWords', () {
      for (final w in ['赞 2.1万', '3.2w', '21:06', '评论', '1,024 likes', 'https://t.cn/x', '转发']) {
        expect(ImageNoise.isNoise(w), isTrue, reason: w);
      }
      for (final w in ['夜に駆ける', '米津玄師', 'Lemon', '晴天']) {
        expect(ImageNoise.isNoise(w), isFalse, reason: w);
      }
    });

    test('should_judgeFoundReviewNotFound_when_titleAndArtistAgreeOrNot', () {
      const judge = ImageSongJudge();
      // Title and the artist the text names: found.
      expect(judge.verdict('Lemon', '米津玄師', '', 'Lemon', '米津玄師'), ImageVerdict.found);
      // The text gives no artist, but the picture names the singer elsewhere: found.
      expect(judge.verdict('Lemon', null, '米津玄師\n《Lemon》', 'Lemon', '米津玄師'), ImageVerdict.found);
      // Same title, nothing says who: likely, to be checked (a same-title cover is common).
      expect(judge.verdict('Lemon', null, '今天听了《Lemon》', 'Lemon', '米津玄師'), ImageVerdict.review);
      // Another song: not found.
      expect(judge.verdict('晴天', '周杰伦', '', 'Lemon', '米津玄師'), ImageVerdict.notFound);
    });
  });

  group('RuleSongExtractorByTest (:shared)', () {
    test('should_takeTheTitleFromInsideTheQuotes_when_theyAreInTheMiddleOfALine', () {
      final found = read(['Also try “Winter” by Iris Kade.']);
      expect(found.first, ('Winter', 'Iris Kade'), reason: '$found');
      expect(found.where((f) => f.$1.contains('Also') || f.$2 == 'try'), isEmpty, reason: '$found');
    });

    test('should_dropTheSentencesLastMark_when_theArtistEndsALine', () {
      final found = read([
        'mika: On repeat all week:',
        '“Distant Echo” by Brightwater Collective.',
        'Also try "Winter" by Iris Kade!',
        'and 《晴天》 by 周杰伦。',
        'or 「アイドル」 by YOASOBI,',
      ]);
      expect(found, contains(('Distant Echo', 'Brightwater Collective')), reason: '$found');
      expect(found, contains(('Winter', 'Iris Kade')), reason: '$found');
      expect(found, contains(('晴天', '周杰伦')), reason: '$found');
      expect(found, contains(('アイドル', 'YOASOBI')), reason: '$found');
    });

    test('should_keepInitials_and_plainByLines', () {
      expect(read(['“Paper Planes” by M.I.A.']).first, ('Paper Planes', 'M.I.A.'));
      expect(read(['Paper Planes by M.I.A']).first, ('Paper Planes', 'M.I.A'));
      expect(read(['Night Ferry by Kiri Ono.']).first, ('Night Ferry', 'Kiri Ono'));
    });
  });

  group('ImageSongJudgeTest (:shared)', () {
    const judge = ImageSongJudge();

    OcrText judgeLines(List<String> text) =>
        OcrText([for (var i = 0; i < text.length; i++) OcrLine(text[i], 0, i * 40, 300, i * 40 + 30)]);

    test('should_readTheSameNames_as_Android', () {
      final read = RuleSongExtractor.instance.extract(judgeLines(['下班路上随机到米津玄師的《さよーならまたいつか！》', '赞 2.1万']));
      expect(read.first.title, 'さよーならまたいつか！');
      expect(read.first.artist, '米津玄師');
      expect(read.first.rule, CandidateRule.possessive);
      expect(ImageNoise.isNoise('赞 2.1万'), isTrue);
      expect(ImageNoise.isSingleSyllable('糸'), isTrue);
    });

    test('should_tryTheOtherOrder_when_aDashLineIsSwappable', () async {
      const song = ('Night Ferry', 'Kiri Ono');
      final searched = <String>[];
      final judged = await judge.judge<(String, String)>(
        candidate: const SongCandidate('Kiri Ono', 'Night Ferry', CandidateRule.dash, swappable: true),
        readText: 'Kiri Ono - Night Ferry',
        search: (q) async {
          searched.add(q);
          return q == 'Night Ferry Kiri Ono' ? [song] : <(String, String)>[];
        },
        titleOf: (s) => s.$1,
        artistOf: (s) => s.$2,
      );
      expect(judged.verdict, ImageVerdict.found);
      expect(judged.title, 'Night Ferry');
      expect(searched, ['Kiri Ono Night Ferry', 'Kiri Ono', 'Night Ferry Kiri Ono']);
    });

    test('should_keepTheBestAnswer_acrossAccounts', () async {
      const candidate = SongCandidate('Lemon', null, CandidateRule.bracketed);
      final answers = <String, JudgedSong<(String, String)>>{
        'a': const JudgedSong(ImageVerdict.notFound, null, 'Lemon', null),
        'b': const JudgedSong(ImageVerdict.review, ('Lemon', 'Someone'), 'Lemon', null),
        'c': const JudgedSong(ImageVerdict.found, ('Lemon', '米津玄師'), 'Lemon', null),
      };
      final best = await judge.find<String, (String, String)>([candidate], ['a', 'x', 'b', 'c'], (account, _) async {
        if (account == 'x') throw StateError('offline');
        return answers[account];
      });
      expect(best!.single!.$1, 'c');
      // No account answered: left for later.
      expect(await judge.find<String, (String, String)>([candidate], ['x'], (_, _) async => null), isNull);
    });
  });
}

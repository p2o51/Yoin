// The readings of one picture made one, and 选词's tiles (YOI-97): Android's
// app OcrMergeTest and WordTilesTest on the Dart port. Android's tiles come
// from ICU's dictionary; here from the script-run breaker (NLP Kit on the
// device), so the WordTilesTest cases keep their assertions, which hold for any
// breaker that cuts a line into its own pieces.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/word_tiles.dart';

void main() {
  group('OcrMergeTest', () {
    test('should_keepKanaReading_when_bothModelsReadTheSameLine', () {
      final zh = [const OcrLine('米津玄師的《さよ一なら》', 40, 100, 900, 140)];
      final ja = [const OcrLine('米津玄師的《さよーなら》', 42, 101, 898, 141)];
      // Both have kana: the Chinese model's (it reads 的 and Chinese better)...
      expect(OcrMerge.merge(zh, ja).map((l) => l.text), ['米津玄師的《さよ一なら》']);
      // ...but one that lost its kana loses to the Japanese reading.
      final lost = OcrMerge.merge(
        [const OcrLine('夜仁駆什為', 40, 100, 400, 140)],
        [const OcrLine('夜に駆ける', 40, 100, 400, 140)],
      );
      expect(lost.map((l) => l.text), ['夜に駆ける']);
    });

    test('should_keepHangulReading_when_onlyTheKoreanModelReadItAsHangul', () {
      final zh = [
        const OcrLine('Bl2iP 卫OFO|', 40, 100, 600, 160, confidence: 0.4),
        const OcrLine('ILLIT', 40, 180, 300, 210),
      ];
      final ja = [const OcrLine('ビレオン コヤンイ', 40, 100, 600, 160, confidence: 0.35)];
      final ko = [
        const OcrLine('빌려온 고양이', 40, 100, 600, 160, confidence: 0.9),
        const OcrLine('ILLIT', 40, 180, 300, 210),
        const OcrLine('아일릿', 320, 180, 450, 210, confidence: 0.95),
      ];
      expect(OcrMerge.merge(zh, const [], ko).map((l) => l.text), ['빌려온 고양이', 'ILLIT', '아일릿']);
      expect(OcrMerge.merge(zh, ja, ko).map((l) => l.text), ['빌려온 고양이', 'ILLIT', '아일릿']);
    });

    test('should_keepKanaReading_when_theKoreanModelIsLessSure', () {
      final ja = [const OcrLine('夜に駆ける', 40, 100, 600, 160, confidence: 0.9)];
      final ko = [const OcrLine('야니가케루', 40, 100, 600, 160, confidence: 0.5)];
      expect(OcrMerge.merge(const [], ja, ko).map((l) => l.text), ['夜に駆ける']);
    });

    test('should_keepChineseReading_when_theKoreanModelMisreadsItLessSurely', () {
      final zh = [const OcrLine('冬天循环的歌', 40, 100, 600, 160, confidence: 0.92)];
      final ko = [const OcrLine('동천순환', 40, 100, 600, 160, confidence: 0.3)];
      expect(OcrMerge.merge(zh, const [], ko).map((l) => l.text), ['冬天循环的歌']);
    });

    test('should_keepLinesOnlyOneModelSaw_when_merging', () {
      final zh = [const OcrLine('微博正文', 300, 40, 600, 80)];
      final ja = [const OcrLine('いいね', 40, 900, 200, 940)];
      expect(OcrMerge.merge(zh, ja).map((l) => l.text), ['微博正文', 'いいね']);
    });

    test('should_readTopToBottomThenLeftToRight_when_linesShareARow', () {
      final lines = [
        const OcrLine('赞 2.1万', 700, 500, 900, 540),
        const OcrLine('转发 128', 40, 502, 240, 538),
        const OcrLine('标题', 40, 100, 300, 160),
      ];
      expect(OcrMerge.readingOrder(lines).map((l) => l.text), ['标题', '转发 128', '赞 2.1万']);
    });

    test('should_roundTrip_when_linesStoredAsJson', () {
      final lines = [const OcrLine('夜に駆ける', 1, 2, 3, 4)];
      expect(OcrText.decode(OcrText.encode(lines)), lines);
      expect(OcrText.decode('not json'), isEmpty);
    });
  });

  group('WordTilesTest', () {
    test('should_splitChineseIntoWords_when_lineIsChinese', () {
      final words = WordTiles.words('今晚就循环周杰伦的晴天').map((t) => t.text).toList();
      expect(words.length, greaterThanOrEqualTo(4), reason: '$words');
      // Every tile is a piece of the line, in order, with nothing lost but marks.
      expect(words.join(), '今晚就循环周杰伦的晴天');
      expect(words.any((w) => w.length >= 2), isTrue, reason: '$words');
    });

    test('should_splitJapaneseByItsOwnRules_when_lineHasKana', () {
      expect(WordTiles.languageOf('夜に駆ける'), WordTiles.japanese);
      expect(WordTiles.languageOf('晴天'), WordTiles.chinese);
      final tiles = WordTiles.words('YOASOBIの夜に駆ける');
      expect(tiles.any((t) => t.text == 'YOASOBI'), isTrue, reason: '$tiles');
      expect(tiles.map((t) => t.text).join(), 'YOASOBIの夜に駆ける');
      // Okurigana stays with its word.
      expect(tiles.any((t) => t.text == '駆ける'), isTrue, reason: '$tiles');
    });

    test('should_leaveOutMarksAndNoise_when_lineHasCountsAndPunctuation', () {
      final tiles = WordTiles.words('《晴天》，好听！\n赞 2.1万\n21:06');
      final words = tiles.map((t) => t.text).toList();
      expect(words.any((w) => !w.codeUnits.any(isLetterOrDigitUnit)), isFalse, reason: '$words');
      expect(words.contains('2.1') || words.contains('21:06'), isFalse, reason: '$words');
      expect(words.any((w) => w.contains('晴天')), isTrue, reason: '$words');
      expect(tiles.every((t) => t.line == 0 || t.line == 1 || t.line == 2), isTrue);
    });

    test('should_giveEachCharacter_when_oneByOne', () {
      final tiles = WordTiles.words('米津玄師 Lemon', characters: true);
      expect(tiles.map((t) => t.text), ['米', '津', '玄', '師', 'Lemon']);
      expect(tiles.map((t) => t.index), [0, 1, 2, 3, 4]);
    });

    test('should_joinNeighboursAsWritten_when_tilesPicked', () {
      const text = '米津玄師 Lemon\nさよーなら\nまたいつか';
      final tiles = WordTiles.words(text, characters: true);
      expect(WordTiles.join(text, tiles, WordTiles.range(0, 3)), '米津玄師');
      expect(WordTiles.join(text, tiles, WordTiles.range(0, 4)), '米津玄師 Lemon');
      final last = tiles.last.index;
      final sayonara = tiles.firstWhere((t) => t.text == 'さ').index;
      expect(WordTiles.join(text, tiles, WordTiles.range(sayonara, last)), 'さよーならまたいつか');
      expect(WordTiles.join(text, tiles, {0, 4}), '米 Lemon');
    });

    test('should_coverEitherDirection_when_rangeDragged', () {
      expect(WordTiles.range(4, 2), {2, 3, 4});
      expect(WordTiles.range(3, 3), {3});
    });

    test('should_tileWords_with_aGivenBreaker (ImageSongJudgeTest)', () {
      // NLP Kit's words for the line, as the device gives them.
      const nlp = PiecesBreaker({
        '今晚就循环周杰伦的晴天': ['今晚', '就', '循环', '周杰伦', '的', '晴天'],
      });
      final tiles = WordTiles.words('今晚就循环周杰伦的晴天\n赞 2.1万', breaker: nlp);
      expect(tiles.where((t) => t.line == 0).map((t) => t.text).join(), '今晚就循环周杰伦的晴天');
      expect(tiles.map((t) => t.text), containsAll(['周杰伦', '晴天']));
      expect(tiles.length, greaterThanOrEqualTo(4));
      final oneByOne = WordTiles.words('YOASOBIの夜', characters: true);
      expect(oneByOne.map((t) => t.text), ['YOASOBI', 'の', '夜']);
      expect(WordTiles.join('周杰伦晴天', WordTiles.words('周杰伦晴天', characters: true), {0, 1, 2, 3, 4}), '周杰伦晴天');
    });
  });
}

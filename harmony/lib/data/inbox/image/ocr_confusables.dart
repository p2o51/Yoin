/// Characters a text reader takes for one another (潘多拉 read as 藩多粒, 未来
/// as 末来, 乐正绫 as 乐正续). [fold] writes each group as one, so a misread
/// title still comes near its song; only ever for a song to check, never one
/// found for sure. The Dart port of :shared's OcrConfusables.kt.
library;

abstract final class OcrConfusables {
  static const _groups = [
    '未末', '己已巳', '土士', '人入八', '天夭', '日曰', '戊戍戌', '拨拔', '候侯', '薄簿', '汩汨', '折析', '免兔', //
    '刺剌', '晴睛', '杨扬', '绫续', '硬便', '潘藩', '拉粒', '大太犬', '千干于', '体休', '间问', '见贝', //
    '仑仓', '仿访', '徒徙', '森淼', '母毋', '玉王', '辨辩', '壁璧', '崇祟', //
  ];

  static final _canonical = <String, String>{
    for (final group in _groups.reversed)
      for (final c in group.split('')) c: group[0],
  };

  /// [text] with each confusable character written as its group's first, the
  /// more common one (末来 → 未来): the title as it was likely written.
  static String fold(String text) => text.split('').map((c) => _canonical[c] ?? c).join();
}

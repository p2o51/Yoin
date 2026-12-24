import 'package:flutter/widgets.dart';

/// Sing's words (Android strings_nowplaying.xml and the Mac's strings_sing.xml; the key in the comment).
class SingStrings {
  const SingStrings._(this._zh);

  static SingStrings of(BuildContext context) =>
      SingStrings._(Localizations.maybeLocaleOf(context)?.languageCode == 'zh');

  final bool _zh;

  String get sing => _zh ? '唱歌' : 'Sing'; // np_sing
  String get exit => _zh ? '退出唱歌' : 'Exit Sing'; // np_cd_exit_sing
  String get vocalVolume => _zh ? '人声音量' : 'Vocal volume'; // np_cd_sing_vocal_volume
  String get preparing => _zh ? '正在准备唱歌…' : 'Preparing Sing…'; // sing_preparing (Mac)
  String get noSource =>
      _zh ? '当前无法读取这首歌，暂不能唱歌。' : "This song can't be read for Sing right now."; // sing_unavailable_no_source (Mac)
  String get failed => _zh ? '无法为这首歌准备唱歌。' : "Couldn't prepare Sing for this song."; // sing_failed_generic (Mac)
}

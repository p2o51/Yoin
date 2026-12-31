// Song names out of a picture's text by a model (the AI service in Settings),
// else the rules (YOI-97): Android's ImageNameReaderTest on the Dart port.
// HarmonyOS has no on-device model, but the reader keeps Android's order, so
// the device-model cases still run with a fake one.
import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/song_candidates.dart';
import 'package:yoin/data/inbox/image/song_name_models.dart';

const weibo = OcrText([
  OcrLine('晚风吹过的耳机', 40, 100, 600, 140),
  OcrLine('下班路上随机到米津玄師的《さよーならまたいつか！》，前奏一出来直接愣在地铁口。', 40, 160, 1000, 200),
  OcrLine('转发 128', 40, 600, 200, 640),
]);

class FakeModel implements SongNameModel {
  FakeModel(this._answer);

  final Future<List<AiSongName>?> Function() _answer;
  String? asked;
  int calls = 0;

  @override
  Future<List<AiSongName>?> names(String text) {
    calls++;
    asked = text;
    return _answer();
  }
}

void main() {
  test('should_readSongs_when_answerIsJsonFencedOrBare', () {
    const fenced = '```json\n{"songs":[{"title":"さよーならまたいつか！","artist":"米津玄師","album":""}]}\n```';
    expect(SongNamePrompt.parse(fenced), [const AiSongName('さよーならまたいつか！', '米津玄師', null)]);
    const bare = 'Here: [{"title":"밤편지","artist":"아이유","album":"Palette"}]';
    expect(SongNamePrompt.parse(bare), [const AiSongName('밤편지', '아이유', 'Palette')]);
    expect(SongNamePrompt.parse('{"songs":[]}'), isEmpty);
  });

  test('should_giveNoAnswer_when_answerIsNotTheShapeAsked', () {
    expect(SongNamePrompt.parse("I couldn't find any songs."), isNull);
    expect(SongNamePrompt.parse('{"tracks":[{"title":"x"}]}'), isNull);
    expect(SongNamePrompt.parse('{"songs": [ {"title": '), isNull);
  });

  test('should_dropNoiseBlanksAndRepeats_when_tidying', () {
    final names = SongNamePrompt.parse('''{"songs":[
        {"title":"  ","artist":"A"},
        {"title":"转发 128","artist":null},
        {"title":"アイドル","artist":"YOASOBI"},
        {"title":"アイドル","artist":"yoasobi"},
        {"title":"糸","artist":"null"},
        {"title":"First Love","artist":"宇多田ヒカル"},
        {"title":"踊り子","artist":"Vaundy"},
        {"title":"満ちてゆく","artist":"藤井風"},
        {"title":"カタオモイ","artist":"Aimer"}
    ]}''')!;
    expect(names.map((n) => n.title), ['アイドル', '糸', 'First Love', '踊り子', '満ちてゆく', 'カタオモイ']);
    expect(names[1].artist, isNull, reason: '"null" is no artist');
  });

  test('should_askTheDeviceModelFirst_when_thisDeviceHasIt', () async {
    final nano = FakeModel(() async => [const AiSongName('さよーならまたいつか！', '米津玄師', null)]);
    final cloud = FakeModel(() async => throw StateError('the cloud must not be asked'));
    final read = await ImageNameReader(device: () async => nano, cloud: () async => cloud).read(weibo);
    expect(read.by, NamesBy.device);
    expect(cloud.calls, 0);
    expect(nano.asked, SongNamePrompt.layout(weibo));
    final top = read.candidates.first;
    expect((top.title, top.artist), ('さよーならまたいつか！', '米津玄師'));
    expect(top.rule, CandidateRule.model);
    expect(top.lines, [1], reason: "the line it was read from, for the picture's marks");
  });

  test('should_takeTheModelsNamesAlone_when_itAnswers', () async {
    final nano = FakeModel(() async => [const AiSongName('さよーならまたいつか！', null, 'Lost Corner')]);
    final read = await ImageNameReader(device: () async => nano, cloud: () async => null).read(weibo);
    expect(read.candidates.map((c) => c.title), ['さよーならまたいつか！']);
    expect(read.candidates.single.album, 'Lost Corner');
    // A name that isn't in the picture was made up; a model that names none is believed.
    final made = FakeModel(() async => [const AiSongName('アイドル', 'YOASOBI', null)]);
    expect((await ImageNameReader(device: () async => made, cloud: () async => null).read(weibo)).candidates, isEmpty);
    final none = FakeModel(() async => const []);
    final said = await ImageNameReader(device: () async => none, cloud: () async => null).read(weibo);
    expect((said.by, said.candidates.length), (NamesBy.device, 0));
  });

  test('should_keepTheTextOnTheDevice_when_theDeviceModelFails', () async {
    final nano = FakeModel(() async => null);
    final cloud = FakeModel(() async => [const AiSongName('x', null, null)]);
    final read = await ImageNameReader(device: () async => nano, cloud: () async => cloud).read(weibo);
    expect(read.by, NamesBy.rules);
    expect(cloud.calls, 0);
    expect(
      read.candidates.any((c) => c.title == 'さよーならまたいつか！' && c.rule == CandidateRule.possessive),
      isTrue,
    );
  });

  test('should_askTheCloudService_when_thereIsNoDeviceModel', () async {
    final cloud = FakeModel(() async => [const AiSongName('さよーならまたいつか！', '米津玄師', null)]);
    final read = await ImageNameReader(device: () async => null, cloud: () async => cloud).read(weibo);
    expect(read.by, NamesBy.cloud);
    expect(cloud.calls, 1);
  });

  test('should_useTheRules_when_noModelIsThere', () async {
    final read = await ImageNameReader.rulesOnly().read(weibo);
    expect(read.by, NamesBy.rules);
    expect((read.candidates.first.title, read.candidates.first.artist), ('さよーならまたいつか！', '米津玄師'));
  });

  test('should_fallBackToTheRules_when_aModelTakesTooLongOrThrows', () async {
    final slow = FakeModel(() => Completer<List<AiSongName>?>().future);
    final late = await ImageNameReader(
      device: () async => slow,
      cloud: () async => null,
      deviceTimeout: const Duration(milliseconds: 50),
    ).read(weibo);
    expect(late.by, NamesBy.rules);
    expect(late.candidates, isNotEmpty);

    final broken = CloudSongNameModel((_) async => throw StateError('HTTP 500'));
    final failed = await ImageNameReader(device: () async => null, cloud: () async => broken).read(weibo);
    expect(failed.by, NamesBy.rules);

    final noDevice = await ImageNameReader(
      device: () async => throw StateError('no model'),
      cloud: () async => null,
    ).read(weibo);
    expect(noDevice.by, NamesBy.rules);
  });

  test('should_askNoModel_when_nothingWasRead', () async {
    final nano = FakeModel(() async => const []);
    final read = await ImageNameReader(device: () async => nano, cloud: () async => null).read(const OcrText([]));
    expect(read.by, NamesBy.rules);
    expect(nano.calls, 0);
  });

  test('should_sendThePromptAndReadTheReply_when_askingTheCloudService', () async {
    String? sent;
    final cloud = CloudSongNameModel((prompt) async {
      sent = prompt;
      return '{"songs":[{"title":"밤편지","artist":"아이유","album":""}]}';
    });
    expect(await cloud.names('출근길에 아이유의 ‘밤편지’'), [const AiSongName('밤편지', '아이유', null)]);
    expect(sent, contains('출근길에 아이유의 ‘밤편지’'));
    expect(sent, contains('JSON'), reason: 'the text only, asked for JSON');
  });
}

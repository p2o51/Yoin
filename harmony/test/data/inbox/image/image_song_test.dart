import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_song.dart';
import 'package:yoin/data/model/model.dart';

/// What each account has for a song of a picture (Android's ImageMatchesTest and InboxImagesWorkTest on rows).
void main() {
  Track track(String id, String title, String artist) => Track(id: MediaId.subsonic(id), title: title, artist: artist);
  ImageMatch match(String id, {String provider = MediaId.providerSubsonic}) =>
      ImageMatch(ImageSong.found, provider: provider, mediaId: id, title: 'Night Ferry', artist: 'Kiri Ono');
  final song = ImageSong.fromWords('Night Ferry Kiri Ono');

  test('should_beTheBestAnswer_when_accountsDiffer', () {
    final asked = song.withAnswer('nav', ImageMatch.none);
    expect(asked.state, ImageSong.notFound);
    expect(asked.profileId, isNull);

    final both = asked.withAnswer('sp', match('s1', provider: MediaId.providerSpotify));
    expect(both.isFound, isTrue);
    expect(both.profileId, 'sp');
    expect(both.inAccount('nav').state, ImageSong.notFound);
    expect(both.inAccount('am').state, ImageSong.unlooked, reason: 'not asked');
    expect(both.inAccount('sp').mediaId, 's1');
  });

  test('should_stayTheOneItWas_when_anotherAccountHasItToo', () {
    final both = song.withAnswer('sp', match('s1')).withAnswer('nav', match('n1'));
    expect(both.profileId, 'sp');
    expect(both.inAccount('nav').mediaId, 'n1');
  });

  test('should_comeThroughStorage_andReadWhatWasStoredBefore', () {
    final both = ImageSong.fromWords(
      'Night Ferry Kiri Ono',
      wordsPerLine: const [2, 2],
      spans: const [ImageSpan(0, 0, 11), ImageSpan(1, 0, 8)],
    ).withAnswer('sp', match('s1')).withAnswer('nav', ImageMatch.none);
    expect(ImageSong.fromJson(jsonDecode(jsonEncode(both.toJson()))), both);
    final linked = ImageSong.linked('spotify:track:7k8L', 'https://open.spotify.com/track/7k8L9m0N1o2P3q4R5s6T7u');
    expect(ImageSong.fromJson(jsonDecode(jsonEncode(linked.toJson()))), linked);

    // As the app kept it until now: no accounts of its own, no words.
    final old =
        jsonDecode('''[{"key":"lemon","candidateTitle":"Lemon","candidateArtist":"米津玄師","state":"found",
      "lines":[0],"profileId":"nav","provider":"subsonic","mediaId":"l1","title":"Lemon","artist":"米津玄師","saved":true},
      {"key":"hand:subsonic:b1","candidateTitle":"Blue Rev","state":"found","profileId":"nav","provider":"subsonic","mediaId":"b1","fixed":true}]''')
            as List;
    final [lemon, byHand] = [for (final s in old) ImageSong.fromJson(s)!];
    expect(lemon.answers.keys, {'nav'});
    expect(lemon.inAccount('nav').saved, isTrue);
    expect(lemon.byHand, isFalse);
    expect(byHand.byHand, isTrue);
  });

  test('should_notBeInTheLibrary_when_theMatchBecomesAnotherSong', () {
    final kept = song.withAnswer('nav', match('n1').copyWith(saved: true)).withAnswer('sp', match('s1'));

    final other = kept.corrected('nav', track('n2', 'Night Ferry (Live)', 'Kiri Ono'));
    expect(other.inAccount('nav').saved, isFalse);
    expect(other.inAccount('nav').mediaId, 'n2');
    expect(other.inAccount('sp').state, ImageSong.unlooked, reason: 'asked again, for this song');

    // The same one said yes to: still there.
    expect(kept.corrected('nav', track('n1', 'Night Ferry', 'Kiri Ono')).inAccount('nav').saved, isTrue);
  });

  test('should_haveTheArtistInItsKey_when_wordsAreAdded', () {
    expect(ImageSong.fromWords('花火 aiko').key, isNot(ImageSong.fromWords('花火 三浦大知').key));
    expect(ImageSong.fromWords('Blue Rev').key, ImageSong.fromWords(' blue   rev ').key);
  });

  test('should_makeOneRow_onlyOfWhatIsOneSong', () {
    final here = ImageMatch.of(track('lemon', 'Lemon', '米津玄師'), ImageSong.found);
    ImageSong read(String title, String? artist, [Map<String, ImageMatch> answers = const {}]) => ImageSong(
      key: '$title|$artist',
      candidateTitle: title,
      candidateArtist: artist,
      state: ImageSong.notFound,
      lines: [title.length],
    ).withAnswers(answers);
    final found = read('Lemon', '米津玄師', {'nav': here});
    final likely = here.copyWith(state: ImageSong.review);
    expect(
      [
        read('LEMON!', null, {'nav': likely}),
        found,
      ].oneRowEach().map((s) => s.key),
      [found.key],
      reason: 'read without its artist',
    );
    expect(
      [
        found,
        read('Lemon', 'Ann Rivers', {'nav': likely}),
      ].oneRowEach(),
      hasLength(2),
      reason: 'by someone else',
    );
    expect(
      [
        found,
        read('Lemon Tree Harbour', null, {'nav': likely}),
      ].oneRowEach(),
      hasLength(2),
    );
    expect(
      [
        found,
        read('Lemon (Live)', '米津玄師', {'nav': here}),
      ].oneRowEach(),
      hasLength(2),
      reason: 'another version',
    );
    ImageMatch other(String id) => ImageMatch.of(track(id, 'Lemon', '米津玄師'), ImageSong.found);
    final two = read('Lemon ', null, {'nav': here, 'b': other('x')});
    expect([found.withAnswer('b', other('y')), two].oneRowEach(), hasLength(2), reason: 'two songs elsewhere');
    expect([read('A song', null), read('Another', null)].oneRowEach(), hasLength(2));
  });
}

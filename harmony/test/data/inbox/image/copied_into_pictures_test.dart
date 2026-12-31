import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/copied_text.dart';
import 'package:yoin/data/inbox/image/copied_into_pictures.dart';
import 'package:yoin/data/inbox/image/copied_things.dart';
import 'package:yoin/data/inbox/image/image_song.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/inbox/text_song_list.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/music_link_resolver.dart';

import '../../../support/inbox_fakes.dart';
import '../../../support/inbox_picture_bench.dart';

/// Every link names itself; a short one leads to an album.
class _Links implements MusicLinkLookup {
  bool online = true;

  @override
  Future<MusicLink?> resolve(MusicLink link) async =>
      online ? MusicLinkParser.parse('https://open.spotify.com/album/7g8H9i0JkL1a2B3c4D5e6F') : null;

  @override
  Future<MusicLinkMetadata?> metadata(MusicLink link) async => online
      ? MusicLinkMetadata(
          kind: link.kind,
          title: '${link.kind.wire} name',
          artist: 'Otto Vale',
          artworkUrl: 'https://covers.example/${link.id}.jpg',
        )
      : null;
}

/// What was copied in another app and came back to a picture (YOI-244;
/// Android's CopiedIntoPicturesTest): its songs on the list, its links beside them.
void main() {
  late _Links links;
  late PictureBench bench;

  setUp(() {
    links = _Links();
    bench = PictureBench(links: links);
    bench.sources['sp'] = InboxFakeSource(provider: MediaId.providerSpotify);
    bench.open();
  });
  tearDown(() => bench.close());

  void online(bool on) {
    links.online = on;
    bench.reach = on ? Reach.yes : Reach.no;
  }

  Future<CopiedArrival> bring(String id, String text) =>
      bench.images.copied.bring(id, CopiedTextReader.read(text), text);
  List<(String, String?)> names(String id) => [for (final s in bench.songs(id)) (s.calledTitle, s.calledArtist)];
  List<CopiedLink> linksOf(String id) => [for (final c in bench.repository.copiedOf(id)) ?c.link];

  ImageSong readAs(String title, String? artist, String found, String by, String id) => ImageSong(
    key: '$title|',
    candidateTitle: title,
    candidateArtist: artist,
    state: ImageSong.found,
    lines: const [2],
    profileId: 'nav',
    provider: MediaId.providerSubsonic,
    mediaId: id,
    title: found,
    artist: by,
  );
  ImageSong unknown(String title) => ImageSong(key: '$title|', candidateTitle: title, state: ImageSong.notFound);

  const list = '以下の通りです。\n1. 夜の庭 / 白瀬ナギ\n2. Citron / Otto Vale\n3. Glass Harbour / The Paper Lamps';
  const album = 'https://open.spotify.com/album/1a2B3c4D5e6F7g8H9i0JkL';
  const track = 'https://open.spotify.com/track/7k8L9m0N1o2P3q4R5s6T7u';

  test('should_putEverySongOnTheListInOrder_andTakeThemAllBack_when_aTextComesBack', () async {
    final id = await bench.withSongs([unknown('Slow Tram')]);
    online(false);

    final arrival = await bring(id, list);
    expect(names(id), [
      ('夜の庭', '白瀬ナギ'),
      ('Citron', 'Otto Vale'),
      ('Glass Harbour', 'The Paper Lamps'),
      ('Slow Tram', null),
    ]);
    expect(arrival.songs, hasLength(3));
    await bench.images.lookUp(id, arrival.songs, 'nav', justAdded: true);
    expect(bench.images.unanswered.value, hasLength(3), reason: 'no network: they stay, and are looked for later');
    expect(names(id), hasLength(4));
    expect(bench.repository.copiedOf(id).single.text?.text, list);

    await bench.images.copied.takeBack(arrival);
    expect(names(id), [('Slow Tram', null)]);
    expect(bench.repository.copiedOf(id), isEmpty);
  });

  test('should_beThereAfterARestart_andLookedForThen_when_itCameWithoutANetwork', () async {
    final id = await bench.withSongs(const []);
    online(false);
    await bring(id, '$list\n$album');
    await bench.repository.flush();

    final again = PictureBench(storage: bench.storage)..open();
    addTearDown(again.close);
    await again.repository.ready();
    expect([for (final s in again.songs(id)) s.calledTitle], ['夜の庭', 'Citron', 'Glass Harbour']);
    expect(again.repository.copiedOf(id).first.text, bench.repository.copiedOf(id).first.text);
    expect(again.repository.copiedOf(id).last.link?.host, 'open.spotify.com');
  });

  test('should_doubleNoSong_when_itIsOnTheListAlready', () async {
    final found = readAs('Citron', 'Otto Vale', 'Citron', 'Otto Vale', 'c');
    final id = await bench.withSongs([found]);
    final mine = await bench.images.add(id, ImageSong.fromWords('Glass Harbour The Paper Lamps'));

    final arrival = await bring(id, list);
    expect(names(id), hasLength(3), reason: "the one read is in its place in the text; the listener's own stays");
    expect(arrival.there, [mine.key]);
    expect(bench.songs(id).firstWhere((s) => s.calledTitle == 'Citron').mediaId, 'c');

    expect((await bring(id, list)).isNew, isFalse, reason: 'the same text again brings nothing');
    expect(bench.repository.copiedOf(id), hasLength(1));

    await bench.images.copied.takeBack(arrival);
    expect({for (final s in bench.songs(id)) s.key}, {mine.key, found.key});
  });

  test('should_takeInTheSongRead_when_theLookUpTellsTheyAreOne', () async {
    final misread = readAs('Glas Harbor', null, 'Glass Harbour', 'The Paper Lamps', 'g');
    final id = await bench.withSongs([misread, unknown('Something Else')]);
    bench.has([song('g', 'Glass Harbour (Live)', 'The Paper Lamps')]);
    final arrival = await bring(id, '1. Citron / Otto Vale\n2. Glass Harbour (Live) / The Paper Lamps');
    await bench.images.lookUp(id, [arrival.songs[1]], 'nav', justAdded: true);

    final songs = bench.songs(id);
    expect([for (final s in songs) s.calledTitle], ['Citron', 'Glass Harbour (Live)', 'Something Else']);
    expect(songs[1].mediaId, 'g');
    expect(
      [for (final p in songs[1].also) p.lines],
      [
        [2],
      ],
      reason: 'it is named where the misread one was',
    );

    await bench.images.copied.takeBack(arrival);
    expect({for (final s in bench.songs(id)) s.candidateTitle}, {'Glas Harbor', 'Something Else'});
  });

  test('should_beOneSong_when_theOneReadWasFoundAsAnotherRelease', () async {
    // Read with a letter wrong in the artist, found as a remaster; the text would find the first release.
    final remaster = readAs('Citron', '0tt0 Va1e', 'Citron (Remastered 2014)', 'Otto Vale', 'r');
    // Known by a name in other letters: only the look-up tells.
    final abroad = readAs('Glass Harb0ur', null, 'Glass Harbour (Remastered 2019)', 'ザ・ペーパーランプス', 'm');
    // Another recording, and one by somebody else: songs of their own.
    final live = readAs('Citron (Live)', 'Otto Vale', 'Citron (Live)', 'Otto Vale', 'l');
    final other = readAs('Citron cover', null, 'Citron', 'Mara Lind', 'o');
    final id = await bench.withSongs([remaster, abroad, live, other]);
    bench.has([song('g', 'Glass Harbour', 'ザ・ペーパーランプス')]);

    final arrival = await bring(id, '1. Glass Harbour / ザ・ペーパーランプス\n2. Citron / Otto Vale');
    await bench.images.lookUp(id, [arrival.songs[0]], 'nav', justAdded: true);
    final songs = bench.songs(id);
    expect(
      [for (final s in songs) s.calledTitle],
      ['Glass Harbour', 'Citron', 'Citron (Live) Otto Vale', 'Citron cover'],
    );
    expect(songs[1].mediaId, 'r', reason: 'what was found is known still');

    await bench.images.copied.takeBack(arrival);
    expect({for (final s in bench.songs(id)) s.mediaId}, {'r', 'm', 'l', 'o'});
  });

  test('should_beOneSong_when_onlyTheLookUpTellsTheArtistsAreOne', () async {
    final id = await bench.withSongs([
      readAs('Glass Harb0ur', null, 'Glass Harbour (Remastered 2019)', 'Paper Lamps', 'm'),
    ]);
    bench.has([song('g', 'Glass Harbour', 'Paper Lamps')]);
    final arrival = await bring(id, '1. Glass Harbour / Paper Lamps Trio\n2. Citron / Otto Vale');
    expect(names(id), hasLength(3), reason: 'not sure yet');
    await bench.images.lookUp(id, [arrival.songs[0]], 'nav', justAdded: true);
    expect([for (final n in names(id)) n.$1], ['Glass Harbour', 'Citron']);
    expect(bench.songs(id).first.mediaId, 'g');
  });

  test('should_lookOnlyForWhatIsNew_when_theTextIsSplitAgain', () async {
    final id = await bench.withSongs(const []);
    final arrival = await bring(id, list);
    bench.has([song('n', '夜の庭', '白瀬ナギ')]);
    await bench.images.lookUp(id, [arrival.songs[0]], 'nav', justAdded: true);
    final row = bench.repository.copiedOf(id).single;

    // The second turned round, the third left out.
    final now = row.text!.swappedAt(2).toggled(3);
    expect(await bench.images.copied.split(row.id, now), hasLength(1));
    expect(names(id), [('夜の庭', '白瀬ナギ'), ('Otto Vale', 'Citron')]);
    expect(bench.songs(id).first.mediaId, 'n');
    expect(bench.repository.copiedOf(id).single.text, now);

    // The text's own order, whenever a line came on.
    await bench.images.copied.split(row.id, now.by(TextSongRule.auto));
    expect([for (final n in names(id)) n.$1], ['夜の庭', 'Citron', 'Glass Harbour']);
  });

  test('should_leaveTheTextAsTheListenerLeftIt_when_itIsCopiedAgain', () async {
    final id = await bench.withSongs(const []);
    final arrival = await bring(id, list);
    final before = bench.repository.copied(arrival.id!)!.text!;
    final left = before.lines.indexWhere((l) => l.title == 'Citron');
    final turned = before.lines.indexWhere((l) => l.title == 'Glass Harbour');
    await bench.images.copied.split(arrival.id!, before.toggled(left).swappedAt(turned));
    final songs = names(id);
    final kept = bench.repository.copied(arrival.id!)!.text;
    expect(songs, [('夜の庭', '白瀬ナギ'), ('The Paper Lamps', 'Glass Harbour')]);

    final again = await bring(id, '${list.replaceAll('\n', ' \r\n')}\n');
    expect(again.isNew, isFalse);
    expect(again.there, [arrival.id], reason: 'the text itself is what is there');
    expect(names(id), songs);
    expect(bench.repository.copied(arrival.id!)!.text, kept);

    expect((await bring(id, '$list\n4. Slow Tram / June Alder')).isNew, isTrue, reason: 'one line more: another text');
    expect(bench.repository.copiedOf(id), hasLength(2));

    await bench.images.copied.removeText(arrival.id!);
    expect((await bring(id, list)).isNew, isTrue, reason: 'taken off, it comes as new');
  });

  test('should_bringTheTextBackAsItWas_when_itsRemovalIsUndone', () async {
    final id = await bench.withSongs(const []);
    final arrival = await bring(id, list);
    final back = await bench.images.copied.removeText(arrival.id!);
    expect(names(id), isEmpty);
    expect(bench.repository.copiedOf(id), isEmpty);
    expect(await back!(), hasLength(3), reason: 'looked for again');
    expect([for (final n in names(id)) n.$1], ['夜の庭', 'Citron', 'Glass Harbour']);
    expect(bench.repository.copiedOf(id).single.id, arrival.id);
  });

  test('should_keepTheAlbumBesideTheSongs_andReadItsName_when_theNetworkIsBack', () async {
    final id = await bench.withSongs(const []);
    online(false);
    final arrival = await bring(id, 'Listen to this! $album');
    await bench.images.copied.read(id);
    expect(names(id), isEmpty);
    expect([for (final l in linksOf(id)) (l.host, l.title)], [('open.spotify.com', null)]);

    online(true);
    await bench.images.askAgain();
    await bench.images.copied.read(id);
    expect(linksOf(id).single.title, 'Album name');
    expect(linksOf(id).single.music?.kind, MusicLinkKind.album);
    expect((await bring(id, album)).isNew, isFalse, reason: 'once');

    await bench.images.copied.takeBack(arrival);
    expect(linksOf(id), isEmpty);
  });

  test('should_followAShortLink_when_itIsRead', () async {
    final id = await bench.withSongs(const []);
    await bring(id, 'https://spotify.link/AbCdEfGh');
    await bench.images.copied.read(id);
    expect(linksOf(id).single.url, 'https://open.spotify.com/album/7g8H9i0JkL1a2B3c4D5e6F');
    expect(linksOf(id).single.title, 'Album name');
  });

  test('should_beASong_when_aSongsLinkComesBack', () async {
    final id = await bench.withSongs(const []);
    final arrival = await bring(id, '$track?si=1');
    final key = arrival.songs.single;
    expect(names(id), [('open.spotify.com', null)]);

    await bench.images.lookUp(id, [key], 'sp', justAdded: true);
    final linked = bench.songs(id).single;
    expect(linked.inAccount('sp').mediaId, '7k8L9m0N1o2P3q4R5s6T7u', reason: 'the account on its service has it');
    expect((linked.calledTitle, linked.calledArtist), ('Track name', 'Otto Vale'));
    expect(linked.answers['nav'], isNull);

    await bench.images.copied.takeBack(arrival);
    expect(names(id), isEmpty);
  });

  test('should_putALineRight_when_itIsJoinedCutOrTurnedRound', () {
    final text = const CopiedText(list, TextSongRule.auto, []).by(TextSongRule.auto);
    expect([for (final l in text.lines) l.title], [null, '夜の庭', 'Citron', 'Glass Harbour']);
    expect(text.toggled(0).lines[0].title, '以下の通りです。', reason: 'a line about the list is a title once taken');
    final turned = text.swappedAt(2).lines[2];
    expect((turned.title, turned.artist), ('Otto Vale', 'Citron'));
    const torn = CopiedText('Paper Moonrise\nHalf Lantern', TextSongRule.auto, [
      CopiedLine('Paper Moonrise', title: 'Paper Moonrise'),
      CopiedLine('Half Lantern', title: 'Half Lantern'),
    ]);
    final joined = torn.joined(0).lines.single;
    expect((joined.title, joined.artist), ('Paper Moonrise', 'Half Lantern'));
    final cut = text.cut(2, text.lines[2].text.indexOf('Otto'));
    expect(cut.lines, hasLength(5));
    expect([for (final l in cut.lines.sublist(2, 4)) (l.title, l.artist)], [('Citron', null), ('Otto Vale', null)]);
    expect(text.cut(2, 0), text, reason: 'nothing on one side: no cut');
    expect(
      [
        for (final l in text.by(TextSongRule.wholeLine).lines)
          if (l.title?.contains('Citron') ?? false) l.title,
      ],
      ['Citron / Otto Vale'],
    );
  });
}

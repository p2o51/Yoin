import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/inbox_audio_files.dart';
import 'package:yoin/data/inbox/inbox_coordinator.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_playlist_matcher.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/inbox/inbox_temporary.dart';
import 'package:yoin/data/inbox/navidrome_share_reader.dart';
import 'package:yoin/data/inbox/share_to_inbox.dart';
import 'package:yoin/data/inbox/shared_playlist_reader.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';

import '../../support/inbox_fakes.dart';

class _FakePlaylists implements SharedPlaylistLookup {
  SharedPlaylist? answer;
  @override
  Future<SharedPlaylist?> read(MusicLink link, {bool withTracks = true}) async => answer;
}

const _sharePage = '''
<html><head><meta property="og:title" content="周末听的"><meta property="og:image" content="https://music.friend.org/share/img/c"></head>
<body><script>
window.__SHARE_INFO__ = "{\\"id\\":\\"AbC123xyz0\\",\\"description\\":\\"周末听的\\",\\"downloadable\\":true,\\"tracks\\":[{\\"id\\":\\"t1\\",\\"title\\":\\"One\\",\\"artist\\":\\"A\\",\\"album\\":\\"X\\",\\"duration\\":100},{\\"id\\":\\"t2\\",\\"title\\":\\"Two\\",\\"artist\\":\\"B\\",\\"album\\":\\"Y\\",\\"duration\\":200}]}"
</script></body></html>
''';

void main() {
  late InboxRepository repo;
  late InboxCoordinator coordinator;
  late InboxPlaylistMatcher playlistMatcher;
  late FakeLinkLookup lookup;
  late _FakePlaylists playlists;
  late ({int code, String body}) Function(String url) page;
  late ShareToInbox share;
  late Directory dir;

  setUp(() async {
    var seq = 0;
    repo = InboxRepository(MemoryInboxBookStorage(), newId: () => 'e${seq++}', debug: false);
    final accounts = FakeInboxAccounts({'home': InboxFakeSource()});
    coordinator = InboxCoordinator(repository: repo, accounts: accounts, writer: (_, _, _) async {});
    playlistMatcher = InboxPlaylistMatcher(repository: repo, accounts: accounts);
    lookup = FakeLinkLookup(
      metadataByKey: {
        'Spotify:Track:0VjIjW4GlUZAMYd2vXMi3b': const MusicLinkMetadata(
          kind: MusicLinkKind.track,
          title: 'Blinding Lights',
          artist: 'The Weeknd',
          artworkUrl: 'https://i.scdn.co/x',
        ),
      },
    );
    playlists = _FakePlaylists();
    page = (url) => (code: 200, body: _sharePage);
    dir = await Directory.systemTemp.createTemp('inbox_share_test');
    share = ShareToInbox(
      repository: repo,
      coordinator: coordinator,
      lookup: lookup,
      playlists: playlists,
      playlistMatcher: playlistMatcher,
      navidrome: NavidromeShareReader((url) async => page(url)),
      audioFiles: InboxAudioFiles(repository: repo, directory: () async => dir),
      ownHosts: () async => {'music.mine.net'},
    );
  });

  tearDown(() async {
    await dir.delete(recursive: true);
  });

  Future<ShareToInboxState> settle(ValueListenable<ShareToInboxState> state) async {
    for (var i = 0; i < 200; i++) {
      final s = state.value;
      if (s is! ShareToInboxSaving && !(s is ShareToInboxKept && s.resolving)) return s;
      await Future<void>.delayed(const Duration(milliseconds: 1));
    }
    return state.value;
  }

  test('should_keepTheLinkThenFillItIn_when_aSpotifyLinkIsShared', () async {
    final state = await settle(share.share('听这首 https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b?si=1 好听'));
    expect(state, isA<ShareToInboxKept>());
    final kept = state as ShareToInboxKept;
    expect(kept.title, 'Blinding Lights');
    expect(kept.alreadyListed, isFalse);
    final entry = repo.items.single.entry;
    expect(entry.origin, InboxOrigin.shared);
    expect(entry.originService, 'Spotify');
    expect(entry.linkUrl, 'https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b');
    expect(entry.pending, isFalse);

    final again = await settle(share.share('https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b'));
    expect((again as ShareToInboxKept).alreadyListed, isTrue);
    expect(repo.items, hasLength(1));
  });

  test('should_keepItAsALinkToMatchLater_when_theLinkCantBeReadNow', () async {
    lookup.offline = true;
    final state = await settle(share.share('https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b'));
    expect((state as ShareToInboxKept).willMatchLater, isTrue);
    expect(repo.pendingLinks, hasLength(1));
    lookup.offline = false;
    expect(await share.enrichPending(force: true), 0);
    expect(repo.items.single.entry.title, 'Blinding Lights');
  });

  test('should_keepNothing_when_theTextHoldsNoMusicLink', () async {
    final state = await settle(share.share('a note, not a link'));
    expect(state, isA<ShareToInboxNoLink>());
    expect(repo.items, isEmpty);
  });

  test('should_keepTheSongsBesideTheEntry_when_aNetEasePlaylistIsShared', () async {
    playlists.answer = const SharedPlaylist(
      service: MusicLinkService.netEaseMusic,
      title: '夜跑',
      owner: 'friend',
      totalTracks: 2,
      tracks: [
        InboxPlaylistTrack(title: '晴天', artists: ['周杰伦']),
        InboxPlaylistTrack(title: '红豆', artists: ['王菲']),
      ],
    );
    final state = await settle(share.share('https://music.163.com/#/playlist?id=3778678'));
    expect((state as ShareToInboxKept).title, '夜跑');
    final entry = repo.items.single.entry;
    expect(entry.kind, InboxKind.playlist);
    expect(entry.keepsSongs, isTrue);
    expect(repo.playlist(entry.id)!.tracks, hasLength(2));
    await playlistMatcher.idle();
    expect(repo.playlistMatch(entry.id, 'home')!.checkedCount, 2);
  });

  test('should_keepTheShareWithItsAudio_when_aNavidromeShareIsShared', () async {
    final state = await settle(share.share('听这个：https://music.friend.org/share/AbC123xyz0，超好听'));
    expect(state, isA<ShareToInboxKept>());
    final entry = repo.items.single.entry;
    expect(entry.kind, InboxKind.playlist);
    expect(entry.title, '周末听的');
    expect(entry.fromNavidromeShare, isTrue);
    final original = repo.original(entry.id)!;
    expect(original.downloadable, isTrue);
    expect(original.streamOf(1), 'https://music.friend.org/share/s/t2');
    final tracks = InboxTemporaryTracks.of(entry, original);
    expect(tracks.map((t) => t.id.provider).toSet(), {inboxTemporaryProvider});
    expect(InboxTemporaryTracks.entryIdOf(tracks.first), entry.id);
    expect(InboxTemporaryTracks.streamOf(tracks[1], repo)!.uri, 'https://music.friend.org/share/s/t2');
  });

  for (final code in [404, 410]) {
    test('should_refuseAsExpired_andKeepNothing_when_aShareLinkAnswers$code', () async {
      page = (url) => (code: code, body: '<html>No music link found</html>');
      final state = await settle(share.share('https://music.friend.org/share/GoNe000001'));
      expect((state as ShareToInboxRefused).reason, ShareRefusal.shareExpired);
      expect(repo.items, isEmpty);
    });
  }

  test('should_keepTheLinkToReadLater_when_theShareServerIsUnreachable', () async {
    page = (url) => throw const SocketException('down');
    final state = await settle(share.share('https://music.friend.org/share/AbC123xyz0'));
    final kept = state as ShareToInboxKept;
    expect(kept.serviceLabel, navidromeService);
    expect(repo.pendingLinks, hasLength(1));
    page = (url) => (code: 200, body: _sharePage);
    await share.enrichPending(force: true);
    expect(repo.items.single.entry.title, '周末听的');
    expect(repo.original(repo.items.single.entry.id), isNotNull);
  });

  test('should_refuse_when_theShareIsOnTheListenersOwnServer_orNeedsALogin', () async {
    final own = await settle(share.share('https://music.mine.net/share/AbC123xyz0'));
    expect((own as ShareToInboxRefused).reason, ShareRefusal.ownServer);
    final login = await settle(share.share('https://music.friend.org/app/#/album/7f3a/show'));
    expect((login as ShareToInboxRefused).reason, ShareRefusal.needsPublicShare);
    expect(repo.items, isEmpty);
  });

  test('should_markTheShareExpired_when_itIsGoneAtPlay', () async {
    await settle(share.share('https://music.friend.org/share/AbC123xyz0'));
    final id = repo.items.single.entry.id;
    page = (url) => (code: 410, body: '');
    expect(await share.refreshShare(id), isFalse);
    expect(repo.original(id)!.expired, isTrue);
  });

  test('should_keepAnAudioFileAsASongThatPlays_andRefuseOtherFiles', () async {
    final copy = File('${dir.path}/abc.flac')..writeAsBytesSync(List.filled(64, 1));
    final state = await settle(
      share.shareFiles([
        SharedAudio(name: '02 晴天.flac', mimeType: 'general.audio', path: copy.path, artist: '周杰伦'),
      ], appName: '微信'),
    );
    final kept = state as ShareToInboxKept;
    expect(kept.title, '02 晴天');
    final entry = repo.items.single.entry;
    expect(entry.origin, InboxOrigin.file);
    expect(entry.originService, '微信');
    final original = repo.original(entry.id)!;
    expect(InboxTemporaryTracks.playable(original), isTrue);
    final track = InboxTemporaryTracks.of(entry, original).single;
    expect(InboxTemporaryTracks.streamOf(track, repo)!.localUri, Uri.file(copy.path).toString());

    final pdf = File('${dir.path}/x.pdf')..writeAsBytesSync([1]);
    final refused = await settle(share.shareFiles([SharedAudio(name: 'x.pdf', path: pdf.path)]));
    expect((refused as ShareToInboxRefused).reason, ShareRefusal.notAudio);
    expect(pdf.existsSync(), isFalse);
  });

  test('should_sweepTheCopy_when_itsEntryHasLeftTheList', () async {
    var now = DateTime.now().millisecondsSinceEpoch;
    final files = InboxAudioFiles(repository: repo, directory: () async => dir, clock: () => now);
    final copy = File('${dir.path}/song.mp3')..writeAsBytesSync([1, 2, 3]);
    final kept = await files.import(SharedAudio(name: 'song.mp3', path: copy.path)) as InboxImportKept;
    await repo.archive(kept.entryId);
    await files.sweep();
    expect(copy.existsSync(), isTrue, reason: 'the Undo still has its time');
    // A beat past the grace (as the app's own sweep waits): the archive was stamped by the wall clock a moment
    // after this test's clock began.
    now += InboxAudioFiles.graceMs + 1000;
    await files.sweep();
    expect(copy.existsSync(), isFalse);
    expect(repo.original(kept.entryId), isNull);
  });

  test('should_leaveTheCopies_when_theBookCouldNotBeRead', () async {
    final copy = File('${dir.path}/song.mp3')
      ..writeAsBytesSync([1, 2, 3])
      ..setLastModifiedSync(DateTime(2020));
    final damaged = InboxRepository(MemoryInboxBookStorage('{"version":1,"entries":[{"id'), debug: false);
    await InboxAudioFiles(repository: damaged, directory: () async => dir).sweep();
    expect(copy.existsSync(), isTrue);
  });

  test('should_keepAnM4aAsM4a_whateverItWasSharedAs', () async {
    // YOI-97: a tiny MP4 audio header ('ftyp' of brand "M4A "), shared as "voice.aac".
    final mp4 = [0, 0, 0, 0x1C, ...'ftypM4A '.codeUnits, 0, 0, 2, 0, ...'M4A isomiso2'.codeUnits, ...List.filled(64, 0)];
    expect(InboxAudioFiles.sniff(mp4), 'm4a');
    expect(InboxAudioFiles.sniff([...'fLaC'.codeUnits, ...List.filled(8, 0)]), 'flac');
    expect(InboxAudioFiles.sniff([0xFF, 0xF1, 0x50, 0x80]), 'aac');
    expect(InboxAudioFiles.sniff([0xFF, 0xFB, 0x90, 0x64]), 'mp3');
    expect(InboxAudioFiles.sniff('%PDF-1.7'.codeUnits), isNull);
    expect(InboxAudioFiles.formatOf('1000012345', 'audio/mp4a-latm'), 'm4a');
    expect(InboxAudioFiles.formatOf(null, 'audio/aacp'), 'aac');

    final files = InboxAudioFiles(repository: repo, directory: () async => dir);
    final copy = File('${dir.path}/voice.aac')..writeAsBytesSync(mp4);
    final kept = await files.import(SharedAudio(name: 'voice.aac', mimeType: 'audio/aac', path: copy.path)) as InboxImportKept;
    expect(kept.format, 'm4a');
    final original = repo.original(kept.entryId)!;
    expect(original.format, 'm4a');
    expect(original.filePath, endsWith('voice.m4a'));
    expect(File(original.filePath!).existsSync(), isTrue);
  });

  test('should_readFormatsAndTitles_likeAndroid', () {
    expect(InboxAudioFiles.formatOf('a.FLAC', null), 'flac');
    expect(InboxAudioFiles.formatOf('voice', 'audio/x-m4a; codecs=x'), 'm4a');
    expect(InboxAudioFiles.formatOf('doc.pdf', 'application/pdf'), isNull);
    expect(InboxAudioFiles.nameOf('dir/02_晴天.flac'), '02 晴天');
    expect(InboxAudioFiles.nameOf('.mp3'), isNull);
  });

  test('should_notBeTemporary_when_aTrackIsAnAccountsOwn', () {
    expect(InboxTemporaryTracks.isTemporary(Track(id: MediaId.subsonic('1'))), isFalse);
    expect(InboxTemporaryTracks.entryIdOf(Track(id: MediaId(inboxTemporaryProvider, 'abc-1:0'))), 'abc-1');
  });
}

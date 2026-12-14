import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/inbox/inbox_temporary.dart';
import 'package:yoin/playback/playback_controller.dart';

import '../support/fake_music_source.dart';
import '../support/fake_playback_engine.dart';

/// The Inbox's own audio through the real player (Inbox phase 2, the temporary source).
void main() {
  late FakePlaybackEngine engine;
  late InboxRepository repository;
  late ProviderContainer c;
  late Directory dir;

  setUp(() async {
    engine = FakePlaybackEngine();
    repository = InboxRepository(MemoryInboxBookStorage(), debug: false);
    dir = await Directory.systemTemp.createTemp('inbox_play');
    c = ProviderContainer(
      overrides: [
        playbackEngineProvider.overrideWithValue(engine),
        activeSourceProvider.overrideWith((ref) async => FakeMusicSource()),
        inboxRepositoryProvider.overrideWithValue(repository),
      ],
    );
    c.listen(playbackControllerProvider, (_, _) {});
  });

  tearDown(() async {
    c.dispose();
    await dir.delete(recursive: true);
  });

  test('should_streamAShareAndOpenAFileInPlace_beside_anAccountsSongs', () async {
    final share = await repository.keepWithOriginal(
      const InboxDraft(kind: InboxKind.song, title: 'Shared', artist: 'Friend', origin: InboxOrigin.shared),
      (id, now) => InboxOriginal(
        entryId: id,
        type: InboxOriginalType.navidromeShare,
        pageUrl: 'https://music.friend.org/share/AbC123xyz0',
        tracks: const [InboxOriginalTrack(title: 'Shared', source: 'tok')],
        readAt: now,
      ),
    );
    final copy = File('${dir.path}/a.mp3')..writeAsBytesSync([1, 2, 3]);
    final file = await repository.keepWithOriginal(
      const InboxDraft(kind: InboxKind.song, title: 'From WeChat', artist: '', origin: InboxOrigin.file),
      (id, now) => InboxOriginal(
        entryId: id,
        type: InboxOriginalType.file,
        filePath: copy.path,
        tracks: const [InboxOriginalTrack(title: 'From WeChat', source: 'a.mp3')],
        readAt: now,
      ),
    );
    final tracks = [
      ...InboxTemporaryTracks.of(repository.entry(share.entryId)!, repository.original(share.entryId)!),
      ...InboxTemporaryTracks.of(repository.entry(file.entryId)!, repository.original(file.entryId)!),
    ];
    await c.read(playbackControllerProvider.notifier).playTracks(tracks);
    expect(engine.queue, hasLength(2));
    expect(engine.queue[0].uri, 'https://music.friend.org/share/s/tok');
    expect(engine.queue[0].localUri, isNull);
    expect(engine.queue[0].cacheUri, isNull);
    expect(engine.queue[1].localUri, Uri.file(copy.path).toString());
    expect(engine.queue[1].title, 'From WeChat');
  });

  test('should_notBeHearted_when_aTemporaryTrackPlays', () async {
    final kept = await repository.keepWithOriginal(
      const InboxDraft(kind: InboxKind.song, title: 'Shared', artist: 'Friend', origin: InboxOrigin.shared),
      (id, now) => InboxOriginal(
        entryId: id,
        type: InboxOriginalType.navidromeShare,
        pageUrl: 'https://music.friend.org/share/AbC123xyz0',
        tracks: const [InboxOriginalTrack(title: 'Shared', source: 'tok')],
        readAt: now,
      ),
    );
    final track = InboxTemporaryTracks.of(repository.entry(kept.entryId)!, repository.original(kept.entryId)!).single;
    final controller = c.read(playbackControllerProvider.notifier);
    await controller.playTracks([track]);
    expect(await controller.toggleFavorite(id: track.id), isFalse);
  });
}

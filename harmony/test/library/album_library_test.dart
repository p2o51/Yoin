import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/applemusic/apple_music_source.dart';
import 'package:yoin/data/inbox/inbox_matcher.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/library/album_library.dart';
import 'package:yoin/library/library_view_model.dart';
import 'package:yoin/library/playlist_writes.dart';
import 'package:yoin/platform/storage/stores.dart';

import '../support/apple_album_fakes.dart';

class _Account extends Notifier<String> {
  @override
  String build() => 'a';
  void use(String account) => state = account;
}

final _account = NotifierProvider<_Account, String>(_Account.new);

class _Accounts implements InboxAccounts {
  @override
  Future<String?> activeProfileId() async => 'a';
  @override
  Future<List<Profile>> profiles() async => const [];
  @override
  Future<T?> withSource<T>(String profileId, Future<T> Function(MusicSource source) block) async => null;
}

/// Android ConfirmedAlbumSavesTest: an album is in the library only once Apple Music's library has it.
void main() {
  final album = FakeAppleAlbums.album;
  late FakeAppleAlbums api;
  late DateTime now;

  setUp(() {
    AppleMusicSource.albumSaveConfirmWaits = const [Duration.zero, Duration.zero];
    now = DateTime(2026, 12, 31, 12);
    AlbumLibrary.now = () => now;
    addTearDown(() => AlbumLibrary.now = DateTime.now);
    api = FakeAppleAlbums();
  });

  Future<ProviderContainer> open({FakeAppleAlbums? other}) async {
    final sources = {'a': api.source(), 'b': (other ?? FakeAppleAlbums()).source()};
    final c = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => sources[ref.watch(_account)]),
        playlistAccountProvider.overrideWith((ref) async => ref.watch(_account)),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        inboxAccountsProvider.overrideWithValue(_Accounts()),
      ],
    );
    addTearDown(c.dispose);
    c.listen(albumLibraryRowProvider(album), (_, _) {});
    await c.read(activeSourceProvider.future);
    await c.read(playlistAccountProvider.future);
    return c;
  }

  Future<void> settle() async {
    for (var i = 0; i < 12; i++) {
      await pumpEventQueue();
    }
  }

  AlbumLibraryRow? row(ProviderContainer c) => c.read(albumLibraryRowProvider(album));
  int revision(ProviderContainer c) => c.read(libraryRevisionProvider).count;
  AlbumLibrary library(ProviderContainer c) => c.read(albumLibraryProvider.notifier);

  /// Long enough after the last read not to be the same opening of the page.
  Future<void> comeBack(ProviderContainer c) {
    now = now.add(const Duration(seconds: 5));
    return library(c).refresh(album);
  }

  test('should_showItOnItsWay_thenInTheLibrary_when_saved', () async {
    final c = await open();
    expect(row(c), isNull);
    await library(c).refresh(album);
    expect(row(c), AlbumLibraryRow.save);

    api.addGate = Completer();
    final saving = library(c).save(album);
    await settle();
    expect(row(c), AlbumLibraryRow.saving);
    expect(revision(c), 0);

    api.addGate!.complete();
    expect(await saving, LibraryMembership.added);
    expect(row(c), AlbumLibraryRow.inLibrary);
    expect(revision(c), 1);
    expect(c.read(libraryRevisionProvider).songs, hasLength(3));
  });

  test('should_listTheAlbumAtOnce_when_saved', () async {
    final c = await open();
    c.listen(libraryViewModelProvider, (_, _) {});
    final vm = c.read(libraryViewModelProvider.notifier);
    await settle();
    vm.onShown();
    await vm.selectTab(LibraryTab.songs);
    await vm.selectTab(LibraryTab.albums);
    await settle();
    LibraryContent content() => c.read(libraryViewModelProvider) as LibraryContent;
    expect(content().albums, isEmpty);

    await library(c).save(album);
    await settle();
    expect([for (final a in content().albums!) a.name], ['Night Ferry']);
    expect(content().sorted.albums!.items, hasLength(1));
    // Songs are read again when they are next looked at.
    await vm.selectTab(LibraryTab.songs);
    await settle();
    expect(content().songs, hasLength(3));
  });

  test('should_sendOnce_when_tappedTwice', () async {
    final c = await open();
    await Future.wait([library(c).save(album), library(c).save(album)]);
    expect(api.posts, hasLength(1));
    expect(row(c), AlbumLibraryRow.inLibrary);
  });

  test('should_offerItAgain_when_refused', () async {
    final c = await open();
    await library(c).refresh(album);
    api.addStatus = 403;
    await expectLater(library(c).save(album), throwsA(isA<SourceException>()));
    expect(row(c), AlbumLibraryRow.save);
    expect(revision(c), 0);
  });

  test('should_offerItAgain_andListWhatCame_when_onlyAPartWentIn', () async {
    api.landsAfterLooks = null;
    final c = await open();
    api.addGate = Completer();
    final saving = expectLater(library(c).save(album), throwsA(isA<LibraryAddUnconfirmed>()));
    await settle();
    api.inLibrary.add('12');
    api.addGate!.complete();
    await saving;
    await settle();
    expect(row(c), AlbumLibraryRow.save);
    expect(revision(c), 1);
  });

  test('should_stayOnItsWayUntilAnAnswer_when_theLibraryCouldNotBeAsked', () async {
    api.offlineAfterAdd = true;
    final c = await open();
    expect(await library(c).save(album), LibraryMembership.pending);
    expect(row(c), AlbumLibraryRow.saving);
    expect(revision(c), 0);

    api.offline = false;
    await comeBack(c);
    await comeBack(c);
    expect(row(c), AlbumLibraryRow.inLibrary);
    expect(revision(c), greaterThan(0));
  });

  test('should_follow_when_itWasRemovedOrAddedInApplesApp', () async {
    final c = await open();
    await library(c).save(album);
    api.inLibrary.clear();
    await comeBack(c);
    expect(row(c), AlbumLibraryRow.save);
    expect(revision(c), 2);
    api.inLibrary.addAll(api.songs);
    await comeBack(c);
    expect(row(c), AlbumLibraryRow.inLibrary);
    expect(revision(c), 3);
  });

  test('should_askOnceAsAPageOpens_andKeepWhatIsKnown_when_aReadFails', () async {
    api.inLibrary.addAll(api.songs);
    final c = await open();
    await Future.wait([for (var i = 0; i < 3; i++) library(c).refresh(album)]);
    expect(api.looks, 1);
    api.offline = true;
    await comeBack(c);
    expect(api.looks, 2);
    expect(row(c), AlbumLibraryRow.inLibrary);
  });

  test('should_dropAnOldAnswer_when_anAddCameFirst', () async {
    final c = await open();
    final gate = api.lookGate = Completer();
    final asking = library(c).refresh(album);
    await settle();
    api.lookGate = null;
    await library(c).save(album);
    gate.complete();
    await asking;
    expect(row(c), AlbumLibraryRow.inLibrary);
  });

  test('should_markOnlyTheAccountThatAdded_when_theAccountSwitchesMidway', () async {
    final other = FakeAppleAlbums();
    final c = await open(other: other);
    api.addGate = Completer();
    final saving = library(c).save(album);
    await settle();
    c.read(_account.notifier).use('b');
    await settle();
    expect(row(c), isNull);
    api.addGate!.complete();
    await saving;
    await settle();
    expect(row(c), isNull);
    expect(revision(c), 0);
    expect(other.posts, isEmpty);
    c.read(_account.notifier).use('a');
    await settle();
    expect(row(c), AlbumLibraryRow.inLibrary);
  });

  test('should_saveTheAlbumWhole_when_theInboxAddsIt', () async {
    final c = await open();
    await c.read(inboxLibraryWriterProvider)('a', InboxKind.album, album);
    expect(api.posts.single.queryParameters, {'ids[albums]': '900'});
    expect(row(c), AlbumLibraryRow.inLibrary);
    expect(revision(c), 1);
  });
}

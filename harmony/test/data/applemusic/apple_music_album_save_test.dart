import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/applemusic/apple_music_source.dart';
import 'package:yoin/data/source/music_source.dart';

import '../../support/apple_album_fakes.dart';

/// A whole album into the Apple Music library (Android AppleMusicAlbumSaveTest, YOI-242), against a fake API only.
void main() {
  final album = FakeAppleAlbums.album;
  final all = {for (final id in ['11', '12', '13']) FakeAppleAlbums.song(id)};

  setUp(() => AppleMusicSource.albumSaveConfirmWaits = const [Duration.zero, Duration.zero, Duration.zero]);

  test('should_sendOneRequest_andCountOnlyTheLibrarysAnswer_when_saved', () async {
    final api = FakeAppleAlbums();
    final saves = api.source().albumSaves!;
    expect((await saves.albumInLibrary(album)).membership, LibraryMembership.notAdded);
    final answer = await saves.saveAlbum(album);
    expect(answer.membership, LibraryMembership.added);
    expect(answer.songs, all);
    expect(api.posts.single.path, '/v1/me/library');
    expect(api.posts.single.queryParameters, {'ids[albums]': '900'});
    // There already: nothing is sent.
    expect((await saves.saveAlbum(album)).membership, LibraryMembership.added);
    expect(api.posts, hasLength(1));
  });

  test('should_offerTheRest_when_theAlbumIsPartlyThere', () async {
    final api = FakeAppleAlbums(inLibrary: {'12'});
    final saves = api.source().albumSaves!;
    final now = await saves.albumInLibrary(album);
    expect(now.membership, LibraryMembership.notAdded);
    expect(now.songs, {FakeAppleAlbums.song('12')});
    expect((await saves.saveAlbum(album)).membership, LibraryMembership.added);
    expect(api.posts, hasLength(1));
  });

  test('should_callItWhole_when_onlySongsNotOutYetAreMissing', () async {
    final api = FakeAppleAlbums(unreleased: {'13'}, inLibrary: {'11', '12'});
    expect((await api.source().albumSaves!.albumInLibrary(album)).membership, LibraryMembership.added);
  });

  test('should_fail_andNotSendASecondTime_when_acceptedAndNeverThere', () async {
    final api = FakeAppleAlbums(landsAfterLooks: null);
    final saves = api.source().albumSaves!;
    await expectLater(saves.saveAlbum(album), throwsA(isA<LibraryAddUnconfirmed>()));
    await expectLater(saves.saveAlbum(album), throwsA(isA<AlbumNotSavable>()));
    expect(api.posts, hasLength(1));
  });

  test('should_fail_when_refused', () async {
    final api = FakeAppleAlbums()..addStatus = 403;
    await expectLater(api.source().albumSaves!.saveAlbum(album), throwsA(isA<SourceException>()));
    final gone = FakeAppleAlbums()..addStatus = 404;
    await expectLater(gone.source().albumSaves!.saveAlbum(album), throwsA(isA<AlbumNotSavable>()));
  });

  test('should_sayPending_when_acceptedAndTheLibraryCannotBeAsked', () async {
    final api = FakeAppleAlbums()..offlineAfterAdd = true;
    expect((await api.source().albumSaves!.saveAlbum(album)).membership, LibraryMembership.pending);
  });

  test('should_sendOneRequest_when_askedTwiceAtOnce', () async {
    final api = FakeAppleAlbums();
    final saves = api.source().albumSaves!;
    final answers = await Future.wait([saves.saveAlbum(album), saves.saveAlbum(album)]);
    expect([for (final a in answers) a.membership], [LibraryMembership.added, LibraryMembership.added]);
    expect(api.posts, hasLength(1));
  });

  test('should_askForTheCatalogueAlbum_when_givenTheLibrarys', () async {
    final api = FakeAppleAlbums(inLibrary: {'11'});
    final saves = api.source().albumSaves!;
    expect((await saves.albumInLibrary(FakeAppleAlbums.libraryAlbum)).membership, LibraryMembership.notAdded);
    expect((await saves.saveAlbum(FakeAppleAlbums.libraryAlbum)).membership, LibraryMembership.added);
    expect(api.posts.single.queryParameters, {'ids[albums]': '900'});
  });

  test('should_beInTheLibrary_when_theAlbumIsAnImport', () async {
    final api = FakeAppleAlbums(inLibrary: {'11'})..imported = true;
    final saves = api.source().albumSaves!;
    expect((await saves.albumInLibrary(FakeAppleAlbums.libraryAlbum)).membership, LibraryMembership.added);
    expect((await saves.saveAlbum(FakeAppleAlbums.libraryAlbum)).membership, LibraryMembership.added);
    expect(api.posts, isEmpty);
  });
}

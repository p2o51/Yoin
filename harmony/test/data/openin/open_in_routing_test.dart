// Android OpenInRoutingTest, on HarmonyOS's accounts (Subsonic and Apple Music; no Spotify).
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/open_in_routing.dart';
import 'package:yoin/data/profile/profile.dart';

Profile _profile(String id, String provider, {int createdAt = 0}) =>
    Profile(id: id, provider: provider, displayName: '$provider $id', createdAt: createdAt);

void main() {
  final spotifyTrack = MusicLinkParser.parse('https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b')!;
  final appleSong = MusicLinkParser.parse('https://music.apple.com/us/album/x/1499378108?i=1499378615')!;
  final appleAlbum = MusicLinkParser.parse('https://music.apple.com/us/album/after-hours/1499378108')!;
  final nav = _profile('nav', MediaId.providerSubsonic);
  final am = _profile('am', MediaId.providerAppleMusic);

  test('should_preferActiveOrSoleProfile_when_routingDefaultTarget', () {
    expect(
      OpenInRouting.route(appleSong, [nav, am], 'nav'),
      const OpenInFound('nav', 'subsonic nav', MediaId.providerSubsonic),
    );
    expect(
      OpenInRouting.route(appleSong, [nav, am], 'am'),
      const OpenInHit('am', 'applemusic am', MediaId.providerAppleMusic),
    );
    expect(OpenInRouting.route(appleSong, [nav], null), const OpenInFound('nav', 'subsonic nav', MediaId.providerSubsonic));
    expect(OpenInRouting.route(spotifyTrack, const [], null), isNull);
  });

  test('should_findSpotifyLinks_when_harmonyHasNoSpotifyAccount', () {
    // No Spotify account on HarmonyOS: a Spotify link is always searched, even on an Apple Music account.
    expect(
      OpenInRouting.route(spotifyTrack, [nav, am], 'am'),
      const OpenInFound('am', 'applemusic am', MediaId.providerAppleMusic),
    );
    expect(OpenInRouting.routeToProfile(spotifyTrack, nav), isA<OpenInFound>());
  });

  test('should_routeExplicitProfile_when_switchingAccountsFromSplitButton', () {
    expect(OpenInRouting.routeToProfile(appleSong, am), const OpenInHit('am', 'applemusic am', MediaId.providerAppleMusic));
    expect(OpenInRouting.routeToProfile(appleSong, nav), const OpenInFound('nav', 'subsonic nav', MediaId.providerSubsonic));
  });

  test('should_fallBackToOldestProfile_when_activeProfileIsMissing', () {
    final profiles = [
      _profile('am-new', MediaId.providerAppleMusic, createdAt: 2),
      _profile('am-old', MediaId.providerAppleMusic, createdAt: 1),
    ];
    expect(OpenInRouting.route(appleSong, profiles, 'am-new')!.profileId, 'am-new');
    expect(OpenInRouting.route(appleSong, profiles, 'missing')!.profileId, 'am-old');
  });

  test('should_openTracksInAlbumAndOpenEverythingElse_when_hitOpens', () {
    expect(
      OpenInRouting.hitAction(appleSong),
      OpenInHitAction(OpenInHitKind.track, MediaId(MediaId.providerAppleMusic, '1499378615')),
    );
    expect(
      OpenInRouting.hitAction(appleAlbum),
      OpenInHitAction(OpenInHitKind.album, MediaId(MediaId.providerAppleMusic, '1499378108')),
    );
    expect(
      OpenInRouting.hitAction(MusicLinkParser.parse('https://music.apple.com/jp/artist/yoasobi/1487953183')!),
      OpenInHitAction(OpenInHitKind.artist, MediaId(MediaId.providerAppleMusic, '1487953183')),
    );
    expect(
      OpenInRouting.hitAction(
        MusicLinkParser.parse('https://music.apple.com/us/playlist/x/pl.f4d106fed2bd41149aaacabb233eb5eb')!,
      ),
      OpenInHitAction(OpenInHitKind.playlist, MediaId(MediaId.providerAppleMusic, 'pl.f4d106fed2bd41149aaacabb233eb5eb')),
    );
  });

  test('should_haveNoAction_when_shortLinkIsNotFollowedYet', () {
    expect(OpenInRouting.hitAction(MusicLinkParser.parse('https://spotify.link/ZbMi8QkTZDb')!), isNull);
  });

  test('should_routeSearchOnlyServicesToFound_when_anAppleMusicAccountExists', () {
    final links = [
      'https://tidal.com/browse/track/251380837',
      'https://open.qobuz.com/track/19512572',
      'https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV',
      'https://music.163.com/#/song?id=186016',
      'https://music.amazon.com/albums/B0859G244V',
      'https://music.line.me/webapp/track/mt0000000018a74c07',
      'https://www.deezer.com/track/4034974241',
    ].map((u) => MusicLinkParser.parse(u)!);
    for (final link in links) {
      expect(OpenInRouting.route(link, [am], 'am'), const OpenInFound('am', 'applemusic am', MediaId.providerAppleMusic));
      expect(OpenInRouting.hitAction(link), isNull);
    }
  });
}

/// The app's real pages on the demo phone (Android ui/tips TipDetailPages.kt, which hands
/// AlbumDetailScreen / ArtistDetailScreen / NowPlayingScreen / LibraryScreen a made-up state). Here the pages
/// read their state from providers, so the phone gives them a world of their own: a [ProviderContainer] whose
/// source is the demo library ([DemoMusicSource]), whose stores live in memory and whose player plays nothing.
/// Nothing the phone does reaches the user's account, their notes or the speaker.
///
/// The world has its own navigator and overlay, so a page the demo opens (the artist page, a sheet, ▾'s menu)
/// opens on the phone; the tip page's back stays the tip page's.
library;

import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/misc.dart' show Override;

import '../app/providers.dart';
import '../data/activity/activity.dart';
import '../data/ai/ai_client.dart';
import '../data/ai/ai_settings.dart';
import '../data/memory/memory_store.dart';
import '../data/model/model.dart';
import '../data/profile/profile.dart';
import '../data/profile/profile_repository.dart';
import '../data/source/music_source.dart';
import '../data/tidecode/tide_code_providers.dart';
import '../platform/playback/playback_engine.dart';
import '../platform/browser/url_opener.dart';
import '../platform/share/image_share.dart';
import '../platform/share/text_share.dart';
import '../shell/yoin_bottom_bar.dart' show BarMenuNavigator;
import '../platform/storage/stores.dart';
import '../playback/now_playing_state.dart';
import '../playback/play_mode.dart';
import '../playback/playback_context.dart';
import '../playback/playback_controller.dart';
import '../ui/component/artwork_image.dart';
import 'demo_data.dart';
import 'demo_phone.dart' show demoTapText;

/// The demo library's provider (a Subsonic server, as the app's own demo albums are).
const String _provider = MediaId.providerSubsonic;

/// Album [index] of [demoAlbums] as a release kind, as Android's Library demo has them (album, EP, single, …).
const List<ReleaseType> _kinds = [
  ReleaseType.album,
  ReleaseType.ep,
  ReleaseType.single,
  ReleaseType.compilation,
  ReleaseType.album,
  ReleaseType.ep,
];

/// The id of [album]'s artist.
MediaId demoArtistId(DemoAlbum album) => MediaId.subsonic('tip-ar-${album.artist.toLowerCase().replaceAll(' ', '-')}');

/// The id of album [index] of [demoAlbums] (`b`: its second copy on Library's shelf).
MediaId demoAlbumId(int index, {bool again = false}) => MediaId.subsonic('tip-al$index${again ? 'b' : ''}');

/// The songs of album [index]: six, as on Android (TipDetailPages demoAlbumPageContent).
List<Track> demoAlbumTracks(int index, {int count = 6}) {
  final album = demoAlbums[index];
  return [
    for (var i = 0; i < count; i++)
      Track(
        id: MediaId.subsonic('tip-al$index-t$i'),
        title: demoTrackTitles[(index * 3 + i) % demoTrackTitles.length],
        artist: album.artist,
        artistId: demoArtistId(album),
        album: album.name,
        albumId: demoAlbumId(index),
        coverArt: album.coverRef,
        durationSec: 186 + i * 23,
        trackNumber: i + 1,
        year: 2024,
        isStarred: i == 1,
      ),
  ];
}

/// Album [index] of [demoAlbums] as its page loads it.
Album demoAlbum(int index, {bool again = false, bool withKind = true}) {
  final album = demoAlbums[index];
  final tracks = demoAlbumTracks(index);
  return Album(
    id: demoAlbumId(index, again: again),
    name: album.name,
    artist: album.artist,
    artistId: demoArtistId(album),
    coverArt: album.coverRef,
    songCount: tracks.length,
    durationSec: tracks.fold<int>(0, (sum, t) => sum + (t.durationSec ?? 0)),
    year: 2024 - index % 3,
    releaseType: withKind ? _kinds[(again ? 11 - index : index) % _kinds.length] : null,
    tracks: tracks,
    artistCredits: [ArtistCredit(album.artist, demoArtistId(album))],
  );
}

/// Harbour Lights' other release on the server, the deluxe edition (Android demoLinkPickerState's likely match).
final MediaId demoDeluxeId = MediaId.subsonic('tip-al0-deluxe');

/// The deluxe edition as its page would load it: the same songs under their own ids, a year on.
Album demoDeluxeAlbum() {
  final album = demoAlbums[0];
  final tracks = [
    for (final t in demoAlbumTracks(0))
      Track(
        id: MediaId.subsonic('tip-al0-deluxe-t${(t.trackNumber ?? 1) - 1}'),
        title: t.title,
        artist: t.artist,
        artistId: t.artistId,
        album: '${album.name} (Deluxe Edition)', // i18n-allow: demo album name
        albumId: demoDeluxeId,
        coverArt: t.coverArt,
        durationSec: t.durationSec,
        trackNumber: t.trackNumber,
        year: 2025,
      ),
  ];
  return Album(
    id: demoDeluxeId,
    name: '${album.name} (Deluxe Edition)', // i18n-allow: demo album name
    artist: album.artist,
    artistId: demoArtistId(album),
    coverArt: album.coverRef,
    songCount: tracks.length,
    year: 2025,
    releaseType: ReleaseType.album,
    tracks: tracks,
    artistCredits: [ArtistCredit(album.artist, demoArtistId(album))],
  );
}

/// Library's shelf: every demo album once (Library keeps one cell per album and artist, so Android's shelf
/// of each album twice would show six anyway).
List<Album> demoShelf() => [for (var i = 0; i < demoAlbums.length; i++) demoAlbum(i)];

/// The demo library as a music source: [demoAlbums], their artists and songs, the demo lyrics. It answers
/// at once and writes nothing.
class DemoMusicSource implements MusicSource, MusicLibrary, MusicPlayback, MusicMetadata, MusicWriteActions {
  DemoMusicSource({this.lyrics = demoLyricsSynced, this.playlists = const []});

  /// The lyrics every song has.
  final SyncedLyrics? lyrics;

  /// The account's playlists (none unless the demo shows them).
  final List<Playlist> playlists;

  late final List<Album> _shelf = demoShelf();

  @override
  String get provider => _provider;
  @override
  Set<Capability> get capabilities => playlists.isEmpty
      ? const {Capability.lyrics, Capability.favorites, Capability.rating}
      // Library's collection demo: Android's chips (Playlists, Artists, Albums, Songs), as a service whose
      // favourites are its library gives them.
      : const {Capability.lyrics, Capability.rating, Capability.playlistsRead};
  @override
  MusicLibrary get library => this;
  @override
  MusicMetadata get metadata => this;
  @override
  MusicWriteActions get writeActions => this;
  @override
  MusicPlayback get playback => this;

  @override
  String? resolveCoverUrl(CoverRef ref, {int? size}) => switch (ref) {
    CoverUrl(:final url) => url,
    // A demo cover kept by its storage key (a play's row) comes back as a bare id.
    CoverSourceRelative(:final coverArtId) when DemoArtwork.parse(coverArtId) != null => coverArtId,
    _ => null,
  };

  @override
  void dispose() {}

  @override
  Future<bool> ping() async => true;

  @override
  Future<List<Album>> getAlbumList(AlbumListType type, {int size = 20, int offset = 0}) async =>
      _shelf.skip(offset).take(size).toList();

  @override
  Future<Album?> getAlbum(MediaId id) async {
    if (id == demoDeluxeId) return demoDeluxeAlbum();
    for (var i = 0; i < demoAlbums.length; i++) {
      if (id == demoAlbumId(i)) return demoAlbum(i);
      if (id == demoAlbumId(i, again: true)) return demoAlbum(i, again: true);
    }
    return null;
  }

  @override
  Future<List<ArtistIndex>> getArtists() async {
    final seen = <String>{};
    final artists = [
      for (final album in demoAlbums)
        if (seen.add(album.artist))
          Artist(
            id: demoArtistId(album),
            name: album.artist,
            albumCount: demoAlbums.where((a) => a.artist == album.artist).length,
            coverArt: album.coverRef,
          ),
    ];
    return [ArtistIndex(name: '#', artists: artists)];
  }

  @override
  Future<ArtistDetail?> getArtist(MediaId id) async {
    final theirs = [
      for (var i = 0; i < demoAlbums.length; i++)
        if (demoArtistId(demoAlbums[i]) == id) i,
    ];
    if (theirs.isEmpty) return null;
    final first = demoAlbums[theirs.first];
    return ArtistDetail(
      id: id,
      name: first.artist,
      albumCount: theirs.length,
      coverArt: first.coverRef,
      albums: [for (final i in theirs) demoAlbum(i, withKind: false)],
    );
  }

  @override
  Future<List<Playlist>> getPlaylists() async => playlists;
  @override
  Future<Playlist?> getPlaylist(MediaId id) async => null;
  @override
  Future<Starred> getStarred() async => const Starred();
  @override
  Future<List<Track>> getRandomSongs({int size = 20}) async => const [];

  @override
  Future<SearchResults> search(String query, {int trackCount = 20, int albumCount = 20, int artistCount = 20}) async {
    final q = query.trim().toLowerCase();
    if (q.isEmpty) return const SearchResults();
    bool hit(String? s) => s != null && (s.toLowerCase().contains(q) || q.contains(s.toLowerCase()));
    final albums = [
      for (var i = 0; i < demoAlbums.length; i++)
        if (hit(demoAlbums[i].name) || hit(demoAlbums[i].artist)) demoAlbum(i),
    ];
    final tracks = [
      for (var i = 0; i < demoAlbums.length; i++)
        for (final t in demoAlbumTracks(i))
          if (hit(t.title)) t,
    ];
    return SearchResults(albums: albums.take(albumCount).toList(), tracks: tracks.take(trackCount).toList());
  }

  @override
  Future<PlaybackHandle> handleFor(Track track) async => const DirectStream('about:blank');
  @override
  Future<void> reportNowPlaying(MediaId trackId) async {}
  @override
  Future<void> submitPlay(MediaId trackId, DateTime playedAt) async {}

  @override
  Future<Lyrics?> getLyrics(Track track) async => lyrics;
  @override
  Future<TrackNames?> alternateNames(Track track) async => null;

  @override
  Future<void> setFavorite(MediaId id, bool favorite) async {}
  @override
  Future<void> setRating(MediaId trackId, int rating) async {}
}

/// [demoLyrics] as a source hands lyrics over.
const SyncedLyrics demoLyricsSynced = SyncedLyrics([
  LyricLine(0, 'Streetlights hum a slower song'),
  LyricLine(4000, 'I keep the window open wide'),
  LyricLine(8000, 'The harbour folds into the dark'),
  LyricLine(12000, 'And every light is passing by'),
  LyricLine(16000, 'Hold the evening, let it stay'),
  LyricLine(20000, 'Slow light, slow light'),
  LyricLine(24000, 'Carry me the long way home'),
  LyricLine(28000, 'Over water, under stone'),
]);

/// A speaker that plays nothing.
class _SilentEngine implements PlaybackEngine {
  @override
  Stream<EngineState> get states => const Stream.empty();
  @override
  Future<void> setQueue(
    List<EngineItem> items, {
    int startIndex = 0,
    int startPositionMs = 0,
    bool playWhenReady = true,
  }) async {}
  @override
  Future<void> play() async {}
  @override
  Future<void> pause() async {}
  @override
  Future<void> seekTo(int positionMs) async {}
  @override
  Future<void> skipTo(int index) async {}
  @override
  Future<void> next() async {}
  @override
  Future<void> previous() async {}
  @override
  Future<void> stop() async {}
}

/// The phone's player: [initial] (nothing, or the demo song) and commands that change only what it shows.
class DemoPlaybackController extends PlaybackController {
  DemoPlaybackController(this.initial);

  final NowPlayingState initial;

  @override
  NowPlayingState build() => initial;

  @override
  void showMessage(
    String text, {
    String? actionLabel,
    VoidCallback? onAction,
    bool long = false,
    Duration? duration,
    SnackbarScoreBadge? scoreBadge,
  }) {}

  @override
  Future<void> playTracks(
    List<Track> tracks, {
    int startIndex = 0,
    PlaybackContext context = const NoPlaybackContext(),
    bool shuffled = false,
    int startPositionMs = 0,
    bool startPaused = false,
  }) async {}

  @override
  Future<void> play() async => state = state.copyWith(playWhenReady: true);
  @override
  Future<void> pause() async => state = state.copyWith(playWhenReady: false);
  @override
  Future<void> next() async {}
  @override
  Future<void> previous() async {}
  @override
  Future<void> skipTo(int index) async {}
  @override
  Future<void> seekTo(int positionMs) async {}
  @override
  Future<void> setMode(PlayMode mode) async => state = state.copyWith(repeat: mode.repeat, shuffle: mode.shuffled);
  @override
  Future<void> addToQueue(List<Track> tracks, {bool next = false}) async {}
  @override
  Future<bool> toggleFavorite({MediaId? id}) async {
    final track = state.current;
    if (track == null) return false;
    state = state.copyWith(
      queue: [for (final t in state.queue) t.id == track.id ? t.copyWith(isStarred: !t.isStarred) : t],
    );
    return true;
  }

  @override
  Future<bool> setRating(int rating) async => true;
}

/// An AI that knows the demo album: it answers [answer] (after [delay], so the asking shows) to anything.
class DemoAiClient implements AiClient {
  DemoAiClient({required this.answer, this.delay = const Duration(milliseconds: 1400)});

  final String answer;
  final Duration delay;

  @override
  Future<String> generate(
    AiSettings ai,
    String prompt, {
    required double temperature,
    required bool useSearch,
    Duration? timeout,
    bool deepThinking = false,
  }) async {
    await Future<void>.delayed(delay);
    return answer;
  }

  @override
  Future<List<AiSearchHit>> search(AiSettings ai, String query) async => const [];

  @override
  Future<List<String>> listModels(AiApiFormat format, String baseUrl, String apiKey) async => const [];
}

/// What one demo's world holds besides the library: the player's state, the stores to seed, an AI.
class DemoWorldSetup {
  const DemoWorldSetup({
    this.player,
    this.seed,
    this.ai,
    this.overrides = const [],
    this.prepare,
    this.playlists = const [],
  });

  /// The player (null: nothing playing).
  final NowPlayingState? player;

  /// Writes the demo's records (scores, notes, About) into the world before the page shows.
  final Future<void> Function(DemoWorldState world)? seed;

  /// The AI the page asks (null: none set up).
  final AiClient? ai;

  /// Anything else the demo's page needs in place.
  final List<Override> overrides;

  /// Sets the page up once it is laid out, before it shows (Now Playing turned to its Note page).
  final Future<void> Function(DemoWorldState world)? prepare;

  /// The demo library's playlists (Library's collection shows them; none by default).
  final List<Playlist> playlists;
}

/// The profile the demo world's records belong to.
const String demoProfileId = 'tip-demo';

/// The phone's world: [child] (a real page) over the demo library, in a container of its own, under a
/// navigator and an overlay of the phone's own. [builder] gets the world's container and navigator once
/// its records are in place.
class DemoWorld extends StatefulWidget {
  const DemoWorld({super.key, this.setup = const DemoWorldSetup(), required this.home, this.over});

  final DemoWorldSetup setup;

  /// The first page on the phone's navigator.
  final WidgetBuilder home;

  /// Drawn over the navigator inside the world (the bar), with the world's providers.
  final WidgetBuilder? over;

  @override
  State<DemoWorld> createState() => DemoWorldState();
}

class DemoWorldState extends State<DemoWorld> {
  final InMemoryStore store = InMemoryStore();
  late final MemoryStore memory = MemoryStore(store, profileId: demoProfileId);
  late final ProviderContainer container = ProviderContainer(
    overrides: [
      keyValueStoreProvider.overrideWithValue(store),
      cacheStoreProvider.overrideWithValue(store),
      secretStoreProvider.overrideWithValue(store),
      activeSourceProvider.overrideWith((ref) async => DemoMusicSource(playlists: widget.setup.playlists)),
      memoryStoreProvider.overrideWith((ref) async => memory),
      activityLogProvider.overrideWith((ref) async => StoredActivityLog(store, profileId: demoProfileId)),
      playbackEngineProvider.overrideWithValue(_SilentEngine()),
      playbackControllerProvider.overrideWith(
        () => DemoPlaybackController(widget.setup.player ?? const NowPlayingState()),
      ),
      if (widget.setup.ai case final ai?) aiClientProvider.overrideWithValue(ai),
      // Save and Share in a demo's share sheet go nowhere.
      imageShareProvider.overrideWithValue(const _NoImageShare()),
      textShareProvider.overrideWithValue(const NoTextShare()),
      urlOpenerProvider.overrideWithValue(const _NoUrlOpener()),
      // Its songs are made up: no code is looked for.
      shareTideCodesProvider.overrideWithValue(null),
      ...widget.setup.overrides,
    ],
  );

  /// The phone's navigator (its pages and sheets).
  final GlobalKey<NavigatorState> navigator = GlobalKey(debugLabel: 'demo navigator');

  /// The navigator over the bar (its ▾ menu).
  final GlobalKey<NavigatorState> menus = GlobalKey(debugLabel: 'demo menus');
  bool _ready = false;
  bool _shown = false;

  /// The world's root element (for a quiet tap while it is set up).
  final GlobalKey _root = GlobalKey(debugLabel: 'demo world');

  /// A quiet tap on the line of text reading [words] (see [demoTapText]).
  bool tapText(String words) {
    final root = _root.currentContext;
    return root is Element && demoTapText(root, words);
  }

  @override
  void initState() {
    super.initState();
    unawaited(_seed());
  }

  Future<void> _seed() async {
    // Out of the build that mounted the world: the seed may write providers.
    await Future<void>.delayed(Duration.zero);
    if (!mounted) return;
    // One account, the demo's: everything kept per account finds it.
    store.values[ProfileRepository.profilesKey] = jsonEncode([
      const Profile(id: demoProfileId, provider: _provider, displayName: 'Yoin').toJson(),
    ]);
    store.values[ProfileRepository.activeKey] = demoProfileId;
    await widget.setup.seed?.call(this);
    if (!mounted) return;
    setState(() => _ready = true);
    final prepare = widget.setup.prepare;
    if (prepare != null) {
      await WidgetsBinding.instance.endOfFrame;
      if (!mounted) return;
      await prepare(this);
    }
    if (mounted) setState(() => _shown = true);
  }

  /// Back to the first page (a demo starting over).
  void popToHome() {
    menus.currentState?.popUntil((route) => route.isFirst);
    navigator.currentState?.popUntil((route) => route.isFirst);
  }

  @override
  void dispose() {
    container.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (!_ready) return const SizedBox.expand();
    return UncontrolledProviderScope(
      container: container,
      // No field on the phone takes the keyboard: a demo writing into one never raises it over the tip.
      child: ExcludeFocus(
        child: Opacity(
          key: _root,
          // Set up out of sight.
          opacity: _shown ? 1 : 0,
          // The phone's two navigators: the menus' over the bar, the pages' under it (the app's ▾ menu opens
          // over the window's bar, its pages under it).
          child: HeroControllerScope.none(
            child: Navigator(
              key: menus,
              onGenerateRoute: (settings) => PageRouteBuilder<void>(
                pageBuilder: (context, _, _) => BarMenuNavigator(
                  navigator: menus,
                  child: Stack(
                    fit: StackFit.expand,
                    children: [
                      HeroControllerScope.none(
                        child: Navigator(
                          key: navigator,
                          onGenerateRoute: (settings) =>
                              PageRouteBuilder<void>(pageBuilder: (context, _, _) => widget.home(context)),
                        ),
                      ),
                      if (widget.over case final over?) Builder(builder: over),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _NoUrlOpener implements UrlOpener {
  const _NoUrlOpener();

  @override
  Future<bool> open(Uri url) async => false;
}

class _NoImageShare implements ImageShare {
  const _NoImageShare();

  @override
  bool get canSave => true;

  @override
  Future<bool> share(Uint8List png, {required String fileName, String? caption}) async => false;

  @override
  Future<bool> save(Uint8List png, {required String fileName}) async => false;
}

/// Sets the world's AI up (Gemini, as a listener who added a key has it), so the page's AI controls show.
Future<void> demoAiReady(DemoWorldState world) =>
    AiSettingsStore(world.store, world.store).write(const AiSettings(geminiKey: 'demo'));

/// The demo cover [index] as an image (for a page that reads a URL).
String demoCoverUrl(int index) => DemoArtwork.url(index);

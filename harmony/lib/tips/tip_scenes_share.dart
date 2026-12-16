/// Magic links & sharing (#438) on the demo phone, both ways, on the real
/// parts (Android ui/tips/TipMagicSharingScene.kt): an album page's song
/// sheet, the Share elsewhere panel (ShareElsewhereContent over a made-up
/// search: the song.link banner, a tile per app), a tile's re-pick
/// (RepickContent), Settings › Smart assist › Magic links & sharing
/// (musicLinksPageBody) and Open in Yoin's card.
///
/// 1. Hold a song → its sheet; hold Share → the panel rises.
/// 2. The panel: song.link's one link on top, the apps' tiles below.
/// 3. A tile's Share (that app's link to the share sheet).
/// 4. A tile's Search → its re-pick; another result goes on the tile.
/// 5. Settings: QQ Music and NetEase picked as the friends' apps; the panel again, those two first.
/// 6. A friend's link copied: the clipboard card over Library, Open in Yoin, the album's page.
///
/// HarmonyOS has no Spotify account, so the tile re-picked is QQ Music's (a
/// service Yoin searches) and Spotify's tile comes from song.link.
library;

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/model/model.dart' show MediaId;
import '../data/openin/music_link.dart';
import '../data/openin/music_link_metadata.dart';
import '../data/openin/open_in_coordinator.dart';
import '../data/openin/open_in_routing.dart';
import '../data/shareelsewhere/share_elsewhere_matcher.dart';
import '../data/shareelsewhere/share_elsewhere_models.dart';
import '../openin/music_links_screen.dart';
import '../openin/open_in_card.dart';
import '../openin/open_in_strings.dart';
import '../settings/settings_components.dart';
import '../shareelsewhere/share_elsewhere_panel.dart';
import '../shareelsewhere/share_elsewhere_parts.dart';
import '../shareelsewhere/share_elsewhere_repick.dart';
import '../theme/tokens.dart';
import '../ui/component/artwork_image.dart';
import '../ui/component/component_strings.dart';
import 'demo_data.dart';
import 'demo_phone.dart';
import 'tip_demo_steps.dart';
import 'tip_scene_parts.dart';
import 'tip_scenes_library.dart' show DemoSceneState;

/// The six steps' captions (Android tip_magic_sharing_step_1…6, final copy 2026-12-03).
List<String> magicSharingSteps({required bool zh}) => zh
    ? const [
        '在歌曲菜单里长按「分享」', // tip_magic_sharing_step_1
        '上方是通用链接，下方按各平台分开展示', // tip_magic_sharing_step_2
        '点卡片上的分享，直接发这个平台的链接', // tip_magic_sharing_step_3
        '没配准时点搜索，手动换一个版本', // tip_magic_sharing_step_4
        '在智慧辅助 › 魔法链接与魔法分享置顶朋友常用应用', // tip_magic_sharing_step_5
        '复制朋友发来的链接，回 Yoin 直接打开', // tip_magic_sharing_step_6
      ]
    : const [
        "Hold Share in a song's menu", // tip_magic_sharing_step_1
        'One universal link on top, one tile per app below', // tip_magic_sharing_step_2
        "Tap Share on a tile to send that app's link", // tip_magic_sharing_step_3
        'Tap Search to pick another match on that app', // tip_magic_sharing_step_4
        "Pin friends' apps in Smart assist › Magic links & sharing", // tip_magic_sharing_step_5
        "Copy a friend's link to open it right in Yoin", // tip_magic_sharing_step_6
      ];

/// The album row the demo holds (Salt and Glass on Paper Moons).
const _sharedRow = 2;
const _demoIsrc = 'QZDEM2400302';

/// A tile's key, for the demo touch.
Key _tileKey(MusicLinkService service) => ValueKey('demo-share-tile-${service.wire}');
Key _repickRowKey(int index) => ValueKey('demo-repick-row-$index');

class MagicSharingDemo extends StatefulWidget {
  const MagicSharingDemo({super.key, required this.playing});
  final bool playing;

  @override
  State<MagicSharingDemo> createState() => _MagicSharingDemoState();
}

class _MagicSharingDemoState extends State<MagicSharingDemo> with DemoSceneState {
  int _step = 0;
  bool _sheet = false;
  bool _panel = false;
  MusicLinkService? _repick;
  MusicLinkService _repickShown = MusicLinkService.qqMusic;
  Map<MusicLinkService, ShareCandidate> _picks = const {};
  List<MusicLinkService> _friends = const [];
  bool _settings = false;
  bool _incoming = false;
  bool _card = false;
  bool _opened = false;
  final ScrollController _settingsScroll = ScrollController();
  final GlobalKey _friendsGroup = GlobalKey(debugLabel: 'demo friends group');
  late final _DemoShareSearch _search = _demoShareSearch();

  /// The words the script's touch looks for, in the phone's language.
  String _shareLabel = '';
  String _openLabel = '';

  @override
  void dispose() {
    _settingsScroll.dispose();
    super.dispose();
  }

  void _reset() => put(() {
    _step = 0;
    _sheet = false;
    _panel = false;
    _repick = null;
    _picks = const {};
    _friends = const [];
    _settings = false;
    _incoming = false;
    _card = false;
    _opened = false;
  });

  Future<void> _script(DemoFinger f) async {
    _reset();
    if (_settingsScroll.hasClients) _settingsScroll.jumpTo(0);
    await f.wait(700);
    // 1. Hold a song, then hold Share in its sheet.
    await f.moveTo('row$_sharedRow', fx: 0.45);
    await f.hold(() => put(() => _sheet = true));
    await f.wait(900);
    await f.moveToWhere((w) => w is Text && w.data == _shareLabel);
    await f.hold(
      () => put(() {
        _sheet = false;
        _panel = true;
      }),
    );
    await f.lift();
    // 2. The panel: song.link on top, a tile per app.
    put(() => _step = 1);
    await f.wait(2200);
    // 3. A tile's Share sends that app's own link.
    put(() => _step = 2);
    await f.moveToKey(_tileKey(MusicLinkService.appleMusic), fx: 0.82, fy: 0.16);
    await f.wait(250);
    await f.tap();
    await f.wait(1300);
    // 4. A tile's Search: its results, another one picked.
    put(() => _step = 3);
    await f.moveToKey(_tileKey(MusicLinkService.qqMusic), fx: 0.55, fy: 0.16);
    await f.wait(250);
    await f.tap(
      () => put(() {
        _repick = MusicLinkService.qqMusic;
        _repickShown = MusicLinkService.qqMusic;
      }),
    );
    await f.wait(1200);
    await f.moveToKey(_repickRowKey(1), fx: 0.85);
    await f.wait(250);
    await f.tap(
      () => put(() {
        final other = _search.candidates(MusicLinkService.qqMusic).elementAtOrNull(1);
        if (other != null) _picks = {..._picks, MusicLinkService.qqMusic: other};
        _repick = null;
      }),
    );
    await f.lift();
    await f.wait(1700);
    // 5. Friends' apps in Settings, then the panel with them first.
    put(() {
      _step = 4;
      _panel = false;
      _settings = true;
    });
    await f.wait(900);
    // The group's label in view, as the user would scroll it.
    final group = _friendsGroup.currentContext;
    if (group != null && group.mounted) {
      await Scrollable.ensureVisible(
        group,
        alignment: MagicSharingTipTokens.friendsGroupAlignment,
        duration: const Duration(milliseconds: MagicSharingTipTokens.settingsScrollMs),
        curve: Curves.easeInOut,
      );
    }
    await f.wait(300);
    await f.moveToKey(friendAppRowKey(MusicLinkService.qqMusic), fx: 0.85);
    await f.wait(200);
    await f.tap(() => put(() => _friends = [..._friends, MusicLinkService.qqMusic]));
    await f.wait(450);
    await f.moveToKey(friendAppRowKey(MusicLinkService.netEaseMusic), fx: 0.85);
    await f.wait(200);
    await f.tap(() => put(() => _friends = [..._friends, MusicLinkService.netEaseMusic]));
    await f.lift();
    await f.wait(1000);
    put(() {
      _settings = false;
      _panel = true;
    });
    await f.wait(2200);
    // 6. A friend's link, copied: the card, then the album in Yoin.
    put(() {
      _step = 5;
      _panel = false;
      _incoming = true;
    });
    await f.wait(700);
    put(() => _card = true);
    await f.wait(1300);
    await f.moveToWhere((w) => w is Text && w.data == _openLabel);
    await f.wait(300);
    await f.tap(
      () => put(() {
        _card = false;
        _opened = true;
      }),
    );
    await f.lift();
    await f.wait(2600);
  }

  @override
  Widget build(BuildContext context) {
    final zh = Localizations.maybeLocaleOf(context)?.languageCode == 'zh';
    _shareLabel = ComponentStrings.of(context).share;
    _openLabel = OpenInStrings.of(context).shareLabel;
    final album = demoAlbums[1];
    final state = _search.state(_friends).copyWith(picks: _picks);
    final actions = ShareElsewhereActions(
      onRepick: (s) => put(() {
        _repick = s;
        _repickShown = s;
      }),
      onPick: (s, c) => put(() => _picks = {..._picks, s: c}),
    );
    return DemoSteps(
      step: _step,
      lines: magicSharingSteps(zh: zh),
      phone: DemoPhone(
        playing: widget.playing,
        script: _script,
        child: Stack(
          children: [
            DemoAlbumPage(album: album, onLongPressRow: (_) => put(() => _sheet = true)),
            DemoSongSheet(
              open: _sheet,
              onDismiss: () => put(() => _sheet = false),
              track: demoTrack(_sharedRow, album),
              onShareLongPress: () => put(() => _panel = true),
            ),
            _DemoShareSheet(
              open: _panel,
              onDismiss: () => put(() => _panel = false),
              child: ShareStaggerScope(
                enabled: false,
                child: ShareElsewhereContent(state: state, actions: actions, bottomPadding: 12, tileKey: _tileKey),
              ),
            ),
            DemoSheet(
              open: _repick != null,
              onDismiss: () => put(() => _repick = null),
              child: RepickContent(
                key: ValueKey(_repickShown),
                service: _repickShown,
                state: state,
                onSearch: (_) {},
                onPick: (c) => put(() {
                  _picks = {..._picks, _repickShown: c};
                  _repick = null;
                }),
                onRetry: () {},
                bottomPadding: 12,
                rowKey: _repickRowKey,
              ),
            ),
            Positioned.fill(
              child: _DemoFade(
                visible: _settings,
                slide: true,
                child: _DemoMagicLinksSettings(
                  groupKey: _friendsGroup,
                  friends: _friends,
                  scroll: _settingsScroll,
                  onToggle: (s) => put(
                    () => _friends = _friends.contains(s) ? [..._friends.where((x) => x != s)] : [..._friends, s],
                  ),
                ),
              ),
            ),
            Positioned.fill(
              child: _DemoFade(
                visible: _incoming,
                child: _DemoOpenInScene(
                  card: _card,
                  opened: _opened,
                  onOpen: () => put(() {
                    _card = false;
                    _opened = true;
                  }),
                  onDismiss: () => put(() => _card = false),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// A full-height sheet on the phone as the panel's own sheet raises it (the scrim, the rise, the corners, the
/// handle inside the content).
class _DemoShareSheet extends StatelessWidget {
  const _DemoShareSheet({required this.open, required this.onDismiss, required this.child});

  final bool open;
  final VoidCallback onDismiss;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return DemoSpring(
      target: open ? 1 : 0,
      builder: (context, p) {
        final shown = p.clamp(0.0, 1.0);
        if (shown <= 0.001 && !open) return const SizedBox.shrink();
        return Stack(
          children: [
            Positioned.fill(
              child: GestureDetector(
                onTap: onDismiss,
                child: ColoredBox(color: colors.scrim.withValues(alpha: 0.32 * shown)),
              ),
            ),
            Positioned.fill(
              top: MagicSharingTipTokens.sheetTop,
              child: FractionalTranslation(
                translation: Offset(0, 1 - p),
                child: DecoratedBox(
                  decoration: ShapeDecoration(
                    color: colors.surfaceContainerLow,
                    shape: const RoundedRectangleBorder(
                      borderRadius: BorderRadius.vertical(top: Radius.circular(TipSceneTokens.sheetCorner)),
                    ),
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      const ShareSheetHandle(),
                      Expanded(child: child),
                    ],
                  ),
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}

/// A page coming in over the phone: a fade on the effects spring, and with [slide] a short slide from the end.
class _DemoFade extends StatelessWidget {
  const _DemoFade({required this.visible, required this.child, this.slide = false});

  final bool visible;
  final bool slide;
  final Widget child;

  @override
  Widget build(BuildContext context) => DemoSpring(
    target: visible ? 1 : 0,
    builder: (context, p) {
      final t = p.clamp(0.0, 1.0);
      if (t <= 0.001 && !visible) return const SizedBox.shrink();
      return IgnorePointer(
        ignoring: !visible,
        child: Opacity(
          opacity: t,
          child: FractionalTranslation(translation: Offset(slide ? (1 - p) / 3 : 0, 0), child: child),
        ),
      );
    },
  );
}

/// Settings › Smart assist › Magic links & sharing, as its page lays it out: the back arrow, the title, the page.
class _DemoMagicLinksSettings extends StatelessWidget {
  const _DemoMagicLinksSettings({
    required this.groupKey,
    required this.friends,
    required this.scroll,
    required this.onToggle,
  });

  final GlobalKey groupKey;
  final List<MusicLinkService> friends;
  final ScrollController scroll;
  final ValueChanged<MusicLinkService> onToggle;

  @override
  Widget build(BuildContext context) {
    final body = musicLinksPageBody(
      context,
      clipboardEnabled: true,
      onClipboardChanged: (_) {},
      isServiceEnabled: (_) => true,
      onServiceChanged: (_, _) {},
      friends: friends,
      onToggleFriend: onToggle,
    );
    // The friends' apps group (after the clipboard row, the services group and its note).
    const friendsIndex = 6;
    return ColoredBox(
      color: Theme.of(context).colorScheme.surface,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SizedBox(
            height: TipSceneTokens.pageTop,
            child: Align(
              alignment: AlignmentDirectional.centerStart,
              child: IconButton(onPressed: () {}, icon: const Icon(YoinSymbols.back)),
            ),
          ),
          Expanded(
            // Every row built (not a lazy list): the script finds the friends' rows before they scroll in.
            child: SingleChildScrollView(
              controller: scroll,
              physics: const NeverScrollableScrollPhysics(),
              padding: const EdgeInsets.fromLTRB(16, 8, 16, 120),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  SettingsHeadline(title: OpenInStrings.of(context).musicLinksTitle),
                  for (final (i, w) in body.indexed) i == friendsIndex ? KeyedSubtree(key: groupKey, child: w) : w,
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// A music link just copied, over Library: the Open in Yoin card while [card] (the album's cover, title and
/// artist, the account it opens on), and the album's own page once [opened].
class _DemoOpenInScene extends StatelessWidget {
  const _DemoOpenInScene({required this.card, required this.opened, required this.onOpen, required this.onDismiss});

  final bool card;
  final bool opened;
  final VoidCallback onOpen;
  final VoidCallback onDismiss;

  static final _prompt = OpenInPrompt(
    serial: 1,
    link:
        MusicLinkParser.parse(_link) ??
        const MusicLink(MusicLinkService.appleMusic, MusicLinkKind.album, '1440857781', 'us', _link),
    target: const OpenInHit('demo-b', 'Okto', MediaId.providerAppleMusic),
    metadata: MusicLinkMetadata(
      kind: MusicLinkKind.album,
      title: demoAlbums[0].name,
      artist: demoAlbums[0].artist,
      artworkUrl: DemoArtwork.url(0),
    ),
    accounts: const [
      OpenInAccountChoice(
        profileId: 'demo-b',
        displayName: 'Okto',
        provider: MediaId.providerAppleMusic,
        isCurrent: true,
        directOpen: true,
      ),
      OpenInAccountChoice(
        profileId: 'demo-a',
        displayName: 'Mira',
        provider: MediaId.providerSubsonic,
        isCurrent: false,
        directOpen: false,
      ),
    ],
  );

  static const _link = 'https://music.apple.com/us/album/harbour-lights/1440857781';

  @override
  Widget build(BuildContext context) => Stack(
    fit: StackFit.expand,
    children: [
      const DemoLibraryPage(),
      OpenInCard(prompt: card ? _prompt : null, onAccept: onOpen, onAcceptProfile: (_) => onOpen(), onDismiss: onDismiss),
      _DemoFade(
        visible: opened,
        slide: true,
        child: DemoAlbumPage(album: demoAlbums[0], onLongPressRow: (_) {}),
      ),
    ],
  );
}

/// What the panel found for the demo's song (Salt and Glass, The Lanterns, on a Subsonic server): every app
/// answered, song.link's page ready. Candidates go through [ShareElsewhereMatcher] as real results do, so the
/// badges and order are the app's.
final class _DemoShareSearch {
  _DemoShareSearch(this.subject, this.results);

  final ShareSubject subject;
  final Map<MusicLinkService, ServiceResult> results;

  List<ShareCandidate> candidates(MusicLinkService service) => switch (results[service]) {
    ServiceFound(:final candidates) => candidates,
    _ => const [],
  };

  /// The panel with [friends] first, as the session builds it.
  ShareElsewhereState state(List<MusicLinkService> friends) {
    final services = ShareElsewhereServices.forSubject(subject, MusicLinkService.values.toSet(), friends);
    return ShareElsewhereState(
      subject: subject,
      query: subject.defaultQuery,
      slots: [
        for (final s in services)
          ServiceSlot(
            s,
            results[s] ?? ServiceSearchOnWeb(ShareElsewhereServices.webSearchUrl(s, subject.defaultQuery, 'us')),
          ),
      ],
      aggregate: const AggregateReady('https://song.link/demo', 14),
      friends: friends.toSet(),
      // The apps with no search of their own (song.link's link, or "Search on …"): last, as the session lays them.
      unsearchable: {
        for (final s in services)
          if (candidates(s).every((c) => c.viaAggregate)) s,
      },
    );
  }
}

_DemoShareSearch _demoShareSearch() {
  final album = demoAlbums[1];
  final title = demoTrackTitles[_sharedRow];
  const duration = 180 + _sharedRow * 23;
  final subject = ShareSubject(
    kind: ShareKind.track,
    title: title,
    artist: album.artist,
    album: album.name,
    durationSec: duration,
    isrc: _demoIsrc,
    coverUrl: album.coverUrl,
    sourceName: 'music.home', // i18n-allow: demo server name
  );
  ShareCandidate c(
    MusicLinkService service,
    String albumName,
    int cover, {
    String? isrc,
    int seconds = duration,
    bool via = false,
  }) => ShareCandidate(
    service: service,
    kind: ShareKind.track,
    title: title,
    artist: subject.artist,
    url: 'https://example.invalid/${service.wire}/$cover',
    album: albumName,
    durationSec: seconds,
    isrc: isrc,
    artworkUrl: DemoArtwork.url(cover),
    viaAggregate: via,
  );
  ServiceFound found(List<ShareCandidate> candidates) => ServiceFound(ShareElsewhereMatcher.rank(subject, candidates));
  return _DemoShareSearch(subject, {
    MusicLinkService.appleMusic: found([c(MusicLinkService.appleMusic, album.name, 1, isrc: _demoIsrc)]),
    // No Spotify account on HarmonyOS: its link is song.link's.
    MusicLinkService.spotify: found([c(MusicLinkService.spotify, album.name, 1, via: true)]),
    MusicLinkService.qqMusic: found([
      c(MusicLinkService.qqMusic, album.name, 1),
      c(MusicLinkService.qqMusic, demoAlbums[5].name, 5, seconds: duration + 2),
    ]),
    MusicLinkService.netEaseMusic: found([c(MusicLinkService.netEaseMusic, album.name, 1)]),
    MusicLinkService.deezer: found([c(MusicLinkService.deezer, album.name, 1, isrc: _demoIsrc)]),
    MusicLinkService.tidal: found([c(MusicLinkService.tidal, album.name, 1, via: true)]),
    MusicLinkService.amazonMusic: found([c(MusicLinkService.amazonMusic, album.name, 1, via: true)]),
  });
}

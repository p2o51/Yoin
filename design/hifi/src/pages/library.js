/* Page: Library (ui/library/LibraryScreen) + its search surface + the Expanded list-detail.
   Inbox = the scrapbook of songs and pictures (components/inbox). All (no chip) = artists, albums and playlists mixed, sorted Recents. Compact 3 columns; Medium adaptive ≥ 96
   (6 columns at 800); Expanded 11 columns. With an album open on Expanded the shell column is 600 (Medium header,
   5 columns), the 24 gutter holds the drag handle, the album fills 656 in the Medium album layout.
   Search (long-press Library or the pill): full-screen M3 search, type chips All · Songs · Albums · Memories ·
   Artists (Subsonic: no scope pair, no Playlists), the "All" page laid out as Jump Back In tiles. */
const LIB_CTL = [
  { key: 'view', label: 'View', options: [['all', 'All'], ['inbox', 'Inbox'], ['playlists', 'Playlists'], ['artists', 'Artists'], ['albums', 'Albums'], ['songs', 'Songs'], ['favorites', 'Favorites']], def: 'all' },
  { key: 'layout', label: 'Layout', options: [['grid', 'Grid'], ['list', 'List']], def: 'grid' },
  { key: 'ver', label: 'Version', options: [['now', 'Now'], ['54', 'Before 0.6.5 (55)'], ['52', 'Before 0.6.5 (53)'], ['51', 'Before 0.6.5 (52)'], ['50', 'Before 0.6.5 (51)'], ['49', 'Before 0.6.5 (50)'], ['47', 'Before 0.6.5 (48)']], def: 'now' },
  { key: 'inbox', label: 'Inbox overlay', options: [['wall', 'Wall'], ['card', 'Song card'], ['menu', 'Long-press menu']], def: 'wall' },
  { key: 'sort', label: 'Sort menu', options: [['closed', 'Closed'], ['open', 'Open']], def: 'closed' },
  { key: 'scroller', label: 'Fast scroller', options: [['off', 'Hidden'], ['rest', 'Shown'], ['held', 'Dragging']], def: 'off' },
  { key: 'search', label: 'Search', options: [['off', 'Off'], ['on', '"Harbor"']], def: 'off' },
  { key: 'detail', label: 'Open album', options: [['none', 'None'], ['harbor', 'Harbor Lights']], def: 'none' },
];
const LIB_SONGS = [['Night Ferry', 'Kiri Ono', 'Harbor Lights', 'harbor', '3:31'], ['Morning Static', 'Kiri Ono', 'Harbor Lights', 'harbor', '4:05'], ['Slow Tide', 'Kiri Ono', 'Harbor Lights', 'harbor', '3:59'],
  ['灯塔', '林间', '夜航', 'yehang', '4:07'], ['回声', '林间', '夜航', 'yehang', '3:36'], ['Goodnight, Tokyo', 'The Meridians', 'Glass Orchard', 'glass', '3:44'], ['Satellites', 'The Meridians', 'Glass Orchard', 'glass', '4:20'],
  ['IV. Snowfield', 'Ada Vale', 'Northern Field Recordings', 'north', '4:37'], ['V. Aurora', 'Ada Vale', 'Northern Field Recordings', 'north', '4:29'], ['Undertow', 'Kiri Ono', 'Blue Hour', 'under', '3:12'],
  ['Midnight Radio', 'Sora Hayama', '午後のソーダ', 'soda', '3:58'], ['Slow Dance in a Fast Car', 'The Meridians', 'Velvet Hours', 'slow', '3:27']];
function libCols(size, W) { return size.cls === 'compact' ? 3 : Math.max(3, Math.floor((W - 64 + 12) / (96 + 12))); }
function libView(st, size, W) {
  const cols = libCols(size, W), v = st.view, ver = libVer(st), list = st.layout === 'list', tri = ver >= 48;
  const pick = (kind) => LIB_ALL.filter((x) => x.kind === kind);
  const page = (items) => libSort(st.sort === 'open', list) + (ver < 50 && v === 'albums' ? libSubRow(v) : '') + (list ? `<div class="lrows">${items.map((it) => libRow(it, ver)).join('')}</div>` : libGrid(items, cols, ver));
  if (v === 'playlists' && CAT.real) return page(realPlaylists());
  if (v === 'songs') {
    // the real catalogue has lengths for one album only, so its songs show in the grid, which has none
    const songs = CAT.real ? [CAT.slowtide, ...Object.values(CAT).filter((x) => x.kind === 'song' && x !== CAT.slowtide)] : LIB_SONGS.map(([t, s, , k]) => ({ t, s, k, kind: 'song' }));
    if (!list || CAT.real) return page(songs.map((x, i) => (i ? x : { ...x, cur: true, playing: tri })));
    return libSort(st.sort === 'open', true) + LIB_SONGS.map((s, i) => libSongRow(s, { cur: i === 0, note: i === 2 || i === 3, tri })).join('');
  }
  if (v === 'favorites') {
    const art = [CAT.meridians, CAT.kiri].map((a, i) => `<div class="ls">${backdrop(a, 56)}<span class="col"><span class="ls-t">${a.t}</span></span><span class="lib-mpill">${['3 albums', '4 albums'][i]}</span></div>`).join('');
    return `<div class="lib-sec">Artists</div>${art}<div class="lib-sec">Albums</div>${[CAT.glassAlbum, CAT.harbor].map(libRow).join('')}<div class="lib-sec">Songs</div>${LIB_SONGS.slice(2, 6).map((s) => libSongRow(s)).join('')}`;
  }
  return page(v === 'all' ? LIB_ALL.filter((x) => x.kind !== 'none') : pick(v.slice(0, -1)));
}
function libScreen(st, size, W, cls) {
  const sc = st.scroller !== 'off' && ['all', 'artists', 'albums'].includes(st.view) ? fastScroller(st.scroller === 'held', cls === 'compact' ? 330 : 300) : '';
  const [inbox, add] = st.view === 'inbox' ? inboxPane(libVer(st), cls !== 'compact', st.inbox) : [];
  const fab = st.view === 'playlists' ? `<div class="lib-fab">${ic('add', 24)}${loc('New playlist', '新建播放列表')}</div>` : add || '';
  return `<div class="lib">${libHeader(cls, st.view, libVer(st))}<div class="lib-body ${inbox ? 'ibx' : ''}">${inbox || libView(st, size, W)}</div>${sc}${fab}</div>`;
}
/** The search surface for "Harbor": best match, then sections as Jump Back In tiles (1×1 / 1×2 memory cards). */
function libSearch(size) {
  const W = size.cls === 'expanded' ? size.w : size.w, cols = size.cls === 'compact' ? 3 : Math.min(8, Math.max(3, Math.floor((W - 32 + 12) / 108)));
  const pad = size.cls === 'compact' ? 16 : 32, cell = (W - pad * 2 - 12 * (cols - 1)) / cols, px = Math.min(100, Math.round(cell));
  const o = { px }, sec = (t, body) => `<div class="srch-sec"><div class="srch-h"><b>${t}</b><span>Show all</span></div><div class="jbi" style="grid-template-columns:repeat(${cols},minmax(0,1fr));--cell:${cell}px">${body}</div></div>`;
  const best = `<div class="srch-best" style="${artVars('harbor')}">${backdrop(CAT.harbor, 104, memMark('solid'))}<span class="col"><small>Best match</small><b>Harbor Lights</b><span>Album · Kiri Ono · 2021</span></span></div>`;
  const songs = [jbiWide({ ...CAT.lanterns, t: 'Morning Static' }, '0:34', 'Your note', 'Static opening before the drums', o), jbiCell({ t: 'Night Ferry', s: 'Kiri Ono', k: 'harbor', kind: 'song' }, o), jbiCell({ t: 'Harbor Lights', s: 'Kiri Ono', k: 'harbor', kind: 'song' }, o), jbiCell(CAT.slowtide, o), jbiCell({ t: 'Paper Lanterns', s: 'Kiri Ono', k: 'harbor', kind: 'song' }, o)];
  const albums = [jbiWide(CAT.glassAlbum, '7.9', 'Review', 'Late train home with <mark>Harbor</mark> Lights', o), jbiCell({ ...CAT.harbor }, { px, mark: 'solid' }), jbiCell(CAT.harborMix, o)];
  return `<div class="srch"><div class="srch-bar">${ic('back', 24)}<span class="srch-q">Harbor<i class="caret"></i></span>${ic('close', 24)}</div><div class="srch-chips"><span class="chip on">All</span><span class="chip">Songs</span><span class="chip">Albums</span><span class="chip">Memories</span><span class="chip">Artists</span></div>` +
    `<div class="srch-body" style="padding:0 ${pad}px">${best}${sec('Songs', songs.join(''))}${sec('Albums', albums.join(''))}${sec('Artists', jbiCell(CAT.kiri, o))}</div></div>`;
}
function renderLib(st, size) {
  if (st.search === 'on') return libSearch(size);
  const open = st.detail !== 'none';
  if (open && size.cls === 'expanded') {
    return `${paneSplit(libScreen(st, size, 600, 'medium'), albumPane('harbor', { W: 656 }))}${barDissolve(size)}${detailBar(size, { mode: 'shell', playing: { k: NOW_PLAYING.k, s: NOW_PLAYING.s }, title: NOW_PLAYING.t })}`;
  }
  if (open) return `${albumPane('harbor', { W: size.w })}${barDissolve(size)}${detailBar(size, { playing: { k: NOW_PLAYING.k, s: NOW_PLAYING.s }, title: NOW_PLAYING.t })}`;
  const v3 = st.view === 'inbox' && libVer(st) >= 55;
  const overBar = v3 && st.inbox === 'menu' ? inboxMenuOverlay() : v3 && st.inbox === 'card' ? inboxCardOverlay() : '';
  return `${libScreen(st, size, size.w, size.cls)}${barDissolve(size)}${bottomBar({ size, active: 'library', ...(CAT.real ? { playing: NOW_PLAYING, title: NOW_PLAYING.t } : { playing: CAT.yehang, title: '灯塔' }) })}${overBar}`;
}
Proto.init({ title: 'Library', controls: LIB_CTL, scheme: (st) => (st.detail !== 'none' ? 'harbor' : CAT.real ? 'weyes' : 'yehang'), render: renderLib, shelves: true, after: (dev, st) => { dev.dataset.names = longNames(libVer(st)); libSettleChips(dev); } });

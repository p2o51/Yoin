/* Library (ui/library: LibraryScreen, LibraryFilterRow, LibraryTabChip, LibraryCollection, LibraryFastScroller), as of
   0.6.5 (53). `ver` (a number, libVer) draws the row as an older build had it.
   Header: Compact = no title: 56 search pill (surfaceContainerHighest) + the account avatar (32 in a 48 target; the
   gear only without an account), 16 from the edges with a 16 gap (before 52, M3's AppBarWithSearch: pill 8 from the
   edge, 4 gap). Medium = "Library" headlineLarge · pill · avatar, chips on their own row, 32 from the edge.
   Expanded = one row: "Library" headlineMedium · 360 pill · chips · avatar.
   Chips: Inbox Playlists Artists Albums Songs (Favorites on Subsonic), 44 tall, r 18, padding 16, labelLarge, 8 apart;
   off = surfaceContainerHigh / onSurfaceVariant, on = primary. The one on with sub-views is a split pill (r 22,
   primaryContainer): its name SemiBold › then the parts (32 tall, r 12, the one in use a primary pill with a check).
   With one on, a 44 ✕ unfolds first and the chip on leads the row (52; before, the row scrolled to it).
   Before 50: on = secondaryContainer, and the sub-views were a second row of chips under the sort row.
   No chip = All: artists (round), albums and playlists in one collection; sort row first (Recents), the grid / list
   switch at its end. Every cover stands on its backdrop shape. Grid: 16 padding, 12 / 16 gaps, titleSmall + bodySmall,
   Compact 3 columns, otherwise adaptive ≥ 96. List: 68 rows, 56 covers. */
const LIB_ALL = ['glassAlbum', 'meridians', 'rain', 'harbor', 'yehang', 'kiri', 'north', 'focus', 'soda', 'linjian', 'velvet', 'blue', 'late', 'ada', 'lowtide', 'paper', 'sora', 'sunday', 'baizhou', 'tidepool', 'postcards', 'smallhours', 'harborMix'].map((k) => CAT[k]);
const LIB_NOW = 56;
const libVer = (st) => (st.ver === 'now' ? LIB_NOW : +st.ver);
function libTabs() {
  return [['inbox', loc('Inbox', '收件箱')], ['playlists', loc('Playlists', '播放列表')], ['artists', loc('Artists', '艺术家')], ['albums', loc('Albums', '专辑')], ['songs', loc('Songs', '歌曲')],
    ...(CAT.real ? [] : [['favorites', loc('Favorites', '收藏')]])];
}
/** A view's own sub-views, the first one in use. The Inbox offers its kinds once it holds two or more. */
function libParts(view, ver) {
  const all = loc('All', '全部');
  if (view === 'albums') return [all, loc('Albums', '专辑'), loc('Singles & EPs', '单曲与 EP')];
  if (view === 'playlists') return [all, loc('By You', '你创建的')];
  if (view === 'inbox' && ver >= 51 && ver < 55) return [all, loc('Songs', '歌曲'), loc('Pictures', '图片')];
  return null;
}
function libAvatar() { return `<span class="lib-av" aria-label="Account">${shapeSvg('Cookie6Sided') || ''}<span>D</span></span>`; }
function libPill() { return `<div class="lib-pill">${ic('search', 24)}<span>${loc('Search library', '搜索资料库')}</span></div>`; }
function libChips(active, ver = LIB_NOW) {
  const on = active !== 'all', parts = ver >= 50 ? libParts(active, ver) : null;
  const tabs = libTabs(), order = on && ver >= 52 ? [...tabs.filter(([k]) => k === active), ...tabs.filter(([k]) => k !== active)] : tabs;
  const chip = ([k, l]) => (k !== active ? `<span class="chip">${l}</span>`
    : parts ? `<span class="chip on lsplit"><b>${l}</b>${ic('chevron_right', 18)}${parts.map((p, i) => `<span class="part ${i ? '' : 'in'}">${i ? '' : ic('check', 18)}${p}</span>`).join('')}</span>`
      : `<span class="chip on ${ver < 50 ? 'tonal' : ''}">${l}</span>`);
  return `<div class="lib-chips">${on ? `<span class="lib-x" aria-label="Clear filter">${ic('close', 20)}</span>` : ''}<div class="lib-row" data-lead="${ver >= 52 ? 1 : 0}"><div class="lib-run">${order.map(chip).join('')}</div></div></div>`;
}
/** Where the row rests: scrolled as far as it takes to bring the chip on into view, 24 clear of either end. */
function libSettleChips(root) { libSettle(root); document.fonts.ready.then(() => libSettle(root)); }
function libSettle(root) {
  const row = root.querySelector('.lib-row'); if (!row) return;
  const run = row.firstElementChild, on = run.querySelector('.on'), W = row.clientWidth, max = Math.max(0, run.scrollWidth - W);
  let x = 0;
  if (on && row.dataset.lead === '0') {
    const l = on.offsetLeft, end = l + Math.min(on.offsetWidth + 24, W - 24);
    if (end > W) x = end - W;
    if (l - 24 < x) x = Math.max(0, l - 24);
    x = Math.min(x, max);
  }
  run.style.transform = x ? `translateX(${-x}px)` : '';
  row.classList.toggle('from', x > 0); row.classList.toggle('to', x < max - 1);
}
function libHeader(cls, active, ver = LIB_NOW) {
  if (cls === 'compact') return `<div class="lib-head c ${ver < 52 ? 'was' : ''}"><div class="lib-band">${libPill()}${libAvatar()}</div>${libChips(active, ver)}</div>`;
  const h1 = `<h1>${loc('Library', '资料库')}</h1>`;
  if (cls === 'expanded') return `<div class="lib-head x">${h1}${libPill()}${libChips(active, ver)}${libAvatar()}</div>`;
  return `<div class="lib-head m"><div class="lib-band">${h1}${libPill()}${libAvatar()}</div>${libChips(active, ver)}</div>`;
}
function libSort(open = false, list = false) {
  const names = [loc('Recents', '最近'), 'Recently added', 'Alphabetical', 'Creator'];
  return `<div class="lib-tools"><div class="lib-sort">${names[0]}${ic('sort', 18)}${open ? `<div class="lib-menu">${names.map((s, i) => `<span>${s}${i ? '' : ic('check', 20)}</span>`).join('')}</div>` : ''}</div>${ic(list ? 'views' : 'view_list', 22)}</div>`;
}
/** Before 50: the view's sub-views as a second row of chips under the sort row. */
function libSubRow(view) { return `<div class="lib-sub">${libParts(view, 49).map((p, i) => `<span class="chip ${i ? '' : 'on tonal'}">${p}</span>`).join('')}</div>`; }
const libSubtitle = (it) => (it.kind === 'artist' ? '' : it.s || (it.kind === 'playlist' ? loc('Playlist', '播放列表') : ''));
function libTile(it, ver = LIB_NOW) {
  const sub = libSubtitle(it);
  return `<div class="lt ${it.kind === 'artist' ? 'round' : ''} ${it.cur ? 'cur' : ''}">${backdrop(it, 100, '', ver)}<span class="lt-t">${it.cur ? eqGlyph() : ''}<span class="ell">${it.t}</span></span>${sub ? `<span class="lt-s ell">${sub}</span>` : ''}</div>`;
}
function libGrid(items, cols, ver = LIB_NOW) { return `<div class="lgrid" style="grid-template-columns:repeat(${cols},minmax(0,1fr))">${items.map((it) => libTile(it, ver)).join('')}</div>`; }
function libRow(it, ver = LIB_NOW) { return `<div class="ls">${backdrop(it, 56, '', ver)}<span class="col"><span class="ls-t"><span class="ell">${it.t}</span></span>${libSubtitle(it) ? `<span class="ls-m ell">${libSubtitle(it)}</span>` : ''}</span></div>`; }
/** Songs row: 68 tall, 56 cover, titleSmall, artist + album @ 60 % (12 apart), duration; current = primary + EQ. */
function libSongRow([t, a, al, k, d], { cur = false, note = false, tri = true } = {}) {
  return `<div class="ls ${cur ? 'cur' : ''}">${backdrop({ k, kind: 'song', playing: cur && tri }, 56)}<span class="col"><span class="ls-t">${cur ? eqGlyph() : ''}<span class="ell">${t}</span>${note ? ic('note', 12, 'ls-n') : ''}</span><span class="ls-m ell">${a}<span>${al}</span></span></span><span class="ls-d num">${d}</span></div>`;
}
/** Fast scroller: 24 × 48 handle on the end edge (round start, r 4 end); held = primary + tick column + bubble. */
function fastScroller(held, top = 260) {
  const ticks = ['Today', 'This week', 'This month', 'Oct', 'Sep', 'Not opened'];
  return `<div class="fs ${held ? 'held' : ''}" style="top:${top}px"><span class="fs-h">${ic('chevron_up', 14)}${ic('chevron_down', 14)}</span>` +
    (held ? `<div class="fs-ticks">${ticks.map((t, i) => `<span class="${i === 2 ? 'on' : ''}">${t}</span>`).join('')}</div><span class="fs-bub">This month</span>` : '') + '</div>';
}

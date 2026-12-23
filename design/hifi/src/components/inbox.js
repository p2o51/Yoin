/* Library › Inbox (ui/inbox: InboxPane, InboxScrapbook). `ver` = libVer.
   51 on: a scrapbook. Days (headlineSmall + "4 things"), two lanes 4 apart, flush with the screen on a phone (adaptive
   ≥ 210 past it). Pieces lean within ±1.65° and tuck 0 / 5 / 10 under the one above; pictures are prints on white paper
   (r 4, 7 padding; dark: surfaceContainerHigh), most of them taped (56 × 18, a soft container @ 82 %), with the songs
   found in them stuck on the corner (44 round, 14 overlap, then "+n"). A song is its cover on its shape at 86 % of the
   lane over a label (r 14, surfaceContainerHigh) with its one button.
   Adding: 52 = the "+ Add" extended FAB (56, r 16, primaryContainer; 16 from the end, above the bar). 51 = no FAB: a
   dashed drop area on top with Paste, Pick pictures, Identify song and More ways. 50 = the FAB over a plain list of
   songs and links (no pictures): 64 cover, titleMedium, bodySmall, the way in and its age. */
const inboxAgo = (en, zh) => loc(`${en} ago`, `${zh}前`);
const INBOX = () => ({
  song1: { ...CAT.glassSong, from: ['waves', loc('Recognized', '听歌识曲')], ago: inboxAgo('25 min', '25 分钟'), al: CAT.glassSong.album || 'Glass Orchard' },
  song2: { ...CAT.under, from: ['add', loc('Added in Yoin', '在 Yoin 中添加')], ago: inboxAgo('3 h', '3 小时'), al: CAT.under.album || 'Undertow' },
  album: { ...CAT.blue, from: ['link', loc('Apple Music link', 'Apple Music 链接')], ago: loc('Yesterday', '昨天') },
});
const inboxMark = (it) => `<span class="ib-from">${ic(it.from[0], 13)}<span class="ell">${it.from[1]}</span><i>${it.ago}</i></span>${ic('music_note', 12)}`;
const inboxBy = (it) => (it.kind === 'album' ? `${loc('Album', '专辑')}<i>${it.s}</i>` : `${it.s}<i>${it.al}</i>`);
const inboxAddBtn = () => `<span class="ib-btn">${ic('library_add', 24)}</span>`;
function inboxSong(it, tilt, tuck = 0) {
  return `<div class="ib-piece" style="--tilt:${tilt}deg;--tuck:${tuck}px">${backdrop(it, 100)}<div class="ib-lab"><b>${it.t}</b><span class="ell ib-by">${inboxBy(it)}</span><span class="ib-line"><span class="ib-mk">${inboxMark(it)}</span>${inboxAddBtn()}</span></div></div>`;
}
function inboxPicture({ art, icon, name, ago, found, stickers, more, tape }, tilt, tuck = 0) {
  return `<div class="ib-piece pic" style="--tilt:${tilt}deg;--tuck:${tuck}px"><div class="ib-paper">${art}<span class="ib-cap">${ic(icon, 14)}<span class="ell">${name}</span><i>${ago}</i></span><span class="ib-found">${found}</span></div>` +
    `${tape ? `<span class="ib-tape" style="background:color-mix(in srgb, var(--${tape}) 82%, transparent)"></span>` : ''}<span class="ib-st">${stickers.map((k) => `<span><i></i>${cover(k)}</span>`).join('')}${more ? `<b>+${more}</b>` : ''}</span></div>`;
}
/* The pictures themselves are what someone kept, not Yoin's UI: a list of songs from another app, a photo of a sleeve. */
function inboxShotArt(songs) {
  return `<div class="ib-shot"><small>21:06</small><b>${loc('Songs for the night bus', '夜班车上循环的几首')}</b>${songs.map((s, i) => `<span><em>${i + 1}</em><span>${s.t}<i>${s.s}</i></span></span>`).join('')}</div>`;
}
function inboxPhotoArt(k) { return `<div class="ib-photo"><i></i>${cover(k)}</div>`; }
function inboxScrapbook(wide) {
  const D = INBOX(), found = (n) => loc(`${n} song${n > 1 ? 's' : ''} found`, `找到 ${n} 首`);
  const list = [CAT.lanterns, CAT.aurora, CAT.satellites];
  const shot = { art: inboxShotArt(list), icon: 'smartphone', name: loc('Screenshot', '截图'), ago: inboxAgo('8 min', '8 分钟'), found: found(3), stickers: [list[0].k, list[1].k], more: 1, tape: 'tertiaryContainer' };
  const photo = { art: inboxPhotoArt(CAT.lowtide.k), icon: 'image', name: loc('Photo', '照片'), ago: inboxAgo('2 h', '2 小时'), found: found(1), stickers: [CAT.lowtide.k], tape: 'primaryContainer' };
  // the grid fills lanes from the left: two on a phone, one per piece on a wider screen
  const a = inboxPicture(shot, -.55), b = inboxSong(D.song1, .55), c = (y) => inboxPicture(photo, .55, y), d = (y) => inboxSong(D.song2, -1.1, y);
  const lanes = (wide ? [a, b, c(), d()] : [a + c(5), b + d(5)]).map((x) => `<div>${x}</div>`).join('');
  return `<div class="ib-day"><b>${loc('Today', '今天')}</b><span>${loc('4 things', '4 样')}</span></div><div class="ib-lanes ${wide ? 'wide' : ''}">${lanes}</div>`;
}
function inboxDrop() {
  const pill = (i, en, zh, p) => `<span class="${p ? 'p' : ''}">${ic(i, 18)}${loc(en, zh)}</span>`;
  return `<div class="ib-drop"><svg><rect x=".75" y=".75" rx="28" ry="28"/></svg><b>${loc('Drop anything in here', '什么都可以丢进来')}</b><div>${pill('copy', 'Paste', '粘贴', 1)}${pill('image', 'Pick pictures', '选图片')}${pill('mic', 'Identify song', '听歌识曲')}${pill('add', 'More ways', '更多方式')}</div></div>`;
}
function inboxRows() {
  const D = INBOX();
  return [D.song1, D.song2, D.album].map((it) => `<div class="ib-row">${backdrop(it, 64)}<span class="col"><b class="ell">${it.t}</b><span class="ell ib-by">${inboxBy(it)}</span><span class="ib-mk">${inboxMark(it)}</span></span>${inboxAddBtn()}</div>`).join('');
}
function inboxPane(ver, wide) {
  const fab = ver !== 51 ? `<div class="lib-fab">${ic('add', 24)}${loc('Add', '添加')}</div>` : '';
  return [`<div class="ib">${ver < 51 ? inboxRows() : (ver === 51 ? inboxDrop() : '') + inboxScrapbook(wide)}</div>`, fab];
}

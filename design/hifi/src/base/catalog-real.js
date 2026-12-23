/* The real catalogue (?catalog=real): the owner's own library, the albums yoin-site's figures have always shown,
   with their real covers, so the website's exported frames match its older changelog entries. The covers are
   NOT in this repo: they are yoin-site's public/img/music/<key>-512.webp, read from ?covers=<url> (export.mjs
   passes the sibling yoin-site checkout; --format html inlines them). The default demo catalogue (SVG covers,
   fictional artists) stays the default, for Notion and the 200 KiB limit.
   Metadata comes from yoin-site (src/yoin-mock.src.js: titles, artists, years, the one lyric excerpt the site
   shows per song, the owner's sample notes and ratings) and, for Titanic Rising's running order and lengths,
   NetEase / QQ Music / LRCLIB (2026-11-25); released April 5, 2019. Each language gets its own demo content:
   English on ?lang=en (Weyes Blood), Chinese on ?lang=zh (伊能静 playing; the album page stays Titanic Rising,
   the one album whose tracks are on record, with the notes written in Chinese). The receipt stays English. */
const REAL = {
  // key = yoin-site's cover file name. h / h2 / c: OKLCH hues and chroma scale from yoin-site; colors: its swatches
  albums: {
    weyes: { t: 'Titanic Rising', s: 'Weyes Blood', year: 2019, h: 257, h2: 60, c: .085, colors: ['#2B4974', '#261F20', '#7D6B67', '#D4BFAC'] },
    annie: { t: '关不住', s: '伊能静', year: 2001, h: 195, h2: 15, c: .045, colors: ['#E9EDEC', '#2A171A', '#B4B8B7', '#7E7573'] },
    soda: { t: '夏 / 狂熱', s: '苏打绿', year: 2009, h: 30, h2: 55, c: .1, colors: ['#020101', '#9F5350', '#D0865F', '#4F3334'] },
    tuno: { t: '南北寻光', s: 'Tuno桐音', year: 2017, h: 190, h2: 45, c: .065, colors: ['#6B4F47', '#8B7B67', '#BAB18C', '#BEDFDF'] },
    cocteau: { t: 'Heaven or Las Vegas', s: 'Cocteau Twins', year: 1990, h: 31, h2: 299, c: .11, colors: ['#E13E28', '#4D4361', '#7F3934', '#CE6A59'] },
    sophie: { t: 'OIL OF EVERY PEARL’S UN-INSIDES', s: 'SOPHIE', year: 2018, h: 340, h2: 300, c: .075, colors: ['#735B64', '#947C8F', '#3C2F32', '#C2B6C1'] },
    ciacia: { t: '她的。發光搖擺', s: '何欣穗', year: 2002, h: 46, h2: 30, c: .11, colors: ['#A25139', '#E6804E', '#FEFDFC', '#352522'] },
  },
  // more of the library, for the pages that show many covers (useRealShelves); song = the one the site plays
  shelf: {
    nujabes: { t: 'Modal Soul', s: 'Nujabes', song: 'Music is mine', h: 29, h2: 252, c: .12, colors: ['#CE4032', '#195EA0', '#CC5F4B', '#A8CCE3'] },
    bjork: { t: 'Post', s: 'Björk', song: 'Army Of Me', h: 16, h2: 269, c: .12, colors: ['#B04250', '#1A2031', '#B490A1', '#EFF2F6'] },
    magdalena: { t: 'Imaginal Disk', s: 'Magdalena Bay', song: 'Vampire in the Corner', h: 237, h2: 50, c: .082, colors: ['#5690B4', '#E1DFE2', '#1A1A22', '#CEA38C'] },
    jbreakfast: { t: 'Jubilee', s: 'Japanese Breakfast', song: 'Be Sweet', h: 77, h2: 88, c: .108, colors: ['#BF9046', '#EEE7D0', '#DCC58D', '#6C5943'] },
    katebush: { t: 'Hounds Of Love', s: 'Kate Bush', song: 'Running Up That Hill (A Deal With God)', h: 327, h2: 332, c: .083, colors: ['#916590', '#FEFEFE', '#492738', '#CA9EC3'] },
    joni: { t: 'Blue', s: 'Joni Mitchell', song: 'Blue', h: 262, h2: 258, c: .12, colors: ['#193F76', '#001C5F', '#5375A1', '#98B1D3'] },
    anri: { t: 'Timely!!', s: '杏里', song: '悲しみがとまらない I CAN’T STOP THE LONELINESS', h: 243, h2: 180, c: .12, colors: ['#0E80C3', '#F9FAF5', '#1B2422', '#8EACBC'] },
    ringo: { t: '無罪モラトリアム', s: '椎名林檎', song: '丸ノ内サディスティック', h: 21, h2: 22, c: .04, colors: ['#826F6E', '#35292A', '#C0B0AF', '#F2F2F3'] },
    radiohead: { t: 'Amnesiac', s: 'Radiohead', song: 'Pyramid Song', h: 27, h2: 33, c: .12, colors: ['#DD2A2A', '#010000', '#923928', '#451F15'] },
  },
  songs: { weyes: 'A Lot’s Gonna Change', annie: '分裂', soda: '他夏了夏天', tuno: '当我醒来', cocteau: 'Heaven or Las Vegas', sophie: 'Immaterial', ciacia: '於是' },
  // Titanic Rising, in order, with lengths (s)
  titanic: [['A Lot’s Gonna Change', 261], ['Andromeda', 280], ['Everyday', 307], ['Something to Believe', 286], ['Titanic Rising', 96],
    ['Movies', 354], ['Mirror Forever', 306], ['Wild Time', 369], ['Picture Me Better', 222], ['Nearer to Thee', 66]],
};
const realM = (m, t, k) => ({ m, t, k });
const REAL_LANG = {
  en: {
    np: { title: 'A Lot’s Gonna Change', k: 'weyes', rating: 9.2, fmt: 'FLAC', pos: 49, dur: 261 },
    lyrics: { cur: 1, lines: ['If I could go back to a time before now', 'Before I ever fell down', 'Go back to a time when I was just a girl', 'When I had the whole world'] },
    notes: [
      { at: 8, segs: ['Lights off for the piano intro'] },
      { at: 44, segs: ['Plays like the other half of ', realM('song', 'Andromeda', 'weyes')], sub: [{ b: 'strings' }, ' come in right after'] },
      { at: 102, segs: ['The chorus I wait for'] },
      { at: 148, segs: ['Strings swell, headphones on — same night as ', realM('album', 'Heaven or Las Vegas', 'cocteau')] },
      { at: null, segs: ['Pairs with ', realM('album', 'OIL OF EVERY PEARL’S UN-INSIDES', 'sophie'), ' on a long drive'] },
    ],
    playing: { t: 'A Lot’s Gonna Change', s: 'Weyes Blood', k: 'weyes' }, cur: 0,
    last: ['Today', '02:44'], review: ['Headphones on, volume up', 'Yesterday'],
    stickies: [['Best with headphones, late at night.'], ['Side B starts at ', realM('song', 'Movies', 'weyes'), ' — the slow half']],
    clusterNotes: [[['0:08', ['Lights off for the piano intro']]], [['0:40', ['the ', { b: 'harp' }, ' under the second verse']]], [['0:12', ['Feels like a sunny afternoon']], ['1:01', ['Turn it up here']], ['1:26', ['My favourite line on the album']]]],
    mentions: [
      { k: 'cocteau', t: 'Heaven or Las Vegas', kind: 'Note', at: '0:42', when: '8 minutes ago', text: ['Same late-night feeling as ', 'Titanic Rising'] },
      { k: 'sophie', t: 'Immaterial', kind: 'Note', at: '1:55', when: '2 days ago', text: ['Right after ', 'Titanic Rising', ', the whole thing'] },
      { k: 'annie', t: '关不住', kind: 'Album note', when: '3 days ago', text: ['Sunday mornings, with ', 'Titanic Rising'] },
    ],
  },
  zh: {
    np: { title: '分裂', k: 'annie', rating: 8.7, fmt: 'FLAC', pos: 36, dur: 228 },
    lyrics: { cur: 2, lines: ['我想往前也想后退所以随便', '每多说一遍抱歉', '就多抽一根烟', '我拿起你的照片'] },
    notes: [
      { at: 25, segs: ['人声离耳朵很近'] },
      { at: 33, segs: ['听完接着放 ', realM('song', '他夏了夏天', 'soda')], sub: [{ b: '副歌' }, '一样是往前又往后'] },
      { at: 47, segs: ['每次都会跟着唱这句'] },
      { at: 77, segs: ['副歌前的那一拍停顿，像 ', realM('song', '於是', 'ciacia'), ' 里的那口烟'] },
      { at: null, segs: ['长途开车的时候配 ', realM('album', '南北寻光', 'tuno')] },
    ],
    playing: { t: '分裂', s: '伊能静', k: 'annie' }, cur: -1,
    last: ['今天', '02:44'], review: ['戴上耳机，音量调大', '昨天'],
    stickies: [['深夜戴耳机听最好。'], ['B 面从 ', realM('song', 'Movies', 'weyes'), ' 开始，慢下来的那一半']],
    clusterNotes: [[['0:08', ['前奏的钢琴，适合关灯听']]], [['0:40', ['第二段主歌下面的', { b: '竖琴' }]]], [['0:12', ['像一个晴朗的午后']], ['1:01', ['这里开大声']], ['1:26', ['整张专辑最喜欢的一句']]]],
    mentions: [
      { k: 'annie', t: '分裂', kind: 'Note', at: '0:47', when: '8 minutes ago', text: ['听完 ', 'Titanic Rising', '，接着放这首'] },
      { k: 'soda', t: '他夏了夏天', kind: 'Note', at: '1:13', when: '2 days ago', text: ['和 ', 'Titanic Rising', ' 一样适合闷热的午后'] },
      { k: 'tuno', t: '南北寻光', kind: 'Album note', when: '3 days ago', text: ['长途开车：先放这张，再放 ', 'Titanic Rising'] },
    ],
  },
};
/** Swaps the demo data for the real catalogue, in place (the pages' data are consts). Called once by Proto.init. */
function useRealCatalog(lang, base) {
  const L = REAL_LANG[lang === 'zh' ? 'zh' : 'en'], A = REAL.albums;
  for (const [k, a] of Object.entries(A)) {
    COVER_IMG[k] = `${base}${k}-512.webp`;
    ART[k] = { base: a.colors[0], acc: a.colors[3], seed: k };
    SEEDS[k] = { name: a.t, h: a.h, c: Math.min(.14, a.c * 1.35), s: a.h, sc: .04, t: a.h2, tc: .08, n: Math.min(.024, a.c * .22) };
  }
  const al = (k) => ({ t: A[k].t, s: A[k].s, k, kind: 'album' });
  Object.assign(NOW_PLAYING, L.playing);
  if (typeof NP_TRACKS !== 'undefined') {
    const a = A[L.np.k];
    NP_TRACKS.glass = { title: L.np.title, album: al(L.np.k), artist: a.s, rating: L.np.rating, fmt: L.np.fmt, pos: L.np.pos, dur: L.np.dur, from: a.t };
  }
  if (typeof LYRICS !== 'undefined') { LYRICS.glass = L.lyrics; LYRIC_TR.glass = []; }
  if (typeof NOTES !== 'undefined') NOTES.splice(0, NOTES.length, ...L.notes);
  if (typeof ALBUMS !== 'undefined') {
    const tr = REAL.titanic.map(([t, s], i) => [t, `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`, [0, 1, 2].includes(i) ? 'n' : '']);
    // album score 8.4; three tracks rated (A Lot’s Gonna Change 9.2, Andromeda 7.6, Everyday 8.6)
    ALBUMS.harbor = { a: al('weyes'), year: 2019, date: [2019, 4, 5], kind: 'album', score: '8.4', rated: [1, 1, 1, 0, 0, 0, 0, 0, 0, 0], last: L.last, review: L.review,
      tracks: tr, bands: [[257, .09, 3], [25, .02, 2], [35, .03, 2], [60, .05, 1], [250, .06, 2]], cur: L.cur, liked: [0] };
  }
  if (typeof SCRAP !== 'undefined') {
    const n = L.clusterNotes;
    SCRAP.harbor = {
      credits: [['Label', '厂牌', 'Sub Pop', 'Sub Pop'], ['Producer', '制作', 'Jonathan Rado, Natalie Mering', 'Jonathan Rado、Natalie Mering']],
      about: [
        'Recorded mostly analog with Jonathan Rado in Los Angeles, Titanic Rising frames Natalie Mering’s classic studio chamber pop around sweeping strings, piano ballads, and an understated eye on modern longing.',
        '由 Natalie Mering 与制作人 Jonathan Rado 主要以模拟录音室设备录制完成，《Titanic Rising》以弦乐铺陈、钢琴叙事曲与复古软摇滚音色织出宏大而克制的当代抒情专辑。',
      ],
      stickies: L.stickies,
      clusters: [
        { n: '01', t: 'A Lot’s Gonna Change', d: '4:21', plays: 6, score: '9.2', best: true, liked: true, notes: n[0] },
        { n: '02', t: 'Andromeda', d: '4:40', plays: 4, score: '7.6', notes: n[1] },
        { n: '03', t: 'Everyday', d: '5:07', plays: 14, score: '8.6', notes: n[2], more: 1 },
      ],
      tags: [],
      receipt: [['Plays in Yoin', '24'], ['Days since first play', '512'], ['Last played', 'Today'], ['Rated', '3 / 10'], ['Notes', '8'], ['Asked', '0']],
      mentions: L.mentions,
    };
  }
}

/* A backdrop's base colour as the app tones it (ExpressiveBackdropPalette.toneBackdropBase): saturation × .82 in
   .18–.78, lightness × .72 + .12 in .24–.62. */
function toneBase(hex) { return hslCss(...toHsl(hex), (s, l) => [clamp(s * .82, .18, .78), clamp(l * .72 + .12, .24, .62)]); }
/** The accent (toneBackdropAccent) off the first light swatch near the base's hue; without one, the base lifted. */
function toneAcc(hex, colors) {
  const [h] = toHsl(hex), near = colors.find((c) => { const [a, s, l] = toHsl(c), d = Math.abs(a - h) % 360; return l > .45 && l < .9 && s > .15 && Math.min(d, 360 - d) < 40; });
  return hslCss(...toHsl(near || hex), (s, l) => [clamp(s * 1.08, .24, .92), clamp(l + (near ? .14 : .3), .36, .82)]);
}
const clamp = (v, a, z) => Math.min(z, Math.max(a, v));
const hslCss = (h, s, l, tone) => { const [a, b] = tone(s, l); return `hsl(${Math.round(h)} ${Math.round(a * 100)}% ${Math.round(b * 100)}%)`; };
function toHsl(hex) {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255), hi = Math.max(r, g, b), lo = Math.min(r, g, b), d = hi - lo, l = (hi + lo) / 2;
  const s = d ? d / (1 - Math.abs(2 * l - 1)) : 0, h = !d ? 0 : hi === r ? ((g - b) / d + 6) % 6 : hi === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return [h * 60, s, l];
}
/** The pages full of covers (Library, Home): every entry of CAT becomes one of the real albums or its song. No real
    artist portraits or playlists are on record, so those entries become albums and songs too. */
function useRealShelves(base) {
  const all = { ...REAL.albums, ...REAL.shelf };
  for (const [k, a] of Object.entries(REAL.shelf)) {
    COVER_IMG[k] = `${base}${k}-512.webp`; ART[k] = { acc: a.colors[3], seed: k };
    SEEDS[k] = { name: a.t, h: a.h, c: Math.min(.14, a.c * 1.35), s: a.h, sc: .04, t: a.h2, tc: .08, n: Math.min(.024, a.c * .22) };
  }
  const seedOf = { annie: 3, soda: 1 }; // white or black leads these covers: the app's seed pass skips those swatches
  for (const [k, a] of Object.entries(all)) { const seed = a.colors[seedOf[k] || 0]; ART[k].base = toneBase(seed); ART[k].acc = toneAcc(seed, a.colors); }
  const put = (key, k, kind) => { Object.assign(CAT[key], { t: kind === 'song' ? REAL.songs[k] || all[k].song : all[k].t, s: all[k].s, k, kind, album: all[k].t }); };
  const albums = ['weyes', 'cocteau', 'nujabes', 'ciacia', 'bjork', 'soda', 'magdalena', 'annie', 'jbreakfast', 'katebush', 'tuno', 'joni', 'anri', 'ringo', 'radiohead', 'sophie'];
  const slots = ['glassAlbum', 'meridians', 'rain', 'harbor', 'yehang', 'kiri', 'north', 'focus', 'soda', 'linjian', 'velvet', 'blue', 'late', 'ada', 'lowtide', 'paper'];
  slots.forEach((c, i) => put(c, albums[i], 'album'));
  [['slowtide', 'weyes'], ['under', 'bjork'], ['aurora', 'cocteau'], ['glassSong', 'magdalena'], ['satellites', 'joni'], ['huisheng', 'annie'], ['lanterns', 'katebush'], ['slowdance', 'nujabes'], ['snow', 'tuno'], ['harborMix', 'jbreakfast']].forEach(([c, k]) => put(c, k, 'song'));
  for (const c of ['sora', 'sunday', 'baizhou', 'tidepool', 'postcards', 'smallhours']) CAT[c].kind = 'none';
  CAT.real = true;
}
/** Six playlists for Library › Playlists under --catalog real: three with real covers and three coverless
    (covering all three LetterCover tones in both English and Chinese). */
function realPlaylists() {
  return [
    { t: loc('Late Night', '夜间漫步'), kind: 'playlist', noCover: true },
    { t: loc('Dream Pop', '梦幻流行'), k: 'cocteau', kind: 'playlist' },
    { t: loc('Morning Run', '清晨慢跑'), kind: 'playlist', noCover: true },
    { t: loc('Rainy Bus', '雨天通勤'), k: 'nujabes', kind: 'playlist' },
    { t: loc('Quiet Hours', '独处时刻'), kind: 'playlist', noCover: true },
    { t: loc('Golden Hour', '日落时分'), k: 'jbreakfast', kind: 'playlist' },
  ];
}

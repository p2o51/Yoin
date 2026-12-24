// The system as far as playback sees it, on a clock the tests turn: AVPlayer, the native Sing player and what the two
// of them sound like together. The players' habits (how late a start is, how far off a seek lands) are the ones
// measured on a MateBook.

// ---- time ----

let time = 1000;
let serial = 0;
const timers = new Map();
export const clock = () => time;
globalThis.setTimeout = (f, ms = 0) => (timers.set(++serial, { at: time + Math.max(0, ms), f }), serial);
globalThis.setInterval = (f, ms) => (timers.set(++serial, { at: time + ms, f, every: ms }), serial);
globalThis.clearTimeout = globalThis.clearInterval = (id) => void timers.delete(id);
Date.now = () => Math.floor(time);
const settle = async () => {
  for (let i = 0; i < 30; i++) await Promise.resolve();
};

/** Lets `ms` go by; what is heard is written down every ms. */
export async function pass(ms) {
  const end = time + ms;
  await settle();
  while (time < end) {
    for (;;) {
      const due = [...timers].filter(([, t]) => t.at <= time).sort((a, b) => a[1].at - b[1].at || a[0] - b[0])[0];
      if (due === undefined) break;
      const [id, t] = due;
      if (t.every === undefined) timers.delete(id);
      else t.at += t.every;
      t.f();
      await settle();
    }
    listen();
    time += 1;
  }
}

/** Runs until `done()`, for `most` ms at most. */
export async function until(done, most = 20000) {
  const end = time + most;
  while (!done()) {
    if (time >= end) throw new Error(`never happened: ${done}`);
    await pass(5);
  }
}

// ---- what is heard ----

const speakers = new Set();
/** Per ms: every audible player's place in its song, its level and its vocals' level. */
export const heard = [];
function listen() {
  heard.push({
    at: time,
    parts: [...speakers].map((s) => s.sound()).filter((s) => s !== null && s.level > 0.001),
  });
}

// ---- the players' habits, to be set by a test ----

export const habits = {
  /** ms from play() to the sound, one after another. */
  starts: [17, 24, 12, 38, 11, 29],
  /** ms the sound is ahead of the place sought: always, or one after another. */
  seekError: 45,
  openMs: 40,
  singOpenMs: 600,
  /** Addresses that can't be played. */
  broken: new Set(),
  /** ... by the Sing player. */
  singBroken: new Set(),
  songMs: 200000,
  /** ms until a seek is done (a FLAC's first: over 500). */
  seekMs: 50,
  /** So many players, once told to play, never do. */
  hanging: 0,
  skew: () => 0,
  /** ms from pause() until a player says so; it sounds till then (20 to 55 measured). */
  pauseMs: 10,
  singPauseMs: 0,
  /** ms for which a Sing player that was sent elsewhere still gives the line of the place before (it shouldn't). */
  staleMs: 0,
  /** ms until what happened to a Sing player is known. */
  sayMs: 1,
};
let started = 0;
let sought = 0;
/** `hung`: so many normal players were sent somewhere twice before they ever played. */
export const made = { av: [], sing: [], hung: 0 };

class FakeAv {
  state = 'idle';
  audioEffectMode = 0;
  effects = [];
  volume = 1;
  handlers = {};
  place = 0; // while it stands
  line = 0; // while it plays: place less time
  playingFrom = 0;
  #url = '';
  #token = 0;
  constructor() {
    made.av.push(this);
    speakers.add(this);
  }
  on(name, f) {
    this.handlers[name] = f;
  }
  off() {}
  #go(state, after = 0) {
    const token = this.#token;
    return new Promise((done) =>
      setTimeout(() => {
        if (token !== this.#token) return done();
        this.state = state;
        this.handlers.stateChange?.(state, 1);
        done();
      }, after));
  }
  get url() {
    return this.#url;
  }
  set url(url) {
    this.#url = url;
    this.place = this.origin = 0;
    this.hangs = this.soughtFirst = false;
    this.#go('initialized', 1);
  }
  set fdSrc(source) {
    this.url = `fd:${source.fd}`;
  }
  async setMediaSource(source) {
    this.url = source.url;
  }
  async prepare() {
    if (habits.broken.has(this.#url)) {
      this.state = 'error';
      setTimeout(() => this.handlers.error?.({ code: 5400103, message: 'I/O error' }), 5);
      throw { code: 5400103, message: 'I/O error' };
    }
    await this.#go('prepared', habits.openMs);
  }
  get duration() {
    return habits.songMs;
  }
  async play() {
    if (this.hangs) return;
    if (this.state !== 'paused' && habits.hanging > 0) {
      habits.hanging--;
      return;
    }
    if (this.state === 'completed' && !this.moved) this.place = this.origin = 0;
    this.moved = false;
    const start = habits.starts[started++ % habits.starts.length];
    this.playingFrom = time;
    this.line = this.place - time - start;
    await this.#go('playing', 8);
    const token = this.#token;
    this.#end(token);
  }
  #end(token) {
    setTimeout(() => {
      if (token !== this.#token || this.state !== 'playing') return;
      if (this.line + time < this.duration) return this.#end(token);
      this.place = this.duration;
      this.#go('completed');
    }, Math.max(1, this.duration - this.line - time));
  }
  async pause() {
    this.place = Math.max(this.place, this.line + time);
    this.#token++;
    await this.#go('paused', habits.pauseMs);
  }
  seek(ms) {
    const playing = this.state === 'playing';
    this.moved = this.state === 'completed';
    // Sought twice before it ever played, a FLAC stays silent for good.
    if (this.state === 'prepared' && this.soughtFirst) {
      this.hangs = true;
      made.hung++;
    }
    this.soughtFirst = this.state === 'prepared';
    const off = habits.seekError;
    const target = ms === 0 ? 0 : ms + (Array.isArray(off) ? off[sought++ % off.length] : off);
    this.origin = ms;
    this.place = target;
    if (playing) {
      this.playingFrom = time;
      this.line = target - time - 60;
    }
    setTimeout(() => this.handlers.seekDone?.(ms), habits.seekMs);
  }
  async reset() {
    this.#token++;
    await this.#go('idle', 5);
  }
  async release() {
    this.#token++;
    this.state = 'released';
    speakers.delete(this);
  }
  setVolume(volume) {
    this.volume = volume;
  }
  getPlaybackPosition() {
    if (this.state !== 'playing') return Math.floor(this.place);
    // Ahead at first, till the sound has reached the output.
    const early = time - this.playingFrom < 200 ? 135 : 0;
    return Math.floor(Math.max(0, this.line + time + early));
  }
  get currentTime() {
    return this.getPlaybackPosition();
  }
  async getTrackDescription() {
    return [];
  }
  sound() {
    const at = this.line + time;
    if (this.state !== 'playing' || at < 0) return null;
    return { by: 'normal', url: this.#url, place: at - habits.skew(this.origin), level: this.volume, vocals: 1 };
  }
}

// The native player (cpp/sing/player.h): events by number.
const E = { prepared: 0, playing: 1, paused: 2, completed: 3, time: 4, seekDone: 5, vocals: 10, error: 11, joined: 12, skew: 13 };
export class FakeSing {
  constructor(source, onEvent) {
    made.sing.push(this);
    speakers.add(this);
    this.source = source;
    this.url = source.url ?? `fd:${source.fd}`;
    this.onEvent = onEvent;
    this.held = source.held;
    this.place = source.startMs;
    this.origin = source.originMs;
    this.gain = source.vocalGain;
    this.volume = 1;
    this.fades = { level: 1, to: 1, from: 0, ms: 0 };
    this.calls = [];
    this.playing = false;
    this.open = true;
    this.fill(this.place);
    setTimeout(() => {
      this.fill(this.place);
      if (habits.singBroken.has(this.url)) this.emit(E.error, -5, 0, 'open');
      else {
        this.ready = true;
        this.emit(E.prepared, habits.songMs);
        if (this.wanted) this.start();
      }
    }, habits.singOpenMs);
  }
  emit(event, a = 0, b = 0, text = '') {
    setTimeout(() => this.open && this.onEvent(event, a, b, text), habits.sayMs);
  }
  /** Decoding starts at `from`: 7 times as fast as it plays, 6 s ahead, or as far as the place it is to join at. */
  fill(from) {
    this.feed = { from, to: from, at: time };
  }
  filled() {
    const f = this.feed;
    const to = this.ready ? f.to + (time - f.at) * 7 : f.to;
    f.to = this.order ? to : Math.min(to, Math.max(f.to, f.from + 6000));
    f.at = time;
    return f;
  }
  /** Held, and told where the normal player is: joins it as soon as that place is prepared, without being asked again. */
  tryJoin() {
    if (!this.order || !this.held || !this.playing || time < this.lineFrom) return;
    const place = this.order.line + time + 80;
    const { from, to } = this.filled();
    if (place < from || place + 300 > to) return;
    this.held = false;
    this.place = place;
    this.from = time + 80;
    this.lineFrom = time + 300;
    this.fades = { level: 0, to: 1, from: time + 80, ms: this.order.fadeMs };
    this.order = null;
    this.emit(E.joined, 80);
  }
  at() {
    if (!this.playing || this.held) return this.place;
    const since = time - this.from;
    const gone = Math.max(0, since);
    const moved = Math.sign(this.moving ?? 0) * Math.min(Math.abs(this.moving ?? 0), gone * 0.0035);
    return this.place + gone + moved + this.slid();
  }
  /** Of a slide, so much is done: 11 ms at a time, 90 ms from one to the next. */
  slid() {
    const { by, from } = this.slide ?? { by: 0, from: 0 };
    if (time < from) return 0;
    return Math.sign(by) * Math.min(Math.abs(by), 11 * (1 + Math.floor((time - from) / 90)));
  }
  /** What is left of a shift, and of a slide. */
  toGo() {
    const gone = Math.max(0, time - this.from);
    const moving = this.moving ?? 0;
    return Math.sign(moving) * Math.max(0, Math.abs(moving) - gone * 0.0035) + (this.slide?.by ?? 0) - this.slid();
  }
  rebase() {
    const at = this.at();
    if (this.playing && !this.held) {
      const slid = this.slid();
      this.moving = (this.moving ?? 0) - (at - this.place - slid - Math.max(0, time - this.from));
      if (this.slide) this.slide = { by: this.slide.by - slid, from: Math.max(this.slide.from, time) };
    }
    this.place = at;
    this.from = Math.max(time, this.from ?? 0);
  }
  /** Nothing more comes in for so long: silence, no line, and then it goes on from there. */
  runDry(ms) {
    this.rebase();
    this.from = this.lineFrom = time + ms;
    if (this.slide) this.slide.from = time + ms;
  }
  start() {
    this.playing = true;
    this.from = time + (this.held ? 0 : 60);
    this.lineFrom = time + 300;
    this.emit(E.playing);
    this.watch();
  }
  watch() {
    const token = (this.token = (this.token ?? 0) + 1);
    const look = () => {
      if (token !== this.token || !this.playing || !this.open) return;
      if (!this.held && this.at() >= habits.songMs) {
        this.playing = false;
        this.place = habits.songMs;
        this.emit(E.completed);
        return;
      }
      this.tryJoin();
      setTimeout(look, 5);
    };
    look();
  }
  sound() {
    if (!this.playing || this.held || time < this.from) return null;
    const f = this.fades;
    const t = f.ms > 0 ? Math.min(1, Math.max(0, (time - f.from) / f.ms)) : 1;
    return {
      sliding: Math.abs(this.slide?.by ?? 0) > 0, //
      by: 'sing', url: this.url, place: this.at() - habits.skew(this.origin), level: this.volume * (f.level + (f.to - f.level) * t),
      vocals: this.gain, //
    };
  }
}

const sing = {
  isSupported: async () => true,
  open: (source, onEvent) => new FakeSing(source, onEvent),
  play(p) {
    p.calls.push('play');
    p.wanted = true;
    if (p.ready && !p.playing) {
      if (p.place >= habits.songMs) p.place = p.origin = 0;
      p.start();
    }
  },
  pause(p) {
    p.wanted = false;
    const halt = () => {
      if (!p.playing || p.wanted) return;
      p.rebase();
      p.playing = false;
      p.emit(E.paused);
    };
    habits.singPauseMs > 0 ? setTimeout(halt, habits.singPauseMs) : halt();
  },
  seek(p, ms, origin = ms) {
    p.calls.push(`seek ${ms}`);
    p.stale = { line: sing.line(p), to: time + habits.staleMs };
    p.origin = origin;
    p.place = ms;
    p.moving = 0;
    p.slide = undefined;
    p.from = time + 80;
    p.lineFrom = time + 380;
    p.order = null;
    p.fill(ms);
    setTimeout(() => p.emit(E.seekDone, ms), 80);
  },
  setVolume: (p, volume) => void (p.volume = volume),
  cutIn: (p, gain) => (p.calls.push(`cutIn ${gain}`), (p.gain = gain)),
  cutOut: (p) => (p.calls.push('cutOut'), (p.gain = 1)),
  setVocalGain: (p, gain) => (p.calls.push(`gain ${gain}`), (p.gain = gain)),
  // The place joined is some way off still: what is heard till then is the normal player, just before it.
  position: (p) => Math.floor(p.at() - (p.playing && !p.held && p.fades.ms > 0 ? Math.max(0, p.from - time) : 0)),
  duration: () => habits.songMs,
  close: async (p) => {
    p.open = false;
    p.playing = false;
    p.closed = true;
    speakers.delete(p);
  },
  join(p, line, fadeMs) {
    p.filled();
    p.order = Number.isNaN(line) ? null : { line, fadeMs };
    p.tryJoin();
  },
  letGo: (p) => void (p.held = false),
  fade: (p, level, ms) => void (p.fades = { level: p.fades.to, to: level, from: time + 90, ms }),
  shift(p, ms) {
    p.calls.push(`shift ${ms.toFixed(1)}`);
    p.rebase();
    p.moving = (p.moving ?? 0) + ms;
  },
  slide(p, ms) {
    p.calls.push(`slide ${ms.toFixed(1)}`);
    p.rebase();
    p.slide = { by: (p.slide?.by ?? 0) + ms + (p.moving ?? 0), from: time + 20 };
    p.moving = 0;
  },
  settled: (p) => Math.abs(p.toGo()) < 0.03,
  // A file whose times depend on where it was entered: every player's `place` is then the time it says, `skew(origin)`
  // more than the sound's own.
  askSkew: (p, ms) => p.emit(E.skew, ms, Math.round((habits.skew(ms) - habits.skew(p.origin)) * 1000)),
  measure: () => {},
  line: (p) => time < (p.stale?.to ?? 0) ? p.stale.line : (p.playing && !p.held && time > p.lineFrom ? p.at() + p.toGo() - time : NaN),
};
export default sing;

/** The system pauses or ducks a player: `who` is a FakeAv or a FakeSing. */
export function interrupt(who, force, hint) {
  if (who instanceof FakeAv) {
    who.handlers.audioInterrupt?.({ eventType: 0, forceType: force, hintType: hint });
  } else {
    who.emit(8, force, hint);
    if (force === 0 && who.playing) {
      who.rebase();
      who.playing = false;
      who.emit(E.paused);
    }
  }
}
export const events = E;

// ---- the kits ----

/** Every line of the system log, as it would read. */
export const logged = [];
const log = (_domain, _tag, format, ...args) => void logged.push(format.replaceAll(/%\{\w+\}\w/g, () => `${args.shift()}`));
export const hilog = { info: log, warn: log, error: log };
export const deviceInfo = { sdkApiVersion: 26 };
export const systemDateTime = { TimeType: { ACTIVE: 1 }, getUptime: () => time * 1e6 };
export const fileIo = {
  OpenMode: { READ_ONLY: 0 },
  openSync: (path) => ({ fd: path }),
  closeSync() {},
};
export const media = {
  createAVPlayer: async () => new FakeAv(),
  createMediaSourceWithUrl: (url) => ({ url }),
  SeekMode: { SEEK_CLOSEST: 2 },
  MediaDescriptionKey: {},
  MediaType: {},
  BufferingInfoType: { BUFFERING_START: 1, BUFFERING_END: 2 },
};
export const audio = {
  StreamUsage: { STREAM_USAGE_MUSIC: 1 },
  InterruptForceType: { INTERRUPT_FORCE: 0, INTERRUPT_SHARE: 1 },
  InterruptType: { INTERRUPT_TYPE_BEGIN: 1, INTERRUPT_TYPE_END: 2 },
  InterruptHint: {
    INTERRUPT_HINT_NONE: 0, INTERRUPT_HINT_RESUME: 1, INTERRUPT_HINT_PAUSE: 2, INTERRUPT_HINT_STOP: 3,
    INTERRUPT_HINT_DUCK: 4, INTERRUPT_HINT_UNDUCK: 5, //
  },
  AudioEffectMode: { EFFECT_NONE: 0, EFFECT_DEFAULT: 1 },
  AudioStreamDeviceChangeReason: { REASON_OLD_DEVICE_UNAVAILABLE: 2 },
};

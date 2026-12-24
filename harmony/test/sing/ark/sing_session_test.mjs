// Sing in the real PlaybackEngine, on the players of system.mjs: `node sing_session_test.mjs CASE`, from harmony/.
import assert from 'node:assert/strict';
import { app } from './hooks.mjs';
import * as system from './system.mjs';

const { habits, heard, interrupt, made, pass, until } = system;
const { PlaybackEngine } = await import(app('playback/PlaybackEngine.ets'));
const { QueueItem } = await import(app('playback/QueueItem.ets'));
const { EnginePlayers } = await import(app('playback/EnginePlayer.ets'));

const LEVEL = 0.12;

function song(id, more = {}) {
  const item = new QueueItem();
  return Object.assign(item, { id, entryId: id, uri: `http://server/${id}`, durationMs: habits.songMs }, more);
}

class Rig {
  states = [];
  traces = [];
  constructor() {
    this.engine = new PlaybackEngine();
    this.engine.addListener((s) => (this.last = s));
    this.engine.addTraceListener((line, detail) => this.traces.push(`${line} ${detail}`));
    this.engine.sing.addListener((s) => this.states.push(s));
  }
  get sing() {
    return this.engine.sing.current();
  }
  /** Lets `done` happen; meanwhile the place reported (the lyrics go by it) moves with the clock. */
  async watching(done) {
    let last = null;
    const timer = setInterval(() => {
      const next = { at: system.clock(), place: this.engine.snapshot().positionMs };
      if (last !== null) {
        const off = next.place - last.place - (next.at - last.at);
        assert.ok(Math.abs(off) < 150, `the place reported jumped by ${off} ms`);
      }
      last = next;
    }, 20);
    await done;
    clearInterval(timer);
  }
  get player() {
    return made.sing.at(-1);
  }
  async start(items = [song('a'), song('b')], { repeat = 'all', at = 30000, play = true } = {}) {
    assert.equal(await this.engine.equipSing('/cache'), true);
    this.engine.setQueue(items, 0, at, play, repeat, false, 1);
    await pass(1500);
  }
  async on() {
    this.engine.sing.set(true, LEVEL);
    await until(() => this.sing.state === 'on');
    await pass(1200);
  }
  async off() {
    const p = this.player;
    this.engine.sing.set(false, LEVEL);
    await until(() => p.closed, 40000);
    await pass(300);
  }
}

/** From `from` on, the song is heard all the time, once, and goes on evenly; answers how far apart two ever were. */
function seamless(from, { level = 1, gap = 0 } = {}) {
  let apart = 0;
  let last = null;
  let silent = 0;
  for (const { at, parts } of heard) {
    if (at < from) continue;
    if (parts.length === 0) {
      silent++;
      assert.ok(silent <= gap, `silent at ${at - from} ms`);
      last = null;
      continue;
    }
    silent = 0;
    const total = parts.reduce((sum, p) => sum + p.level, 0);
    assert.ok(Math.abs(total - level) < level * 0.17, `${total} loud at ${at - from} ms`);
    if (parts.length > 1) apart = Math.max(apart, Math.abs(parts[0].place - parts[1].place));
    const lead = parts.reduce((a, b) => (b.level > a.level ? b : a));
    if (last !== null && last.url === lead.url) {
      // Sliding, the song leaves out some ms at a time.
      const most = lead.sliding ? 15 : 2.5;
      assert.ok(Math.abs(lead.place - last.place - 1) < most, `jumped by ${lead.place - last.place - 1} ms`);
    }
    last = lead;
  }
  assert.ok(apart < 2.5, `${apart} ms apart`);
  return apart;
}
const parts = () => heard.at(-1).parts;

/** The most of the song that was left out (or said again), silences included, but for where it was sought. */
function skipped(from) {
  let most = 0;
  let last = null;
  for (const { at, parts } of heard) {
    if (at < from || parts.length === 0) continue;
    const lead = parts.reduce((a, b) => (b.level > a.level ? b : a));
    if (last !== null) most = Math.max(most, Math.abs(lead.place - last - 1));
    last = lead.place;
  }
  return most;
}
/** Sent somewhere twice before it ever played, a normal player would stay silent for good. */
const nobodyHangs = (what) => assert.equal(made.hung, 0, what);

const cases = {
  async 'nothing happens without it'() {
    const rig = new Rig();
    await rig.start();
    await pass(5000);
    assert.equal(made.sing.length, 0);
    assert.equal(rig.states.length, 0);
    assert.equal(made.av.length, 1);
  },

  async 'comes on and goes off without a seam'() {
    for (const [seekError, openMs] of [[45, 600], [-80, 1500], [-8, 300]]) {
      habits.seekError = seekError;
      habits.singOpenMs = openMs;
      const rig = new Rig();
      await rig.start();
      const from = system.clock();
      rig.engine.sing.set(true, LEVEL);
      assert.equal(rig.sing.state, 'preparing');
      await pass(200);
      assert.equal(parts()[0].by, 'normal', 'the normal player goes on meanwhile');
      await rig.watching(until(() => rig.sing.state === 'on').then(() => pass(3000)));
      assert.deepEqual(parts().map((p) => [p.by, p.vocals]), [['sing', LEVEL]]);
      assert.equal(made.av.at(-1).state, 'idle');
      seamless(from);
      const progress = rig.states.map((s) => s.progress);
      assert.deepEqual(progress, [...progress].sort((a, b) => a - b), 'progress only grows');

      const back = system.clock();
      const p = rig.player;
      rig.engine.sing.set(false, LEVEL);
      assert.equal(rig.sing.state, 'off', 'off at once');
      assert.equal(p.gain, 1, 'and the vocals are back');
      await rig.watching(until(() => p.closed, 40000).then(() => pass(500)));
      assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]]);
      seamless(back);
      assert.equal(rig.last.isPlaying, true);
      rig.engine.release();
      await pass(100);
    }
  },

  async 'goes off soon, however the output starts'() {
    // A phone's output starts late and never twice alike (a Mate 70 Air took 19 to 26 s to change over).
    for (const [starts, seekError, seekMs] of [
      [[95, 60, 120, 75, 110, 50], 0, 120],
      [[180, 140, 230, 150, 210, 170], [30, -40, 60], 300],
      [[15, 60, 5, 40, 25, 10], [130, 60, 150, 100], 60],
      [[320, 280, 350, 300, 260, 330], 0, 200],
    ]) {
      Object.assign(habits, { starts, seekError, seekMs });
      const rig = new Rig();
      await rig.start();
      for (let i = 0; i < 6; i++) {
        await rig.on();
        const from = system.clock();
        await rig.off();
        const took = system.clock() - 300 - from;
        // The first time it doesn't know yet how late this output starts.
        assert.ok(took < (i === 0 ? 4200 : 2700), `round ${i}: ${took} ms with starts of ${starts}`);
        seamless(from);
        assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]]);
      }
      rig.engine.release();
      await pass(100);
    }
  },

  async 'a seek while going off is no lesson'() {
    Object.assign(habits, { starts: [40], seekError: 0, seekMs: 100 });
    const rig = new Rig();
    await rig.start();
    const took = async (meanwhile) => {
      await rig.on();
      const from = system.clock();
      rig.engine.sing.set(false, LEVEL);
      await meanwhile?.();
      await until(() => rig.player.closed, 8000);
      const ms = system.clock() - from;
      await pass(300);
      assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]]);
      return ms;
    };
    await took();
    const usual = await took();
    await took(async () => {
      await pass(300);
      // Started just after that, it is late as it never is else.
      let first = true;
      habits.starts = { length: 1, get 0() { return first ? ((first = false), 400) : 40; } };
      rig.engine.seekTo(90000);
    });
    const next = await took();
    assert.ok(next < usual + 150, `${next} ms, ${usual} ms before`);
  },

  async 'the players do not meet'() {
    // Nothing to be learned from the last start: they change over all the same, and soon, one after the other.
    Object.assign(habits, { starts: [0, 900, 0, 1500, 0, 1200, 0, 1800], seekError: 0 });
    const rig = new Rig();
    await rig.start();
    await rig.on();
    const from = system.clock();
    const p = rig.player;
    rig.engine.sing.set(false, LEVEL);
    await until(() => p.closed, 8000);
    await pass(300);
    assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]]);
    const since = heard.filter((h) => h.at >= from);
    assert.equal(since.filter((h) => h.parts.length > 1).length, 0, 'never both at once: that would be an echo');
    const soft = since.filter((h) => (h.parts[0]?.level ?? 0) < 0.9).length;
    assert.ok(soft > 50 && soft < 400, `a dip of ${soft} ms`);
    // Not even its place is steady.
    await rig.on();
    const av = made.av.at(-1);
    const place = av.getPlaybackPosition;
    av.getPlaybackPosition = () => place.call(av) + (system.clock() % 100) * 3;
    const q = rig.player;
    rig.engine.sing.set(false, LEVEL);
    await until(() => q.closed, 9000);
    await pass(300);
    assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]]);
  },

  async 'the normal player is slow, or never starts'() {
    const rig = new Rig();
    await rig.start();
    const from = system.clock();
    await rig.on();
    // Slower to seek than it was given time for.
    habits.seekMs = 1400;
    await rig.off();
    assert.equal(parts()[0].by, 'normal');
    // The first one hangs: another try.
    habits.seekMs = 50;
    habits.hanging = 1;
    await rig.on();
    await rig.off();
    assert.equal(parts()[0].by, 'normal');
    // It always does: the Sing player keeps the song, and hands over to the next as ever.
    await rig.on();
    habits.hanging = 99;
    rig.engine.sing.set(false, LEVEL);
    await pass(12000);
    assert.deepEqual(parts().map((x) => [x.by, x.vocals]), [['sing', 1]]);
    assert.equal(rig.sing.state, 'off');
    seamless(from);
    habits.hanging = 0;
    rig.engine.next();
    await pass(800);
    assert.equal(parts()[0].by, 'normal');
  },

  async 'a file whose times are a guess'() {
    habits.skew = (origin) => (origin === 0 ? 0 : ((origin * 37) % 500) - 250);
    const rig = new Rig();
    await rig.start(undefined, { at: 41000 });
    assert.equal(habits.skew(41000), -250);
    const from = system.clock();
    await rig.on();
    await rig.off();
    await rig.on();
    seamless(from);
    rig.engine.seekTo(77777);
    await pass(1000);
    const back = system.clock();
    await rig.off();
    seamless(back);
    // Nobody can tell: the Sing player keeps the song, its vocals back.
    await rig.on();
    const p = rig.player;
    const ask = system.default.askSkew;
    system.default.askSkew = (q, ms) => q.emit(system.events.skew, ms, 0, 'unknown');
    const kept = system.clock();
    rig.engine.sing.set(false, LEVEL);
    await pass(8000);
    system.default.askSkew = ask;
    assert.equal(p.closed, undefined);
    assert.deepEqual(parts().map((x) => [x.by, x.vocals, x.level]), [['sing', 1, 1]]);
    seamless(kept);
    rig.engine.next();
    await pass(500);
    assert.equal(parts()[0].by, 'normal');
  },

  async 'stays on from song to song'() {
    habits.songMs = 40000;
    const rig = new Rig();
    await rig.start();
    await rig.on();
    const first = rig.player;
    await until(() => rig.last.currentId === 'b' && rig.last.isPlaying, 15000);
    await pass(100);
    assert.equal(first.closed, true);
    assert.equal(parts()[0].by, 'normal', 'the next song starts on the normal player');
    assert.equal(rig.sing.state, 'preparing');
    await until(() => rig.sing.state === 'on');
    assert.notEqual(rig.player, first);
    assert.equal(rig.player.url, 'http://server/b');
    // By hand too, forwards and back.
    rig.engine.next();
    assert.equal(rig.sing.state, 'preparing');
    await until(() => rig.sing.state === 'on');
    assert.equal(rig.last.currentId, 'a');
    rig.engine.previous();
    await until(() => rig.last.currentId === 'b' && rig.sing.state === 'on');
    assert.equal(made.sing.filter((p) => !p.closed).length, 1);
  },

  async 'repeat one plays the song again'() {
    habits.songMs = 40000;
    const rig = new Rig();
    await rig.start(undefined, { repeat: 'one' });
    await rig.on();
    await until(() => rig.last.repeatPlays === 1, 15000);
    await pass(2000);
    assert.deepEqual(parts().map((p) => [p.by, p.vocals]), [['sing', LEVEL]]);
    assert.equal(rig.last.currentId, 'a');
    assert.ok(rig.last.positionMs < 4000);
    // Off with little of the song left: it plays out, then the normal player takes over in the next round.
    rig.engine.seekTo(38000);
    await pass(300);
    await rig.off();
    assert.equal(rig.last.repeatPlays, 2);
    assert.equal(parts()[0].by, 'normal');
    seamless(system.clock() - 1000);
  },

  async 'transport goes to the one that plays'() {
    const rig = new Rig();
    await rig.start();
    await rig.on();
    rig.engine.pause();
    await pass(300);
    assert.equal(rig.last.isPlaying, false);
    assert.equal(parts().length, 0);
    const stood = rig.last.positionMs;
    rig.engine.play();
    await pass(500);
    assert.equal(rig.last.isPlaying, true);
    assert.ok(Math.abs(rig.engine.snapshot().positionMs - stood) < 700);
    rig.engine.seekTo(90000);
    await pass(500);
    assert.ok(parts()[0].place > 90000 && parts()[0].place < 90600);
    rig.engine.setOutputVolume(0.5);
    await pass(5);
    assert.equal(parts()[0].level, 0.5);
    rig.engine.setGains(new Map([['a', 0.8]]));
    await pass(5);
    assert.equal(parts()[0].level, 0.4);
    rig.engine.sing.setGain(0.6);
    await pass(5);
    assert.equal(parts()[0].vocals, 0.6);
    const back = system.clock();
    await rig.off();
    seamless(back, { level: 0.4 });
    rig.engine.stop();
    await pass(300);
    assert.equal(parts().length, 0);
    assert.equal(rig.last.index, -1);
  },

  async 'changes over in silence while paused'() {
    const rig = new Rig();
    await rig.start(undefined, { play: false });
    rig.engine.sing.set(true, LEVEL);
    await until(() => rig.sing.state === 'on');
    assert.equal(heard.some((h) => h.parts.length > 0), false);
    assert.equal(rig.last.isPlaying, false);
    rig.engine.play();
    await pass(300);
    assert.deepEqual(parts().map((p) => p.by), ['sing']);
    assert.ok(Math.abs(parts()[0].place - 30300) < 150, `${parts()[0].place}`);
    rig.engine.pause();
    await pass(300);
    const stood = rig.last.positionMs;
    await rig.off();
    assert.equal(parts().length, 0);
    rig.engine.play();
    await pass(300);
    assert.deepEqual(parts().map((p) => [p.by, p.level]), [['normal', 1]]);
    assert.ok(Math.abs(parts()[0].place - stood) < 400);
  },

  async 'paused and sought while it prepares'() {
    habits.singOpenMs = 1000;
    const rig = new Rig();
    await rig.start();
    rig.engine.sing.set(true, LEVEL);
    await pass(500);
    rig.engine.pause();
    await pass(100);
    rig.engine.play();
    await pass(600);
    rig.engine.seekTo(100000);
    const from = system.clock() + 1000;
    await until(() => rig.sing.state === 'on');
    await pass(1000);
    assert.ok(parts()[0].place > 100000 && parts()[0].place < 106000);
    assert.equal(parts()[0].by, 'sing');
    seamless(from);
  },

  async 'sought while it opens'() {
    // Back, far on, and twice; the last one a song played again from its start.
    for (const places of [[10000], [150000], [150000, 12000], [0]]) {
      habits.singOpenMs = 1000;
      const rig = new Rig();
      await rig.start();
      rig.engine.sing.set(true, LEVEL);
      for (const place of places) {
        await pass(300);
        rig.engine.seekTo(place);
      }
      const from = system.clock() + 300;
      await until(() => rig.sing.state !== 'preparing');
      assert.deepEqual([rig.sing.state, rig.sing.failures], ['on', 0], `${places}`);
      await pass(1000);
      assert.equal(parts()[0].by, 'sing');
      const place = parts()[0].place - places.at(-1);
      assert.ok(place > 0 && place < 6000, `${place}`);
      seamless(from);
      rig.engine.release();
      await pass(100);
    }
  },

  async 'paused as the players change over'() {
    habits.pauseMs = 40;
    habits.singPauseMs = 40;
    habits.sayMs = 15;
    // The same every time.
    habits.starts = [20];
    const quiet = async (rig, what) => {
      rig.engine.pause();
      await pass(80);
      for (let i = 0; i < 15; i++) {
        assert.deepEqual(parts(), [], what);
        await pass(100);
      }
      assert.deepEqual([rig.last.isPlaying, rig.last.playWhenReady], [false, false], what);
      const stood = rig.last.positionMs;
      rig.engine.play();
      await pass(400);
      assert.equal(parts().length, 1, what);
      assert.ok(Math.abs(parts()[0].place - stood) < 700, `${what}: ${parts()[0].place - stood}`);
      assert.equal(rig.last.isPlaying, true, what);
    };
    // When it changes over, undisturbed.
    let rig = new Rig();
    await rig.start();
    let from = system.clock();
    rig.engine.sing.set(true, LEVEL);
    await until(() => rig.sing.state === 'on');
    const on = system.clock() - from;
    await pass(1500);
    const p = rig.player;
    from = system.clock();
    rig.engine.sing.set(false, LEVEL);
    assert.equal(rig.sing.enabled, false, 'said before the call is answered: the interface counts on it');
    await until(() => p.closed, 40000);
    const off = system.clock() - from;
    rig.engine.release();
    await pass(100);
    for (let wait = on - 60; wait < on + 45; wait += 3) {
      rig = new Rig();
      await rig.start();
      rig.engine.sing.set(true, LEVEL);
      await pass(wait);
      await quiet(rig, `on after ${wait} ms`);
      await until(() => rig.sing.state === 'on');
      rig.engine.release();
      await pass(100);
    }
    for (let wait = off - 420; wait < off + 30; wait += 10) {
      rig = new Rig();
      await rig.start();
      await rig.on();
      rig.engine.sing.set(false, LEVEL);
      await pass(wait);
      await quiet(rig, `off after ${wait} ms`);
      await until(() => made.sing.every((x) => x.closed), 40000);
      assert.equal(parts()[0].by, 'normal');
      rig.engine.release();
      await pass(100);
    }
  },

  async 'the song is over before it is ready'() {
    habits.singOpenMs = 1700;
    const rig = new Rig();
    await rig.start([song('a')], { repeat: 'off', at: habits.songMs - 3600 });
    rig.engine.sing.set(true, LEVEL);
    await until(() => rig.last.phase === 'ended');
    await pass(200);
    assert.equal(rig.player.closed, true);
    assert.deepEqual([rig.sing.enabled, rig.sing.state, rig.sing.reason], [true, 'unavailable', 'noSource']);
    // Sought back, it plays and Sing goes on.
    rig.engine.seekTo(50000);
    assert.equal(rig.sing.state, 'preparing');
    await until(() => rig.sing.state === 'on');
    await pass(1000);
    assert.equal(parts()[0].by, 'sing');
    // The normal player fails while the other one waits for it.
    await rig.off();
    rig.engine.sing.set(true, LEVEL);
    await pass(1900);
    const av = made.av.find((x) => x.state === 'playing');
    av.state = 'error';
    av.handlers.error({ code: 5400103, message: 'I/O error' });
    await pass(200);
    assert.equal(rig.last.phase, 'error');
    assert.equal(rig.player.closed, true);
    assert.equal(rig.sing.state, 'unavailable');
    rig.engine.play();
    await until(() => rig.sing.state === 'on');
  },

  async 'the normal player never goes on'() {
    const rig = new Rig();
    await rig.start();
    rig.engine.sing.set(true, LEVEL);
    await pass(100);
    rig.engine.pause();
    await pass(100);
    made.av.at(-1).hangs = true;
    rig.engine.play();
    await until(() => rig.sing.state !== 'preparing', 40000);
    assert.deepEqual([rig.sing.state, rig.sing.reason], ['failed', 'timeout']);
    assert.equal(rig.player.closed, true);
  },

  async 'a failure after it was turned off is nobody\'s business'() {
    const rig = new Rig();
    await rig.start();
    await rig.on();
    rig.engine.sing.set(false, LEVEL);
    await pass(300);
    rig.player.emit(system.events.error, -7, 0, 'read');
    await pass(1500);
    assert.deepEqual([rig.sing.state, rig.sing.reason, rig.sing.failures], ['off', null, 0]);
    assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]]);
  },

  async 'no address gets into the log'() {
    const rig = new Rig();
    await rig.start();
    const secret = 'https://server/rest/stream?u=me&t=token&id=a';
    const refuse = () => Promise.reject({ code: 5400106, message: `can't open ${secret}` });
    // The normal player can't open its source on the way off.
    await rig.on();
    const av = made.av.at(-1);
    av.prepare = refuse;
    rig.engine.sing.set(false, LEVEL);
    await pass(2000);
    // Nor can the Sing player.
    rig.engine.next();
    delete av.prepare;
    const open = system.default.open;
    system.default.open = () => {
      throw { code: 5400106, message: `can't open ${secret}` };
    };
    rig.engine.sing.set(true, LEVEL);
    await until(() => rig.sing.state === 'failed');
    system.default.open = open;
    assert.ok(system.logged.some((line) => line.includes('<url>')), system.logged.join('\n'));
    assert.deepEqual(system.logged.filter((line) => line.includes('token')), []);
    assert.deepEqual(rig.traces.filter((line) => line.includes('token')), []);
  },

  async 'sought and paused on the way off'() {
    const rig = new Rig();
    await rig.start();
    await rig.on();
    const p = rig.player;
    rig.engine.sing.set(false, LEVEL);
    await pass(900);
    rig.engine.seekTo(120000);
    await pass(400);
    const from = system.clock();
    await until(() => p.closed, 40000);
    await pass(300);
    assert.equal(parts()[0].by, 'normal');
    assert.ok(parts()[0].place > 120000);
    seamless(from);
    await rig.on();
    const q = rig.player;
    rig.engine.sing.set(false, LEVEL);
    await pass(800);
    rig.engine.pause();
    await until(() => q.closed);
    assert.equal(parts().length, 0);
    rig.engine.play();
    await pass(400);
    assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]]);
  },

  async 'sought at any moment on the way off'() {
    // The moments: before the normal player is open, before it plays, as it is told to, as they meet, as they slide.
    Object.assign(habits, { starts: [120], seekError: 0, seekMs: 100 });
    const rig = new Rig();
    await rig.start();
    const told = { times: 0 };
    const play = made.av[0].play;
    made.av[0].play = function () {
      told.times++;
      return play.call(this);
    };
    // Even were the old place's line still given for a moment: it was, and 60 s back the players never met.
    for (const staleMs of [0, 60]) {
      habits.staleMs = staleMs;
      for (const by of [-20000, -60000, 30000]) {
        for (const wait of [20, 200, 500, 'told', 'told again', 900, 1100]) {
          const what = `${by} ms after ${wait}, ${staleMs}`;
          rig.engine.seekTo(100000);
          await pass(500);
          await rig.on();
          const p = rig.player;
          told.times = 0;
          // Started far too late at first, it is told to play a second time.
          habits.starts = wait === 'told again' ? { length: 1, get 0() { return told.times < 2 ? 900 : 120; } } : [120];
          rig.engine.sing.set(false, LEVEL);
          if (wait === 'told') await until(() => told.times === 1);
          else if (wait === 'told again') await until(() => told.times === 2);
          else await pass(wait);
          assert.equal(p.closed, undefined, what);
          const to = rig.engine.snapshot().positionMs + by;
          const from = system.clock();
          rig.engine.seekTo(to);
          // The late start taught it something wrong: that takes it one or two more.
          await until(() => p.closed, wait === 'told again' ? 6500 : 4500).catch((e) => {
            throw new Error(`${what}: ${e.message}\n${system.logged.slice(-9).join('\n')}`);
          });
          await pass(300);
          nobodyHangs(what);
          assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]], what);
          const off = parts()[0].place - to - (system.clock() - from);
          assert.ok(Math.abs(off) < 300, `${what}: ${off} ms off`);
        }
      }
    }
  },

  async 'the Sing player runs dry on the way off'() {
    Object.assign(habits, { starts: [40], seekError: 0, seekMs: 100 });
    const rig = new Rig();
    await rig.start();
    const off = async (wait, dry) => {
      await rig.on();
      const from = system.clock();
      const p = rig.player;
      rig.engine.sing.set(false, LEVEL);
      await pass(wait);
      if (dry > 0) p.runDry(dry);
      await until(() => p.closed, 25000);
      const took = system.clock() - from;
      await pass(300);
      assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]]);
      const lost = skipped(from);
      assert.ok(lost < 20, `${lost} ms lost with ${dry} ms dry after ${wait}`);
      return took;
    };
    // The first time as well: that is no lesson either.
    await off(1000, 3000);
    await off(0, 0);
    const usual = await off(0, 0);
    for (const dry of [120, 700, 3000, 7000, 12000]) {
      for (const wait of [300, 700, 1000]) {
        const took = await off(wait, dry);
        assert.ok(took < dry + usual + 2600, `${took} ms with ${dry} ms dry after ${wait}`);
        const next = await off(0, 0);
        assert.ok(next < usual + 200, `${next} ms the next time, ${usual} before`);
      }
    }
    // In what would be the last try.
    let told = 0;
    const av = made.av[0];
    const play = av.play;
    av.play = function () {
      told++;
      return play.call(this);
    };
    // Off by 400 ms, then by 200 the other way (half of it is learned), then as learned; by 100 once more.
    habits.starts = { length: 1, get 0() { return [440, 40, 140, 240][Math.min(told, 4) - 1] ?? 40; } };
    await rig.on();
    const from = system.clock();
    const p = rig.player;
    told = 0;
    rig.engine.sing.set(false, LEVEL);
    await until(() => told === 3);
    await pass(100);
    p.runDry(7000);
    await until(() => p.closed, 12000);
    await pass(300);
    const lost = skipped(from);
    assert.ok(lost < 20, `${lost} ms lost in the last try`);
    assert.equal(system.logged.at(-1).includes('not in step'), false, system.logged.at(-1));
  },

  async 'the normal player is far off, and unsteady'() {
    // Changing over would leave out (or say again) seconds of the song: the Sing player keeps it.
    const rig = new Rig();
    await rig.start();
    await rig.on();
    const from = system.clock();
    const p = rig.player;
    const av = made.av.at(-1);
    const place = av.getPlaybackPosition;
    av.getPlaybackPosition = () => place.call(av) - 8000 + (system.clock() % 100) * 3;
    rig.engine.sing.set(false, LEVEL);
    await pass(9000);
    assert.equal(p.closed, undefined);
    assert.deepEqual(parts().map((x) => [x.by, x.vocals, x.level]), [['sing', 1, 1]]);
    assert.ok(skipped(from) < 20);
  },

  async 'paused before the normal player has played'() {
    for (const singPauseMs of [0, 40]) {
      habits.singPauseMs = singPauseMs;
      for (const wait of [30, 90, 200, 300, 450, 600, 700, 800]) {
        for (const pause of [100, 255, 270, 285, 300, 330, 900]) {
          const what = `paused after ${wait} ms for ${pause} ms`;
          const rig = new Rig();
          await rig.start();
          await rig.on();
          rig.engine.sing.set(false, LEVEL);
          await pass(wait);
          rig.engine.pause();
          await pass(pause);
          const stood = rig.last.positionMs;
          rig.engine.play();
          await pass(1200);
          assert.equal(parts().length > 0, true, `${what}: silent`);
          const off = parts()[0].place - stood - 1200;
          assert.ok(Math.abs(off) < 350, `${what}: ${off} ms off`);
          await until(() => made.sing.every((x) => x.closed), 6000);
          await pass(300);
          nobodyHangs(what);
          assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]], what);
          rig.engine.release();
          await pass(100);
        }
      }
    }
  },

  async 'paused while the players meet'() {
    Object.assign(habits, { starts: [40], seekError: 0, seekMs: 100 });
    const rig = new Rig();
    await rig.start();
    const off = async (pause) => {
      await rig.on();
      const p = rig.player;
      const av = made.av.at(-1);
      rig.engine.sing.set(false, LEVEL);
      let gone = 0;
      if (pause > 0) {
        await until(() => av.state === 'playing');
        await pass(200);
        rig.engine.pause();
        await pass(pause);
        rig.engine.play();
      }
      const from = system.clock();
      await until(() => p.closed, 20000);
      gone = system.clock() - from;
      await pass(300);
      assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]]);
      return gone;
    };
    await off(0);
    const usual = await off(0);
    // Long enough that the normal player was paused too, too short for them to change over in silence.
    for (const pause of [100, 250, 330, 400, 500]) {
      const took = await off(pause);
      assert.ok(took < usual + 900, `${took} ms after ${pause} ms`);
      const next = await off(0);
      assert.ok(next < usual + 200, `${next} ms the next time, ${usual} before`);
    }
  },

  async 'off while it still makes good a stumble'() {
    Object.assign(habits, { starts: [40], seekError: 0, seekMs: 100 });
    const rig = new Rig();
    await rig.start();
    await rig.on();
    await rig.off();
    await rig.on();
    let from = system.clock();
    await rig.off();
    const usual = system.clock() - from;
    // As they changed over the output stumbled by 50 ms: at 0.35 % that takes 14 s.
    rig.engine.sing.set(true, LEVEL);
    await until(() => rig.sing.state === 'on');
    const p = rig.player;
    p.place -= 50;
    await until(() => p.calls.some((c) => c.startsWith('shift')), 3000);
    await pass(300);
    assert.equal(system.default.settled(p), false);
    from = system.clock();
    await rig.off();
    const took = system.clock() - from;
    assert.ok(took < usual + 700, `${took} ms, else ${usual} ms`);
    seamless(from);
  },

  async 'on again before it was off'() {
    const rig = new Rig();
    await rig.start();
    await rig.on();
    const p = rig.player;
    const from = system.clock();
    rig.engine.sing.set(false, LEVEL);
    await pass(1500);
    rig.engine.sing.set(true, 0.3);
    assert.equal(rig.sing.state, 'on');
    await pass(3000);
    assert.deepEqual(parts().map((x) => [x.by, x.vocals]), [['sing', 0.3]]);
    assert.equal(rig.player, p, 'the same one goes on');
    assert.equal(made.av.at(-1).state, 'idle');
    seamless(from);
    // And off before it was on.
    await rig.off();
    rig.engine.sing.set(true, LEVEL);
    await pass(300);
    rig.engine.sing.set(false, LEVEL);
    await pass(3000);
    assert.equal(rig.sing.state, 'off');
    assert.equal(rig.player.closed, true);
    assert.equal(parts()[0].by, 'normal');
  },

  async 'the next song comes in the middle of it'() {
    const rig = new Rig();
    await rig.start([song('a'), song('b'), song('c')]);
    for (const wait of [100, 700, 1150, 1300]) {
      rig.engine.sing.set(true, LEVEL);
      await pass(wait);
      rig.engine.next();
      await until(() => rig.sing.state === 'on');
      await pass(1000);
      const left = rig.player;
      rig.engine.sing.set(false, LEVEL);
      await pass(wait * 3);
      rig.engine.next();
      await pass(2500);
      assert.equal(left.closed, true);
      assert.deepEqual(parts().map((x) => [x.by, x.level]), [['normal', 1]]);
      assert.equal(parts()[0].url, `http://server/${rig.last.currentId}`);
      assert.equal(made.av.filter((p) => p.state === 'playing').length, 1);
    }
  },

  async 'a failure leaves the song alone'() {
    const rig = new Rig();
    habits.singBroken.add('http://server/a');
    await rig.start();
    const from = system.clock();
    rig.engine.sing.set(true, LEVEL);
    await pass(2000);
    assert.deepEqual([rig.sing.state, rig.sing.reason, rig.sing.enabled, rig.sing.failures], ['failed', 'open', false, 1]);
    seamless(from);
    // Another try, and then it works.
    habits.singBroken.clear();
    await rig.on();
    // It breaks while it plays: the normal player goes on from there.
    const at = rig.engine.snapshot().positionMs;
    rig.player.emit(system.events.error, -7, 0, 'read');
    await pass(1500);
    assert.deepEqual([rig.sing.state, rig.sing.reason, rig.sing.failures], ['failed', 'playback', 2]);
    assert.equal(parts()[0].by, 'normal');
    assert.ok(Math.abs(parts()[0].place - at - 1500) < 400);
    assert.notEqual(rig.last.phase, 'error');
    // The separation gives up: back to the normal player without a seam, and off.
    await rig.on();
    const back = system.clock();
    const p = rig.player;
    p.emit(system.events.vocals, 0);
    await until(() => p.closed, 40000);
    seamless(back);
    assert.deepEqual([rig.sing.state, rig.sing.reason], ['failed', 'separation']);
    rig.engine.next();
    assert.equal(rig.sing.state, 'off', 'the next song has nothing to do with it');
  },

  async 'the stream cache goes away'() {
    const cached = song('a', { cacheUri: 'http://127.0.0.1:1/a' });
    const rig = new Rig();
    await rig.start([cached, song('b')]);
    await rig.on();
    assert.equal(rig.player.url, 'http://127.0.0.1:1/a');
    rig.player.emit(system.events.error, -7, 0, 'read');
    await pass(1000);
    assert.equal(parts()[0].by, 'normal');
    assert.equal(rig.sing.state, 'preparing', 'Sing stays on');
    await until(() => rig.sing.state === 'on');
    assert.equal(rig.player.url, 'http://server/a');
    assert.equal(rig.sing.failures, 0);
  },

  async 'another app and headphones'() {
    const rig = new Rig();
    await rig.start();
    await rig.on();
    interrupt(rig.player, 0, 2);
    await pass(200);
    assert.equal(rig.last.isPlaying, false);
    interrupt(rig.player, 1, 1);
    await pass(300);
    assert.equal(rig.last.isPlaying, true);
    interrupt(rig.player, 1, 4);
    await pass(50);
    assert.equal(parts()[0].level, 0.2);
    interrupt(rig.player, 1, 5);
    await pass(50);
    assert.equal(parts()[0].level, 1);
    rig.player.emit(9);
    await pass(100);
    assert.equal(rig.last.isPlaying, false);
    assert.equal(rig.last.playWhenReady, false);
    assert.equal(rig.sing.state, 'on');
  },

  async 'sources that have none'() {
    EnginePlayers.register('yoin-am', async (events) => {
      const p = await (await import(app('playback/EnginePlayer.ets'))).AvEnginePlayer.create(events);
      return p;
    });
    const rig = new Rig();
    await rig.start([song('x', { uri: 'yoin-am:1' }), song('b')]);
    rig.engine.sing.set(true, LEVEL);
    await pass(2000);
    assert.deepEqual([rig.sing.state, rig.sing.reason], ['unavailable', 'provider']);
    assert.equal(made.sing.length, 0);
    rig.engine.next();
    await until(() => rig.sing.state === 'on');
    rig.engine.stop();
    await pass(100);
    assert.deepEqual([rig.sing.enabled, rig.sing.state, rig.sing.reason], [true, 'unavailable', 'noSource']);
    assert.equal(rig.player.closed, true);
  },
};

if (process.argv[2] === '--list') {
  console.log(Object.keys(cases).join('\n'));
} else {
  await cases[process.argv[2]]();
}

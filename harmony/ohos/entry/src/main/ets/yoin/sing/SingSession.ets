import { BusinessError, systemDateTime } from '@kit.BasicServicesKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { EnginePlayer } from '../playback/EnginePlayer';
import { describe } from '../playback/ErrorText';
import { QueueItem } from '../playback/QueueItem';
import { SingPlayer, SingPlayerEvents, SingPlayerFactory } from './SingEngine';

const TAG = 'YoinSing';
const DOMAIN = 0x590b;

/** While the players change over: how often everything is looked at. */
const STEP_MS = 10;
/** One fades out while the other fades in; both play the same thing at the same time, so the sum stays level. */
const FADE_MS = 240;
/** From a call to the Sing player's sound until the system mixes it (a callback, and what the output is ahead). */
const MIXED_LATER_MS = 90;
/** The normal player's position runs ahead at first, until its sound has reached the output. */
const SETTLE_MS = 500;
/** What it says after its volume is down still counts for the check. */
const CHECK_MS = 320;
/** A pause this long is one: the players change over in silence. */
const PAUSED_MS = 250;
/** In step with the normal player, or as good as. */
const IN_STEP_MS = 1.5;
/** On coming on, a stumble of the output is made good up to here. */
const FAR_MS = 60;
/**
 * Going off: so far apart, the Sing player's song slides to where the normal player is (170 ms take 1.2 s); further, the
 * normal player starts again, which takes as long. The last start slides from further. If that isn't enough either, or
 * after so long, they change over as they are.
 */
const SLIDE_MS = 170;
const MAX_TRIES = 3;
const LAST_SLIDE_MS = 500;
const MEET_TIMEOUT_MS = 6000;
/** Further apart than this they don't: that would leave out, or say again, too much of the song. */
const MOST_JUMP_MS = 3000;
/** The normal player was sent so much further than it had to be: not where the Sing player goes now. */
const ASTRAY_MS = 1000;
/** ... with a dip: one falls silent before the other is heard, so there is no echo of the one in the other. */
const DIP_MS = 120;
/**
 * The normal player is sent this far ahead, to be there when Sing's gets there. The first time a guess (a FLAC's first
 * seek takes half a second), then what the last seek took and some more.
 */
const LEAD_MS = 700;
const LEAD_MORE_MS = 120;
const LEAST_LEAD_MS = 350;
const MOST_LEAD_MS = 2000;
/**
 * From being told to play until it is where it was sent: likewise a guess, then what it was. Differs by output; below 0
 * it names a place further on. The guess is a Mate 70 Air's speaker (-171 to -217 in 80 starts); where it is wrong,
 * the first time takes a second more.
 */
const START_MS = -190;
const MOST_START_MS = 600;
/** Told to play, it does within this. */
const START_TIMEOUT_MS = 2000;
/** With less of the song left, it plays out as it is. */
const LAST_MS = 3000;
/** Longer than this and it isn't going to work. */
const OPEN_TIMEOUT_MS = 30000;
const JOIN_TIMEOUT_MS = 8000;
/** ... from when it is ready, however little the normal player lets itself be followed. */
const HOLD_TIMEOUT_MS = 30000;
const LEAVE_TIMEOUT_MS = 30000;

/** Mirrors Dart's `SingPhase` names (they are sent by name). */
export type SingState = 'off' | 'preparing' | 'on' | 'unavailable' | 'failed';

/** Why there is no Sing: `noSource` nothing plays, `provider` this source has none (Apple Music); why it failed. */
export type SingReason = 'noSource' | 'provider' | 'open' | 'separation' | 'timeout' | 'playback';

export class SingStatus {
  /** The listener has it on; it stays on from song to song. */
  enabled: boolean = false;
  state: SingState = 'off';
  /** 0–1 while preparing. */
  progress: number = 0;
  reason: SingReason | null = null;
  /** The vocals' level, 0–1. */
  gain: number = 1;
  /** Counts failures, so two alike are two. */
  failures: number = 0;
}

export type SingListener = (status: SingStatus) => void;

/** What only a Sing player says, with who said it. */
export interface SingOwnEvents {
  onVocals: (p: SingPlayer, available: boolean) => void;
  onJoined: (p: SingPlayer, ms: number) => void;
  onSkew: (p: SingPlayer, ms: number, skew: number) => void;
}

/** What the session needs of the engine: the song, the players, and to be given the lead. */
export interface SingHost {
  /** Changes with every song (or load) and stop. */
  generation: () => number;
  item: () => QueueItem | null;
  /** The item needs a player of its own kind (Apple Music). */
  foreign: (item: QueueItem) => boolean;
  /** The queue has ended, or the song can't be played: nobody plays till the listener does something. */
  over: () => boolean;
  /** The current player, null while its source isn't ready. */
  player: () => EnginePlayer | null;
  playing: () => boolean;
  /** The listener wants it to play, even if it doesn't yet. */
  wantsPlay: () => boolean;
  position: () => number;
  duration: () => number | null;
  /** What the current item plays at. */
  volume: () => number;
  /** Makes a player with the engine's events; those of players that aren't the current one come back here. */
  make: (factory: SingPlayerFactory, own: SingOwnEvents) => SingPlayer;
  /** Where the current player was last sent, or started. */
  origin: () => number;
  /** [p] plays the current item from now on, at [volume]; [origin] is where it was sent. */
  adopt: (p: EnginePlayer, volume: number, origin: number) => void;
  /** The normal player. */
  normal: () => Promise<EnginePlayer>;
  /** Its effects for the current item, before it is heard. */
  dress: (p: EnginePlayer) => void;
  /** Where the normal player is right now, in ms. */
  exactTime: (p: EnginePlayer) => number;
  /** After everything the engine has asked of its players so far. */
  run: (op: () => Promise<void>) => void;
  /** Loads the current item anew, on the normal player. */
  reload: (positionMs: number) => void;
  note: (line: string, detail: string | null) => void;
}

/** The line a player plays along: the place in the song that is heard less the time, both in ms. */
class SteadyLine {
  private samples: number[] = [];
  private astray: number = 0;

  clear(): void {
    this.samples = [];
    this.astray = 0;
  }

  add(line: number): void {
    const now = this.value();
    if (!Number.isNaN(now) && Math.abs(line - now) > 8) {
      // Once is chance; again and again, the player jumped or stood still.
      if (++this.astray >= 4) {
        this.clear();
      }
      return;
    }
    this.astray = 0;
    this.samples.push(line);
    if (this.samples.length > 30) {
      this.samples.shift();
    }
  }

  /** NaN until there is enough to go by. */
  value(): number {
    if (this.samples.length < 12) {
      return NaN;
    }
    const sorted = this.samples.slice().sort((a: number, b: number) => a - b);
    return sorted[Math.floor(sorted.length / 2)];
  }
}

/**
 * NONE the normal player plays alone. Coming on: OPENING a Sing player opens the song behind it; HOLDING it is ready,
 * and silent until it plays in step; QUIET (paused) it is sent to the place; JOINED it has the lead, the normal one
 * fades out. ON it plays alone. Going off: LEAVING it plays on, the vocals back, while the normal one gets in step
 * behind it; STAYING it plays the song out (too little left, or the normal player won't); LEFT the normal one has the
 * lead, the Sing player fades out.
 */
type Phase = 'NONE' | 'OPENING' | 'HOLDING' | 'QUIET' | 'JOINED' | 'ON' | 'LEAVING' | 'STAYING' | 'LEFT';

/** Where the normal player is while LEAVING. */
type Aim = 'OPENING' | 'READY' | 'SEEKING' | 'ARMED' | 'MEETING' | 'QUIET';

function now(): number {
  return systemDateTime.getUptime(systemDateTime.TimeType.ACTIVE, true) / 1000000;
}

/**
 * Sing on and off while a song plays (Android's SingController): the normal player goes on until a Sing player is
 * ready at the same place, then the two cross over; and back. It stays on from song to song: each starts on the normal
 * player and its vocals go down once they can. When something fails, the song plays on and Sing goes off.
 */
export class SingSession {
  private readonly host: SingHost;
  private factory: SingPlayerFactory | null = null;
  private listeners: SingListener[] = [];
  private status: SingStatus = new SingStatus();

  private wanted: boolean = false;
  private gain: number = 1;
  private failure: SingReason | null = null;
  private failures: number = 0;

  private phase: Phase = 'NONE';
  /** The song [phase] is about, and [failure]. */
  private generation: number = -1;
  private song: QueueItem | null = null;
  private sing: SingPlayer | null = null;
  /** The normal player while it isn't the engine's: fading out, or getting in step. */
  private normal: EnginePlayer | null = null;
  /** Changes when a normal player that is being opened isn't wanted any more. */
  private opening: number = 0;
  private aim: Aim = 'OPENING';
  private readonly normalLine: SteadyLine = new SteadyLine();
  private timer: number = -1;
  /** When the phase began, when a player was last told to play or pause, and so on (ms of [now]). */
  private since: number = 0;
  private normalSince: number = 0;
  private lineSince: number = 0;
  private holdingSince: number = 0;
  /** The held player was told to join. */
  private armed: boolean = false;
  private pausedSince: number = 0;
  private askedAt: number = 0;
  private fadeFrom: number = 0;
  private offAt: number = 0;
  private target: number = 0;
  private lead: number = LEAD_MS;
  /** Where the normal player was last sent, and how much later than the Sing player it names its place from there. */
  private sought: number = 0;
  /** It was sent somewhere since it was opened. */
  private sent: boolean = false;
  private skew: number = 0;
  private skewKnown: boolean = false;
  /** How long before the Sing player gets to [target] the normal one is told to play. */
  private lag: number = START_MS;
  private lagKnown: boolean = false;
  /** How much later than that it was told, this time. */
  private late: number = 0;
  /** The Sing player was sent elsewhere meanwhile: that start tells nothing of the next. */
  private disturbed: boolean = false;
  /** The Sing player stood still meanwhile (paused, or it ran dry): this start tells nothing of the next. */
  private stumbled: boolean = false;
  /** This start was measured. */
  private measured: boolean = false;
  private tries: number = 0;
  private reopened: number = 0;
  /** Since when the normal player could have been in step. */
  private meetingSince: number = 0;
  /** Changing over, the Sing player is silent this long before the normal one is heard. */
  private dip: number = 0;

  constructor(host: SingHost) {
    this.host = host;
  }

  /** This device can do it: from now on [set] works. */
  equip(factory: SingPlayerFactory): void {
    this.factory = factory;
  }

  addListener(listener: SingListener): void {
    this.listeners.push(listener);
  }

  current(): SingStatus {
    return this.status;
  }

  // ---- the listener ----

  set(on: boolean, gain: number): void {
    if (this.factory === null) {
      return;
    }
    this.gain = Math.min(1, Math.max(0, gain));
    if (on === this.wanted) {
      this.setGain(gain);
      return;
    }
    this.wanted = on;
    this.failure = null;
    this.host.note(on ? 'sing on' : 'sing off', null);
    const p = this.sing;
    if (on) {
      if (p !== null && (this.phase === 'LEAVING' || this.phase === 'STAYING')) {
        this.dropNormal();
        p.measure(false);
        if (now() - this.offAt < 1000) {
          // The vocals are on their way back still.
          p.setVocalGain(this.gain);
        } else {
          p.cutIn(this.gain);
        }
        this.enter('ON');
      }
    } else {
      this.leave();
    }
    this.sync();
  }

  setGain(gain: number): void {
    this.gain = Math.min(1, Math.max(0, gain));
    if (this.sing !== null && (this.phase === 'JOINED' || this.phase === 'ON')) {
      this.sing.setVocalGain(this.gain);
    }
    this.publish();
  }

  // ---- the engine ----

  /** Something changed: the song, playing, the queue. */
  sync(): void {
    if (this.factory === null) {
      return;
    }
    if (this.host.generation() !== this.generation) {
      this.generation = this.host.generation();
      if (this.host.item() !== this.song) {
        this.song = this.host.item();
        this.failure = null;
      }
      this.forget();
    }
    if (this.phase === 'JOINED' && !this.host.playing()) {
      this.settleOn();
    }
    if (this.host.over() && (this.phase === 'OPENING' || this.phase === 'HOLDING' || this.phase === 'QUIET')) {
      // There is nobody to take over from. When the song is played or sought again, a new one opens.
      this.dropSing();
      this.enter('NONE');
    }
    if (this.wanted && this.phase === 'NONE' && this.unavailable() === null && this.host.player() !== null) {
      this.open();
    }
    this.publish();
  }

  /** The engine sends its player to [ms] (a replay from the start too). */
  onSeek(ms: number): void {
    this.normalLine.clear();
    this.normalSince = now();
    const p = this.sing;
    if (p === null) {
      return;
    }
    switch (this.phase) {
      case 'OPENING':
        // It opens there, or goes there once it has.
        p.startAt(ms, ms);
        p.seek(ms);
        break;
      case 'HOLDING':
        this.lineSince = 0;
        this.holdingSince = 0;
        this.armed = false;
        p.seek(ms);
        break;
      case 'QUIET':
        p.seek(ms);
        break;
      case 'JOINED':
        this.settleOn();
        break;
      case 'LEAVING':
        this.retry();
        break;
      case 'STAYING':
        // There is time again.
        this.enter('ON');
        this.leave();
        break;
      default:
        break;
    }
  }

  /** The engine's current player failed; true: it was Sing's, and the song goes on without it. */
  takeFailure(p: EnginePlayer, e: BusinessError): boolean {
    const item = this.host.item();
    if (this.sing === null || p !== this.sing || item === null) {
      return false;
    }
    const at = Math.max(this.host.position(), this.sing.currentTime());
    if (item.viaCache()) {
      // The stream cache went away: the same again from the server, Sing too.
      item.cacheBypassed = true;
      this.host.note('sing: stream cache failed, streaming directly', describe(e));
    } else if (this.wanted) {
      this.fail('playback', describe(e));
    } else {
      // Off already: nothing the listener asked for failed.
      this.host.note('sing: failed on its way off', describe(e));
    }
    this.forget();
    this.host.reload(at);
    return true;
  }

  /** A player that isn't the engine's current one. */
  onState(p: EnginePlayer, state: string): void {
    const gen = this.generation;
    if (p === this.sing && this.phase === 'OPENING') {
      if (state === 'initialized') {
        p.prepareForMusic().catch((e: BusinessError) => {
          if (p === this.sing) {
            this.giveUp('open', describe(e));
          }
        });
      } else if (state === 'prepared') {
        this.normalSince = now();
        this.normalLine.clear();
        this.enter('HOLDING');
        this.publish();
      }
    } else if (p === this.normal && this.phase === 'LEAVING' && this.aim === 'OPENING') {
      if (state === 'initialized') {
        p.prepareForMusic().catch((e: BusinessError) => {
          if (p === this.normal && gen === this.generation) {
            this.stay(describe(e));
          }
        });
      } else if (state === 'prepared') {
        p.setVolume(0);
        this.host.dress(p);
        this.aim = 'READY';
      }
    }
  }

  onError(p: EnginePlayer, e: BusinessError): void {
    if (p === this.sing) {
      if (this.phase === 'LEFT') {
        this.enter('NONE');
        this.dropSing();
        return;
      }
      const item = this.host.item();
      if (item !== null && item.viaCache()) {
        item.cacheBypassed = true;
        this.dropSing();
        this.enter('NONE');
        this.sync();
        return;
      }
      this.giveUp('open', describe(e));
    } else if (p === this.normal && this.phase === 'LEAVING') {
      this.stay(describe(e));
    }
  }

  onSeekDone(p: EnginePlayer): void {
    if (p === this.sing && this.phase === 'QUIET') {
      if (this.host.wantsPlay()) {
        // Played again meanwhile: from the start.
        this.dropSing();
        this.enter('NONE');
        this.sync();
        return;
      }
      const from = this.host.player();
      this.enter('ON');
      this.host.adopt(p, this.host.volume(), this.host.origin());
      this.sing!.cutIn(this.gain);
      this.normal = from;
      this.dropNormal();
      this.publish();
    } else if (p === this.normal && this.phase === 'LEAVING') {
      if (this.aim === 'SEEKING') {
        const took = now() - this.askedAt;
        this.lead = Math.min(MOST_LEAD_MS, Math.max(LEAST_LEAD_MS, took * 1.25 + LEAD_MORE_MS));
        this.aim = 'ARMED';
      } else if (this.aim === 'QUIET') {
        if (this.host.wantsPlay()) {
          this.aimAgain(p);
          return;
        }
        this.normal = null;
        this.enter('NONE');
        this.host.adopt(p, this.host.volume(), this.sought);
        this.dropSing();
        this.sync();
      }
    }
  }

  /** The engine goes away. */
  release(): void {
    this.wanted = false;
    this.forget();
    this.listeners = [];
  }

  // ---- coming on ----

  private open(): void {
    const item = this.host.item();
    const factory = this.factory;
    if (item === null || factory === null) {
      return;
    }
    const own: SingOwnEvents = {
      onVocals: (of: SingPlayer, available: boolean) => this.onVocals(of, available),
      onJoined: (of: SingPlayer, ms: number) => this.onJoined(of, ms),
      onSkew: (of: SingPlayer, ms: number, skew: number) => this.onSkew(of, ms, skew)
    };
    const p = this.host.make(factory, own);
    this.sing = p;
    this.enter('OPENING');
    p.hold();
    p.startAt(this.host.position(), this.host.origin());
    p.setVolume(this.host.volume());
    p.setSource(item).catch((e: BusinessError) => {
      if (p === this.sing) {
        this.giveUp('open', describe(e));
      }
    });
  }

  private onVocals(p: SingPlayer, available: boolean): void {
    if (available || p !== this.sing) {
      return;
    }
    if (this.phase === 'JOINED' || this.phase === 'ON') {
      // The song plays on with its vocals; hand it back.
      this.fail('separation', null);
      this.leave();
      this.publish();
    } else if (this.phase === 'OPENING' || this.phase === 'HOLDING' || this.phase === 'QUIET') {
      this.giveUp('separation', null);
    }
  }

  private hold(p: SingPlayer): void {
    const lead = this.host.player();
    if (lead === null) {
      return;
    }
    const at = now();
    if (!this.host.wantsPlay()) {
      this.holdingSince = 0;
    } else if (this.holdingSince === 0) {
      this.holdingSince = at;
    } else if (at - this.holdingSince > HOLD_TIMEOUT_MS) {
      this.giveUp('timeout', 'the normal player gives no line');
      return;
    }
    // Paused, the normal player still plays for a moment: it isn't joined any more.
    if (this.host.playing() && this.host.wantsPlay() && lead.state() === 'playing') {
      this.pausedSince = 0;
      if (p.state() !== 'playing') {
        if (at - this.askedAt > 300) {
          this.askedAt = at;
          p.setVolume(this.host.volume());
          this.command(p.play());
        }
        return;
      }
      this.sample(lead);
      const line = this.normalLine.value();
      if (at - this.normalSince < SETTLE_MS || Number.isNaN(line)) {
        this.lineSince = 0;
        return;
      }
      if (this.lineSince === 0) {
        this.lineSince = at;
        this.publish();
      }
      p.setVolume(this.host.volume());
      p.join(line, FADE_MS);
      this.armed = true;
      if (at - this.lineSince > JOIN_TIMEOUT_MS) {
        this.giveUp('timeout', null);
      }
      return;
    }
    if (this.armed) {
      this.armed = false;
      p.join(NaN, 0);
    }
    this.normalSince = at;
    this.normalLine.clear();
    this.lineSince = 0;
    if (this.host.wantsPlay()) {
      this.pausedSince = 0;
      return;
    }
    if (this.pausedSince === 0) {
      this.pausedSince = at;
    } else if (at - this.pausedSince > PAUSED_MS) {
      this.enter('QUIET');
      if (p.state() === 'playing') {
        this.command(p.pause());
      }
      p.letGo();
      p.seekFrom(this.host.position(), this.host.origin());
    }
  }

  private onJoined(p: SingPlayer, ms: number): void {
    if (p !== this.sing || this.phase !== 'HOLDING') {
      return;
    }
    const from = this.host.player();
    if (from === null) {
      this.giveUp('timeout', null);
      return;
    }
    this.normal = from;
    this.fadeFrom = now() + ms;
    this.enter('JOINED');
    this.host.adopt(p, this.host.volume(), this.host.origin());
    p.cutIn(this.gain);
    if (!this.host.wantsPlay()) {
      // Paused just before: that went to the normal player.
      this.command(p.pause());
    }
    this.publish();
  }

  /** The Sing player has the lead: the normal one goes silent, and is listened to for a moment more. */
  private join(p: SingPlayer): void {
    const from = this.normal;
    if (from === null || from.state() !== 'playing') {
      this.settleOn();
      return;
    }
    const at = now();
    this.sample(from);
    from.setVolume(this.host.volume() * (1 - this.faded()));
    if (at < this.fadeFrom + FADE_MS + CHECK_MS) {
      return;
    }
    const apart = this.normalLine.value() - p.line();
    if (Number.isNaN(apart) && at < this.fadeFrom + 2000) {
      return;
    }
    this.host.note(`sing: on, ${show(apart)} apart`, null);
    hilog.warn(DOMAIN, TAG, 'on at %{public}s after %{public}s, %{public}s apart',
      show(this.host.position()), show(at - this.since), show(apart));
    if (Math.abs(apart) > IN_STEP_MS && Math.abs(apart) < FAR_MS) {
      // The output stumbled just when they met: back to where the song was.
      p.shift(apart);
    }
    this.settleOn();
  }

  private settleOn(): void {
    this.dropNormal();
    this.sing?.measure(false);
    this.enter('ON');
  }

  // ---- going off ----

  private leave(): void {
    const p = this.sing;
    if (this.phase === 'JOINED') {
      this.settleOn();
    }
    if (p === null || this.phase !== 'ON') {
      if (this.phase === 'OPENING' || this.phase === 'HOLDING' || this.phase === 'QUIET') {
        this.dropSing();
        this.enter('NONE');
      }
      return;
    }
    this.offAt = now();
    p.cutOut();
    p.measure(true);
    // Were it still on its way after coming on: soon, now.
    p.slide(0);
    this.enter('LEAVING');
    this.tries = 0;
    this.disturbed = false;
    this.reopened = 0;
    this.meetingSince = 0;
    this.openNormal();
  }

  /** Opens the song on the normal player, unheard. */
  private openNormal(): void {
    this.aim = 'OPENING';
    this.sent = false;
    const token = ++this.opening;
    const item = this.host.item();
    this.host.run(async (): Promise<void> => {
      if (token !== this.opening || item === null) {
        return;
      }
      const normal = await this.host.normal();
      if (token !== this.opening) {
        return;
      }
      if (normal.state() !== 'idle') {
        await normal.reset();
      }
      if (token !== this.opening) {
        return;
      }
      this.normal = normal;
      try {
        await normal.setSource(item);
      } catch (e) {
        if (token === this.opening) {
          this.stay(describe(e as BusinessError));
        }
      }
    });
  }

  private goOff(p: SingPlayer): void {
    const at = now();
    const normal = this.normal;
    if (at - this.offAt > LEAVE_TIMEOUT_MS) {
      this.stay('takes too long');
      return;
    }
    if (normal === null || this.aim === 'OPENING') {
      return;
    }
    if (!this.host.playing() || !this.host.wantsPlay()) {
      this.leaveQuietly(normal, at);
      return;
    }
    this.pausedSince = 0;
    const own = p.line();
    const duration = this.host.duration();
    if (duration !== null && duration > 0 && duration - this.host.position() < LAST_MS) {
      this.stay('the song is nearly over');
      return;
    }
    switch (this.aim) {
      case 'QUIET':
        this.aimAgain(normal);
        break;
      case 'READY':
        if (normal.state() === 'playing') {
          // Told to play just before it was to go elsewhere.
          this.halt(normal, at);
        } else if (!Number.isNaN(own)) {
          if (this.meetingSince === 0) {
            this.meetingSince = at;
          }
          this.aim = 'SEEKING';
          this.askedAt = at;
          this.target = Math.round(own + at + this.lead + Math.max(0, this.lag));
          this.sought = this.target;
          this.skew = 0;
          this.skewKnown = false;
          this.sent = true;
          p.askSkew(this.sought);
          normal.seek(this.sought);
        }
        break;
      case 'ARMED': {
        if (Number.isNaN(own)) {
          return;
        }
        // Told [lag] before the Sing player gets there.
        const late = own + at - (this.target - this.lag);
        if (late < -(this.lead + Math.max(0, this.lag) + ASTRAY_MS)) {
          this.aimAgain(normal);
        } else if (late > -STEP_MS / 2) {
          // Late or not: it would have to be opened anew.
          this.late = late;
          this.measured = false;
          this.stumbled = false;
          this.aim = 'MEETING';
          this.askedAt = at;
          this.normalSince = at;
          this.normalLine.clear();
          this.command(normal.play());
        }
        break;
      }
      case 'MEETING':
        this.approach(p, normal, own, at);
        break;
      default:
        break;
    }
  }

  /** Both play, the normal one unheard: the Sing player's song slides into step with it, then they cross over. */
  private approach(p: SingPlayer, normal: EnginePlayer, own: number, at: number): void {
    if (normal.state() !== 'playing') {
      this.normalSince = at;
      this.normalLine.clear();
      if (at - this.askedAt > START_TIMEOUT_MS) {
        this.reopen();
      }
      return;
    }
    this.askedAt = at;
    this.sample(normal);
    if (Number.isNaN(own)) {
      // It stands, and the normal one goes on: how far apart they are is seen once it goes on too.
      this.stumbled = true;
      this.meetingSince = at;
      return;
    }
    if (at - this.normalSince < SETTLE_MS) {
      return;
    }
    const apart = this.normalLine.value() - this.skew - own;
    const known = !Number.isNaN(apart) && this.skewKnown;
    if (known && !this.measured) {
      this.measured = true;
      this.tries++;
      this.learn(apart);
    }
    const far = Math.abs(apart);
    const last = this.tries >= MAX_TRIES && !this.stumbled;
    const within = far <= (last ? LAST_SLIDE_MS : SLIDE_MS);
    if (known && far <= IN_STEP_MS) {
      if (p.settled()) {
        this.cross(p, normal, apart, 0);
        return;
      }
    } else if (known && within) {
      if (p.settled()) {
        p.slide(apart);
      }
    } else if (known && !last) {
      this.command(normal.pause());
      this.aim = 'READY';
      return;
    }
    if ((known && !within) || at - this.meetingSince > MEET_TIMEOUT_MS) {
      // Its line may be too unsteady to go by: about there, then.
      const about = known ? apart : this.host.exactTime(normal) - at - this.skew - own;
      if (!this.skewKnown) {
        this.stay('where the normal player is is not known');
      } else if (Math.abs(about) > MOST_JUMP_MS) {
        this.stay(`the normal player is ${show(about)} apart`);
      } else {
        this.cross(p, normal, about, DIP_MS);
      }
    }
  }

  /** It was [apart] ahead of the Sing player when it had started: the next time it is told to start by that much later. */
  private learn(apart: number): void {
    const off = apart + this.late;
    hilog.warn(DOMAIN, TAG, 'the normal player started %{public}s apart; told %{public}s before, %{public}s late',
      show(apart), show(this.lag), show(this.late));
    // The first start after a seek is one of its own; those after it are like any other.
    const odd = this.disturbed && this.lagKnown;
    this.disturbed = false;
    if (this.stumbled || odd) {
      return;
    }
    this.lag = Math.min(MOST_START_MS, Math.max(-MOST_START_MS, this.lag - (this.lagKnown ? off / 2 : off)));
    this.lagKnown = true;
  }

  /** The normal player hangs: once more from the start, then the song plays out as it is. */
  private reopen(): void {
    if (++this.reopened > 2) {
      this.stay('the normal player does not start');
      return;
    }
    hilog.warn(DOMAIN, TAG, 'the normal player does not start: opened again');
    this.normal = null;
    this.openNormal();
  }

  /** With [dip], one after the other: they aren't in step, and the song jumps by what they are apart. */
  private cross(p: SingPlayer, normal: EnginePlayer, apart: number, dip: number): void {
    const at = now();
    this.host.note(`sing: off, ${show(apart)} apart${dip > 0 ? ', not in step' : ''}`, null);
    hilog.warn(DOMAIN, TAG, 'off at %{public}s after %{public}s (%{public}d started), %{public}s apart%{public}s',
      show(this.host.position()), show(at - this.offAt), this.tries, show(apart), dip > 0 ? ', not in step' : '');
    this.fadeFrom = at + MIXED_LATER_MS;
    this.dip = dip;
    this.normal = null;
    this.enter('LEFT');
    p.fade(0, dip > 0 ? dip : FADE_MS);
    this.host.adopt(normal, 0, this.sought);
  }

  private leaveQuietly(normal: EnginePlayer, at: number): void {
    if (this.aim === 'QUIET' || this.aim === 'SEEKING') {
      return;
    }
    if (normal.state() === 'playing') {
      if (this.halt(normal, at)) {
        this.aim = 'READY';
      }
      return;
    }
    if (this.host.wantsPlay()) {
      this.pausedSince = 0;
    } else if (this.pausedSince === 0) {
      this.pausedSince = at;
    } else if (at - this.pausedSince > PAUSED_MS) {
      if (this.spent(normal)) {
        this.openNormal();
        return;
      }
      this.aim = 'QUIET';
      this.sent = true;
      this.sought = Math.floor(this.host.position());
      normal.seek(this.sought);
    }
  }

  /** Pauses the normal player, and gives it time to do so. */
  private halt(normal: EnginePlayer, at: number): boolean {
    if (at - this.askedAt <= 300) {
      return false;
    }
    this.askedAt = at;
    this.command(normal.pause());
    return true;
  }

  /** Sent somewhere twice before it ever played, a player may stay silent for good (a FLAC on a MateBook). */
  private spent(normal: EnginePlayer): boolean {
    return this.sent && normal.state() === 'prepared';
  }

  /** The normal player is to go elsewhere. */
  private aimAgain(normal: EnginePlayer): void {
    if (this.spent(normal)) {
      this.openNormal();
    } else {
      this.aim = 'READY';
    }
  }

  private onSkew(p: SingPlayer, at: number, skew: number): void {
    if (p !== this.sing || this.phase !== 'LEAVING' || at !== this.sought) {
      return;
    }
    if (Number.isNaN(skew)) {
      this.stay('where the normal player would be is not known');
      return;
    }
    if (skew !== 0) {
      hilog.warn(DOMAIN, TAG, 'the normal player says %{public}s too much there', show(skew));
    }
    this.skew = skew;
    this.skewKnown = true;
  }

  /** The Sing player's place changed: the normal one goes after it again. */
  private retry(): void {
    if (this.aim === 'OPENING') {
      return;
    }
    const normal = this.normal;
    if (normal !== null && normal.state() === 'playing') {
      this.command(normal.pause());
    }
    this.tries = 0;
    this.disturbed = true;
    this.meetingSince = 0;
    this.offAt = now();
    if (normal !== null) {
      this.aimAgain(normal);
    }
  }

  /** The Sing player plays the song out, with its vocals. */
  private stay(why: string): void {
    hilog.warn(DOMAIN, TAG, 'off, but this song plays out: %{public}s', why);
    this.dropNormal();
    this.sing?.measure(false);
    this.enter('STAYING');
  }

  private left(p: SingPlayer): void {
    const lead = this.host.player();
    // Paused in the middle of it: that is the end of it too.
    const over = !this.host.wantsPlay() || now() > this.fadeFrom + this.dip + FADE_MS + STEP_MS * 2;
    if (lead !== null) {
      lead.setVolume(this.host.volume() * (over ? 1 : this.faded(this.dip)));
    }
    if (over) {
      this.dropSing();
      this.enter('NONE');
      this.sync();
    }
  }

  // ---- either ----

  private step(): void {
    const p = this.sing;
    if (p === null) {
      this.enter('NONE');
      return;
    }
    switch (this.phase) {
      case 'OPENING':
        if (now() - this.since > OPEN_TIMEOUT_MS) {
          this.giveUp('timeout', null);
        }
        break;
      case 'HOLDING':
        this.hold(p);
        break;
      case 'JOINED':
        this.join(p);
        break;
      case 'LEAVING':
        this.goOff(p);
        break;
      case 'LEFT':
        this.left(p);
        break;
      default:
        break;
    }
  }

  private enter(phase: Phase): void {
    this.phase = phase;
    this.since = now();
    this.pausedSince = 0;
    this.lineSince = 0;
    this.holdingSince = 0;
    this.armed = false;
    const moving = phase !== 'NONE' && phase !== 'ON' && phase !== 'STAYING' && phase !== 'QUIET';
    if (moving && this.timer === -1) {
      this.timer = setInterval(() => this.step(), STEP_MS);
    } else if (!moving && this.timer !== -1) {
      clearInterval(this.timer);
      this.timer = -1;
    }
  }

  /** The normal player says where it is. */
  private sample(p: EnginePlayer): void {
    const before = now();
    const at = this.host.exactTime(p);
    const after = now();
    if (after - before < 3) {
      // Whole ms, rounded down.
      this.normalLine.add(at + 0.5 - (before + after) / 2);
    }
  }

  /** How far the players have changed over, 0–1; it begins [later] than the other one's part of it. */
  private faded(later: number = 0): number {
    return Math.min(1, Math.max(0, (now() - this.fadeFrom - later) / FADE_MS));
  }

  private command(done: Promise<void>): void {
    done.catch((e: BusinessError) => {
      hilog.warn(DOMAIN, TAG, 'a player refused: %{public}s', describe(e));
    });
  }

  /** Another song (or none): neither player of this one is needed. */
  private forget(): void {
    this.dropNormal();
    this.dropSing();
    this.enter('NONE');
  }

  private dropSing(): void {
    const p = this.sing;
    this.sing = null;
    if (p !== null) {
      this.command(p.release());
    }
  }

  private dropNormal(): void {
    this.opening++;
    const p = this.normal;
    this.normal = null;
    if (p === null) {
      return;
    }
    p.setVolume(0);
    this.host.run(async (): Promise<void> => {
      // By now it may be the engine's again.
      if (p !== this.host.player() && p !== this.normal && p.state() !== 'idle' && p.state() !== 'released') {
        await p.reset();
      }
    });
  }

  /** It didn't come on: the normal player never noticed. */
  private giveUp(reason: SingReason, detail: string | null): void {
    this.fail(reason, detail);
    this.dropSing();
    this.enter('NONE');
    this.publish();
  }

  /** Off, as on Android: the next song doesn't run into the same again. */
  private fail(reason: SingReason, detail: string | null): void {
    hilog.warn(DOMAIN, TAG, 'failed (%{public}s): %{public}s', reason, detail !== null ? detail : '');
    this.host.note(`sing failed: ${reason}`, detail);
    this.wanted = false;
    this.failure = reason;
    this.failures++;
  }

  private unavailable(): SingReason | null {
    const item = this.host.item();
    if (item === null || (this.phase === 'NONE' && this.host.over())) {
      return 'noSource';
    }
    return this.host.foreign(item) ? 'provider' : null;
  }

  private publish(): void {
    const s = new SingStatus();
    s.enabled = this.wanted;
    s.gain = this.gain;
    s.failures = this.failures;
    if (!this.wanted) {
      s.state = this.failure !== null ? 'failed' : 'off';
      s.reason = this.failure;
    } else if (this.phase === 'JOINED' || this.phase === 'ON') {
      s.state = 'on';
      s.progress = 1;
    } else {
      s.reason = this.unavailable();
      s.state = s.reason !== null ? 'unavailable' : 'preparing';
      if (this.phase === 'OPENING') {
        s.progress = 0.2;
      } else if (this.phase === 'HOLDING' || this.phase === 'QUIET') {
        s.progress = this.lineSince > 0 ? 0.9 : 0.6;
      }
    }
    const was = this.status;
    if (s.enabled === was.enabled && s.state === was.state && s.reason === was.reason && s.gain === was.gain &&
      s.progress === was.progress && s.failures === was.failures) {
      return;
    }
    this.status = s;
    this.listeners.forEach((l: SingListener) => l(s));
  }
}

function show(value: number): string {
  return Number.isNaN(value) ? 'unknown' : `${value.toFixed(1)} ms`;
}

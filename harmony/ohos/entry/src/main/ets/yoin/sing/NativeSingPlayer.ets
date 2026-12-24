import { audio } from '@kit.AudioKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { fileIo as fs } from '@kit.CoreFileKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import sing, { NativePlayer, NativeSource } from 'libyoinsing.so';
import { QueueItem } from '../playback/QueueItem';
import { SingPlayer, SingPlayerEvents } from './SingEngine';

const TAG = 'YoinSing';
const DOMAIN = 0x590b;
const FILE_SCHEME = 'file://';

/** In step with PlayerEvent in cpp/sing/player.h. */
enum NativeEvent {
  PREPARED = 0,
  PLAYING = 1,
  PAUSED = 2,
  COMPLETED = 3,
  TIME = 4,
  SEEK_DONE = 5,
  DURATION = 6,
  BUFFERING = 7,
  INTERRUPT = 8,
  DEVICE_GONE = 9,
  VOCALS = 10,
  ERROR = 11,
  JOINED = 12,
  SKEW = 13
}

/**
 * [SingPlayer] over the native player (cpp/sing/player.h), one of which plays one source. Loaded by SingEngine.ets
 * only: importing this file loads the library.
 */
export class NativeSingPlayer implements SingPlayer {
  private readonly events: SingPlayerEvents;
  private readonly cacheDir: string;
  private player: NativePlayer | null = null;
  private item: QueueItem | null = null;
  private current: string = 'idle';
  private startMs: number = 0;
  private originMs: number = 0;
  private volume: number = 1;
  private vocalGain: number = 1;
  private held: boolean = false;

  constructor(events: SingPlayerEvents, cacheDir: string) {
    this.events = events;
    this.cacheDir = cacheDir;
  }

  static isSupported(): Promise<boolean> {
    return sing.isSupported();
  }

  state(): string {
    return this.current;
  }

  async setSource(item: QueueItem): Promise<void> {
    this.item = item;
    this.enter('initialized');
  }

  startAt(ms: number, originMs: number): void {
    this.startMs = ms;
    this.originMs = originMs;
  }

  hold(): void {
    this.held = true;
  }

  /** Opens the source; 'prepared' follows, or an error. The renderer plays as music by itself. */
  async prepareForMusic(): Promise<void> {
    const item = this.item;
    if (item === null || this.player !== null) {
      return;
    }
    const file = openLocal(item);
    const source: NativeSource = {
      cacheDir: this.cacheDir,
      startMs: this.startMs,
      originMs: this.originMs,
      vocalGain: this.vocalGain,
      held: this.held
    };
    if (file !== null) {
      source.fd = file.fd;
    } else if (item.viaCache()) {
      // Dart's stream cache: it adds the server's headers itself.
      source.url = item.streamUri();
    } else {
      source.url = item.uri;
      source.headers = item.headers;
    }
    // Events of a player closed meanwhile (reset, then another source) must not reach the next one's.
    let mine: NativePlayer | null = null;
    try {
      mine = sing.open(source, (event: number, a: number, b: number, text: string) => {
        if (mine !== null && mine === this.player) {
          this.onEvent(event, a, b, text);
        }
      });
    } finally {
      if (file !== null) {
        fs.closeSync(file);
      }
    }
    this.player = mine;
    sing.setVolume(mine, this.volume);
  }

  async play(): Promise<void> {
    if (this.player !== null) {
      sing.play(this.player);
    }
  }

  async pause(): Promise<void> {
    if (this.player !== null) {
      sing.pause(this.player);
    }
  }

  seek(ms: number): void {
    if (this.player !== null) {
      sing.seek(this.player, ms);
    }
  }

  seekFrom(ms: number, originMs: number): void {
    if (this.player !== null) {
      sing.seek(this.player, ms, originMs);
    }
  }

  askSkew(ms: number): void {
    if (this.player !== null) {
      sing.askSkew(this.player, ms);
    }
  }

  async reset(): Promise<void> {
    await this.close();
    this.enter('idle');
  }

  async release(): Promise<void> {
    await this.close();
    this.enter('released');
  }

  currentTime(): number {
    return this.player !== null ? sing.position(this.player) : 0;
  }

  duration(): number {
    return this.player !== null ? sing.duration(this.player) : 0;
  }

  setVolume(volume: number): void {
    this.volume = volume;
    if (this.player !== null) {
      sing.setVolume(this.player, volume);
    }
  }

  cutIn(gain: number): void {
    this.vocalGain = gain;
    if (this.player !== null) {
      sing.cutIn(this.player, gain);
    }
  }

  cutOut(): void {
    this.vocalGain = 1;
    if (this.player !== null) {
      sing.cutOut(this.player);
    }
  }

  setVocalGain(gain: number): void {
    this.vocalGain = gain;
    if (this.player !== null) {
      sing.setVocalGain(this.player, gain);
    }
  }

  join(line: number, fadeMs: number): void {
    if (this.player !== null) {
      sing.join(this.player, line, fadeMs);
    }
  }

  letGo(): void {
    this.held = false;
    if (this.player !== null) {
      sing.letGo(this.player);
    }
  }

  fade(level: number, ms: number): void {
    if (this.player !== null) {
      sing.fade(this.player, level, ms);
    }
  }

  shift(ms: number): void {
    if (this.player !== null) {
      sing.shift(this.player, ms);
    }
  }

  slide(ms: number): void {
    if (this.player !== null) {
      sing.slide(this.player, ms);
    }
  }

  settled(): boolean {
    return this.player === null || sing.settled(this.player);
  }

  measure(on: boolean): void {
    if (this.player !== null) {
      sing.measure(this.player, on);
    }
  }

  line(): number {
    return this.player !== null ? sing.line(this.player) : NaN;
  }

  private async close(): Promise<void> {
    const player = this.player;
    this.player = null;
    this.item = null;
    this.startMs = 0;
    this.originMs = 0;
    this.held = false;
    if (player !== null) {
      await sing.close(player);
    }
  }

  private enter(state: string): void {
    if (this.current !== state) {
      this.current = state;
      this.events.onState(state);
    }
  }

  private onEvent(event: number, a: number, b: number, text: string): void {
    switch (event) {
      case NativeEvent.PREPARED:
        this.enter('prepared');
        break;
      case NativeEvent.PLAYING:
        this.enter('playing');
        break;
      case NativeEvent.PAUSED:
        this.enter('paused');
        break;
      case NativeEvent.COMPLETED:
        this.enter('completed');
        break;
      case NativeEvent.TIME:
        this.events.onTime(a);
        break;
      case NativeEvent.SEEK_DONE:
        this.events.onSeekDone(a);
        break;
      case NativeEvent.DURATION:
        this.events.onDuration(a);
        break;
      case NativeEvent.BUFFERING: {
        const buffering = this.events.onBuffering;
        if (buffering !== undefined) {
          buffering(a === 1);
        }
        break;
      }
      case NativeEvent.INTERRUPT: {
        const ends = b === audio.InterruptHint.INTERRUPT_HINT_RESUME || b === audio.InterruptHint.INTERRUPT_HINT_UNDUCK;
        const info: audio.InterruptEvent = {
          eventType: ends ? audio.InterruptType.INTERRUPT_TYPE_END : audio.InterruptType.INTERRUPT_TYPE_BEGIN,
          forceType: a as audio.InterruptForceType,
          hintType: b as audio.InterruptHint
        };
        this.events.onInterrupt(info);
        break;
      }
      case NativeEvent.DEVICE_GONE:
        this.events.onDeviceGone();
        break;
      case NativeEvent.VOCALS:
        this.events.onVocals(a === 1);
        break;
      case NativeEvent.JOINED:
        this.held = false;
        this.events.onJoined(a);
        break;
      case NativeEvent.SKEW:
        this.events.onSkew(a, text.length > 0 ? NaN : b / 1000);
        break;
      case NativeEvent.ERROR: {
        hilog.warn(DOMAIN, TAG, 'error %{public}d at %{public}s', a, text);
        this.current = 'error';
        const error: BusinessError = { code: a, name: 'SingPlayer', message: text };
        this.events.onError(error);
        break;
      }
      default:
        break;
    }
  }
}

/** The downloaded copy, open; null when there is none (any more): the song streams then. */
function openLocal(item: QueueItem): fs.File | null {
  const local = item.localUri;
  if (local === undefined || !local.startsWith(FILE_SCHEME)) {
    return null;
  }
  try {
    return fs.openSync(decodeURIComponent(local.substring(FILE_SCHEME.length)), fs.OpenMode.READ_ONLY);
  } catch (e) {
    return null;
  }
}

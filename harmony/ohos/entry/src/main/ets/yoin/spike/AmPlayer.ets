// Apple Music as an EnginePlayer (docs/applemusic.md, Phase 3). Personal builds only: spike branch.
//
// A queue item with uri `yoin-am:<catalogId>` plays here instead of AVPlayer. The engine's state
// machine, queue, AVSession and interrupts stay the engine's; this class only makes sound:
//   prepare: credentials -> developer token -> webPlayback -> cbcp256 media playlist -> init segment
//            -> certificate -> SPC (Apple, TaskPool) -> license -> context + Pastis decryptor -> amOpen
//   play:    feed loop (HTTP range per segment, decrypt + decode in native on a TaskPool thread),
//            kept ~20 s ahead; a 250 ms status poll reports time, the end and interrupts.
// No token, license or audio byte is logged; decrypted audio stays in native memory.
import { taskpool, util } from '@kit.ArkTS';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { common } from '@kit.AbilityKit';
import { audio } from '@kit.AudioKit';
import { http } from '@kit.NetworkKit';
import { EnginePlayer, EnginePlayerEvents } from '../playback/EnginePlayer';
import { QueueItem } from '../playback/QueueItem';
import { AppleMusicAuthHost } from '../applemusic/AppleMusicAuthHost';
import {
  AmCreds, deviceIdFor, FAIRPLAY, fetchPart, findAppleMusicCredentials, HlsKey, HlsPart, nativeContext,
  nativeExchange, parseKeys, parseMedia, request, resolveUrl, WEB_PLAYBACK
} from './AmPhase1';

const DOMAIN = 0xA51;
const TAG = 'YoinAmPlayer';
/** Decoded audio kept ahead of the playhead before the feed loop waits. */
const AHEAD_MS = 20000;
const POLL_MS = 250;

export const AM_SCHEME = 'yoin-am';

@Concurrent
async function nativeFeed(segment: ArrayBuffer, startMs: number, isLast: boolean): Promise<string> {
  const m: ESObject = await import('libmusickit_probe_napi.so');
  return m.default.amFeed(segment, startMs, isLast) as string;
}

/** What prepare / feed throw; reported to the engine as a BusinessError (code: AVPlayer's IO error). */
class AmError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'AppleMusic';
  }
}

function failure(message: string): AmError {
  return new AmError(message);
}

function asBusinessError(message: string): BusinessError {
  const e: BusinessError = { code: 5400103, message: message, name: 'AppleMusic' };
  return e;
}

function sleep(ms: number): Promise<void> {
  return new Promise<void>((resolve: () => void) => setTimeout(resolve, ms));
}

/** Developer token and credentials, shared by every track; refreshed after 30 minutes. */
class AmSession {
  static creds: AmCreds | null = null;
  static token: string = '';
  static tokenAt: number = 0;
  static cert: Map<string, ArrayBuffer> = new Map();

  static async ensure(): Promise<void> {
    if (AmSession.creds === null) {
      AmSession.creds = await findAppleMusicCredentials();
      if (AmSession.creds === null) {
        throw failure('No Apple Music account');
      }
    }
    if (AmSession.token.length === 0 || Date.now() - AmSession.tokenAt > 30 * 60 * 1000) {
      AmSession.token = await AppleMusicAuthHost.fetchDeveloperToken((AmSession.creds as AmCreds).endpoint);
      AmSession.tokenAt = Date.now();
    }
  }

  static headers(): Record<string, string> {
    const creds = AmSession.creds as AmCreds;
    const h: Record<string, string> = {
      'Authorization': `Bearer ${AmSession.token}`,
      'X-Apple-Music-User-Token': creds.musicUserToken,
      'Content-Type': 'application/json',
      'Accept': 'application/json',
    };
    return h;
  }
}

export class AmPlayer implements EnginePlayer {
  private readonly events: EnginePlayerEvents;
  private readonly context: common.Context;
  private readonly native: ESObject;
  private stateName: string = 'idle';
  private adamId: string = '';
  private parts: HlsPart[] = [];
  /** Start of each media segment (ms), and the total. */
  private starts: number[] = [];
  private durationMs: number = 0;
  private cursor: number = 0;
  private generation: number = 0;
  private positionMs: number = 0;
  private poller: number = -1;
  private feeding: boolean = false;
  private underrunsSeen: number = 0;
  /** The current song's key and Apple endpoints, kept so the license can be renewed mid-song. */
  private key: HlsKey | null = null;
  private certUrl: string = '';
  private keyServerUrl: string = '';
  /** When the license was obtained, and Apple's renew-after (a decryptor stops working after it). */
  private licenseAt: number = 0;
  private renewAfterMs: number = 0;

  private constructor(events: EnginePlayerEvents, context: common.Context, native: ESObject) {
    this.events = events;
    this.context = context;
    this.native = native;
  }

  /** The factory EntryAbility registers for `yoin-am:` (EnginePlayers.register). */
  static async create(events: EnginePlayerEvents, context: common.Context): Promise<EnginePlayer> {
    const m: ESObject = await import('libmusickit_probe_napi.so');
    const loaded: string = m.default.fhLoad();
    if (loaded !== 'ok') {
      throw failure(`Apple libraries: ${loaded}`);
    }
    return new AmPlayer(events, context, m.default);
  }

  state(): string {
    return this.stateName;
  }

  private setState(state: string): void {
    this.stateName = state;
    this.events.onState(state);
  }

  async setSource(item: QueueItem): Promise<void> {
    this.generation++;
    this.adamId = item.uri.substring(AM_SCHEME.length + 1);
    // AVPlayer reports 'initialized' asynchronously after the url is set; so do we.
    setTimeout(() => this.setState('initialized'), 0);
  }

  async prepareForMusic(): Promise<void> {
    const gen = this.generation;
    try {
      await this.acquire(gen);
      if (gen !== this.generation) {
        return;
      }
      this.setState('prepared');
      this.events.onDuration(this.durationMs);
    } catch (e) {
      if (gen === this.generation) {
        const message = e instanceof Error ? (e as Error).message : 'prepare failed';
        hilog.warn(DOMAIN, TAG, 'prepare failed: %{public}s', message);
        this.events.onError(asBusinessError(message));
      }
    }
  }

  /** Everything up to an open native stream for [adamId]; throws on any failure. */
  private async acquire(gen: number): Promise<void> {
    await AmSession.ensure();
    const wp = await request(WEB_PLAYBACK, http.RequestMethod.POST, AmSession.headers(),
      JSON.stringify({ 'salableAdamId': this.adamId }));
    if (wp.responseCode !== 200) {
      throw failure(`webPlayback HTTP ${wp.responseCode}`);
    }
    const wpJson = JSON.parse(wp.result as string) as Record<string, Object>;
    const songList = wpJson['songList'] as Array<Record<string, Object>> | undefined;
    if (!songList || songList.length === 0) {
      const failureType = `${wpJson['failureType'] ?? '-'}`;
      // 3082: the account's explicit-content restriction (Dart names it: errorKindOf).
      throw failure(failureType === '3082' ? 'apple_music_content_restricted (3082)' : `Not playable (${failureType})`);
    }
    const song = songList[0];
    const assets = (song['assets'] as Array<Record<string, Object>>) ?? [];
    const pick = assets.find((a: Record<string, Object>) => `${a['flavor']}`.includes('cbcp256')) ??
      assets.find((a: Record<string, Object>) => `${a['flavor']}`.includes('cbcp'));
    if (!pick) {
      throw failure('No AAC asset');
    }
    const certUrl = `${song['hls-key-cert-url'] ?? ''}`;
    const keyServerUrl = `${song['hls-key-server-url'] ?? ''}`;
    let playlistUrl = `${pick['URL']}`;
    let pl = await request(playlistUrl, http.RequestMethod.GET, {});
    let text = pl.result as string;
    if (text.includes('#EXT-X-STREAM-INF')) {
      const lines = text.split('\n').map((l: string) => l.trim());
      const variant = lines.find((l: string, i: number) => i > 0 && lines[i - 1].startsWith('#EXT-X-STREAM-INF') && l.length > 0);
      if (variant) {
        playlistUrl = resolveUrl(playlistUrl, variant);
        pl = await request(playlistUrl, http.RequestMethod.GET, {});
        text = pl.result as string;
      }
    }
    const parts = parseMedia(text, playlistUrl);
    const durations = text.split('\n').filter((l: string) => l.startsWith('#EXTINF:'))
      .map((l: string) => Math.round((Number(l.substring(8).split(',')[0]) || 0) * 1000));
    if (!text.includes('#EXT-X-MAP:') || parts.length < 2 || durations.length !== parts.length - 1) {
      throw failure('Unexpected playlist');
    }
    const key = parseKeys(text).find((k: HlsKey) => k.keyFormat === FAIRPLAY && k.uri.startsWith('skd://'));
    if (key === undefined) {
      throw failure('No FairPlay key');
    }
    this.key = key;
    this.certUrl = certUrl;
    this.keyServerUrl = keyServerUrl;
    await this.obtainLicense();
    const init = await fetchPart(parts[0]);
    if (init === null) {
      throw failure('init segment');
    }
    if (gen !== this.generation) {
      return;
    }
    // Start silent; the engine sets the real volume on 'prepared'.
    const opened: string = this.native.amOpen(init, 0);
    if (!opened.startsWith('ok')) {
      throw failure(`open: ${opened}`);
    }
    this.parts = parts.slice(1);
    this.starts = [];
    let t = 0;
    durations.forEach((d: number) => {
      this.starts.push(t);
      t += d;
    });
    this.durationMs = t;
    this.cursor = 0;
    this.positionMs = 0;
    this.underrunsSeen = 0;
    hilog.info(DOMAIN, TAG, 'prepared %{public}s: %{public}d segments, %{public}d ms', this.adamId,
      this.parts.length, this.durationMs);
  }

  /**
   * Certificate -> SPC -> license -> context + a fresh Pastis decryptor for the current song.
   * Runs at prepare and again whenever the license nears Apple's renew-after: past it, every
   * sample fails to decrypt (seen on the device after a 14-minute pause).
   */
  private async obtainLicense(): Promise<void> {
    const key = this.key as HlsKey;
    let cert = AmSession.cert.get(this.certUrl);
    if (cert === undefined) {
      const res = await request(this.certUrl, http.RequestMethod.GET, { 'Accept': '*/*' }, undefined, true);
      if (res.responseCode !== 200) {
        throw failure(`certificate HTTP ${res.responseCode}`);
      }
      cert = res.result as ArrayBuffer;
      AmSession.cert.set(this.certUrl, cert);
    }
    await AmSession.ensure();
    // TaskPool moves ArrayBuffer arguments: hand it a copy so the cached certificate stays usable.
    const spc = await taskpool.execute(nativeExchange, deviceIdFor(this.context), this.adamId, cert.slice(0), key.uri,
      key.keyFormatVersions) as ArrayBuffer | string;
    if (typeof spc === 'string') {
      throw failure(`SPC: ${spc}`);
    }
    const body = JSON.stringify({
      'key-system': 'com.apple.fps',
      'isLibrary': false,
      'challenge': new util.Base64Helper().encodeToStringSync(new Uint8Array(spc)),
      'adamId': this.adamId,
      'uri': key.uri,
      'user-initiated': true,
    });
    const lic = await request(this.keyServerUrl, http.RequestMethod.POST, AmSession.headers(), body);
    if (lic.responseCode !== 200) {
      throw failure(`license HTTP ${lic.responseCode}`);
    }
    const licJson = JSON.parse(lic.result as string) as Record<string, Object>;
    const license = typeof licJson['license'] === 'string' ? licJson['license'] as string : '';
    if (license.length === 0) {
      throw failure(`license status ${licJson['status'] ?? '-'}`);
    }
    const ctx = await taskpool.execute(nativeContext, this.adamId, license) as string;
    if (!ctx.includes('decryptor created')) {
      throw failure(`context: ${ctx}`);
    }
    this.licenseAt = Date.now();
    const renewAfterS = Number(licJson['renew-after'] ?? 0);
    this.renewAfterMs = renewAfterS > 0 ? renewAfterS * 1000 : 600000;
  }

  /** Renew a minute before Apple's renew-after. */
  private licenseStale(): boolean {
    return this.renewAfterMs > 0 && Date.now() - this.licenseAt > this.renewAfterMs - 60000;
  }

  private async renewLicense(why: string): Promise<boolean> {
    try {
      await this.obtainLicense();
      hilog.info(DOMAIN, TAG, 'license renewed (%{public}s)', why);
      return true;
    } catch (e) {
      const message = e instanceof Error ? (e as Error).message : 'renewal failed';
      hilog.warn(DOMAIN, TAG, 'license renewal failed: %{public}s', message);
      this.events.onError(asBusinessError(message));
      return false;
    }
  }

  async play(): Promise<void> {
    const r: string = this.native.amPlay();
    if (r !== 'ok') {
      throw failure(`play: ${r}`);
    }
    this.setState('playing');
    this.startPolling();
    this.feed();
  }

  async pause(): Promise<void> {
    this.native.amPause();
    this.stopPolling();
    this.positionMs = this.readPosition();
    this.setState('paused');
  }

  seek(ms: number): void {
    const target = Math.max(0, Math.min(ms, this.durationMs));
    let index = 0;
    for (let i = 0; i < this.starts.length; i++) {
      if (this.starts[i] <= target) {
        index = i;
      }
    }
    this.generation++;
    this.native.amSeek(target);
    this.cursor = index;
    this.positionMs = target;
    if (this.stateName === 'completed') {
      this.stateName = 'paused';
    }
    this.feed();
    this.events.onSeekDone(target);
  }

  async reset(): Promise<void> {
    this.generation++;
    this.stopPolling();
    this.native.amClose();
    this.parts = [];
    this.positionMs = 0;
    this.setState('idle');
  }

  async release(): Promise<void> {
    await this.reset();
    this.stateName = 'released';
  }

  currentTime(): number {
    return this.stateName === 'playing' ? this.readPosition() : this.positionMs;
  }

  duration(): number {
    return this.durationMs;
  }

  setVolume(volume: number): void {
    this.native.amVolume(volume);
  }

  // ---- feeding and polling ----

  /** Feeds segments from [cursor] while this generation lasts, staying ~AHEAD_MS ahead. */
  private async feed(): Promise<void> {
    if (this.feeding) {
      return; // the running loop picks the new generation / cursor up
    }
    this.feeding = true;
    let retried = -1;
    try {
      while (this.cursor < this.parts.length && this.stateName !== 'idle' && this.stateName !== 'released') {
        const myGen = this.generation;
        const status: ESObject = this.native.amStatus();
        if ((status.bufferedMs as number) > AHEAD_MS) {
          await sleep(500);
          continue;
        }
        const index = this.cursor;
        if (this.licenseStale() && !(await this.renewLicense('renew-after'))) {
          return;
        }
        const bytes = await fetchPart(this.parts[index]);
        if (myGen !== this.generation) {
          continue; // a seek moved the cursor meanwhile
        }
        if (bytes === null) {
          this.events.onError(asBusinessError(`segment ${index} fetch failed`));
          return;
        }
        const isLast = index === this.parts.length - 1;
        const r = await taskpool.execute(nativeFeed, bytes, this.starts[index], isLast) as string;
        if (myGen !== this.generation) {
          continue;
        }
        if (!r.startsWith('ok') || r.includes('decrypt failed')) {
          hilog.warn(DOMAIN, TAG, 'feed %{public}d: %{public}s', index, r);
        }
        // A whole segment that would not decrypt: the license lapsed early. Renew once and feed it again.
        if (r.startsWith('ok 0 ') && r.includes('decrypt failed') && retried !== index) {
          retried = index;
          if (!(await this.renewLicense('decrypt failures'))) {
            return;
          }
          continue;
        }
        this.cursor = index + 1;
      }
    } finally {
      this.feeding = false;
    }
  }

  private readPosition(): number {
    const status: ESObject = this.native.amStatus();
    this.deliverInterrupt(status);
    return status.positionMs as number;
  }

  private startPolling(): void {
    if (this.poller !== -1) {
      return;
    }
    this.poller = setInterval(() => this.poll(), POLL_MS);
  }

  private stopPolling(): void {
    if (this.poller !== -1) {
      clearInterval(this.poller);
      this.poller = -1;
    }
  }

  private poll(): void {
    const status: ESObject = this.native.amStatus();
    this.positionMs = status.positionMs as number;
    this.events.onTime(this.positionMs);
    this.deliverInterrupt(status);
    if (status.deviceGone as boolean) {
      hilog.info(DOMAIN, TAG, 'output device gone');
      this.events.onDeviceGone();
    }
    const underruns = status.underruns as number;
    if (underruns > this.underrunsSeen + 20) {
      hilog.info(DOMAIN, TAG, 'underruns %{public}d (buffered %{public}d ms)', underruns, status.bufferedMs as number);
      this.underrunsSeen = underruns;
    }
    if (status.ended as boolean) {
      this.stopPolling();
      this.native.amPause();
      this.positionMs = this.durationMs;
      this.setState('completed');
    }
  }

  /** OHAudio interrupts, re-shaped as the AVPlayer event the engine already handles. */
  private deliverInterrupt(status: ESObject): void {
    const force = status.interruptForce as number;
    const hint = status.interruptHint as number;
    if (force < 0 || hint < 0) {
      return;
    }
    const event: audio.InterruptEvent = {
      eventType: audio.InterruptType.INTERRUPT_TYPE_BEGIN,
      forceType: force as audio.InterruptForceType,
      hintType: hint as audio.InterruptHint,
    };
    this.events.onInterrupt(event);
  }
}

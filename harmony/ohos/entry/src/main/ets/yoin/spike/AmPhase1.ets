// Apple Music Phase 1: one FootHill SPC/CKC round trip with the owner's own account
// (docs/applemusic.md, "Phase 1"). Spike branch only, personal builds only: never merged.
//
//   aa start -a EntryAbility -b com.gpo.yoin --ps yoinAmPhase1 auto --pb yoinQaSilent true
//
// "auto" picks the most recently played catalogue song; a numeric value is used as the adamId.
// Network calls are ArkTS (@kit.NetworkKit); every Apple C++ call runs on a TaskPool thread through
// libmusickit_probe_napi.so → libam_bridge.so (extern "C", every exception caught there).
// Nothing is played and nothing is decrypted: pass = Apple accepts the CKC (context set) and a
// Pastis decryptor can be built from it. No token, SPC or license is logged — only lengths, hosts
// and status codes.
import { taskpool, util } from '@kit.ArkTS';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { Want } from '@kit.AbilityKit';
import { http } from '@kit.NetworkKit';
import { asset } from '@kit.AssetStoreKit';
import { preferences } from '@kit.ArkData';
import { common } from '@kit.AbilityKit';
import { cryptoFramework } from '@kit.CryptoArchitectureKit';
import { AppleMusicAuthHost } from '../applemusic/AppleMusicAuthHost';

const DOMAIN = 0xA51
const TAG = 'MusicKitProbe'
const API = 'https://api.music.apple.com/v1'
export const WEB_PLAYBACK = 'https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/webPlayback'
export const FAIRPLAY = 'com.apple.streamingkeydelivery'

function log(text: string): void {
  hilog.info(DOMAIN, TAG, 'P1: %{public}s', text)
}

/** Scheme + host of a URL, never its path or query. */
export function hostOf(url: string): string {
  const m = url.match(/^([a-z]+:\/\/[^/?#]+)/i)
  return m ? m[1] : url.substring(0, 12)
}

// ---- native calls (TaskPool) ---------------------------------------------------------------------

@Concurrent
export async function nativeExchange(deviceId: string, adamId: string, cert: ArrayBuffer, keyUri: string,
  kfv: string): Promise<ArrayBuffer | string> {
  const m: ESObject = await import('libmusickit_probe_napi.so')
  const loaded: string = m.default.fhLoad()
  if (loaded !== 'ok') return `load: ${loaded}`
  const configured: string = m.default.fhConfig(deviceId)
  if (!configured.startsWith('rc=0')) return `config: ${configured}`
  const spc = m.default.fhExchange(adamId, cert, keyUri, kfv) as ArrayBuffer | string
  return typeof spc === 'string' ? `${spc} [${configured}]` : spc
}

@Concurrent
export async function nativeContext(adamId: string, license: string): Promise<string> {
  const m: ESObject = await import('libmusickit_probe_napi.so')
  const ctx: string = m.default.fhContext(adamId, license)
  if (!ctx.startsWith('rc=0')) return `context: ${ctx}`
  const d7: string = m.default.fhDecryptor(7, license, 0)
  const d5: string = d7.startsWith('rc=0') ? '(skipped)' : m.default.fhDecryptor(5, license, 0)
  return `context: ${ctx} | decryptor(7): ${d7} | decryptor(5): ${d5}`
}

@Concurrent
async function nativeDecode(init: ArrayBuffer, segments: ArrayBuffer[], renderSeconds: number,
  volume: number): Promise<string> {
  const m: ESObject = await import('libmusickit_probe_napi.so')
  return m.default.p2Decode(init, segments, renderSeconds, volume) as string
}

// ---- helpers -------------------------------------------------------------------------------------

export interface AmCreds {
  endpoint: string
  musicUserToken: string
}

export async function findAppleMusicCredentials(): Promise<AmCreds | null> {
  // A batch query may only return attributes; secrets are read one alias at a time.
  const list: asset.AssetMap = new Map()
  list.set(asset.Tag.RETURN_TYPE, asset.ReturnType.ATTRIBUTES)
  const aliases = (await asset.query(list))
    .map((item: asset.AssetMap) => item.get(asset.Tag.ALIAS))
    .filter((a: asset.Value | undefined) => a instanceof Uint8Array) as Uint8Array[]
  const decoder = util.TextDecoder.create('utf-8')
  for (const alias of aliases) {
    if (!decoder.decodeToString(alias).startsWith('profile_credentials.')) continue
    const one: asset.AssetMap = new Map()
    one.set(asset.Tag.ALIAS, alias)
    one.set(asset.Tag.RETURN_TYPE, asset.ReturnType.ALL)
    const found = await asset.query(one)
    if (found.length === 0) continue
    const secret = found[0].get(asset.Tag.SECRET)
    if (!(secret instanceof Uint8Array)) continue
    try {
      const json = JSON.parse(decoder.decodeToString(secret as Uint8Array)) as Record<string, Object>
      if (json['type'] === 'applemusic' && typeof json['musicUserToken'] === 'string' && typeof json['endpoint'] === 'string') {
        return { endpoint: json['endpoint'] as string, musicUserToken: json['musicUserToken'] as string }
      }
    } catch (e) {
      // not JSON: some other secret
    }
  }
  return null
}

export async function request(url: string, method: http.RequestMethod, headers: Record<string, string>,
  body?: string, binary?: boolean): Promise<http.HttpResponse> {
  const h = http.createHttp()
  try {
    return await h.request(url, {
      method: method,
      header: headers,
      extraData: body,
      expectDataType: binary ? http.HttpDataType.ARRAY_BUFFER : http.HttpDataType.STRING,
      connectTimeout: 20000,
      readTimeout: 20000,
    })
  } finally {
    h.destroy()
  }
}

export function resolveUrl(base: string, ref: string): string {
  if (/^[a-z]+:\/\//i.test(ref)) return ref
  if (ref.startsWith('/')) return hostOf(base) + ref
  const q = base.indexOf('?')
  const path = q >= 0 ? base.substring(0, q) : base
  return path.substring(0, path.lastIndexOf('/') + 1) + ref
}

export interface HlsKey {
  uri: string
  keyFormat: string
  keyFormatVersions: string
}

function attr(line: string, name: string): string {
  const m = line.match(new RegExp(`${name}=("([^"]*)"|[^,]*)`))
  if (!m) return ''
  return m[2] !== undefined ? m[2] : m[1]
}

export function parseKeys(playlist: string): HlsKey[] {
  const keys: HlsKey[] = []
  for (const raw of playlist.split('\n')) {
    const line = raw.trim()
    if (!line.startsWith('#EXT-X-KEY:') && !line.startsWith('#EXT-X-SESSION-KEY:')) continue
    const uri = attr(line, 'URI')
    if (uri.length === 0 || keys.some((k: HlsKey) => k.uri === uri)) continue
    keys.push({ uri: uri, keyFormat: attr(line, 'KEYFORMAT'), keyFormatVersions: attr(line, 'KEYFORMATVERSIONS') || '1' })
  }
  return keys
}

export interface HlsPart {
  uri: string
  length: number
  offset: number
}

/** EXT-X-MAP and the media segments, with their byte ranges (offset -1 = whole resource). */
export function parseMedia(playlist: string, base: string): HlsPart[] {
  const parts: HlsPart[] = []
  // The EXT-X-BYTERANGE that applies to the next URI line, if any.
  let pendingSpec: string | null = null
  const lastEnd: Map<string, number> = new Map()
  const range = (spec: string, uri: string): number[] => {
    const at = spec.indexOf('@')
    const length = Number(at >= 0 ? spec.substring(0, at) : spec)
    const offset = at >= 0 ? Number(spec.substring(at + 1)) : (lastEnd.get(uri) ?? 0)
    lastEnd.set(uri, offset + length)
    return [length, offset]
  }
  for (const raw of playlist.split('\n')) {
    const line = raw.trim()
    if (line.startsWith('#EXT-X-MAP:')) {
      const uri = resolveUrl(base, attr(line, 'URI'))
      const br = attr(line, 'BYTERANGE')
      const r = br.length > 0 ? range(br, uri) : [-1, -1]
      parts.push({ uri: uri, length: r[0], offset: r[1] })
    } else if (line.startsWith('#EXT-X-BYTERANGE:')) {
      pendingSpec = line.substring('#EXT-X-BYTERANGE:'.length)
    } else if (line.length > 0 && !line.startsWith('#')) {
      const uri = resolveUrl(base, line)
      if (pendingSpec !== null) {
        const r = range(pendingSpec, uri)
        parts.push({ uri: uri, length: r[0], offset: r[1] })
        pendingSpec = null
      } else {
        parts.push({ uri: uri, length: -1, offset: -1 })
      }
    }
  }
  return parts
}

export async function fetchPart(part: HlsPart): Promise<ArrayBuffer | null> {
  const headers: Record<string, string> = { 'Accept': '*/*' }
  if (part.offset >= 0 && part.length > 0) {
    headers['Range'] = `bytes=${part.offset}-${part.offset + part.length - 1}`
  }
  const res = await request(part.uri, http.RequestMethod.GET, headers, undefined, true)
  if (res.responseCode !== 200 && res.responseCode !== 206) return null
  return res.result as ArrayBuffer
}

// ---- the round trip ------------------------------------------------------------------------------

let started = false
/** Phase 2: media segments to fetch and decode after a passing round trip (0 = off). */
let phase2Segments = 0
/** Phase 2: seconds of decoded audio to send through OHAudio, and its stream volume (0 = silent). */
let phase2RenderSeconds = 5
let phase2Volume = 0

export function amPhase1Param(want: Want): string | undefined {
  const v = want.parameters?.['yoinAmPhase1']
  return typeof v === 'string' ? v as string : undefined
}

export function maybeRunAmPhase1(want: Want, context: common.Context): void {
  const param = amPhase1Param(want)
  if (param === undefined || started) return
  started = true
  const p2 = want.parameters?.['yoinAmPhase2']
  phase2Segments = typeof p2 === 'string' ? Math.max(0, Math.min(12, Number(p2) || 0)) : 0
  const rs = want.parameters?.['yoinAmPhase2Render']
  const vol = want.parameters?.['yoinAmPhase2Volume']
  phase2RenderSeconds = typeof rs === 'string' ? Math.max(0, Math.min(60, Number(rs) || 0)) : 5
  // A QA (silent) launch never makes sound, whatever else it asks for.
  const silent = want.parameters?.['yoinQaSilent'] === true
  phase2Volume = silent || typeof vol !== 'string' ? 0 : Math.max(0, Math.min(1, Number(vol) || 0))
  runPhase1(param, context).then((summary: string) => log(`SUMMARY ${summary}`))
    .catch((e: BusinessError | Error) => log(`SUMMARY FAIL exception ${(e as BusinessError).code ?? ''} ${e.message}`))
}

/**
 * The device identity FootHill binds keys to. Android hands it Settings.Secure.ANDROID_ID (16 hex
 * digits, stable per app and user); here a random one is made once and kept in app preferences.
 */
export function deviceIdFor(context: common.Context): string {
  const prefs = preferences.getPreferencesSync(context, { name: 'yoin_am_spike' })
  const existing = prefs.getSync('fhDeviceId', '') as string
  if (existing.length === 16) return existing
  const bytes = cryptoFramework.createRandom().generateRandomSync(8).data
  let id = ''
  bytes.forEach((b: number) => { id += (b < 16 ? '0' : '') + b.toString(16) })
  prefs.putSync('fhDeviceId', id)
  prefs.flushSync()
  return id
}

async function runPhase1(param: string, context: common.Context): Promise<string> {
  log(`start (param=${param === 'auto' ? 'auto' : 'adamId'})`)
  const deviceId = deviceIdFor(context)
  log(`device id ready (${deviceId.length} hex)`)
  const creds = await findAppleMusicCredentials()
  if (creds === null) return 'FAIL no Apple Music account on this device'
  log(`credentials found (mut length ${creds.musicUserToken.length})`)
  const developerToken = await AppleMusicAuthHost.fetchDeveloperToken(creds.endpoint)
  const apple: Record<string, string> = {
    'Authorization': `Bearer ${developerToken}`,
    'Music-User-Token': creds.musicUserToken,
    'X-Apple-Music-User-Token': creds.musicUserToken,
    'Accept': 'application/json',
  }

  // Storefront (diagnostics; also the X-Apple-Store-Front fallback).
  const sfRes = await request(`${API}/me/storefront`, http.RequestMethod.GET, apple)
  let storefront = ''
  if (sfRes.responseCode === 200) {
    const j = JSON.parse(sfRes.result as string) as Record<string, Object>
    const data = j['data'] as Array<Record<string, Object>>
    storefront = data.length > 0 ? `${data[0]['id']}` : ''
  }
  log(`storefront HTTP ${sfRes.responseCode} ${storefront}`)

  // Which song.
  let adamId = param
  if (param === 'auto' || !/^\d+$/.test(param)) {
    const rp = await request(`${API}/me/recent/played/tracks?types=songs,library-songs&limit=10`, http.RequestMethod.GET, apple)
    log(`recent tracks HTTP ${rp.responseCode}`)
    adamId = ''
    if (rp.responseCode === 200) {
      const j = JSON.parse(rp.result as string) as Record<string, Object>
      for (const item of (j['data'] as Array<Record<string, Object>>)) {
        const attrs = item['attributes'] as Record<string, Object> | undefined
        const pp = attrs?.['playParams'] as Record<string, Object> | undefined
        const candidate = `${pp?.['catalogId'] ?? item['id']}`
        if (/^\d+$/.test(candidate)) {
          adamId = candidate
          log(`song: ${attrs?.['name'] ?? '?'} (adamId ${adamId})`)
          break
        }
      }
    }
    if (adamId.length === 0) return 'FAIL no catalogue song in recent tracks'
  }

  // webPlayback (MusicKit JS sends exactly these headers and {salableAdamId}).
  const wpHeaders: Record<string, string> = {
    'Authorization': `Bearer ${developerToken}`,
    'X-Apple-Music-User-Token': creds.musicUserToken,
    'Content-Type': 'application/json',
    'Accept': 'application/json',
  }
  const wp = await request(WEB_PLAYBACK, http.RequestMethod.POST, wpHeaders, JSON.stringify({ 'salableAdamId': adamId }))
  log(`webPlayback HTTP ${wp.responseCode}`)
  if (wp.responseCode !== 200) return `FAIL webPlayback HTTP ${wp.responseCode}`
  const wpJson = JSON.parse(wp.result as string) as Record<string, Object>
  const songList = wpJson['songList'] as Array<Record<string, Object>> | undefined
  if (!songList || songList.length === 0) {
    return `FAIL webPlayback no songList (failureType=${wpJson['failureType'] ?? '-'} message=${wpJson['customerMessage'] ?? '-'})`
  }
  const song = songList[0]
  const assets = (song['assets'] as Array<Record<string, Object>>) ?? []
  log(`flavors: ${assets.map((a: Record<string, Object>) => `${a['flavor']}`).join(', ')}`)
  const pick = assets.find((a: Record<string, Object>) => `${a['flavor']}`.includes('cbcp')) ?? assets[0]
  if (!pick) return 'FAIL no assets'
  const m3u8Url = `${pick['URL']}`
  const certUrl = `${song['hls-key-cert-url'] ?? ''}`
  const keyServerUrl = `${song['hls-key-server-url'] ?? ''}`
  log(`asset ${pick['flavor']} at ${hostOf(m3u8Url)}; cert ${hostOf(certUrl)}; key server ${hostOf(keyServerUrl)}`)

  // Playlist → EXT-X-KEY.
  let playlistUrl = m3u8Url
  let pl = await request(playlistUrl, http.RequestMethod.GET, {})
  log(`m3u8 HTTP ${pl.responseCode} (${(pl.result as string).length} chars)`)
  if ((pl.result as string).includes('#EXT-X-STREAM-INF')) {
    const lines = (pl.result as string).split('\n').map((l: string) => l.trim())
    const variant = lines.find((l: string, i: number) => i > 0 && lines[i - 1].startsWith('#EXT-X-STREAM-INF') && l.length > 0)
    if (variant) {
      playlistUrl = resolveUrl(playlistUrl, variant)
      pl = await request(playlistUrl, http.RequestMethod.GET, {})
      log(`variant m3u8 HTTP ${pl.responseCode}`)
    }
  }
  const keys = parseKeys(pl.result as string)
  log(`keys: ${keys.map((k: HlsKey) => `${k.keyFormat || '-'} v${k.keyFormatVersions} ${k.uri.substring(0, 6)}…(${k.uri.length})`).join('; ')}`)
  const fpKeys = keys.filter((k: HlsKey) => k.keyFormat === FAIRPLAY && k.uri.startsWith('skd://'))
  if (fpKeys.length === 0) return 'FAIL no FairPlay key in the playlist'

  // Certificate.
  const certRes = await request(certUrl, http.RequestMethod.GET, { 'Accept': '*/*' }, undefined, true)
  const cert = certRes.result as ArrayBuffer
  log(`cert HTTP ${certRes.responseCode} (${cert.byteLength} bytes)`)
  if (certRes.responseCode !== 200 || cert.byteLength === 0) return 'FAIL certificate'

  // One round trip per FairPlay key (the stream's first key is usually a shared prefetch key).
  const results: string[] = []
  for (const key of fpKeys.slice(0, 3)) {
    const label = `${key.uri.substring(0, 6)}…(${key.uri.length})`
    const spc = await taskpool.execute(nativeExchange, deviceId, adamId, cert, key.uri, key.keyFormatVersions) as ArrayBuffer | string
    if (typeof spc === 'string') {
      log(`[${label}] exchange: ${spc}`)
      results.push(`${label} exchange-fail`)
      continue
    }
    log(`[${label}] SPC ${spc.byteLength} bytes`)
    const body = JSON.stringify({
      'key-system': 'com.apple.fps',
      'isLibrary': false,
      'challenge': new util.Base64Helper().encodeToStringSync(new Uint8Array(spc)),
      'adamId': adamId,
      'uri': key.uri,
      'user-initiated': true,
    })
    const licHeaders: Record<string, string> = {
      'Authorization': `Bearer ${developerToken}`,
      'X-Apple-Music-User-Token': creds.musicUserToken,
      'Content-Type': 'application/json',
      'Accept': '*/*',
    }
    let lic = await request(keyServerUrl, http.RequestMethod.POST, licHeaders, body)
    log(`[${label}] license HTTP ${lic.responseCode}`)
    if (lic.responseCode !== 200 && storefront.length > 0) {
      licHeaders['X-Apple-Store-Front'] = storefront
      lic = await request(keyServerUrl, http.RequestMethod.POST, licHeaders, body)
      log(`[${label}] license (with store front) HTTP ${lic.responseCode}`)
    }
    if (lic.responseCode !== 200) {
      results.push(`${label} license-HTTP-${lic.responseCode}`)
      continue
    }
    const licJson = JSON.parse(lic.result as string) as Record<string, Object>
    const license = typeof licJson['license'] === 'string' ? licJson['license'] as string : ''
    log(`[${label}] license status=${licJson['status'] ?? '-'} renew-after=${licJson['renew-after'] ?? '-'} length=${license.length}`)
    if (license.length === 0) {
      results.push(`${label} no-license(status ${licJson['status'] ?? '-'})`)
      continue
    }
    const ctx = await taskpool.execute(nativeContext, adamId, license) as string
    log(`[${label}] ${ctx}`)
    const passed = ctx.includes('decryptor created')
    results.push(`${label} ${passed ? 'PASS' : 'context/decryptor-fail'}`)
    if (passed && phase2Segments > 0) {
      await runPhase2(pl.result as string, playlistUrl, phase2Segments)
    }
  }
  const pass = results.some((r: string) => r.endsWith('PASS'))
  return `${pass ? 'PASS' : 'FAIL'} adamId=${adamId} :: ${results.join(' | ')}`
}

/**
 * Phase 2: the init segment and the first [count] media segments of the playlist, demuxed,
 * decrypted in memory by Apple's Pastis decryptor and decoded by OH_AudioCodec (napi_p2.cpp).
 * Logs the playlist's shape and the native report (counts and levels only).
 */
async function runPhase2(playlist: string, playlistUrl: string, count: number): Promise<void> {
  const parts = parseMedia(playlist, playlistUrl)
  const hasMap = playlist.includes('#EXT-X-MAP:')
  const ranged = parts.filter((p: HlsPart) => p.offset >= 0).length
  const uris = new Set<string>(parts.map((p: HlsPart) => p.uri)).size
  const durations = playlist.split('\n').filter((l: string) => l.startsWith('#EXTINF:'))
    .map((l: string) => Number(l.substring(8).split(',')[0]) || 0)
  const total = durations.reduce((a: number, b: number) => a + b, 0)
  log(`P2 playlist: ${parts.length} parts (map ${hasMap}), ${ranged} byte-ranged, ${uris} distinct URI(s), ${durations.length} segments, ${total.toFixed(1)} s`)
  if (!hasMap || parts.length < 2) {
    log('P2 SUMMARY FAIL no EXT-X-MAP / segments')
    return
  }
  const init = await fetchPart(parts[0])
  if (init === null) {
    log('P2 SUMMARY FAIL init segment')
    return
  }
  const segments: ArrayBuffer[] = []
  for (const part of parts.slice(1, 1 + count)) {
    const b = await fetchPart(part)
    if (b === null) {
      log('P2 segment fetch failed')
      break
    }
    segments.push(b)
  }
  log(`P2 fetched init ${init.byteLength} B + ${segments.length} segment(s) ${segments.map((b: ArrayBuffer) => b.byteLength).join('/')} B`)
  log(`P2 render ${phase2RenderSeconds} s at volume ${phase2Volume}`)
  const report = await taskpool.execute(nativeDecode, init, segments, phase2RenderSeconds, phase2Volume) as string
  report.split('\n').forEach((line: string) => log(`P2 ${line}`))
  log(`P2 SUMMARY ${report.includes('decrypted:') ? 'DONE' : 'FAIL'}`)
}

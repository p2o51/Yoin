import CoreML
import Foundation
import MusicKit

// The player's C ABI. Player and Now Playing calls return at once (the work is queued on the main
// thread, in call order); results come back as events (Common.swift). Token calls block their caller,
// which must not be the main thread, up to `timeout` seconds.
//
// engine: 0 = MusicKit (Apple Music song ids), 1 = AVQueuePlayer (URLs).

private func engineCall(_ engine: Int32, musicKit: @escaping @MainActor (MusicKitEngine) -> Void, av: @escaping @MainActor (AVEngine) -> Void) {
    switch Engine(rawValue: engine) {
    case .musicKit: onMain { musicKit(.shared) }
    case .av: onMain { av(.shared) }
    case nil: say("unknown engine \(engine)")
    }
}

/// Replaces [engine]'s queue with [items] (newline-separated ids / URLs) and starts at [start].
/// [generation] is echoed in every event about this queue so the JVM can drop stale ones.
@_cdecl("yoin_player_set_queue")
public func yoin_player_set_queue(
    _ engine: Int32, _ generation: Int64, _ items: UnsafePointer<CChar>?,
    _ start: Int32, _ positionMs: Int64, _ autoplay: Int32
) -> Int32 {
    let list = items.map { String(cString: $0) }?
        .split(separator: "\n", omittingEmptySubsequences: true).map(String.init) ?? []
    let s = Int(start), play = autoplay != 0
    engineCall(engine,
        musicKit: { $0.setQueue(list, start: s, positionMs: positionMs, autoplay: play, generation: generation) },
        av: { $0.setQueue(list, start: s, positionMs: positionMs, autoplay: play, generation: generation) })
    return 0
}

@_cdecl("yoin_player_play")
public func yoin_player_play(_ engine: Int32) {
    engineCall(engine, musicKit: { $0.play() }, av: { $0.play() })
}

@_cdecl("yoin_player_pause")
public func yoin_player_pause(_ engine: Int32) {
    engineCall(engine, musicKit: { $0.pause() }, av: { $0.pause() })
}

/// Stops [engine] and empties its queue (used when the other engine takes over).
@_cdecl("yoin_player_stop")
public func yoin_player_stop(_ engine: Int32) {
    engineCall(engine, musicKit: { $0.stop() }, av: { $0.stop() })
}

/// Jumps to segment index [index] of [engine]'s current queue and plays.
@_cdecl("yoin_player_skip_to")
public func yoin_player_skip_to(_ engine: Int32, _ index: Int32) {
    let i = Int(index)
    engineCall(engine, musicKit: { $0.skip(to: i) }, av: { $0.skip(to: i) })
}

@_cdecl("yoin_player_seek")
public func yoin_player_seek(_ engine: Int32, _ positionMs: Int64) {
    engineCall(engine, musicKit: { $0.seek(toMs: positionMs) }, av: { $0.seek(toMs: positionMs) })
}

/// 0…1. AVQueuePlayer only: ApplicationMusicPlayer has no volume of its own (it follows the system's).
@_cdecl("yoin_player_set_volume")
public func yoin_player_set_volume(_ engine: Int32, _ volume: Float) {
    engineCall(engine, musicKit: { _ in }, av: { $0.setVolume(volume) })
}

/// Volume leveling (ReplayGain): replaces the AV engine's gains with [entries] ("songId\tlinear" per line; a song not
/// listed plays as it is). The items enqueued now — the one playing included — follow at once. MusicKit has none
/// (Apple Music levels its own songs).
@_cdecl("yoin_player_set_gains")
public func yoin_player_set_gains(_ entries: UnsafePointer<CChar>?) {
    let lines = entries.map { String(cString: $0) }?
        .split(separator: "\n", omittingEmptySubsequences: true).map(String.init) ?? []
    onMain { AVEngine.shared.setGains(lines) }
}

/// Drops the items after the current one, so [engine] sends `ended` when the current item ends and the
/// JVM picks the next one (a shuffle / repeat change). The current item keeps playing without a break.
@_cdecl("yoin_player_end_after_current")
public func yoin_player_end_after_current(_ engine: Int32) {
    engineCall(engine, musicKit: { $0.endAfterCurrent() }, av: { $0.endAfterCurrent() })
}

// MARK: Queue edits (segment indexes, always after the current item; the current item plays on)

/// Inserts [items] (newline-separated ids / URLs) so the first one is at segment index [index].
/// MusicKit: `queue.insert(.afterCurrentEntry / .tail)` or `queue.entries`; AVQueuePlayer: `insert(_:after:)`.
@_cdecl("yoin_player_insert")
public func yoin_player_insert(_ engine: Int32, _ index: Int32, _ items: UnsafePointer<CChar>?) {
    let list = items.map { String(cString: $0) }?
        .split(separator: "\n", omittingEmptySubsequences: true).map(String.init) ?? []
    let i = Int(index)
    engineCall(engine, musicKit: { $0.insert(list, at: i) }, av: { $0.insert(list, at: i) })
}

/// Removes [count] items from segment index [index].
@_cdecl("yoin_player_remove")
public func yoin_player_remove(_ engine: Int32, _ index: Int32, _ count: Int32) {
    let i = Int(index), n = Int(count)
    engineCall(engine, musicKit: { $0.remove(at: i, count: n) }, av: { $0.remove(at: i, count: n) })
}

/// Moves segment item [from] so it ends at [to].
@_cdecl("yoin_player_move")
public func yoin_player_move(_ engine: Int32, _ from: Int32, _ to: Int32) {
    let f = Int(from), t = Int(to)
    engineCall(engine, musicKit: { $0.move(from: f, to: t) }, av: { $0.move(from: f, to: t) })
}

/// Replaces every item from segment index [index] on (after the current one) with [items] (newline-separated), in one
/// step: a play-mode change's new order. AVQueuePlayer keeps the enqueued items that still match (gapless); MusicKit
/// swaps the entries after its current one (and ends after it if it refuses, sending `cut`).
@_cdecl("yoin_player_replace_after")
public func yoin_player_replace_after(_ engine: Int32, _ index: Int32, _ items: UnsafePointer<CChar>?) {
    let list = items.map { String(cString: $0) }?
        .split(separator: "\n", omittingEmptySubsequences: true).map(String.init) ?? []
    let i = Int(index)
    engineCall(engine, musicKit: { $0.replace(from: i, with: list) }, av: { $0.replace(from: i, with: list) })
}

/// Repeat one on (1) or off (0) for the loaded queue, mid-song: AVQueuePlayer enqueues the song again after itself,
/// MusicKit uses its own repeat mode. Either way the song starts over without a reload and sends `looped`. A new queue
/// ([yoin_player_set_queue]) starts with it off.
@_cdecl("yoin_player_set_repeat_one")
public func yoin_player_set_repeat_one(_ engine: Int32, _ on: Int32) {
    let flag = on != 0
    engineCall(engine, musicKit: { $0.setRepeatOne(flag) }, av: { $0.setRepeatOne(flag) })
}

// MARK: Now Playing + remote commands

@_cdecl("yoin_nowplaying_set")
public func yoin_nowplaying_set(
    _ title: UnsafePointer<CChar>?, _ artist: UnsafePointer<CChar>?, _ album: UnsafePointer<CChar>?,
    _ artworkUrl: UnsafePointer<CChar>?, _ durationMs: Int64, _ positionMs: Int64, _ playing: Int32
) {
    let t = title.map { String(cString: $0) } ?? ""
    let ar = artist.map { String(cString: $0) } ?? ""
    let al = album.map { String(cString: $0) }
    let art = artworkUrl.map { String(cString: $0) }
    onMain {
        NowPlaying.shared.set(title: t, artist: ar, album: al, artworkURL: art,
                              durationMs: durationMs, positionMs: positionMs, playing: playing != 0)
    }
}

@_cdecl("yoin_nowplaying_update")
public func yoin_nowplaying_update(_ positionMs: Int64, _ durationMs: Int64, _ playing: Int32) {
    onMain { NowPlaying.shared.update(positionMs: positionMs, durationMs: durationMs, playing: playing != 0) }
}

@_cdecl("yoin_nowplaying_clear")
public func yoin_nowplaying_clear() {
    onMain { NowPlaying.shared.clear() }
}

/// Media keys etc. on (1) or off (0); commands arrive as `remote` events.
@_cdecl("yoin_remote_set_enabled")
public func yoin_remote_set_enabled(_ enabled: Int32) {
    onMain { NowPlaying.shared.setRemoteEnabled(enabled != 0) }
}

/// Debug: reads back MPNowPlayingInfoCenter (blocking; not on the main thread). Caller frees.
@_cdecl("yoin_nowplaying_describe")
public func yoin_nowplaying_describe(_ timeout: Int32) -> UnsafeMutablePointer<CChar>? {
    guard case .success(let s)? = blocking(timeout, { NowPlaying.shared.describe() }) else { return nil }
    return strdup(s)
}

// MARK: Apple Music tokens (for the REST API). Never logged.

/// The developer token MusicKit uses: derived from the app's signature + App ID (com.gpo.yoin.mac,
/// team M75T74PTC4) by DefaultMusicTokenProvider, or the one set with yoin_mk_set_developer_token.
/// nil on failure (yoin_mk_last_message says why). Caller frees with yoin_free.
@_cdecl("yoin_am_developer_token")
public func yoin_am_developer_token(_ timeout: Int32) -> UnsafeMutablePointer<CChar>? {
    let r = blocking(timeout) { try await MusicDataRequest.tokenProvider.developerToken(options: []) }
    switch r {
    case .success(let t)?: say("developer token: OK (length \(t.count))"); return strdup(t)
    case .failure(let e)?: say("developer token: FAILED \(describe(e))"); return nil
    case nil: say("developer token: timed out"); return nil
    }
}

/// The Music-User-Token for the signed-in Apple Account. Needs authorization (yoin_mk_request_authorization)
/// and an Apple Music subscription for library endpoints. nil on failure. Caller frees with yoin_free.
@_cdecl("yoin_am_user_token")
public func yoin_am_user_token(_ timeout: Int32) -> UnsafeMutablePointer<CChar>? {
    let r = blocking(timeout) { () async throws -> String in
        let provider = MusicDataRequest.tokenProvider
        let developerToken = try await provider.developerToken(options: [])
        return try await provider.userToken(for: developerToken, options: [])
    }
    switch r {
    case .success(let t)?: say("user token: OK (length \(t.count))"); return strdup(t)
    case .failure(let e)?: say("user token: FAILED \(describe(e))"); return nil
    case nil: say("user token: timed out"); return nil
    }
}

// MARK: Sing (Sing/): the model, the decoder, the vocal track the live tap reads, the vocal level
//
// The JVM's DesktopSingEngine runs :shared's separation (LiveVocalSeparator) and calls the model and the decoder
// here, blocking, on its own worker thread (never the main thread). Handles are positive numbers; 0 / negative = failed
// (yoin_mk_last_message says why).

private let singLock = NSLock()
private var singModels: [Int64: SingModel] = [:]
private var singDecoders: [Int64: SingDecoder] = [:]
private var singNextHandle: Int64 = 1

private func singStore<T>(_ value: T, in table: inout [Int64: T]) -> Int64 {
    singLock.lock(); defer { singLock.unlock() }
    let h = singNextHandle
    singNextHandle += 1
    table[h] = value
    return h
}

/// Opens Lyra-Sing-Lite: compiles the `.mlpackage` at [packagePath] into [compiledDir] once, then loads it on
/// [computeUnits] (0 all, 1 CPU only, 2 CPU + GPU, 3 CPU + Neural Engine). Blocking. A handle, or 0.
@_cdecl("yoin_sing_model_open")
public func yoin_sing_model_open(_ packagePath: UnsafePointer<CChar>?, _ compiledDir: UnsafePointer<CChar>?, _ computeUnits: Int32) -> Int64 {
    guard let packagePath, let compiledDir else { return 0 }
    let units: MLComputeUnits = switch computeUnits {
    case 1: .cpuOnly
    case 2: .cpuAndGPU
    case 3: .cpuAndNeuralEngine
    default: .all
    }
    do {
        let model = try SingModel.open(
            packageURL: URL(fileURLWithPath: String(cString: packagePath)),
            compiledDir: URL(fileURLWithPath: String(cString: compiledDir)), computeUnits: units
        )
        return singStore(model, in: &singModels)
    } catch {
        say("sing model: \(describe(error))")
        return 0
    }
}

/// One model chunk: [floats] (4 × 512 × 256) normalised mix spectrogram floats in, the vocal's out. 0 = done.
@_cdecl("yoin_sing_model_run")
public func yoin_sing_model_run(_ handle: Int64, _ input: UnsafePointer<Float>?, _ output: UnsafeMutablePointer<Float>?) -> Int32 {
    singLock.lock()
    let model = singModels[handle]
    singLock.unlock()
    guard let model, let input, let output else { return -1 }
    do {
        try model.run(input, output)
        return 0
    } catch {
        say("sing model run: \(describe(error))")
        return -2
    }
}

@_cdecl("yoin_sing_model_close")
public func yoin_sing_model_close(_ handle: Int64) {
    singLock.lock(); singModels[handle] = nil; singLock.unlock()
}

/// Opens [url] (a file or HTTP URL, as the AV engine plays it) for decoding from [startMs]. Blocking (the header).
/// A handle, or 0.
@_cdecl("yoin_sing_decoder_open")
public func yoin_sing_decoder_open(_ url: UnsafePointer<CChar>?, _ startMs: Int64) -> Int64 {
    guard let url, let u = URL(string: String(cString: url)) else { return 0 }
    do {
        return singStore(try SingDecoder(url: u, startMs: startMs), in: &singDecoders)
    } catch {
        // Never the URL: a stream's carries its auth.
        say("sing decoder: \((error as NSError).domain) \((error as NSError).code) \(error.localizedDescription)")
        return 0
    }
}

/// [handle]'s sample rate (≤ 0 unknown handle).
@_cdecl("yoin_sing_decoder_rate")
public func yoin_sing_decoder_rate(_ handle: Int64) -> Int32 {
    singLock.lock(); defer { singLock.unlock() }
    return Int32(singDecoders[handle]?.sampleRate ?? -1)
}

/// [handle]'s length from the container, in frames (−1 when it doesn't say).
@_cdecl("yoin_sing_decoder_estimated_frames")
public func yoin_sing_decoder_estimated_frames(_ handle: Int64) -> Int64 {
    singLock.lock(); defer { singLock.unlock() }
    return singDecoders[handle]?.estimatedFrames ?? -1
}

/// Up to [max] frames into [left] / [right]; [startOut][0] = the run's first frame. Returns the frames read, 0 at the end
/// of the stream ([startOut][0] = where the song ends), −1 when the decode failed.
@_cdecl("yoin_sing_decoder_read")
public func yoin_sing_decoder_read(
    _ handle: Int64, _ left: UnsafeMutablePointer<Float>?, _ right: UnsafeMutablePointer<Float>?, _ max: Int32,
    _ startOut: UnsafeMutablePointer<Int64>?
) -> Int32 {
    singLock.lock()
    let decoder = singDecoders[handle]
    singLock.unlock()
    guard let decoder, let left, let right, max > 0 else { return -1 }
    do {
        let (start, count) = try decoder.read(left: left, right: right, max: Int(max))
        startOut?.pointee = start
        return Int32(count)
    } catch {
        say("sing decode: \((error as NSError).domain) \((error as NSError).code) \(error.localizedDescription)")
        return -1
    }
}

@_cdecl("yoin_sing_decoder_close")
public func yoin_sing_decoder_close(_ handle: Int64) {
    singLock.lock(); singDecoders[handle] = nil; singLock.unlock()
}

/// Binds the song the AV engine plays as [url] (the URL given in its queue) to the vocal track file [path] (the JVM's
/// SingVocalTrack: [sampleRate], [frames]); no block is ready until yoin_sing_mark_ready says so. The bind's id (> 0),
/// or < 0 when [path] isn't a vocal track.
@_cdecl("yoin_sing_bind")
public func yoin_sing_bind(_ url: UnsafePointer<CChar>?, _ path: UnsafePointer<CChar>?, _ sampleRate: Int32, _ frames: Int64) -> Int64 {
    guard let url, let path, let u = URL(string: String(cString: url)) else { return -1 }
    guard let store = SingVocalStore(path: String(cString: path), sampleRate: Int(sampleRate), frames: Int(frames)) else {
        say("sing bind: not a vocal track (\(sampleRate) Hz, \(frames) frames)")
        return -2
    }
    singLock.lock()
    let id = singNextHandle
    singNextHandle += 1
    singLock.unlock()
    SingTapControl.shared.bind(SingBinding(key: ReplayGainTable.key(u), store: store, id: id))
    return id
}

/// Frames [from, to) of bind [id]'s track are written: their whole blocks are ready for the tap. Ignored once another
/// song is bound.
@_cdecl("yoin_sing_mark_ready")
public func yoin_sing_mark_ready(_ id: Int64, _ from: Int64, _ to: Int64) {
    guard let b = SingTapControl.shared.snapshot().binding, b.id == id else { return }
    b.store.markReady(from: Int(from), to: Int(to))
}

/// Nothing bound: every tap passes the audio through (after its availability ramp).
@_cdecl("yoin_sing_unbind")
public func yoin_sing_unbind() {
    SingTapControl.shared.bind(nil)
}

/// Sing on (1): AV items carry the live tap from now on (the enqueued ones too). Off (0): new items don't.
@_cdecl("yoin_sing_set_armed")
public func yoin_sing_set_armed(_ on: Int32) {
    let flag = on != 0
    onMain { AVEngine.shared.setSingArmed(flag) }
}

/// The vocal level: g heads for [gain] over [rampMs] along [curve] (0 linear, 1 ease-out cubic, 2 ease-in-out). With
/// [cutIn] = 1 the next tap to take the vocal out starts from 1.0 (the mix) and glides down (Sing just turned on).
@_cdecl("yoin_sing_set_level")
public func yoin_sing_set_level(_ gain: Float, _ rampMs: Int32, _ curve: Int32, _ cutIn: Int32) {
    SingTapControl.shared.setTarget(
        gain: gain, rampMs: Int(rampMs), curve: SingRampCurve(rawValue: curve) ?? .linear, cutIn: cutIn != 0
    )
}

/// Bit 0: a song is bound; bit 1: a tap has taken its vocal out (Sing audibly cut in).
@_cdecl("yoin_sing_status")
public func yoin_sing_status() -> Int32 {
    let b = SingTapControl.shared.snapshot().binding
    return (b != nil ? 1 : 0) | (b?.engaged == true ? 2 : 0)
}

/// The playing item's tap, for the log: rate, aligned / offset, gain, availability, frames. Blocking (main), never
/// the main thread. Caller frees.
@_cdecl("yoin_sing_describe")
public func yoin_sing_describe(_ timeout: Int32) -> UnsafeMutablePointer<CChar>? {
    let r = blocking(timeout) { () -> String in
        guard let t = AVEngine.shared.currentSingTap else { return "no tap on the playing item" }
        return "tap \(t.sampleRate) Hz, aligned \(t.isAligned) (offset \(t.alignmentOffset)), g \(t.gain), a \(t.availability), " +
            "frames \(t.framesSeen) (engaged \(t.framesEngaged)), at \(t.lastClaimedFrame)"
    }
    guard case .success(let s)? = r else { return nil }
    return strdup(s)
}

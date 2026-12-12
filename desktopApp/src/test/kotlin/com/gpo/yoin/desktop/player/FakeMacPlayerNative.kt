package com.gpo.yoin.desktop.player

/** Records native calls; tests push events with [emit]. */
class FakeMacPlayerNative : MacPlayerNative {
    data class Queue(val engine: MacEngine, val generation: Long, val items: List<String>, val start: Int, val positionMs: Long, val autoplay: Boolean)

    var listener: ((MacPlayerEvent) -> Unit)? = null
        private set
    val calls = mutableListOf<String>()
    val queues = mutableListOf<Queue>()
    val nowPlaying = mutableListOf<NowPlayingInfo>()
    val nowPlayingUpdates = mutableListOf<Triple<Long, Long?, Boolean>>()
    var remoteEnabled = false
        private set

    val lastQueue: Queue get() = queues.last()

    fun emit(event: MacPlayerEvent) = listener?.invoke(event)

    override fun setListener(listener: ((MacPlayerEvent) -> Unit)?) { this.listener = listener }

    override fun setQueue(engine: MacEngine, generation: Long, items: List<String>, start: Int, positionMs: Long, autoplay: Boolean) {
        calls += "setQueue($engine,$start)"
        queues += Queue(engine, generation, items, start, positionMs, autoplay)
    }

    override fun play(engine: MacEngine) { calls += "play($engine)" }
    override fun pause(engine: MacEngine) { calls += "pause($engine)" }
    override fun stop(engine: MacEngine) { calls += "stop($engine)" }
    override fun skipTo(engine: MacEngine, index: Int) { calls += "skipTo($engine,$index)" }
    override fun seek(engine: MacEngine, positionMs: Long) { calls += "seek($engine,$positionMs)" }
    override fun setVolume(engine: MacEngine, volume: Float) { calls += "setVolume($engine,$volume)" }
    override fun endAfterCurrent(engine: MacEngine) { calls += "endAfterCurrent($engine)" }
    override fun insert(engine: MacEngine, index: Int, items: List<String>) { calls += "insert($engine,$index,${items.joinToString("|")})" }
    override fun remove(engine: MacEngine, index: Int, count: Int) { calls += "remove($engine,$index,$count)" }
    override fun move(engine: MacEngine, from: Int, to: Int) { calls += "move($engine,$from,$to)" }
    override fun replaceAfter(engine: MacEngine, index: Int, items: List<String>) { calls += "replaceAfter($engine,$index,${items.joinToString("|")})" }
    override fun setRepeatOne(engine: MacEngine, on: Boolean) { calls += "setRepeatOne($engine,$on)" }
    /** Every gain table sent (ReplayGain), oldest first. */
    val gains = mutableListOf<Map<String, Float>>()
    override fun setGains(gains: Map<String, Float>) { this.gains += gains }
    override fun setNowPlaying(info: NowPlayingInfo) { nowPlaying += info }
    override fun updateNowPlaying(positionMs: Long, durationMs: Long?, playing: Boolean) {
        nowPlayingUpdates += Triple(positionMs, durationMs, playing)
    }
    override fun clearNowPlaying() { calls += "clearNowPlaying" }
    override fun setRemoteCommandsEnabled(enabled: Boolean) { remoteEnabled = enabled }
}

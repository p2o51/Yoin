package com.gpo.yoin.desktop.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Queue editing on [MacDesktopPlayer] over the fake native layer: the JVM queue follows Android's rules
 * ([PlayQueue]) and the loaded segment is edited in place (insert / remove / move calls with the engine's
 * indexes), cut where the other engine's songs land inside it, and never touches the song that plays.
 */
class MacDesktopPlayerQueueTest {
    private var now = 10_000L
    private val native = FakeMacPlayerNative()
    private val player = MacDesktopPlayer(native, { now }, kotlin.random.Random(7))

    private fun am(id: String) = DesktopTrack(id, DesktopSource.APPLE_MUSIC, "AM $id", "Artist", durationMs = 200_000)
    private fun nd(id: String) = DesktopTrack(id, DesktopSource.SUBSONIC, "ND $id", "Artist", durationMs = 100_000, streamUrl = "http://nd/$id")
    private fun url(id: String) = "http://nd/$id"

    private val s get() = player.state.value
    private val ids get() = s.queue.map { it.id }
    private val edits get() = native.calls.filter { it.startsWith("insert") || it.startsWith("remove") || it.startsWith("move") }

    private fun state(engine: MacEngine, index: Int, pos: Long = 1_000) =
        MacPlayerEvent.State(engine, native.lastQueue.generation, true, index, pos, null, "")

    private fun ended(engine: MacEngine) = native.emit(MacPlayerEvent.Ended(engine, native.lastQueue.generation))

    @Test
    fun playNextGoesIntoTheLoadedQueueRightAfterTheCurrentSong() {
        player.play(listOf(nd("a"), nd("b"), nd("c")), 0)
        val queues = native.queues.size
        player.playNext(listOf(nd("x")))
        assertEquals(listOf("a", "x", "b", "c"), ids)
        assertEquals(listOf("insert(AV,1,${url("x")})"), edits)
        assertEquals(queues, native.queues.size, "no reload: the song plays on")
        assertTrue(s.isPlaying)
        assertTrue(s.isQueued(1))
        assertFalse(s.isQueued(2))
        // The engine reaches it: its index 1 is the queue's 1.
        native.emit(state(MacEngine.AV, 1))
        assertEquals(1, s.index)
        assertEquals("ND x", native.nowPlaying.last().title)
    }

    @Test
    fun addToQueueGoesAfterTheSongsAlreadyAdded() {
        player.play(listOf(nd("a"), nd("b"), nd("c")), 0)
        player.playNext(listOf(nd("x")))
        player.addToQueue(listOf(nd("y"), nd("z")))
        assertEquals(listOf("a", "x", "y", "z", "b", "c"), ids)
        assertEquals("insert(AV,2,${url("y")}|${url("z")})", edits.last())
        player.playNext(listOf(nd("w")))
        assertEquals(listOf("a", "w", "x", "y", "z", "b", "c"), ids)
        assertEquals("insert(AV,1,${url("w")})", edits.last())
        // The segment grew with them: the engine's end of queue comes after "c".
        native.emit(state(MacEngine.AV, 6))
        assertEquals(6, s.index)
    }

    @Test
    fun aSongForTheOtherEngineCutsTheLoadedQueueThere() {
        player.play(listOf(nd("a"), nd("b"), nd("c")), 0)
        player.playNext(listOf(am("x")))
        assertEquals(listOf("a", "x", "b", "c"), ids)
        assertEquals(listOf("remove(AV,1,2)"), edits)
        // "a" ends: the Apple Music song loads on MusicKit, then b and c on AVQueuePlayer again.
        ended(MacEngine.AV)
        assertEquals(MacEngine.MUSIC_KIT, native.lastQueue.engine)
        assertEquals(listOf("x"), native.lastQueue.items)
        assertEquals(1, s.index)
        ended(MacEngine.MUSIC_KIT)
        assertEquals(MacEngine.AV, native.lastQueue.engine)
        assertEquals(listOf(url("b"), url("c")), native.lastQueue.items.drop(native.lastQueue.start))
        assertEquals(2, s.index)
    }

    @Test
    fun aSongForTheOtherEngineAfterTheLoadedQueueChangesNothingNative() {
        player.play(listOf(nd("a"), am("m")), 0)
        player.addToQueue(listOf(am("x")))
        assertEquals(listOf("a", "x", "m"), ids)
        assertTrue(edits.isEmpty())
        ended(MacEngine.AV)
        assertEquals(listOf("x", "m"), native.lastQueue.items)
    }

    @Test
    fun removeAheadDropsTheItemRemoveBehindOnlyNarrowsTheSegment() {
        player.play(listOf(nd("a"), nd("b"), nd("c"), nd("d")), 1)
        player.removeAt(2)
        assertEquals(listOf("a", "b", "d"), ids)
        assertEquals(listOf("remove(AV,2,1)"), edits)
        player.removeAt(0)
        assertEquals(listOf("b", "d"), ids)
        assertEquals(1, edits.size, "behind the current song nothing native changes")
        assertEquals(0, s.index)
        // The engine still counts the removed song: its 1 (b) is the queue's 0, its 2 (d) the queue's 1.
        native.emit(state(MacEngine.AV, 1, 5_000))
        assertEquals(0, s.index)
        assertEquals(5_000, s.positionMs)
        player.next()
        assertTrue("skipTo(AV,2)" in native.calls)
        assertEquals("d", s.current?.id)
        // Going back past the removed song reloads instead of addressing it.
        val queues = native.queues.size
        player.removeAt(0)
        assertEquals(listOf("d"), ids)
        assertEquals(queues, native.queues.size)
    }

    @Test
    fun theCurrentSongCannotBeRemoved() {
        player.play(listOf(nd("a"), nd("b")), 0)
        player.removeAt(0)
        assertEquals(listOf("a", "b"), ids)
        assertTrue(edits.isEmpty())
    }

    @Test
    fun moveInsideTheLoadedQueueIsTheEnginesMove() {
        player.play(listOf(nd("a"), nd("b"), nd("c"), nd("d")), 0)
        player.move(1, 3)
        assertEquals(listOf("a", "c", "d", "b"), ids)
        assertEquals(listOf("move(AV,1,3)"), edits)
        assertEquals(0, s.index)
        assertTrue(s.isPlaying)
    }

    @Test
    fun moveFromBeyondTheLoadedQueueInsertsIt() {
        player.play(listOf(nd("a"), nd("b"), am("x"), nd("c")), 0)
        player.move(3, 1)
        assertEquals(listOf("a", "c", "b", "x"), ids)
        assertEquals(listOf("insert(AV,1,${url("c")})"), edits)
        player.move(3, 1) // the Apple Music song into the AV run: cut there
        assertEquals(listOf("a", "x", "c", "b"), ids)
        assertEquals("remove(AV,1,2)", edits.last())
    }

    @Test
    fun noReorderingWhileShuffled() {
        player.setPlayMode(PlayMode.SHUFFLE)
        player.play(listOf(nd("a"), nd("b"), nd("c")), 0)
        val before = ids
        player.move(1, 2)
        assertEquals(before, ids)
        assertFalse(native.calls.any { it.startsWith("move") })
    }

    @Test
    fun turningShuffleOnKeepsPlayNextAndTheQueueNext_andTheEngineKeepsThemEnqueued() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(listOf(nd("a"), nd("b"), nd("c"), nd("d"), nd("e")), 0)
        player.playNext(listOf(nd("x")))
        player.addToQueue(listOf(nd("y")))
        player.setPlayMode(PlayMode.SHUFFLE)
        assertEquals(listOf("a", "x", "y"), ids.take(3), "shuffle doesn't deal out what the user asked to hear next")
        assertTrue(s.isQueued(1) && s.isQueued(2))
        // What follows the song is rewritten in place starting with x, y: the engine keeps the items it has for them.
        assertTrue(native.calls.last().startsWith("replaceAfter(AV,1,${url("x")}|${url("y")}|"), native.calls.last())
        // Play next while shuffled: right after the song, ahead of x.
        player.playNext(listOf(nd("w")))
        assertEquals(listOf("a", "w", "x", "y"), ids.take(4))
        assertEquals("insert(AV,1,${url("w")})", edits.last())
        player.setPlayMode(PlayMode.REPEAT_ALL)
        assertEquals(listOf("a", "w", "x", "y", "b", "c", "d", "e"), ids)
    }

    @Test
    fun clearRemovesTheAddedSongsRunByRun() {
        player.play(listOf(nd("a"), nd("b"), nd("c")), 0)
        player.addToQueue(listOf(nd("x"), nd("y")))
        player.skipToIndex(1) // now on x: y is still to play, then b, c
        player.playNext(listOf(nd("z")))
        native.calls.clear()
        assertEquals(listOf("a", "x", "z", "y", "b", "c"), ids)
        player.clearQueued()
        assertEquals(listOf("a", "x", "b", "c"), ids)
        assertEquals(listOf("remove(AV,2,2)"), edits)
        assertEquals("x", s.current?.id)
    }

    @Test
    fun skipToAnAddedSongUsesTheEnginesSkip() {
        player.play(listOf(nd("a"), nd("b")), 0)
        player.addToQueue(listOf(nd("x")))
        player.skipToIndex(1)
        assertTrue("skipTo(AV,1)" in native.calls)
        assertEquals("x", s.current?.id)
    }

    @Test
    fun withNothingLoadedTheSongsBecomeTheQueuePaused() {
        player.playNext(listOf(nd("x"), nd("y")))
        assertEquals(listOf("x", "y"), ids)
        assertEquals(0, s.index)
        assertFalse(s.isPlaying)
        assertTrue(native.queues.isEmpty(), "nothing starts")
        player.resume()
        assertEquals(listOf(url("x"), url("y")), native.lastQueue.items)
        assertTrue(native.lastQueue.autoplay)
    }

    @Test
    fun repeatOneKeepsItsOneTrackSegment() {
        player.setPlayMode(PlayMode.REPEAT_ONE)
        player.play(listOf(nd("a"), nd("b")), 0)
        player.playNext(listOf(nd("x")))
        assertEquals(listOf("a", "x", "b"), ids)
        assertTrue(edits.isEmpty())
        ended(MacEngine.AV)
        assertEquals(listOf(url("a")), native.lastQueue.items)
    }

    @Test
    fun afterAPlayModeChangeAnInsertGoesAfterTheEnginesCurrentItem() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(listOf(nd("a"), nd("b"), nd("c")), 1)
        player.setPlayMode(PlayMode.SHUFFLE) // b first, what follows rewritten after the engine's item 1
        assertTrue(native.calls.last().startsWith("replaceAfter(AV,2,"))
        player.playNext(listOf(nd("x")))
        assertEquals("insert(AV,2,${url("x")})", edits.last())
        assertEquals("x", s.queue[1].id)
        native.emit(state(MacEngine.AV, 2))
        assertEquals(1, s.index)
    }

    @Test
    fun aMusicKitModeChangeRewritesWhatFollowsInPlace() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(listOf(am("a"), am("b"), am("c")), 1)
        val queues = native.queues.size
        player.setPlayMode(PlayMode.SHUFFLE)
        // MusicKit swaps its entries after the current one (YOI-34): the song plays on, nothing reloads at its end.
        assertTrue(native.calls.last().startsWith("replaceAfter(MUSIC_KIT,2,"), native.calls.last())
        assertFalse(native.calls.any { it.startsWith("endAfterCurrent") })
        native.emit(state(MacEngine.MUSIC_KIT, 2))
        assertEquals(1, s.index, "the engine plays into the new order")
        assertEquals(queues, native.queues.size)
        // Repeat one: nothing after it, and MusicKit's own repeat loops it.
        player.setPlayMode(PlayMode.REPEAT_ONE)
        assertEquals(listOf("replaceAfter(MUSIC_KIT,3,)", "setRepeatOne(MUSIC_KIT,true)"), native.calls.takeLast(2))
    }

    @Test
    fun aMusicKitSegmentThatRefusedAnEditStillEndsAfterTheCurrentSongOnAModeChange() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(listOf(am("a"), am("b"), am("c")), 0)
        native.emit(MacPlayerEvent.Cut(MacEngine.MUSIC_KIT, native.lastQueue.generation))
        player.setPlayMode(PlayMode.SHUFFLE)
        assertEquals("endAfterCurrent(MUSIC_KIT)", native.calls.last())
        assertFalse(native.calls.any { it.startsWith("replaceAfter") })
    }

    @Test
    fun whenMusicKitRefusesAnEditTheJvmGoesOnFromItsQueue() {
        player.play(listOf(am("a"), am("b"), am("c")), 0)
        player.playNext(listOf(am("x")))
        assertEquals("insert(MUSIC_KIT,1,x)", edits.last())
        native.emit(MacPlayerEvent.Cut(MacEngine.MUSIC_KIT, native.lastQueue.generation))
        native.calls.clear()
        player.addToQueue(listOf(am("y")))
        assertTrue(edits.isEmpty(), "a cut queue takes no more inserts")
        assertEquals(listOf("a", "x", "y", "b", "c"), ids)
        ended(MacEngine.MUSIC_KIT)
        assertEquals(1, s.index)
        assertEquals(listOf("a", "x", "y", "b", "c"), native.lastQueue.items)
        assertEquals(1, native.lastQueue.start)
    }

    @Test
    fun afterTheEndAnAddedSongPlaysOnNext() {
        player.play(listOf(nd("a")), 0)
        ended(MacEngine.AV)
        assertFalse(s.isPlaying)
        player.addToQueue(listOf(nd("x")))
        assertTrue(edits.isEmpty())
        player.next()
        assertEquals("x", s.current?.id)
        assertTrue(s.isPlaying)
        assertEquals(url("x"), native.lastQueue.items[native.lastQueue.start])
    }

    @Test
    fun parsesTheCutEvent() {
        assertEquals(MacPlayerEvent.Cut(MacEngine.MUSIC_KIT, 4), MacPlayerEvent.parse(5, "0\t4"))
    }
}

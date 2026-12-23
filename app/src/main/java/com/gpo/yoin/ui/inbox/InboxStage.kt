package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.ui.library.LibraryTab
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** One of the Library's chips as a shelf a cover can fly into: where it is, and the hop it does as it swallows it. */
@Stable
internal class InboxShelf {
    var at by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy())
    val requester = BringIntoViewRequester()

    /** The hop: a kick that rings out on the quick spring; the chip grows and takes the accent with it. */
    val hop = Animatable(0f)
}

/**
 * What the Inbox draws over the whole Library page: pieces on their way to a shelf, to their place, or opened. The
 * page around ([InboxStageLayer], the chips) lends its places; the Inbox fills [layer]. Everything on it is placed in
 * the layer's own space, read at draw time, so a page still moving never leaves a flight behind.
 */
@Stable
internal class InboxStage(
    /** Where everything that moves here runs: it goes on when the Inbox's page has gone. */
    val scope: CoroutineScope,
) {
    val wall = InboxWallState()

    /** The page's rows and what can be done with them, as it last had them. */
    var host by mutableStateOf<InboxHost?>(null)

    /** The page is wide enough for the wall to lie beside an opened piece. */
    var beside by mutableStateOf(false)

    /** The add button has turned into the opened piece's close key (0 → 1). */
    val key = Animatable(0f)

    /** The layer's own place, the wall's (its content's top left) and the add button's. */
    var overlay by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy())
    var wallAt by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy())
    var buttonAt by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy())
    var scroll: ScrollState? = null

    /** The page under the search field and the chips: what opens beside the wall stays below them. */
    var pageAt by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy())

    /** Opened pieces: the one open and any still on its way back. */
    val cards = mutableStateListOf<InboxCard>()

    /** Pieces in the air over the page: on their way in ([InboxWallNode.flight]) or out ([InboxWallNode.departure]). */
    val flying = mutableStateListOf<InboxWallNode>()

    /** What the Inbox draws here; it stays after the Inbox's page went, so what was moving still gets there. */
    var layer by mutableStateOf<(@Composable BoxScope.() -> Unit)?>(null)

    /** Lets the listed piece of an entry go, as a pull past the line does (the tip page's demo). */
    var leaveFromWall: ((id: String, direction: Int) -> Unit)? = null

    /** Holds the piece of an entry pulled by a share of its width, as a finger does (the demo again). */
    var pullOnWall: ((id: String, share: Float) -> Unit)? = null

    private val shelves = HashMap<String, InboxShelf>()

    fun shelf(name: String): InboxShelf = shelves.getOrPut(name) { InboxShelf() }

    val open: InboxCard? get() = cards.lastOrNull { !it.closing }

    /** A point of the wall in the layer's space, wherever the page is scrolled to now. */
    fun fromWall(point: Offset): Offset {
        scroll?.value
        return convert(wallAt, point) ?: point
    }

    /** The add button's place in the layer's space. */
    val button: Rect?
        get() {
            val at = buttonAt?.takeIf { it.isAttached } ?: return buttonWas
            val from = convert(at, Offset.Zero) ?: return buttonWas
            return Rect(from.x, from.y, from.x + at.size.width, from.y + at.size.height).also { buttonWas = it }
        }
    private var buttonWas: Rect? = null

    /** The middle of [name]'s chip in the layer's space; null when the row has none. */
    fun shelfCenter(name: String): Offset? {
        val at = shelves[name]?.at?.takeIf { it.isAttached } ?: return null
        return convert(at, Offset(at.size.width / 2f, at.size.height / 2f))
    }

    /** The same, or where the Inbox's own chip is, or over the top edge: a piece always has somewhere to go. */
    fun shelfOr(name: String): Offset? =
        shelfCenter(name) ?: shelfCenter(InboxShelfName) ?: overlay?.takeIf { it.isAttached }?.let { Offset(it.size.width / 2f, -it.size.width / 8f) }

    fun convert(from: LayoutCoordinates?, point: Offset): Offset? {
        val to = overlay?.takeIf { it.isAttached } ?: return null
        return from?.takeIf { it.isAttached }?.let { to.localPositionOf(it, point) }
    }

    /** Where [node]'s picture is seen now: its middle, its width and its lean, pulled and pushed as it is. */
    fun seen(node: InboxWallNode): InboxSeen {
        val k = node.k.value
        val mid = inboxPictureMiddle(node.row, node.rtl)
        val at = fromWall(Offset(node.x.value + node.push.value + node.drag + mid.x * k, node.y.value + mid.y * k))
        return InboxSeen(at, inboxPictureShare(node.row) * k, lean = inboxPrintLean(node.row))
    }

    /** The same for its place in the plan, pull or no pull. */
    fun place(node: InboxWallNode): InboxSeen {
        val k = node.k.value
        val mid = inboxPictureMiddle(node.row, node.rtl)
        val at = fromWall(Offset(node.x.value + node.push.value + mid.x * k, node.y.value + mid.y * k))
        return InboxSeen(at, inboxPictureShare(node.row) * k, lean = inboxPrintLean(node.row))
    }

    /**
     * A new piece, from where it was found to its own place: the bare cover crosses the page; just before it lands
     * its colour grows out from behind it and its words come in ([onNear]: a print's found covers slide out).
     */
    suspend fun fly(node: InboxWallNode, from: InboxSeen, springs: InboxSprings, shape: Float = 0f) {
        val flight = InboxFlight(from, place(node))
        node.shape.snapTo(shape)
        node.words.snapTo(0f)
        node.grown.snapTo(1f)
        node.near = false
        node.flight = flight
        node.away = false
        if (node !in flying) flying += node
        coroutineScope {
            val moves = listOf(flight.dx, flight.dy, flight.zoom, flight.lean).map { launch { it.animateTo(0f, springs.place) } }
            snapshotFlow { flight.left < Near }.first { it }
            node.near = true
            launch { node.shape.animateTo(1f, springs.quick) }
            launch {
                delay(WordsAfterMs)
                node.words.animateTo(1f, springs.place)
            }
            // Over to the wall as soon as nobody can tell, or as it goes under the bars with the wall it is all but on.
            snapshotFlow { flight.settled || flight.close && underTheBars(node) }.first { it }
            moves.forEach { it.cancel() }
            if (node.flight === flight) {
                node.flight = null
                flying.remove(node)
            }
        }
    }

    private fun underTheBars(node: InboxWallNode): Boolean {
        val top = convert(pageAt, Offset.Zero)?.y ?: return false
        val at = place(node)
        return at.center.y - at.width / 2 < top
    }

    /**
     * [node] added to the Library: its picture flies to its category's chip, which swallows it with a hop. A chip
     * scrolled out of the row is brought in first and the row goes back after.
     */
    suspend fun shelve(node: InboxWallNode, departure: InboxDeparture, springs: InboxSprings, velocity: Float) = coroutineScope {
        val shelf = departure.shelf?.let { shelves[it] }?.takeIf { it.at?.isAttached == true }
        if (shelf != null) launch { shelf.requester.bringIntoView() }
        val start = departure.from.center
        val span = (departure.target(this@InboxStage)?.let { abs(it.x - start.x) } ?: 1f).coerceAtLeast(1f)
        launch { departure.straight.animateTo(1f, springs.place) }
        launch { departure.shape.animateTo(0.4f.coerceAtMost(departure.shape.value), springs.place) }
        launch { departure.zoom.animateTo(1f, springs.slow) }
        launch { departure.across.animateTo(1f, springs.slow, initialVelocity = (velocity / span).coerceIn(-4f, 4f)) }
        launch { departure.down.animateTo(1f, springs.place) }
        snapshotFlow { abs(1f - departure.across.value) * span < SwallowPx && abs(1f - departure.down.value) < 0.04f }.first { it }
        launch { departure.swallowed.animateTo(1f, springs.close) }
        if (shelf != null) {
            // In the stage's own time: the hop and the row's way back outlast the piece.
            scope.launch { shelf.hop.animateTo(0f, springs.quick, initialVelocity = HopKick) }
            scope.launch {
                delay(RowBackMs)
                shelves[InboxShelfName]?.requester?.bringIntoView()
            }
        }
        snapshotFlow { departure.swallowed.value > 0.98f }.first { it }
        land(node)
    }

    private fun land(node: InboxWallNode) {
        node.away = true
        node.departure = null
        flying.remove(node)
    }

    /** [node]'s picture leaves by [departure]; [way]: how it goes. Its place stays for the pill until both are done. */
    fun depart(node: InboxWallNode, departure: InboxDeparture, way: suspend InboxStage.() -> Unit, wordsAway: FiniteAnimationSpec<Float>, pill: suspend () -> Unit = {}) {
        node.departure = departure
        node.let = node.drag
        node.leaving = true
        if (node !in flying) flying += node
        wall.leave(node, scope) {
            launch { node.words.animateTo(0f, wordsAway) }
            launch { way() }
            launch { pill() }
        }
    }

    /** [node] archived from the wall: its picture sinks into the pill that opened beside it, in its own place. */
    suspend fun sink(node: InboxWallNode, departure: InboxDeparture, springs: InboxSprings) = coroutineScope {
        launch { departure.straight.animateTo(1f, springs.place) }
        launch { departure.shape.animateTo(0f, springs.place) }
        launch { departure.across.animateTo(1f, springs.place) }
        launch { departure.down.animateTo(1f, springs.place) }
        launch { departure.zoom.animateTo(1f, springs.place) }
        snapshotFlow { departure.zoom.value > 0.8f }.first { it }
        departure.swallowed.animateTo(1f, springs.close)
        land(node)
    }

    /** [node] archived from its opened card, where there is no pill: it goes off to the side. */
    suspend fun aside(node: InboxWallNode, departure: InboxDeparture, springs: InboxSprings) = coroutineScope {
        launch { departure.straight.animateTo(1f, springs.slow) }
        launch { departure.down.animateTo(1f, springs.slow) }
        launch { departure.across.animateTo(1f, springs.slow) }
        snapshotFlow { departure.across.value > 0.98f }.first { it }
        land(node)
    }

    /**
     * The piece [card] shows leaves from it, [from] being its cover now: to its shelf ([direction] -1), or off to the
     * side. Null for a song found in a picture, whose picture stays.
     */
    fun leaveCard(card: InboxCard, direction: Int, from: InboxSeen, springs: InboxSprings): InboxWallNode? {
        val own = card.node.takeIf { card.song == null }
        val node = own ?: InboxWallNode(card.row, InboxSlot(card.id, 0f, 0f, from.width, false, 0L, 0, 0), arriving = false)
        close(card, springs, away = true)
        val far = overlay?.takeIf { it.isAttached }?.size
        val departure = if (direction < 0) {
            val shelf = node.row.kind.shelfName()
            InboxDeparture(shelf, from, turn = 0f, small = from.width * 0.1f) { it.shelfOr(shelf) }
        } else {
            val off = (far?.width ?: 0) + from.width
            InboxDeparture(null, from, turn = 0f, small = from.width, end = if (node.rtl) -16f else 16f) {
                Offset(if (node.rtl) -from.width else off, from.center.y + from.width * 0.06f)
            }
        }
        scope.launch { departure.shape.snapTo(0f) }
        node.away = false
        depart(node, departure, { if (direction < 0) shelve(node, departure, springs, 0f) else aside(node, departure, springs) }, springs.close)
        if (own == null) return null
        wall.gone[node.id] = true
        return node
    }

    // ── Opened pieces ───────────────────────────────────────────────────────────────────────────────

    /** Opens [card]; the one open now goes back meanwhile. [still]: it was open before the page was made again. */
    fun open(card: InboxCard, springs: InboxSprings, still: Boolean = false) {
        cards.filterNot { it.closing }.forEach { close(it, springs) }
        cards += card
        card.node?.away = true
        if (still) {
            scope.launch {
                key.snapTo(1f)
                (listOf(card.open, card.cover, card.text) + card.songs + card.words + card.keys).forEach { it.snapTo(1f) }
            }
            return
        }
        scope.launch { key.animateTo(1f, springs.place) }
        card.motion = scope.launch {
            launch { card.open.animateTo(1f, springs.place) }
            launch { card.cover.animateTo(1f, springs.place) }
            launch {
                delay(if (springs.reduced) 0 else 24)
                card.text.animateTo(1f, springs.place)
            }
            card.songs.forEachIndexed { i, song ->
                launch {
                    delay(90L + 40L * i)
                    song.animateTo(1f, springs.place)
                }
            }
            card.words.forEachIndexed { i, words ->
                launch {
                    delay(170L + 40L * i)
                    words.animateTo(1f, springs.place)
                }
            }
            card.keys.forEachIndexed { i, one ->
                launch {
                    delay(110L + 28L * i)
                    one.animateTo(1f, springs.place)
                }
            }
        }
    }

    /** [card] back to where it came from; [away]: its cover has gone another way, so it folds into the button. */
    fun close(card: InboxCard, springs: InboxSprings, away: Boolean = false) {
        if (card.closing) return
        card.motion?.cancel()
        card.away = away
        card.closing = true
        if (open == null) scope.launch { key.animateTo(0f, springs.place) }
        scope.launch {
            // A back gesture held it smaller already: it goes on from there.
            launch { card.back.animateTo(0f, springs.place) }
            (card.keys + card.words).forEach { launch { it.animateTo(0f, springs.close) } }
            card.songs.forEach { launch { it.animateTo(0f, springs.place) } }
            launch { card.more.animateTo(0f, springs.place) }
            launch { card.text.animateTo(0f, springs.place) }
            launch { card.pull.animateTo(0f, springs.place) }
            launch { card.cover.animateTo(0f, springs.place) }
            card.open.animateTo(0f, springs.place)
        }.invokeOnCompletion {
            cards.remove(card)
            if (!away) card.node?.away = false
        }
    }

    companion object {
        /** The Inbox's own chip among the shelves: what the row scrolls back to. */
        const val InboxShelfName = "inbox"

        /** This close to its place (of the way it came), a flying cover starts to open. */
        private const val Near = 0.22f
        private const val WordsAfterMs = 40L
        private const val SwallowPx = 14f
        private const val HopKick = 26f
        private const val RowBackMs = 1_100L
    }
}

@Composable
internal fun rememberInboxStage(): InboxStage {
    val scope = rememberCoroutineScope()
    return remember { InboxStage(scope) }
}

/** The Library page's stage; null where the Inbox stands alone (it then draws its own). */
internal val LocalInboxStage = staticCompositionLocalOf<InboxStage?> { null }

/** The category an entry is kept in: a picture's songs go to Songs. */
internal fun InboxKind.shelfName(): String = when (this) {
    InboxKind.Song, InboxKind.Image -> LibraryTab.Songs.name
    InboxKind.Album -> LibraryTab.Albums.name
    InboxKind.Playlist -> LibraryTab.Playlists.name
    InboxKind.Artist -> LibraryTab.Artists.name
}

/** Lends the chip it is on to the Inbox's stage as the shelf [name]. */
internal fun Modifier.inboxShelf(stage: InboxStage?, name: String): Modifier =
    if (stage == null) {
        this
    } else {
        val shelf = stage.shelf(name)
        this
            .bringIntoViewRequester(shelf.requester)
            .onGloballyPositioned { shelf.at = it }
            .graphicsLayer {
                val s = 1f + 0.12f * shelf.hop.value
                scaleX = s
                scaleY = s
            }
    }

/** The layer over the page that [stage] draws on. Lay it last, over everything the Inbox may fly across. */
@Composable
internal fun BoxScope.InboxStageLayer(stage: InboxStage) {
    Box(Modifier.matchParentSize().onGloballyPositioned { stage.overlay = it }) {
        stage.layer?.invoke(this)
    }
}

/** Launches [block] for the piece leaving and forgets the piece once nothing of it is seen. */
internal fun InboxWallState.leave(node: InboxWallNode, scope: CoroutineScope, block: suspend CoroutineScope.() -> Unit) {
    if (node !in leaving) leaving += node
    scope.launch {
        coroutineScope { block() }
        leaving.remove(node)
        node.leaving = false
        if (pulled === node) pulled = null
    }
}

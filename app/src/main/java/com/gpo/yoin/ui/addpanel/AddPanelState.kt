@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.gpo.yoin.ui.addpanel

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The panel's springs: M3 Expressive's, whichever scheme the page runs on. */
internal object AddSprings {
    private val scheme = MotionScheme.expressive()

    /** Small things: a press, a loader, a cover popping out, a plus. */
    fun <T> fast(): FiniteAnimationSpec<T> = YoinMotion.fastSpatialSpec(YoinMotionRole.Expressive, scheme)

    /** The panel and every piece of it. */
    fun <T> move(): FiniteAnimationSpec<T> = YoinMotion.defaultSpatialSpec(YoinMotionRole.Expressive, scheme)

    fun <T> slow(): FiniteAnimationSpec<T> = YoinMotion.slowSpatialSpec(YoinMotionRole.Expressive, scheme)

    /** Colours and what only fades. */
    fun <T> fade(): FiniteAnimationSpec<T> = YoinMotion.defaultEffectsSpec(YoinMotionRole.Expressive, scheme)

    fun <T> slowFade(): FiniteAnimationSpec<T> = YoinMotion.slowEffectsSpec(YoinMotionRole.Expressive, scheme)
}

/**
 * The button that is the whole panel (Inbox v3): everything that moves in it, one spring each, and where that puts every
 * piece ([frame]). The page's button ([AddPanelButton]) holds it; [AddPanelHost] draws it over the page once it opens.
 */
@Stable
internal class AddPanelState(private val scope: CoroutineScope, away: Boolean = false) {
    /** Reduced motion: places change at once, the whole panel fades. */
    var reduced by mutableStateOf(false)

    /** The page's button at rest and the room around it, dp; measured from the right in a right-to-left layout. */
    var button by mutableStateOf<AddRect?>(null)
    var space by mutableStateOf<AddSpace?>(null)

    /** Laid out right to left: the finished frame is mirrored ([facing]). */
    var mirrored by mutableStateOf(false)

    var layout by mutableStateOf(AddLayout(AddStage.Menu))
        private set

    /** The panel is drawn (opening, open or closing): the page's own button waits underneath. */
    var shown by mutableStateOf(false)

    val open = Animatable(0f)
    val tone = Animatable(0f)
    val wash = Animatable(0f)
    val veil = Animatable(0f)
    val drag = Animatable(0f)
    val menu = Animatable(1f)
    val grow = List(AddKey.entries.size) { Animatable(0f) }
    val pressed = List(AddKey.entries.size) { Animatable(0f) }
    val buttonPressed = Animatable(0f)

    /** The button itself gone from its corner (1), while something else is open there. */
    val away = Animatable(if (away) 1f else 0f)
    val hush = Animatable(0f)
    val shutter = Animatable(0f)
    val shutterPressed = Animatable(0f)
    val act = Animatable(0f)

    /** The bar's two halves: 保存 and the results' arrow. */
    val split = Animatable(0f)
    val naming = Animatable(0f)
    val page = Animatable(0f)
    val shrunk = Animatable(0f)

    /** The back gesture over a page that steps back rather than closes. */
    val peek = Animatable(0f)

    private var heightOff by mutableStateOf(Animatable(0f))
    private var stageUpOff by mutableStateOf(Animatable(0f))
    private var stageHeightOff by mutableStateOf(Animatable(0f))
    private var noteOff by mutableStateOf(Animatable(0f))

    /** Where the keys were before one more came (听歌识曲, once it can be offered), and how far they are from there. */
    private var keysWere by mutableStateOf<List<AddRect?>>(emptyList())
    private var keysCome by mutableStateOf(Animatable(1f))

    /** Everything at rest at this stage. */
    val places: AddPlaces? by derivedStateOf {
        val button = button ?: return@derivedStateOf null
        placeAddPanel(button, space ?: return@derivedStateOf null, layout)
    }

    /** The sizes their contents are laid out at; they hold still while the keyboard moves the panel. */
    val stageSize: Size? by derivedStateOf { places?.stage?.let { Size(it.w, it.h) } }
    val keySizes: List<Size> by derivedStateOf { places?.keys.orEmpty().map { key -> key?.let { Size(it.w, it.h) } ?: Size.Zero } }
    val tall: Float by derivedStateOf { places?.tall ?: 0f }
    val keysFit: Boolean by derivedStateOf { places?.keysFit != false }

    val frame: AddFrame? by derivedStateOf {
        val rest = places ?: return@derivedStateOf null
        val button = button ?: return@derivedStateOf null
        // A line of words over the field pushes the keys up as it comes.
        val note = noteOff.value
        val now = if (note == 0f) rest else placeAddPanel(button, space ?: return@derivedStateOf null, layout.copy(note = (layout.note + note).coerceAtLeast(0f)))
        val stageH = (rest.stage.h + stageHeightOff.value).coerceAtLeast(0f)
        now.frame(
            button,
            AddMoment(
                open = open.value,
                height = (rest.panel.h + heightOff.value).coerceAtLeast(ButtonSize),
                stageY = rest.stage.y - stageUpOff.value,
                stageH = stageH,
                menu = menu.value,
                grow = grow.map { it.value },
                pressed = pressed.map { it.value },
                buttonPressed = buttonPressed.value,
                hush = hush.value,
                shutter = shutter.value,
                act = act.value,
                shutterPressed = shutterPressed.value,
                naming = naming.value,
                page = page.value,
                shrunk = shrunk.value,
                drag = drag.value,
            ),
            keysNow(now.keys),
        )
    }

    private fun keysNow(rest: List<AddRect?>): List<AddRect?> {
        val come = keysCome.value
        if (come == 1f || keysWere.size != rest.size) return rest
        return rest.mapIndexed { i, to ->
            // A new one grows from its own middle.
            to?.let { mix(keysWere[i] ?: AddRect(it.midX, it.midY, 0f, 0f, 0f), it, come) }
        }
    }

    /** As drawn: the other way round in a right-to-left layout. */
    fun facing(rect: AddRect): AddRect = if (mirrored) rect.mirrored(space?.width ?: 0f) else rect

    /** [layout] from here on; whatever is out keeps its place this frame and springs to its new one. */
    fun lay(next: AddLayout) {
        if (next == layout) return
        val was = places
        val wasNote = layout.note
        layout = next
        val now = places
        if (was == null || now == null || reduced || open.value < .02f) return
        heightOff = carry(heightOff, was.panel.h - now.panel.h)
        // Nothing lay in the stage before: it has no old place to come from (it grows out of its key).
        val fresh = was.stage.h <= 0f
        stageUpOff = carry(stageUpOff, if (fresh) 0f else now.stage.y - was.stage.y)
        stageHeightOff = carry(stageHeightOff, if (fresh || now.stage.h <= 0f) 0f else was.stage.h - now.stage.h)
        noteOff = carry(noteOff, wasNote - next.note)
        if (was.keys.indices.any { (was.keys[it] == null) != (now.keys[it] == null) }) {
            keysWere = was.keys
            keysCome = Animatable(0f).also { scope.launch { it.animateTo(1f, AddSprings.move()) } }
        }
    }

    private val carried = HashMap<Animatable<Float, AnimationVector1D>, Job>()

    /** What is still to go, [by] more than before, in one step with the change it makes up for. */
    private fun carry(old: Animatable<Float, AnimationVector1D>, by: Float): Animatable<Float, AnimationVector1D> {
        if (by == 0f) return old
        val velocity = old.velocity
        carried.remove(old)?.cancel()
        val next = Animatable(old.value + by)
        carried[next] = scope.launch {
            next.animateTo(0f, AddSprings.move(), velocity)
            carried.remove(next)
        }
        return next
    }

    /** Springs [value] to [target], keeping its speed; at once under reduced motion. */
    fun to(
        value: Animatable<Float, AnimationVector1D>,
        target: Float,
        spec: FiniteAnimationSpec<Float> = AddSprings.move(),
        velocity: Float = value.velocity,
    ) {
        if (value.targetValue == target && (value.isRunning || value.value == target)) return
        scope.launch { if (reduced) value.snapTo(target) else value.animateTo(target, spec, velocity) }
    }

    fun set(value: Animatable<Float, AnimationVector1D>, target: Float) {
        scope.launch { value.snapTo(target) }
    }

    /** Only fades, reduced motion or not. */
    fun fade(value: Animatable<Float, AnimationVector1D>, target: Float, spec: FiniteAnimationSpec<Float> = AddSprings.slowFade()) {
        if (value.targetValue == target && (value.isRunning || value.value == target)) return
        scope.launch { value.animateTo(target, spec) }
    }

    /** Faded out under reduced motion: everything back in the button at once. */
    suspend fun gone() {
        open.snapTo(0f)
        tone.snapTo(0f)
        wash.snapTo(0f)
    }

    val atRest: Boolean get() = !open.isRunning && !veil.isRunning && !wash.isRunning && !drag.isRunning

    // ── where things that fly off start ─────────────────────────────────────────────────────────────

    private val anchors = HashMap<String, LayoutCoordinates>()

    /** What has left its place in the panel and is flying: it isn't drawn there any more. */
    var taken by mutableStateOf<String?>(null)

    /** Where the panel is drawn. */
    internal var ground: LayoutCoordinates? = null

    /** The stage on screen this frame, as much of it as shows. */
    fun stageOnScreen(density: Float): Rect? {
        val at = frame?.let { f -> f.keys.getOrNull(f.up) }?.let(::facing) ?: return null
        val root = ground?.takeIf { it.isAttached }?.positionOnScreen() ?: return null
        return Rect(root.x + at.x * density, root.y + at.y * density, root.x + at.right * density, root.y + at.bottom * density)
    }

    /** Remembers where [key] is, for what flies off from it. */
    fun Modifier.flightStart(key: String): Modifier = onGloballyPositioned { anchors[key] = it }

    /** Where [key] is on screen; null when it isn't there. */
    fun startOf(key: String): Rect? = anchors[key]?.takeIf { it.isAttached }?.let {
        Rect(it.positionOnScreen(), Size(it.size.width.toFloat(), it.size.height.toFloat()))
    }

    /** What the panel shows, set by its button. */
    internal var content: @Composable (AddPanelState) -> Unit by mutableStateOf({})
}

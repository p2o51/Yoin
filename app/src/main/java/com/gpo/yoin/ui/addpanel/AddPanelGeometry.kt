package com.gpo.yoin.ui.addpanel

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import kotlin.math.max
import kotlin.math.min

/*
 * Where everything in the add panel lies (Inbox v3, the approved prototype's numbers). All of it in dp, the button at
 * the right; a right-to-left layout mirrors the finished rectangles ([AddRect.mirrored]).
 */

/** A rectangle with its four corners, dp. */
@Immutable
internal data class AddRect(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val tl: Float,
    val tr: Float = tl,
    val br: Float = tl,
    val bl: Float = tl,
) {
    val right: Float get() = x + w
    val bottom: Float get() = y + h
    val midX: Float get() = x + w / 2
    val midY: Float get() = y + h / 2

    fun mirrored(width: Float) = AddRect(width - x - w, y, w, h, tl = tr, tr = tl, br = bl, bl = br)

    fun moved(dy: Float) = if (dy == 0f) this else copy(y = y + dy)

    /** At [density], as a clip: corners no larger than fit. */
    fun roundRect(density: Float, at: Offset = Offset(x, y) * density): RoundRect {
        val size = Size(max(w, 0f), max(h, 0f)) * density
        val most = min(size.width, size.height) / 2
        fun corner(r: Float) = CornerRadius((r * density).coerceIn(0f, most))
        return RoundRect(Rect(at, size), corner(tl), corner(tr), corner(br), corner(bl))
    }
}

internal fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

internal fun mix(a: AddRect, b: AddRect, t: Float) = AddRect(
    x = mix(a.x, b.x, t),
    y = mix(a.y, b.y, t),
    w = mix(a.w, b.w, t),
    h = mix(a.h, b.h, t),
    tl = mix(a.tl, b.tl, t),
    tr = mix(a.tr, b.tr, t),
    br = mix(a.br, b.br, t),
    bl = mix(a.bl, b.bl, t),
)

/** 0 below [from], 1 above [to], eased between. */
internal fun ramp(from: Float, to: Float, v: Float): Float {
    val t = ((v - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** The ways in, in the order they are reached: 拍照 lowest at the left, 听歌识曲 lowest at the right. */
internal enum class AddKey { Camera, Photos, Listen, Audio }

/** What the panel's upper part holds. */
internal enum class AddStage {
    /** The ways in. */
    Menu,

    /** The viewfinder, grown out of 拍照. */
    Camera,

    /** The photo taken there (or the picked picture), its songs under it. */
    Shot,

    /** The listening field, grown out of 听歌识曲 or 音频. */
    Listen,

    /** Rows alone, over the field: what a link or some words came to. */
    Rows,

    /** A page of its own, over the button's row: a song list to check. */
    Page,

    /** Library's 新建: the cover the name makes. */
    New,

    /** The photo's results page: the panel is only its ✕. */
    Print,
}

/** What the panel is asked to lay out: its [stage], the height its rows and its message want, and which keys there are. */
@Immutable
internal data class AddLayout(
    val stage: AddStage,
    val rows: Float = 0f,
    /** A line of words between the keys and the field (what was wrong with a paste). */
    val note: Float = 0f,
    val keys: Set<AddKey> = AddKey.entries.toSet(),
    /** More height for the listening stage's words at a large font. */
    val words: Float = 0f,
    /** Library's 播放列表 | 拼配 choice above the cover. */
    val choice: Float = 0f,
)

/** The space the panel has, dp: the window, its safe edges, and how far down it may reach (the keyboard's top). */
@Immutable
internal data class AddSpace(val width: Float, val height: Float, val top: Float, val start: Float, val floor: Float)

@Immutable
internal class AddPlaces(
    val button: AddRect,
    /** The panel at rest: its right and bottom hold, 8dp past the button's. */
    val panel: AddRect,
    /** Null: no such key. */
    val keys: List<AddRect?>,
    /** Whether the keys have room at all (a phone on its side with its keyboard up has none). */
    val keysFit: Boolean,
    /** What the keys are laid out in, for their places in the button. */
    val menu: AddRect,
    val bar: AddRect,
    val shutter: AddRect,
    val stage: AddRect,
    val rows: AddRect,
    val note: AddRect,
    /** The viewfinder's height; a photo keeps it as rows come under it, cut above and below. */
    val tall: Float,
    /** How far the button moves up with the panel, over the keyboard. */
    val lift: Float,
)

internal const val ButtonSize = 64f
internal const val ButtonCorner = 20f
internal const val PanelCorner = 40f
internal const val PanelPad = 8f
internal const val PanelMaxWidth = 404f

/** Where 照片 and 拍照 meet, and how close. */
internal const val MeetCorner = 20f
internal const val MeetGap = 4f
private const val KeyCorner = 32f
private const val KeyHeight = 140f
private const val KeyLeast = 56f
private const val NewStage = 248f
private const val ListenStage = 320f
private const val PageStage = 560f

/** A photo keeps at least this much, however many songs are under it. */
private const val ShotLeast = 132f

/** Lays the panel out around [button] (at rest, dp) for [layout]. */
internal fun placeAddPanel(button: AddRect, space: AddSpace, layout: AddLayout): AddPlaces {
    val lift = min(0f, space.floor - PanelPad - (button.bottom + PanelPad))
    val fab = button.moved(lift)
    val right = fab.right + PanelPad
    val bottom = fab.bottom + PanelPad
    val w = min(PanelMaxWidth, right - space.start - PanelPad)
    val x = right - w
    val inner = w - 2 * PanelPad
    val top = space.top + PanelPad
    val barY = bottom - PanelPad - ButtonSize
    val room = max(0f, barY - 2 * PanelPad - top)

    // The ways in.
    val note = if (layout.stage == AddStage.Menu || layout.stage == AddStage.Rows) layout.note else 0f
    val keyH = min(KeyHeight, (room - note - MeetGap) / 2)
    val keysFit = keyH >= KeyLeast
    val rightW = Math.round(inner * .3f).toFloat()
    val leftW = inner - PanelPad - rightW
    val all = 2 * keyH + MeetGap
    val keysY = barY - PanelPad - note - all
    val leftX = x + PanelPad
    val rightX = leftX + leftW + PanelPad
    // 音频 is the smaller one, however little height there is.
    val round = min(rightW, max(48f, min(all - PanelPad - 88f, (all - PanelPad) * .45f)))
    val camera = AddKey.Camera in layout.keys
    val photos = AddKey.Photos in layout.keys
    val listen = AddKey.Listen in layout.keys
    val audio = AddKey.Audio in layout.keys
    val keys = listOf(
        AddRect(leftX, keysY + keyH + MeetGap, leftW, keyH, MeetCorner, MeetCorner, KeyCorner, KeyCorner).takeIf { camera }
            ?.let { if (photos) it else AddRect(leftX, keysY, leftW, all, KeyCorner) },
        AddRect(leftX, keysY, leftW, keyH, KeyCorner, KeyCorner, MeetCorner, MeetCorner).takeIf { photos }
            ?.let { if (camera) it else AddRect(leftX, keysY, leftW, all, KeyCorner) },
        when {
            !listen -> null
            audio -> AddRect(rightX, keysY + round + PanelPad, rightW, all - round - PanelPad, rightW / 2)
            else -> AddRect(rightX, keysY, rightW, all, rightW / 2)
        },
        when {
            !audio -> null
            listen -> AddRect(rightX + (rightW - round) / 2, keysY, round, round, round / 2)
            else -> AddRect(rightX, keysY, rightW, all, rightW / 2)
        },
    )
    val menuTop = if (keysFit) keysY - PanelPad else barY - PanelPad - note

    // What a key grows into.
    val tall = min(inner * 1.2f, room)
    val rowsWanted = if (layout.rows > 0f) layout.rows + PanelPad else 0f
    val rows = when (layout.stage) {
        AddStage.Shot, AddStage.Print -> min(rowsWanted, max(0f, tall - ShotLeast))
        AddStage.Rows -> min(rowsWanted, room)
        else -> 0f
    }
    val stageH = when (layout.stage) {
        AddStage.Camera -> tall
        // The results page: the photo it came from is still there, under the panel as it closes on its ✕.
        AddStage.Shot, AddStage.Print -> tall - rows
        AddStage.Listen -> min(max(ListenStage, layout.words), room)
        AddStage.Page -> min(PageStage, room)
        AddStage.New -> min(NewStage + layout.choice, room)
        AddStage.Menu, AddStage.Rows -> 0f
    }
    val stage = AddRect(leftX, barY - PanelPad - rows - stageH, inner, stageH, KeyCorner)
    val y = when (layout.stage) {
        AddStage.Menu -> menuTop
        AddStage.Rows -> barY - note - (if (rows > 0f) rows + PanelPad else PanelPad)
        AddStage.Print -> fab.y - PanelPad
        else -> stage.y - PanelPad
    }
    return AddPlaces(
        button = fab,
        panel = AddRect(x, y, w, bottom - y, PanelCorner),
        keys = keys,
        keysFit = keysFit,
        menu = AddRect(x, menuTop, w, bottom - menuTop, PanelCorner),
        bar = AddRect(leftX, barY, inner - ButtonSize - PanelPad, ButtonSize, ButtonSize / 2),
        shutter = AddRect(x + w / 2 - ButtonSize / 2, barY, ButtonSize, ButtonSize, ButtonSize / 2),
        stage = stage,
        rows = if (layout.stage == AddStage.New) {
            // The choice between a playlist and a Blend, over the cover.
            AddRect(leftX, stage.y, inner, layout.choice, 0f)
        } else {
            AddRect(leftX, barY - PanelPad - (if (layout.stage == AddStage.Rows) note else 0f) - max(0f, rows - PanelPad), inner, max(0f, rows - PanelPad), 0f)
        },
        note = AddRect(leftX, barY - PanelPad - note, inner, note, 0f),
        tall = tall,
        lift = lift,
    )
}

/** Where every piece is this frame, and how far each has come: what [AddMotion] makes of [AddPlaces]. */
internal class AddFrame(
    /** The panel itself (the button, closed), and how much of its own colour it has. */
    val ground: AddRect,
    val close: AddRect,
    val keys: List<AddRect?>,
    /** How much each key's icon and name show. */
    val names: List<Float>,
    /** The key that grows into the stage, or -1. */
    val up: Int,
    val bar: AddRect,
    val stage: AddRect,
    val rows: AddRect,
    val note: AddRect,
    /** A page of its own (a song list to check), grown out of the field. */
    val page: AddRect,
    /** The new list's cover box: its place, and how large against its own size. */
    val cover: AddRect,
)

/** The new list's cover, dp. */
internal const val NewCover = 184f

/** The moving numbers of one frame (each a spring's value, or the finger's). */
internal class AddMoment(
    /** 0 the button … 1 the panel; back and closing bring it down. */
    val open: Float,
    /** The panel's height at this stage, and the stage's own place, both on their springs. */
    val height: Float,
    val stageY: Float,
    val stageH: Float,
    /** 1 the ways in show … 0 they lie in the button's corner. */
    val menu: Float,
    /** How far each key has grown into the stage. */
    val grow: List<Float>,
    val pressed: List<Float>,
    val buttonPressed: Float,
    /** The field gone (0 … 1): the listening stage has none. */
    val hush: Float,
    /** The field drawn together into the shutter, and the shutter widened into its action. */
    val shutter: Float,
    val act: Float,
    val shutterPressed: Float,
    /** The new list's cover. */
    val naming: Float,
    /** The page of its own, out of the field. */
    val page: Float,
    /** The panel down to its close button: the results page is open. */
    val shrunk: Float,
    /** The finger's drag down (or, damped, up). */
    val drag: Float,
)

/** The prototype's drawPanel: every piece has its own part of the button from the beginning, so none ever lies on another. */
internal fun AddPlaces.frame(resting: AddRect, m: AddMoment, keys: List<AddRect?> = this.keys): AddFrame {
    // Over the keyboard, the button goes up with the panel it becomes.
    val fab = resting.moved(lift * m.open.coerceIn(0f, 1f))
    val pad = PanelPad * m.open
    val w = mix(ButtonSize, panel.w, m.open)
    val h = mix(ButtonSize, m.height, m.open)
    val right = fab.right + pad
    val bottom = fab.bottom + pad + m.drag
    val radius = (mix(ButtonCorner, PanelCorner, m.open) + 8f * m.buttonPressed * (1f - m.open.coerceIn(0f, 1f)))
    val round = AddRect(fab.x, fab.y + m.drag, ButtonSize, ButtonSize, ButtonSize / 2)
    val ground = mix(AddRect(right - w, bottom - h, w, h, radius), round, m.shrunk)

    fun inButton(q: AddRect, whole: Float = menu.h): AddRect = AddRect(
        x = fab.x + (q.x - menu.x) / menu.w * ButtonSize,
        y = fab.y + m.drag + ButtonSize - (menu.bottom - q.y) / whole * ButtonSize,
        w = q.w / menu.w * ButtonSize,
        h = q.h / whole * ButtonSize,
        tl = 6f,
    )

    val shown = m.open * m.menu
    val stageFull = stage.copy(y = m.stageY, h = m.stageH)
    val stageNow = mix(inButton(stageFull, max(m.height, 1f)), stageFull.moved(m.drag), m.open)
    val up = m.grow.indices.filter { m.grow[it] > .001f && keys[it] != null }.maxByOrNull { m.grow[it] } ?: -1

    fun keyRect(i: Int, place: AddRect): AddRect {
        val grown = m.grow[i]
        val still = 1f - grown.coerceIn(0f, 1f)
        val own = m.pressed[i] * still
        val other = if (i < 2 && keys[i xor 1] != null) m.pressed[i xor 1] * still else 0f
        var p = place.moved(m.drag)
        // 照片 and 拍照: the one pressed takes 8dp from the other.
        if (i < 2) p = p.copy(y = if (i == 0) p.y - 8f * (own - other) else p.y, h = p.h + 8f * (own - other))
        val t = own.coerceIn(0f, 1f)
        fun corner(r: Float) = when {
            r == MeetCorner -> mix(MeetCorner, KeyCorner, t)
            i > 1 -> mix(r, KeyCorner, t)
            else -> r
        }
        p = p.copy(tl = corner(p.tl), tr = corner(p.tr), br = corner(p.br), bl = corner(p.bl))
        val at = mix(inButton(place), p, shown)
        return if (grown > .001f) mix(at, stageNow, grown) else at
    }

    val grownRect = keys.getOrNull(up)?.let { keyRect(up, it) }
    val names = FloatArray(keys.size)
    val rects = keys.mapIndexed { i, place ->
        place ?: return@mapIndexed null
        var name = ramp(.35f, .85f, shown) * (1f - ramp(0f, .3f, m.grow[i]))
        val rect = if (i == up) {
            grownRect!!
        } else {
            val at = keyRect(i, place)
            val pushed = if (grownRect == null) at else at.pushedBy(grownRect, keys[up]!!, place)
            if (grownRect != null) {
                name *= ramp(.55f, .95f, min(pushed.w / max(at.w, .01f), pushed.h / max(at.h, .01f)))
            }
            pushed
        }
        names[i] = name
        rect
    }

    var barNow = mix(inButton(bar), bar.moved(m.drag), m.open)
    val out = barNow
    if (m.hush > .001f) barNow = mix(barNow, round, m.hush)
    // Whatever the bar has become, it draws in with the panel (back's preview): never cut by its edge.
    if (m.shutter > .001f) barNow = mix(barNow, mix(inButton(shutter), shutter.moved(m.drag), m.open), m.shutter)
    if (m.act > .001f) barNow = mix(barNow, out, m.act)
    val squeeze = 3f * m.shutterPressed * m.shutter * (1f - m.act)
    barNow = barNow.copy(x = barNow.x + squeeze, y = barNow.y + squeeze, w = barNow.w - 2 * squeeze, h = barNow.h - 2 * squeeze)

    val coverAt = AddRect(stage.midX - NewCover / 2 - 8f, stage.bottom - NewStage + (NewStage - NewCover) / 2, NewCover, NewCover, 0f)
    val naming = m.open * m.naming
    val cover = AddRect(
        x = mix(fab.x + (coverAt.x - panel.x) / panel.w * ButtonSize, coverAt.x, naming),
        y = mix(fab.y + ButtonSize - (panel.bottom - coverAt.y) / panel.h * ButtonSize, coverAt.y, naming) + m.drag,
        w = NewCover * mix(ButtonSize / panel.w, 1f, naming),
        h = NewCover * mix(ButtonSize / panel.w, 1f, naming),
        tl = 0f,
    )
    return AddFrame(
        ground = ground,
        close = round,
        keys = rects,
        names = names.asList(),
        up = up,
        bar = barNow,
        stage = stageNow,
        rows = rowsNow(m).moved(m.drag),
        note = note.moved(m.drag),
        page = mix(out, stageNow, m.page),
        cover = cover,
    )
}

/** The rows, under what is over them: they come and go with the photo's lower edge, or the panel's upper one. */
private fun AddPlaces.rowsNow(m: AddMoment): AddRect {
    val to = when {
        rows.h <= 0f || m.open < .98f -> 0f
        stage.h <= 0f -> max(0f, panel.h - m.height)
        rows.y >= stage.bottom -> m.stageY + m.stageH - stage.bottom
        else -> 0f
    }
    return if (to == 0f) rows else rows.copy(y = rows.y + to, h = max(0f, rows.h - to))
}

/** The key at rest at [own] makes way for [grown], which rests at [from]: pushed out on the side it is on. */
private fun AddRect.pushedBy(grown: AddRect, from: AddRect, own: AddRect): AddRect = when {
    own.x >= from.right -> max(x, grown.right + PanelPad).let { copy(x = it, w = max(0f, right - it)) }
    own.right <= from.x -> copy(w = max(0f, min(w, grown.x - PanelPad - x)))
    own.y > from.y -> max(y, grown.bottom + MeetGap).let { copy(y = it, h = max(0f, bottom - it)) }
    else -> copy(h = max(0f, min(h, grown.y - MeetGap - y)))
}

import SwiftUI

/*
 * Where everything in the add panel lies (Android ui/addpanel/AddPanelGeometry.kt, Inbox v3). Points, the button at the
 * right; a right-to-left layout mirrors the finished rectangles (`AddRect.mirrored`). Pure (AddPanelGeometryTests).
 */

/// A rectangle with its four corners.
struct AddRect: Equatable, Sendable {
    var x: CGFloat
    var y: CGFloat
    var w: CGFloat
    var h: CGFloat
    var tl: CGFloat
    var tr: CGFloat
    var br: CGFloat
    var bl: CGFloat

    init(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat, _ r: CGFloat = 0) {
        self.init(x, y, w, h, r, r, r, r)
    }

    init(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat, _ tl: CGFloat, _ tr: CGFloat, _ br: CGFloat, _ bl: CGFloat) {
        (self.x, self.y, self.w, self.h) = (x, y, w, h)
        (self.tl, self.tr, self.br, self.bl) = (tl, tr, br, bl)
    }

    var right: CGFloat { x + w }
    var bottom: CGFloat { y + h }
    var midX: CGFloat { x + w / 2 }
    var midY: CGFloat { y + h / 2 }
    var cgRect: CGRect { CGRect(x: x, y: y, width: max(w, 0), height: max(h, 0)) }

    func mirrored(_ width: CGFloat) -> AddRect { AddRect(width - x - w, y, w, h, tr, tl, bl, br) }

    func moved(_ dy: CGFloat) -> AddRect {
        var r = self
        r.y += dy
        return r
    }

    func with(x: CGFloat? = nil, y: CGFloat? = nil, w: CGFloat? = nil, h: CGFloat? = nil) -> AddRect {
        AddRect(x ?? self.x, y ?? self.y, w ?? self.w, h ?? self.h, tl, tr, br, bl)
    }

    /// Its corners, no larger than fit.
    var shape: AddCorners { AddCorners(tl: tl, tr: tr, br: br, bl: bl) }
}

/// A rectangle's own corners, whatever the size it is drawn at (left and right as they are, whichever way it reads).
struct AddCorners: Shape {
    var tl: CGFloat
    var tr: CGFloat
    var br: CGFloat
    var bl: CGFloat

    init(tl: CGFloat, tr: CGFloat, br: CGFloat, bl: CGFloat) { (self.tl, self.tr, self.br, self.bl) = (tl, tr, br, bl) }
    init(_ r: CGFloat) { self.init(tl: r, tr: r, br: r, bl: r) }

    var layoutDirectionBehavior: LayoutDirectionBehavior { .fixed }

    func path(in rect: CGRect) -> Path {
        guard rect.width > 0, rect.height > 0 else { return Path() }
        let most = min(rect.width, rect.height) / 2
        func fit(_ r: CGFloat) -> CGFloat { min(max(r, 0), most) }
        return Path(roundedRect: rect, cornerRadii: RectangleCornerRadii(topLeading: fit(tl), bottomLeading: fit(bl),
                                                                         bottomTrailing: fit(br), topTrailing: fit(tr)),
                    style: .circular)
    }
}

func addMix(_ a: CGFloat, _ b: CGFloat, _ t: CGFloat) -> CGFloat { a + (b - a) * t }

func addMix(_ a: AddRect, _ b: AddRect, _ t: CGFloat) -> AddRect {
    AddRect(addMix(a.x, b.x, t), addMix(a.y, b.y, t), addMix(a.w, b.w, t), addMix(a.h, b.h, t),
            addMix(a.tl, b.tl, t), addMix(a.tr, b.tr, t), addMix(a.br, b.br, t), addMix(a.bl, b.bl, t))
}

/// 0 below [from], 1 above [to], eased between.
func addRamp(_ from: CGFloat, _ to: CGFloat, _ v: CGFloat) -> CGFloat {
    let t = min(max((v - from) / (to - from), 0), 1)
    return t * t * (3 - 2 * t)
}

func addUnit(_ v: CGFloat) -> CGFloat { min(max(v, 0), 1) }

/// The ways in, in the order they are reached: 拍照 lowest at the left, 听歌识曲 lowest at the right.
enum AddKey: Int, CaseIterable, Sendable { case camera, photos, listen, audio }

/// What the panel's upper part holds.
enum AddStage: Sendable {
    /// The ways in.
    case menu
    /// The viewfinder, grown out of 拍照.
    case camera
    /// The photo taken there (or the picked picture), its songs under it.
    case shot
    /// The listening field, grown out of 听歌识曲.
    case listen
    /// Rows alone, over the field: what a link or some words came to.
    case rows
    /// A page of its own, over the button's row: a song list to check.
    case page
    /// Library's 新建: the cover the name makes.
    case new
    /// The photo's results page: the panel is only its ✕.
    case print
}

/// What the panel is asked to lay out: its [stage], the height its rows and its message want, and which keys there are.
struct AddLayout: Equatable, Sendable {
    var stage: AddStage
    var rows: CGFloat = 0
    /// A line of words between the keys and the field (what was wrong with a paste).
    var note: CGFloat = 0
    var keys: Set<AddKey> = Set(AddKey.allCases)
    /// More height for the listening stage's words at a large font.
    var words: CGFloat = 0
}

/// The space the panel has: the window, its safe edges, and how far down it may reach (the keyboard's top).
struct AddSpace: Equatable, Sendable {
    var width: CGFloat
    var height: CGFloat
    var top: CGFloat
    var start: CGFloat
    var floor: CGFloat
}

enum AddPanelMetrics {
    static let button: CGFloat = 64
    static let buttonCorner: CGFloat = 20
    static let panelCorner: CGFloat = 40
    static let pad: CGFloat = 8
    static let maxWidth: CGFloat = 404
    /// Where 照片 and 拍照 meet, and how close.
    static let meetCorner: CGFloat = 20
    static let meetGap: CGFloat = 4
    static let keyCorner: CGFloat = 32
    static let keyHeight: CGFloat = 140
    static let keyLeast: CGFloat = 56
    static let newStage: CGFloat = 248
    static let listenStage: CGFloat = 320
    static let pageStage: CGFloat = 560
    /// A photo keeps at least this much, however many songs are under it.
    static let shotLeast: CGFloat = 132
    /// The new list's cover.
    static let newCover: CGFloat = 184
}

struct AddPlaces: Equatable, Sendable {
    var button: AddRect
    /// The panel at rest: its right and bottom hold, 8 past the button's.
    var panel: AddRect
    /// Nil: no such key.
    var keys: [AddRect?]
    /// Whether the keys have room at all (a phone on its side with its keyboard up has none).
    var keysFit: Bool
    /// What the keys are laid out in, for their places in the button.
    var menu: AddRect
    var bar: AddRect
    var shutter: AddRect
    var stage: AddRect
    var rows: AddRect
    var note: AddRect
    /// The viewfinder's height; a photo keeps it as rows come under it, cut above and below.
    var tall: CGFloat
    /// How far the button moves up with the panel, over the keyboard.
    var lift: CGFloat

    /// Lays the panel out around [button] (at rest) for [layout].
    init(button: AddRect, space: AddSpace, layout: AddLayout) {
        typealias M = AddPanelMetrics
        let lift = min(0, space.floor - M.pad - (button.bottom + M.pad))
        let fab = button.moved(lift)
        let right = fab.right + M.pad
        let bottom = fab.bottom + M.pad
        let w = min(M.maxWidth, right - space.start - M.pad)
        let x = right - w
        let inner = w - 2 * M.pad
        let top = space.top + M.pad
        let barY = bottom - M.pad - M.button
        let room = max(0, barY - 2 * M.pad - top)

        // The ways in.
        let note = layout.stage == .menu || layout.stage == .rows ? layout.note : 0
        let keyH = min(M.keyHeight, (room - note - M.meetGap) / 2)
        let keysFit = keyH >= M.keyLeast
        let rightW = (inner * 0.3).rounded()
        let leftW = inner - M.pad - rightW
        let all = 2 * keyH + M.meetGap
        let keysY = barY - M.pad - note - all
        let leftX = x + M.pad
        let rightX = leftX + leftW + M.pad
        // 音频 is the smaller one, however little height there is.
        let round = min(rightW, max(48, min(all - M.pad - 88, (all - M.pad) * 0.45)))
        let has = layout.keys.contains
        let whole = AddRect(leftX, keysY, leftW, all, M.keyCorner)
        let wholeRight = AddRect(rightX, keysY, rightW, all, rightW / 2)
        let camera: AddRect? = !has(.camera) ? nil : !has(.photos) ? whole
            : AddRect(leftX, keysY + keyH + M.meetGap, leftW, keyH, M.meetCorner, M.meetCorner, M.keyCorner, M.keyCorner)
        let photos: AddRect? = !has(.photos) ? nil : !has(.camera) ? whole
            : AddRect(leftX, keysY, leftW, keyH, M.keyCorner, M.keyCorner, M.meetCorner, M.meetCorner)
        let listen: AddRect? = !has(.listen) ? nil : !has(.audio) ? wholeRight
            : AddRect(rightX, keysY + round + M.pad, rightW, all - round - M.pad, rightW / 2)
        let audio: AddRect? = !has(.audio) ? nil : !has(.listen) ? wholeRight
            : AddRect(rightX + (rightW - round) / 2, keysY, round, round, round / 2)
        let menuTop = keysFit ? keysY - M.pad : barY - M.pad - note

        // What a key grows into.
        let tall = min(inner * 1.2, room)
        let wanted = layout.rows > 0 ? layout.rows + M.pad : 0
        let rows: CGFloat = switch layout.stage {
        case .shot, .print: min(wanted, max(0, tall - M.shotLeast))
        case .rows: min(wanted, room)
        default: 0
        }
        let stageH: CGFloat = switch layout.stage {
        case .camera: tall
        // The results page: the photo it came from is still there, under the panel as it closes on its ✕.
        case .shot, .print: tall - rows
        case .listen: min(max(M.listenStage, layout.words), room)
        case .page: min(M.pageStage, room)
        case .new: min(M.newStage, room)
        case .menu, .rows: 0
        }
        let stage = AddRect(leftX, barY - M.pad - rows - stageH, inner, stageH, M.keyCorner)
        let y: CGFloat = switch layout.stage {
        case .menu: menuTop
        case .rows: barY - note - (rows > 0 ? rows + M.pad : M.pad)
        case .print: fab.y - M.pad
        default: stage.y - M.pad
        }
        self.button = fab
        panel = AddRect(x, y, w, bottom - y, M.panelCorner)
        keys = [camera, photos, listen, audio]
        self.keysFit = keysFit
        menu = AddRect(x, menuTop, w, bottom - menuTop, M.panelCorner)
        bar = AddRect(leftX, barY, inner - M.button - M.pad, M.button, M.button / 2)
        shutter = AddRect(x + w / 2 - M.button / 2, barY, M.button, M.button, M.button / 2)
        self.stage = stage
        self.rows = AddRect(leftX, barY - M.pad - (layout.stage == .rows ? note : 0) - max(0, rows - M.pad), inner,
                            max(0, rows - M.pad))
        self.note = AddRect(leftX, barY - M.pad - note, inner, note)
        self.tall = tall
        self.lift = lift
    }
}

/// Where every piece is this frame, and how far each has come: what `AddMoment` makes of `AddPlaces`.
struct AddFrame: Equatable, Sendable {
    /// The panel itself (the button, closed).
    var ground: AddRect
    var close: AddRect
    var keys: [AddRect?]
    /// How much each key's icon and name show.
    var names: [CGFloat]
    /// The key that grows into the stage, or -1.
    var up: Int
    var bar: AddRect
    var stage: AddRect
    var rows: AddRect
    var note: AddRect
    /// A page of its own (a song list to check), grown out of the field.
    var page: AddRect
    /// The new list's cover box: its place, and how large against its own size.
    var cover: AddRect

    /// The stage as much as the key grown into it shows.
    var grown: AddRect? { up >= 0 ? keys[up] : nil }
}

/// The moving numbers of one frame (each a spring's value, or the finger's).
struct AddMoment: Equatable, Sendable {
    /// 0 the button … 1 the panel; back and closing bring it down.
    var open: CGFloat = 0
    /// The panel's height at this stage, and the stage's own place, both on their springs.
    var height: CGFloat = 0
    var stageY: CGFloat = 0
    var stageH: CGFloat = 0
    /// 1 the ways in show … 0 they lie in the button's corner.
    var menu: CGFloat = 1
    /// How far each key has grown into the stage.
    var grow: [CGFloat] = [0, 0, 0, 0]
    var pressed: [CGFloat] = [0, 0, 0, 0]
    var buttonPressed: CGFloat = 0
    /// The field gone (0 … 1): the listening stage has none.
    var hush: CGFloat = 0
    /// The field drawn together into the shutter, and the shutter widened into its action.
    var shutter: CGFloat = 0
    var act: CGFloat = 0
    var shutterPressed: CGFloat = 0
    /// The new list's cover.
    var naming: CGFloat = 0
    /// The page of its own, out of the field.
    var page: CGFloat = 0
    /// The panel down to its close button: the results page is open.
    var shrunk: CGFloat = 0
    /// The finger's drag down (or, damped, up).
    var drag: CGFloat = 0
}

extension AddPlaces {
    /// Every piece has its own part of the button from the beginning, so none ever lies on another.
    func frame(resting: AddRect, _ m: AddMoment, keys: [AddRect?]? = nil) -> AddFrame {
        typealias M = AddPanelMetrics
        let keys = keys ?? self.keys
        // Over the keyboard, the button goes up with the panel it becomes.
        let fab = resting.moved(lift * addUnit(m.open))
        let pad = M.pad * m.open
        let w = addMix(M.button, panel.w, m.open)
        let h = addMix(M.button, m.height, m.open)
        let right = fab.right + pad
        let bottom = fab.bottom + pad + m.drag
        let radius = addMix(M.buttonCorner, M.panelCorner, m.open) + 8 * m.buttonPressed * (1 - addUnit(m.open))
        let round = AddRect(fab.x, fab.y + m.drag, M.button, M.button, M.button / 2)
        let ground = addMix(AddRect(right - w, bottom - h, w, h, radius), round, m.shrunk)

        func inButton(_ q: AddRect, _ whole: CGFloat? = nil) -> AddRect {
            let whole = max(whole ?? menu.h, 1)
            return AddRect(fab.x + (q.x - menu.x) / menu.w * M.button,
                           fab.y + m.drag + M.button - (menu.bottom - q.y) / whole * M.button,
                           q.w / menu.w * M.button, q.h / whole * M.button, 6)
        }

        let shown = m.open * m.menu
        let stageFull = stage.with(y: m.stageY, h: m.stageH)
        let stageNow = addMix(inButton(stageFull, max(m.height, 1)), stageFull.moved(m.drag), m.open)
        let up = m.grow.indices.filter { m.grow[$0] > 0.001 && keys[$0] != nil }.max { m.grow[$0] < m.grow[$1] } ?? -1

        func keyRect(_ i: Int, _ place: AddRect) -> AddRect {
            let grown = m.grow[i]
            let still = 1 - addUnit(grown)
            let own = m.pressed[i] * still
            let other = i < 2 && keys[i ^ 1] != nil ? m.pressed[i ^ 1] * still : 0
            var p = place.moved(m.drag)
            // 照片 and 拍照: the one pressed takes 8 from the other.
            if i < 2 {
                if i == 0 { p.y -= 8 * (own - other) }
                p.h += 8 * (own - other)
            }
            let t = addUnit(own)
            func corner(_ r: CGFloat) -> CGFloat {
                if r == M.meetCorner { return addMix(M.meetCorner, M.keyCorner, t) }
                return i > 1 ? addMix(r, M.keyCorner, t) : r
            }
            (p.tl, p.tr, p.br, p.bl) = (corner(p.tl), corner(p.tr), corner(p.br), corner(p.bl))
            let at = addMix(inButton(place), p, shown)
            return grown > 0.001 ? addMix(at, stageNow, grown) : at
        }

        let grownRect = up >= 0 ? keys[up].map { keyRect(up, $0) } : nil
        var names = [CGFloat](repeating: 0, count: keys.count)
        var rects = [AddRect?](repeating: nil, count: keys.count)
        for (i, place) in keys.enumerated() {
            guard let place else { continue }
            var name = addRamp(0.35, 0.85, shown) * (1 - addRamp(0, 0.3, m.grow[i]))
            if i == up {
                rects[i] = grownRect
            } else {
                let at = keyRect(i, place)
                if let grownRect, let from = keys[up] {
                    let pushed = at.pushed(by: grownRect, from: from, own: place)
                    name *= addRamp(0.55, 0.95, min(pushed.w / max(at.w, 0.01), pushed.h / max(at.h, 0.01)))
                    rects[i] = pushed
                } else {
                    rects[i] = at
                }
            }
            names[i] = name
        }

        var barNow = addMix(inButton(bar), bar.moved(m.drag), m.open)
        let out = barNow
        if m.hush > 0.001 { barNow = addMix(barNow, round, m.hush) }
        // Whatever the bar has become, it draws in with the panel (back's preview): never cut by its edge.
        if m.shutter > 0.001 { barNow = addMix(barNow, addMix(inButton(shutter), shutter.moved(m.drag), m.open), m.shutter) }
        if m.act > 0.001 { barNow = addMix(barNow, out, m.act) }
        let squeeze = 3 * m.shutterPressed * m.shutter * (1 - m.act)
        barNow = barNow.with(x: barNow.x + squeeze, y: barNow.y + squeeze, w: barNow.w - 2 * squeeze, h: barNow.h - 2 * squeeze)

        let coverX = stage.midX - M.newCover / 2 - 8
        let coverY = stage.bottom - M.newStage + (M.newStage - M.newCover) / 2
        let naming = m.open * m.naming
        let coverW = M.newCover * addMix(M.button / panel.w, 1, naming)
        let cover = AddRect(addMix(fab.x + (coverX - panel.x) / panel.w * M.button, coverX, naming),
                            addMix(fab.y + M.button - (panel.bottom - coverY) / max(panel.h, 1) * M.button, coverY, naming) + m.drag,
                            coverW, coverW)
        return AddFrame(ground: ground, close: round, keys: rects, names: names, up: up, bar: barNow, stage: stageNow,
                        rows: rowsNow(m).moved(m.drag), note: note.moved(m.drag), page: addMix(out, stageNow, m.page),
                        cover: cover)
    }

    /// The rows, under what is over them: they come and go with the photo's lower edge, or the panel's upper one.
    private func rowsNow(_ m: AddMoment) -> AddRect {
        let to: CGFloat = if rows.h <= 0 || m.open < 0.98 {
            0
        } else if stage.h <= 0 {
            max(0, panel.h - m.height)
        } else if rows.y >= stage.bottom {
            m.stageY + m.stageH - stage.bottom
        } else {
            0
        }
        return to == 0 ? rows : rows.with(y: rows.y + to, h: max(0, rows.h - to))
    }
}

private extension AddRect {
    /// The key at rest at [own] makes way for [grown], which rests at [from]: pushed out on the side it is on.
    func pushed(by grown: AddRect, from: AddRect, own: AddRect) -> AddRect {
        if own.x >= from.right {
            let x = max(self.x, grown.right + AddPanelMetrics.pad)
            return with(x: x, w: max(0, right - x))
        }
        if own.right <= from.x { return with(w: max(0, min(w, grown.x - AddPanelMetrics.pad - x))) }
        if own.y > from.y {
            let y = max(self.y, grown.bottom + AddPanelMetrics.meetGap)
            return with(y: y, h: max(0, bottom - y))
        }
        return with(h: max(0, min(h, grown.y - AddPanelMetrics.meetGap - y)))
    }
}

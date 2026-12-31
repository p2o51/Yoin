import CoreGraphics

/// Where an opened picture's parts lie: the picture, the keys under it, what came back from another app, the list (Android
/// `InboxImagePlan`). The list gets
/// what it needs and the picture the rest, so one screen shows every song; what is done most is at the bottom, under the
/// thumb. While words are chosen it is the other way round: the pictures have the room, whole, and the list is there only
/// where it takes none.
enum ImageLook {
    static let barHeight: CGFloat = 64
    static let barFoot: CGFloat = 8
    static let air: CGFloat = 16
    /// Between the texts and links and the list.
    static let copiedAir: CGFloat = 8
    /// Between the picture and its keys; where the dots stand between them, too.
    static let toolsAir: CGFloat = 12
    static let dotsAir: CGFloat = 24
    /// The round buttons' row over the picture.
    static let head: CGFloat = 64
    static let columnGap: CGFloat = 32
    /// A portrait's list and picture are no wider than this; a landscape's column.
    static let portraitMost: CGFloat = 640
    static let columnMost: CGFloat = 560
    /// The picture keeps this much of the height, however many songs there are; less where the type is large.
    static let pictureLeast: CGFloat = 240
    static let pictureLeastLarge: CGFloat = 140
    static let largeRow: CGFloat = 80
    /// Its keys are no narrower than this, however slim the picture.
    static let toolsLeast: CGFloat = 400
    /// A long screenshot is no narrower than this where it could be shown whole: it scrolls instead.
    static let narrowLeast: CGFloat = 280
    /// One too long for that, its words to be picked: as wide as the phone it was taken on.
    static let longWidth: CGFloat = 412
    /// Done beside the keys, in one line under the picture.
    static let doneWidth: CGFloat = 224
    static let lineMost: CGFloat = 720
    static let lineAir: CGFloat = 34
}

/// The page's room, and what the system's bars and the keyboard (`bottom`) take off each side.
struct ImageSpace: Equatable {
    var width: CGFloat
    var height: CGFloat
    var top: CGFloat = 0
    var bottom: CGFloat = 0
    var left: CGFloat = 0
    var right: CGFloat = 0
    /// Taken at the top's start by the system: an iPad window's own controls.
    var controls: CGFloat = 0
    /// A phone on its side.
    var low = false

    var wide: Bool { width >= 600 }
    /// Picture and list side by side.
    var sideBySide: Bool { width > height && (low || width >= 840) }
    /// The page's side margin.
    var edge: CGFloat { wide ? 24 : 16 }
    var barTop: CGFloat { height - bottom - ImageLook.barHeight - ImageLook.barFoot }
    /// Where the list has to end.
    func foot(bar: Bool) -> CGFloat { bar ? barTop - ImageLook.air : height - bottom - ImageLook.barFoot }
}

/// A picture seen through a window `height` tall; whole it is `imageHeight`.
struct PictureFrame: Equatable {
    var width: CGFloat
    var height: CGFloat
    var imageHeight: CGFloat
    var cropped: Bool { height < imageHeight - 1 }
}

/// How wide a picture is shown: `most`, or (`whole`) as wide as it is seen whole, a longer one `long` and scrolled.
struct PictureFit: Equatable {
    var most: CGFloat
    var whole: Bool
    var long: CGFloat

    func width(_ ratio: CGFloat, room: CGFloat) -> CGFloat {
        guard whole else { return most }
        let entire = min(most, room / ratio)
        // A hair's breadth less is rounding.
        return entire >= min(most, ImageLook.narrowLeast) - 0.5 ? entire : min(most, long)
    }

    func widest(_ ratios: [CGFloat], room: CGFloat) -> CGFloat { ratios.map { width($0, room: room) }.max() ?? most }
}

/// `ImagePlan.of`'s answer. The pictures stand side by side in one place, round `middle`, from `pictureTop` and
/// `pictureHeight` high: what the tallest (`ratio`) needs, so nothing moves as one goes on to the next.
struct ImagePlan: Equatable {
    var middle: CGFloat
    var pictureTop: CGFloat
    var pictureHeight: CGFloat
    var fit: PictureFit
    var ratio: CGFloat
    var toolsLeft: CGFloat
    var toolsTop: CGFloat
    var toolsWidth: CGFloat
    var toolsHeight: CGFloat
    var columnLeft: CGFloat
    var columnWidth: CGFloat
    /// The texts and links stand at the head of the list's column.
    var copiedTop: CGFloat
    var copiedHeight: CGFloat
    var rowsTop: CGFloat
    var rowsHeight: CGFloat
    var barTop: CGFloat
    /// From one picture to the next.
    var step: CGFloat
    /// The dots' middle; they stand under the pictures.
    var dotsY: CGFloat
    /// Nil where a picture never gets more room; else whether it has it all now.
    var big: Bool?
    /// The list has made room for the pictures: a song sent to it goes into the bar's key.
    var folds = false

    func frame(_ ratio: CGFloat) -> PictureFrame {
        let r = Self.sane(ratio)
        let width = fit.width(r, room: pictureHeight)
        return PictureFrame(width: width, height: min(width * r, pictureHeight), imageHeight: width * r)
    }

    /// A tap on the picture gives it all the room, or takes it back.
    func grows(_ ratio: CGFloat) -> Bool { big.map { $0 || frame(ratio).cropped } ?? false }

    static func sane(_ ratio: CGFloat) -> CGFloat { ratio.isFinite && ratio > 0 ? ratio : 1 }
}

/// What the page has to show: `rows` of `rowHeight` with `extra` (the prints) under them, the texts and links over them
/// `copied` high (0: none), its keys `tools` high (0: none), and whether there is a `bar`. `big`: the picture has all the room the list would take; `words`: so it has while its words
/// are chosen, and it is whole. `dots`: there are several pictures.
struct ImageWants: Equatable {
    var rows: Int
    var rowHeight: CGFloat
    var extra: CGFloat = 0
    var copied: CGFloat = 0
    var tools: CGFloat = 56
    var bar = true
    var big = false
    var words = false
    var dots = false

    var list: CGFloat { CGFloat(rows) * rowHeight + extra }
    var overList: CGFloat { copied > 0 ? copied + ImageLook.copiedAir : 0 }
    var air: CGFloat { dots ? ImageLook.dotsAir : ImageLook.toolsAir }
    var underPicture: CGFloat { tools > 0 ? air + tools : (dots ? ImageLook.dotsAir : 0) }
    var pictureLeast: CGFloat { rowHeight > ImageLook.largeRow ? ImageLook.pictureLeastLarge : ImageLook.pictureLeast }

    func fit(_ most: CGFloat, whole: Bool = true) -> PictureFit {
        PictureFit(most: most, whole: whole || words, long: words ? ImageLook.longWidth : ImageLook.narrowLeast)
    }

    /// All of the list where there is `most` for it. Else as much as there is, ending in the middle of a row, so it shows
    /// there is more (a print cut anywhere shows it by itself).
    func listHeight(_ most: CGFloat) -> CGFloat {
        if list <= 0 { return 0 }
        if list <= most { return list }
        if most >= CGFloat(rows) * rowHeight { return max(0, most) }
        return max(((most / rowHeight - 0.5).rounded(.down) + 0.5) * rowHeight, rowHeight)
    }
}

extension ImagePlan {
    /// `ratios`: the pictures' heights over their widths.
    static func of(_ space: ImageSpace, _ ratios: [CGFloat], _ wants: ImageWants) -> ImagePlan {
        let each = ratios.isEmpty ? [1] : ratios.map(sane)
        return space.sideBySide ? beside(space, each, wants) : under(space, each, wants)
    }

    private static func under(_ space: ImageSpace, _ ratios: [CGFloat], _ wants: ImageWants) -> ImagePlan {
        let edge = space.edge
        let top = space.top + ImageLook.head
        // With the list under them they stand closer to it than it would to the keys.
        let copied = wants.copied > 0
            ? ImageLook.air + wants.copied - (wants.list > 0 && !wants.big && !wants.words ? ImageLook.air - ImageLook.copiedAir : 0) : 0
        let most = max(0, space.foot(bar: wants.bar) - top - wants.underPicture - copied)
        let inner = max(0, space.width - space.left - space.right - 2 * edge)
        let width = min(ImageLook.portraitMost, inner)
        let tallest = ratios.max() ?? 1
        let listMost = most - ImageLook.air - min(width * tallest, wants.pictureLeast)
        let listHeight = wants.big || wants.words ? 0 : min(wants.listHeight(listMost), most)
        let room = max(0, most - (listHeight > 0 ? listHeight + ImageLook.air : 0))
        let fit = wants.fit(width, whole: space.wide)
        // While words are chosen the keys stay right over Done, whatever picture is above them.
        let height = wants.words ? room : min(fit.width(tallest, room: room) * tallest, room)
        let middle = space.left + edge + inner / 2
        // With Done alone under them the keys are as wide as it.
        let tools = space.wide && !wants.words ? min(max(fit.widest(ratios, room: height), ImageLook.toolsLeast), width) : width
        return ImagePlan(
            middle: middle, pictureTop: top, pictureHeight: height, fit: fit, ratio: tallest,
            toolsLeft: middle - tools / 2, toolsTop: top + height + wants.air, toolsWidth: tools, toolsHeight: wants.tools,
            columnLeft: middle - width / 2, columnWidth: width,
            copiedTop: top + height + wants.underPicture + ImageLook.air, copiedHeight: wants.copied,
            // Folded away, it goes down into the bar.
            rowsTop: wants.words ? space.barTop - ImageLook.air : top + height + wants.underPicture + ImageLook.air + wants.overList,
            rowsHeight: listHeight, barTop: space.barTop, step: tools + edge, dotsY: top + height + ImageLook.dotsAir / 2,
            big: wants.big, folds: wants.words)
    }

    /// Side by side: the picture over its keys, which stand on the bar's line; the list and the bar have the column beside.
    private static func beside(_ space: ImageSpace, _ ratios: [CGFloat], _ wants: ImageWants) -> ImagePlan {
        // On a low window the round buttons stand beside the picture and the column, not over them.
        let edge = space.edge + (space.low ? ImageLook.head : 0)
        let top = space.top + (space.low ? ImageLook.barFoot : ImageLook.head)
        let tall = max(0, space.height - space.bottom - ImageLook.barFoot - top - wants.underPicture)
        let inner = space.width - space.left - space.right - 2 * edge
        let fit = wants.fit(min(max(ImageLook.narrowLeast, inner - ImageLook.columnGap - ImageLook.columnMost + 80), inner * 0.6))
        let tallest = ratios.max() ?? 1
        if wants.words {
            let alone = wants.fit(inner)
            // The list stays only if the pictures are no smaller for it.
            if ratios.contains(where: { fit.width($0, room: tall) < alone.width($0, room: tall) - 1 }) {
                return overLine(space, edge, top, inner, alone, ratios, wants)
            }
        }
        let height = min(fit.width(tallest, room: tall) * tallest, tall)
        let tools = max(fit.widest(ratios, room: height), min(ImageLook.toolsLeast, inner * 0.5))
        let column = min(ImageLook.columnMost, inner - ImageLook.columnGap - tools)
        let left = space.left + edge + (inner - tools - ImageLook.columnGap - column) / 2
        let rowsTop = top + wants.overList
        let most = max(0, space.foot(bar: wants.bar) - rowsTop)
        return ImagePlan(
            middle: left + tools / 2, pictureTop: top, pictureHeight: height, fit: fit, ratio: tallest,
            toolsLeft: left, toolsTop: top + height + wants.air, toolsWidth: tools, toolsHeight: wants.tools,
            columnLeft: left + tools + ImageLook.columnGap, columnWidth: column, copiedTop: top, copiedHeight: wants.copied,
            rowsTop: rowsTop, rowsHeight: min(wants.listHeight(most), most), barTop: space.barTop,
            step: tools + ImageLook.columnGap, dotsY: top + height + ImageLook.dotsAir / 2)
    }

    /// The pictures alone, words being chosen, on a window wider than it is tall: under them one line, the keys and Done.
    private static func overLine(_ space: ImageSpace, _ edge: CGFloat, _ top: CGFloat, _ inner: CGFloat, _ fit: PictureFit,
                                 _ ratios: [CGFloat], _ wants: ImageWants) -> ImagePlan {
        let bar = space.barTop
        let foot = min(bar, bar + ImageLook.barHeight - wants.tools)
        let height = max(0, foot - wants.air - top)
        let line = min(max(min(fit.widest(ratios, room: height), ImageLook.lineMost),
                           ImageLook.toolsLeast + ImageLook.air + ImageLook.doneWidth), inner)
        let done = min(ImageLook.doneWidth, line * 0.4)
        let middle = space.left + edge + inner / 2
        return ImagePlan(
            middle: middle, pictureTop: top, pictureHeight: height, fit: fit, ratio: ratios.max() ?? 1,
            toolsLeft: middle - line / 2,
            toolsTop: min(bar + (ImageLook.barHeight - wants.tools) / 2, bar + ImageLook.barHeight - wants.tools),
            toolsWidth: line - ImageLook.air - done, toolsHeight: wants.tools,
            columnLeft: middle + line / 2 - done, columnWidth: done, copiedTop: top, copiedHeight: 0,
            rowsTop: bar - ImageLook.air, rowsHeight: 0, barTop: bar,
            step: max(line, fit.widest(ratios, room: height)) + ImageLook.columnGap,
            dotsY: top + height + ImageLook.dotsAir / 2, folds: true)
    }

    /// How far a picture (≤ 0) is moved up in its window so that the lines at `ys` (their middles) are seen; nil: `now`,
    /// within bounds. `zoom`: it is shown that much larger.
    static func pan(_ frame: PictureFrame, _ ys: [CGFloat]?, now: CGFloat, zoom: CGFloat = 1) -> CGFloat {
        let least = min(0, frame.height - frame.imageHeight * zoom)
        guard zoom == 1, let ys, let first = ys.min(), let last = ys.max() else { return min(max(now, least), 0) }
        let from = first - ImageLook.lineAir
        let to = last + ImageLook.lineAir
        let at = to - from > frame.height ? -from : frame.height / 2 - (from + to) / 2
        return min(max(at, least), 0)
    }
}

// Draws desktopApp/icons/Yoin.icns from the iOS app icon, on Apple's macOS icon grid: in 1024 px a rounded square of
// 824 px (continuous corners, radius 185.4), the template's soft shadow under it, and empty margins around it.
//   swift scripts/mac/make-icon.swift iosApp/Yoin/Assets.xcassets/AppIcon.appiconset/AppIcon-1024.png desktopApp/icons/Yoin.icns
import AppKit
import SwiftUI

let args = CommandLine.arguments
guard args.count == 3, let art = NSImage(contentsOfFile: args[1]) else { fatalError("make-icon.swift <icon-1024.png> <out.icns>") }
let set = FileManager.default.temporaryDirectory.appendingPathComponent("Yoin-\(UUID().uuidString).iconset")
try FileManager.default.createDirectory(at: set, withIntermediateDirectories: true)

func draw(_ px: Int) -> Data {
  let rep = NSBitmapImageRep(
    bitmapDataPlanes: nil, pixelsWide: px, pixelsHigh: px, bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true,
    isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!.retagging(with: .sRGB)!
  let context = NSGraphicsContext(bitmapImageRep: rep)!
  NSGraphicsContext.current = context
  context.imageInterpolation = .high
  let cg = context.cgContext, k = CGFloat(px) / 1024
  let square = CGRect(x: 100 * k, y: 100 * k, width: 824 * k, height: 824 * k)
  let shape = RoundedRectangle(cornerRadius: 185.4 * k, style: .continuous).path(in: square).cgPath
  cg.saveGState()
  cg.setShadow(offset: CGSize(width: 0, height: -10 * k), blur: 20 * k, color: CGColor(gray: 0, alpha: 0.3))
  cg.addPath(shape); cg.setFillColor(CGColor(gray: 0, alpha: 1)); cg.fillPath()
  cg.restoreGState()
  cg.addPath(shape); cg.clip()
  art.draw(in: square, from: .zero, operation: .sourceOver, fraction: 1)
  context.flushGraphics()
  return rep.representation(using: .png, properties: [:])!
}
for size in [16, 32, 128, 256, 512] {
  try draw(size).write(to: set.appendingPathComponent("icon_\(size)x\(size).png"))
  try draw(size * 2).write(to: set.appendingPathComponent("icon_\(size)x\(size)@2x.png"))
}
let pack = Process()
pack.executableURL = URL(fileURLWithPath: "/usr/bin/iconutil")
pack.arguments = ["-c", "icns", set.path, "-o", args[2]]
try pack.run(); pack.waitUntilExit()
try FileManager.default.removeItem(at: set)
exit(pack.terminationStatus)

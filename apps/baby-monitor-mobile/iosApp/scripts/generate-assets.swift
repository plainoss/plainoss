#!/usr/bin/env swift
// Generates the asset catalog: the app icon (an amber crescent moon over a crib rail on Moonlight indigo),
// the launch background and the accent colour. Run from anywhere: `swift iosApp/scripts/generate-assets.swift`.
// Pure CoreGraphics, so nothing is downloaded and the output is reproducible.
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let scriptDir = URL(fileURLWithPath: CommandLine.arguments[0]).deletingLastPathComponent()
let assets = scriptDir.deletingLastPathComponent().appendingPathComponent("BabyMonitor/Assets.xcassets")
let fm = FileManager.default

func rgb(_ hex: UInt32, _ alpha: CGFloat = 1) -> CGColor {
    CGColor(srgbRed: CGFloat((hex >> 16) & 0xff) / 255, green: CGFloat((hex >> 8) & 0xff) / 255,
            blue: CGFloat(hex & 0xff) / 255, alpha: alpha)
}

let indigo: UInt32 = 0x14152E
let indigoLight: UInt32 = 0x2B2D58
let amber: UInt32 = 0xF4B968
let cream: UInt32 = 0xF2EDE4

func writeJSON(_ object: Any, to url: URL) throws {
    let data = try JSONSerialization.data(withJSONObject: object, options: [.prettyPrinted, .sortedKeys])
    try data.write(to: url)
}

func drawIcon(size: Int) -> CGImage {
    let s = CGFloat(size)
    let ctx = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0,
                        space: CGColorSpace(name: CGColorSpace.sRGB)!,
                        bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    // Background: indigo with a soft glow behind the moon.
    ctx.setFillColor(rgb(indigo))
    ctx.fill(CGRect(x: 0, y: 0, width: s, height: s))
    let glow = CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: [rgb(indigoLight), rgb(indigo)] as CFArray, locations: [0, 1])!
    ctx.drawRadialGradient(glow, startCenter: CGPoint(x: s * 0.5, y: s * 0.58), startRadius: 0,
                           endCenter: CGPoint(x: s * 0.5, y: s * 0.58), endRadius: s * 0.55, options: [])

    // Crescent moon: an amber disc, then the background redrawn over an offset disc.
    let moonCenter = CGPoint(x: s * 0.5, y: s * 0.63)
    let r = s * 0.22
    ctx.setFillColor(rgb(amber))
    ctx.fillEllipse(in: CGRect(x: moonCenter.x - r, y: moonCenter.y - r, width: 2 * r, height: 2 * r))
    let cut = CGPoint(x: moonCenter.x + r * 0.48, y: moonCenter.y + r * 0.3)
    let rc = r * 0.84
    ctx.saveGState()
    ctx.addEllipse(in: CGRect(x: cut.x - rc, y: cut.y - rc, width: 2 * rc, height: 2 * rc))
    ctx.clip()
    ctx.setFillColor(rgb(indigo))
    ctx.fill(CGRect(x: 0, y: 0, width: s, height: s))
    ctx.drawRadialGradient(glow, startCenter: CGPoint(x: s * 0.5, y: s * 0.58), startRadius: 0,
                           endCenter: CGPoint(x: s * 0.5, y: s * 0.58), endRadius: s * 0.55, options: [])
    ctx.restoreGState()

    // Stars.
    ctx.setFillColor(rgb(cream, 0.9))
    for (x, y, d) in [(0.76, 0.8, 0.026), (0.84, 0.62, 0.016), (0.24, 0.82, 0.02), (0.64, 0.92, 0.014)] {
        ctx.fillEllipse(in: CGRect(x: s * x - s * d / 2, y: s * y - s * d / 2, width: s * d, height: s * d))
    }

    // Crib rail: a top bar, bars below it and a bottom bar, in cream.
    ctx.setFillColor(rgb(cream))
    let left = s * 0.2, right = s * 0.8, top = s * 0.3, bottom = s * 0.14
    let bar = s * 0.035
    let topRail = CGPath(roundedRect: CGRect(x: left, y: top, width: right - left, height: bar), cornerWidth: bar / 2, cornerHeight: bar / 2, transform: nil)
    let bottomRail = CGPath(roundedRect: CGRect(x: left, y: bottom, width: right - left, height: bar), cornerWidth: bar / 2, cornerHeight: bar / 2, transform: nil)
    ctx.addPath(topRail); ctx.addPath(bottomRail); ctx.fillPath()
    let count = 7
    let slat = s * 0.022
    for i in 0..<count {
        let x = left + bar + (right - left - 2 * bar - slat) * CGFloat(i) / CGFloat(count - 1)
        ctx.fill(CGRect(x: x, y: bottom, width: slat, height: top - bottom))
    }
    // Posts.
    for x in [left - bar * 0.2, right - bar * 0.8] {
        let post = CGPath(roundedRect: CGRect(x: x, y: bottom - s * 0.04, width: bar, height: top - bottom + s * 0.08 + bar),
                          cornerWidth: bar / 2, cornerHeight: bar / 2, transform: nil)
        ctx.addPath(post); ctx.fillPath()
    }
    return ctx.makeImage()!
}

func writePNG(_ image: CGImage, to url: URL) {
    let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
    CGImageDestinationAddImage(dest, image, nil)
    precondition(CGImageDestinationFinalize(dest), "could not write \(url.path)")
}

func colorSet(_ name: String, _ hex: UInt32) throws {
    let dir = assets.appendingPathComponent("\(name).colorset")
    try fm.createDirectory(at: dir, withIntermediateDirectories: true)
    let comps: [String: String] = [
        "red": String(format: "0x%02X", (hex >> 16) & 0xff),
        "green": String(format: "0x%02X", (hex >> 8) & 0xff),
        "blue": String(format: "0x%02X", hex & 0xff),
        "alpha": "1.000",
    ]
    try writeJSON([
        "colors": [["idiom": "universal", "color": ["color-space": "srgb", "components": comps]]],
        "info": ["author": "xcode", "version": 1],
    ], to: dir.appendingPathComponent("Contents.json"))
}

try fm.createDirectory(at: assets, withIntermediateDirectories: true)
try writeJSON(["info": ["author": "xcode", "version": 1]], to: assets.appendingPathComponent("Contents.json"))

let iconDir = assets.appendingPathComponent("AppIcon.appiconset")
try fm.createDirectory(at: iconDir, withIntermediateDirectories: true)
writePNG(drawIcon(size: 1024), to: iconDir.appendingPathComponent("AppIcon-1024.png"))
try writeJSON([
    "images": [["filename": "AppIcon-1024.png", "idiom": "universal", "platform": "ios", "size": "1024x1024"]],
    "info": ["author": "xcode", "version": 1],
], to: iconDir.appendingPathComponent("Contents.json"))

try colorSet("LaunchBackground", indigo)
try colorSet("AccentColor", amber)
print("Wrote \(assets.path)")

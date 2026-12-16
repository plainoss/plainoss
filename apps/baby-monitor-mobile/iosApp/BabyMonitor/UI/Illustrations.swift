import BabyMonitorShared
import PlainOssUI
import SwiftUI

private struct BabyPalette {
    let skin: Color
    let skinShade: Color
    let cheek: Color
    let ink: Color
    let blanket: Color
    let blanketLight: Color
    let hat: Color
    let hatBand: Color
    let pacifier: Color
    let tear: Color
    let mouth: Color
    let glint: Color

    init(night: Bool) {
        skin = Color(hex: night ? 0xE08C6E : 0xF6D2B4)
        skinShade = Color(hex: night ? 0xBC6A4F : 0xE9BB98)
        cheek = Color(hex: night ? 0xFF7E6B : 0xF4A3A0)
        ink = Color(hex: night ? 0x1A0705 : 0x3A2A33)
        blanket = Color(hex: night ? 0x9C4634 : 0x8D8BD8)
        blanketLight = Color(hex: night ? 0xC7644B : 0xA9A7EA)
        hat = Color(hex: night ? 0x963D2A : 0x7FC8C0)
        hatBand = Color(hex: night ? 0xD97254 : 0xA9E0DA)
        pacifier = Color(hex: night ? 0xFF9866 : 0xF4B968)
        tear = Color(hex: night ? 0xFFB59A : 0x8FD0FF)
        mouth = Color(hex: night ? 0x2B0A06 : 0x7A2E3A)
        glint = night ? Color(hex: 0xFFD5C2, alpha: 0.53) : Color.white.opacity(0.9)
    }
}

/**
 * Animated swaddled baby illustration reflecting Quiet, Stirring, or Crying states in Moonlight or Horizon palettes.
 */
struct BabyIllustration: View {
    @Environment(\.bmColors) private var c
    @Environment(\.accessibilityReduceMotion) private var systemReduceMotion
    @Environment(\.plainReduceMotion) private var plainReduceMotion

    let state: SessionState
    let level: Float
    var animate: Bool = true

    var body: some View {
        let shouldAnimate = animate && !systemReduceMotion && !plainReduceMotion
        TimelineView(.animation(paused: !shouldAnimate)) { context in
            let now = shouldAnimate ? context.date.timeIntervalSinceReferenceDate : 0
            Canvas { ctx, size in
                drawBaby(ctx: &ctx, size: size, t: now)
            }
        }
    }

    private func drawBaby(ctx: inout GraphicsContext, size: CGSize, t: TimeInterval) {
        let p = BabyPalette(night: c.night)
        let s = min(size.width, size.height) / 220.0
        let cx = size.width / 2
        let cy = size.height / 2 + 8 * s

        let breath = sin(t * 2.0 * .pi / 3.8)
        let fast = sin(t * 2.0 * .pi / 0.48)
        let wig = sin(t * 2.0 * .pi / 1.6)
        let zs = t.truncatingRemainder(dividingBy: 3.0) / 3.0
        let tears = t.truncatingRemainder(dividingBy: 0.9) / 0.9

        let glowColor: Color = switch state {
        case .quiet: c.accent
        case .stirring: c.warn
        case .alert: c.alert
        }
        let haloR = (68 + Double(min(max(level, 0), 1)) * 22 + breath * 3) * s
        ctx.fill(
            Path(ellipseIn: CGRect(x: cx - haloR, y: cy - haloR, width: haloR * 2, height: haloR * 2)),
            with: .radialGradient(
                Gradient(colors: [glowColor.opacity(0.28), glowColor.opacity(0.0)]),
                center: CGPoint(x: cx, y: cy),
                startRadius: 0,
                endRadius: haloR
            )
        )

        let bobY = switch state {
        case .quiet: breath * 2.0 * s
        case .stirring: wig * 2.5 * s
        case .alert: fast * 3.0 * s
        }

        // Blanket body
        let bw = 88.0 * s
        let bh = 58.0 * s
        let bRect = CGRect(x: cx - bw / 2, y: cy + 20 * s + bobY, width: bw, height: bh)
        ctx.fill(Path(roundedRect: bRect, cornerRadius: 28 * s), with: .color(p.blanket))
        let innerRect = CGRect(x: cx - bw * 0.42, y: cy + 23 * s + bobY, width: bw * 0.84, height: bh * 0.65)
        ctx.fill(Path(roundedRect: innerRect, cornerRadius: 22 * s), with: .color(p.blanketLight.opacity(0.35)))

        // Little hands
        let handWave = state == .alert ? fast * 6.0 * s : (state == .stirring ? wig * 2.5 * s : 0)
        for sign in [-1.0, 1.0] {
            let hx = cx + sign * 24 * s
            let hy = cy + 24 * s + bobY - abs(handWave)
            ctx.fill(
                Path(ellipseIn: CGRect(x: hx - 8 * s, y: hy - 8 * s, width: 16 * s, height: 16 * s)),
                with: .color(p.skin)
            )
        }

        // Ears + Face
        let faceR = 34.0 * s
        let faceY = cy - 10 * s + bobY * 0.6
        for sign in [-1.0, 1.0] {
            ctx.fill(
                Path(ellipseIn: CGRect(x: cx + sign * 33 * s - 7 * s, y: faceY - 4 * s, width: 14 * s, height: 18 * s)),
                with: .color(p.skinShade)
            )
        }
        ctx.fill(
            Path(ellipseIn: CGRect(x: cx - faceR, y: faceY - faceR, width: faceR * 2, height: faceR * 2)),
            with: .color(p.skin)
        )

        // Hat
        var hatPath = Path()
        hatPath.addArc(center: CGPoint(x: cx, y: faceY - 8 * s), radius: faceR + 2 * s, startAngle: .degrees(190), endAngle: .degrees(350), clockwise: false)
        hatPath.closeSubpath()
        ctx.fill(hatPath, with: .color(p.hat))
        let pomR = 8.5 * s
        ctx.fill(Path(ellipseIn: CGRect(x: cx - pomR, y: faceY - faceR - 14 * s, width: pomR * 2, height: pomR * 2)), with: .color(p.hatBand))
        ctx.fill(
            Path(roundedRect: CGRect(x: cx - faceR - 2 * s, y: faceY - 14 * s, width: (faceR + 2 * s) * 2, height: 9 * s), cornerRadius: 4.5 * s),
            with: .color(p.hatBand)
        )

        // Cheeks
        for sign in [-1.0, 1.0] {
            ctx.fill(
                Path(ellipseIn: CGRect(x: cx + sign * 20 * s - 7 * s, y: faceY + 6 * s, width: 14 * s, height: 8 * s)),
                with: .color(p.cheek.opacity(0.55))
            )
        }

        // Eyes & mouth per state
        switch state {
        case .quiet:
            for sign in [-1.0, 1.0] {
                var eye = Path()
                let ex = cx + sign * 13 * s
                let ey = faceY + 1 * s
                eye.move(to: CGPoint(x: ex - 5 * s, y: ey))
                eye.addQuadCurve(to: CGPoint(x: ex + 5 * s, y: ey), control: CGPoint(x: ex, y: ey + 4 * s))
                ctx.stroke(eye, with: .color(p.ink), style: StrokeStyle(lineWidth: 2.2 * s, lineCap: .round))
            }
            ctx.fill(Path(ellipseIn: CGRect(x: cx - 7 * s, y: faceY + 11 * s, width: 14 * s, height: 11 * s)), with: .color(p.pacifier))
            ctx.fill(Path(ellipseIn: CGRect(x: cx - 3 * s, y: faceY + 13.5 * s, width: 6 * s, height: 6 * s)), with: .color(p.ink.opacity(0.35)))

            if animate {
                for i in 0..<3 {
                    let phase = (zs + Double(i) * 0.33).truncatingRemainder(dividingBy: 1.0)
                    let zx = cx + 28 * s + phase * 18 * s
                    let zy = faceY - 22 * s - phase * 30 * s
                    let zText = Text("Z").font(.system(size: (11 + Double(i) * 2) * s, weight: .bold, design: .rounded)).foregroundStyle(c.accent.opacity(1.0 - phase))
                    ctx.draw(zText, at: CGPoint(x: zx, y: zy))
                }
            }
        case .stirring:
            for sign in [-1.0, 1.0] {
                let ex = cx + sign * 13 * s
                let ey = faceY + 1 * s
                if sign < 0 {
                    ctx.fill(Path(ellipseIn: CGRect(x: ex - 3.5 * s, y: ey - 3.5 * s, width: 7 * s, height: 7 * s)), with: .color(p.ink))
                    ctx.fill(Path(ellipseIn: CGRect(x: ex - 1.5 * s, y: ey - 2 * s, width: 2.5 * s, height: 2.5 * s)), with: .color(p.glint))
                } else {
                    var eye = Path()
                    eye.move(to: CGPoint(x: ex - 5 * s, y: ey))
                    eye.addQuadCurve(to: CGPoint(x: ex + 5 * s, y: ey), control: CGPoint(x: ex, y: ey + 4 * s))
                    ctx.stroke(eye, with: .color(p.ink), style: StrokeStyle(lineWidth: 2.2 * s, lineCap: .round))
                }
            }
            ctx.fill(Path(ellipseIn: CGRect(x: cx - 4 * s, y: faceY + 13 * s, width: 8 * s, height: 9 * s)), with: .color(p.mouth))
        case .alert:
            for sign in [-1.0, 1.0] {
                let ex = cx + sign * 13 * s
                let ey = faceY
                var xEye = Path()
                if sign < 0 {
                    xEye.move(to: CGPoint(x: ex - 5 * s, y: ey - 4 * s))
                    xEye.addLine(to: CGPoint(x: ex + 5 * s, y: ey))
                    xEye.addLine(to: CGPoint(x: ex - 5 * s, y: ey + 4 * s))
                } else {
                    xEye.move(to: CGPoint(x: ex + 5 * s, y: ey - 4 * s))
                    xEye.addLine(to: CGPoint(x: ex - 5 * s, y: ey))
                    xEye.addLine(to: CGPoint(x: ex + 5 * s, y: ey + 4 * s))
                }
                ctx.stroke(xEye, with: .color(p.ink), style: StrokeStyle(lineWidth: 2.4 * s, lineCap: .round, lineJoin: .round))
                let ty = ey + 7 * s + tears * 12 * s
                ctx.fill(Path(ellipseIn: CGRect(x: ex - 2.5 * s, y: ty, width: 5 * s, height: 7 * s)), with: .color(p.tear.opacity(1.0 - tears * 0.7)))
            }
            ctx.fill(Path(ellipseIn: CGRect(x: cx - 10 * s, y: faceY + 10 * s, width: 20 * s, height: 16 * s)), with: .color(p.mouth))
        }
    }
}

enum ConnLook {
    case checking, asleep, offline, dropped, lost
}

struct ConnIllustration: View {
    @Environment(\.bmColors) private var c
    @Environment(\.accessibilityReduceMotion) private var systemReduceMotion
    @Environment(\.plainReduceMotion) private var plainReduceMotion

    let look: ConnLook
    let tint: Color

    var body: some View {
        let animate = !systemReduceMotion && !plainReduceMotion
        TimelineView(.animation(paused: !animate)) { context in
            let now = animate ? context.date.timeIntervalSinceReferenceDate : 0
            Canvas { ctx, size in
                drawConn(ctx: &ctx, size: size, t: now)
            }
        }
    }

    private func drawConn(ctx: inout GraphicsContext, size: CGSize, t: TimeInterval) {
        let s = min(size.width / 260.0, size.height / 140.0)
        let phoneW = 60.0 * s
        let phoneH = 102.0 * s
        let y = (size.height - phoneH) / 2
        let left = CGRect(x: (size.width / 2) - 110 * s, y: y, width: phoneW, height: phoneH)
        let right = CGRect(x: (size.width / 2) + 50 * s, y: y, width: phoneW, height: phoneH)
        let flow = (t / 1.4).truncatingRemainder(dividingBy: 1.0)
        let pulse = 0.5 + 0.5 * (0.5 + 0.5 * sin(t * 4.0))

        let babyOutline: Color = (look == .dropped || look == .lost) ? tint.opacity(pulse) : (look == .asleep ? tint.opacity(0.6) : c.accent)
        let parentOutline: Color = look == .offline ? tint.opacity(pulse) : c.accent

        for (rect, outline, label) in [(left, babyOutline, "waveform"), (right, parentOutline, "ear")] {
            ctx.fill(Path(roundedRect: rect, cornerRadius: 12 * s), with: .color(c.surface))
            ctx.stroke(Path(roundedRect: rect, cornerRadius: 12 * s), with: .color(outline), lineWidth: 2 * s)
            let sym = Text(Image(systemName: label)).font(.system(size: 20 * s)).foregroundStyle(outline)
            ctx.draw(sym, at: CGPoint(x: rect.midX, y: rect.midY))
        }

        let ax = left.maxX + 10 * s
        let bx = right.minX - 10 * s
        let count = 9
        for i in 0..<count {
            let f = Double(i) / Double(count - 1)
            let px = ax + (bx - ax) * f
            let py = size.height / 2 - sin(f * .pi) * 10 * s
            if (look == .dropped || look == .lost) && (0.36...0.64).contains(f) { continue }
            if look == .offline && f > 0.62 { continue }
            let r: Double
            let col: Color
            if look == .checking {
                let hot = max(0, min(1, 1.0 - abs(f - flow) * 4.0))
                r = (2.6 + 2.4 * hot) * s
                col = tint.opacity(0.25 + 0.75 * hot)
            } else if look == .asleep {
                r = 2.4 * s
                col = c.muted.opacity(0.35)
            } else {
                r = 2.6 * s
                col = tint.opacity(0.6)
            }
            ctx.fill(Path(ellipseIn: CGRect(x: px - r, y: py - r, width: r * 2, height: r * 2)), with: .color(col))
        }
    }
}

import SwiftUI

/// Crisp geometric AR Ruler brand mark matching the Android vector drawable.
public struct RulerMarkView: View {
    public var color: Color = RulerTheme.lime
    public var size: CGFloat = 30

    public init(color: Color = RulerTheme.lime, size: CGFloat = 30) {
        self.color = color
        self.size = size
    }

    public var body: some View {
        Canvas { context, canvasSize in
            let w = canvasSize.width
            let h = canvasSize.height
            let rect = CGRect(x: w * 0.08, y: h * 0.24, width: w * 0.84, height: h * 0.52)
            let body = Path(roundedRect: rect, cornerRadius: w * 0.14)
            context.stroke(body, with: .color(color), lineWidth: max(1.6, w * 0.075))

            // Ruler tick marks
            var ticks = Path()
            let positions: [(CGFloat, CGFloat)] = [
                (0.26, 0.24),
                (0.42, 0.15),
                (0.58, 0.24),
                (0.74, 0.15),
            ]
            for (xFrac, lenFrac) in positions {
                let x = w * xFrac
                ticks.move(to: CGPoint(x: x, y: rect.minY))
                ticks.addLine(to: CGPoint(x: x, y: rect.minY + h * lenFrac))
            }
            context.stroke(ticks, with: .color(color), style: StrokeStyle(lineWidth: max(1.4, w * 0.06), lineCap: .round))
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

public struct ReticleView: View {
    public let ready: Bool

    public init(ready: Bool) {
        self.ready = ready
    }

    public var body: some View {
        let strokeColor = ready ? RulerTheme.lime : Color.white.opacity(0.72)
        ZStack {
            Circle()
                .fill(RulerTheme.ink.opacity(0.45))
                .frame(width: 42, height: 42)
            Circle()
                .stroke(strokeColor, lineWidth: 2)
                .frame(width: 29, height: 29)
            Circle()
                .fill(strokeColor)
                .frame(width: 6, height: 6)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

import PlainOssUI
import SwiftUI
import TunerCore

struct DisplayModel {
    let reading: TunerReading
    let hint: String
    let strobeHint: String
    let description: String
    let toleranceCents: Int
    let naming: NoteNaming
    let history: [Float]?
    let compact: Bool
    let expanded: Bool

    init(
        reading: TunerReading,
        hint: String,
        strobeHint: String,
        description: String,
        toleranceCents: Int,
        naming: NoteNaming,
        history: [Float]?,
        compact: Bool,
        expanded: Bool = false
    ) {
        self.reading = reading
        self.hint = hint
        self.strobeHint = strobeHint
        self.description = description
        self.toleranceCents = toleranceCents
        self.naming = naming
        self.history = history
        self.compact = compact
        self.expanded = expanded
    }
}

struct DialNeedleShape: Shape {
    var angleDegrees: Double
    var inset: CGFloat = 28
    var bottomPad: CGFloat = 38

    var animatableData: Double {
        get { angleDegrees }
        set { angleDegrees = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let cx = rect.midX
        let cy = rect.maxY - 14
        let r = min(rect.width / 2 - inset, rect.height - bottomPad)
        guard r > 24 else { return Path() }

        let rad = CGFloat(angleDegrees) * .pi / 180
        let tip = CGPoint(x: cx + (r - 4) * sin(rad), y: cy - (r - 4) * cos(rad))
        var path = Path()
        path.move(to: CGPoint(x: cx, y: cy))
        path.addLine(to: tip)
        return path
    }
}

private func panoramicDialMetrics(in size: CGSize) -> (cx: CGFloat, cy: CGFloat, r: CGFloat) {
    let r = max(48, min(size.width * 0.40, size.height * 0.66))
    let cx = size.width / 2
    let cy = min(size.height * 0.80, size.height - 20)
    return (cx, cy, r)
}

private let dialTickValues: [Int] = Array(stride(from: -50, through: -15, by: 5))
    + Array(-10...10)
    + Array(stride(from: 15, through: 50, by: 5))
private let panoramicDialMarkers: [(Float, String)] = [(-50, "−50"), (-10, "−10"), (0, "0"), (10, "+10"), (50, "+50")]
private let compactDialMarkers: [(Float, String)] = [(-50, "−50"), (-10, "−10"), (10, "+10"), (50, "+50")]
private let strobeExpandedWidths: [CGFloat] = [16, 32, 64]
private let strobeCompactWidths: [CGFloat] = [10, 20, 40]
private let traceGridSteps: [Int] = [-50, -25, 0, 25, 50]

private struct PanoramicDialFace: View, Equatable {
    let toleranceCents: Int
    let colors: TunerColors

    var body: some View {
        Canvas { context, size in
            let metrics = panoramicDialMetrics(in: size)
            let r = metrics.r
            guard r > 40 else { return }

            func polar(_ cents: Float, _ radius: CGFloat) -> CGPoint {
                let deg = CGFloat(TunerDisplayMath.dialAngle(cents: cents))
                let rad = deg * .pi / 180
                return CGPoint(x: metrics.cx + radius * sin(rad), y: metrics.cy - radius * cos(rad))
            }

            let endDeg = CGFloat(TunerDisplayMath.dialAngle(cents: 50))
            var trackArc = Path()
            trackArc.addArc(
                center: CGPoint(x: metrics.cx, y: metrics.cy),
                radius: r + 2,
                startAngle: .degrees(-90 - endDeg),
                endAngle: .degrees(-90 + endDeg),
                clockwise: false
            )
            context.stroke(
                trackArc,
                with: .color(colors.track.opacity(0.32)),
                style: StrokeStyle(lineWidth: 6, lineCap: .round)
            )

            let tol = Float(toleranceCents)
            let tolDeg = CGFloat(TunerDisplayMath.dialAngle(cents: tol))
            var tolArc = Path()
            tolArc.addArc(
                center: CGPoint(x: metrics.cx, y: metrics.cy),
                radius: r + 6,
                startAngle: .degrees(-90 - tolDeg),
                endAngle: .degrees(-90 + tolDeg),
                clockwise: false
            )
            context.stroke(
                tolArc,
                with: .color(colors.tuned.opacity(0.45)),
                style: StrokeStyle(lineWidth: 7, lineCap: .round)
            )

            for t in dialTickValues {
                let major = abs(t) == 0 || abs(t) == 10 || abs(t) == 50
                let inner: CGFloat = r - (major ? 22 : (t % 5 == 0 ? 14 : 8))
                var tickPath = Path()
                tickPath.move(to: polar(Float(t), r))
                tickPath.addLine(to: polar(Float(t), inner))
                context.stroke(
                    tickPath,
                    with: .color(t == 0 ? colors.tuned : (major ? colors.muted : colors.track)),
                    lineWidth: t == 0 ? 3 : (major ? 2.2 : 1.5)
                )
            }

            for (cents, label) in panoramicDialMarkers {
                let pt = polar(cents, r + 22)
                context.draw(
                    Text(label)
                        .font(.system(size: 13, weight: cents == 0 ? .bold : .medium, design: .monospaced))
                        .foregroundColor(cents == 0 ? colors.tuned : colors.muted),
                    at: pt,
                    anchor: .center
                )
            }

            let endRad = CGFloat(72.0 * .pi / 180.0)
            let endRadius = r + 6
            context.draw(
                Text("♭").font(.system(size: 20, design: .monospaced)).foregroundColor(colors.muted),
                at: CGPoint(x: metrics.cx - endRadius * sin(endRad), y: metrics.cy - endRadius * cos(endRad)),
                anchor: .center
            )
            context.draw(
                Text("♯").font(.system(size: 20, design: .monospaced)).foregroundColor(colors.muted),
                at: CGPoint(x: metrics.cx + endRadius * sin(endRad), y: metrics.cy - endRadius * cos(endRad)),
                anchor: .center
            )
        }
    }
}

private struct CompactDialFace: View, Equatable {
    let toleranceCents: Int
    let colors: TunerColors

    var body: some View {
        Canvas { context, size in
            let cx = size.width / 2
            let cy = size.height - 14
            let r = min(size.width / 2 - 28, size.height - 38)
            guard r > 24 else { return }

            func polar(_ cents: Float, _ radius: CGFloat) -> CGPoint {
                let deg = CGFloat(TunerDisplayMath.dialAngle(cents: cents))
                let rad = deg * .pi / 180
                return CGPoint(x: cx + radius * sin(rad), y: cy - radius * cos(rad))
            }

            let tol = Float(toleranceCents)
            let tolDeg = CGFloat(TunerDisplayMath.dialAngle(cents: tol))
            var arcPath = Path()
            arcPath.addArc(
                center: CGPoint(x: cx, y: cy),
                radius: r + 5,
                startAngle: .degrees(-90 - tolDeg),
                endAngle: .degrees(-90 + tolDeg),
                clockwise: false
            )
            context.stroke(
                arcPath,
                with: .color(colors.tuned.opacity(0.38)),
                style: StrokeStyle(lineWidth: 6, lineCap: .round)
            )

            for t in dialTickValues {
                let major = abs(t) == 0 || abs(t) == 10 || abs(t) == 50
                let inner: CGFloat = r - (major ? 18 : (t % 5 == 0 ? 11 : 6))
                var tickPath = Path()
                tickPath.move(to: polar(Float(t), r))
                tickPath.addLine(to: polar(Float(t), inner))
                context.stroke(
                    tickPath,
                    with: .color(major ? colors.muted : colors.track),
                    lineWidth: major ? 2 : 1.5
                )
            }

            for (cents, label) in compactDialMarkers {
                let pt = polar(cents, r + 18)
                context.draw(
                    Text(label).font(.system(size: 11, design: .monospaced)).foregroundColor(colors.muted),
                    at: pt,
                    anchor: .center
                )
            }
            let endRad = CGFloat(70.0 * .pi / 180.0)
            let endRadius = r + 2
            context.draw(
                Text("♭").font(.system(size: 16, design: .monospaced)).foregroundColor(colors.muted),
                at: CGPoint(x: cx - endRadius * sin(endRad), y: cy - endRadius * cos(endRad)),
                anchor: .center
            )
            context.draw(
                Text("♯").font(.system(size: 16, design: .monospaced)).foregroundColor(colors.muted),
                at: CGPoint(x: cx + endRadius * sin(endRad), y: cy - endRadius * cos(endRad)),
                anchor: .center
            )
        }
    }
}

private struct FieldCenterLine: View, Equatable {
    let color: Color

    var body: some View {
        Canvas { context, size in
            guard size.width > 36 else { return }
            let midY = size.height / 2
            var line = Path()
            line.move(to: CGPoint(x: 18, y: midY))
            line.addLine(to: CGPoint(x: size.width - 18, y: midY))
            context.stroke(
                line,
                with: .color(color.opacity(0.4)),
                style: StrokeStyle(lineWidth: 2, dash: [6, 4])
            )
        }
    }
}

private struct TraceGridBackground: View, Equatable {
    let toleranceCents: Int
    let cardFill: Color
    let colors: TunerColors

    var body: some View {
        Canvas { context, size in
            let fullRect = CGRect(origin: .zero, size: size)
            context.fill(Path(roundedRect: fullRect, cornerRadius: 16), with: .color(cardFill))

            let left: CGFloat = 34
            let right = size.width - 10
            let half = max(12, size.height / 2 - 12)
            func yOf(_ cents: Float) -> CGFloat {
                let clamped = min(max(cents, -50), 50)
                return size.height / 2 - CGFloat(clamped) / 50 * half
            }

            let tol = Float(toleranceCents)
            let tolRect = CGRect(
                x: left,
                y: yOf(tol),
                width: max(0, right - left),
                height: max(0, yOf(-tol) - yOf(tol))
            )
            context.fill(Path(tolRect), with: .color(colors.tuned.opacity(0.14)))

            for g in traceGridSteps {
                let y = yOf(Float(g))
                var grid = Path()
                grid.move(to: CGPoint(x: left, y: y))
                grid.addLine(to: CGPoint(x: right, y: y))
                context.stroke(grid, with: .color(colors.onSurface.opacity(g == 0 ? 0.28 : 0.08)), lineWidth: 1)

                let label = g > 0 ? "+\(g)" : (g < 0 ? "−\(-g)" : "0")
                context.draw(
                    Text(label).font(.system(size: 10, design: .monospaced)).foregroundColor(colors.muted),
                    at: CGPoint(x: left - 6, y: y),
                    anchor: .trailing
                )
            }

            for div in 1...3 {
                let x = left + (right - left) * CGFloat(div) / 4.0
                var vLine = Path()
                vLine.move(to: CGPoint(x: x, y: 8))
                vLine.addLine(to: CGPoint(x: x, y: size.height - 8))
                context.stroke(vLine, with: .color(colors.onSurface.opacity(0.05)), lineWidth: 1)
            }
        }
    }
}

private struct DialArcNeedleShape: Shape {
    var angleDegrees: Double
    var innerRatio: CGFloat = 0.72

    var animatableData: Double {
        get { angleDegrees }
        set { angleDegrees = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let m = panoramicDialMetrics(in: rect.size)
        guard m.r > 40 else { return Path() }

        let rad = CGFloat(angleDegrees) * .pi / 180
        let p0 = CGPoint(x: m.cx + (m.r * innerRatio) * sin(rad), y: m.cy - (m.r * innerRatio) * cos(rad))
        let p1 = CGPoint(x: m.cx + (m.r - 2) * sin(rad), y: m.cy - (m.r - 2) * cos(rad))
        var path = Path()
        path.move(to: p0)
        path.addLine(to: p1)
        return path
    }
}

private struct DialArcNeedleDotShape: Shape {
    var angleDegrees: Double
    var innerRatio: CGFloat = 0.72

    var animatableData: Double {
        get { angleDegrees }
        set { angleDegrees = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let m = panoramicDialMetrics(in: rect.size)
        guard m.r > 40 else { return Path() }

        let rad = CGFloat(angleDegrees) * .pi / 180
        let center = CGPoint(x: m.cx + (m.r * innerRatio) * sin(rad), y: m.cy - (m.r * innerRatio) * cos(rad))
        return Path(ellipseIn: CGRect(x: center.x - 4.5, y: center.y - 4.5, width: 9, height: 9))
    }
}

struct FieldLevelShape: Shape {
    var levelOffset: CGFloat

    var animatableData: CGFloat {
        get { levelOffset }
        set { levelOffset = newValue }
    }

    func path(in rect: CGRect) -> Path {
        guard rect.height > 24, rect.width > 16 else { return Path() }
        let midY = rect.midY
        let ly = min(max(midY + levelOffset, 12), rect.height - 12)
        var path = Path()
        path.move(to: CGPoint(x: 8, y: ly))
        path.addLine(to: CGPoint(x: rect.width - 8, y: ly))
        return path
    }
}

final class StrobePhaseTracker {
    private(set) var lastDate: Date?
    private(set) var phase: Double = 0

    func advance(to date: Date, cents: Double, active: Bool) -> Double {
        guard active else {
            lastDate = nil
            phase = 0
            return 0
        }
        let dt: Double
        if let lastDate {
            dt = min(max(date.timeIntervalSince(lastDate), 0), 0.05)
        } else {
            dt = 0
        }
        lastDate = date
        let clampedCents = min(max(cents, -300), 300)
        phase = (phase + clampedCents * 1.1 * dt).truncatingRemainder(dividingBy: 1024)
        return phase
    }
}

struct NoteReadoutView: View {
    let reading: TunerReading
    let naming: NoteNaming
    let color: Color
    var size: CGFloat = 96

    @Environment(\.tunerColors) private var colors

    var body: some View {
        HStack(alignment: .top, spacing: 2) {
            if let midi = reading.noteMidi {
                let parts = TunerDisplayMath.noteParts(midi: midi, naming: naming)
                Text(parts.letter)
                    .font(.system(size: size, weight: .black))
                    .tracking(-2)
                    .foregroundStyle(color)
                VStack(alignment: .leading, spacing: 0) {
                    Text(parts.accidental.isEmpty ? " " : parts.accidental)
                        .font(.system(size: size * 0.42, weight: .black))
                        .foregroundStyle(color)
                    Text(parts.octave)
                        .font(.system(size: size * 0.22, design: .monospaced))
                        .foregroundStyle(colors.muted)
                }
                .padding(.top, size * 0.1)
            } else {
                Text("·")
                    .font(.system(size: size, weight: .black))
                    .foregroundStyle(colors.track)
            }
        }
    }
}

private struct ReadoutRow: View {
    let model: DisplayModel
    let color: Color
    @Environment(\.tunerColors) private var colors

    var body: some View {
        HStack(alignment: .lastTextBaseline, spacing: 14) {
            Text(TunerDisplayMath.centsText(reading: model.reading, fine: model.toleranceCents == 1))
                .font(.system(size: model.expanded ? 28 : 26, weight: .semibold, design: .monospaced))
                .foregroundStyle(color)
            if let hz = model.reading.hz {
                Text(TunerDisplayMath.hzText(hz))
                    .font(.system(size: model.expanded ? 14 : 13, design: .monospaced))
                    .foregroundStyle(colors.muted)
            }
        }
    }
}

struct HintSlotView: View {
    let text: String
    let color: Color
    var fontSize: CGFloat = 19
    var lineHeight: CGFloat = 24

    @ScaledMetric(relativeTo: .title3) private var scaleFactor: CGFloat = 19

    var body: some View {
        let effectiveSize = min(fontSize * (scaleFactor / 19.0), fontSize * 1.35)
        let effectiveLineHeight = max(lineHeight, effectiveSize * 1.25)
        Text(text)
            .font(.system(size: effectiveSize, weight: .bold))
            .foregroundStyle(color)
            .multilineTextAlignment(.center)
            .lineLimit(3)
            .minimumScaleFactor(0.58)
            .frame(maxWidth: .infinity, minHeight: effectiveLineHeight * 2, maxHeight: effectiveLineHeight * 2, alignment: .top)
            .padding(.horizontal, 16)
    }
}

struct DialCanvas: View {
    let model: DisplayModel

    @Environment(\.tunerColors) private var colors
    @Environment(\.accessibilityReduceMotion) private var accessibilityReduceMotion
    @Environment(\.plainReduceMotion) private var plainReduceMotion

    private var reduceMotion: Bool {
        accessibilityReduceMotion || plainReduceMotion
    }

    private var stateColor: Color {
        colors.of(model.reading.state)
    }

    private var targetAngle: Double {
        model.reading.hasSignal ? Double(TunerDisplayMath.dialAngle(cents: Float(model.reading.cents))) : 0
    }

    var body: some View {
        Group {
            if model.expanded {
                panoramicDialBody
            } else {
                compactDialBody
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(model.description)
        .accessibilityAddTraits(.updatesFrequently)
        .accessibilityIdentifier("display.dial")
    }

    private var panoramicDialBody: some View {
        GeometryReader { geo in
            let m = panoramicDialMetrics(in: geo.size)
            let noteSize = min(max(m.r * 0.44, 80), 124)

            ZStack {
                PanoramicDialFace(toleranceCents: model.toleranceCents, colors: colors)
                    .equatable()

                DialArcNeedleShape(angleDegrees: targetAngle)
                    .stroke(stateColor, style: StrokeStyle(lineWidth: 4.5, lineCap: .round))
                    .animation(reduceMotion ? nil : .spring(response: 0.28, dampingFraction: 0.72), value: targetAngle)

                DialArcNeedleDotShape(angleDegrees: targetAngle)
                    .fill(stateColor)
                    .animation(reduceMotion ? nil : .spring(response: 0.28, dampingFraction: 0.72), value: targetAngle)

                VStack(spacing: 4) {
                    NoteReadoutView(
                        reading: model.reading,
                        naming: model.naming,
                        color: stateColor,
                        size: noteSize
                    )
                    .environment(\.layoutDirection, .leftToRight)

                    ReadoutRow(model: model, color: stateColor)
                        .environment(\.layoutDirection, .leftToRight)

                    Text(model.hint)
                        .font(.system(size: 18, weight: .bold))
                        .foregroundStyle(stateColor)
                        .lineLimit(1)
                        .minimumScaleFactor(0.65)
                        .padding(.top, 2)
                }
                .position(x: m.cx, y: m.cy - m.r * 0.22)
            }
            .environment(\.layoutDirection, .leftToRight)
            .animation(reduceMotion ? nil : .easeInOut(duration: 0.18), value: model.reading.state)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var compactDialBody: some View {
        VStack(spacing: 4) {
            NoteReadoutView(
                reading: model.reading,
                naming: model.naming,
                color: stateColor,
                size: model.compact ? 64 : 96
            )
            .environment(\.layoutDirection, .leftToRight)

            ZStack {
                CompactDialFace(toleranceCents: model.toleranceCents, colors: colors)
                    .equatable()

                Circle()
                    .fill(stateColor)
                    .frame(width: 14, height: 14)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
                    .padding(.bottom, 7)

                DialNeedleShape(angleDegrees: targetAngle)
                    .stroke(stateColor, style: StrokeStyle(lineWidth: 3.5, lineCap: .round))
                    .animation(reduceMotion ? nil : .spring(response: 0.28, dampingFraction: 0.72), value: targetAngle)
            }
            .frame(maxWidth: 360)
            .frame(height: model.compact ? 130 : 176)
            .padding(.horizontal, 12)
            .environment(\.layoutDirection, .leftToRight)
            .animation(reduceMotion ? nil : .easeInOut(duration: 0.18), value: model.reading.state)

            ReadoutRow(model: model, color: stateColor)
                .environment(\.layoutDirection, .leftToRight)
            HintSlotView(text: model.hint, color: stateColor)
                .padding(.top, 6)
        }
    }
}

struct StrobeCanvas: View {
    let model: DisplayModel

    @Environment(\.tunerColors) private var colors
    @Environment(\.accessibilityReduceMotion) private var accessibilityReduceMotion
    @Environment(\.plainReduceMotion) private var plainReduceMotion
    @State private var phaseTracker = StrobePhaseTracker()

    private var reduceMotion: Bool {
        accessibilityReduceMotion || plainReduceMotion
    }

    private var stateColor: Color {
        colors.of(model.reading.state)
    }

    var body: some View {
        let active = model.reading.hasSignal && !reduceMotion

        VStack(spacing: 4) {
            NoteReadoutView(
                reading: model.reading,
                naming: model.naming,
                color: stateColor,
                size: model.expanded ? 88 : (model.compact ? 56 : 76)
            )
            .environment(\.layoutDirection, .leftToRight)

            TimelineView(.animation(paused: !active)) { timeline in
                let phase = phaseTracker.advance(to: timeline.date, cents: model.reading.cents, active: active)

                Canvas { context, size in
                    let rect = CGRect(origin: .zero, size: size)
                    context.fill(Path(roundedRect: rect, cornerRadius: 16), with: .color(model.expanded ? colors.surface2.opacity(0.55) : colors.surface))

                    let alpha: Double = model.reading.hasSignal ? 0.95 : 0.18
                    let bandH = size.height / 3
                    let widths = model.expanded ? strobeExpandedWidths : strobeCompactWidths
                    let stripeShading = GraphicsContext.Shading.color(stateColor.opacity(alpha))
                    for (i, w) in widths.enumerated() {
                        let speedMul = CGFloat(1 << i)
                        let rawShift = CGFloat(phase) * speedMul
                        let shift = rawShift.truncatingRemainder(dividingBy: 2 * w)
                        var bandPath = Path()
                        let bandY = CGFloat(i) * bandH + 6
                        let bandHeight = bandH - 12
                        var x = -2 * w + shift
                        while x < size.width + w {
                            bandPath.addRect(CGRect(x: x, y: bandY, width: w, height: bandHeight))
                            x += 2 * w
                        }
                        context.fill(bandPath, with: stripeShading)
                    }
                    if model.expanded {
                        var centerHairline = Path()
                        centerHairline.move(to: CGPoint(x: size.width / 2, y: 8))
                        centerHairline.addLine(to: CGPoint(x: size.width / 2, y: size.height - 8))
                        context.stroke(
                            centerHairline,
                            with: .color(colors.onSurface.opacity(0.28)),
                            style: StrokeStyle(lineWidth: 1.5, dash: [4, 4])
                        )
                    }
                    if model.reading.state == .inTune {
                        context.stroke(
                            Path(roundedRect: rect.insetBy(dx: 1.5, dy: 1.5), cornerRadius: 16),
                            with: .color(colors.tuned),
                            lineWidth: 3
                        )
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .frame(maxWidth: model.expanded ? .infinity : 380)
                .frame(minHeight: model.compact ? 88 : (model.expanded ? 170 : 130), maxHeight: model.expanded ? .infinity : (model.compact ? 96 : 150))
                .padding(.horizontal, model.expanded ? 6 : 20)
                .padding(.vertical, model.compact ? 8 : (model.expanded ? 8 : 14))
            }
            .environment(\.layoutDirection, .leftToRight)

            ReadoutRow(model: model, color: stateColor)
                .environment(\.layoutDirection, .leftToRight)
            HintSlotView(text: model.strobeHint, color: stateColor)
                .padding(.top, 6)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(model.description)
        .accessibilityAddTraits(.updatesFrequently)
        .accessibilityIdentifier("display.strobe")
    }
}

struct FieldCanvas: View {
    let model: DisplayModel

    @Environment(\.tunerColors) private var colors
    @Environment(\.accessibilityReduceMotion) private var accessibilityReduceMotion
    @Environment(\.plainReduceMotion) private var plainReduceMotion

    private var reduceMotion: Bool {
        accessibilityReduceMotion || plainReduceMotion
    }

    private var bgColor: Color {
        let r = model.reading
        let alpha = Double(TunerDisplayMath.fieldAccentAlpha(reading: r))
        if !r.hasSignal { return colors.surface }
        if r.state == .inTune { return colors.tuned.opacity(alpha) }
        return (r.cents < 0 ? colors.flat : colors.sharp).opacity(alpha)
    }

    var body: some View {
        let r = model.reading
        let fg = colors.onSurface
        let stateColor = colors.of(r.state)
        let levelOffset = CGFloat(TunerDisplayMath.fieldLevelOffset(reading: r))

        ZStack {
            colors.background
            bgColor
                .animation(reduceMotion ? nil : .easeInOut(duration: 0.22), value: model.reading.state)

            FieldCenterLine(color: fg)
                .equatable()
                .environment(\.layoutDirection, .leftToRight)

            FieldLevelShape(levelOffset: levelOffset)
                .stroke(fg.opacity(r.hasSignal ? 0.95 : 0.3), style: StrokeStyle(lineWidth: 5, lineCap: .round))
                .environment(\.layoutDirection, .leftToRight)
                .animation(reduceMotion ? nil : .spring(response: 0.24, dampingFraction: 0.8), value: levelOffset)

            VStack(spacing: 4) {
                NoteReadoutView(
                    reading: r,
                    naming: model.naming,
                    color: stateColor,
                    size: model.expanded ? 116 : (model.compact ? 72 : 112)
                )
                .environment(\.layoutDirection, .leftToRight)
                HintSlotView(text: model.hint, color: fg, fontSize: model.compact ? 18 : 21, lineHeight: 26)
                let details: String = {
                    guard r.hasSignal else { return " " }
                    let c = TunerDisplayMath.centsText(reading: r, fine: false)
                    if let hz = r.hz {
                        return "\(c) · \(TunerDisplayMath.hzText(hz))"
                    }
                    return c
                }()
                Text(details)
                    .font(.system(size: model.expanded ? 15 : 13, design: .monospaced))
                    .foregroundStyle(fg.opacity(0.85))
                    .lineLimit(1)
                    .padding(.top, 6)
                    .environment(\.layoutDirection, .leftToRight)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, model.compact ? 12 : 18)
            .frame(minWidth: 200, maxWidth: model.expanded ? 360 : 280)
            .background(
                RoundedRectangle(cornerRadius: 24, style: .continuous)
                    .fill(colors.background.opacity(0.92))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 24, style: .continuous)
                    .strokeBorder(stateColor.opacity(r.hasSignal ? 0.6 : 0.25), lineWidth: 1.5)
            )
            .padding(.horizontal, 48)
        }
        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(model.description)
        .accessibilityAddTraits(.updatesFrequently)
        .accessibilityIdentifier("display.field")
    }
}

struct TraceCanvas: View {
    let model: DisplayModel

    @Environment(\.tunerColors) private var colors

    private var stateColor: Color {
        colors.of(model.reading.state)
    }

    var body: some View {
        VStack(spacing: 8) {
            HStack(alignment: .bottom) {
                NoteReadoutView(
                    reading: model.reading,
                    naming: model.naming,
                    color: stateColor,
                    size: model.expanded ? 72 : (model.compact ? 44 : 64)
                )
                Spacer()
                VStack(alignment: .trailing, spacing: 2) {
                    Text(TunerDisplayMath.centsText(reading: model.reading, fine: model.toleranceCents == 1))
                        .font(.system(size: model.expanded ? 28 : 26, weight: .semibold, design: .monospaced))
                        .foregroundStyle(stateColor)
                    if let hz = model.reading.hz {
                        Text(TunerDisplayMath.hzText(hz))
                            .font(.system(size: model.expanded ? 14 : 13, design: .monospaced))
                            .foregroundStyle(colors.muted)
                    }
                }
            }
            .frame(maxWidth: model.expanded ? .infinity : 420)
            .environment(\.layoutDirection, .leftToRight)

            TraceCurveCanvas(
                reading: model.reading,
                history: model.history ?? [],
                toleranceCents: model.toleranceCents,
                cardFill: model.expanded ? colors.surface2.opacity(0.42) : colors.surface
            )
            .frame(maxWidth: model.expanded ? .infinity : 420)
            .frame(minHeight: model.compact ? 130 : 180, maxHeight: model.expanded ? .infinity : (model.compact ? 150 : 260))
            .padding(.vertical, 6)

            HintSlotView(text: model.hint, color: stateColor)
        }
        .padding(.horizontal, model.expanded ? 8 : 16)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(model.description)
        .accessibilityAddTraits(.updatesFrequently)
        .accessibilityIdentifier("display.trace")
    }
}

struct StabilityTraceCanvas: View {
    let reading: TunerReading
    let history: [Float]
    let toleranceCents: Int

    @Environment(\.tunerColors) private var colors

    private var stateColor: Color {
        colors.of(reading.state)
    }

    var body: some View {
        VStack(spacing: 8) {
            HStack(spacing: 8) {
                Text(TunerStrings.localized("style_trace"))
                    .font(.system(size: 11, weight: .bold))
                    .tracking(0.6)
                    .textCase(.uppercase)
                    .foregroundStyle(colors.muted)
                Spacer(minLength: 8)
                if reading.hasSignal {
                    Text(TunerDisplayMath.centsText(reading: reading, fine: toleranceCents == 1))
                        .font(.system(size: 13, weight: .semibold, design: .monospaced))
                        .foregroundStyle(stateColor)
                        .environment(\.layoutDirection, .leftToRight)
                }
                Text(TunerStrings.formatted("precision_value", Int64(toleranceCents)))
                    .font(.system(size: 11, weight: .semibold, design: .monospaced))
                    .foregroundStyle(colors.tuned)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(Capsule(style: .continuous).fill(colors.tuned.opacity(0.14)))
            }

            TraceCurveCanvas(
                reading: reading,
                history: history,
                toleranceCents: toleranceCents,
                cardFill: colors.surface2.opacity(0.45)
            )
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(TunerStrings.localized("style_trace"))
        .accessibilityAddTraits(.updatesFrequently)
    }
}

private struct TraceCurveCanvas: View {
    let reading: TunerReading
    let history: [Float]
    let toleranceCents: Int
    let cardFill: Color

    @Environment(\.tunerColors) private var colors

    private var stateColor: Color {
        colors.of(reading.state)
    }

    var body: some View {
        ZStack {
            TraceGridBackground(toleranceCents: toleranceCents, cardFill: cardFill, colors: colors)
                .equatable()

            Canvas { context, size in
                let left: CGFloat = 34
                let right = size.width - 10
                let half = max(12, size.height / 2 - 12)
                func yOf(_ cents: Float) -> CGFloat {
                    let clamped = min(max(cents, -50), 50)
                    return size.height / 2 - CGFloat(clamped) / 50 * half
                }

                let tol = Float(toleranceCents)
                let zeroY = yOf(0)
                let n = history.count
                if n > 1 {
                    let historyMax = CGFloat(max(1, TunerDisplayMath.historySize - 1))
                    let step = (right - left) / historyMax
                    var prev: CGPoint?
                    for i in 0..<n {
                        let v = history[i]
                        if v.isNaN {
                            prev = nil
                            continue
                        }
                        let p = CGPoint(x: right - CGFloat(n - 1 - i) * step, y: yOf(v))
                        if let prev {
                            let segColor: Color = abs(v) <= tol ? colors.tuned : (v < 0 ? colors.flat : colors.sharp)
                            var fillQuad = Path()
                            fillQuad.move(to: CGPoint(x: prev.x, y: zeroY))
                            fillQuad.addLine(to: prev)
                            fillQuad.addLine(to: p)
                            fillQuad.addLine(to: CGPoint(x: p.x, y: zeroY))
                            fillQuad.closeSubpath()
                            context.fill(fillQuad, with: .color(segColor.opacity(0.14)))

                            var seg = Path()
                            seg.move(to: prev)
                            seg.addLine(to: p)
                            context.stroke(seg, with: .color(segColor), style: StrokeStyle(lineWidth: 2.4, lineCap: .round))
                        }
                        prev = p
                    }
                    if let last = history.last, reading.hasSignal, !last.isNaN {
                        let dot = CGRect(x: right - 5, y: yOf(last) - 5, width: 10, height: 10)
                        context.fill(Path(ellipseIn: dot), with: .color(stateColor))
                    }
                }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .environment(\.layoutDirection, .leftToRight)
    }
}

struct ListeningDotView: View {
    let levelDb: Float
    let hasSignal: Bool

    @Environment(\.tunerColors) private var colors
    @Environment(\.accessibilityReduceMotion) private var accessibilityReduceMotion
    @Environment(\.plainReduceMotion) private var plainReduceMotion

    private var reduceMotion: Bool {
        accessibilityReduceMotion || plainReduceMotion
    }

    var body: some View {
        let level = CGFloat(TunerDisplayMath.listeningDotLevel(levelDb: levelDb))
        let scale = reduceMotion ? 0.85 : (0.55 + 0.45 * level)
        let label = TunerStrings.localized(hasSignal ? "hearing_sound" : "listening")
        ZStack {
            Circle()
                .fill(colors.tuned.opacity(0.2))
            Circle()
                .fill(colors.tuned.opacity(reduceMotion ? 1.0 : (0.5 + 0.5 * Double(level))))
                .scaleEffect(scale)
                .animation(reduceMotion ? nil : .easeOut(duration: 0.09), value: scale)
        }
        .frame(width: 10, height: 10)
        .accessibilityLabel(label)
    }
}

struct ListeningStatusPillView: View {
    let levelDb: Float
    let hasSignal: Bool

    @Environment(\.tunerColors) private var colors

    var body: some View {
        let label = TunerStrings.localized(hasSignal ? "hearing_sound" : "listening")
        HStack(spacing: 6) {
            ListeningDotView(levelDb: levelDb, hasSignal: hasSignal)
            Text(TunerStrings.localized("listening"))
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(colors.onSurface)
                .lineLimit(1)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 5)
        .background(
            Capsule(style: .continuous)
                .fill(colors.surface)
                .overlay(
                    Capsule(style: .continuous)
                        .strokeBorder(colors.isDark ? .clear : colors.track.opacity(0.4), lineWidth: 1)
                )
        )
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(label)
    }
}

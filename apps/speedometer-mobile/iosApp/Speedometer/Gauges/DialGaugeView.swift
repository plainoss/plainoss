import SwiftUI
import SpeedometerCore

struct DialGaugeView: View {
    let state: SpeedState
    let onTapUnit: () -> Void
    let onLongPressSpeed: () -> Void

    @Environment(\.speedPalette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var speedText: String {
        state.displaySpeed.map(String.init) ?? SpeedFormatting.blank
    }

    private var accentColor: Color {
        if state.alert.over && !state.dimmed { return palette.red }
        if state.dimmed { return palette.dim }
        return palette.amber
    }

    private var spokenText: String {
        state.displaySpeed.map { SpeedFormatting.spokenSpeed($0, unit: state.settings.unit) }
            ?? L10n.string("speak_no_speed", default: "No GPS speed")
    }

    var body: some View {
        let scale = GaugeScale.forSpeeds(
            unit: state.settings.unit,
            recentMaxMps: max(state.recent.peakMps, state.tripStats.maxMps),
            limitMps: state.settings.limitMps
        )
        let fraction = state.displaySpeedMps.map { scale.fraction($0) } ?? 0.0
        let limitFraction = state.settings.limitMps.map { scale.fraction($0) }
        let accent = accentColor

        GeometryReader { geo in
            let diameter = min(geo.size.width * 0.88, geo.size.height * 0.84)
            let center = CGPoint(x: geo.size.width / 2, y: geo.size.height / 2)
            let radius = diameter / 2

            ZStack {
                Canvas { context, size in
                    let c = CGPoint(x: size.width / 2, y: size.height / 2)
                    let startAngle = Angle.degrees(135)
                    let sweep = 270.0
                    let arcR = radius * 0.86

                    // Base track arc
                    var trackPath = Path()
                    trackPath.addArc(center: c, radius: arcR, startAngle: startAngle, endAngle: .degrees(135 + sweep), clockwise: false)
                    context.stroke(trackPath, with: .color(palette.track), style: StrokeStyle(lineWidth: 10, lineCap: .round))

                    // Active arc
                    if fraction > 0.001 {
                        var activePath = Path()
                        activePath.addArc(center: c, radius: arcR, startAngle: startAngle, endAngle: .degrees(135 + sweep * fraction), clockwise: false)
                        context.stroke(activePath, with: .color(accent), style: StrokeStyle(lineWidth: 10, lineCap: .round))
                    }

                    // Limit zone marker
                    if let lim = limitFraction {
                        var limPath = Path()
                        let aStart = Angle.degrees(135 + sweep * lim)
                        limPath.addArc(center: c, radius: arcR, startAngle: aStart, endAngle: .degrees(135 + sweep), clockwise: false)
                        context.stroke(limPath, with: .color(palette.red.opacity(0.45)), style: StrokeStyle(lineWidth: 4, lineCap: .butt))

                        let rad = (135 + sweep * lim) * .pi / 180.0
                        let p1 = CGPoint(x: c.x + cos(rad) * (arcR - 14), y: c.y + sin(rad) * (arcR - 14))
                        let p2 = CGPoint(x: c.x + cos(rad) * (arcR + 12), y: c.y + sin(rad) * (arcR + 12))
                        var tick = Path()
                        tick.move(to: p1); tick.addLine(to: p2)
                        context.stroke(tick, with: .color(palette.red), style: StrokeStyle(lineWidth: 3, lineCap: .round))
                    }

                    // Ticks & labels (batched paths, zero tick-array allocation)
                    var majorPath = Path()
                    var minorPath = Path()
                    let fullScaleD = Double(scale.fullScale)
                    let outer = arcR - 12
                    let majorInner = arcR - 26
                    let minorInner = arcR - 19
                    let labelR = arcR - max(42, radius * 0.165)
                    let labelFont = Font.system(size: max(11, radius * 0.085), weight: .semibold).monospacedDigit()

                    for value in stride(from: 0, through: scale.fullScale, by: scale.minorStep) {
                        let f = Double(value) / fullScaleD
                        let rad = (135 + sweep * f) * .pi / 180.0
                        let cosR = cos(rad)
                        let sinR = sin(rad)
                        let isMajor = value % scale.majorStep == 0
                        let inner = isMajor ? majorInner : minorInner
                        let p1 = CGPoint(x: c.x + cosR * inner, y: c.y + sinR * inner)
                        let p2 = CGPoint(x: c.x + cosR * outer, y: c.y + sinR * outer)
                        if isMajor {
                            majorPath.move(to: p1)
                            majorPath.addLine(to: p2)
                        } else {
                            minorPath.move(to: p1)
                            minorPath.addLine(to: p2)
                        }
                        if value % scale.labelStep == 0 {
                            let lp = CGPoint(x: c.x + cosR * labelR, y: c.y + sinR * labelR)
                            let text = Text("\(value)")
                                .font(labelFont)
                                .foregroundStyle(palette.muted)
                            context.draw(text, at: lp, anchor: .center)
                        }
                    }
                    context.stroke(minorPath, with: .color(palette.muted.opacity(0.45)), lineWidth: 1.2)
                    context.stroke(majorPath, with: .color(palette.ink.opacity(0.85)), lineWidth: 2.5)

                    // Needle
                    let needleRad = (135 + sweep * fraction) * .pi / 180.0
                    let tip = CGPoint(x: c.x + cos(needleRad) * (arcR - 10), y: c.y + sin(needleRad) * (arcR - 10))
                    let tail = CGPoint(x: c.x - cos(needleRad) * (radius * 0.14), y: c.y - sin(needleRad) * (radius * 0.14))
                    var needle = Path()
                    needle.move(to: tail)
                    needle.addLine(to: tip)
                    context.stroke(needle, with: .color(accent), style: StrokeStyle(lineWidth: 4, lineCap: .round))
                }

                // Center digital readout
                VStack(spacing: 4) {
                    if state.alert.over && !state.dimmed && state.overBy > 0 {
                        Text(L10n.format("over_by", default: "+%@ over", "\(state.overBy)").uppercased())
                            .font(.system(.caption2, design: .rounded, weight: .bold).monospacedDigit())
                            .foregroundStyle(palette.onRed)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 3)
                            .background(palette.red, in: Capsule())
                            .accessibilityIdentifier("gauge_over_banner")
                    }
                    Text(speedText)
                        .font(.system(size: max(42, radius * 0.42), weight: .medium).monospacedDigit())
                        .lineLimit(1)
                        .minimumScaleFactor(0.5)
                        .foregroundStyle(state.alert.over && !state.dimmed ? palette.red : (state.dimmed ? palette.dim : palette.ink))
                        .accessibilityLabel(spokenText)
                        .accessibilityHint(L10n.string("gauge_set_alert", default: "Set speed alert"))
                        .accessibilityAction(named: L10n.string("gauge_set_alert", default: "Set speed alert"), onLongPressSpeed)
                        .accessibilityIdentifier("gauge_digits")
                    Button(action: onTapUnit) {
                        Text(SpeedFormatting.unitSymbol(state.settings.unit).uppercased())
                            .font(.system(.subheadline, weight: .semibold))
                            .tracking(1.0)
                            .foregroundStyle(state.dimmed ? palette.dim : palette.amber)
                            .frame(minWidth: 44, minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(SpeedFormatting.unitSymbol(state.settings.unit))
                    .accessibilityHint(L10n.format("unit_chip_description", default: "Unit %@. Change unit.", SpeedFormatting.unitSymbol(state.settings.unit)))
                    .accessibilityIdentifier("live_unit_button")
                }
                .position(x: center.x, y: center.y + radius * 0.42)
                .onLongPressGesture(perform: onLongPressSpeed)
            }
        }
    }
}

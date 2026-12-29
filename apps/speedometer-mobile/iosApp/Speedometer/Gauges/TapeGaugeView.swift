import SwiftUI
import SpeedometerCore

struct TapeGaugeView: View {
    let state: SpeedState
    let onTapUnit: () -> Void
    let onLongPressSpeed: () -> Void

    @Environment(\.speedPalette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var speedVal: Double {
        guard let mps = state.displaySpeedMps else { return 0 }
        return state.settings.unit.fromMps(mps)
    }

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
        VStack(spacing: 24) {
            // Heading strip
            if let heading = state.headingDeg {
                HStack(spacing: 6) {
                    Image(systemName: "location.north.fill")
                        .font(.caption)
                        .rotationEffect(.degrees(heading))
                    Text(SpeedFormatting.heading(heading))
                        .font(.system(.subheadline, weight: .semibold).monospacedDigit())
                }
                .foregroundStyle(state.headingStale ? palette.dim : palette.ink)
                .padding(.horizontal, 14)
                .padding(.vertical, 6)
                .background(palette.surface1, in: Capsule())
            }

            Spacer(minLength: 8)

            // Main digital box
            VStack(spacing: 8) {
                if state.alert.over && !state.dimmed && state.overBy > 0 {
                    Text(L10n.format("over_by", default: "+%@ over", "\(state.overBy)").uppercased())
                        .font(.system(.caption, design: .rounded, weight: .bold).monospacedDigit())
                        .foregroundStyle(palette.onRed)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 6)
                        .background(palette.red, in: Capsule())
                        .accessibilityIdentifier("gauge_over_banner")
                }
                Text(speedText)
                    .font(.system(size: 86, weight: .medium).monospacedDigit())
                    .lineLimit(1)
                    .minimumScaleFactor(0.5)
                    .foregroundStyle(state.alert.over && !state.dimmed ? palette.red : (state.dimmed ? palette.dim : palette.ink))
                    .accessibilityLabel(spokenText)
                    .accessibilityHint(L10n.string("gauge_set_alert", default: "Set speed alert"))
                    .accessibilityAction(named: L10n.string("gauge_set_alert", default: "Set speed alert"), onLongPressSpeed)
                    .accessibilityIdentifier("gauge_digits")
                    .onLongPressGesture(perform: onLongPressSpeed)
                Button(action: onTapUnit) {
                    Text(SpeedFormatting.unitSymbol(state.settings.unit).uppercased())
                        .font(.system(.headline, weight: .semibold))
                        .tracking(1.1)
                        .foregroundStyle(state.dimmed ? palette.dim : palette.amber)
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(SpeedFormatting.unitSymbol(state.settings.unit))
                .accessibilityHint(L10n.format("unit_chip_description", default: "Unit %@. Change unit.", SpeedFormatting.unitSymbol(state.settings.unit)))
                .accessibilityIdentifier("live_unit_button")
            }

            // Scrolling horizontal speed tape
            GeometryReader { geo in
                let w = geo.size.width
                let visibleSpan = 60.0
                let pxPerUnit = w / visibleSpan
                let centerVal = speedVal
                let limitInUnit = state.settings.limitInUnit.map(Double.init)

                ZStack {
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(palette.surface1)
                        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(palette.line, lineWidth: 1))

                    Canvas { context, size in
                        let midX = size.width / 2
                        let startInt = max(0, Int(floor(centerVal - visibleSpan / 2)) - 2)
                        let endInt = Int(ceil(centerVal + visibleSpan / 2)) + 2

                        // Over-limit shading
                        if let lim = limitInUnit {
                            let limX = midX + (lim - centerVal) * pxPerUnit
                            if limX < size.width {
                                let rect = CGRect(x: max(0, limX), y: 0, width: size.width - max(0, limX), height: size.height)
                                context.fill(Path(rect), with: .color(palette.red.opacity(0.16)))
                            }
                        }

                        var majorPath = Path()
                        var minorPath = Path()
                        let labelFont = Font.system(.callout, weight: .semibold).monospacedDigit()

                        for v in startInt...endInt {
                            let x = midX + (Double(v) - centerVal) * pxPerUnit
                            guard x >= -20, x <= size.width + 20 else { continue }
                            let isMajor = v % 10 == 0
                            let isMid = v % 5 == 0
                            let tickH: CGFloat = isMajor ? 28 : (isMid ? 18 : 10)
                            let p1 = CGPoint(x: x, y: size.height - tickH)
                            let p2 = CGPoint(x: x, y: size.height)
                            if isMajor {
                                majorPath.move(to: p1)
                                majorPath.addLine(to: p2)
                                let label = Text("\(v)")
                                    .font(labelFont)
                                    .foregroundStyle(limitInUnit.map { Double(v) >= $0 } == true ? palette.red : palette.ink)
                                context.draw(label, at: CGPoint(x: x, y: 28), anchor: .center)
                            } else {
                                minorPath.move(to: p1)
                                minorPath.addLine(to: p2)
                            }
                        }
                        context.stroke(minorPath, with: .color(palette.muted.opacity(0.55)), lineWidth: 1.1)
                        context.stroke(majorPath, with: .color(palette.ink), lineWidth: 2.2)

                        // Center cursor line
                        var cursor = Path()
                        cursor.move(to: CGPoint(x: midX, y: 0))
                        cursor.addLine(to: CGPoint(x: midX, y: size.height))
                        context.stroke(cursor, with: .color(accentColor), lineWidth: 3)
                    }
                    .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
                .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: centerVal)
            }
            .frame(height: 96)
            .padding(.horizontal, 16)

            // Altitude readout
            if let alt = state.altitudeM {
                Text("\(L10n.string("stats_altitude", default: "Altitude")) \(SpeedFormatting.altitude(alt, unit: state.settings.unit.altitudeUnit))")
                    .font(.system(.subheadline, weight: .medium).monospacedDigit())
                    .foregroundStyle(palette.muted)
            }

            Spacer(minLength: 8)
        }
    }
}

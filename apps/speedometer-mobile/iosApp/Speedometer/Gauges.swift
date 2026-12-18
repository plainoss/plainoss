import PlainOssUI
import SpeedometerShared
import SwiftUI

struct GaugeContainerView: View {
    let style: SharedGaugeStyle
    let model: GaugeModel

    var body: some View {
        switch style {
        case .numeral:
            DigitsGaugeView(model: model)
        case .dial:
            DialGaugeView(model: model)
        case .tape:
            TapeGaugeView(model: model)
        case .ambient:
            AmbientGaugeView(model: model)
        }
    }
}

extension SharedGaugeStyle {
    var usesLimitBar: Bool {
        self == .numeral
    }
}

struct BlankSpeedView: View {
    let acquiring: Bool
    let dashColor: Color
    let dashHeight: CGFloat
    let ringDiameter: CGFloat

    @Environment(\.speedColors) private var colors
    @Environment(\.plainReduceMotion) private var reduceMotion
    @State private var pulse = false

    var body: some View {
        ZStack {
            if acquiring {
                Circle()
                    .stroke(colors.amber.opacity(reduceMotion ? 0.25 : (pulse ? 0.32 : 0.08)), lineWidth: 2)
                    .frame(width: ringDiameter, height: ringDiameter)
                    .scaleEffect(reduceMotion ? 1.0 : (pulse ? 1.06 : 0.92))
                    .onAppear {
                        guard !reduceMotion else { return }
                        withAnimation(.easeInOut(duration: 1.8).repeatForever(autoreverses: true)) {
                            pulse = true
                        }
                    }
            }
            Capsule()
                .fill(dashColor)
                .frame(width: ringDiameter * 0.42, height: dashHeight)
        }
    }
}

struct DigitsGaugeView: View {
    let model: GaugeModel

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.plainReduceMotion) private var reduceMotion

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let blank = model.speed == nil
        let speedInt = model.speed?.intValue
        let text = speedInt.map { formatter.int($0) } ?? SpeedFormat.companion.BLANK
        let spoken = speedInt.map { formatter.spokenSpeed($0, unit: model.unit) } ?? SpeedStrings.localized("speak_no_speed")
        let digitColor: Color = blank || model.dimmed ? colors.dim : (model.over ? colors.red : colors.ink)
        let unitColor: Color = blank || model.dimmed ? colors.dim : colors.muted

        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height
            let compact = w < 180 || h < 200
            let digitSize = compact ? max(22, min(h * 0.44, w * 0.46)) : max(56, min(h * 0.48, w * 0.42))
            let unitSize = compact ? max(9, min(digitSize * 0.24, 13)) : max(14, min(digitSize * 0.16, 24))
            VStack(spacing: compact ? 2 : 4) {
                Spacer(minLength: 2)
                ZStack {
                    if blank {
                        BlankSpeedView(
                            acquiring: model.acquiring,
                            dashColor: colors.dim,
                            dashHeight: max(3, digitSize * 0.06),
                            ringDiameter: min(w, h) * 0.48
                        )
                    } else {
                        Text(text)
                            .font(SpeedTypography.numeral(size: digitSize, weight: .bold))
                            .foregroundStyle(digitColor)
                            .minimumScaleFactor(0.45)
                            .lineLimit(1)
                            .contentTransition(reduceMotion ? .identity : .numericText())
                            .animation(reduceMotion ? nil : .easeOut(duration: 0.18), value: text)
                    }
                }
                .accessibilityLabel(spoken)

                HStack(spacing: 8) {
                    Text(formatter.speedSymbol(model.unit))
                        .font(SpeedTypography.label(size: unitSize, weight: .semibold))
                        .tracking(compact ? 0.3 : 0.6)
                        .foregroundStyle(unitColor)
                    if model.over && !model.dimmed && !compact {
                        OverBadge(overBy: Int(model.overBy), formatter: formatter)
                    }
                }
                Spacer(minLength: 2)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

struct DialGaugeView: View {
    let model: GaugeModel

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.plainReduceMotion) private var reduceMotion

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let blank = model.speed == nil
        let speedInt = model.speed?.intValue
        let text = speedInt.map { formatter.int($0) } ?? SpeedFormat.companion.BLANK
        let spoken = speedInt.map { formatter.spokenSpeed($0, unit: model.unit) } ?? SpeedStrings.localized("speak_no_speed")
        let digitColor: Color = blank || model.dimmed ? colors.dim : (model.over ? colors.red : colors.ink)
        let unitColor: Color = blank || model.dimmed ? colors.dim : colors.muted
        let fraction = model.speedMps.map { model.scale.fraction(mps: $0.doubleValue) } ?? 0.0
        let limitFraction = model.limitMps.map { model.scale.fraction(mps: $0.doubleValue) }

        GeometryReader { geo in
            let side = min(geo.size.width, geo.size.height)
            let radius = side * 0.43
            let center = CGPoint(x: geo.size.width / 2, y: geo.size.height * 0.52)

            ZStack {
                Canvas { ctx, _ in
                    let startDeg = Double(GaugeMath.shared.DIAL_START_DEG)
                    let sweepDeg = Double(GaugeMath.shared.DIAL_SWEEP_DEG)

                    func angleFor(_ f: Double) -> Angle {
                        .degrees(startDeg + sweepDeg * f)
                    }

                    // Background track arc
                    var track = Path()
                    track.addArc(
                        center: center,
                        radius: radius,
                        startAngle: .degrees(startDeg),
                        endAngle: .degrees(startDeg + sweepDeg),
                        clockwise: false
                    )
                    ctx.stroke(track, with: .color(colors.surface3), style: StrokeStyle(lineWidth: max(8, side * 0.032), lineCap: .round))

                    // Over-limit danger arc
                    if let lf = limitFraction {
                        var danger = Path()
                        let a0 = angleFor(lf)
                        let a1 = angleFor(1.0)
                        danger.addArc(
                            center: center,
                            radius: radius,
                            startAngle: a0,
                            endAngle: a1,
                            clockwise: false
                        )
                        ctx.stroke(danger, with: .color(colors.red.opacity(0.28)), style: StrokeStyle(lineWidth: max(8, side * 0.032), lineCap: .round))
                    }

                    // Active speed arc
                    if !blank && !model.dimmed && fraction > 0.002 {
                        var active = Path()
                        let a0 = angleFor(0)
                        let a1 = angleFor(fraction)
                        active.addArc(
                            center: center,
                            radius: radius,
                            startAngle: a0,
                            endAngle: a1,
                            clockwise: false
                        )
                        ctx.stroke(
                            active,
                            with: .color(model.over ? colors.red : colors.amber),
                            style: StrokeStyle(lineWidth: max(8, side * 0.032), lineCap: .round)
                        )
                    }

                    // Ticks & scale numbers
                    for tick in model.scale.ticks {
                        let f = Double(tick.value) / Double(max(1, Int(model.scale.fullScale)))
                        let rad = CGFloat(angleFor(f).radians)
                        let outer = radius - side * 0.045
                        let len: CGFloat = tick.major ? side * 0.045 : side * 0.025
                        let inner = outer - len
                        let p0 = CGPoint(x: center.x + cos(rad) * inner, y: center.y + sin(rad) * inner)
                        let p1 = CGPoint(x: center.x + cos(rad) * outer, y: center.y + sin(rad) * outer)
                        var p = Path()
                        p.move(to: p0)
                        p.addLine(to: p1)
                        ctx.stroke(p, with: .color(tick.major ? colors.muted : colors.dim), lineWidth: tick.major ? 2 : 1)

                        if tick.labelled && side >= 180 {
                            let labelR = inner - side * 0.055
                            let pt = CGPoint(x: center.x + cos(rad) * labelR, y: center.y + sin(rad) * labelR)
                            let resolved = ctx.resolve(
                                Text(formatter.int(Int(tick.value)))
                                    .font(SpeedTypography.numeral(size: max(10, side * 0.04), weight: .medium))
                                    .foregroundStyle(colors.muted)
                            )
                            ctx.draw(resolved, at: pt, anchor: .center)
                        }
                    }

                    // Limit notch
                    if let lf = limitFraction {
                        let rad = CGFloat(angleFor(lf).radians)
                        let p0 = CGPoint(x: center.x + cos(rad) * (radius - side * 0.055), y: center.y + sin(rad) * (radius - side * 0.055))
                        let p1 = CGPoint(x: center.x + cos(rad) * (radius + side * 0.022), y: center.y + sin(rad) * (radius + side * 0.022))
                        var notch = Path()
                        notch.move(to: p0)
                        notch.addLine(to: p1)
                        ctx.stroke(notch, with: .color(colors.red), style: StrokeStyle(lineWidth: 3, lineCap: .round))
                    }

                    // Needle
                    let needleDeg = startDeg + sweepDeg * fraction
                    let needleRad = CGFloat(Angle.degrees(needleDeg).radians)
                    let tip = CGPoint(x: center.x + cos(needleRad) * (radius - side * 0.03), y: center.y + sin(needleRad) * (radius - side * 0.03))
                    let tail = CGPoint(x: center.x + cos(needleRad) * (radius * 0.42), y: center.y + sin(needleRad) * (radius * 0.42))
                    var needle = Path()
                    needle.move(to: tail)
                    needle.addLine(to: tip)
                    ctx.stroke(
                        needle,
                        with: .color(model.dimmed || blank ? colors.dim : (model.over ? colors.red : colors.ink)),
                        style: StrokeStyle(lineWidth: max(3, side * 0.012), lineCap: .round)
                    )
                }
                .animation(reduceMotion ? nil : .easeOut(duration: 0.22), value: fraction)

                // Center digital readout
                VStack(spacing: 2) {
                    if blank {
                        BlankSpeedView(
                            acquiring: model.acquiring,
                            dashColor: colors.dim,
                            dashHeight: 5,
                            ringDiameter: side * 0.34
                        )
                    } else {
                        Text(text)
                            .font(SpeedTypography.numeral(size: max(22, side * 0.22), weight: .bold))
                            .foregroundStyle(digitColor)
                            .contentTransition(reduceMotion ? .identity : .numericText())
                    }
                    HStack(spacing: 6) {
                        Text(formatter.speedSymbol(model.unit))
                            .font(SpeedTypography.label(size: max(8, side * 0.045), weight: .semibold))
                            .foregroundStyle(unitColor)
                        if model.over && !model.dimmed && side >= 160 {
                            OverBadge(overBy: Int(model.overBy), formatter: formatter)
                        }
                    }
                    if side >= 180, let limit = model.limit?.intValue {
                        Text(SpeedStrings.formatted("limit_label", formatter.int(limit)))
                            .font(SpeedTypography.label(size: max(11, side * 0.036), weight: .semibold))
                            .foregroundStyle(model.over ? colors.red : colors.muted)
                            .padding(.top, 2)
                    }
                }
                .position(x: center.x, y: center.y + side * 0.03)
                .accessibilityElement(children: .combine)
                .accessibilityLabel(spoken)
            }
        }
    }
}

struct TapeGaugeView: View {
    let model: GaugeModel

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.plainReduceMotion) private var reduceMotion

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let blank = model.speed == nil
        let speedInt = model.speed?.intValue
        let text = speedInt.map { formatter.int($0) } ?? SpeedFormat.companion.BLANK
        let spoken = speedInt.map { formatter.spokenSpeed($0, unit: model.unit) } ?? SpeedStrings.localized("speak_no_speed")
        let centerValue = model.speedMps.map { max(0.0, model.unit.fromMps(mps: $0.doubleValue)) } ?? 0.0
        let limitValue = model.limitMps.map { model.unit.fromMps(mps: $0.doubleValue) }

        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height
            let compact = w < 180 || h < 200
            let halfSpan = max(20.0, Double(model.scale.fullScale) * 0.25)
            let step = max(1, Int(model.scale.minorStep))
            let ticks = GaugeMath.shared.tapeTicks(center: centerValue, halfSpan: halfSpan, step: Int32(step), floor: 0)

            VStack(spacing: compact ? 0 : 10) {
                if !compact {
                    // Compass heading bar
                    HStack(spacing: 6) {
                        if let heading = model.headingDeg?.doubleValue {
                            Text(formatter.heading(heading))
                                .font(SpeedTypography.label(size: 13, weight: .semibold))
                                .foregroundStyle(model.headingStale ? colors.muted : colors.ink)
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                        } else {
                            Text("—")
                                .font(SpeedTypography.label(size: 13, weight: .semibold))
                                .foregroundStyle(colors.dim)
                        }
                        Spacer(minLength: 4)
                        if let alt = model.altitudeM?.doubleValue {
                            let converted = Int(Units.shared.altitude(meters: alt, unit: model.unit.altitudeUnit))
                            Text(SpeedStrings.formatted("tape_altitude", formatter.withUnit(number: formatter.int(converted), symbol: formatter.lengthSymbol(model.unit.altitudeUnit))))
                                .font(SpeedTypography.label(size: 13, weight: .medium))
                                .foregroundStyle(colors.muted)
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(colors.surface1, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }

                // Speed tape + central readout
                ZStack {
                    Canvas { ctx, size in
                        let pxPerUnit = (size.height * 0.86) / (halfSpan * 2)
                        let midY = size.height / 2

                        if let lim = limitValue {
                            let limY = midY - CGFloat(lim - centerValue) * pxPerUnit
                            if limY > 0 && limY < size.height {
                                var redRect = Path()
                                redRect.addRect(CGRect(x: size.width * 0.22, y: 0, width: size.width * 0.56, height: limY))
                                ctx.fill(redRect, with: .color(colors.red.opacity(0.14)))

                                var dash = Path()
                                dash.move(to: CGPoint(x: size.width * 0.16, y: limY))
                                dash.addLine(to: CGPoint(x: size.width * 0.84, y: limY))
                                ctx.stroke(dash, with: .color(colors.red), style: StrokeStyle(lineWidth: 2, dash: [5, 4]))
                            }
                        }

                        // Trend vector
                        if !compact, let spdMps = model.speedMps?.doubleValue, let accel = model.accelMps2?.doubleValue, abs(accel) > 0.12 {
                            let pred = GaugeMath.shared.predicted(speed: spdMps, accelPerSecond: accel)
                            let predUnit = model.unit.fromMps(mps: pred)
                            let tipY = max(12, min(size.height - 12, midY - CGFloat(predUnit - centerValue) * pxPerUnit))
                            var trend = Path()
                            trend.move(to: CGPoint(x: size.width * 0.2, y: midY))
                            trend.addLine(to: CGPoint(x: size.width * 0.2, y: tipY))
                            ctx.stroke(trend, with: .color(colors.amber), style: StrokeStyle(lineWidth: 3.5, lineCap: .round))
                        }

                        for t in ticks {
                            let v = Double(t.intValue)
                            let y = midY - CGFloat(v - centerValue) * pxPerUnit
                            guard y >= 8 && y <= size.height - 8 else { continue }
                            let major = t.intValue % Int(model.scale.majorStep) == 0
                            let tickW: CGFloat = compact ? (major ? 14 : 7) : (major ? 28 : 14)
                            var line = Path()
                            line.move(to: CGPoint(x: size.width * (compact ? 0.14 : 0.26), y: y))
                            line.addLine(to: CGPoint(x: size.width * (compact ? 0.14 : 0.26) + tickW, y: y))
                            ctx.stroke(line, with: .color(major ? colors.ink.opacity(0.75) : colors.dim), lineWidth: major ? (compact ? 1.5 : 2) : 1)

                            let closeToLimit = limitValue.map { abs(v - $0) < Double(model.scale.labelStep) * 0.25 } ?? false
                            if !compact && t.intValue % Int(model.scale.labelStep) == 0 && !closeToLimit {
                                let label = ctx.resolve(
                                    Text(formatter.int(Int(t.intValue)))
                                        .font(SpeedTypography.numeral(size: 14, weight: .medium))
                                        .foregroundStyle(colors.muted)
                                )
                                ctx.draw(label, at: CGPoint(x: size.width * 0.74, y: y), anchor: .trailing)
                            }
                        }
                    }
                    .animation(reduceMotion ? nil : .easeOut(duration: 0.18), value: centerValue)

                    // Central window pill
                    if compact {
                        VStack(spacing: 1) {
                            if blank {
                                BlankSpeedView(acquiring: model.acquiring, dashColor: colors.dim, dashHeight: 3, ringDiameter: 28)
                            } else {
                                Text(text)
                                    .font(SpeedTypography.numeral(size: max(18, min(28, h * 0.26)), weight: .bold))
                                    .foregroundStyle(model.dimmed ? colors.dim : (model.over ? colors.red : colors.ink))
                                    .minimumScaleFactor(0.7)
                                    .lineLimit(1)
                            }
                            Text(formatter.speedSymbol(model.unit))
                                .font(SpeedTypography.label(size: 8.5, weight: .semibold))
                                .foregroundStyle(colors.muted)
                                .lineLimit(1)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(colors.surface2, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .strokeBorder(model.over && !model.dimmed ? colors.red : colors.amber.opacity(0.65), lineWidth: 1.2)
                        )
                    } else {
                        HStack(spacing: 8) {
                            if blank {
                                BlankSpeedView(acquiring: model.acquiring, dashColor: colors.dim, dashHeight: 4, ringDiameter: 44)
                            } else {
                                Text(text)
                                    .font(SpeedTypography.numeral(size: min(56, max(32, h * 0.16)), weight: .bold))
                                    .foregroundStyle(model.dimmed ? colors.dim : (model.over ? colors.red : colors.ink))
                                    .contentTransition(reduceMotion ? .identity : .numericText())
                            }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(formatter.speedSymbol(model.unit))
                                    .font(SpeedTypography.label(size: 13, weight: .semibold))
                                    .foregroundStyle(colors.muted)
                                    .lineLimit(1)
                                if let lim = model.limit?.intValue {
                                    Text("\(SpeedStrings.localized("tape_limit")) \(formatter.int(lim))")
                                        .font(SpeedTypography.label(size: 11, weight: .medium))
                                        .foregroundStyle(model.over ? colors.red : colors.muted)
                                        .lineLimit(1)
                                }
                            }
                        }
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .background(colors.surface2, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: 18, style: .continuous)
                                .strokeBorder(model.over && !model.dimmed ? colors.red : colors.amber.opacity(0.65), lineWidth: 1.5)
                        )
                        .accessibilityElement(children: .combine)
                        .accessibilityLabel(spoken)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(colors.surface1.opacity(0.5), in: RoundedRectangle(cornerRadius: compact ? 14 : 24, style: .continuous))
                .frame(width: min(w, 420))
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

struct AmbientGaugeView: View {
    let model: GaugeModel

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.plainReduceMotion) private var reduceMotion

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let blank = model.speed == nil
        let speedInt = model.speed?.intValue
        let text = speedInt.map { formatter.int($0) } ?? SpeedFormat.companion.BLANK
        let spoken = speedInt.map { formatter.spokenSpeed($0, unit: model.unit) } ?? SpeedStrings.localized("speak_no_speed")
        let haloColor: Color = {
            if blank || model.dimmed { return colors.surface3 }
            if model.over { return colors.red }
            return colors.amber
        }()

        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height
            let side = min(w, h)
            let compact = w < 180 || h < 200
            let digitSize = compact ? max(22, min(h * 0.44, w * 0.48)) : max(68, side * 0.36)
            let unitSize = compact ? max(9, min(digitSize * 0.24, 13)) : 16
            ZStack {
                RadialGradient(
                    colors: [haloColor.opacity(blank ? 0.14 : (model.over ? 0.34 : 0.24)), haloColor.opacity(0.0)],
                    center: .center,
                    startRadius: side * 0.08,
                    endRadius: side * 0.52
                )
                .animation(reduceMotion ? nil : .easeInOut(duration: 0.45), value: model.over)

                VStack(spacing: compact ? 2 : 8) {
                    if blank {
                        BlankSpeedView(acquiring: model.acquiring, dashColor: colors.dim, dashHeight: compact ? 3 : 6, ringDiameter: side * 0.42)
                    } else {
                        Text(text)
                            .font(SpeedTypography.numeral(size: digitSize, weight: .bold))
                            .foregroundStyle(model.dimmed ? colors.dim : (model.over ? colors.red : colors.ink))
                            .minimumScaleFactor(0.6)
                            .lineLimit(1)
                            .contentTransition(reduceMotion ? .identity : .numericText())
                    }
                    Text(formatter.speedSymbol(model.unit))
                        .font(SpeedTypography.label(size: unitSize, weight: .semibold))
                        .tracking(compact ? 0.3 : 0.6)
                        .foregroundStyle(blank || model.dimmed ? colors.dim : colors.ink.opacity(0.85))

                    if !compact, let limit = model.limit?.intValue, let speed = speedInt {
                        let diff = speed - limit
                        let deltaText: String = {
                            if diff == 0 { return SpeedStrings.localized("ambient_at_limit") }
                            if diff > 0 { return SpeedStrings.pluralFormatted("ambient_over_limit", formatted: formatter.int(diff), count: diff) }
                            return SpeedStrings.pluralFormatted("ambient_under_limit", formatted: formatter.int(-diff), count: -diff)
                        }()
                        Text(deltaText)
                            .font(SpeedTypography.label(size: 15, weight: .semibold))
                            .foregroundStyle(diff > 0 ? colors.red : colors.ink.opacity(0.88))
                            .padding(.top, 4)
                    }
                }
                .accessibilityElement(children: .combine)
                .accessibilityLabel(spoken)
            }
        }
    }
}

struct SpeedBarView: View {
    let model: GaugeModel
    var barHeight: CGFloat = 6

    @Environment(\.speedColors) private var colors
    @Environment(\.layoutDirection) private var layoutDirection

    var body: some View {
        let limit = model.limit?.intValue
        let blank = model.speed == nil || model.dimmed
        let value = model.speedMps.map { model.unit.fromMps(mps: $0.doubleValue) }
        let markFraction = Double(GaugeMath.shared.LIMIT_MARK_FRACTION)
        let range = limit != nil ? Double(limit!) / markFraction : Double(max(1, Int(model.scale.fullScale)))
        let fillFrac: CGFloat = {
            guard !blank, let v = value else { return 0 }
            let target = limit.map { min(v, Double($0)) } ?? v
            return CGFloat(min(1.0, max(0.0, target / range)))
        }()
        let overFrac: CGFloat = {
            guard !blank, let v = value, let lim = limit, v > Double(lim) else { return 0 }
            return CGFloat(max(0.0, (min(v, range) - Double(lim)) / range))
        }()

        GeometryReader { geo in
            let w = geo.size.width
            let rtl = layoutDirection == .rightToLeft
            ZStack(alignment: rtl ? .trailing : .leading) {
                Capsule()
                    .fill(colors.surface3)
                    .frame(height: barHeight)

                HStack(spacing: 0) {
                    if fillFrac > 0 {
                        Rectangle()
                            .fill(colors.amber)
                            .frame(width: w * fillFrac, height: barHeight)
                    }
                    if overFrac > 0 {
                        Rectangle()
                            .fill(colors.red)
                            .frame(width: w * overFrac, height: barHeight)
                    }
                }
                .clipShape(Capsule())

                if limit != nil {
                    let x = w * CGFloat(rtl ? (1.0 - markFraction) : markFraction)
                    RoundedRectangle(cornerRadius: 1)
                        .fill(colors.ink.opacity(0.85))
                        .frame(width: 2, height: barHeight + 6)
                        .offset(x: rtl ? -(w - x) : x)
                }
            }
            .frame(height: barHeight + 6)
        }
        .frame(height: barHeight + 6)
    }
}

struct LimitBarView: View {
    let model: GaugeModel

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale)
        VStack(spacing: 6) {
            HStack {
                Text(
                    model.limit.map { SpeedStrings.formatted("limit_label", formatter.int($0.intValue)) }
                    ?? SpeedStrings.localized("limit_bar_off_description")
                )
                .font(SpeedTypography.label(size: 12, weight: .semibold))
                .foregroundStyle(model.over ? colors.red : colors.muted)
                Spacer()
                if model.over && !model.dimmed {
                    Text(SpeedStrings.formatted("over_by", formatter.int(Int(model.overBy))))
                        .font(SpeedTypography.label(size: 12, weight: .semibold))
                        .foregroundStyle(colors.red)
                }
            }
            SpeedBarView(model: model, barHeight: 5)
        }
    }
}

private struct OverBadge: View {
    let overBy: Int
    let formatter: SpeedFormatHelper
    @Environment(\.speedColors) private var colors

    var body: some View {
        Text(SpeedStrings.formatted("over_by", formatter.int(overBy)))
            .font(SpeedTypography.label(size: 12, weight: .bold))
            .foregroundStyle(colors.onRed)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(colors.red, in: Capsule())
    }
}

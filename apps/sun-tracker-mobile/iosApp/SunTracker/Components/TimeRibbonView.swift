import PlainOssUI
import SunTrackerCore
import SwiftUI
import UIKit

/// The app's single time control: a phase-colored ribbon sliding under a fixed center knob.
/// Supports horizontal drag + momentum fling + haptic snap to sunrise, solar noon, and sunset.
struct TimeRibbonView: View {
    let state: SunState
    let onScrub: (Int64) -> Void
    var contentColor: Color = .white
    var snapTargets: [Int64]? = nil

    private static let visibleHours: Double = 10.0
    private static let snapMinutes: Int64 = 5
    private static let hourMillis: Int64 = 3_600_000

    @Environment(\.plainReduceMotion) private var reduceMotion

    @State private var width: CGFloat = 320
    @State private var dragStartMillis: Int64?
    @State private var lastDragMillis: Int64?
    @State private var flingTask: Task<Void, Never>?
    @State private var localSnapTargets: [Int64] = []
    @State private var snapTargetsKey: String = ""

    private let tickHaptic = UISelectionFeedbackGenerator()
    private let confirmHaptic = UIImpactFeedbackGenerator(style: .medium)

    private var activeSnapTargets: [Int64] {
        snapTargets ?? localSnapTargets
    }

    private var millisPerPt: Double {
        Self.visibleHours * Double(Self.hourMillis) / max(Double(width), 1.0)
    }

    var body: some View {
        let time = state.timeText()
        let desc = SunStrings.formatted("ribbon_description", time, SunStrings.phase(state.phase))
        Canvas { context, size in
            drawRibbon(in: &context, size: size)
        }
        .frame(maxWidth: .infinity)
        .frame(height: 64)
        .contentShape(Rectangle())
        .environment(\.layoutDirection, .leftToRight)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { newWidth in
            width = max(newWidth, 1)
        }
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { value in
                    if dragStartMillis == nil {
                        flingTask?.cancel()
                        flingTask = nil
                        dragStartMillis = state.epochMillis
                        lastDragMillis = state.epochMillis
                        tickHaptic.prepare()
                    }
                    guard let start = dragStartMillis else { return }
                    let prev = lastDragMillis ?? start
                    let next = start - Int64((Double(value.translation.width) * millisPerPt).rounded())
                    if next != prev {
                        if crossedSnapTarget(from: prev, to: next) {
                            tickHaptic.selectionChanged()
                        }
                        lastDragMillis = next
                        onScrub(next)
                    }
                }
                .onEnded { value in
                    let velocityPtPerSec = Double(value.velocity.width)
                    let currentMillis = lastDragMillis ?? state.epochMillis
                    dragStartMillis = nil
                    lastDragMillis = nil
                    startFlingAndSnap(from: currentMillis, velocityPtPerSec: velocityPtPerSec)
                }
        )
        .onAppear { refreshSnapTargets() }
        .onChange(of: state.place.key) { _, _ in refreshSnapTargets() }
        .onChange(of: state.date) { _, _ in refreshSnapTargets() }
        .onDisappear {
            flingTask?.cancel()
            flingTask = nil
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(desc)
        .accessibilityValue(time)
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: onScrub(state.epochMillis + 10 * 60_000)
            case .decrement: onScrub(state.epochMillis - 10 * 60_000)
            @unknown default: break
            }
        }
        .accessibilityAction(named: SunStrings.localized("ribbon_back_hour")) {
            onScrub(state.epochMillis - Self.hourMillis)
        }
        .accessibilityAction(named: SunStrings.localized("ribbon_forward_hour")) {
            onScrub(state.epochMillis + Self.hourMillis)
        }
        .accessibilityAction(named: SunStrings.localized("ribbon_back_ten_minutes")) {
            onScrub(state.epochMillis - 10 * 60_000)
        }
        .accessibilityAction(named: SunStrings.localized("ribbon_forward_ten_minutes")) {
            onScrub(state.epochMillis + 10 * 60_000)
        }
    }

    private func refreshSnapTargets() {
        guard snapTargets == nil else { return }
        let key = "\(state.place.key)|\(state.date)"
        guard key != snapTargetsKey else { return }
        snapTargetsKey = key
        var targets: [Int64] = []
        for offset in [-1, 0, 1] {
            let d = SunCalendar.sunDay(
                date: state.date.addingDays(offset),
                latitude: state.latitude,
                longitude: state.longitude,
                zoneId: state.zoneId
            )
            if let sr = d.sunrise { targets.append(sr) }
            if let ss = d.sunset { targets.append(ss) }
            targets.append(d.solarNoonMillis)
        }
        localSnapTargets = targets.sorted()
    }

    private func crossedSnapTarget(from: Int64, to: Int64) -> Bool {
        activeSnapTargets.contains { t in
            (t > from && t <= to) || (t < from && t >= to)
        }
    }

    private func startFlingAndSnap(from startMillis: Int64, velocityPtPerSec: Double) {
        flingTask?.cancel()
        let mpp = millisPerPt
        let targets = activeSnapTargets
        let skipAnimation = reduceMotion
        flingTask = Task { @MainActor in
            var current = startMillis
            var velocity = velocityPtPerSec
            let dt = 1.0 / 60.0
            let decay = exp(-4.8 * dt)

            // Momentum fling
            if !skipAnimation {
                while abs(velocity) > 12.0 && !Task.isCancelled {
                    try? await Task.sleep(for: .milliseconds(16))
                    guard !Task.isCancelled else { return }
                    let deltaPt = velocity * dt
                    let next = current - Int64((deltaPt * mpp).rounded())
                    if crossedSnapTarget(from: current, to: next) {
                        tickHaptic.selectionChanged()
                    }
                    current = next
                    onScrub(current)
                    velocity *= decay
                }
            }

            guard !Task.isCancelled else { return }
            // Snap to nearest sunrise / solar noon / sunset within 5 min
            if let target = targets.min(by: { abs($0 - current) < abs($1 - current) }),
               abs(target - current) <= Self.snapMinutes * 60_000 {
                if !skipAnimation {
                    let steps = 12
                    let fromMs = current
                    for step in 1...steps {
                        try? await Task.sleep(for: .milliseconds(16))
                        guard !Task.isCancelled else { return }
                        let f = Double(step) / Double(steps)
                        let eased = 1.0 - pow(1.0 - f, 3.0)
                        let at = fromMs + Int64((Double(target - fromMs) * eased).rounded())
                        onScrub(at)
                    }
                }
                onScrub(target)
                confirmHaptic.impactOccurred()
            }
            flingTask = nil
        }
    }

    private func drawRibbon(in context: inout GraphicsContext, size: CGSize) {
        let bandTop: CGFloat = 6
        let bandHeight: CGFloat = 26
        let radius = bandHeight / 2
        let center = size.width / 2
        let mpp = Self.visibleHours * Double(Self.hourMillis) / max(Double(size.width), 1.0)
        let startMillis = state.epochMillis - Int64(Double(center) * mpp)

        func xOf(_ t: Int64) -> CGFloat {
            center + CGFloat(Double(t - state.epochMillis) / mpp)
        }

        // Phase-colored rounded band sampled every 2.5 pt
        let bandRect = CGRect(x: 0, y: bandTop, width: size.width, height: bandHeight)
        let clipShape = Path(roundedRect: bandRect, cornerRadius: radius)
        context.drawLayer { layerCtx in
            layerCtx.clip(to: clipShape)
            let step: CGFloat = 2.5
            var x: CGFloat = 0
            while x < size.width {
                let t = startMillis + Int64(Double(x) * mpp)
                let alt = SolarCalculator.position(epochMillis: t, latitude: state.latitude, longitude: state.longitude).geometricAltitude
                let phase = SunPhase.of(altitude: alt)
                layerCtx.fill(
                    Path(CGRect(x: x, y: bandTop, width: step + 0.6, height: bandHeight)),
                    with: .color(PhaseColors.of(phase))
                )
                x += step
            }
        }

        // Hour ticks and labels in local time
        let offsetMin = SunCalendar.offsetMinutes(epochMillis: startMillis, zoneId: state.zoneId)
        let localStart = startMillis + Int64(offsetMin) * 60_000
        let mod = ((localStart % Self.hourMillis) + Self.hourMillis) % Self.hourMillis
        var tick = startMillis - mod + Self.hourMillis
        let endMillis = startMillis + Int64(Double(size.width) * mpp)

        while tick < endMillis {
            let local = SunCalendar.localDateTime(epochMillis: tick, zoneId: state.zoneId)
            let x = xOf(tick)
            let major = local.hour % 3 == 0
            var tickPath = Path()
            tickPath.move(to: CGPoint(x: x, y: bandTop + bandHeight + 3))
            tickPath.addLine(to: CGPoint(x: x, y: bandTop + bandHeight + (major ? 9 : 6)))
            context.stroke(tickPath, with: .color(contentColor.opacity(major ? 0.55 : 0.25)), lineWidth: 1)

            if major {
                let textStr = local.hour == 0
                    ? SunDateFormat.weekdayDayLabel(local.date)
                    : String(format: "%02d", local.hour)
                let label = Text(textStr)
                    .font(.system(size: 11, weight: local.hour == 0 ? .semibold : .regular).monospacedDigit())
                    .foregroundStyle(local.hour == 0 ? contentColor : contentColor.opacity(0.75))
                let resolved = context.resolve(label)
                let halfW = resolved.measure(in: size).width / 2
                if x - halfW >= 2 && x + halfW <= size.width - 2 {
                    context.draw(resolved, at: CGPoint(x: x, y: bandTop + bandHeight + 17), anchor: .center)
                }
            }
            tick += Self.hourMillis
        }

        // Sunrise, noon, sunset markers on the band
        let knobY = bandTop + bandHeight / 2
        for t in activeSnapTargets {
            let x = xOf(t)
            if x >= 0 && x <= size.width {
                let dot = Path(ellipseIn: CGRect(x: x - 2.5, y: knobY - 2.5, width: 5, height: 5))
                context.fill(dot, with: .color(.white.opacity(0.9)))
            }
        }

        // Center indicator line + sun knob
        var line = Path()
        line.move(to: CGPoint(x: center, y: 0))
        line.addLine(to: CGPoint(x: center, y: bandTop + bandHeight + 10))
        context.stroke(line, with: .color(contentColor), style: StrokeStyle(lineWidth: 2, lineCap: .round))

        let shadowCircle = Path(ellipseIn: CGRect(x: center - 9, y: knobY - 8, width: 18, height: 18))
        context.fill(shadowCircle, with: .color(.black.opacity(0.25)))

        let knob = Path(ellipseIn: CGRect(x: center - 8, y: knobY - 8, width: 16, height: 16))
        context.fill(knob, with: .color(PhaseColors.sun))
        context.stroke(knob, with: .color(.white), lineWidth: 2)
    }
}

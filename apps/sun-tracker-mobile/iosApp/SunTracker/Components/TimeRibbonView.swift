import PlainOssUI
import QuartzCore
import SunTrackerCore
import SwiftUI
import UIKit

@MainActor
private final class TimeRibbonDisplayLinkProxy: NSObject {
    weak var owner: TimeRibbonFlingDriver?

    @objc func onDisplayLink(_ link: CADisplayLink) {
        guard let owner else {
            link.invalidate()
            return
        }
        owner.step(link)
    }
}

@MainActor
private final class TimeRibbonFlingDriver {
    private enum Mode {
        case idle
        case fling
        case snap(from: Int64, to: Int64, elapsed: Double, duration: Double)
    }

    private var displayLink: CADisplayLink?
    private var proxy: TimeRibbonDisplayLinkProxy?
    private var lastTimestamp: CFTimeInterval?
    private var mode: Mode = .idle
    private var currentMillis: Int64 = 0
    private var velocityPtPerSec: Double = 0
    private var millisPerPt: Double = 1
    private var targets: [Int64] = []
    private var snapMinutes: Int64 = 5
    private var onStep: ((Int64) -> Void)?

    var dragBaseMillis: Int64?
    var lastDragMillis: Int64?
    var isDragging: Bool = false

    private let tickHaptic = UISelectionFeedbackGenerator()
    private let confirmHaptic = UIImpactFeedbackGenerator(style: .medium)

    var isRunning: Bool { displayLink != nil }

    func beginDrag(at startMillis: Int64) {
        stop()
        dragBaseMillis = startMillis
        lastDragMillis = startMillis
        isDragging = true
        tickHaptic.prepare()
        confirmHaptic.prepare()
    }

    func updateDrag(translationWidth: CGFloat, millisPerPt: Double, targets: [Int64], onScrub: (Int64) -> Void) {
        guard let base = dragBaseMillis else { return }
        let prev = lastDragMillis ?? base
        let next = base - Int64((Double(translationWidth) * millisPerPt).rounded())
        if next != prev {
            if Self.crossedTarget(from: prev, to: next, targets: targets) {
                tickHaptic.selectionChanged()
            }
            lastDragMillis = next
            onScrub(next)
        }
    }

    func endDrag(
        fallbackMillis: Int64,
        velocityPtPerSec: Double,
        millisPerPt: Double,
        targets: [Int64],
        snapMinutes: Int64,
        reduceMotion: Bool,
        onScrub: @escaping (Int64) -> Void
    ) {
        let startMillis = lastDragMillis ?? fallbackMillis
        dragBaseMillis = nil
        lastDragMillis = nil
        isDragging = false
        startFling(
            from: startMillis,
            velocityPtPerSec: velocityPtPerSec,
            millisPerPt: millisPerPt,
            targets: targets,
            snapMinutes: snapMinutes,
            reduceMotion: reduceMotion,
            onScrub: onScrub
        )
    }

    func cancelDragIfActive() {
        dragBaseMillis = nil
        lastDragMillis = nil
        isDragging = false
    }

    func startFling(
        from startMillis: Int64,
        velocityPtPerSec: Double,
        millisPerPt: Double,
        targets: [Int64],
        snapMinutes: Int64,
        reduceMotion: Bool,
        onScrub: @escaping (Int64) -> Void
    ) {
        stop()
        let clampedVelocity = min(max(velocityPtPerSec, -4500.0), 4500.0)
        self.currentMillis = startMillis
        self.velocityPtPerSec = clampedVelocity
        self.millisPerPt = millisPerPt
        self.targets = targets
        self.snapMinutes = snapMinutes
        self.onStep = onScrub
        self.lastTimestamp = nil

        if reduceMotion || abs(clampedVelocity) <= 22.0 {
            if let target = nearestSnapTarget(to: startMillis) {
                if !reduceMotion && target != startMillis {
                    mode = .snap(from: startMillis, to: target, elapsed: 0, duration: 0.18)
                    startDisplayLink()
                } else {
                    if target != startMillis {
                        onScrub(target)
                    }
                    confirmHaptic.impactOccurred()
                    onStep = nil
                }
            } else {
                onStep = nil
            }
            return
        }

        mode = .fling
        startDisplayLink()
    }

    private func startDisplayLink() {
        tickHaptic.prepare()
        confirmHaptic.prepare()
        let proxy = TimeRibbonDisplayLinkProxy()
        proxy.owner = self
        self.proxy = proxy
        let link = CADisplayLink(target: proxy, selector: #selector(TimeRibbonDisplayLinkProxy.onDisplayLink(_:)))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        link.add(to: .main, forMode: .common)
        self.displayLink = link
    }

    func step(_ link: CADisplayLink) {
        let dt: Double
        if let last = lastTimestamp {
            dt = min(max(link.timestamp - last, 1.0 / 240.0), 1.0 / 20.0)
        } else {
            dt = 1.0 / 120.0
        }
        lastTimestamp = link.timestamp

        switch mode {
        case .idle:
            stop()

        case .fling:
            let stepMillis = Int64((velocityPtPerSec * dt * millisPerPt).rounded())
            let next = currentMillis - stepMillis
            if next != currentMillis {
                if Self.crossedTarget(from: currentMillis, to: next, targets: targets) {
                    tickHaptic.selectionChanged()
                }
                currentMillis = next
                onStep?(next)
            }

            velocityPtPerSec *= exp(-4.8 * dt)
            if abs(velocityPtPerSec) < 22.0 {
                if let target = nearestSnapTarget(to: currentMillis), target != currentMillis {
                    mode = .snap(from: currentMillis, to: target, elapsed: 0, duration: 0.18)
                } else {
                    stop()
                }
            }

        case .snap(let from, let to, let elapsed, let duration):
            let nextElapsed = elapsed + dt
            let f = min(nextElapsed / duration, 1.0)
            let eased = 1.0 - pow(1.0 - f, 3.0)
            let at = from + Int64((Double(to - from) * eased).rounded())
            if at != currentMillis {
                currentMillis = at
                onStep?(at)
            }
            if f >= 1.0 {
                if currentMillis != to {
                    onStep?(to)
                }
                confirmHaptic.impactOccurred()
                stop()
            } else {
                mode = .snap(from: from, to: to, elapsed: nextElapsed, duration: duration)
            }
        }
    }

    private func nearestSnapTarget(to millis: Int64) -> Int64? {
        let threshold = snapMinutes * 60_000
        guard let target = targets.min(by: { abs($0 - millis) < abs($1 - millis) }),
              abs(target - millis) <= threshold else {
            return nil
        }
        return target
    }

    func stop() {
        displayLink?.invalidate()
        displayLink = nil
        proxy = nil
        lastTimestamp = nil
        mode = .idle
        onStep = nil
    }

    static func crossedTarget(from prev: Int64, to next: Int64, targets: [Int64]) -> Bool {
        if prev == next { return false }
        return targets.contains { target in
            (prev < target && next >= target) || (prev > target && next <= target)
        }
    }
}

private final class TimeRibbonSpanCache {
    private struct DayKey: Hashable {
        let placeKey: String
        let zoneId: String
        let epochDays: Int64
    }

    private struct DayData {
        let spans: [PhaseSpan]
        let targets: [Int64]
    }

    private var days: [DayKey: DayData] = [:]
    private var lastWindowKey: DayKey?
    private var lastSpans: [PhaseSpan] = []
    private var lastTargets: [Int64] = []

    func window(
        date: CalendarDate,
        placeKey: String,
        latitude: Double,
        longitude: Double,
        zoneId: String
    ) -> (spans: [PhaseSpan], targets: [Int64]) {
        let centerKey = DayKey(placeKey: placeKey, zoneId: zoneId, epochDays: date.epochDays)
        if centerKey == lastWindowKey {
            return (lastSpans, lastTargets)
        }

        let dates = [date.addingDays(-1), date, date.addingDays(1)]
        var allSpans: [PhaseSpan] = []
        var allTargets: [Int64] = []
        allSpans.reserveCapacity(36)
        allTargets.reserveCapacity(9)
        for d in dates {
            let entry = dayData(date: d, placeKey: placeKey, latitude: latitude, longitude: longitude, zoneId: zoneId)
            allSpans.append(contentsOf: entry.spans)
            allTargets.append(contentsOf: entry.targets)
        }
        allTargets.sort()
        lastWindowKey = centerKey
        lastSpans = allSpans
        lastTargets = allTargets
        return (allSpans, allTargets)
    }

    private func dayData(
        date: CalendarDate,
        placeKey: String,
        latitude: Double,
        longitude: Double,
        zoneId: String
    ) -> DayData {
        let key = DayKey(placeKey: placeKey, zoneId: zoneId, epochDays: date.epochDays)
        if let cached = days[key] {
            return cached
        }
        let day = SunCalendar.sunDay(date: date, latitude: latitude, longitude: longitude, zoneId: zoneId)
        let spans = PhaseTimeline.spans(day: day, latitude: latitude, longitude: longitude, stepMinutes: 5)
        var list: [Int64] = [day.solarNoonMillis]
        if let r = day.sunrise { list.append(r) }
        if let s = day.sunset { list.append(s) }
        let entry = DayData(spans: spans, targets: list)
        if days.count >= 16 {
            days.removeAll(keepingCapacity: true)
        }
        days[key] = entry
        return entry
    }
}

/// The app's single time control: a phase-colored ribbon sliding under a fixed center knob.
/// Supports horizontal drag + 60–120 Hz CADisplayLink momentum fling + haptic snap to sunrise, solar noon, and sunset.
struct TimeRibbonView: View {
    let state: SunState
    let onScrub: (Int64) -> Void
    var contentColor: Color = .white
    var snapTargets: [Int64]? = nil

    private static let visibleHours: Double = 10.0
    private static let snapMinutes: Int64 = 5
    private static let hourMillis: Int64 = 3_600_000

    @Environment(\.plainReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase

    @State private var width: CGFloat = 320
    @State private var fling = TimeRibbonFlingDriver()
    @State private var spanCache = TimeRibbonSpanCache()
    @GestureState private var isGestureActive = false

    private var millisPerPt: Double {
        Self.visibleHours * Double(Self.hourMillis) / max(Double(width), 1.0)
    }

    var body: some View {
        let window = spanCache.window(
            date: state.date,
            placeKey: state.place.key,
            latitude: state.latitude,
            longitude: state.longitude,
            zoneId: state.zoneId
        )
        let spans = window.spans
        let targets = snapTargets ?? window.targets
        let time = state.timeText()
        let desc = SunStrings.formatted("ribbon_description", time, SunStrings.phase(state.phase))

        Canvas { context, size in
            drawRibbon(in: &context, size: size, spans: spans, targets: targets)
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
                .updating($isGestureActive) { _, active, _ in
                    active = true
                }
                .onChanged { value in
                    if !fling.isDragging {
                        fling.beginDrag(at: state.epochMillis)
                    }
                    fling.updateDrag(
                        translationWidth: value.translation.width,
                        millisPerPt: millisPerPt,
                        targets: targets,
                        onScrub: onScrub
                    )
                }
                .onEnded { value in
                    fling.endDrag(
                        fallbackMillis: state.epochMillis,
                        velocityPtPerSec: Double(value.velocity.width),
                        millisPerPt: millisPerPt,
                        targets: targets,
                        snapMinutes: Self.snapMinutes,
                        reduceMotion: reduceMotion,
                        onScrub: onScrub
                    )
                }
        )
        .onChange(of: isGestureActive) { _, active in
            if !active && fling.isDragging {
                fling.cancelDragIfActive()
            }
        }
        .onChange(of: scenePhase) { _, newPhase in
            if newPhase != .active {
                fling.stop()
                fling.cancelDragIfActive()
            }
        }
        .onChange(of: state.place.key) { _, _ in
            fling.stop()
            fling.cancelDragIfActive()
        }
        .onDisappear {
            fling.stop()
            fling.cancelDragIfActive()
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(desc)
        .accessibilityValue(time)
        .accessibilityIdentifier("time_ribbon")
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

    private func drawRibbon(
        in context: inout GraphicsContext,
        size: CGSize,
        spans: [PhaseSpan],
        targets: [Int64]
    ) {
        let bandTop: CGFloat = 6
        let bandHeight: CGFloat = 26
        let radius = bandHeight / 2
        let center = size.width / 2
        let mpp = Self.visibleHours * Double(Self.hourMillis) / max(Double(size.width), 1.0)
        let startMillis = state.epochMillis - Int64(Double(center) * mpp)
        let endMillis = startMillis + Int64(Double(size.width) * mpp)

        func xOf(_ t: Int64) -> CGFloat {
            center + CGFloat(Double(t - state.epochMillis) / mpp)
        }

        // Phase-colored rounded band from precomputed PhaseSpans (zero per-frame solar trig)
        let bandRect = CGRect(x: 0, y: bandTop, width: size.width, height: bandHeight)
        let clipShape = Path(roundedRect: bandRect, cornerRadius: radius)
        context.drawLayer { layerCtx in
            layerCtx.clip(to: clipShape)
            for span in spans {
                if span.endMillis <= startMillis || span.startMillis >= endMillis { continue }
                let x0 = max(0, xOf(span.startMillis))
                let x1 = min(size.width, xOf(span.endMillis))
                if x1 > x0 {
                    layerCtx.fill(
                        Path(CGRect(x: x0, y: bandTop, width: (x1 - x0) + 0.5, height: bandHeight)),
                        with: .color(PhaseColors.of(span.phase))
                    )
                }
            }
        }

        // Hour ticks and labels in local time
        let offsetMin = SunCalendar.offsetMinutes(epochMillis: startMillis, zoneId: state.zoneId)
        let localStart = startMillis + Int64(offsetMin) * 60_000
        let mod = ((localStart % Self.hourMillis) + Self.hourMillis) % Self.hourMillis
        var tick = startMillis - mod + Self.hourMillis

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
        for t in targets {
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

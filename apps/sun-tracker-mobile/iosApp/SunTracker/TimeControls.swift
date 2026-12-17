import PlainOssUI
import QuartzCore
import SunTrackerShared
import SwiftUI
import UIKit

/// Tappable glass pill showing the active place name and region; opens location search.
struct LocationChipView: View {
    let place: Place
    var foreground: Color = .primary
    var tint: Color? = nil
    var useDarkScrim: Bool = false
    var onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 8) {
                Image(systemName: "mappin.and.ellipse")
                    .font(.system(size: 15, weight: .semibold))
                VStack(alignment: .leading, spacing: 1) {
                    Text(place.name)
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                    if !place.detail.isEmpty {
                        Text(place.detail)
                            .font(.caption2)
                            .opacity(useDarkScrim ? 0.88 : 0.75)
                            .lineLimit(1)
                    }
                }
                Image(systemName: "chevron.down")
                    .font(.system(size: 12, weight: .semibold))
                    .opacity(useDarkScrim ? 0.88 : 0.75)
            }
            .foregroundStyle(foreground)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .frame(minHeight: 44)
            .modifier(LocationChipSurfaceModifier(useDarkScrim: useDarkScrim, tint: tint))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(SunStrings.formatted("app_location_chip", place.name, place.detail))
    }
}

private struct LocationChipSurfaceModifier: ViewModifier {
    let useDarkScrim: Bool
    let tint: Color?

    func body(content: Content) -> some View {
        if useDarkScrim {
            content
                .background(
                    Capsule(style: .continuous)
                        .fill(SunThemeColors.ink.opacity(0.86))
                        .overlay(Capsule(style: .continuous).strokeBorder(Color.white.opacity(0.18), lineWidth: 0.75))
                )
        } else {
            content.plainGlassPill(interactive: true, tint: tint)
        }
    }
}

private final class TimeRibbonDisplayLinkProxy: NSObject {
    weak var owner: TimeRibbonFlingDriver?

    @objc func onDisplayLink(_ link: CADisplayLink) {
        MainActor.assumeIsolated {
            guard let owner else {
                link.invalidate()
                return
            }
            owner.step(link)
        }
    }
}

@MainActor
private final class TimeRibbonFlingDriver: ObservableObject {
    private var displayLink: CADisplayLink?
    private var proxy: TimeRibbonDisplayLinkProxy?
    private var lastTimestamp: CFTimeInterval?
    private var currentMillis: Int64 = 0
    private var velocityPtPerSec: Double = 0
    private var millisPerPt: Double = 1
    private var targets: [Int64] = []
    private var snapMinutes: Int64 = 5
    private var onStep: ((Int64) -> Void)?
    private var onFinish: ((Int64) -> Void)?

    private let selectionHaptic = UISelectionFeedbackGenerator()
    private let successHaptic = UINotificationFeedbackGenerator()

    var isRunning: Bool { displayLink != nil }

    func prepareHaptics() {
        selectionHaptic.prepare()
        successHaptic.prepare()
    }

    func triggerSelectionHaptic() {
        selectionHaptic.selectionChanged()
    }

    func triggerSuccessHaptic() {
        successHaptic.notificationOccurred(.success)
    }

    func start(
        from startMillis: Int64,
        velocityWidth: Double,
        millisPerPt: Double,
        targets: [Int64],
        snapMinutes: Int64,
        onStep: @escaping (Int64) -> Void,
        onFinish: @escaping (Int64) -> Void
    ) {
        stop()
        self.currentMillis = startMillis
        self.velocityPtPerSec = min(max(velocityWidth, -4500.0), 4500.0)
        self.millisPerPt = millisPerPt
        self.targets = targets
        self.snapMinutes = snapMinutes
        self.lastTimestamp = nil
        self.onStep = onStep
        self.onFinish = onFinish
        prepareHaptics()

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

        let stepMillis = Int64((velocityPtPerSec * dt * millisPerPt).rounded())
        let next = currentMillis - stepMillis
        if Self.crossedTarget(from: currentMillis, to: next, targets: targets) {
            selectionHaptic.selectionChanged()
        }
        currentMillis = next
        onStep?(next)

        velocityPtPerSec *= exp(-4.8 * dt)
        if abs(velocityPtPerSec) < 22.0 {
            let settled = currentMillis
            let targetsCopy = targets
            let snapThreshold = snapMinutes * 60_000
            let finish = onFinish
            stop()
            if let snap = targetsCopy.min(by: { abs($0 - settled) < abs($1 - settled) }),
               abs(snap - settled) <= snapThreshold {
                successHaptic.notificationOccurred(.success)
                finish?(snap)
            } else {
                finish?(settled)
            }
        }
    }

    func stop() {
        displayLink?.invalidate()
        displayLink = nil
        proxy = nil
        lastTimestamp = nil
        onStep = nil
        onFinish = nil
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
        date: LocalDate,
        placeKey: String,
        latitude: Double,
        longitude: Double,
        zoneId: String
    ) -> (spans: [PhaseSpan], targets: [Int64]) {
        let centerKey = DayKey(placeKey: placeKey, zoneId: zoneId, epochDays: date.toEpochDays())
        if centerKey == lastWindowKey {
            return (lastSpans, lastTargets)
        }

        let dates = [
            Self.shiftCalendarDay(date, by: -1),
            date,
            Self.shiftCalendarDay(date, by: 1),
        ]
        var allSpans: [PhaseSpan] = []
        var allTargets: [Int64] = []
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

    private static func shiftCalendarDay(_ date: LocalDate, by days: Int) -> LocalDate {
        let cal = Calendar(identifier: .gregorian)
        var comps = DateComponents()
        comps.year = Int(date.year)
        comps.month = Int(date.monthNumber)
        comps.day = Int(date.dayOfMonth) + days
        guard let d = cal.date(from: comps) else { return date }
        let out = cal.dateComponents([.year, .month, .day], from: d)
        return LocalDate(year: Int32(out.year!), month: Int32(out.month!), day: Int32(out.day!))
    }

    private func dayData(
        date: LocalDate,
        placeKey: String,
        latitude: Double,
        longitude: Double,
        zoneId: String
    ) -> DayData {
        let key = DayKey(placeKey: placeKey, zoneId: zoneId, epochDays: date.toEpochDays())
        if let cached = days[key] {
            return cached
        }
        let day = SunCalendar.shared.sunDay(date: date, latitude: latitude, longitude: longitude, zoneId: zoneId)
        let spans = PhaseTimeline.shared.spans(day: day, latitude: latitude, longitude: longitude, stepMinutes: 5)
        var list: [Int64] = [day.solarNoonMillis]
        if let r = day.sunrise?.int64Value { list.append(r) }
        if let s = day.sunset?.int64Value { list.append(s) }
        let entry = DayData(spans: spans, targets: list)
        if days.count >= 16 {
            days.removeAll(keepingCapacity: true)
        }
        days[key] = entry
        return entry
    }
}

/// Interactive phase-colored time tape sliding under a fixed center sun knob.
/// Supports drag, inertial 120 Hz fling, magnetic snap to sunrise/noon/sunset with haptics,
/// and VoiceOver step adjustments.
struct TimeRibbonView: View {
    let state: SunState
    var contentColor: Color = .white
    let onScrub: (Int64) -> Void

    @Environment(\.plainReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    @ScaledMetric(relativeTo: .caption2) private var labelAreaHeight: CGFloat = 20
    @StateObject private var fling = TimeRibbonFlingDriver()
    @State private var spanCache = TimeRibbonSpanCache()
    @State private var dragBaseMillis: Int64?
    @State private var lastStepMillis: Int64?
    @State private var activeScrubMillis: Int64?
    @State private var isDragging = false
    @GestureState private var isGestureActive = false
    @State private var widthPt: CGFloat = 320

    private let visibleHours: Double = 10.0
    private let snapMinutes: Int64 = 5
    private let hourMillis: Int64 = 3_600_000
    private let stepMillis: Int64 = 10 * 60_000

    private var millisPerPt: Double {
        visibleHours * Double(hourMillis) / Double(max(widthPt, 1))
    }

    var body: some View {
        let displayMillis = activeScrubMillis ?? state.epochMillis
        let displayDate = activeScrubMillis.map {
            SunCalendar.shared.localDate(epochMillis: $0, zoneId: state.zoneId)
        } ?? state.date
        let window = spanCache.window(
            date: displayDate,
            placeKey: state.place.key,
            latitude: state.latitude,
            longitude: state.longitude,
            zoneId: state.zoneId
        )
        let spans = window.spans
        let targets = window.targets

        HStack(alignment: .top, spacing: 2) {
            Button {
                seek(to: displayMillis - stepMillis, targets: targets)
            } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(contentColor)
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.localized("ribbon_back_ten_minutes"))

            Canvas { context, size in
                guard size.width > 1 && size.height > 1 else { return }
                let bandTop: CGFloat = 6
                let bandHeight: CGFloat = 26
                let radius = bandHeight / 2
                let center = size.width / 2
                let mpp = visibleHours * Double(hourMillis) / Double(max(size.width, 1))
                let startMillis = displayMillis - Int64(Double(center) * mpp)
                let endMillis = startMillis + Int64(Double(size.width) * mpp)

                func xOf(_ t: Int64) -> CGFloat {
                    center + CGFloat(Double(t - displayMillis) / mpp)
                }

                let bandRect = CGRect(x: 0, y: bandTop, width: size.width, height: bandHeight)
                let bandPath = Path(roundedRect: bandRect, cornerRadius: radius)
                do {
                    var ctx = context
                    ctx.clip(to: bandPath)
                    for span in spans {
                        if span.endMillis <= startMillis || span.startMillis >= endMillis { continue }
                        let x0 = max(0, xOf(span.startMillis))
                        let x1 = min(size.width, xOf(span.endMillis))
                        if x1 > x0 {
                            ctx.fill(
                                Path(CGRect(x: x0, y: bandTop, width: (x1 - x0) + 0.5, height: bandHeight)),
                                with: .color(PhasePalette.of(span.phase))
                            )
                        }
                    }
                }

                // Hour ticks and midnight date labels
                let offsetMin = Int64(SunCalendar.shared.offsetMinutes(epochMillis: startMillis, zoneId: state.zoneId))
                let localStart = startMillis + offsetMin * 60_000
                let modVal = ((localStart % hourMillis) + hourMillis) % hourMillis
                var tick = startMillis - modVal + hourMillis
                while tick < endMillis {
                    let local = SunCalendar.shared.localDateTime(epochMillis: tick, zoneId: state.zoneId)
                    let x = xOf(tick)
                    let major = local.hour % 3 == 0
                    var tickPath = Path()
                    tickPath.move(to: CGPoint(x: x, y: bandTop + bandHeight + 3))
                    tickPath.addLine(to: CGPoint(x: x, y: bandTop + bandHeight + (major ? 9 : 6)))
                    context.stroke(tickPath, with: .color(contentColor.opacity(major ? 0.55 : 0.25)), lineWidth: 1)

                    if major {
                        let labelText: String
                        if local.hour == 0 {
                            labelText = DateFormatter.shared.weekdayDayLabel(date: local.date)
                        } else {
                            labelText = String(format: "%02d", local.hour)
                        }
                        let text = Text(labelText)
                            .font(.caption2.weight(local.hour == 0 ? .semibold : .regular).monospacedDigit())
                            .foregroundColor(local.hour == 0 ? contentColor : contentColor.opacity(0.75))
                        context.draw(text, at: CGPoint(x: x, y: bandTop + bandHeight + 17), anchor: .center)
                    }
                    tick += hourMillis
                }

                // Snap markers
                for t in targets {
                    let x = xOf(t)
                    if x >= 0 && x <= size.width {
                        context.fill(
                            Path(ellipseIn: CGRect(x: x - 2.5, y: bandTop + bandHeight / 2 - 2.5, width: 5, height: 5)),
                            with: .color(Color.white.opacity(0.9))
                        )
                    }
                }

                // Fixed center indicator and sun knob
                let knobY = bandTop + bandHeight / 2
                var centerLine = Path()
                centerLine.move(to: CGPoint(x: center, y: 0))
                centerLine.addLine(to: CGPoint(x: center, y: bandTop + bandHeight + 10))
                context.stroke(centerLine, with: .color(contentColor), style: StrokeStyle(lineWidth: 2, lineCap: .round))

                context.fill(
                    Path(ellipseIn: CGRect(x: center - 9, y: knobY - 8, width: 18, height: 18)),
                    with: .color(.black.opacity(0.25))
                )
                let knobRect = CGRect(x: center - 8, y: knobY - 8, width: 16, height: 16)
                context.fill(Path(ellipseIn: knobRect), with: .color(PhasePalette.sun))
                context.stroke(Path(ellipseIn: knobRect), with: .color(.white), lineWidth: 2)
            }
            .frame(height: max(60, 40 + labelAreaHeight))
            .background(
                GeometryReader { geo in
                    Color.clear
                        .onAppear { widthPt = geo.size.width }
                        .onChange(of: geo.size.width) { _, w in widthPt = w }
                }
            )
            .contentShape(Rectangle())
            .gesture(
                SpatialTapGesture()
                    .onEnded { value in
                        let deltaPt = Double(value.location.x - widthPt / 2)
                        let target = displayMillis + Int64((deltaPt * millisPerPt).rounded())
                        seek(to: target, targets: targets)
                    }
            )
            .gesture(
                DragGesture(minimumDistance: 2)
                    .updating($isGestureActive) { _, state, _ in
                        state = true
                    }
                    .onChanged { value in
                        fling.stop()
                        isDragging = true
                        if dragBaseMillis == nil {
                            let anchor = activeScrubMillis ?? state.epochMillis
                            dragBaseMillis = anchor
                            lastStepMillis = anchor
                            fling.prepareHaptics()
                        }
                        guard let base = dragBaseMillis else { return }
                        let next = base - Int64((Double(value.translation.width) * millisPerPt).rounded())
                        if let prev = lastStepMillis,
                           TimeRibbonFlingDriver.crossedTarget(from: prev, to: next, targets: targets) {
                            fling.triggerSelectionHaptic()
                        }
                        lastStepMillis = next
                        activeScrubMillis = next
                        onScrub(next)
                    }
                    .onEnded { value in
                        let base = dragBaseMillis ?? activeScrubMillis ?? state.epochMillis
                        let current = base - Int64((Double(value.translation.width) * millisPerPt).rounded())
                        dragBaseMillis = nil
                        lastStepMillis = nil
                        isDragging = false
                        startFling(from: current, velocityWidth: Double(value.velocity.width), targets: targets)
                    }
            )
            .accessibilityElement()
            .accessibilityLabel(SunStrings.formatted("ribbon_description", state.timeText(), SunStrings.phaseName(state.phase)))
            .accessibilityValue(state.timeText())
            .accessibilityAdjustableAction { direction in
                switch direction {
                case .increment:
                    onScrub(state.epochMillis + stepMillis)
                case .decrement:
                    onScrub(state.epochMillis - stepMillis)
                @unknown default:
                    break
                }
            }
            .accessibilityAction(named: SunStrings.localized("ribbon_back_hour")) {
                onScrub(state.epochMillis - hourMillis)
            }
            .accessibilityAction(named: SunStrings.localized("ribbon_forward_hour")) {
                onScrub(state.epochMillis + hourMillis)
            }

            Button {
                seek(to: displayMillis + stepMillis, targets: targets)
            } label: {
                Image(systemName: "chevron.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(contentColor)
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.localized("ribbon_forward_ten_minutes"))
        }
        .environment(\.layoutDirection, .leftToRight)
        .onChange(of: state.epochMillis) { _, _ in
            if !isDragging && !isGestureActive && !fling.isRunning {
                activeScrubMillis = nil
            }
        }
        .onChange(of: isGestureActive) { _, active in
            if !active && isDragging {
                dragBaseMillis = nil
                lastStepMillis = nil
                isDragging = false
                if !fling.isRunning {
                    activeScrubMillis = nil
                }
            }
        }
        .onChange(of: scenePhase) { _, newPhase in
            if newPhase != .active {
                fling.stop()
                dragBaseMillis = nil
                lastStepMillis = nil
                isDragging = false
                activeScrubMillis = nil
            }
        }
        .onChange(of: state.place.key) { _, _ in
            fling.stop()
            dragBaseMillis = nil
            lastStepMillis = nil
            isDragging = false
            activeScrubMillis = nil
        }
        .onDisappear {
            fling.stop()
            dragBaseMillis = nil
            lastStepMillis = nil
            isDragging = false
            activeScrubMillis = nil
        }
    }

    private func seek(to targetMillis: Int64, targets: [Int64]) {
        fling.stop()
        dragBaseMillis = nil
        lastStepMillis = nil
        isDragging = false
        fling.prepareHaptics()
        if let snap = targets.min(by: { abs($0 - targetMillis) < abs($1 - targetMillis) }),
           abs(snap - targetMillis) <= snapMinutes * 60_000 {
            activeScrubMillis = (state.epochMillis == snap) ? nil : snap
            onScrub(snap)
            fling.triggerSuccessHaptic()
        } else {
            activeScrubMillis = (state.epochMillis == targetMillis) ? nil : targetMillis
            onScrub(targetMillis)
            fling.triggerSelectionHaptic()
        }
    }

    private func startFling(from startMillis: Int64, velocityWidth: Double, targets: [Int64]) {
        if reduceMotion || abs(velocityWidth) <= 22.0 {
            if let snap = targets.min(by: { abs($0 - startMillis) < abs($1 - startMillis) }),
               abs(snap - startMillis) <= snapMinutes * 60_000 {
                activeScrubMillis = (state.epochMillis == snap) ? nil : snap
                onScrub(snap)
                fling.triggerSuccessHaptic()
            } else {
                activeScrubMillis = (state.epochMillis == startMillis) ? nil : startMillis
                onScrub(startMillis)
            }
            return
        }
        let mpp = millisPerPt
        activeScrubMillis = startMillis
        fling.start(
            from: startMillis,
            velocityWidth: velocityWidth,
            millisPerPt: mpp,
            targets: targets,
            snapMinutes: snapMinutes,
            onStep: { next in
                activeScrubMillis = next
                onScrub(next)
            },
            onFinish: { settled in
                activeScrubMillis = (state.epochMillis == settled) ? nil : settled
                onScrub(settled)
            }
        )
    }
}

/// Previous/next day bar with expandable year strip, native SwiftUI DatePicker sheet, and Now pill.
struct DateBarView: View {
    let date: LocalDate
    let showNow: Bool
    var contentColor: Color = .white
    let place: Place?
    let selectedMinute: Float
    let onSelectDate: (LocalDate) -> Void
    let onNow: () -> Void

    @Environment(\.plainReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme
    @State private var stripOpen = false
    @State private var stripYear: Int32
    @State private var scrubbingYear = false
    @State private var pickingExactDate = false
    @State private var exactDate = Date()

    init(
        date: LocalDate,
        showNow: Bool,
        contentColor: Color = .white,
        place: Place? = nil,
        selectedMinute: Float = 720,
        onSelectDate: @escaping (LocalDate) -> Void,
        onNow: @escaping () -> Void
    ) {
        self.date = date
        self.showNow = showNow
        self.contentColor = contentColor
        self.place = place
        self.selectedMinute = selectedMinute
        self.onSelectDate = onSelectDate
        self.onNow = onNow
        self._stripYear = State(initialValue: date.year)
    }

    var body: some View {
        VStack(spacing: 6) {
            if let place, stripOpen {
                VStack(spacing: 4) {
                    HStack {
                        HStack(spacing: 4) {
                            Button {
                                stripYear -= 1
                                onSelectDate(shiftDate(date, years: -1))
                            } label: {
                                Image(systemName: "chevron.left")
                                    .frame(width: 44, height: 44)
                                    .contentShape(Rectangle())
                            }
                            .accessibilityLabel(SunStrings.localized("date_previous_year"))

                            Text(String(stripYear))
                                .font(.subheadline.weight(.semibold).monospacedDigit())

                            Button {
                                stripYear += 1
                                onSelectDate(shiftDate(date, years: 1))
                            } label: {
                                Image(systemName: "chevron.right")
                                    .frame(width: 44, height: 44)
                                    .contentShape(Rectangle())
                            }
                            .accessibilityLabel(SunStrings.localized("date_next_year"))
                        }
                        .environment(\.layoutDirection, .leftToRight)

                        Spacer()

                        Button(SunStrings.localized("date_exact")) {
                            exactDate = foundationDate(from: date)
                            pickingExactDate = true
                        }
                        .font(.subheadline.weight(.medium))

                        Button(SunStrings.localized("date_done")) {
                            if reduceMotion {
                                stripOpen = false
                            } else {
                                withAnimation(.easeInOut(duration: 0.2)) {
                                    stripOpen = false
                                }
                            }
                        }
                        .font(.subheadline.weight(.semibold))
                    }
                    .foregroundStyle(contentColor)

                    ZStack(alignment: .top) {
                        YearStripView(
                            place: place,
                            year: stripYear,
                            selected: date,
                            selectedMinute: selectedMinute,
                            contentColor: contentColor,
                            onSelect: onSelectDate,
                            onScrubbingChange: { scrubbingYear = $0 }
                        )
                        if scrubbingYear {
                            ScrubBubbleView(date: date, place: place)
                                .padding(.top, 6)
                                .transition(reduceMotion ? .identity : .opacity)
                        }
                    }
                }
                .transition(reduceMotion ? .identity : .move(edge: .bottom).combined(with: .opacity))
            }

            HStack {
                HStack(spacing: 4) {
                    Button {
                        onSelectDate(shiftDate(date, days: -1))
                    } label: {
                        Image(systemName: "chevron.left")
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel(SunStrings.localized("date_previous_day"))

                    Button {
                        if place != nil {
                            if reduceMotion {
                                stripOpen.toggle()
                            } else {
                                withAnimation(.easeInOut(duration: 0.22)) {
                                    stripOpen.toggle()
                                }
                            }
                        } else {
                            exactDate = foundationDate(from: date)
                            pickingExactDate = true
                        }
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "calendar")
                                .font(.system(size: 14, weight: .semibold))
                            Text(DateFormatter.shared.shortLabel(date: date))
                                .font(.subheadline.weight(.semibold))
                        }
                        .padding(.horizontal, 8)
                        .padding(.vertical, 8)
                    }
                    .accessibilityLabel(
                        SunStrings.formatted(
                            place == nil ? "date_button_choose" : (stripOpen ? "date_button_hide_year" : "date_button_show_year"),
                            DateFormatter.shared.longLabel(date: date)
                        )
                    )

                    Button {
                        onSelectDate(shiftDate(date, days: 1))
                    } label: {
                        Image(systemName: "chevron.right")
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel(SunStrings.localized("date_next_day"))
                }
                .foregroundStyle(contentColor)
                .environment(\.layoutDirection, .leftToRight)

                Spacer()

                if showNow {
                    let isLight = colorScheme == .light
                    let nowBg = isLight ? SunThemeColors.amberDeep : PhasePalette.sun
                    let nowFg = isLight ? Color.white : SunThemeColors.amberTextOnSun
                    Button(action: onNow) {
                        HStack(spacing: 5) {
                            Image(systemName: "arrow.counterclockwise")
                                .font(.system(size: 12, weight: .bold))
                            Text(SunStrings.localized("date_now"))
                                .font(.subheadline.weight(.semibold))
                        }
                        .foregroundStyle(nowFg)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(Capsule(style: .continuous).fill(nowBg))
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(SunStrings.localized("date_back_to_now"))
                    .transition(reduceMotion ? .identity : .scale(scale: 0.85).combined(with: .opacity))
                }
            }
        }
        .onChange(of: date.year) { _, newYear in
            if !scrubbingYear {
                stripYear = newYear
            }
        }
        .sheet(isPresented: $pickingExactDate) {
            NavigationStack {
                DatePicker(
                    SunStrings.localized("date_exact"),
                    selection: $exactDate,
                    displayedComponents: [.date]
                )
                .datePickerStyle(.graphical)
                .padding()
                .navigationTitle(SunStrings.localized("date_exact"))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(SunStrings.localized("app_cancel")) {
                            pickingExactDate = false
                        }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(SunStrings.localized("date_show_day")) {
                            onSelectDate(localDate(from: exactDate))
                            pickingExactDate = false
                        }
                    }
                }
            }
            .presentationDetents([.medium, .large])
        }
    }

    private func shiftDate(_ date: LocalDate, days: Int = 0, years: Int = 0) -> LocalDate {
        let cal = Calendar(identifier: .gregorian)
        var comps = DateComponents()
        comps.year = Int(date.year) + years
        comps.month = Int(date.monthNumber)
        comps.day = Int(date.dayOfMonth) + days
        let d = cal.date(from: comps) ?? Date()
        return localDate(from: d)
    }

    private func foundationDate(from date: LocalDate) -> Date {
        let cal = Calendar(identifier: .gregorian)
        var comps = DateComponents()
        comps.year = Int(date.year)
        comps.month = Int(date.monthNumber)
        comps.day = Int(date.dayOfMonth)
        comps.hour = 12
        return cal.date(from: comps) ?? Date()
    }

    private func localDate(from date: Date) -> LocalDate {
        let cal = Calendar(identifier: .gregorian)
        let comps = cal.dateComponents([.year, .month, .day], from: date)
        return LocalDate(
            year: Int32(comps.year ?? 2026),
            month: Int32(comps.month ?? 1),
            day: Int32(comps.day ?? 1)
        )
    }
}

private struct ScrubBubbleView: View {
    let date: LocalDate
    let place: Place

    var body: some View {
        let day = SunCalendar.shared.sunDay(
            date: date,
            latitude: place.point.latitude,
            longitude: place.point.longitude,
            zoneId: place.zoneId
        )
        let parts: [String] = [
            day.sunrise.map { "↑ \(SunCalendar.shared.formatTime(epochMillis: $0.int64Value, zoneId: place.zoneId))" },
            day.sunset.map { "↓ \(SunCalendar.shared.formatTime(epochMillis: $0.int64Value, zoneId: place.zoneId))" },
            (day.dayLengthMillis > 0 && day.dayLengthMillis < 86_400_000) ? Format.shared.duration(millis: day.dayLengthMillis) : nil,
        ].compactMap { $0 }

        VStack(spacing: 2) {
            Text(DateFormatter.shared.shortLabelWithYear(date: date))
                .font(.caption.weight(.semibold))
            if !parts.isEmpty {
                Text(parts.joined(separator: "  "))
                    .font(.caption2.monospacedDigit())
            }
        }
        .foregroundStyle(SunThemeColors.ink)
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Color.white).shadow(radius: 4))
    }
}

struct YearStripView: View {
    let place: Place
    let year: Int32
    let selected: LocalDate
    let selectedMinute: Float
    var contentColor: Color = .white
    let onSelect: (LocalDate) -> Void
    let onScrubbingChange: (Bool) -> Void

    @ScaledMetric(relativeTo: .caption2) private var labelBand: CGFloat = 16
    @State private var graph: YearGraph?

    private let levelColors: [Color] = [
        PhasePalette.astronomical,
        PhasePalette.nautical,
        PhasePalette.blue,
        PhasePalette.day,
    ]

    var body: some View {
        let first = LocalDate(year: year, month: Int32(1), day: Int32(1))
        let nextYearFirst = LocalDate(year: year + 1, month: Int32(1), day: Int32(1))
        let daysCount = Int(nextYearFirst.toEpochDays() - first.toEpochDays())
        let seasons = Seasons.shared.forYear(year: year).values.map {
            SunCalendar.shared.localDate(epochMillis: $0.int64Value, zoneId: place.zoneId)
        }

        GeometryReader { geo in
            Canvas { context, size in
                let top: CGFloat = 4
                let bottom = size.height - labelBand
                let bandHeight = bottom - top
                let colWidth = size.width / CGFloat(max(daysCount, 1))

                func xOf(_ index: Int) -> CGFloat { CGFloat(index) * colWidth }
                func yOf(_ minute: Float) -> CGFloat { top + CGFloat(minute / DayClockKt.MINUTES_PER_DAY) * bandHeight }

                context.fill(Path(CGRect(x: 0, y: top, width: size.width, height: bandHeight)), with: .color(PhasePalette.night))

                if let g = graph, g.year == year {
                    for levelIdx in 0..<YearBands.shared.levels.count {
                        var path = Path()
                        for (i, day) in g.days.enumerated() {
                            let ranges = day.levels[levelIdx]
                            for r in ranges {
                                let rect = CGRect(
                                    x: xOf(i),
                                    y: yOf(r.start),
                                    width: colWidth + 0.6,
                                    height: max(0.5, yOf(r.end) - yOf(r.start))
                                )
                                path.addRect(rect)
                            }
                        }
                        context.fill(path, with: .color(levelColors[levelIdx]))
                    }
                }

                // Month dividers and initials
                for month in 1...12 {
                    let mStart = LocalDate(year: year, month: Int32(month), day: Int32(1)).toEpochDays() - first.toEpochDays()
                    let mEndDate = (month == 12) ? nextYearFirst : LocalDate(year: year, month: Int32(month + 1), day: Int32(1))
                    let mEnd = mEndDate.toEpochDays() - first.toEpochDays()
                    if month > 1 {
                        var div = Path()
                        div.move(to: CGPoint(x: xOf(Int(mStart)), y: top))
                        div.addLine(to: CGPoint(x: xOf(Int(mStart)), y: bottom))
                        context.stroke(div, with: .color(contentColor.opacity(0.18)), lineWidth: 1)
                    }
                    let midX = (xOf(Int(mStart)) + xOf(Int(mEnd))) / 2
                    let initial = DateFormatter.shared.monthInitial(month: Int32(month))
                    context.draw(
                        Text(initial).font(.system(size: 10)).foregroundColor(contentColor.opacity(0.7)),
                        at: CGPoint(x: midX, y: bottom + 8),
                        anchor: .center
                    )
                }

                // Solstices and equinoxes
                for d in seasons where d.year == year {
                    let sx = xOf(Int(d.dayOfYear) - 1) + colWidth / 2
                    var line = Path()
                    line.move(to: CGPoint(x: sx, y: top))
                    line.addLine(to: CGPoint(x: sx, y: bottom))
                    context.stroke(
                        line,
                        with: .color(contentColor.opacity(0.6)),
                        style: StrokeStyle(lineWidth: 1, dash: [3, 3])
                    )
                }

                // Selected day marker
                if selected.year == year {
                    let sx = xOf(Int(selected.dayOfYear) - 1) + colWidth / 2
                    var shadow = Path()
                    shadow.move(to: CGPoint(x: sx, y: top))
                    shadow.addLine(to: CGPoint(x: sx, y: bottom))
                    context.stroke(shadow, with: .color(.black.opacity(0.45)), lineWidth: 4)

                    var marker = Path()
                    marker.move(to: CGPoint(x: sx, y: top))
                    marker.addLine(to: CGPoint(x: sx, y: bottom))
                    context.stroke(marker, with: .color(contentColor), lineWidth: 2)

                    let clampedMin = min(max(selectedMinute, 0), DayClockKt.MINUTES_PER_DAY)
                    let sy = yOf(clampedMin)
                    let dotRect = CGRect(x: sx - 6, y: sy - 6, width: 12, height: 12)
                    context.fill(Path(ellipseIn: dotRect), with: .color(PhasePalette.sun))
                    context.stroke(Path(ellipseIn: dotRect), with: .color(.white), lineWidth: 2)
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        onScrubbingChange(true)
                        pickDay(at: value.location.x, width: geo.size.width, first: first, daysCount: daysCount)
                    }
                    .onEnded { value in
                        pickDay(at: value.location.x, width: geo.size.width, first: first, daysCount: daysCount)
                        onScrubbingChange(false)
                    }
            )
        }
        .frame(height: max(96, 80 + labelBand))
        .task(id: "\(place.key)-\(place.zoneId)-\(year)") {
            let lat = place.point.latitude
            let lon = place.point.longitude
            let zone = place.zoneId
            let computed = await Task.detached(priority: .userInitiated) {
                YearBands.shared.compute(year: year, latitude: lat, longitude: lon, zoneId: zone)
            }.value
            if !Task.isCancelled {
                graph = computed
            }
        }
        .accessibilityLabel(SunStrings.formatted("date_year_strip", String(year)))
        .accessibilityValue(DateFormatter.shared.shortLabelWithYear(date: selected))
    }

    private func pickDay(at x: CGFloat, width: CGFloat, first: LocalDate, daysCount: Int) {
        guard width > 0 else { return }
        let idx = min(max(Int(x / width * CGFloat(daysCount)), 0), daysCount - 1)
        let cal = Calendar(identifier: .gregorian)
        var comps = DateComponents()
        comps.year = Int(first.year)
        comps.month = Int(first.monthNumber)
        comps.day = Int(first.dayOfMonth) + idx
        if let d = cal.date(from: comps) {
            let c = cal.dateComponents([.year, .month, .day], from: d)
            let picked = LocalDate(year: Int32(c.year!), month: Int32(c.month!), day: Int32(c.day!))
            if picked != selected {
                onSelect(picked)
            }
        }
    }
}

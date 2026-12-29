import SunTrackerCore
import SwiftUI

/// A whole year painted as daily twilight/daylight columns with drag-to-scrub day selection.
struct YearStripView: View {
    let place: Place
    let year: Int
    let selected: CalendarDate
    let selectedMinute: Double
    let onSelect: (CalendarDate) -> Void
    let onScrubbingChange: (Bool) -> Void
    var contentColor: Color = .white

    @State private var graph: YearGraph?
    @State private var isScrubbing = false

    private var firstDay: CalendarDate { CalendarDate(year: year, month: 1, day: 1) }
    private var dayCount: Int {
        Int(CalendarDate(year: year + 1, month: 1, day: 1).epochDays - firstDay.epochDays)
    }

    private var seasonDates: [CalendarDate] {
        Seasons.forYear(year).values
            .map { SunCalendar.localDate(epochMillis: $0, zoneId: place.zoneId) }
            .filter { $0.year == year }
    }

    var body: some View {
        let description = SunStrings.formatted("date_year_strip", String(year))
        let stateDesc = SunDateFormat.shortLabelWithYear(selected)
        GeometryReader { geo in
            Canvas { context, size in
                drawStrip(in: &context, size: size)
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        if !isScrubbing {
                            isScrubbing = true
                            onScrubbingChange(true)
                        }
                        pick(x: value.location.x, width: geo.size.width)
                    }
                    .onEnded { _ in
                        isScrubbing = false
                        onScrubbingChange(false)
                    }
            )
        }
        .frame(maxWidth: .infinity)
        .frame(height: 96)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .environment(\.layoutDirection, .leftToRight)
        .task(id: "\(place.key)|\(place.zoneId)|\(year)") {
            let lat = place.point.latitude
            let lon = place.point.longitude
            let zone = place.zoneId
            let y = year
            let computed = await Task.detached(priority: .userInitiated) {
                YearBands.compute(year: y, latitude: lat, longitude: lon, zoneId: zone)
            }.value
            if !Task.isCancelled {
                graph = computed
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(description)
        .accessibilityValue(stateDesc)
        .accessibilityAdjustableAction { dir in
            switch dir {
            case .increment: onSelect(selected.addingDays(1))
            case .decrement: onSelect(selected.addingDays(-1))
            @unknown default: break
            }
        }
        .accessibilityAction(named: SunStrings.localized("date_previous_month")) {
            onSelect(selected.addingMonths(-1))
        }
        .accessibilityAction(named: SunStrings.localized("date_next_month")) {
            onSelect(selected.addingMonths(1))
        }
    }

    private func pick(x: CGFloat, width: CGFloat) {
        guard width > 0 else { return }
        let idx = min(max(Int(Double(x / width) * Double(dayCount)), 0), dayCount - 1)
        let date = firstDay.addingDays(idx)
        if date != selected {
            onSelect(date)
        }
    }

    private func drawStrip(in context: inout GraphicsContext, size: CGSize) {
        let top: CGFloat = 4
        let labelBand: CGFloat = 16
        let bottom = size.height - labelBand
        let bandHeight = bottom - top
        let column = size.width / CGFloat(dayCount)

        func x(_ idx: Int) -> CGFloat { CGFloat(idx) * column }
        func y(_ minute: Double) -> CGFloat { top + CGFloat(minute / minutesPerDay) * bandHeight }

        context.fill(Path(CGRect(x: 0, y: top, width: size.width, height: bandHeight)), with: .color(PhaseColors.night))

        if let g = graph, g.year == year {
            for level in YearBands.levels.indices {
                var path = Path()
                for (i, day) in g.days.enumerated() {
                    let dx = x(i)
                    for r in day.levels[level] {
                        let y0 = y(r.start)
                        let y1 = y(r.end)
                        path.addRect(CGRect(x: dx, y: y0, width: column + 0.6, height: max(0, y1 - y0)))
                    }
                }
                context.fill(path, with: .color(PhaseColors.yearLevelColors[level]))
            }
        }

        // Month dividers & initials
        for month in 1...12 {
            let start = Int(CalendarDate(year: year, month: month, day: 1).epochDays - firstDay.epochDays)
            let nextMonthDate = month == 12 ? CalendarDate(year: year + 1, month: 1, day: 1) : CalendarDate(year: year, month: month + 1, day: 1)
            let end = Int(nextMonthDate.epochDays - firstDay.epochDays)
            if month > 1 {
                var div = Path()
                div.move(to: CGPoint(x: x(start), y: top))
                div.addLine(to: CGPoint(x: x(start), y: bottom))
                context.stroke(div, with: .color(contentColor.opacity(0.18)), lineWidth: 1)
            }
            let midX = (x(start) + x(end)) / 2
            let initial = Text(SunDateFormat.monthInitial(month))
                .font(.system(size: 10))
                .foregroundStyle(contentColor.opacity(0.7))
            context.draw(context.resolve(initial), at: CGPoint(x: midX, y: bottom + 8), anchor: .center)
        }

        // Solstices and equinoxes
        for d in seasonDates {
            let sx = x(d.dayOfYear - 1) + column / 2
            var sPath = Path()
            sPath.move(to: CGPoint(x: sx, y: top))
            sPath.addLine(to: CGPoint(x: sx, y: bottom))
            context.stroke(sPath, with: .color(contentColor.opacity(0.6)), style: StrokeStyle(lineWidth: 1, dash: [3, 3]))
        }

        // Selected day marker & sun dot
        if selected.year == year {
            let sx = x(selected.dayOfYear - 1) + column / 2
            var sel = Path()
            sel.move(to: CGPoint(x: sx, y: top))
            sel.addLine(to: CGPoint(x: sx, y: bottom))
            context.stroke(sel, with: .color(.black.opacity(0.45)), lineWidth: 4)
            context.stroke(sel, with: .color(contentColor), lineWidth: 2)

            let sy = y(clampDouble(selectedMinute, 0, minutesPerDay))
            let knob = Path(ellipseIn: CGRect(x: sx - 6, y: sy - 6, width: 12, height: 12))
            context.fill(knob, with: .color(PhaseColors.sun))
            context.stroke(knob, with: .color(.white), lineWidth: 2)
        }
    }
}

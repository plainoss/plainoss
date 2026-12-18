import SunTrackerCore
import SwiftUI

/// Year Sun Graph card + 13-row Sun Events list + AboutFooter inside the dark Sky details sheet.
struct SkyChartsView: View {
    let state: SunState
    let dayModel: DayModel
    let onSelectDate: (CalendarDate) -> Void
    let onScrub: (Int64) -> Void

    @State private var yearGraph: YearGraph?

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            YearCardView(graph: yearGraph, sun: state, onSelectDate: onSelectDate)

            Text(SunStrings.localized("sky_sun_events_title"))
                .font(.headline)
                .foregroundStyle(SunPaletteColors.panelContent)
                .accessibilityAddTraits(.isHeader)
                .padding(.top, 4)

            EventListView(model: dayModel, sun: state, onScrub: onScrub)

            AboutFooterView()
                .padding(.top, 12)
        }
        .task(id: "\(state.place.key)|\(state.zoneId)|\(state.date.year)") {
            let lat = state.latitude
            let lon = state.longitude
            let zone = state.zoneId
            let year = state.date.year
            let computed = await Task.detached(priority: .userInitiated) {
                YearBands.compute(year: year, latitude: lat, longitude: lon, zoneId: zone)
            }.value
            if !Task.isCancelled {
                yearGraph = computed
            }
        }
    }
}

private struct YearCardView: View {
    let graph: YearGraph?
    let sun: SunState
    let onSelectDate: (CalendarDate) -> Void

    private static let legendItems: [(String.LocalizationValue, Color)] = [
        ("chart_legend_night", PhaseColors.night),
        ("chart_legend_astronomical", PhaseColors.astronomical),
        ("chart_legend_nautical", PhaseColors.nautical),
        ("chart_legend_civil", PhaseColors.blue),
        ("chart_legend_daylight", PhaseColors.day),
    ]

    var body: some View {
        let year = sun.date.year
        let labels = SunStrings.formatLabels
        let subtitle: String = {
            if let g = graph, g.year == year {
                return SunStrings.formatted(
                    "chart_year_subtitle",
                    SunDateFormat.dayMonthLabel(g.shortest.date),
                    SunFormat.duration(g.shortest.dayLengthMillis, labels: labels),
                    SunDateFormat.dayMonthLabel(g.longest.date),
                    SunFormat.duration(g.longest.dayLengthMillis, labels: labels)
                )
            }
            return SunStrings.localized("chart_year_computing")
        }()

        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(SunStrings.formatted("chart_year_title", String(year)))
                    .font(.headline)
                    .foregroundStyle(SunPaletteColors.panelContent)
                    .accessibilityAddTraits(.isHeader)
                Text(subtitle)
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(SunPaletteColors.panelContent.opacity(0.7))
            }

            if let g = graph, g.year == year {
                YearChartCanvasView(graph: g, sun: sun, onSelectDate: onSelectDate)
                    .frame(height: 220)
            } else {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(SunPaletteColors.inkHigh)
                    .frame(height: 220)
                    .overlay {
                        Text(SunStrings.localized("chart_year_calculating"))
                            .font(.subheadline)
                            .foregroundStyle(SunPaletteColors.panelContent.opacity(0.65))
                    }
            }

            // Legend
            FlowHStack(spacing: 12, rowSpacing: 6) {
                ForEach(Array(Self.legendItems.enumerated()), id: \.offset) { _, item in
                    HStack(spacing: 6) {
                        RoundedRectangle(cornerRadius: 3)
                            .fill(item.1)
                            .frame(width: 10, height: 10)
                        Text(SunStrings.localized(item.0))
                            .font(.caption2)
                            .foregroundStyle(SunPaletteColors.panelContent.opacity(0.75))
                    }
                }
            }

            // Season quick-jump chips
            let seasons = Seasons.forYear(year)
            FlowHStack(spacing: 8, rowSpacing: 8) {
                ForEach(Season.allCases, id: \.self) { season in
                    if let ts = seasons[season] {
                        let date = SunCalendar.localDate(epochMillis: ts, zoneId: sun.zoneId)
                        let selected = sun.date == date
                        Button {
                            onSelectDate(date)
                        } label: {
                            Text(SunStrings.formatted("chart_season_chip", SunStrings.seasonName(season), SunDateFormat.dayMonthLabel(date)))
                                .font(.caption.weight(selected ? .semibold : .medium))
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .foregroundStyle(selected ? SunPaletteColors.darkInkOnAmber : SunPaletteColors.panelContent)
                                .background(
                                    selected ? SunPaletteColors.amber : SunPaletteColors.inkHigh,
                                    in: Capsule(style: .continuous)
                                )
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .padding(16)
        .background(SunPaletteColors.inkSurface, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
    }
}

private struct YearChartCanvasView: View {
    let graph: YearGraph
    let sun: SunState
    let onSelectDate: (CalendarDate) -> Void

    private let leftAxis: CGFloat = 30
    private let bottomAxis: CGFloat = 18

    var body: some View {
        let today = SunCalendar.localDate(epochMillis: Int64(Date().timeIntervalSince1970 * 1000.0), zoneId: sun.zoneId)
        let labels = SunStrings.formatLabels
        let desc = SunStrings.formatted(
            "chart_year_description",
            String(graph.year),
            SunDateFormat.dayMonthLabel(graph.shortest.date),
            SunFormat.duration(graph.shortest.dayLengthMillis, labels: labels),
            SunDateFormat.dayMonthLabel(graph.longest.date),
            SunFormat.duration(graph.longest.dayLengthMillis, labels: labels),
            SunDateFormat.shortLabel(sun.date)
        )

        GeometryReader { geo in
            Canvas { context, size in
                let plotLeft = leftAxis
                let plotRight = size.width
                let plotTop: CGFloat = 0
                let plotBottom = size.height - bottomAxis
                let plotW = max(1, plotRight - plotLeft)
                let plotH = max(1, plotBottom - plotTop)
                let n = graph.days.count
                guard n > 0 else { return }
                let colW = plotW / CGFloat(n)

                func xOf(_ idx: Int) -> CGFloat { plotLeft + plotW * CGFloat(idx) / CGFloat(n) }
                func yOf(_ minVal: Double) -> CGFloat { plotTop + plotH * CGFloat(minVal / minutesPerDay) }

                // Night background
                context.fill(Path(CGRect(x: plotLeft, y: plotTop, width: plotW, height: plotH)), with: .color(PhaseColors.night))

                // 4 twilight/daylight level fills
                for level in YearBands.levels.indices {
                    var path = Path()
                    for (i, day) in graph.days.enumerated() {
                        let dx = xOf(i)
                        for r in day.levels[level] {
                            let y0 = yOf(r.start)
                            let y1 = yOf(r.end)
                            path.addRect(CGRect(x: dx, y: y0, width: colW + 0.6, height: max(0, y1 - y0)))
                        }
                    }
                    context.fill(path, with: .color(PhaseColors.yearLevelColors[level]))
                }

                // Hour lines & left labels (00, 06, 12, 18, 24)
                for hour in stride(from: 0, through: 24, by: 6) {
                    let y = yOf(Double(hour * 60))
                    var grid = Path()
                    grid.move(to: CGPoint(x: plotLeft, y: y))
                    grid.addLine(to: CGPoint(x: plotRight, y: y))
                    context.stroke(grid, with: .color(.white.opacity(0.12)), lineWidth: 1)

                    let lbl = context.resolve(
                        Text(String(format: "%02d", hour))
                            .font(.system(size: 10).monospacedDigit())
                            .foregroundStyle(SunPaletteColors.panelContent.opacity(0.65))
                    )
                    let clampedY = min(max(y, 6), plotBottom - 6)
                    context.draw(lbl, at: CGPoint(x: plotLeft - 6, y: clampedY), anchor: .trailing)
                }

                // Month dividers & initials
                let monthStarts = graph.days.enumerated().compactMap { $0.element.date.day == 1 ? $0.offset : nil }
                for (monthIdx, dayIdx) in monthStarts.enumerated() {
                    let x = xOf(dayIdx)
                    if monthIdx > 0 {
                        var div = Path()
                        div.move(to: CGPoint(x: x, y: plotTop))
                        div.addLine(to: CGPoint(x: x, y: plotBottom))
                        context.stroke(div, with: .color(.white.opacity(0.12)), lineWidth: 1)
                    }
                    let nextIdx = (monthIdx + 1 < monthStarts.count) ? monthStarts[monthIdx + 1] : n
                    let midX = (x + xOf(nextIdx)) / 2
                    let lbl = context.resolve(
                        Text(SunDateFormat.monthInitial(monthIdx + 1))
                            .font(.system(size: 10))
                            .foregroundStyle(SunPaletteColors.panelContent.opacity(0.65))
                    )
                    context.draw(lbl, at: CGPoint(x: midX, y: plotBottom + 10), anchor: .center)
                }

                // Today dashed vertical line
                if today.year == graph.year {
                    let tx = xOf(today.dayOfYear - 1) + colW / 2
                    var tLine = Path()
                    tLine.move(to: CGPoint(x: tx, y: plotTop))
                    tLine.addLine(to: CGPoint(x: tx, y: plotBottom))
                    context.stroke(tLine, with: .color(.white.opacity(0.7)), style: StrokeStyle(lineWidth: 1, dash: [3, 3]))
                }

                // Selected date & time marker
                if sun.date.year == graph.year {
                    let sx = xOf(sun.date.dayOfYear - 1) + colW / 2
                    let sy = yOf(DayClock(date: sun.date, zoneId: sun.zoneId).minuteOf(sun.epochMillis))
                    var sLine = Path()
                    sLine.move(to: CGPoint(x: sx, y: plotTop))
                    sLine.addLine(to: CGPoint(x: sx, y: plotBottom))
                    context.stroke(sLine, with: .color(SunPaletteColors.amber), lineWidth: 2)

                    let dot = Path(ellipseIn: CGRect(x: sx - 6, y: sy - 6, width: 12, height: 12))
                    context.fill(dot, with: .color(PhaseColors.sun))
                    context.stroke(dot, with: .color(.white), lineWidth: 2)
                }
            }
            .contentShape(Rectangle())
            .onTapGesture { location in
                let plotW = Double(geo.size.width - leftAxis)
                let idx = graph.dayIndexAt(x: Double(location.x - leftAxis), width: plotW)
                let date = graph.days[idx].date
                if date != sun.date { onSelectDate(date) }
            }
            .simultaneousGesture(
                DragGesture(minimumDistance: 10)
                    .onChanged { value in
                        guard abs(value.translation.width) > abs(value.translation.height) * 1.1 else { return }
                        let plotW = Double(geo.size.width - leftAxis)
                        let idx = graph.dayIndexAt(x: Double(value.location.x - leftAxis), width: plotW)
                        let date = graph.days[idx].date
                        if date != sun.date { onSelectDate(date) }
                    }
            )
        }
        .environment(\.layoutDirection, .leftToRight)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(desc)
    }
}

private struct EventListView: View {
    let model: DayModel
    let sun: SunState
    let onScrub: (Int64) -> Void

    var body: some View {
        let nextIdx = EventRows.nextIndex(rows: model.rows, epochMillis: sun.epochMillis)
        VStack(spacing: 2) {
            ForEach(Array(model.rows.enumerated()), id: \.element.id) { index, row in
                let isNext = index == nextIdx
                let isPast = row.timeMillis.map { $0 <= sun.epochMillis } ?? false
                let relative = (isNext && row.timeMillis != nil)
                    ? SunStrings.relativeLabel(deltaMillis: row.timeMillis! - sun.epochMillis)
                    : nil
                let isFirst = index == 0
                let isLast = index == model.rows.count - 1
                let radii = RectangleCornerRadii(
                    topLeading: isFirst ? 22 : 6,
                    bottomLeading: isLast ? 22 : 6,
                    bottomTrailing: isLast ? 22 : 6,
                    topTrailing: isFirst ? 22 : 6
                )
                EventRowView(
                    row: row,
                    zoneId: model.place.zoneId,
                    isNext: isNext,
                    isPast: isPast,
                    relative: relative,
                    onTap: {
                        if let t = row.timeMillis { onScrub(t) }
                    }
                )
                .clipShape(UnevenRoundedRectangle(cornerRadii: radii, style: .continuous))
            }
        }
    }
}

private struct EventRowView: View {
    let row: EventRow
    let zoneId: String
    let isNext: Bool
    let isPast: Bool
    let relative: String?
    let onTap: () -> Void

    var body: some View {
        let swatch = row.event.map(PhaseColors.ofEvent) ?? PhaseColors.sun
        let timeText = row.timeMillis.map { SunCalendar.formatTime(epochMillis: $0, zoneId: zoneId) } ?? "—"
        let name = SunStrings.eventRowName(row)
        let detail = SunStrings.eventDetail(row.detail)

        Button(action: onTap) {
            HStack(spacing: 14) {
                Circle()
                    .fill(swatch)
                    .overlay(Circle().strokeBorder(.white.opacity(0.18), lineWidth: 1))
                    .frame(width: 14, height: 14)

                VStack(alignment: .leading, spacing: 2) {
                    Text(name)
                        .font(.body.weight(isNext ? .semibold : .regular))
                        .foregroundStyle(SunPaletteColors.panelContent)
                    Text(detail)
                        .font(.caption)
                        .foregroundStyle(SunPaletteColors.panelContent.opacity(0.68))
                }

                Spacer(minLength: 8)

                VStack(alignment: .trailing, spacing: 2) {
                    Text(timeText)
                        .font(.body.weight(.semibold).monospacedDigit())
                        .foregroundStyle(isNext ? Color(hex: 0xFFDDB0) : SunPaletteColors.panelContent)
                    if let relative {
                        Text(relative)
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(SunPaletteColors.amber)
                    }
                }
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
            .frame(minHeight: 60)
            .background(isNext ? Color(hex: 0x5A3A00) : SunPaletteColors.inkSurface)
            .opacity(isPast ? 0.55 : 1.0)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(row.timeMillis == nil)
        .accessibilityElement(children: .combine)
        .accessibilityHint(row.timeMillis != nil ? SunStrings.formatted("chart_event_show_on_dial", name) : "")
    }
}

/// Lightweight wrapping horizontal layout for legend items, chips, and compact readouts.
struct FlowHStack: Layout {
    var spacing: CGFloat = 8
    var rowSpacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxW = proposal.width ?? .infinity
        let childProposal = ProposedViewSize(width: maxW.isFinite ? maxW : nil, height: nil)
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowH: CGFloat = 0
        var usedW: CGFloat = 0
        for sub in subviews {
            let sz = sub.sizeThatFits(childProposal)
            if x > 0 && x + sz.width > maxW {
                x = 0
                y += rowH + rowSpacing
                rowH = 0
            }
            usedW = max(usedW, x + sz.width)
            x += sz.width + spacing
            rowH = max(rowH, sz.height)
        }
        return CGSize(width: min(usedW, maxW), height: y + rowH)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let childProposal = ProposedViewSize(width: bounds.width, height: nil)
        var x = bounds.minX
        var y = bounds.minY
        var rowH: CGFloat = 0
        for sub in subviews {
            let sz = sub.sizeThatFits(childProposal)
            if x > bounds.minX && x + sz.width > bounds.maxX {
                x = bounds.minX
                y += rowH + rowSpacing
                rowH = 0
            }
            sub.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(sz))
            x += sz.width + spacing
            rowH = max(rowH, sz.height)
        }
    }
}

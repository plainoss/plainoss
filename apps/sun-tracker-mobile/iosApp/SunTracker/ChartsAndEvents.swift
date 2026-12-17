import PlainOssUI
import SunTrackerShared
import SwiftUI

/// Wrapping horizontal layout for season and preset chips so labels never clip off the trailing edge.
struct FlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxWidth = proposal.width ?? .infinity
        var rowWidth: CGFloat = 0
        var rowHeight: CGFloat = 0
        var totalHeight: CGFloat = 0
        var totalWidth: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if rowWidth > 0 && rowWidth + spacing + size.width > maxWidth {
                totalHeight += rowHeight + spacing
                totalWidth = max(totalWidth, rowWidth)
                rowWidth = size.width
                rowHeight = size.height
            } else {
                rowWidth = rowWidth > 0 ? rowWidth + spacing + size.width : size.width
                rowHeight = max(rowHeight, size.height)
            }
        }
        totalHeight += rowHeight
        totalWidth = max(totalWidth, rowWidth)
        return CGSize(width: proposal.width ?? totalWidth, height: totalHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        var y = bounds.minY
        var rowHeight: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if x > bounds.minX && x + size.width > bounds.maxX {
                x = bounds.minX
                y += rowHeight + spacing
                rowHeight = 0
            }
            subview.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
    }
}

struct YearCardView: View {
    let sun: SunState
    let onSelectDate: (LocalDate) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.plainReduceMotion) private var reduceMotion
    @ScaledMetric(relativeTo: .caption2) private var scaledLabelSize: CGFloat = 11
    @State private var graph: YearGraph?

    init(
        sun: SunState,
        precomputedGraph: YearGraph? = nil,
        onSelectDate: @escaping (LocalDate) -> Void
    ) {
        self.sun = sun
        self.onSelectDate = onSelectDate
        self._graph = State(initialValue: precomputedGraph)
    }

    private var year: Int32 { sun.date.year }

    private var subtitle: String {
        guard let graph else {
            return SunStrings.localized("chart_year_computing")
        }
        return SunStrings.formatted(
            "chart_year_subtitle",
            DateFormatter.shared.dayMonthLabel(date: graph.shortest.date),
            SunStrings.bidiIsolate(Format.shared.duration(millis: graph.shortest.dayLengthMillis)),
            DateFormatter.shared.dayMonthLabel(date: graph.longest.date),
            SunStrings.bidiIsolate(Format.shared.duration(millis: graph.longest.dayLengthMillis))
        )
    }

    private var cardSurface: Color {
        colorScheme == .dark ? SunThemeColors.inkSurface : Color.white
    }

    private var chipSurface: Color {
        colorScheme == .dark ? SunThemeColors.inkContainer : Color(red: 0xEE / 255, green: 0xEF / 255, blue: 0xF6 / 255)
    }

    private var primaryText: Color {
        colorScheme == .dark ? .white : SunThemeColors.dayInk
    }

    private var secondaryText: Color {
        primaryText.opacity(0.72)
    }

    var body: some View {
        let chartHeight = max(230, 196 + scaledLabelSize * 3.1)

        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 4) {
                Text(SunStrings.formatted("chart_year_title", String(year)))
                    .font(.headline)
                    .foregroundStyle(primaryText)
                    .accessibilityAddTraits(.isHeader)
                Text(subtitle)
                    .font(.subheadline)
                    .foregroundStyle(secondaryText)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if let graph {
                YearGraphCanvas(
                    graph: graph,
                    sun: sun,
                    labelColor: secondaryText,
                    accentColor: colorScheme == .dark ? SunThemeColors.amber : SunThemeColors.amberDeep,
                    scaledLabelSize: scaledLabelSize,
                    onSelectDate: onSelectDate
                )
                .frame(height: chartHeight)
                .transition(reduceMotion ? .identity : .opacity)
            } else {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(chipSurface)
                    .frame(height: chartHeight)
                    .overlay {
                        Text(SunStrings.localized("chart_year_calculating"))
                            .font(.subheadline)
                            .foregroundStyle(secondaryText)
                    }
            }

            legendView
            seasonChipsView
        }
        .padding(18)
        .background(
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .fill(cardSurface)
        )
        .task(id: "\(sun.place.key)-\(sun.zoneId)-\(year)") {
            let lat = sun.latitude
            let lon = sun.longitude
            let zone = sun.zoneId
            let y = year
            let computed = await Task.detached(priority: .userInitiated) {
                YearBands.shared.compute(year: y, latitude: lat, longitude: lon, zoneId: zone)
            }.value
            if !Task.isCancelled {
                if reduceMotion {
                    graph = computed
                } else {
                    withAnimation(.easeInOut(duration: 0.35)) {
                        graph = computed
                    }
                }
            }
        }
    }

    private var legendView: some View {
        let items: [(String.LocalizationValue, Color)] = [
            ("chart_legend_night", PhasePalette.night),
            ("chart_legend_astronomical", PhasePalette.astronomical),
            ("chart_legend_nautical", PhasePalette.nautical),
            ("chart_legend_civil", PhasePalette.blue),
            ("chart_legend_daylight", PhasePalette.day),
        ]
        let borderColor = colorScheme == .dark ? Color.white.opacity(0.32) : Color.black.opacity(0.22)
        return LazyVGrid(columns: [GridItem(.adaptive(minimum: 110), alignment: .leading)], alignment: .leading, spacing: 8) {
            ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                HStack(spacing: 6) {
                    RoundedRectangle(cornerRadius: 3, style: .continuous)
                        .fill(item.1)
                        .overlay(
                            RoundedRectangle(cornerRadius: 3, style: .continuous)
                                .strokeBorder(borderColor, lineWidth: 1)
                        )
                        .frame(width: 10, height: 10)
                    Text(SunStrings.localized(item.0))
                        .font(.caption)
                        .foregroundStyle(secondaryText)
                }
            }
        }
    }

    private var seasonChipsView: some View {
        let seasons = Seasons.shared.forYear(year: year)
            .sorted { $0.value.int64Value < $1.value.int64Value }
        let selectedBg = colorScheme == .dark ? PhasePalette.sun : SunThemeColors.amberDeep
        let selectedFg = colorScheme == .dark ? SunThemeColors.amberTextOnSun : Color.white
        return FlowLayout(spacing: 8) {
            ForEach(seasons, id: \.key) { season, millis in
                let date = SunCalendar.shared.localDate(epochMillis: millis.int64Value, zoneId: sun.zoneId)
                let selected = sun.date == date
                Button {
                    onSelectDate(date)
                } label: {
                    Text(
                        SunStrings.formatted(
                            "chart_season_chip",
                            SunStrings.seasonName(season),
                            DateFormatter.shared.dayMonthLabel(date: date)
                        )
                    )
                    .font(.caption.weight(.medium))
                    .foregroundStyle(selected ? selectedFg : primaryText.opacity(0.9))
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(
                        Capsule(style: .continuous)
                            .fill(selected ? selectedBg : chipSurface)
                    )
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
    }
}

private struct YearGraphCanvas: View {
    let graph: YearGraph
    let sun: SunState
    let labelColor: Color
    let accentColor: Color
    let scaledLabelSize: CGFloat
    let onSelectDate: (LocalDate) -> Void

    @Environment(\.locale) private var locale

    var body: some View {
        let today = SunCalendar.shared.localDate(
            epochMillis: Int64(Date().timeIntervalSince1970 * 1000.0),
            zoneId: sun.zoneId
        )
        GeometryReader { geo in
            let leftMargin = max(30, scaledLabelSize * 2.8)
            let bottomMargin = max(18, scaledLabelSize * 1.7)
            ZStack {
                YearGraphBackdropView(
                    graph: graph,
                    today: today,
                    labelColor: labelColor,
                    leftMargin: leftMargin,
                    bottomMargin: bottomMargin,
                    scaledLabelSize: scaledLabelSize,
                    locale: locale,
                    localeIdentifier: Locale.current.identifier
                )
                .equatable()

                Canvas { context, size in
                    let chartW = max(1, size.width - leftMargin)
                    let chartH = max(1, size.height - bottomMargin)
                    let n = max(graph.days.count, 1)
                    let colW = chartW / CGFloat(n)

                    let sx = leftMargin + chartW * CGFloat(Int(sun.date.dayOfYear) - 1) / CGFloat(n) + colW / 2
                    let clock = DayClock(date: sun.date, zoneId: sun.zoneId)
                    let sy = chartH * CGFloat(clock.minuteOf(epochMillis: sun.epochMillis) / DayClockKt.MINUTES_PER_DAY)

                    var selLine = Path()
                    selLine.move(to: CGPoint(x: sx, y: 0))
                    selLine.addLine(to: CGPoint(x: sx, y: chartH))
                    context.stroke(selLine, with: .color(accentColor), lineWidth: 2)

                    let dotRect = CGRect(x: sx - 6, y: sy - 6, width: 12, height: 12)
                    context.fill(Path(ellipseIn: dotRect), with: .color(PhasePalette.sun))
                    context.stroke(Path(ellipseIn: dotRect), with: .color(.white), lineWidth: 2)
                }
                .allowsHitTesting(false)
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        let chartW = Float(max(1, geo.size.width - leftMargin))
                        let idx = Int(graph.dayIndexAt(x: Float(value.location.x - leftMargin), width: chartW))
                        if idx >= 0 && idx < graph.days.count {
                            let picked = graph.days[idx].date
                            if picked != sun.date {
                                onSelectDate(picked)
                            }
                        }
                    }
            )
        }
    }
}

private struct YearGraphBackdropView: View, Equatable {
    let graph: YearGraph
    let today: LocalDate
    let labelColor: Color
    let leftMargin: CGFloat
    let bottomMargin: CGFloat
    let scaledLabelSize: CGFloat
    let locale: Locale
    let localeIdentifier: String

    private let levelColors: [Color] = [
        PhasePalette.astronomical,
        PhasePalette.nautical,
        PhasePalette.blue,
        PhasePalette.day,
    ]

    static func == (lhs: YearGraphBackdropView, rhs: YearGraphBackdropView) -> Bool {
        lhs.graph === rhs.graph &&
            lhs.today == rhs.today &&
            lhs.labelColor == rhs.labelColor &&
            lhs.leftMargin == rhs.leftMargin &&
            lhs.bottomMargin == rhs.bottomMargin &&
            lhs.scaledLabelSize == rhs.scaledLabelSize &&
            lhs.locale == rhs.locale &&
            lhs.localeIdentifier == rhs.localeIdentifier
    }

    var body: some View {
        Canvas { context, size in
            let chartW = max(1, size.width - leftMargin)
            let chartH = max(1, size.height - bottomMargin)
            let n = max(graph.days.count, 1)
            let colW = chartW / CGFloat(n)

            func xOf(_ dayIndex: Int) -> CGFloat { leftMargin + chartW * CGFloat(dayIndex) / CGFloat(n) }
            func yOf(_ minute: Float) -> CGFloat { chartH * CGFloat(minute / DayClockKt.MINUTES_PER_DAY) }

            context.fill(Path(CGRect(x: leftMargin, y: 0, width: chartW, height: chartH)), with: .color(PhasePalette.night))

            for levelIdx in 0..<YearBands.shared.levels.count {
                var path = Path()
                for (i, day) in graph.days.enumerated() {
                    for range in day.levels[levelIdx] {
                        let x = xOf(i)
                        let y1 = yOf(range.start)
                        let y2 = yOf(range.end)
                        path.addRect(CGRect(x: x, y: y1, width: colW + 0.6, height: max(0.5, y2 - y1)))
                    }
                }
                context.fill(path, with: .color(levelColors[levelIdx]))
            }

            // Hour lines and labels (00, 06, 12, 18, 24)
            for hour in stride(from: 0, through: 24, by: 6) {
                let y = yOf(Float(hour) * 60)
                var line = Path()
                line.move(to: CGPoint(x: leftMargin, y: y))
                line.addLine(to: CGPoint(x: size.width, y: y))
                context.stroke(line, with: .color(.white.opacity(0.12)), lineWidth: 1)

                let clampedY = min(max(y, scaledLabelSize * 0.55), chartH - scaledLabelSize * 0.55)
                context.draw(
                    Text(String(format: "%02d", hour))
                        .font(.caption2.monospacedDigit())
                        .foregroundColor(labelColor),
                    at: CGPoint(x: leftMargin - 6, y: clampedY),
                    anchor: .trailing
                )
            }

            // Month dividers and initials
            let monthStarts = graph.days.enumerated().compactMap { idx, day in
                day.date.dayOfMonth == 1 ? idx : nil
            }
            for (m, startIdx) in monthStarts.enumerated() {
                let x = xOf(startIdx)
                if m > 0 {
                    var div = Path()
                    div.move(to: CGPoint(x: x, y: 0))
                    div.addLine(to: CGPoint(x: x, y: chartH))
                    context.stroke(div, with: .color(.white.opacity(0.12)), lineWidth: 1)
                }
                let nextIdx = (m + 1 < monthStarts.count) ? monthStarts[m + 1] : n
                let midX = (x + xOf(nextIdx)) / 2
                let initial = DateFormatter.shared.monthInitial(month: Int32(m + 1))
                context.draw(
                    Text(initial).font(.caption2).foregroundColor(labelColor),
                    at: CGPoint(x: midX, y: chartH + bottomMargin / 2),
                    anchor: .center
                )
            }

            // Today dashed marker
            if today.year == graph.year {
                let tx = xOf(Int(today.dayOfYear) - 1) + colW / 2
                var line = Path()
                line.move(to: CGPoint(x: tx, y: 0))
                line.addLine(to: CGPoint(x: tx, y: chartH))
                context.stroke(line, with: .color(.white.opacity(0.7)), style: StrokeStyle(lineWidth: 1, dash: [3, 3]))
            }
        }
    }
}

struct EventListView: View {
    let model: DayModel
    let sun: SunState
    let onScrub: (Int64) -> Void

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let nextIdx = Int(EventRows.shared.nextIndex(rows: model.rows, epochMillis: sun.epochMillis))
        let isDark = colorScheme == .dark
        let rowSurface = isDark ? SunThemeColors.inkSurface : Color.white
        let primaryText: Color = isDark ? .white : SunThemeColors.dayInk
        let secondaryText = primaryText.opacity(0.68)
        let accentColor = isDark ? SunThemeColors.amber : SunThemeColors.amberDeep
        let nextFill = isDark ? SunThemeColors.amber.opacity(0.18) : SunThemeColors.amber.opacity(0.22)
        let swatchBorder = isDark ? Color.white.opacity(0.18) : Color.black.opacity(0.16)

        VStack(spacing: 2) {
            ForEach(Array(model.rows.enumerated()), id: \.element.key) { index, row in
                let isFirst = index == 0
                let isLast = index == model.rows.count - 1
                let isNext = index == nextIdx
                let rowMillis = row.timeMillis?.int64Value
                let isPast = rowMillis.map { $0 <= sun.epochMillis } ?? false
                let relative = (isNext && rowMillis != nil)
                    ? SunStrings.relativeEventLabel(deltaMillis: rowMillis! - sun.epochMillis)
                    : nil
                let swatch = row.event.map { PhasePalette.ofEvent($0) } ?? PhasePalette.sun
                let timeString = rowMillis.map { SunCalendar.shared.formatTime(epochMillis: $0, zoneId: model.place.zoneId) } ?? "—"

                let shape = UnevenRoundedRectangle(
                    topLeadingRadius: isFirst ? 22 : 6,
                    bottomLeadingRadius: isLast ? 22 : 6,
                    bottomTrailingRadius: isLast ? 22 : 6,
                    topTrailingRadius: isFirst ? 22 : 6,
                    style: .continuous
                )

                Button {
                    if let t = rowMillis {
                        onScrub(t)
                    }
                } label: {
                    HStack(spacing: 14) {
                        Circle()
                            .fill(swatch)
                            .overlay(Circle().strokeBorder(swatchBorder, lineWidth: 1))
                            .frame(width: 14, height: 14)

                        VStack(alignment: .leading, spacing: 2) {
                            Text(SunStrings.eventRowName(row))
                                .font(.body.weight(isNext ? .semibold : .regular))
                                .foregroundStyle(primaryText)
                            Text(SunStrings.eventDetailText(row.detail))
                                .font(.caption)
                                .foregroundStyle(secondaryText)
                        }

                        Spacer(minLength: 10)

                        VStack(alignment: .trailing, spacing: 2) {
                            Text(timeString)
                                .font(.body.weight(.medium).monospacedDigit())
                                .foregroundStyle(isNext ? accentColor : primaryText)
                            if let relative {
                                Text(relative)
                                    .font(.caption.weight(.medium))
                                    .foregroundStyle(accentColor)
                            }
                        }
                    }
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .frame(minHeight: 62)
                    .background(shape.fill(isNext ? nextFill : rowSurface))
                    .opacity(isPast ? 0.55 : 1.0)
                }
                .buttonStyle(.plain)
                .disabled(rowMillis == nil)
            }
        }
    }
}

struct AboutFooterView: View {
    @Environment(\.colorScheme) private var colorScheme
    private let privacyURL = URL(string: "https://github.com/plainoss/plainoss/blob/main/docs/sun-tracker-privacy.md")!
    private let sourceURL = URL(string: "https://github.com/plainoss/plainoss/tree/main/apps/sun-tracker-mobile")!
    private let issuesURL = URL(string: "https://github.com/plainoss/plainoss/issues")!

    private var appName: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String
            ?? Bundle.main.object(forInfoDictionaryKey: "CFBundleName") as? String
            ?? "Sun Tracker"
    }

    private var versionName: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0.1.0"
    }

    var body: some View {
        let isDark = colorScheme == .dark
        let primaryText: Color = isDark ? .white : SunThemeColors.dayInk
        let accentColor = isDark ? SunThemeColors.amber : SunThemeColors.amberDeep

        VStack(alignment: .leading, spacing: 8) {
            Divider()
                .overlay(primaryText.opacity(0.16))

            Text(SunStrings.formatted("about_version", appName, versionName))
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(primaryText)

            Text(SunStrings.localized("about_summary"))
                .font(.caption)
                .foregroundStyle(primaryText.opacity(0.72))

            Text(SunStrings.localized("about_credits"))
                .font(.caption)
                .foregroundStyle(primaryText.opacity(0.72))

            FlowLayout(spacing: 14) {
                Link(SunStrings.localized("about_privacy_policy"), destination: privacyURL)
                Link(SunStrings.localized("about_source_code"), destination: sourceURL)
                Link(SunStrings.localized("about_report_issue"), destination: issuesURL)
            }
            .font(.caption.weight(.semibold))
            .foregroundStyle(accentColor)
            .padding(.top, 4)
        }
        .padding(.top, 12)
    }
}

import PlainOssUI
import SpeedometerShared
import SwiftUI

struct HistoryView: View {
    let trips: [StoredTrip]?
    let unit: SpeedUnit
    let saveHistory: Bool
    let onRefresh: () -> Void
    let onOpen: (String) -> Void
    let onDeleteAll: () -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @State private var confirmAll = false

    var body: some View {
        let list = trips ?? []
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)

        VStack(spacing: 8) {
            if confirmAll && !list.isEmpty {
                ConfirmCardView(
                    title: SpeedStrings.pluralCount("history_delete_all_title", count: list.count),
                    confirmLabel: SpeedStrings.localized("history_delete_all"),
                    onKeep: { confirmAll = false },
                    onConfirm: {
                        confirmAll = false
                        onDeleteAll()
                    }
                )
                .padding(.horizontal, 18)
                .padding(.top, 8)
            }

            if !saveHistory {
                Text(SpeedStrings.localized("history_off"))
                    .font(.footnote)
                    .foregroundStyle(colors.amber)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(12)
                    .background(colors.amber.opacity(0.10), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .padding(.horizontal, 18)
            }

            if trips == nil {
                Spacer()
            } else if list.isEmpty {
                emptyHistoryView
            } else {
                List {
                    ForEach(list, id: \.id) { trip in
                        Button {
                            onOpen(trip.id)
                        } label: {
                            HistoryRowView(trip: trip, unit: unit, formatter: formatter)
                        }
                        .buttonStyle(.plain)
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                        .listRowInsets(EdgeInsets(top: 4, leading: 18, bottom: 4, trailing: 18))
                    }
                }
                .listStyle(.plain)
                .scrollContentBackground(.hidden)
            }
        }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle(SpeedStrings.localized("history_title"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !list.isEmpty && !confirmAll {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(SpeedStrings.localized("history_delete_all")) {
                        confirmAll = true
                    }
                    .foregroundStyle(colors.muted)
                }
            }
        }
        .onAppear(perform: onRefresh)
    }

    private var emptyHistoryView: some View {
        VStack(spacing: 10) {
            Spacer()
            Canvas { ctx, size in
                let w = size.width
                let h = size.height
                var p = Path()
                p.move(to: CGPoint(x: 0, y: h * 0.85))
                p.addCurve(to: CGPoint(x: w * 0.55, y: h * 0.3), control1: CGPoint(x: w * 0.3, y: h * 0.85), control2: CGPoint(x: w * 0.35, y: h * 0.25))
                p.addCurve(to: CGPoint(x: w, y: h * 0.55), control1: CGPoint(x: w * 0.75, y: h * 0.35), control2: CGPoint(x: w * 0.8, y: h * 0.6))
                ctx.stroke(p, with: .color(colors.surface3), style: StrokeStyle(lineWidth: 3, lineCap: .round))
                var base = Path()
                base.move(to: CGPoint(x: 0, y: h - 1))
                base.addLine(to: CGPoint(x: w, y: h - 1))
                ctx.stroke(base, with: .color(colors.line), lineWidth: 1)
            }
            .frame(width: 120, height: 56)

            Text(SpeedStrings.localized("history_empty_title"))
                .font(.title3.weight(.semibold))
                .foregroundStyle(colors.ink)
            Text(SpeedStrings.localized("history_empty_body"))
                .font(.subheadline)
                .foregroundStyle(colors.muted)
                .multilineTextAlignment(.center)
            Spacer()
        }
        .padding(32)
    }
}

private struct HistoryRowView: View {
    let trip: StoredTrip
    let unit: SpeedUnit
    let formatter: SpeedFormatHelper
    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale

    var body: some View {
        let s = trip.summary
        let over = !s.overLimit.isEmpty || (s.limitMps.map { s.maxMps > $0.doubleValue } ?? false)
        let date = formatter.dayTime(s.startEpochMs)
        let dist = formatter.distance(s.distanceM, unit: unit.distanceUnit)
        let dur = formatter.shortDuration(s.durationMs)

        HStack(spacing: 12) {
            MiniSpeedChartView(trip: s, unit: unit)
                .frame(width: 64, height: 36)

            VStack(alignment: .leading, spacing: 2) {
                Text(date)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(colors.ink)
                    .lineLimit(1)
                Text(SpeedStrings.formatted("history_row", dist, dur))
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(colors.muted)
                    .lineLimit(1)
            }

            Spacer(minLength: 4)

            VStack(alignment: .trailing, spacing: 1) {
                HStack(spacing: 4) {
                    if over {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.caption)
                            .foregroundStyle(colors.red)
                    }
                    Text(formatter.int(Int(unit.display(mps: s.maxMps))))
                        .font(SpeedTypography.numeral(size: 22, weight: .bold))
                        .foregroundStyle(over ? colors.red : colors.ink)
                }
                Text(SpeedStrings.formatted("history_max_label", formatter.speedSymbol(unit)))
                    .font(SpeedTypography.label(size: 10, weight: .semibold))
                    .foregroundStyle(colors.muted)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(colors.surface1, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

struct TripSummaryView: View {
    let finished: FinishedTrip
    let unit: SpeedUnit
    let saveHistory: Bool
    let onSave: () -> Void
    let onDiscard: () -> Void
    let onDone: () -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @State private var confirm = false

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let trip = finished.summary
        let saved = finished.savedId != nil
        let suggestDiscard = !saved && saveHistory && trip.isTrivial

        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text(
                    saved
                    ? SpeedStrings.formatted("trip_date_time", formatter.span(trip), SpeedStrings.localized("summary_saved"))
                    : formatter.span(trip)
                )
                .font(.caption)
                .foregroundStyle(colors.muted)

                if suggestDiscard {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(SpeedStrings.localized("summary_trivial_title"))
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(colors.amber)
                        Text(SpeedStrings.localized("summary_trivial_body"))
                            .font(.caption)
                            .foregroundStyle(colors.ink.opacity(0.85))
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(14)
                    .background(colors.amber.opacity(0.10), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                }

                TripReportView(trip: trip, unit: unit)

                if confirm {
                    ConfirmCardView(
                        title: SpeedStrings.localized(saved ? "summary_delete_title" : "summary_discard_title"),
                        confirmLabel: SpeedStrings.localized(saved ? "summary_delete" : "summary_discard"),
                        onKeep: { confirm = false },
                        onConfirm: onDiscard
                    )
                } else if saved {
                    HStack(spacing: 10) {
                        TripButtonView(title: SpeedStrings.localized("summary_delete"), kind: .tonal) { confirm = true }
                        TripButtonView(title: SpeedStrings.localized("action_done"), kind: .primary, action: onDone)
                    }
                } else if !saveHistory {
                    Text(SpeedStrings.localized("summary_history_off"))
                        .font(.subheadline)
                        .foregroundStyle(colors.muted)
                    TripButtonView(title: SpeedStrings.localized("action_done"), kind: .primary, action: onDone)
                } else if suggestDiscard {
                    HStack(spacing: 10) {
                        TripButtonView(title: SpeedStrings.localized("summary_save"), kind: .tonal, action: onSave)
                        TripButtonView(title: SpeedStrings.localized("summary_discard"), kind: .primary) { confirm = true }
                    }
                } else {
                    HStack(spacing: 10) {
                        TripButtonView(title: SpeedStrings.localized("summary_discard"), kind: .tonal) { confirm = true }
                        TripButtonView(title: SpeedStrings.localized("summary_save"), kind: .primary, action: onSave)
                    }
                }

                if saveHistory || saved {
                    OnDeviceNoteView()
                        .padding(.top, 8)
                }
            }
            .padding(18)
            .readableWidth()
        }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle(SpeedStrings.localized(saved ? "summary_title" : "summary_title_new"))
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct TripDetailView: View {
    let tripId: String
    let trips: [StoredTrip]?
    let unit: SpeedUnit
    let onRefresh: () -> Void
    let onDelete: (String) -> Void
    let onBack: () -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @State private var confirm = false

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let trip = trips?.first { $0.id == tripId }

        ScrollView {
            if let trip {
                VStack(alignment: .leading, spacing: 12) {
                    Text(formatter.span(trip.summary))
                        .font(.caption)
                        .foregroundStyle(colors.muted)

                    TripReportView(trip: trip.summary, unit: unit)

                    if confirm {
                        ConfirmCardView(
                            title: SpeedStrings.localized("summary_delete_title"),
                            confirmLabel: SpeedStrings.localized("summary_delete"),
                            onKeep: { confirm = false },
                            onConfirm: {
                                onDelete(trip.id)
                                onBack()
                            }
                        )
                    } else {
                        HStack(spacing: 10) {
                            TripButtonView(title: SpeedStrings.localized("summary_delete"), kind: .tonal) { confirm = true }
                            TripButtonView(title: SpeedStrings.localized("action_done"), kind: .primary, action: onBack)
                        }
                    }

                    OnDeviceNoteView()
                        .padding(.top, 8)
                }
                .padding(18)
                .readableWidth()
            } else if trips != nil {
                Text(SpeedStrings.localized("trip_not_found"))
                    .foregroundStyle(colors.muted)
                    .padding(18)
            }
        }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle(SpeedStrings.localized("summary_title"))
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            if trips == nil { onRefresh() }
        }
    }
}

struct TripReportView: View {
    let trip: TripSummary
    let unit: SpeedUnit

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let sym = formatter.speedSymbol(unit)

        VStack(alignment: .leading, spacing: 10) {
            SpeedChartView(trip: trip, unit: unit)
                .frame(height: 210)
                .padding(8)
                .background(colors.surface1, in: RoundedRectangle(cornerRadius: 18, style: .continuous))

            HStack(spacing: 14) {
                LegendSwatch(color: colors.amber, label: SpeedStrings.localized("chart_legend_speed"), dashed: false)
                LegendSwatch(color: colors.amber.opacity(0.35), label: SpeedStrings.localized("chart_legend_range"), dashed: false)
                if !trip.overLimit.isEmpty {
                    LegendSwatch(color: colors.red.opacity(0.7), label: SpeedStrings.localized("chart_legend_over"), dashed: false)
                }
                if trip.limitMps != nil {
                    LegendSwatch(color: colors.muted, label: SpeedStrings.localized("chart_legend_limit"), dashed: true)
                }
            }
            .padding(.horizontal, 4)

            Grid(horizontalSpacing: 8, verticalSpacing: 8) {
                GridRow {
                    StatTileView(
                        label: SpeedStrings.localized("summary_distance"),
                        value: formatter.distanceNumber(trip.distanceM, unit: unit.distanceUnit),
                        unit: formatter.distanceSymbol(unit.distanceUnit)
                    )
                    StatTileView(
                        label: SpeedStrings.localized("summary_duration"),
                        value: formatter.duration(trip.durationMs),
                        unit: nil
                    )
                }
                GridRow {
                    StatTileView(
                        label: SpeedStrings.localized("summary_moving"),
                        value: formatter.duration(trip.movingMs),
                        unit: nil
                    )
                    StatTileView(
                        label: SpeedStrings.localized("summary_average"),
                        value: trip.avgMps.map { formatter.int(Int(unit.display(mps: $0.doubleValue))) } ?? SpeedFormat.companion.BLANK,
                        unit: sym
                    )
                }
                GridRow {
                    StatTileView(
                        label: SpeedStrings.localized("summary_max"),
                        value: formatter.int(Int(unit.display(mps: trip.maxMps))),
                        unit: sym
                    )
                    let low = trip.altMinM?.doubleValue
                    let high = trip.altMaxM?.doubleValue
                    let length = unit.altitudeUnit
                    let altVal: String = {
                        if let low, let high {
                            return SpeedStrings.formatted(
                                "summary_altitude_range",
                                formatter.int(Int(Units.shared.altitude(meters: low, unit: length))),
                                formatter.int(Int(Units.shared.altitude(meters: high, unit: length))),
                                formatter.lengthSymbol(length)
                            )
                        }
                        return SpeedFormat.companion.BLANK
                    }()
                    StatTileView(label: SpeedStrings.localized("summary_altitude"), value: altVal, unit: nil, dimmed: low == nil)
                }
            }

            if trip.overLimitMs > 0 {
                Text(SpeedStrings.formatted("summary_over_limit_time", formatter.duration(trip.overLimitMs)))
                    .font(.subheadline)
                    .foregroundStyle(colors.red)
                    .padding(.leading, 4)
            }
        }
    }
}

private struct LegendSwatch: View {
    let color: Color
    let label: String
    let dashed: Bool
    @Environment(\.speedColors) private var colors

    var body: some View {
        HStack(spacing: 6) {
            if dashed {
                Rectangle().fill(color).frame(width: 12, height: 1.5)
            } else {
                RoundedRectangle(cornerRadius: 2).fill(color).frame(width: 12, height: 8)
            }
            Text(label)
                .font(.caption)
                .foregroundStyle(colors.muted)
        }
    }
}

struct SpeedChartView: View {
    let trip: TripSummary
    let unit: SpeedUnit

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.plainReduceMotion) private var reduceMotion
    @State private var reveal: CGFloat = 1.0

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let spanMs = ChartScale.shared.spanMs(summary: trip)
        let limit = trip.limitMps.map { unit.fromMps(mps: $0.doubleValue) }
        let maxValue = unit.fromMps(mps: trip.maxMps)
        let seriesPeak = trip.series.map { unit.fromMps(mps: $0.maxMps) }.max() ?? 0.0
        let axis = ChartScale.shared.speedAxis(maxSpeed: max(maxValue, seriesPeak), limit: limit.map { KotlinDouble(double: $0) }, lines: 4)
        let empty = trip.series.isEmpty

        Group {
            if empty {
                Text(SpeedStrings.localized("chart_empty"))
                    .font(.footnote)
                    .foregroundStyle(colors.muted)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                Canvas { ctx, size in
                    let left: CGFloat = 34
                    let top: CGFloat = 22
                    let right = size.width - 10
                    let bottom = size.height - 22

                    func px(_ offsetMs: Int64) -> CGFloat {
                        left + (right - left) * CGFloat(min(1.0, max(0.0, Double(offsetMs) / Double(spanMs))))
                    }
                    func py(_ val: Double) -> CGFloat {
                        bottom - (bottom - top) * CGFloat(min(1.0, max(0.0, val / axis.max)))
                    }

                    // Grid lines
                    var axisBase = Path()
                    axisBase.move(to: CGPoint(x: left, y: bottom))
                    axisBase.addLine(to: CGPoint(x: right, y: bottom))
                    ctx.stroke(axisBase, with: .color(colors.line), lineWidth: 1)

                    for lineVal in axis.lines {
                        let y = py(lineVal.doubleValue)
                        var grid = Path()
                        grid.move(to: CGPoint(x: left, y: y))
                        grid.addLine(to: CGPoint(x: right, y: y))
                        ctx.stroke(grid, with: .color(colors.line.opacity(0.6)), lineWidth: 1)

                        let resolved = ctx.resolve(
                            Text(formatter.int(Int(lineVal.doubleValue.rounded())))
                                .font(SpeedTypography.numeral(size: 10, weight: .medium))
                                .foregroundStyle(colors.muted)
                        )
                        ctx.draw(resolved, at: CGPoint(x: left - 6, y: y), anchor: .trailing)
                    }

                    for tick in ChartScale.shared.timeTicks(spanMs: spanMs, maxTicks: 4) {
                        let x = px(tick.int64Value)
                        let resolved = ctx.resolve(
                            Text(formatter.duration(tick.int64Value))
                                .font(SpeedTypography.numeral(size: 10, weight: .medium))
                                .foregroundStyle(colors.muted)
                        )
                        ctx.draw(resolved, at: CGPoint(x: min(right - 16, max(left + 12, x)), y: bottom + 11), anchor: .center)
                    }

                    // Over-limit shaded bands
                    for seg in trip.overLimit {
                        let x0 = px(seg.startOffsetMs)
                        let x1 = max(px(seg.endOffsetMs), x0 + 1)
                        var band = Path()
                        band.addRect(CGRect(x: x0, y: top, width: x1 - x0, height: bottom - top))
                        ctx.fill(band, with: .color(colors.red.opacity(0.16)))
                    }

                    // Mean line + band + fill
                    let pts = trip.series
                    var mean = Path()
                    for (i, p) in pts.enumerated() {
                        let pt = CGPoint(x: px(p.offsetMs), y: py(unit.fromMps(mps: p.meanMps)))
                        if i == 0 { mean.move(to: pt) } else { mean.addLine(to: pt) }
                    }
                    if pts.count == 1 {
                        mean.addLine(to: CGPoint(x: px(pts[0].offsetMs) + 1, y: py(unit.fromMps(mps: pts[0].meanMps))))
                    }
                    var band = Path()
                    for (i, p) in pts.enumerated() {
                        let pt = CGPoint(x: px(p.offsetMs), y: py(unit.fromMps(mps: p.maxMps)))
                        if i == 0 { band.move(to: pt) } else { band.addLine(to: pt) }
                    }
                    for p in pts.reversed() {
                        band.addLine(to: CGPoint(x: px(p.offsetMs), y: py(unit.fromMps(mps: p.minMps))))
                    }
                    band.closeSubpath()

                    var area = mean
                    area.addLine(to: CGPoint(x: max(px(pts.last!.offsetMs), px(pts.first!.offsetMs) + 1), y: bottom))
                    area.addLine(to: CGPoint(x: px(pts.first!.offsetMs), y: bottom))
                    area.closeSubpath()

                    var clipped = ctx
                    clipped.clip(to: Path(CGRect(x: 0, y: 0, width: left + (right - left) * reveal + 8, height: size.height)))
                    clipped.fill(band, with: .color(colors.amber.opacity(0.16)))
                    clipped.fill(area, with: .linearGradient(
                        Gradient(colors: [colors.amber.opacity(0.30), colors.amber.opacity(0.02)]),
                        startPoint: CGPoint(x: 0, y: top),
                        endPoint: CGPoint(x: 0, y: bottom)
                    ))
                    clipped.stroke(mean, with: .color(colors.amber), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))

                    for seg in trip.overLimit {
                        let x0 = px(seg.startOffsetMs)
                        let x1 = max(px(seg.endOffsetMs), x0 + 1)
                        var redCtx = clipped
                        redCtx.clip(to: Path(CGRect(x: x0, y: 0, width: x1 - x0, height: size.height)))
                        redCtx.stroke(mean, with: .color(colors.red), style: StrokeStyle(lineWidth: 2.3, lineCap: .round, lineJoin: .round))
                    }

                    // Limit dashed line + label
                    if let limit {
                        let limY = py(limit)
                        var dash = Path()
                        dash.move(to: CGPoint(x: left, y: limY))
                        dash.addLine(to: CGPoint(x: right, y: limY))
                        ctx.stroke(dash, with: .color(colors.muted), style: StrokeStyle(lineWidth: 1, dash: [3, 4]))

                        let labelText = SpeedStrings.formatted("chart_limit", formatter.int(Int(trip.limitMps.map { unit.display(mps: $0.doubleValue) } ?? 0)))
                        let resolved = ctx.resolve(
                            Text(labelText)
                                .font(SpeedTypography.numeral(size: 10.5, weight: .medium))
                                .foregroundStyle(colors.muted)
                        )
                        ctx.draw(resolved, at: CGPoint(x: right - 4, y: max(top + 8, limY - 8)), anchor: .trailing)
                    }

                    // Max speed dot + label
                    if let maxAt = trip.maxAtOffsetMs?.int64Value, trip.maxMps > 0 {
                        let mx = px(maxAt)
                        let my = py(maxValue)
                        let maxOver = limit != nil && trip.maxMps > (trip.limitMps?.doubleValue ?? Double.greatestFiniteMagnitude)
                        let circle = Path(ellipseIn: CGRect(x: mx - 4.5, y: my - 4.5, width: 9, height: 9))
                        ctx.fill(circle, with: .color(colors.background))
                        ctx.stroke(circle, with: .color(maxOver ? colors.red : colors.amber), lineWidth: 2)

                        let maxLabel = SpeedStrings.formatted("chart_max", formatter.int(Int(unit.display(mps: trip.maxMps))))
                        let resolved = ctx.resolve(
                            Text(maxLabel)
                                .font(SpeedTypography.numeral(size: 12, weight: .semibold))
                                .foregroundStyle(colors.ink)
                        )
                        ctx.draw(resolved, at: CGPoint(x: min(right - 28, max(left + 28, mx)), y: max(top + 6, my - 14)), anchor: .center)
                    }
                }
            }
        }
        .onAppear {
            reveal = 1.0
        }
    }
}

struct MiniSpeedChartView: View {
    let trip: TripSummary
    let unit: SpeedUnit
    @Environment(\.speedColors) private var colors

    var body: some View {
        Canvas { ctx, size in
            let pts = trip.series
            if pts.isEmpty {
                var p = Path()
                p.move(to: CGPoint(x: 0, y: size.height - 1))
                p.addLine(to: CGPoint(x: size.width, y: size.height - 1))
                ctx.stroke(p, with: .color(colors.line), lineWidth: 1.5)
                return
            }
            let span = max(1, ChartScale.shared.spanMs(summary: trip))
            let maxVal = max(unit.fromMps(mps: trip.maxMps), trip.limitMps.map { unit.fromMps(mps: $0.doubleValue) } ?? 0.0, 1.0) * 1.08

            func px(_ ms: Int64) -> CGFloat {
                size.width * CGFloat(min(1.0, max(0.0, Double(ms) / Double(span))))
            }
            func py(_ v: Double) -> CGFloat {
                (size.height - 2) - (size.height - 4) * CGFloat(min(1.0, max(0.0, v / maxVal)))
            }

            var line = Path()
            for (i, p) in pts.enumerated() {
                let pt = CGPoint(x: px(p.offsetMs), y: py(unit.fromMps(mps: p.meanMps)))
                if i == 0 { line.move(to: pt) } else { line.addLine(to: pt) }
            }
            var area = line
            area.addLine(to: CGPoint(x: px(pts.last!.offsetMs), y: size.height - 2))
            area.addLine(to: CGPoint(x: px(pts.first!.offsetMs), y: size.height - 2))
            area.closeSubpath()

            ctx.fill(area, with: .linearGradient(
                Gradient(colors: [colors.amber.opacity(0.26), colors.amber.opacity(0.02)]),
                startPoint: .zero,
                endPoint: CGPoint(x: 0, y: size.height)
            ))
            ctx.stroke(line, with: .color(colors.amber), style: StrokeStyle(lineWidth: 1.5, lineCap: .round, lineJoin: .round))

            for seg in trip.overLimit {
                let x0 = px(seg.startOffsetMs)
                let x1 = max(px(seg.endOffsetMs), x0 + 1)
                var overCtx = ctx
                overCtx.clip(to: Path(CGRect(x: x0, y: 0, width: x1 - x0, height: size.height)))
                overCtx.stroke(line, with: .color(colors.red), lineWidth: 1.8)
            }
        }
    }
}

enum TripButtonKind { case primary, tonal, danger }

struct TripButtonView: View {
    let title: String
    let kind: TripButtonKind
    let action: () -> Void
    @Environment(\.speedColors) private var colors

    var body: some View {
        let (bg, fg): (Color, Color) = {
            switch kind {
            case .primary: return (colors.amber, colors.onAmber)
            case .tonal: return (colors.surface2, colors.ink)
            case .danger: return (colors.red, colors.onRed)
            }
        }()
        Button(action: action) {
            Text(title)
                .font(SpeedTypography.label(size: 16, weight: .semibold))
                .foregroundStyle(fg)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(bg, in: Capsule())
        }
        .buttonStyle(.plain)
    }
}

struct ConfirmCardView: View {
    let title: String
    let confirmLabel: String
    let onKeep: () -> Void
    let onConfirm: () -> Void
    @Environment(\.speedColors) private var colors

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title)
                .font(.headline)
                .foregroundStyle(colors.ink)
            Text(SpeedStrings.localized("summary_confirm_body"))
                .font(.subheadline)
                .foregroundStyle(colors.muted)
            HStack(spacing: 10) {
                TripButtonView(title: SpeedStrings.localized("summary_keep"), kind: .tonal, action: onKeep)
                TripButtonView(title: confirmLabel, kind: .danger, action: onConfirm)
            }
            .padding(.top, 8)
        }
        .padding(14)
        .background(colors.surface1, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(colors.red.opacity(0.45), lineWidth: 1)
        )
    }
}

struct OnDeviceNoteView: View {
    @Environment(\.speedColors) private var colors

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "lock")
                .font(.caption)
                .foregroundStyle(colors.muted)
            Text(SpeedStrings.localized("summary_on_device"))
                .font(.caption)
                .foregroundStyle(colors.muted)
        }
        .frame(maxWidth: .infinity, alignment: .center)
    }
}

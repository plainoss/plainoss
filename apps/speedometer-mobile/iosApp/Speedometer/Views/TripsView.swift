import SwiftUI
import SpeedometerCore

struct TripSummarySheetView: View {
    let summary: TripSummary
    let unit: SpeedUnit
    let showSaveActions: Bool
    var historyEnabled: Bool = true
    let onSave: () -> Void
    let onDiscard: () -> Void
    var onDelete: (() -> Void)? = nil

    @Environment(\.speedPalette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var confirmDiscard = false
    @State private var confirmDelete = false

    private var altitudeRangeText: String? {
        guard let lo = summary.altMinM, let hi = summary.altMaxM else { return nil }
        let loVal = Units.altitude(lo, unit: unit.altitudeUnit)
        let hiVal = Units.altitude(hi, unit: unit.altitudeUnit)
        return L10n.format(
            "summary_altitude_range",
            default: "%@–%@ %@",
            "\(loVal)",
            "\(hiVal)",
            SpeedFormatting.lengthSymbol(unit.altitudeUnit)
        )
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    Text(SpeedFormatting.shortDateTime(summary.startEpochMs))
                        .font(.subheadline)
                        .foregroundStyle(palette.muted)
                        .frame(maxWidth: .infinity, alignment: .leading)

                    if summary.isTrivial {
                        noticeCard(
                            icon: "info.circle.fill",
                            tint: palette.amber,
                            title: L10n.string("summary_trivial_title", default: "Very short trip"),
                            body: L10n.string("summary_trivial_body", default: "Under 50 m or 10 seconds of moving. You probably don't need to keep it.")
                        )
                    }

                    VStack(spacing: 10) {
                        TripSpeedChart(summary: summary, unit: unit)
                            .frame(height: 190)

                        if !summary.series.isEmpty {
                            chartLegend
                        }
                    }
                    .padding(14)
                    .background(palette.surface1, in: RoundedRectangle(cornerRadius: 18, style: .continuous))

                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                        tile(L10n.string("stats_distance", default: "Distance"),
                             SpeedFormatting.distance(summary.distanceM, unit: unit.distanceUnit))
                        tile(L10n.string("summary_duration", default: "Duration"),
                             SpeedFormatting.duration(summary.durationMs))
                        tile(L10n.string("stats_moving_time", default: "Moving time"),
                             SpeedFormatting.duration(summary.movingMs))
                        tile(L10n.string("stats_average", default: "Average"),
                             summary.avgMps.map { "\(unit.display($0)) \(SpeedFormatting.unitSymbol(unit))" } ?? SpeedFormatting.blank)
                        tile(L10n.string("stats_max", default: "Max"),
                             "\(unit.display(summary.maxMps)) \(SpeedFormatting.unitSymbol(unit))",
                             valueColor: summary.overLimitMs > 0 ? palette.red : nil)
                        tile(L10n.string("summary_altitude", default: "Altitude"),
                             altitudeRangeText ?? SpeedFormatting.blank,
                             valueColor: altitudeRangeText == nil ? palette.dim : nil)
                        if summary.overLimitMs > 0 {
                            tile(L10n.string("chart_legend_over", default: "Over the limit"),
                                 SpeedFormatting.duration(summary.overLimitMs),
                                 valueColor: palette.red)
                        }
                    }

                    if showSaveActions {
                        if !historyEnabled {
                            noticeCard(
                                icon: "clock.badge.xmark",
                                tint: palette.muted,
                                title: L10n.string("summary_history_off", default: "Trip history is off, so this trip won't be kept."),
                                body: nil
                            )

                            Button {
                                onDiscard()
                            } label: {
                                Text(L10n.string("action_done", default: "Done"))
                                    .font(.headline)
                                    .frame(maxWidth: .infinity, minHeight: 50)
                                    .background(palette.amber, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            }
                            .foregroundStyle(palette.onAmber)
                            .padding(.top, 4)
                            .accessibilityIdentifier("summary_done_button")
                        } else if summary.isTrivial {
                            HStack(spacing: 12) {
                                Button(action: onSave) {
                                    Text(L10n.string("summary_save", default: "Save"))
                                        .font(.headline)
                                        .frame(maxWidth: .infinity, minHeight: 50)
                                        .background(palette.surface2, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                                }
                                .foregroundStyle(palette.ink)
                                .accessibilityIdentifier("summary_save_button")

                                Button(role: .destructive) {
                                    onDiscard()
                                } label: {
                                    Text(L10n.string("summary_discard", default: "Discard"))
                                        .font(.headline)
                                        .frame(maxWidth: .infinity, minHeight: 50)
                                        .background(palette.amber, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                                }
                                .foregroundStyle(palette.onAmber)
                                .accessibilityIdentifier("summary_discard_button")
                            }
                            .padding(.top, 4)
                        } else {
                            HStack(spacing: 12) {
                                Button(role: .destructive) {
                                    confirmDiscard = true
                                } label: {
                                    Text(L10n.string("summary_discard", default: "Discard"))
                                        .font(.headline)
                                        .frame(maxWidth: .infinity, minHeight: 50)
                                        .background(palette.surface2, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                                }
                                .foregroundStyle(palette.red)
                                .accessibilityIdentifier("summary_discard_button")

                                Button(action: onSave) {
                                    Text(L10n.string("summary_save", default: "Save"))
                                        .font(.headline)
                                        .frame(maxWidth: .infinity, minHeight: 50)
                                        .background(palette.amber, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                                }
                                .foregroundStyle(palette.onAmber)
                                .accessibilityIdentifier("summary_save_button")
                            }
                            .padding(.top, 4)
                        }
                    } else if onDelete != nil {
                        Button(role: .destructive) {
                            confirmDelete = true
                        } label: {
                            Label(L10n.string("summary_delete", default: "Delete"), systemImage: "trash")
                                .font(.headline)
                                .frame(maxWidth: .infinity, minHeight: 50)
                                .background(palette.surface2, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        }
                        .foregroundStyle(palette.red)
                        .padding(.top, 4)
                    }

                    onDeviceNote
                }
                .padding(16)
            }
            .background(palette.sheet)
            .navigationTitle(
                showSaveActions
                    ? L10n.string("summary_title_new", default: "Trip finished")
                    : L10n.string("summary_title", default: "Trip")
            )
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !showSaveActions {
                    ToolbarItem(placement: .confirmationAction) {
                        Button(L10n.string("action_done", default: "Done")) { dismiss() }
                            .foregroundStyle(palette.amber)
                    }
                }
            }
            .confirmationDialog(
                L10n.string("summary_discard_title", default: "Discard this trip?"),
                isPresented: $confirmDiscard,
                titleVisibility: .visible
            ) {
                Button(L10n.string("summary_discard", default: "Discard"), role: .destructive) {
                    onDiscard()
                }
                Button(L10n.string("summary_keep", default: "Keep"), role: .cancel) {}
            } message: {
                Text(L10n.string("summary_confirm_body", default: "It will be gone from this phone. This can't be undone."))
            }
            .confirmationDialog(
                L10n.string("summary_delete_title", default: "Delete this trip?"),
                isPresented: $confirmDelete,
                titleVisibility: .visible
            ) {
                Button(L10n.string("summary_delete", default: "Delete"), role: .destructive) {
                    onDelete?()
                    dismiss()
                }
                Button(L10n.string("summary_keep", default: "Keep"), role: .cancel) {}
            } message: {
                Text(L10n.string("summary_confirm_body", default: "It will be gone from this phone. This can't be undone."))
            }
        }
        .interactiveDismissDisabled(showSaveActions && historyEnabled)
        .preferredColorScheme(.dark)
    }

    private var chartLegend: some View {
        HStack(spacing: 14) {
            legendItem(color: palette.amber, label: L10n.string("chart_legend_speed", default: "Speed"))
            if summary.series.count >= 2 {
                legendItem(color: palette.amber.opacity(0.28), label: L10n.string("chart_legend_range", default: "Range"))
            }
            if let limit = summary.limitMps, limit > 0 {
                legendItem(color: palette.red.opacity(0.75), label: L10n.string("chart_legend_limit", default: "Limit"), dashed: true)
            }
            if summary.overLimitMs > 0 {
                legendItem(color: palette.red, label: L10n.string("chart_legend_over", default: "Over the limit"))
            }
            Spacer()
        }
        .font(.caption2.weight(.medium))
        .foregroundStyle(palette.muted)
    }

    private func legendItem(color: Color, label: String, dashed: Bool = false) -> some View {
        HStack(spacing: 5) {
            if dashed {
                Rectangle()
                    .fill(Color.clear)
                    .frame(width: 14, height: 2)
                    .overlay(
                        Path { p in
                            p.move(to: CGPoint(x: 0, y: 1))
                            p.addLine(to: CGPoint(x: 14, y: 1))
                        }
                        .stroke(color, style: StrokeStyle(lineWidth: 2, dash: [4, 3]))
                    )
            } else {
                Circle()
                    .fill(color)
                    .frame(width: 7, height: 7)
            }
            Text(label)
        }
    }

    private var onDeviceNote: some View {
        HStack(spacing: 6) {
            Image(systemName: "lock.fill")
                .font(.caption2)
            Text(L10n.string("summary_on_device", default: "Stored only on this phone"))
                .font(.caption)
        }
        .foregroundStyle(palette.dim)
        .padding(.top, 2)
    }

    private func noticeCard(icon: String, tint: Color, title: String, body: String?) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: icon)
                .font(.subheadline)
                .foregroundStyle(tint)
                .padding(.top, 1)
            VStack(alignment: .leading, spacing: 3) {
                Text(title)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(palette.ink)
                if let body {
                    Text(body)
                        .font(.caption)
                        .foregroundStyle(palette.muted)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(14)
        .background(palette.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(tint.opacity(0.35), lineWidth: 1)
        )
    }

    private func tile(_ title: String, _ value: String, valueColor: Color? = nil) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title.uppercased())
                .font(.caption2.weight(.semibold))
                .tracking(0.6)
                .foregroundStyle(palette.muted)
            Text(value)
                .font(.title3.weight(.semibold).monospacedDigit())
                .foregroundStyle(valueColor ?? palette.ink)
                .minimumScaleFactor(0.7)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(palette.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

struct TripSpeedChart: View {
    let summary: TripSummary
    let unit: SpeedUnit
    @Environment(\.speedPalette) private var palette

    var body: some View {
        let points = summary.series
        let span = max(Double(summary.spanMs), 1_000.0)
        let peakMps = max(summary.maxMps, summary.limitMps ?? 0.0, 10.0) * 1.1

        Canvas { context, size in
            // Over-limit shading
            for seg in summary.overLimit {
                let x1 = CGFloat(Double(seg.startOffsetMs) / span) * size.width
                let x2 = CGFloat(Double(seg.endOffsetMs) / span) * size.width
                let rect = CGRect(x: x1, y: 0, width: max(2, x2 - x1), height: size.height)
                context.fill(Path(rect), with: .color(palette.red.opacity(0.16)))
            }

            // Limit dashed line
            if let limit = summary.limitMps, limit > 0 {
                let ly = size.height - CGFloat(limit / peakMps) * (size.height - 20) - 10
                var lp = Path()
                lp.move(to: CGPoint(x: 0, y: ly))
                lp.addLine(to: CGPoint(x: size.width, y: ly))
                context.stroke(lp, with: .color(palette.red.opacity(0.7)), style: StrokeStyle(lineWidth: 1, dash: [5, 5]))
            }

            guard points.count >= 2 else { return }
            let plotHeight = size.height - 20
            func pointX(_ offsetMs: Int64) -> CGFloat {
                CGFloat(Double(offsetMs) / span) * size.width
            }
            func pointY(_ mps: Double) -> CGFloat {
                size.height - CGFloat(min(1.0, mps / peakMps)) * plotHeight - 10
            }

            // Min..Max range band
            var band = Path()
            for (idx, p) in points.enumerated() {
                let pt = CGPoint(x: pointX(p.offsetMs), y: pointY(p.maxMps))
                if idx == 0 { band.move(to: pt) } else { band.addLine(to: pt) }
            }
            for p in points.reversed() {
                band.addLine(to: CGPoint(x: pointX(p.offsetMs), y: pointY(p.minMps)))
            }
            band.closeSubpath()
            context.fill(band, with: .color(palette.amber.opacity(0.14)))

            var line = Path()
            var area = Path()
            for (idx, p) in points.enumerated() {
                let x = pointX(p.offsetMs)
                let y = pointY(p.meanMps)
                if idx == 0 {
                    line.move(to: CGPoint(x: x, y: y))
                    area.move(to: CGPoint(x: x, y: size.height))
                    area.addLine(to: CGPoint(x: x, y: y))
                } else {
                    line.addLine(to: CGPoint(x: x, y: y))
                    area.addLine(to: CGPoint(x: x, y: y))
                }
            }
            if let last = points.last {
                area.addLine(to: CGPoint(x: pointX(last.offsetMs), y: size.height))
            }
            area.closeSubpath()
            context.fill(area, with: .color(palette.amber.opacity(0.18)))
            context.stroke(line, with: .color(palette.amber), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))

            // Color line segments inside over-limit spans in red
            for seg in summary.overLimit {
                let x1 = pointX(seg.startOffsetMs)
                let x2 = max(x1 + 1, pointX(seg.endOffsetMs))
                var segContext = context
                segContext.clip(to: Path(CGRect(x: x1, y: 0, width: x2 - x1, height: size.height)))
                segContext.stroke(line, with: .color(palette.red), style: StrokeStyle(lineWidth: 2.2, lineCap: .round, lineJoin: .round))
            }

            // Peak dot
            if let maxAt = summary.maxAtOffsetMs {
                let mx = pointX(maxAt)
                let my = pointY(summary.maxMps)
                let dot = Path(ellipseIn: CGRect(x: mx - 4, y: my - 4, width: 8, height: 8))
                context.fill(dot, with: .color(palette.ink))
            }
        }
        .overlay {
            if points.isEmpty {
                Text(L10n.string("chart_empty", default: "No speed recorded"))
                    .font(.footnote)
                    .foregroundStyle(palette.muted)
            }
        }
    }
}

private extension TripSummary {
    var wentOver: Bool {
        overLimitMs > 0 || !overLimit.isEmpty || (limitMps.map { maxMps > $0 } ?? false)
    }
}

struct MiniSpeedChart: View {
    let summary: TripSummary
    @Environment(\.speedPalette) private var palette

    var body: some View {
        let points = summary.series
        let span = max(Double(summary.spanMs), 1_000.0)
        let peakMps = max(summary.maxMps, summary.limitMps ?? 0.0, 10.0) * 1.1
        let strokeColor = summary.wentOver ? palette.red : palette.amber

        Canvas { context, size in
            guard points.count >= 2 else { return }
            var line = Path()
            var area = Path()
            for (idx, p) in points.enumerated() {
                let x = CGFloat(Double(p.offsetMs) / span) * size.width
                let y = size.height - CGFloat(min(1.0, p.maxMps / peakMps)) * (size.height - 4) - 2
                if idx == 0 {
                    line.move(to: CGPoint(x: x, y: y))
                    area.move(to: CGPoint(x: x, y: size.height))
                    area.addLine(to: CGPoint(x: x, y: y))
                } else {
                    line.addLine(to: CGPoint(x: x, y: y))
                    area.addLine(to: CGPoint(x: x, y: y))
                }
            }
            if let last = points.last {
                let lx = CGFloat(Double(last.offsetMs) / span) * size.width
                area.addLine(to: CGPoint(x: lx, y: size.height))
            }
            area.closeSubpath()
            context.fill(area, with: .color(strokeColor.opacity(0.16)))
            context.stroke(line, with: .color(strokeColor), style: StrokeStyle(lineWidth: 1.5, lineCap: .round, lineJoin: .round))
        }
        .accessibilityHidden(true)
    }
}

struct HistoryView: View {
    let store: SpeedStore
    @Environment(\.speedPalette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var selectedTrip: StoredTrip?
    @State private var pendingDeleteTrip: StoredTrip?
    @State private var confirmClear = false

    private var unit: SpeedUnit { store.state.settings.unit }

    var body: some View {
        NavigationStack {
            Group {
                if store.trips.isEmpty {
                    VStack(spacing: 16) {
                        if !store.prefs.saveHistory {
                            historyOffBanner
                                .padding(.horizontal, 16)
                                .padding(.top, 12)
                        }
                        ContentUnavailableView(
                            L10n.string("history_empty_title", default: "No trips yet"),
                            systemImage: "road.lanes",
                            description: Text(L10n.string("history_empty_body", default: "Finished trips appear here. They stay on this phone."))
                        )
                    }
                } else {
                    List {
                        if !store.prefs.saveHistory {
                            Section {
                                historyOffBanner
                                    .listRowInsets(EdgeInsets())
                                    .listRowBackground(Color.clear)
                            }
                        }

                        ForEach(store.trips) { item in
                            Button {
                                selectedTrip = item
                            } label: {
                                HStack(spacing: 12) {
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text(SpeedFormatting.shortDateTime(item.summary.startEpochMs))
                                            .font(.headline)
                                            .foregroundStyle(palette.ink)
                                        HStack(spacing: 4) {
                                            let wentOver = item.summary.wentOver
                                            Text(SpeedFormatting.duration(item.summary.durationMs))
                                                .foregroundStyle(palette.muted)
                                            Text("·")
                                                .foregroundStyle(palette.dim)
                                            Text(L10n.format("history_max_label", default: "Max %@", "\(unit.display(item.summary.maxMps)) \(SpeedFormatting.unitSymbol(unit))"))
                                                .foregroundStyle(wentOver ? palette.red : palette.muted)
                                        }
                                        .font(.caption.monospacedDigit())
                                    }
                                    Spacer(minLength: 4)
                                    if item.summary.series.count >= 2 {
                                        MiniSpeedChart(summary: item.summary)
                                            .frame(width: 58, height: 30)
                                    }
                                    Text(SpeedFormatting.distance(item.summary.distanceM, unit: unit.distanceUnit))
                                        .font(.title3.weight(.semibold).monospacedDigit())
                                        .foregroundStyle(palette.amber)
                                }
                                .padding(.vertical, 4)
                            }
                            .listRowBackground(palette.surface1)
                        }
                        .onDelete { offsets in
                            if let idx = offsets.first, store.trips.indices.contains(idx) {
                                pendingDeleteTrip = store.trips[idx]
                            }
                        }
                    }
                    .scrollContentBackground(.hidden)
                }
            }
            .background(palette.background)
            .navigationTitle(L10n.string("history_title", default: "History"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    if !store.trips.isEmpty {
                        Button(L10n.string("history_delete_all", default: "Delete all"), role: .destructive) {
                            confirmClear = true
                        }
                        .foregroundStyle(palette.red)
                        .accessibilityIdentifier("history_delete_all_button")
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("action_done", default: "Done")) { dismiss() }
                        .foregroundStyle(palette.amber)
                        .accessibilityIdentifier("history_done_button")
                }
            }
            .confirmationDialog(
                L10n.plural("history_delete_all_title", count: store.trips.count, default: "Delete all %lld trips?"),
                isPresented: $confirmClear,
                titleVisibility: .visible
            ) {
                Button(L10n.string("history_delete_all", default: "Delete all"), role: .destructive) {
                    store.deleteAllTrips()
                }
                Button(L10n.string("summary_keep", default: "Keep"), role: .cancel) {}
            } message: {
                Text(L10n.string("summary_confirm_body", default: "It will be gone from this phone. This can't be undone."))
            }
            .confirmationDialog(
                L10n.string("summary_delete_title", default: "Delete this trip?"),
                isPresented: Binding(
                    get: { pendingDeleteTrip != nil },
                    set: { if !$0 { pendingDeleteTrip = nil } }
                ),
                titleVisibility: .visible
            ) {
                Button(L10n.string("summary_delete", default: "Delete"), role: .destructive) {
                    if let trip = pendingDeleteTrip {
                        store.deleteTrip(id: trip.id)
                    }
                    pendingDeleteTrip = nil
                }
                Button(L10n.string("summary_keep", default: "Keep"), role: .cancel) {
                    pendingDeleteTrip = nil
                }
            } message: {
                Text(L10n.string("summary_confirm_body", default: "It will be gone from this phone. This can't be undone."))
            }
            .sheet(item: $selectedTrip) { item in
                TripSummarySheetView(
                    summary: item.summary,
                    unit: unit,
                    showSaveActions: false,
                    onSave: {},
                    onDiscard: {},
                    onDelete: { store.deleteTrip(id: item.id) }
                )
            }
        }
        .preferredColorScheme(.dark)
    }

    private var historyOffBanner: some View {
        HStack(spacing: 10) {
            Image(systemName: "clock.badge.xmark")
                .font(.subheadline)
                .foregroundStyle(palette.amber)
            Text(L10n.string("history_off", default: "Trip history is off. New trips are not saved."))
                .font(.caption.weight(.medium))
                .foregroundStyle(palette.ink)
            Spacer(minLength: 0)
        }
        .padding(12)
        .background(palette.surface1, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(palette.amber.opacity(0.35), lineWidth: 1)
        )
    }
}
